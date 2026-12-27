package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BossIntent;
import com.fanaz.tactical_combat.domain.BossIntentType;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CardTag;
import com.fanaz.tactical_combat.domain.CombatantFlagType;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.ElementalStance;
import com.fanaz.tactical_combat.domain.MarkState;
import com.fanaz.tactical_combat.domain.PendingDiscardChoice;
import com.fanaz.tactical_combat.domain.PendingLockChoice;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusStackMode;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TargetScope;
import com.fanaz.tactical_combat.domain.TurnPhase;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Core framework-light combat engine covering damage calculation, shield breaking,
 * Risky/Retaining shield resolution, Thorn reflection, EFFECTS_PHASE, turn/bonus-turn
 * sequencing, and Boss phases/AI.
 */
public class CombatEngine {

    public static final double MARK_MULTIPLIER = 2.0;
    public static final int MARK_1_SELF_HEAL_PCT = 60;
    public static final int MARK_2_TEAM_HEAL_PCT = 40;
    public static final double VULNERABLE_PCT = 0.25;
    public static final double ENFEEBLE_PCT = 0.25;
    public static final double BOSS_MISS_CHANCE = 0.20;
    public static final int EMPOWER_MAX_OWN_TURNS = 2;
    public static final int BONUS_TURN_WARNING_THRESHOLD = 3;
    public static final int COMBUSTION_AURA_STACKS_PER_DISCARD = 2;
    public static final int COMBUSTION_AURA_SAFE_DISCARDS = 3;
    public static final double STACK_EXPLODE_BURN_MULTIPLIER = 1.5;
    public static final int STACK_EXPLODE_FREEZE_STUN_THRESHOLD = 5;
    public static final int STACK_EXPLODE_ELECTRIC_DIVISOR = 3;

    private final DeckHandler deckHandler;
    private final BossAiPlanner bossAiPlanner;

    public CombatEngine() {
        this(new DeckHandler(), new BossAiPlanner());
    }

    public CombatEngine(DeckHandler deckHandler) {
        this(deckHandler, new BossAiPlanner());
    }

    public CombatEngine(DeckHandler deckHandler, BossAiPlanner bossAiPlanner) {
        this.deckHandler = Objects.requireNonNull(deckHandler, "deckHandler must not be null");
        this.bossAiPlanner = Objects.requireNonNull(bossAiPlanner, "bossAiPlanner must not be null");
    }

    public DeckHandler getDeckHandler() {
        return deckHandler;
    }

    public BossAiPlanner getBossAiPlanner() {
        return bossAiPlanner;
    }

    /**
     * Initializes combat at Turn 1, runs EFFECTS_PHASE, and advances to the first living hero's turn.
     */
    public void startCombat(CombatState state) {
        Objects.requireNonNull(state, "state must not be null");
        state.setTurnNumber(1);
        state.getBonusTurnQueue().clear();
        resolveEffectsPhase(state);
    }

    /**
     * Start-of-cycle EFFECTS_PHASE:
     * 1. Burn ticks on Boss (shield first, then HP) and decrements by 1.
     * 2. Freeze heals the lowest-HP living hero by stack count and decrements by 1.
     * 3. Remaining persistent stacks/debuffs (ELECTRIC, MARK, VULNERABLE, ENFEEBLE) decay by 1.
     * 4. Populates base cycle queue (BUFFER -> JUGGERNAUT -> MAGE -> BOSS), updates Boss Intent,
     *    and starts the first living hero's turn.
     */
    public void resolveEffectsPhase(CombatState state) {
        Objects.requireNonNull(state, "state must not be null");
        if (isCombatFinished(state)) {
            return;
        }

        state.setPhase(TurnPhase.EFFECTS_PHASE);
        state.setActiveActorRole(null);
        state.setBonusTurnsInCurrentCycle(0);

        CombatantState boss = state.getBoss();

        // 1. Burn DOT tick on Boss (hits shield first, then HP), then decrement by 1
        boss.getStatus(StatusType.BURN).ifPresent(burn -> {
            int burnDmg = burn.stacks();
            if (burnDmg > 0) {
                int absorbed = Math.min(boss.getShield(), burnDmg);
                boss.setShield(boss.getShield() - absorbed);
                int hpDmg = burnDmg - absorbed;
                boss.setHp(boss.getHp() - hpDmg);
                state.log("EFFECTS_PHASE: Burn dealt " + burnDmg + " damage to BOSS (shield: " + absorbed + ", HP: " + hpDmg + ")");
            }
            boss.putStatus(burn.decrementStacks());
            evaluateCombatOutcome(state);
        });

        if (isCombatFinished(state)) {
            return;
        }

        // 2. Freeze HoT tick: living ally with lowest HP% heals by Freeze stack count, then Freeze decrements by 1
        boss.getStatus(StatusType.FREEZE).ifPresent(freeze -> {
            int healAmount = freeze.stacks();
            if (healAmount > 0) {
                state.getLivingHeroes().stream()
                        .min(Comparator.comparingDouble((CombatantState h) -> (double) h.getHp() / h.getMaxHp())
                                .thenComparingInt(CombatantState::getHp))
                        .ifPresent(lowestHero -> applyHeal(state, lowestHero, healAmount));
            }
            boss.putStatus(freeze.decrementStacks());
        });

        // 3. Natural -1/turn decay on remaining persistent debuffs/stacks
        decayStatusByOne(boss, StatusType.ELECTRIC);
        MarkState currentMark = boss.getMarkState();
        if (currentMark.isActive()) {
            MarkState updatedMark = currentMark.decrementRemainingTurns();
            boss.setMarkState(updatedMark);
            if (!updatedMark.isActive()) {
                state.log("EFFECTS_PHASE: Mark expired on BOSS");
            }
        }
        decayStatusByOne(boss, StatusType.VULNERABLE);
        decayStatusByOne(boss, StatusType.ENFEEBLE);
        decayStatusByOne(boss, StatusType.MISS_CHANCE);

        for (CombatantState hero : state.getParty().values()) {
            decayStatusByOne(hero, StatusType.VULNERABLE);
            decayStatusByOne(hero, StatusType.ENFEEBLE);
        }

        evaluateCombatOutcome(state);
        if (isCombatFinished(state)) {
            return;
        }

        // 4. Populate base cycle queue: BUFFER -> JUGGERNAUT -> MAGE -> BOSS
        Deque<CombatRole> cycleQueue = state.getCycleQueue();
        cycleQueue.clear();
        cycleQueue.addLast(CombatRole.BUFFER);
        cycleQueue.addLast(CombatRole.JUGGERNAUT);
        cycleQueue.addLast(CombatRole.MAGE);
        cycleQueue.addLast(CombatRole.BOSS);

        // Roll planned Boss target for this cycle, lock the Boss action for the round, and compute Intent UI
        bossAiPlanner.rollPlannedTarget(state);
        bossAiPlanner.lockRoundAction(state);
        updateBossIntent(state);

        advanceToNextTurn(state);
    }

    /**
     * Queues a living hero for a FIFO bonus turn immediately ahead of Boss in the current cycle.
     */
    public void queueBonusTurn(CombatState state, CombatRole targetHeroRole) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(targetHeroRole, "targetHeroRole must not be null");
        ensureCombatActive(state);
        if (!targetHeroRole.isHero()) {
            throw new IllegalArgumentException("Only a hero can receive a bonus turn: " + targetHeroRole);
        }
        CombatantState hero = state.getHero(targetHeroRole);
        if (hero.isDead()) {
            throw new IllegalStateException("Cannot queue bonus turn for dead hero: " + targetHeroRole);
        }
        state.getBonusTurnQueue().addLast(targetHeroRole);
        state.log("Queued bonus turn for " + targetHeroRole);
    }

    /**
     * Recomputes and stores Boss's current Intent UI (action type, computed damage with
     * Strength/Enfeeble, and target locked to Juggernaut if Taunt is active).
     */
    public BossIntent updateBossIntent(CombatState state) {
        Objects.requireNonNull(state, "state must not be null");
        return bossAiPlanner.computeIntent(state, this);
    }

    /**
     * Damage formula (floored to int):
     * (base + empowerFlat + strengthFlat) * markMultiplier * (1 + vulnerablePct) * (1 - enfeeblePct)
     */
    public int computeOutgoingDamage(CombatantState attacker, CombatantState defender, int baseDamage) {
        return calculateOutgoingDamage(attacker, defender, baseDamage);
    }

    public static int calculateOutgoingDamage(CombatantState attacker, CombatantState defender, int baseDamage) {
        Objects.requireNonNull(attacker, "attacker must not be null");
        Objects.requireNonNull(defender, "defender must not be null");
        if (baseDamage < 0) {
            throw new IllegalArgumentException("baseDamage must not be negative");
        }

        int empowerFlat = attacker.getStatus(StatusType.EMPOWER)
                .map(StatusInstance::stacks)
                .orElse(0);
        int strengthFlat = attacker.getStatus(StatusType.STRENGTH)
                .map(StatusInstance::stacks)
                .orElse(0);

        boolean bufferMarkBonus = attacker.getRole() == CombatRole.BUFFER && defender.getMarkState().isActive();
        double markMultiplier = bufferMarkBonus ? MARK_MULTIPLIER : 1.0;
        double vulnerablePct = defender.hasStatus(StatusType.VULNERABLE) ? VULNERABLE_PCT : 0.0;
        double enfeeblePct = attacker.hasStatus(StatusType.ENFEEBLE) ? ENFEEBLE_PCT : 0.0;

        double raw = (baseDamage + empowerFlat + strengthFlat)
                * markMultiplier
                * (1.0 + vulnerablePct)
                * (1.0 - enfeeblePct);

        return Math.max(0, (int) Math.floor(raw));
    }

    /**
     * Deals damage from {@code attacker} (nullable for environmental/self-penalty damage) to {@code defender}.
     */
    public DamageResult applyDamage(
            CombatState state,
            CombatantState attacker,
            CombatantState defender,
            int baseDamage,
            boolean trueDamage
    ) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(defender, "defender must not be null");
        if (baseDamage < 0) {
            throw new IllegalArgumentException("baseDamage must not be negative");
        }

        if (trueDamage) {
            int hpBefore = defender.getHp();
            defender.setHp(hpBefore - baseDamage);
            int hpDamage = Math.max(0, hpBefore - defender.getHp());

            int thornReflected = maybeReflectThorn(attacker, defender);
            state.log(formatActor(attacker) + " dealt " + hpDamage + " true damage to " + defender.getRole());

            maybeTriggerElectricity(state, attacker, defender);
            evaluateCombatOutcome(state);

            return new DamageResult(baseDamage, 0, hpDamage, thornReflected, true, false, false);
        }

        Objects.requireNonNull(attacker, "attacker must not be null for non-true damage");

        // Explicit 2-Mark override for Buffer: compute 2x damage with modifiers first,
        // consume Buffer's Empower & reset all Mark state, leave Armor Piercer unconsumed,
        // and apply result as True Damage bypassing Boss shield.
        if (attacker.getRole() == CombatRole.BUFFER && defender.getMarkState().stacks() == MarkState.MAX_STACKS) {
            int outgoing = computeOutgoingDamage(attacker, defender, baseDamage);

            boolean empowerConsumed = attacker.hasStatus(StatusType.EMPOWER);
            if (empowerConsumed) {
                attacker.removeStatus(StatusType.EMPOWER);
            }
            defender.setMarkState(MarkState.NONE);

            int hpBefore = defender.getHp();
            defender.setHp(hpBefore - outgoing);
            int hpDamage = Math.max(0, hpBefore - defender.getHp());

            int thornReflected = maybeReflectThorn(attacker, defender);
            state.log(attacker.getRole() + " dealt " + outgoing + " true damage to " + defender.getRole()
                    + " via 2-Mark override (HP dmg: " + hpDamage + ", Mark reset)");

            maybeTriggerElectricity(state, attacker, defender);
            evaluateCombatOutcome(state);

            return new DamageResult(outgoing, 0, hpDamage, thornReflected, true, empowerConsumed, true);
        }

        // Armor Piercer converts a normal hit into True Damage without consuming Empower or Mark.
        if (defender.hasStatus(StatusType.ARMOR_PIERCED)) {
            StatusInstance remainingArmorPierced = defender.getStatus(StatusType.ARMOR_PIERCED)
                    .orElseThrow()
                    .decrementStacks();
            defender.putStatus(remainingArmorPierced);

            int hpBefore = defender.getHp();
            defender.setHp(hpBefore - baseDamage);
            int hpDamage = Math.max(0, hpBefore - defender.getHp());

            int thornReflected = maybeReflectThorn(attacker, defender);
            state.log(attacker.getRole() + " dealt " + hpDamage + " true damage to " + defender.getRole()
                    + " (Armor Piercer bypassed shield)");

            maybeTriggerElectricity(state, attacker, defender);
            evaluateCombatOutcome(state);

            return new DamageResult(baseDamage, 0, hpDamage, thornReflected, true, false, false);
        }

        int outgoing = computeOutgoingDamage(attacker, defender, baseDamage);

        boolean empowerConsumed = attacker.hasStatus(StatusType.EMPOWER);
        if (empowerConsumed) {
            attacker.removeStatus(StatusType.EMPOWER);
        }

        boolean markConsumed = false;
        int consumedMarkStacks = 0;
        if (attacker.getRole().isHero() && defender.getMarkState().isActive()) {
            consumedMarkStacks = defender.getMarkState().stacks();
            defender.setMarkState(MarkState.NONE);
            markConsumed = true;
        }

        int shieldAbsorbed = Math.min(defender.getShield(), outgoing);
        defender.setShield(defender.getShield() - shieldAbsorbed);

        int remaining = outgoing - shieldAbsorbed;
        int hpBefore = defender.getHp();
        defender.setHp(hpBefore - remaining);
        int hpDamage = Math.max(0, hpBefore - defender.getHp());

        int thornReflected = maybeReflectThorn(attacker, defender);

        state.log(attacker.getRole() + " dealt " + outgoing + " damage to " + defender.getRole()
                + " (shield absorbed: " + shieldAbsorbed + ", HP dmg: " + hpDamage
                + (markConsumed ? ", Mark(" + consumedMarkStacks + ") consumed" : "")
                + (thornReflected > 0 ? ", thorn reflected: " + thornReflected : "") + ")");

        if (markConsumed && attacker.getRole() != CombatRole.BUFFER) {
            if (consumedMarkStacks == 1) {
                int healAmount = (hpDamage * MARK_1_SELF_HEAL_PCT) / 100;
                if (healAmount > 0) {
                    applyHeal(state, attacker, healAmount);
                }
            } else if (consumedMarkStacks == MarkState.MAX_STACKS) {
                int healAmount = (hpDamage * MARK_2_TEAM_HEAL_PCT) / 100;
                if (healAmount > 0) {
                    for (CombatantState livingAlly : state.getLivingHeroes()) {
                        applyHeal(state, livingAlly, healAmount);
                    }
                }
            }
        }

        maybeTriggerElectricity(state, attacker, defender);
        evaluateCombatOutcome(state);

        return new DamageResult(outgoing, shieldAbsorbed, hpDamage, thornReflected, false, empowerConsumed, markConsumed);
    }

    public int applyShield(CombatState state, CombatantState target, int amount) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(target, "target must not be null");
        if (amount < 0) {
            throw new IllegalArgumentException("shield amount must not be negative");
        }
        if (target.isDead() || amount == 0) {
            return 0;
        }
        target.setShield(target.getShield() + amount);
        state.log(target.getRole() + " gained " + amount + " shield (total: " + target.getShield() + ")");
        return amount;
    }

    public int applyShieldShred(CombatState state, CombatantState target, int amount) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(target, "target must not be null");
        if (amount < 0) {
            throw new IllegalArgumentException("shred amount must not be negative");
        }
        int shredded = Math.min(target.getShield(), amount);
        target.setShield(target.getShield() - shredded);
        state.log("Shredded " + shredded + " shield from " + target.getRole()
                + " (remaining shield: " + target.getShield() + ")");
        return shredded;
    }

    public void applyStatus(
            CombatState state,
            CombatantState actor,
            CombatantState target,
            StatusType statusType,
            int stacks,
            StatusStackMode stackMode
    ) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(statusType, "statusType must not be null");
        Objects.requireNonNull(stackMode, "stackMode must not be null");
        if (stacks <= 0) {
            throw new IllegalArgumentException("stacks must be positive");
        }
        int existing = target.getStatus(statusType)
                .map(StatusInstance::stacks)
                .orElse(0);
        int updated = switch (stackMode) {
            case ADD -> existing + stacks;
            case REFRESH -> Math.max(existing, stacks);
        };
        target.putStatus(StatusInstance.ofStacks(statusType, updated));
        if (statusType == StatusType.COMBUSTION_AURA) {
            target.resetCombustionAuraDiscardsThisTurn();
        }
        state.log(formatActor(actor) + " applied " + statusType + " (" + stacks + ", " + stackMode
                + ") to " + target.getRole() + " (total: " + updated + ")");
    }

    public StatusType applyElementalStacks(
            CombatState state,
            CombatantState actor,
            CombatantState target,
            ElementalStance stance,
            int stacks
    ) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(target, "target must not be null");
        if (stacks <= 0) {
            throw new IllegalArgumentException("elemental stacks must be positive");
        }
        ElementalStance resolvedStance = (stance != null) ? stance : ElementalStance.BURN;
        StatusType statusType = statusTypeForStance(resolvedStance);
        applyStatus(state, actor, target, statusType, stacks, StatusStackMode.ADD);
        return statusType;
    }

    public int countPlayerCreatedStatuses(CombatState state) {
        return countActivePlayerCreatedStatuses(state);
    }

    public static int countActivePlayerCreatedStatuses(CombatState state) {
        Objects.requireNonNull(state, "state must not be null");
        Set<StatusType> uniqueStatuses = EnumSet.noneOf(StatusType.class);
        Set<CombatantFlagType> uniqueFlags = EnumSet.noneOf(CombatantFlagType.class);

        // Unique active player-applied debuffs/stacks on Boss (exclude Boss's own Strength / Soft Enrage)
        CombatantState boss = state.getBoss();
        for (StatusInstance status : boss.getStatuses().values()) {
            if (!status.isExpired() && status.type() != StatusType.STRENGTH) {
                uniqueStatuses.add(status.type());
            }
        }

        // Unique active player-created buffs and flags globally across living heroes (exclude Boss-applied hero debuffs)
        for (CombatantState hero : state.getLivingHeroes()) {
            for (StatusInstance status : hero.getStatuses().values()) {
                if (!status.isExpired() && !status.type().isDebuff()) {
                    if (status.type() == StatusType.TAUNT) {
                        uniqueFlags.add(CombatantFlagType.TAUNT);
                    } else {
                        uniqueStatuses.add(status.type());
                    }
                }
            }
            if (hero.getFlags().isTaunt()) {
                uniqueFlags.add(CombatantFlagType.TAUNT);
            }
            if (hero.getFlags().isRiskyShield()) {
                uniqueFlags.add(CombatantFlagType.RISKY_SHIELD);
            }
            if (hero.getFlags().isRetainingShield()) {
                uniqueFlags.add(CombatantFlagType.RETAINING_SHIELD);
            }
        }
        return uniqueStatuses.size() + uniqueFlags.size();
    }

    public static int roundHalfUpDiv2(int value) {
        if (value <= 0) {
            return 0;
        }
        return (value + 1) / 2;
    }

    public static StatusType statusTypeForStance(ElementalStance stance) {
        Objects.requireNonNull(stance, "stance must not be null");
        return switch (stance) {
            case BURN -> StatusType.BURN;
            case FREEZE -> StatusType.FREEZE;
            case ELECTRIC -> StatusType.ELECTRIC;
        };
    }

    public static boolean isCardCurrentlyPlayable(CombatantState actor, CardInstance card) {
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(card, "card must not be null");
        if (!card.isPlayable()) {
            return false;
        }
        if (actor.hasStatus(StatusType.COMBUSTION_AURA)
                && grantsStatus(card.effectSpec(), StatusType.COMBUSTION_AURA)) {
            return false;
        }
        return true;
    }

    /**
     * Explicitly discards a card from {@code actor}'s hand during combat.
     * Fires the card's own onDiscard hook FIRST, then active Combustion Aura triggers.
     * End-of-turn hand cleanup and 8-card hand-cap overflow do NOT call this method.
     */
    public DeckHandler.DiscardResult discardCardFromHand(
            CombatState state,
            CombatantState actor,
            String cardId
    ) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(cardId, "cardId must not be null");
        ensureCombatActive(state);
        if (actor.isDead()) {
            throw new IllegalStateException("Dead combatant cannot discard cards: " + actor.getRole());
        }

        DeckHandler.DiscardResult result = deckHandler.discardFromHandExplicitly(actor, cardId);
        CardInstance discarded = result.discardedCard();
        actor.incrementExplicitDiscardsThisTurn();
        state.log(actor.getRole() + " explicitly discarded " + discarded.name());

        // 1. Card's own onDiscard hook fires FIRST
        if (result.shouldTriggerOnDiscard() && !(discarded.onDiscardSpec() instanceof EffectSpec.None)) {
            boolean compositeTargetsBoss = containsBossTargetedEffect(discarded.onDiscardSpec());
            executeEffectSpec(state, actor, discarded, discarded.onDiscardSpec(), null, compositeTargetsBoss);
        }

        // 2. Combustion Aura triggers SECOND
        maybeTriggerCombustionAuraOnDiscard(state, actor);

        evaluateCombatOutcome(state);
        if (!isCombatFinished(state)) {
            updateBossIntent(state);
        }
        return result;
    }

    /**
     * Resolves an active {@link PendingDiscardChoice} by discarding the exact player-chosen card IDs.
     */
    public List<CardInstance> resolvePendingDiscard(
            CombatState state,
            CombatRole actorRole,
            List<String> cardIds
    ) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(actorRole, "actorRole must not be null");
        Objects.requireNonNull(cardIds, "cardIds must not be null");
        ensureCombatActive(state);
        if (state.hasPendingLockChoice()) {
            throw new IllegalStateException(
                    "Must resolve pending lock choice first (" + state.getPendingLockChoice().prompt() + ")"
            );
        }

        PendingDiscardChoice pending = state.getPendingDiscardChoice();
        if (pending == null) {
            throw new IllegalStateException("No pending discard choice to resolve");
        }
        if (pending.actorRole() != actorRole) {
            throw new IllegalStateException("Pending discard belongs to " + pending.actorRole() + ", not " + actorRole);
        }
        CombatantState actor = resolveCombatant(state, actorRole);
        if (actor.isDead()) {
            throw new IllegalStateException("Dead combatant cannot discard cards: " + actorRole);
        }
        if (cardIds.size() != pending.requiredCount()) {
            throw new IllegalArgumentException(
                    "Expected exactly " + pending.requiredCount() + " card(s) to discard, got " + cardIds.size()
            );
        }
        Set<String> uniqueIds = new HashSet<>(cardIds);
        if (uniqueIds.size() != cardIds.size()) {
            throw new IllegalArgumentException("Discard cardIds must not contain duplicates");
        }
        Set<String> handIds = actor.getHand().stream()
                .map(CardInstance::id)
                .collect(Collectors.toSet());
        for (String cardId : cardIds) {
            if (cardId == null || cardId.isBlank()) {
                throw new IllegalArgumentException("Discard cardId must not be blank");
            }
            if (!handIds.contains(cardId)) {
                throw new IllegalArgumentException("Card not in hand for discard: " + cardId);
            }
        }

        state.setPendingDiscardChoice(null);
        List<CardInstance> discardedCards = new ArrayList<>();

        for (String cardId : cardIds) {
            if (isCombatFinished(state) || actor.isDead()) {
                break;
            }
            DeckHandler.DiscardResult result = discardCardFromHand(state, actor, cardId);
            CardInstance discarded = result.discardedCard();
            discardedCards.add(discarded);

            if (pending.refundDiscardedCostAsEnergy() && actor.isAlive() && !isCombatFinished(state)) {
                int refund = Math.max(0, discarded.cost());
                if (refund > 0) {
                    actor.setEnergy(actor.getEnergy() + refund);
                    state.log(actor.getRole() + " gained +" + refund + " Energy from " + pending.sourceCardName()
                            + " (discarded " + discarded.name() + ", energy: " + actor.getEnergy() + ")");
                } else {
                    state.log(actor.getRole() + " gained +0 Energy from " + pending.sourceCardName()
                            + " (discarded " + discarded.name() + ")");
                }
            }
        }

        evaluateCombatOutcome(state);
        if (!isCombatFinished(state)) {
            updateBossIntent(state);
        }
        return discardedCards;
    }

    /**
     * Resolves an active {@link PendingLockChoice} by tagging the player-chosen playable hand cards as LOCKED
     * until end of turn (or until explicitly discarded).
     */
    public List<CardInstance> resolvePendingLock(
            CombatState state,
            CombatRole actorRole,
            List<String> cardIds
    ) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(actorRole, "actorRole must not be null");
        Objects.requireNonNull(cardIds, "cardIds must not be null");
        ensureCombatActive(state);
        if (state.hasPendingDiscardChoice()) {
            throw new IllegalStateException(
                    "Must resolve pending discard choice first (" + state.getPendingDiscardChoice().prompt() + ")"
            );
        }

        PendingLockChoice pending = state.getPendingLockChoice();
        if (pending == null) {
            throw new IllegalStateException("No pending lock choice to resolve");
        }
        if (pending.actorRole() != actorRole) {
            throw new IllegalStateException("Pending lock belongs to " + pending.actorRole() + ", not " + actorRole);
        }
        CombatantState actor = resolveCombatant(state, actorRole);
        if (actor.isDead()) {
            throw new IllegalStateException("Dead combatant cannot lock cards: " + actorRole);
        }
        if (cardIds.size() != pending.requiredCount()) {
            throw new IllegalArgumentException(
                    "Expected exactly " + pending.requiredCount() + " card(s) to lock, got " + cardIds.size()
            );
        }
        Set<String> uniqueIds = new HashSet<>(cardIds);
        if (uniqueIds.size() != cardIds.size()) {
            throw new IllegalArgumentException("Lock cardIds must not contain duplicates");
        }

        List<CardInstance> hand = actor.getHand();
        List<Integer> targetIndices = new ArrayList<>(cardIds.size());
        for (String cardId : cardIds) {
            if (cardId == null || cardId.isBlank()) {
                throw new IllegalArgumentException("Lock cardId must not be blank");
            }
            int foundIndex = -1;
            for (int i = 0; i < hand.size(); i++) {
                if (hand.get(i).id().equals(cardId)) {
                    foundIndex = i;
                    break;
                }
            }
            if (foundIndex < 0) {
                throw new IllegalArgumentException("Card not in hand for lock: " + cardId);
            }
            CardInstance candidate = hand.get(foundIndex);
            if (!isCardCurrentlyPlayable(actor, candidate)) {
                throw new IllegalArgumentException("Cannot lock unplayable or already locked card: " + candidate.name());
            }
            targetIndices.add(foundIndex);
        }

        state.setPendingLockChoice(null);
        List<CardInstance> lockedCards = new ArrayList<>(targetIndices.size());
        for (int idx : targetIndices) {
            CardInstance locked = hand.get(idx).withTag(CardTag.LOCKED);
            hand.set(idx, locked);
            lockedCards.add(locked);
            state.log(actor.getRole() + " locked " + locked.name() + " until end of turn");
        }

        evaluateCombatOutcome(state);
        if (!isCombatFinished(state)) {
            updateBossIntent(state);
        }
        return lockedCards;
    }

    public int applyHeal(CombatState state, CombatantState target, int amount) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(target, "target must not be null");
        if (amount < 0) {
            throw new IllegalArgumentException("heal amount must not be negative");
        }
        if (target.isDead() || amount == 0) {
            return 0;
        }
        int hpBefore = target.getHp();
        target.setHp(hpBefore + amount);
        int healed = target.getHp() - hpBefore;
        state.log(target.getRole() + " healed for " + healed + " HP (HP: " + target.getHp() + "/" + target.getMaxHp() + ")");
        return healed;
    }

    public void applyEmpower(CombatantState target, int flatBonus) {
        Objects.requireNonNull(target, "target must not be null");
        if (flatBonus <= 0) {
            throw new IllegalArgumentException("flatBonus must be positive");
        }
        int existing = target.getStatus(StatusType.EMPOWER)
                .map(StatusInstance::stacks)
                .orElse(0);
        target.putStatus(StatusInstance.ofTimed(StatusType.EMPOWER, existing + flatBonus, EMPOWER_MAX_OWN_TURNS));
    }

    public MarkState applyMark(CombatState state, CombatantState actor, CombatantState target, int stacks) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(target, "target must not be null");
        MarkState updated = target.getMarkState().applyStacks(stacks);
        target.setMarkState(updated);
        state.log(formatActor(actor) + " applied Mark (" + stacks + ") to " + target.getRole()
                + " (stacks: " + updated.stacks() + "/" + MarkState.MAX_STACKS
                + ", remainingTurns: " + updated.remainingTurns() + ")");
        return updated;
    }

    public void applyFlag(CombatState state, CombatantState target, CombatantFlagType flagType) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(flagType, "flagType must not be null");
        switch (flagType) {
            case TAUNT -> target.getFlags().setTaunt(true);
            case RISKY_SHIELD -> target.getFlags().setRiskyShield(true);
            case RETAINING_SHIELD -> target.getFlags().setRetainingShield(true);
        }
        state.log(target.getRole() + " activated " + flagType);
    }

    public void executePlayCard(CombatState state, CombatRole actorRole, String cardId, CombatRole targetRole) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(actorRole, "actorRole must not be null");
        Objects.requireNonNull(cardId, "cardId must not be null");

        ensureCombatActive(state);
        ensureNoPendingChoice(state);
        CombatantState actor = resolveCombatant(state, actorRole);
        if (actor.isDead()) {
            throw new IllegalStateException("Dead combatant cannot play cards: " + actorRole);
        }

        CardInstance card = actor.getHand().stream()
                .filter(c -> c.id().equals(cardId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Card not in hand: " + cardId));

        if (!card.isPlayable()) {
            throw new IllegalStateException("Card is not playable: " + card.name());
        }
        if (!isCardCurrentlyPlayable(actor, card)) {
            throw new IllegalStateException("Card is not playable while Combustion Aura is active: " + card.name());
        }
        if (actor.getEnergy() < card.cost()) {
            throw new IllegalStateException("Insufficient energy to play " + card.name()
                    + " (need " + card.cost() + ", have " + actor.getEnergy() + ")");
        }

        boolean compositeTargetsBoss = containsBossTargetedEffect(card.effectSpec());
        validateEffectTargets(state, actor, card.effectSpec(), targetRole, compositeTargetsBoss);

        actor.setEnergy(actor.getEnergy() - card.cost());
        actor.getHand().remove(card);

        executeEffectSpec(state, actor, card, card.effectSpec(), targetRole, compositeTargetsBoss);

        deckHandler.movePlayedCardAfterResolution(actor, card);
        evaluateCombatOutcome(state);
        if (!isCombatFinished(state)) {
            updateBossIntent(state);
        }
    }

    private void executeEffectSpec(
            CombatState state,
            CombatantState actor,
            CardInstance card,
            EffectSpec effectSpec,
            CombatRole targetRole,
            boolean compositeTargetsBoss
    ) {
        switch (effectSpec) {
            case EffectSpec.DealDamage(int baseDamage, boolean trueDamage) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyDamage(state, actor, target, baseDamage, trueDamage);
            }
            case EffectSpec.GainShield(int amount, TargetScope ignoredScope) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyShield(state, target, amount);
            }
            case EffectSpec.ShredShield(int amount) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyShieldShred(state, target, amount);
            }
            case EffectSpec.Heal(int amount) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyHeal(state, target, amount);
            }
            case EffectSpec.ApplyEmpower(int flatBonus) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyEmpower(target, flatBonus);
                int totalEmpower = target.getStatus(StatusType.EMPOWER)
                        .map(StatusInstance::stacks)
                        .orElse(0);
                state.log(actor.getRole() + " applied +" + flatBonus + " Empower to " + target.getRole()
                        + " (total: +" + totalEmpower + ", max turns: " + EMPOWER_MAX_OWN_TURNS + ")");
            }
            case EffectSpec.ApplyMark(int stacks) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyMark(state, actor, target, stacks);
            }
            case EffectSpec.ApplyStatus(
                    StatusType statusType,
                    int stacks,
                    StatusStackMode stackMode,
                    TargetScope ignoredScope
            ) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyStatus(state, actor, target, statusType, stacks, stackMode);
                if (statusType == StatusType.COMBUSTION_AURA) {
                    ElementalStance auraStance = (card.stance() != null) ? card.stance() : ElementalStance.BURN;
                    target.setCombustionAuraStance(auraStance);
                    state.log(target.getRole() + " locked Combustion Aura element to " + auraStance);
                }
            }
            case EffectSpec.ApplyActiveStanceStacks(int stacks) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyElementalStacks(state, actor, target, card.stance(), stacks);
            }
            case EffectSpec.GrantEnergy(int amount, TargetScope ignoredScope) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                if (amount > 0) {
                    if (target.getRole() == actor.getRole()) {
                        target.setEnergy(target.getEnergy() + amount);
                        state.log(actor.getRole() + " gained +" + amount + " Energy immediately (energy: "
                                + target.getEnergy() + ")");
                    } else {
                        target.addPendingBonusEnergy(amount);
                        state.log(actor.getRole() + " queued +" + amount + " Energy for " + target.getRole()
                                + "'s next turn (pending: " + target.getPendingBonusEnergy() + ")");
                    }
                }
            }
            case EffectSpec.MultiplyEnergyFromStatuses ignored -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                int distinctCount = countPlayerCreatedStatuses(state);
                int energyGain = roundHalfUpDiv2(distinctCount);
                if (energyGain > 0) {
                    target.setEnergy(target.getEnergy() + energyGain);
                }
                state.log(actor.getRole() + " gained +" + energyGain + " Energy from " + card.name()
                        + " (distinct player-created statuses: " + distinctCount
                        + ", energy: " + target.getEnergy() + ")");
            }
            case EffectSpec.DrawCards(int count, TargetScope ignoredScope) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                if (count > 0) {
                    if (target.getRole() == actor.getRole()) {
                        DeckHandler.DrawResult drawResult = deckHandler.drawCards(target, count);
                        state.log(actor.getRole() + " drew " + drawResult.drawnToHand().size()
                                + " card(s) (overflow: " + drawResult.overflowedToDiscard().size() + ")");
                    } else {
                        target.addPendingBonusDraw(count);
                        state.log(actor.getRole() + " queued +" + count + " card draw for " + target.getRole()
                                + "'s next turn (pending: " + target.getPendingBonusDraw() + ")");
                    }
                }
            }
            case EffectSpec.DiscardCards(int count, boolean refundDiscardedCostAsEnergy) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                int effectiveCount = Math.min(count, target.getHand().size());
                if (effectiveCount > 0) {
                    PendingDiscardChoice pending = new PendingDiscardChoice(
                            target.getRole(),
                            effectiveCount,
                            card.name(),
                            refundDiscardedCostAsEnergy
                    );
                    state.setPendingDiscardChoice(pending);
                    state.log(target.getRole() + " must choose " + effectiveCount
                            + " card(s) to discard (" + card.name() + ")");
                } else {
                    state.log(target.getRole() + " has no cards in hand to discard (" + card.name() + ")");
                }
            }
            case EffectSpec.LockCards(int count) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                int eligibleCount = (int) target.getHand().stream()
                        .filter(c -> isCardCurrentlyPlayable(target, c))
                        .count();
                int effectiveCount = Math.min(count, eligibleCount);
                if (effectiveCount > 0) {
                    PendingLockChoice pending = new PendingLockChoice(
                            target.getRole(),
                            effectiveCount,
                            card.name()
                    );
                    state.setPendingLockChoice(pending);
                    state.log(target.getRole() + " must choose " + effectiveCount
                            + " playable card(s) to lock (" + card.name() + ")");
                } else {
                    state.log(target.getRole() + " has no playable cards in hand to lock (" + card.name() + ")");
                }
            }
            case EffectSpec.ReturnDiscardedCardToTopOfDrawPile ignored -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                target.getDiscardPile().remove(card);
                target.getDrawPile().add(0, card);
                state.log(target.getRole() + " returned " + card.name() + " to top of draw pile");
            }
            case EffectSpec.StackExplode ignored -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                ElementalStance stance = (card.stance() != null) ? card.stance() : ElementalStance.BURN;
                switch (stance) {
                    case BURN -> {
                        int burnStacks = target.getStatus(StatusType.BURN)
                                .map(StatusInstance::stacks)
                                .orElse(0);
                        target.removeStatus(StatusType.BURN);
                        int explosionDamage = (int) Math.floor(burnStacks * STACK_EXPLODE_BURN_MULTIPLIER);
                        if (explosionDamage > 0) {
                            // Unique true damage: bypasses shield, ignores Empower/Mark/Vulnerable/Enfeeble/ArmorPiercer,
                            // and does not trigger ELECTRIC (attacker = null).
                            applyDamage(state, null, target, explosionDamage, true);
                        }
                        state.log(actor.getRole() + " exploded " + burnStacks + " BURN stack(s) on "
                                + target.getRole() + " for " + explosionDamage + " true damage (BURN reset to 0)");
                    }
                    case FREEZE -> {
                        int freezeStacks = target.getStatus(StatusType.FREEZE)
                                .map(StatusInstance::stacks)
                                .orElse(0);
                        target.removeStatus(StatusType.FREEZE);
                        if (freezeStacks >= STACK_EXPLODE_FREEZE_STUN_THRESHOLD) {
                            applyStatus(state, actor, target, StatusType.STUN, 1, StatusStackMode.REFRESH);
                            state.log(actor.getRole() + " exploded " + freezeStacks
                                    + " FREEZE stack(s) on " + target.getRole() + " -> STUNNED (FREEZE reset to 0)");
                        } else {
                            state.log(actor.getRole() + " exploded " + freezeStacks
                                    + " FREEZE stack(s) on " + target.getRole()
                                    + " (< " + STACK_EXPLODE_FREEZE_STUN_THRESHOLD + ", no Stun; FREEZE reset to 0)");
                        }
                    }
                    case ELECTRIC -> {
                        int electricStacks = target.getStatus(StatusType.ELECTRIC)
                                .map(StatusInstance::stacks)
                                .orElse(0);
                        target.removeStatus(StatusType.ELECTRIC);
                        int triggers = electricStacks / STACK_EXPLODE_ELECTRIC_DIVISOR;
                        if (triggers > 0) {
                            actor.setEnergy(actor.getEnergy() + triggers);
                            DeckHandler.DrawResult drawResult = deckHandler.drawCards(actor, triggers);
                            state.log(actor.getRole() + " exploded " + electricStacks
                                    + " ELECTRIC stack(s) -> +" + triggers + " Energy & drew "
                                    + drawResult.drawnToHand().size() + " card(s) (overflow: "
                                    + drawResult.overflowedToDiscard().size() + "; ELECTRIC reset to 0)");
                        } else {
                            state.log(actor.getRole() + " exploded " + electricStacks
                                    + " ELECTRIC stack(s) (< " + STACK_EXPLODE_ELECTRIC_DIVISOR
                                    + ", +0 Energy/draw; ELECTRIC reset to 0)");
                        }
                    }
                }
            }
            case EffectSpec.DiscardFinisher(int baseDamage, int damagePerDiscard) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                int discardsThisTurn = actor.getExplicitDiscardsThisTurn();
                int scaledBaseDamage = baseDamage + (damagePerDiscard * discardsThisTurn);
                applyDamage(state, actor, target, scaledBaseDamage, false);
            }
            case EffectSpec.QueueBonusTurn(int turns) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                for (int i = 0; i < turns; i++) {
                    queueBonusTurn(state, target.getRole());
                }
            }
            case EffectSpec.SetFlag(CombatantFlagType flagType) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                applyFlag(state, target, flagType);
            }
            case EffectSpec.SwitchStance(ElementalStance stance) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                List<CardInstance> hand = target.getHand();
                int switchedCount = 0;
                for (int i = 0; i < hand.size(); i++) {
                    CardInstance handCard = hand.get(i);
                    if (handCard.hasStance()) {
                        hand.set(i, handCard.withStance(stance));
                        switchedCount++;
                    }
                }
                state.log(target.getRole() + " switched " + switchedCount
                        + " elemental card(s) in hand to " + stance + " stance");
            }
            case EffectSpec.ConvertShieldToEmpower(int shieldPerEmpower, int minimumEmpower) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                int consumedShield = target.getShield();
                target.setShield(0);
                int empowerGain = Math.max(minimumEmpower, consumedShield / shieldPerEmpower);
                if (empowerGain > 0) {
                    applyEmpower(target, empowerGain);
                    int totalEmpower = target.getStatus(StatusType.EMPOWER)
                            .map(StatusInstance::stacks)
                            .orElse(0);
                    state.log(actor.getRole() + " shattered " + consumedShield + " shield to gain +"
                            + empowerGain + " Empower (total: +" + totalEmpower
                            + ", max turns: " + EMPOWER_MAX_OWN_TURNS + ")");
                } else {
                    state.log(actor.getRole() + " shattered " + consumedShield + " shield (gained 0 Empower)");
                }
            }
            case EffectSpec.DealDamageAndApplyStatusIfExceeds(
                    int baseDamage,
                    int damageThreshold,
                    StatusType statusType,
                    int stacks,
                    StatusStackMode stackMode
            ) -> {
                CombatantState target = resolveAndValidateCardTarget(
                        state, actor, effectSpec, targetRole, compositeTargetsBoss);
                DamageResult damageResult = applyDamage(state, actor, target, baseDamage, false);
                if (!isCombatFinished(state) && damageResult.hpDamage() > damageThreshold) {
                    applyStatus(state, actor, target, statusType, stacks, stackMode);
                }
            }
            case EffectSpec.Composite(List<EffectSpec> effects) -> {
                for (EffectSpec subEffect : effects) {
                    if (isCombatFinished(state)) {
                        break;
                    }
                    executeEffectSpec(state, actor, card, subEffect, targetRole, compositeTargetsBoss);
                }
            }
            case EffectSpec.None ignored -> {
                // no-op
            }
            case EffectSpec.Placeholder placeholder ->
                    state.log(actor.getRole() + " played placeholder card " + card.name()
                            + ": " + placeholder.description());
        }
    }

    public DamageResult resolveBossBasicAttack(CombatState state, CombatRole intendedTargetRole, int baseDamage) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(intendedTargetRole, "intendedTargetRole must not be null");
        ensureCombatActive(state);

        CombatantState target = resolveBossSingleTarget(state, intendedTargetRole);
        if (rollBossMiss(state, target)) {
            return new DamageResult(0, 0, 0, 0, false, false, false);
        }
        return applyDamage(state, state.getBoss(), target, baseDamage, false);
    }

    public int resolveBossBasicShield(CombatState state, int shieldAmount) {
        Objects.requireNonNull(state, "state must not be null");
        ensureCombatActive(state);
        return applyShield(state, state.getBoss(), shieldAmount);
    }

    /**
     * Executes the Boss's turn following CONTEXT.md Section 6:
     * 1. Resets Boss shield to 0 at start of Boss turn.
     * 2. Applies Soft Enrage (+2 Strength/turn) if active or turn > 15.
     * 3. Executes Boss Decision Order (Stun -> One-shot P2/P3 -> Reactive Shield -> Rotating Script).
     * 4. Resolves post-Boss hero shields (Risky -> Retain -> reset) and clears Taunt.
     * 5. If combat continues, increments turnNumber and starts next EFFECTS_PHASE.
     */
    public void resolveBossTurn(CombatState state) {
        Objects.requireNonNull(state, "state must not be null");
        ensureCombatActive(state);

        CombatantState boss = state.getBoss();

        // 1. Boss shield decays to 0 at start of Boss turn
        boss.setShield(0);

        // 2. Soft Enrage tick if already active or past turn 15
        boolean strengthGrantedThisTurn = false;
        if (boss.getFlags().isSoftEnrageActive()
                || state.getTurnNumber() > BossAiPlanner.SOFT_ENRAGE_TURN_THRESHOLD) {
            boss.getFlags().setSoftEnrageActive(true);
            addStrength(boss, BossAiPlanner.SOFT_ENRAGE_STRENGTH_PER_TURN);
            strengthGrantedThisTurn = true;
            state.log("BOSS Soft Enrage: gained +" + BossAiPlanner.SOFT_ENRAGE_STRENGTH_PER_TURN + " Strength");
        }

        // 3. Plan & execute Boss action per Decision Order
        BossAiPlanner.PlannedBossAction action = bossAiPlanner.planNextAction(state);

        if (action.type() == BossIntentType.STUNNED) {
            boss.removeStatus(StatusType.STUN);
            state.log("BOSS is Stunned and skips its turn (Stun cleared)");
        } else {
            if (action.triggersPhase3()) {
                boss.getFlags().setPhase3Triggered(true);
                boss.getFlags().setPhase2Triggered(true);
                boss.setBossPhase(3);
                boss.getFlags().setSoftEnrageActive(true);
                state.setBossActionIndex(0);
                if (!strengthGrantedThisTurn) {
                    addStrength(boss, BossAiPlanner.SOFT_ENRAGE_STRENGTH_PER_TURN);
                    state.log("BOSS entered Phase 3 (Soft Enrage activated: +"
                            + BossAiPlanner.SOFT_ENRAGE_STRENGTH_PER_TURN + " Strength)");
                } else {
                    state.log("BOSS entered Phase 3");
                }
            } else if (action.triggersPhase2()) {
                boss.getFlags().setPhase2Triggered(true);
                boss.setBossPhase(2);
                state.setBossActionIndex(0);
                state.log("BOSS entered Phase 2");
            }

            switch (action.type()) {
                case SINGLE_ATTACK -> {
                    CombatRole targetRole = bossAiPlanner.resolveEffectiveSingleTarget(state);
                    if (targetRole != null) {
                        CombatantState target = state.getHero(targetRole);
                        if (!rollBossMiss(state, target)) {
                            applyDamage(state, boss, target, action.baseDamage(), false);
                        }
                    }
                }
                case AOE_ATTACK -> {
                    List<CombatantState> livingHeroes = state.getLivingHeroes();
                    for (CombatantState hero : livingHeroes) {
                        if (isCombatFinished(state)) {
                            break;
                        }
                        if (rollBossMiss(state, hero)) {
                            continue;
                        }
                        applyDamage(state, boss, hero, action.baseDamage(), false);
                        if (action.appliesEnfeebleToAll() && hero.isAlive()) {
                            int existing = hero.getStatus(StatusType.ENFEEBLE)
                                    .map(StatusInstance::stacks)
                                    .orElse(0);
                            hero.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, existing + 1));
                        }
                    }
                }
                case SHIELD, BUFF, DEBUFF, STUNNED -> {
                    // Shield is applied below after any attack; other types reserved or handled above
                }
            }

            // Hybrid Attack + Shield turns (and pure shield turns): attack resolves first, then Boss gains shield
            if (!isCombatFinished(state) && action.shieldAmount() > 0 && boss.isAlive()) {
                applyShield(state, boss, action.shieldAmount());
            }

            if (action.advancesRotation()) {
                state.setBossActionIndex(state.getBossActionIndex() + 1);
            }
        }

        // Round's locked action has been consumed (or skipped via Stun); next round locks a fresh one
        state.setLockedBossPlan(null);

        // 4. Post-Boss hero shield resolution & Taunt cleanup
        cleanupAfterBossTurn(state);

        // 5. Advance to next cycle if combat is still active
        if (!isCombatFinished(state)) {
            state.setTurnNumber(state.getTurnNumber() + 1);
            resolveEffectsPhase(state);
        }
    }

    public PostBossShieldResult resolvePostBossShields(CombatState state, CombatantState hero) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(hero, "hero must not be null");

        int riskyTrueDamage = 0;
        if (hero.getFlags().isRiskyShield()) {
            int remainingShield = hero.getShield();
            hero.getFlags().setRiskyShield(false);
            if (remainingShield > 0 && hero.isAlive()) {
                DamageResult penalty = applyDamage(state, null, hero, remainingShield, true);
                riskyTrueDamage = penalty.hpDamage();
            }
        }

        int carriedOverShield = 0;
        int expiredShield = 0;
        if (hero.getFlags().isRetainingShield()) {
            carriedOverShield = hero.getShield();
            hero.getFlags().setRetainingShield(false);
        } else {
            expiredShield = hero.getShield();
            hero.setShield(0);
        }

        evaluateCombatOutcome(state);
        return new PostBossShieldResult(riskyTrueDamage, carriedOverShield, expiredShield);
    }

    /**
     * Manual End Turn for a combatant.
     * - Hero: discards non-RETAIN cards, ticks unconsumed Empower (-1 own turn), and if a turn cycle
     *   is active, advances to the next living hero / FIFO bonus turn, stopping at BOSS_TURN for
     *   explicit resolveBossTurn().
     * - Boss: performs post-Boss hero shield resolution and clears Taunt.
     */
    public void endTurn(CombatState state, CombatRole actorRole) {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(actorRole, "actorRole must not be null");

        if (isCombatFinished(state)) {
            return;
        }

        if (actorRole.isHero()) {
            ensureNoPendingChoice(state);
            CombatantState hero = state.getHero(actorRole);
            deckHandler.discardHandAtTurnEnd(hero);

            hero.getStatus(StatusType.EMPOWER).ifPresent(empower -> {
                StatusInstance updated = empower.decrementRemainingTurns();
                hero.putStatus(updated);
            });

            if (hero.hasStatus(StatusType.COMBUSTION_AURA)) {
                hero.removeStatus(StatusType.COMBUSTION_AURA);
                hero.setCombustionAuraStance(null);
                hero.resetCombustionAuraDiscardsThisTurn();
                state.log(actorRole + "'s Combustion Aura faded at end of turn");
            }
            hero.resetExplicitDiscardsThisTurn();

            state.log(actorRole + " ended turn");

            if (!state.getCycleQueue().isEmpty() || !state.getBonusTurnQueue().isEmpty()) {
                advanceToNextTurn(state);
            }
        } else {
            cleanupAfterBossTurn(state);
        }
    }

    public void evaluateCombatOutcome(CombatState state) {
        if (state.isBossDefeated()) {
            state.setPhase(TurnPhase.VICTORY);
            state.getBoss().setCurrentIntent(null);
            state.setPendingDiscardChoice(null);
            state.setPendingLockChoice(null);
        } else if (state.isPartyWiped()) {
            state.setPhase(TurnPhase.DEFEAT);
            state.getBoss().setCurrentIntent(null);
            state.setPendingDiscardChoice(null);
            state.setPendingLockChoice(null);
        }
    }

    public boolean isCombatFinished(CombatState state) {
        return state.getPhase() == TurnPhase.VICTORY || state.getPhase() == TurnPhase.DEFEAT;
    }

    private void advanceToNextTurn(CombatState state) {
        evaluateCombatOutcome(state);
        if (isCombatFinished(state)) {
            return;
        }

        Deque<CombatRole> cycleQueue = state.getCycleQueue();
        Deque<CombatRole> bonusQueue = state.getBonusTurnQueue();

        // Advance through remaining base-cycle heroes first
        while (!cycleQueue.isEmpty() && cycleQueue.peekFirst().isHero()) {
            CombatRole nextHeroRole = cycleQueue.pollFirst();
            CombatantState hero = state.getHero(nextHeroRole);
            if (hero.isAlive()) {
                startHeroTurn(state, hero, turnPhaseForHero(nextHeroRole));
                updateBossIntent(state);
                return;
            }
            state.log("Skipped dead hero turn: " + nextHeroRole);
        }

        // Before Boss acts, drain FIFO bonusTurnQueue
        while (!bonusQueue.isEmpty()) {
            CombatRole bonusHeroRole = bonusQueue.pollFirst();
            CombatantState bonusHero = state.getHero(bonusHeroRole);
            if (bonusHero.isAlive()) {
                int count = state.getBonusTurnsInCurrentCycle() + 1;
                state.setBonusTurnsInCurrentCycle(count);
                if (count >= BONUS_TURN_WARNING_THRESHOLD) {
                    state.log("[WARNING] Long bonus-turn chain detected (" + count + " bonus turns in cycle "
                            + state.getTurnNumber() + ")");
                }
                startHeroTurn(state, bonusHero, TurnPhase.BONUS_TURN);
                updateBossIntent(state);
                return;
            }
            state.log("Skipped dead hero bonus turn: " + bonusHeroRole);
        }

        // Finally, stop at BOSS_TURN for explicit resolveBossTurn()
        if (!cycleQueue.isEmpty() && cycleQueue.peekFirst() == CombatRole.BOSS) {
            cycleQueue.pollFirst();
            state.setPhase(TurnPhase.BOSS_TURN);
            state.setActiveActorRole(CombatRole.BOSS);
            updateBossIntent(state);
            state.log("Transitioned to BOSS_TURN");
        }
    }

    private void startHeroTurn(CombatState state, CombatantState hero, TurnPhase phase) {
        state.setPhase(phase);
        state.setActiveActorRole(hero.getRole());
        hero.resetExplicitDiscardsThisTurn();
        hero.resetEnergyForTurn();
        int bonusEnergy = hero.consumePendingBonusEnergy();
        if (bonusEnergy > 0) {
            hero.setEnergy(hero.getEnergy() + bonusEnergy);
        }
        int bonusDraw = hero.consumePendingBonusDraw();
        deckHandler.drawCards(hero, DeckHandler.TURN_DRAW_COUNT + bonusDraw);
        state.log("Started " + phase + " for " + hero.getRole()
                + " (energy: " + hero.getEnergy() + ", hand: " + hero.getHand().size()
                + (bonusEnergy > 0 ? ", bonusEnergy: +" + bonusEnergy : "")
                + (bonusDraw > 0 ? ", bonusDraw: +" + bonusDraw : "") + ")");
    }

    private TurnPhase turnPhaseForHero(CombatRole role) {
        return switch (role) {
            case JUGGERNAUT -> TurnPhase.JUGGERNAUT_TURN;
            case MAGE -> TurnPhase.MAGE_TURN;
            case BUFFER -> TurnPhase.BUFFER_TURN;
            case BOSS -> TurnPhase.BOSS_TURN;
        };
    }

    private void cleanupAfterBossTurn(CombatState state) {
        for (CombatantState hero : state.getParty().values()) {
            if (hero.isAlive()) {
                resolvePostBossShields(state, hero);
            } else {
                hero.setShield(0);
                hero.consumePendingBonusEnergy();
                hero.consumePendingBonusDraw();
                hero.getFlags().setRiskyShield(false);
                hero.getFlags().setRetainingShield(false);
            }
            hero.getFlags().setTaunt(false);
            hero.removeStatus(StatusType.THORN);
            hero.removeStatus(StatusType.COMBUSTION_AURA);
            hero.setCombustionAuraStance(null);
            hero.resetCombustionAuraDiscardsThisTurn();
            hero.resetExplicitDiscardsThisTurn();
        }
        evaluateCombatOutcome(state);
        state.log("BOSS ended turn");
    }

    private void decayStatusByOne(CombatantState target, StatusType type) {
        target.getStatus(type).ifPresent(status -> target.putStatus(status.decrementStacks()));
    }

    private void addStrength(CombatantState target, int delta) {
        int existing = target.getStatus(StatusType.STRENGTH)
                .map(StatusInstance::stacks)
                .orElse(0);
        target.putStatus(StatusInstance.ofStacks(StatusType.STRENGTH, existing + delta));
    }

    private int maybeTriggerElectricity(CombatState state, CombatantState attacker, CombatantState defender) {
        if (attacker == null || !attacker.getRole().isHero() || defender.getRole() != CombatRole.BOSS) {
            return 0;
        }
        if (defender.isDead() || !defender.hasStatus(StatusType.ELECTRIC)) {
            return 0;
        }
        int electricDamage = defender.getStatus(StatusType.ELECTRIC).orElseThrow().stacks();
        if (electricDamage <= 0) {
            return 0;
        }

        int shieldAbsorbed = Math.min(defender.getShield(), electricDamage);
        defender.setShield(defender.getShield() - shieldAbsorbed);
        int hpBefore = defender.getHp();
        defender.setHp(hpBefore - (electricDamage - shieldAbsorbed));
        int hpDamage = Math.max(0, hpBefore - defender.getHp());

        state.log("ELECTRIC triggered on " + defender.getRole() + " from " + attacker.getRole()
                + "'s hit for " + electricDamage + " damage (shield absorbed: " + shieldAbsorbed
                + ", HP dmg: " + hpDamage + ")");
        return electricDamage;
    }

    private int maybeReflectThorn(CombatantState attacker, CombatantState defender) {
        if (attacker == null || attacker == defender) {
            return 0;
        }
        if (defender.getRole() != CombatRole.JUGGERNAUT || !defender.hasStatus(StatusType.THORN)) {
            return 0;
        }
        int thornDamage = defender.getStatus(StatusType.THORN).orElseThrow().stacks();
        if (thornDamage <= 0) {
            return 0;
        }

        int shieldAbsorbed = Math.min(attacker.getShield(), thornDamage);
        attacker.setShield(attacker.getShield() - shieldAbsorbed);
        int remaining = thornDamage - shieldAbsorbed;
        attacker.setHp(attacker.getHp() - remaining);
        return thornDamage;
    }

    private boolean rollBossMiss(CombatState state, CombatantState target) {
        CombatantState boss = state.getBoss();
        if (boss.hasStatus(StatusType.MISS_CHANCE) && bossAiPlanner.rollChance(BOSS_MISS_CHANCE)) {
            state.log("BOSS missed " + target.getRole() + " (Miss Chance)");
            return true;
        }
        return false;
    }

    private CombatantState resolveBossSingleTarget(CombatState state, CombatRole intendedTargetRole) {
        CombatantState jugg = state.getParty().get(CombatRole.JUGGERNAUT);
        if (jugg != null && jugg.isAlive() && jugg.getFlags().isTaunt()) {
            return jugg;
        }
        return state.getHero(intendedTargetRole);
    }

    private void maybeTriggerCombustionAuraOnDiscard(CombatState state, CombatantState actor) {
        if (!actor.hasStatus(StatusType.COMBUSTION_AURA) || isCombatFinished(state)) {
            return;
        }
        int discardNumber = actor.incrementCombustionAuraDiscardsThisTurn();
        CombatantState boss = state.getBoss();
        if (boss.isAlive()) {
            StatusType appliedType = applyElementalStacks(
                    state, actor, boss, actor.getCombustionAuraStance(), COMBUSTION_AURA_STACKS_PER_DISCARD
            );
            state.log("Combustion Aura triggered on discard #" + discardNumber + ": applied +"
                    + COMBUSTION_AURA_STACKS_PER_DISCARD + " " + appliedType + " to BOSS");
        }

        if (discardNumber > COMBUSTION_AURA_SAFE_DISCARDS && actor.isAlive() && !isCombatFinished(state)) {
            int recoilDamage = discardNumber - 1;
            state.log("Combustion Aura overheat on discard #" + discardNumber + ": "
                    + actor.getRole() + " takes " + recoilDamage + " true damage");
            applyDamage(state, null, actor, recoilDamage, true);
        }
    }

    private static boolean grantsStatus(EffectSpec effectSpec, StatusType targetStatus) {
        return switch (effectSpec) {
            case EffectSpec.ApplyStatus(StatusType statusType, int ignoredStacks, StatusStackMode ignoredMode, TargetScope ignoredScope) ->
                    statusType == targetStatus;
            case EffectSpec.Composite(List<EffectSpec> effects) ->
                    effects.stream().anyMatch(sub -> grantsStatus(sub, targetStatus));
            default -> false;
        };
    }

    private static boolean containsBossTargetedEffect(EffectSpec effectSpec) {
        return switch (effectSpec) {
            case EffectSpec.DealDamage ignored -> true;
            case EffectSpec.ShredShield ignored -> true;
            case EffectSpec.ApplyMark ignored -> true;
            case EffectSpec.ApplyActiveStanceStacks ignored -> true;
            case EffectSpec.StackExplode ignored -> true;
            case EffectSpec.DiscardFinisher ignored -> true;
            case EffectSpec.DealDamageAndApplyStatusIfExceeds ignored -> true;
            case EffectSpec.ApplyStatus(StatusType statusType, int ignoredStacks, StatusStackMode ignoredMode, TargetScope ignoredScope) ->
                    statusType.isDebuff();
            case EffectSpec.Composite(List<EffectSpec> effects) ->
                    effects.stream().anyMatch(CombatEngine::containsBossTargetedEffect);
            default -> false;
        };
    }

    private void validateEffectTargets(
            CombatState state,
            CombatantState actor,
            EffectSpec effectSpec,
            CombatRole targetRole,
            boolean compositeTargetsBoss
    ) {
        if (effectSpec instanceof EffectSpec.Composite(List<EffectSpec> effects)) {
            for (EffectSpec subEffect : effects) {
                validateEffectTargets(state, actor, subEffect, targetRole, compositeTargetsBoss);
            }
            return;
        }
        resolveAndValidateCardTarget(state, actor, effectSpec, targetRole, compositeTargetsBoss);
    }

    private CombatantState resolveAndValidateCardTarget(
            CombatState state,
            CombatantState actor,
            EffectSpec effectSpec,
            CombatRole targetRole,
            boolean compositeTargetsBoss
    ) {
        return switch (effectSpec) {
            case EffectSpec.DealDamage ignored -> {
                if (actor.getRole().isHero()) {
                    if (targetRole != null && targetRole != CombatRole.BOSS) {
                        throw new IllegalArgumentException("Damage card must target BOSS, not " + targetRole);
                    }
                    yield state.getBoss();
                }
                yield (targetRole != null) ? resolveCombatant(state, targetRole) : state.getBoss();
            }
            case EffectSpec.ShredShield ignored -> {
                if (actor.getRole().isHero()) {
                    if (targetRole != null && targetRole != CombatRole.BOSS) {
                        throw new IllegalArgumentException("Shield shred card must target BOSS, not " + targetRole);
                    }
                    yield state.getBoss();
                }
                yield (targetRole != null) ? resolveCombatant(state, targetRole) : state.getBoss();
            }
            case EffectSpec.ApplyStatus(
                    StatusType statusType,
                    int ignoredStacks,
                    StatusStackMode ignoredMode,
                    TargetScope targetScope
            ) -> {
                if (statusType.isDebuff()) {
                    if (actor.getRole().isHero()) {
                        if (targetRole != null && targetRole != CombatRole.BOSS) {
                            throw new IllegalArgumentException(statusType + " card must target BOSS, not " + targetRole);
                        }
                        yield state.getBoss();
                    }
                    yield (targetRole != null) ? resolveCombatant(state, targetRole) : state.getBoss();
                }
                yield switch (targetScope) {
                    case SELF -> resolveAndValidateSelfTarget(actor, targetRole, statusType.name());
                    case ALLY -> resolveAndValidateAllyTarget(
                            state, actor, targetRole, statusType.name(), "apply " + statusType + " to");
                };
            }
            case EffectSpec.ApplyActiveStanceStacks ignored -> {
                if (actor.getRole().isHero()) {
                    if (targetRole != null && targetRole != CombatRole.BOSS) {
                        throw new IllegalArgumentException("Active stance stack card must target BOSS, not " + targetRole);
                    }
                    yield state.getBoss();
                }
                yield (targetRole != null) ? resolveCombatant(state, targetRole) : state.getBoss();
            }
            case EffectSpec.ApplyMark ignored -> {
                if (actor.getRole().isHero()) {
                    if (targetRole != null && targetRole != CombatRole.BOSS) {
                        throw new IllegalArgumentException("Mark card must target BOSS, not " + targetRole);
                    }
                    yield state.getBoss();
                }
                yield (targetRole != null) ? resolveCombatant(state, targetRole) : state.getBoss();
            }
            case EffectSpec.Heal ignored ->
                    resolveAndValidateAllyTarget(state, actor, targetRole, "Heal", "heal");
            case EffectSpec.GainShield(int ignoredAmount, TargetScope targetScope) ->
                    switch (targetScope) {
                        case SELF -> resolveAndValidateSelfTarget(actor, targetRole, "Shield");
                        case ALLY -> resolveAndValidateAllyTarget(state, actor, targetRole, "Shield", "shield");
                    };
            case EffectSpec.ApplyEmpower ignored ->
                    resolveAndValidateAllyTarget(state, actor, targetRole, "Empower", "empower");
            case EffectSpec.GrantEnergy(int ignoredAmount, TargetScope targetScope) ->
                    switch (targetScope) {
                        case SELF -> compositeTargetsBoss
                                ? actor
                                : resolveAndValidateSelfTarget(actor, targetRole, "Energy");
                        case ALLY -> resolveAndValidateAllyTarget(
                                state, actor, targetRole, "Energy buff", "grant energy to");
                    };
            case EffectSpec.MultiplyEnergyFromStatuses ignored ->
                    resolveAndValidateSelfTarget(actor, targetRole, "Energy Multiplier");
            case EffectSpec.DrawCards(int ignoredCount, TargetScope targetScope) ->
                    switch (targetScope) {
                        case SELF -> compositeTargetsBoss
                                ? actor
                                : resolveAndValidateSelfTarget(actor, targetRole, "Draw");
                        case ALLY -> resolveAndValidateAllyTarget(
                                state, actor, targetRole, "Draw buff", "grant card draw to");
                    };
            case EffectSpec.DiscardCards ignored ->
                    resolveAndValidateSelfTarget(actor, targetRole, "Discard");
            case EffectSpec.LockCards ignored ->
                    resolveAndValidateSelfTarget(actor, targetRole, "Lock");
            case EffectSpec.ReturnDiscardedCardToTopOfDrawPile ignored ->
                    resolveAndValidateSelfTarget(actor, targetRole, "Return to draw pile");
            case EffectSpec.StackExplode ignored -> {
                if (actor.getRole().isHero()) {
                    if (targetRole != null && targetRole != CombatRole.BOSS) {
                        throw new IllegalArgumentException("Stack Explode card must target BOSS, not " + targetRole);
                    }
                    yield state.getBoss();
                }
                yield (targetRole != null) ? resolveCombatant(state, targetRole) : state.getBoss();
            }
            case EffectSpec.DiscardFinisher ignored -> {
                if (actor.getRole().isHero()) {
                    if (targetRole != null && targetRole != CombatRole.BOSS) {
                        throw new IllegalArgumentException("Discard Finisher card must target BOSS, not " + targetRole);
                    }
                    yield state.getBoss();
                }
                yield (targetRole != null) ? resolveCombatant(state, targetRole) : state.getBoss();
            }
            case EffectSpec.QueueBonusTurn ignored ->
                    resolveAndValidateAllyTarget(state, actor, targetRole, "Turn Order", "queue a bonus turn for");
            case EffectSpec.SetFlag(CombatantFlagType flagType) ->
                    resolveAndValidateSelfTarget(actor, targetRole, flagType.name());
            case EffectSpec.SwitchStance ignored ->
                    resolveAndValidateSelfTarget(actor, targetRole, "Stance");
            case EffectSpec.ConvertShieldToEmpower ignored ->
                    resolveAndValidateSelfTarget(actor, targetRole, "Shield Shatter");
            case EffectSpec.DealDamageAndApplyStatusIfExceeds ignored -> {
                if (actor.getRole().isHero()) {
                    if (targetRole != null && targetRole != CombatRole.BOSS) {
                        throw new IllegalArgumentException("Damage card must target BOSS, not " + targetRole);
                    }
                    yield state.getBoss();
                }
                yield (targetRole != null) ? resolveCombatant(state, targetRole) : state.getBoss();
            }
            case EffectSpec.Composite ignored -> null;
            case EffectSpec.None ignored -> null;
            case EffectSpec.Placeholder ignored -> null;
        };
    }

    private CombatantState resolveAndValidateSelfTarget(
            CombatantState actor,
            CombatRole targetRole,
            String cardLabel
    ) {
        if (targetRole != null && targetRole != actor.getRole()) {
            throw new IllegalArgumentException(
                    cardLabel + " card can only target self (" + actor.getRole() + "), not " + targetRole
            );
        }
        return actor;
    }

    private CombatantState resolveAndValidateAllyTarget(
            CombatState state,
            CombatantState actor,
            CombatRole targetRole,
            String cardLabel,
            String actionVerb
    ) {
        CombatantState target = (targetRole != null) ? resolveCombatant(state, targetRole) : actor;
        if (actor.getRole().isHero()) {
            if (!target.getRole().isHero()) {
                throw new IllegalArgumentException(cardLabel + " card must target an ally, not " + target.getRole());
            }
            if (target.isDead()) {
                throw new IllegalStateException("Cannot " + actionVerb + " dead ally: " + target.getRole());
            }
        }
        return target;
    }

    private CombatantState resolveCombatant(CombatState state, CombatRole role) {
        return role == CombatRole.BOSS ? state.getBoss() : state.getHero(role);
    }

    private void ensureCombatActive(CombatState state) {
        if (isCombatFinished(state)) {
            throw new IllegalStateException("Combat is already finished: " + state.getPhase());
        }
    }

    private void ensureNoPendingChoice(CombatState state) {
        PendingDiscardChoice pendingDiscard = state.getPendingDiscardChoice();
        if (pendingDiscard != null) {
            throw new IllegalStateException(
                    "Must resolve pending discard choice before taking another action (" + pendingDiscard.prompt() + ")"
            );
        }
        PendingLockChoice pendingLock = state.getPendingLockChoice();
        if (pendingLock != null) {
            throw new IllegalStateException(
                    "Must resolve pending lock choice before taking another action (" + pendingLock.prompt() + ")"
            );
        }
    }

    private String formatActor(CombatantState attacker) {
        return attacker == null ? "EFFECT" : attacker.getRole().name();
    }
}
