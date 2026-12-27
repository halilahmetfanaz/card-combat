package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BossIntent;
import com.fanaz.tactical_combat.domain.BossIntentType;
import com.fanaz.tactical_combat.domain.BossRoundPlan;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantFlags;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.StatusType;

import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Deterministic Boss AI decision maker and Intent calculator.
 * Decision Order:
 *   1. Stun check -> skip turn & clear Stun (one-shot phase triggers wait).
 *   2. One-shot phase transitions (Phase 2 < 300 HP, Phase 3 < 150 HP): aggressive AoE + shield.
 *   3. Standard deterministic rotating phase script (every turn attacks; Phase 1 step 2 is Shield Bash).
 *   4. Reactive Shield overlay: if Marked at round lock, adds +8/+10/+12 bonus shield ON TOP of
 *      the locked action (including P2/P3 transitions) while still attacking.
 */
public class BossAiPlanner {

    public static final int PHASE_2_HP_THRESHOLD = 300;
    public static final int PHASE_3_HP_THRESHOLD = 150;
    public static final int SOFT_ENRAGE_TURN_THRESHOLD = 15;
    public static final int SOFT_ENRAGE_STRENGTH_PER_TURN = 2;

    public static final int PHASE_2_TRANSITION_DAMAGE = 8;
    public static final int PHASE_2_TRANSITION_SHIELD = 20;
    public static final int PHASE_3_TRANSITION_DAMAGE = 10;
    public static final int PHASE_3_TRANSITION_SHIELD = 15;

    public static final int PHASE_1_SHIELD_BASH_DAMAGE = 10;
    public static final int PHASE_1_SHIELD_BASH_SHIELD = 10;

    public static final int REACTIVE_SHIELD_PHASE_1 = 8;
    public static final int REACTIVE_SHIELD_PHASE_2 = 10;
    public static final int REACTIVE_SHIELD_PHASE_3 = 12;

    public record PlannedBossAction(
            BossIntentType type,
            int baseDamage,
            int shieldAmount,
            boolean appliesEnfeebleToAll,
            boolean triggersPhase2,
            boolean triggersPhase3,
            boolean advancesRotation,
            CombatRole targetRole,
            String description
    ) {
    }

    private final Random random;

    public BossAiPlanner() {
        this(new Random());
    }

    public BossAiPlanner(Random random) {
        this.random = Objects.requireNonNull(random, "random must not be null");
    }

    /**
     * Rolls a deterministic seeded probability check in [0.0, 1.0).
     */
    public boolean rollChance(double probability) {
        if (probability <= 0.0) {
            return false;
        }
        if (probability >= 1.0) {
            return true;
        }
        return random.nextDouble() < probability;
    }

    /**
     * Rolls and stores a planned single-target hero for this cycle using seeded RNG
     * among living heroes.
     */
    public CombatRole rollPlannedTarget(CombatState state) {
        List<CombatantState> living = state.getLivingHeroes();
        if (living.isEmpty()) {
            state.setPlannedBossTarget(null);
            return null;
        }
        CombatRole chosen = living.get(random.nextInt(living.size())).getRole();
        state.setPlannedBossTarget(chosen);
        return chosen;
    }

    /**
     * Resolves the effective single target: locked to Juggernaut if Juggernaut is alive
     * and has Taunt active; otherwise uses plannedBossTarget (re-rolling if dead/null).
     */
    public CombatRole resolveEffectiveSingleTarget(CombatState state) {
        CombatantState jugg = state.getParty().get(CombatRole.JUGGERNAUT);
        if (jugg != null && jugg.isAlive() && jugg.getFlags().isTaunt()) {
            return CombatRole.JUGGERNAUT;
        }
        CombatRole planned = state.getPlannedBossTarget();
        if (planned != null && state.getParty().containsKey(planned) && state.getHero(planned).isAlive()) {
            return planned;
        }
        return rollPlannedTarget(state);
    }

    /**
     * Locks the Boss's action for the current round (called once per round in EFFECTS_PHASE).
     * The locked action is what the Intent shows and exactly what the Boss executes on its turn;
     * Mark / HP-threshold reactions triggered during the round only affect the next round's lock.
     */
    public BossRoundPlan lockRoundAction(CombatState state) {
        PlannedBossAction raw = computeScriptedAction(state);
        BossRoundPlan plan = new BossRoundPlan(
                raw.type(),
                raw.baseDamage(),
                raw.shieldAmount(),
                raw.appliesEnfeebleToAll(),
                raw.triggersPhase2(),
                raw.triggersPhase3(),
                raw.advancesRotation(),
                raw.description()
        );
        state.setLockedBossPlan(plan);
        return plan;
    }

    /**
     * Returns the action the Boss will take this round: STUNNED if currently stunned, otherwise the
     * action locked at the start of the round (single target re-resolved live for Taunt / dead target).
     * Falls back to evaluating the Decision Order live if no action has been locked yet.
     */
    public PlannedBossAction planNextAction(CombatState state) {
        CombatantState boss = state.getBoss();

        // 1. Stun check (one-shot transitions wait until next non-stunned turn)
        if (boss.hasStatus(StatusType.STUN)) {
            return new PlannedBossAction(
                    BossIntentType.STUNNED, 0, 0, false, false, false, false, null,
                    "Stunned (skips turn)"
            );
        }

        BossRoundPlan locked = state.getLockedBossPlan();
        if (locked != null) {
            CombatRole target = (locked.type() == BossIntentType.SINGLE_ATTACK)
                    ? resolveEffectiveSingleTarget(state)
                    : null;
            return new PlannedBossAction(
                    locked.type(),
                    locked.baseDamage(),
                    locked.shieldAmount(),
                    locked.appliesEnfeebleToAll(),
                    locked.triggersPhase2(),
                    locked.triggersPhase3(),
                    locked.advancesRotation(),
                    target,
                    locked.description()
            );
        }

        return computeScriptedAction(state);
    }

    /**
     * Decision Order steps 2-4 (phase transitions, rotating script, Mark reactive shield overlay), ignoring Stun.
     */
    private PlannedBossAction computeScriptedAction(CombatState state) {
        CombatantState boss = state.getBoss();
        CombatantFlags flags = boss.getFlags();
        PlannedBossAction baseAction;

        // 2. One-shot HP-driven phase transitions (AoE attack + transition shield)
        if (boss.getHp() < PHASE_3_HP_THRESHOLD && !flags.isPhase3Triggered()) {
            baseAction = new PlannedBossAction(
                    BossIntentType.AOE_ATTACK,
                    PHASE_3_TRANSITION_DAMAGE,
                    PHASE_3_TRANSITION_SHIELD,
                    false,
                    false,
                    true,
                    false,
                    null,
                    "Phase 3 Transition: Cataclysmic Surge AoE & Shield (+Soft Enrage)"
            );
        } else if (boss.getHp() < PHASE_2_HP_THRESHOLD && !flags.isPhase2Triggered()) {
            baseAction = new PlannedBossAction(
                    BossIntentType.AOE_ATTACK,
                    PHASE_2_TRANSITION_DAMAGE,
                    PHASE_2_TRANSITION_SHIELD,
                    false,
                    true,
                    false,
                    false,
                    null,
                    "Phase 2 Transition: Shockwave AoE & Shield"
            );
        } else {
            // 3. Standard deterministic rotating phase script
            baseAction = computeRotatingAction(state, boss);
        }

        // 4. Reactive Shield overlay when Marked: stacks bonus shield ON TOP of the action while still attacking
        if (boss.hasStatus(StatusType.MARK)) {
            int bonusShield = reactiveShieldForPhase(boss.getBossPhase());
            return new PlannedBossAction(
                    baseAction.type(),
                    baseAction.baseDamage(),
                    baseAction.shieldAmount() + bonusShield,
                    baseAction.appliesEnfeebleToAll(),
                    baseAction.triggersPhase2(),
                    baseAction.triggersPhase3(),
                    baseAction.advancesRotation(),
                    baseAction.targetRole(),
                    baseAction.description() + " + Reactive Shield (+" + bonusShield + ")"
            );
        }
        return baseAction;
    }

    private PlannedBossAction computeRotatingAction(CombatState state, CombatantState boss) {
        int step = state.getBossActionIndex();
        int phase = Math.max(1, boss.getBossPhase());

        if (phase == 1) {
            return switch (step % 3) {
                case 0 -> new PlannedBossAction(
                        BossIntentType.SINGLE_ATTACK, 12, 0, false, false, false, true,
                        resolveEffectiveSingleTarget(state), "Warmup Poke"
                );
                case 1 -> new PlannedBossAction(
                        BossIntentType.SINGLE_ATTACK, 18, 0, false, false, false, true,
                        resolveEffectiveSingleTarget(state), "Single Strike"
                );
                default -> new PlannedBossAction(
                        BossIntentType.SINGLE_ATTACK,
                        PHASE_1_SHIELD_BASH_DAMAGE,
                        PHASE_1_SHIELD_BASH_SHIELD,
                        false,
                        false,
                        false,
                        true,
                        resolveEffectiveSingleTarget(state),
                        "Shield Bash"
                );
            };
        }

        if (phase == 2) {
            return switch (step % 3) {
                case 0 -> new PlannedBossAction(
                        BossIntentType.AOE_ATTACK, 8, 0, true, false, false, true,
                        null, "Sweeping Enfeeble AoE"
                );
                case 1 -> new PlannedBossAction(
                        BossIntentType.SINGLE_ATTACK, 20, 0, false, false, false, true,
                        resolveEffectiveSingleTarget(state), "Crushing Blow"
                );
                default -> new PlannedBossAction(
                        BossIntentType.AOE_ATTACK, 7, 0, false, false, false, true,
                        null, "Sweeping Wave AoE"
                );
            };
        }

        // Phase 3
        return switch (step % 2) {
            case 0 -> new PlannedBossAction(
                    BossIntentType.SINGLE_ATTACK, 25, 0, false, false, false, true,
                    resolveEffectiveSingleTarget(state), "Heavy Slam"
            );
            default -> new PlannedBossAction(
                    BossIntentType.AOE_ATTACK, 10, 0, false, false, false, true,
                    null, "Cataclysm AoE"
            );
        };
    }

    public static int reactiveShieldForPhase(int bossPhase) {
        return switch (bossPhase) {
            case 1 -> REACTIVE_SHIELD_PHASE_1;
            case 2 -> REACTIVE_SHIELD_PHASE_2;
            default -> REACTIVE_SHIELD_PHASE_3;
        };
    }

    /**
     * Strength the Boss will gain at the start of its upcoming turn (Soft Enrage tick or Phase 3 activation),
     * so the Intent damage matches what is actually dealt.
     */
    public int pendingSoftEnrageStrength(CombatState state) {
        return pendingSoftEnrageStrength(state, null);
    }

    public int pendingSoftEnrageStrength(CombatState state, PlannedBossAction planned) {
        CombatantState boss = state.getBoss();
        boolean enrageTicks = boss.getFlags().isSoftEnrageActive()
                || state.getTurnNumber() > SOFT_ENRAGE_TURN_THRESHOLD
                || (planned != null && planned.triggersPhase3());
        return enrageTicks ? SOFT_ENRAGE_STRENGTH_PER_TURN : 0;
    }

    /**
     * Computes and attaches the displayable BossIntent (with Strength incl. pending Soft Enrage,
     * Enfeeble/Vulnerable applied, and Taunt target override).
     */
    public BossIntent computeIntent(CombatState state, CombatEngine engine) {
        PlannedBossAction planned = planNextAction(state);
        CombatantState boss = state.getBoss();

        int computedDamage = 0;
        if (planned.baseDamage() > 0) {
            int effectiveBase = planned.baseDamage() + pendingSoftEnrageStrength(state, planned);
            CombatantState sampleDefender = null;
            if (planned.targetRole() != null) {
                sampleDefender = state.getHero(planned.targetRole());
            } else {
                List<CombatantState> living = state.getLivingHeroes();
                if (!living.isEmpty()) {
                    sampleDefender = living.get(0);
                }
            }
            if (sampleDefender != null) {
                computedDamage = engine.computeOutgoingDamage(boss, sampleDefender, effectiveBase);
            } else {
                computedDamage = effectiveBase;
            }
        }

        BossIntent intent = new BossIntent(
                planned.type(),
                computedDamage,
                planned.shieldAmount(),
                planned.targetRole(),
                planned.description()
        );
        boss.setCurrentIntent(intent);
        return intent;
    }
}
