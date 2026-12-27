package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BossIntent;
import com.fanaz.tactical_combat.domain.BossIntentType;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TurnLoopAndBossPhaseTest {

    private CombatEngine engine;
    private CombatState state;
    private CombatantState jugg;
    private CombatantState mage;
    private CombatantState buffer;
    private CombatantState boss;

    @BeforeEach
    void setUp() {
        engine = new CombatEngine(
                new DeckHandler(new Random(42L)),
                new BossAiPlanner(new Random(123L))
        );
        jugg = CombatantState.createJuggernaut("jugg");
        mage = CombatantState.createMage("mage");
        buffer = CombatantState.createBuffer("buffer");
        boss = CombatantState.createBoss("boss");

        populateBasicDeck(jugg, 10);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);

        state = new CombatState("loop-session", boss, List.of(jugg, mage, buffer));
    }

    private void populateBasicDeck(CombatantState hero, int count) {
        for (int i = 1; i <= count; i++) {
            hero.getDrawPile().add(new CardInstance(
                    hero.getRole() + "-" + i,
                    "Basic-" + i,
                    hero.getRole(),
                    1,
                    Set.of(),
                    EffectSpec.DealDamage.normal(6),
                    null
            ));
        }
    }

    @Test
    void baseTurnCycleFollowsBufferJuggMageBossAndResumesNextRound() {
        engine.startCombat(state);

        assertEquals(1, state.getTurnNumber());
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
        assertEquals(CombatRole.BUFFER, state.getActiveActorRole());
        assertEquals(3, buffer.getEnergy());
        assertEquals(4, buffer.getHand().size());

        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.JUGGERNAUT_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertEquals(4, jugg.getHand().size());

        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(TurnPhase.MAGE_TURN, state.getPhase());
        assertEquals(CombatRole.MAGE, state.getActiveActorRole());
        assertEquals(4, mage.getHand().size());

        // Mage ends turn -> stops at BOSS_TURN for explicit resolveBossTurn
        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());
        assertEquals(CombatRole.BOSS, state.getActiveActorRole());

        // Boss resolves turn -> Turn 2 begins at BUFFER_TURN
        engine.resolveBossTurn(state);
        assertEquals(2, state.getTurnNumber());
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
        assertEquals(CombatRole.BUFFER, state.getActiveActorRole());
        assertEquals(4, buffer.getHand().size());
    }

    @Test
    void deadHeroesAreSkippedAutomaticallyInBaseCycle() {
        jugg.setHp(0);
        engine.startCombat(state);

        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.MAGE_TURN, state.getPhase());
        assertEquals(CombatRole.MAGE, state.getActiveActorRole());
    }

    @Test
    void bonusTurnsRunFifoBeforeBossWithFullEnergyAndDrawAndWarnOnLongChains() {
        engine.startCombat(state);

        // Buffer queues 3 bonus turns (FIFO: JUGGERNAUT -> MAGE -> BUFFER)
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
        engine.queueBonusTurn(state, CombatRole.JUGGERNAUT);
        engine.queueBonusTurn(state, CombatRole.MAGE);
        engine.queueBonusTurn(state, CombatRole.BUFFER);

        // Advance through base cycle (BUFFER -> JUGGERNAUT -> MAGE)
        engine.endTurn(state, CombatRole.BUFFER);
        engine.endTurn(state, CombatRole.JUGGERNAUT);

        // Give Juggernaut Empower to confirm bonus turn counts as own action turn
        jugg.setEnergy(0);
        engine.applyEmpower(jugg, 3);

        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertEquals(3, jugg.getEnergy());
        assertEquals(4, jugg.getHand().size());

        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(1, jugg.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.MAGE, state.getActiveActorRole());

        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.BUFFER, state.getActiveActorRole());
        assertTrue(state.getCombatLog().stream().anyMatch(log -> log.contains("[WARNING] Long bonus-turn chain")));

        // After all bonus turns finish, Boss acts
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());

        engine.resolveBossTurn(state);
        assertEquals(2, state.getTurnNumber());
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
    }

    @Test
    void effectsPhaseResolvesBurnFreezeDecayAndBossShieldReset() {
        // Mage is dead, but stacks persist and tick/decay naturally
        mage.setHp(0);
        jugg.setHp(50);
        buffer.setHp(30); // lowest living HP hero

        boss.setShield(3);
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 5));
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 4));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 2));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 2));

        engine.startCombat(state);

        // Burn dealt 5 (3 to shield, 2 to HP) and decayed to 4
        assertEquals(0, boss.getShield());
        assertEquals(428, boss.getHp());
        assertEquals(4, boss.getStatus(StatusType.BURN).orElseThrow().stacks());

        // Freeze healed lowest living hero (Buffer: 30 -> 34) and decayed to 3
        assertEquals(34, buffer.getHp());
        assertEquals(50, jugg.getHp());
        assertEquals(3, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());

        // Electric & Vulnerable decayed by 1
        assertEquals(1, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());
        assertEquals(1, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());

        // Give Boss shield mid-round -> resets to 0 at start of Boss turn
        boss.setShield(20);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());
        engine.resolveBossTurn(state); // P1 step 0 is Poke 12 (no shield), so shield stays 0
        assertEquals(0, boss.getShield());
    }

    @Test
    void bossPhaseTransitionsAreOneShotRespectStunAndTriggerSoftEnrage() {
        engine.startCombat(state);

        // Drop Boss below 300 HP mid-round -> this round's locked action is unchanged
        boss.setHp(290);
        BossIntent lockedIntent = engine.updateBossIntent(state);
        assertEquals(BossIntentType.SINGLE_ATTACK, lockedIntent.actionType());

        advanceToBossTurnAndResolve();
        assertEquals(1, boss.getBossPhase());
        assertFalse(boss.getFlags().isPhase2Triggered());

        // Next round locks the Phase 2 one-shot transition (AoE 8 + 20 shield)
        BossIntent p2Intent = boss.getCurrentIntent();
        assertEquals(BossIntentType.AOE_ATTACK, p2Intent.actionType());
        assertEquals(BossAiPlanner.PHASE_2_TRANSITION_DAMAGE, p2Intent.computedDamage());
        assertEquals(BossAiPlanner.PHASE_2_TRANSITION_SHIELD, p2Intent.shieldAmount());

        int juggBeforeP2 = jugg.getHp();
        int mageBeforeP2 = mage.getHp();
        int bufBeforeP2 = buffer.getHp();
        advanceToBossTurnAndResolve();
        assertEquals(2, boss.getBossPhase());
        assertTrue(boss.getFlags().isPhase2Triggered());
        assertEquals(BossAiPlanner.PHASE_2_TRANSITION_SHIELD, boss.getShield());
        assertEquals(juggBeforeP2 - p2Intent.computedDamage(), jugg.getHp());
        assertEquals(mageBeforeP2 - p2Intent.computedDamage(), mage.getHp());
        assertEquals(bufBeforeP2 - p2Intent.computedDamage(), buffer.getHp());

        // Heal Boss back above 300 HP -> Phase 2 must NOT re-trigger
        boss.setHp(320);
        BossIntent afterHealIntent = engine.updateBossIntent(state);
        assertEquals(BossIntentType.AOE_ATTACK, afterHealIntent.actionType());
        assertEquals(0, afterHealIntent.shieldAmount());

        // Drop Boss below 150 HP AND Stun Boss -> Stun takes priority, Phase 3 waits
        boss.setHp(140);
        boss.putStatus(StatusInstance.ofStacks(StatusType.STUN, 1));
        BossIntent stunnedIntent = engine.updateBossIntent(state);
        assertEquals(BossIntentType.STUNNED, stunnedIntent.actionType());

        advanceToBossTurnAndResolve();
        assertFalse(boss.hasStatus(StatusType.STUN));
        assertFalse(boss.getFlags().isPhase3Triggered());
        assertEquals(2, boss.getBossPhase());

        // Next round locks Phase 3 transition: AoE (10 base + 2 pending Soft Enrage = 12) + 15 shield
        BossIntent p3Intent = boss.getCurrentIntent();
        assertEquals(BossIntentType.AOE_ATTACK, p3Intent.actionType());
        assertEquals(BossAiPlanner.PHASE_3_TRANSITION_DAMAGE + BossAiPlanner.SOFT_ENRAGE_STRENGTH_PER_TURN,
                p3Intent.computedDamage());
        assertEquals(BossAiPlanner.PHASE_3_TRANSITION_SHIELD, p3Intent.shieldAmount());

        int juggBeforeP3 = jugg.getHp();
        advanceToBossTurnAndResolve();
        assertTrue(boss.getFlags().isPhase3Triggered());
        assertEquals(3, boss.getBossPhase());
        assertTrue(boss.getFlags().isSoftEnrageActive());
        assertEquals(2, boss.getStatus(StatusType.STRENGTH).orElseThrow().stacks());
        assertEquals(BossAiPlanner.PHASE_3_TRANSITION_SHIELD, boss.getShield());
        assertEquals(juggBeforeP3 - p3Intent.computedDamage(), jugg.getHp());

        // Subsequent Boss turn in Phase 3 gains another +2 Strength (total +4) and executes Heavy Slam (25)
        advanceToBossTurnAndResolve();
        assertEquals(4, boss.getStatus(StatusType.STRENGTH).orElseThrow().stacks());
    }

    @Test
    void phase1ShieldBashAttacksBeforeShieldAndMarkStacksReactiveShieldOnTransitionsAndAttacks() {
        engine.startCombat(state);

        // Advance past P1 step 0 (Warmup Poke) and step 1 (Single Strike) to reach step 2 (Shield Bash)
        advanceToBossTurnAndResolve();
        advanceToBossTurnAndResolve();

        BossIntent shieldBashIntent = boss.getCurrentIntent();
        assertEquals(BossIntentType.SINGLE_ATTACK, shieldBashIntent.actionType());
        assertEquals(BossAiPlanner.PHASE_1_SHIELD_BASH_DAMAGE, shieldBashIntent.computedDamage());
        assertEquals(BossAiPlanner.PHASE_1_SHIELD_BASH_SHIELD, shieldBashIntent.shieldAmount());

        // Taunt + Thorn(4) on Juggernaut: Boss attacks FIRST (takes 4 Thorn to HP), THEN gains full 10 shield!
        jugg.getFlags().setTaunt(true);
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        int bossHpBefore = boss.getHp();
        int juggHpBefore = jugg.getHp();
        advanceToBossTurnAndResolve();

        assertEquals(juggHpBefore - BossAiPlanner.PHASE_1_SHIELD_BASH_DAMAGE, jugg.getHp());
        assertEquals(bossHpBefore - 4, boss.getHp(), "Thorn must hit Boss HP before Shield Bash grants shield");
        assertEquals(BossAiPlanner.PHASE_1_SHIELD_BASH_SHIELD, boss.getShield(), "Boss must keep full Shield Bash shield");

        // Now drop Boss below 300 HP AND apply Mark mid-round -> next round locks P2 transition WITH +8 Reactive Shield!
        boss.setHp(290);
        engine.applyMark(state, buffer, boss, 1);
        advanceToBossTurnAndResolve();

        BossIntent p2MarkedIntent = boss.getCurrentIntent();
        assertEquals(BossIntentType.AOE_ATTACK, p2MarkedIntent.actionType());
        assertEquals(BossAiPlanner.PHASE_2_TRANSITION_DAMAGE, p2MarkedIntent.computedDamage());
        assertEquals(BossAiPlanner.PHASE_2_TRANSITION_SHIELD + BossAiPlanner.REACTIVE_SHIELD_PHASE_1,
                p2MarkedIntent.shieldAmount());

        int mageHpBefore = mage.getHp();
        advanceToBossTurnAndResolve();
        assertEquals(2, boss.getBossPhase());
        assertEquals(mageHpBefore - p2MarkedIntent.computedDamage(), mage.getHp());
        assertEquals(p2MarkedIntent.shieldAmount(), boss.getShield());
    }

    @Test
    void bossExecutesExactlyTheIntentLockedAtRoundStartDespiteMidRoundMarkAndHpThreshold() {
        engine.startCombat(state);
        BossIntent roundStartIntent = boss.getCurrentIntent();
        assertEquals(BossIntentType.SINGLE_ATTACK, roundStartIntent.actionType());
        CombatRole target = roundStartIntent.targetRole();
        assertNotNull(target);

        // Mid-round triggers that previously flipped the Intent (Mark -> Reactive Shield, HP < 260 -> Phase 2)
        engine.applyMark(state, buffer, boss, 1);
        boss.setHp(250);
        BossIntent shownBeforeBossTurn = engine.updateBossIntent(state);
        assertEquals(roundStartIntent, shownBeforeBossTurn);

        int targetHpBefore = state.getHero(target).getHp();
        advanceToBossTurnAndResolve();

        // Boss did exactly what the Intent said: hit the shown target for the shown damage, no shield
        assertEquals(targetHpBefore - roundStartIntent.computedDamage(), state.getHero(target).getHp());
        assertEquals(0, boss.getShield());
        assertEquals(1, boss.getBossPhase());
    }

    @Test
    void softEnrageActivatesAfterTurnFifteenAndIntentReflectsTauntAndModifiers() {
        engine.startCombat(state);
        state.setTurnNumber(16);

        // Set Taunt on Juggernaut and Enfeeble on Boss -> Intent must lock to Juggernaut and apply Enfeeble
        jugg.getFlags().setTaunt(true);
        boss.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 2));
        BossIntent intent = engine.updateBossIntent(state);

        assertEquals(BossIntentType.SINGLE_ATTACK, intent.actionType());
        assertEquals(CombatRole.JUGGERNAUT, intent.targetRole());
        // (12 base + 2 pending Soft Enrage Strength) * 0.75 = 10
        assertEquals(10, intent.computedDamage());

        // Turn 16 Boss turn activates Soft Enrage (+2 Strength) even in Phase 1
        advanceToBossTurnAndResolve();
        assertTrue(boss.getFlags().isSoftEnrageActive());
        assertEquals(2, boss.getStatus(StatusType.STRENGTH).orElseThrow().stacks());
    }

    @Test
    void freezeHealsLowestHpPercentageAllyAndCombatEndClearsBossIntent() {
        // Juggernaut at 68/70 (97.1%) vs Mage at 45/45 (100%) and Buffer at 50/50 (100%)
        jugg.setHp(68);
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 4));

        engine.startCombat(state);
        assertEquals(70, jugg.getHp()); // Juggernaut healed to full, not full-HP Mage
        assertEquals(45, mage.getHp());
        assertNotNull(boss.getCurrentIntent());

        // Victory clears Boss intent
        engine.applyDamage(state, jugg, boss, 500, true);
        assertEquals(TurnPhase.VICTORY, state.getPhase());
        assertNull(boss.getCurrentIntent());
    }

    private void advanceToBossTurnAndResolve() {
        while (state.getPhase() != TurnPhase.BOSS_TURN && !engine.isCombatFinished(state)) {
            engine.endTurn(state, state.getActiveActorRole());
        }
        if (state.getPhase() == TurnPhase.BOSS_TURN) {
            engine.resolveBossTurn(state);
        }
    }
}
