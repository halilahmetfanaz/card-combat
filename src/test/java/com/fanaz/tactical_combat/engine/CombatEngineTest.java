package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CardTag;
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

class CombatEngineTest {

    private CombatEngine engine;
    private CombatState state;
    private CombatantState jugg;
    private CombatantState mage;
    private CombatantState buffer;
    private CombatantState boss;

    @BeforeEach
    void setUp() {
        engine = new CombatEngine(new DeckHandler(new Random(42L)));
        jugg = CombatantState.createJuggernaut("jugg");
        mage = CombatantState.createMage("mage");
        buffer = CombatantState.createBuffer("buffer");
        boss = CombatantState.createBoss("boss");
        state = new CombatState("test-session", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void computeOutgoingDamageAppliesFullFormulaAndFloorsToInt() {
        engine.applyEmpower(buffer, 3);
        buffer.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.MARK, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 1));

        // (6 + 3) * 2.0 * 1.25 * 0.75 = 16.875 -> floor = 16
        assertEquals(16, engine.computeOutgoingDamage(buffer, boss, 6));

        // Boss strength + enfeeble: (17 + 2) * 0.75 = 14.25 -> floor = 14
        boss.putStatus(StatusInstance.ofStacks(StatusType.STRENGTH, 2));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1));
        assertEquals(14, engine.computeOutgoingDamage(boss, jugg, 17));
    }

    @Test
    void normalDamageBreaksShieldThenHpAndConsumesEmpowerAndMarkOnly() {
        engine.applyEmpower(buffer, 3);
        engine.applyEmpower(buffer, 3); // stacks additively to +6
        boss.putStatus(StatusInstance.ofStacks(StatusType.MARK, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 2));
        boss.setShield(10);

        // Buffer hitting 1-Marked Boss: (6 + 6) * 2.0 * 1.25 = 30 -> 10 absorbed by shield, 20 to HP
        DamageResult res = engine.applyDamage(state, buffer, boss, 6, false);

        assertEquals(30, res.rawOutgoing());
        assertEquals(10, res.shieldAbsorbed());
        assertEquals(20, res.hpDamage());
        assertTrue(res.empowerConsumed());
        assertTrue(res.markConsumed());

        assertEquals(0, boss.getShield());
        assertEquals(410, boss.getHp());
        assertFalse(buffer.hasStatus(StatusType.EMPOWER));
        assertFalse(boss.hasStatus(StatusType.MARK));
        assertEquals(2, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());
    }

    @Test
    void trueDamageBypassesShieldAndModifiersWithoutConsumingEmpowerOrMark() {
        engine.applyEmpower(buffer, 3);
        boss.putStatus(StatusInstance.ofStacks(StatusType.MARK, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 1));
        boss.setShield(25);

        DamageResult res = engine.applyDamage(state, buffer, boss, 8, true);

        assertEquals(8, res.rawOutgoing());
        assertEquals(0, res.shieldAbsorbed());
        assertEquals(8, res.hpDamage());
        assertTrue(res.trueDamage());
        assertFalse(res.empowerConsumed());
        assertFalse(res.markConsumed());

        assertEquals(25, boss.getShield());
        assertEquals(422, boss.getHp());
        assertTrue(buffer.hasStatus(StatusType.EMPOWER));
        assertTrue(boss.hasStatus(StatusType.MARK));
    }

    @Test
    void thornReflectsOnlyOnJuggernautHitsAndHitsBossShieldBeforeHp() {
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        boss.setShield(3);

        // Hit on Mage -> no thorn reflection
        DamageResult mageHit = engine.applyDamage(state, boss, mage, 10, false);
        assertEquals(0, mageHit.thornReflected());
        assertEquals(3, boss.getShield());
        assertEquals(430, boss.getHp());

        // Hit on Juggernaut -> reflects 4 (3 to Boss shield, 1 to Boss HP)
        DamageResult juggHit = engine.applyDamage(state, boss, jugg, 10, false);
        assertEquals(4, juggHit.thornReflected());
        assertEquals(0, boss.getShield());
        assertEquals(429, boss.getHp());
    }

    @Test
    void victoryPriorityFavorsTeamWhenBossAndLastHeroDieSimultaneously() {
        mage.setHp(0);
        buffer.setHp(0);
        jugg.setHp(5);
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        boss.setHp(3);

        // Boss kills Juggernaut, Thorn kills Boss on same hit -> Team wins
        engine.applyDamage(state, boss, jugg, 10, false);

        assertTrue(jugg.isDead());
        assertTrue(boss.isDead());
        assertEquals(TurnPhase.VICTORY, state.getPhase());
    }

    @Test
    void riskyShieldEvaluatesBeforeRetainingShieldAgainstTotalRemainingShield() {
        engine.applyShield(state, jugg, 15);
        jugg.getFlags().setRiskyShield(true);
        engine.applyShield(state, jugg, 4); // total 19 shield
        jugg.getFlags().setRetainingShield(true);

        // Boss deals 12 damage -> 7 total shield remains
        engine.resolveBossBasicAttack(state, CombatRole.JUGGERNAUT, 12);
        assertEquals(7, jugg.getShield());
        assertEquals(70, jugg.getHp());

        // Boss ends turn: Risky Shield deals 7 true dmg to Jugg, then Retaining Shield keeps 7 shield
        engine.endTurn(state, CombatRole.BOSS);

        assertEquals(63, jugg.getHp());
        assertEquals(7, jugg.getShield());
        assertFalse(jugg.getFlags().isRiskyShield());
        assertFalse(jugg.getFlags().isRetainingShield());
    }

    @Test
    void riskyShieldWithoutRetainResetsShieldAfterPenaltyAndZeroPenaltyWhenBroken() {
        engine.applyShield(state, jugg, 15);
        jugg.getFlags().setRiskyShield(true);

        // Boss hits for 10 -> 5 shield remains -> 5 true dmg, then shield resets to 0
        engine.resolveBossBasicAttack(state, CombatRole.JUGGERNAUT, 10);
        PostBossShieldResult res1 = engine.resolvePostBossShields(state, jugg);
        assertEquals(5, res1.riskyTrueDamage());
        assertEquals(0, res1.carriedOverShield());
        assertEquals(5, res1.expiredShield());
        assertEquals(65, jugg.getHp());
        assertEquals(0, jugg.getShield());

        // If Boss breaks all shield -> 0 risky penalty
        engine.applyShield(state, jugg, 10);
        jugg.getFlags().setRiskyShield(true);
        engine.resolveBossBasicAttack(state, CombatRole.JUGGERNAUT, 12); // breaks 10 shield, 2 HP dmg
        PostBossShieldResult res2 = engine.resolvePostBossShields(state, jugg);
        assertEquals(0, res2.riskyTrueDamage());
        assertEquals(63, jugg.getHp());
    }

    @Test
    void basicCardPlayFlowAttackShieldHealAndEnergyValidation() {
        CardInstance strike = new CardInstance(
                "s-1", "Default Strike", CombatRole.JUGGERNAUT, 1,
                Set.of(), EffectSpec.DealDamage.normal(6), null
        );
        CardInstance shieldCard = new CardInstance(
                "sh-1", "Default Shield", CombatRole.JUGGERNAUT, 1,
                Set.of(), new EffectSpec.GainShield(5), null
        );
        CardInstance healCard = new CardInstance(
                "h-1", "Field Medic", CombatRole.BUFFER, 1,
                Set.of(CardTag.EXHAUST), new EffectSpec.Heal(4), null
        );
        CardInstance expensive = new CardInstance(
                "exp-1", "Heavy", CombatRole.JUGGERNAUT, 2,
                Set.of(), EffectSpec.DealDamage.normal(12), null
        );

        jugg.getHand().addAll(List.of(strike, shieldCard, expensive));
        buffer.getHand().add(healCard);
        jugg.setHp(68);

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, "s-1", CombatRole.BOSS);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, "sh-1", CombatRole.JUGGERNAUT);
        engine.executePlayCard(state, CombatRole.BUFFER, "h-1", CombatRole.JUGGERNAUT);

        assertEquals(424, boss.getHp());
        assertEquals(5, jugg.getShield());
        assertEquals(70, jugg.getHp()); // healed 2, capped at maxHp 70
        assertEquals(1, jugg.getEnergy());
        assertEquals(2, jugg.getDiscardPile().size());
        assertEquals(1, buffer.getExhaustPile().size());

        // Only 1 energy left on Juggernaut -> playing 2E card fails
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, "exp-1", CombatRole.BOSS));
    }

    @Test
    void bossBasicAttackRespectsTauntAndBossShieldWorks() {
        jugg.getFlags().setTaunt(true);

        engine.resolveBossBasicShield(state, 15);
        assertEquals(15, boss.getShield());

        // Boss intends Mage, but Taunt redirects to Juggernaut
        engine.resolveBossBasicAttack(state, CombatRole.MAGE, 12);
        assertEquals(45, mage.getHp());
        assertEquals(58, jugg.getHp());

        // Boss endTurn clears Taunt
        engine.endTurn(state, CombatRole.BOSS);
        assertFalse(jugg.getFlags().isTaunt());
    }

    @Test
    void heroEndTurnDiscardsNonRetainAndExpiresUnusedEmpowerAfterTwoOwnTurns() {
        CardInstance keep = new CardInstance(
                "r-1", "Retained", CombatRole.MAGE, 1,
                Set.of(CardTag.RETAIN), EffectSpec.None.INSTANCE, null
        );
        CardInstance drop = new CardInstance(
                "n-1", "Normal", CombatRole.MAGE, 1,
                Set.of(), EffectSpec.None.INSTANCE, null
        );
        mage.getHand().addAll(List.of(keep, drop));
        engine.applyEmpower(mage, 3);

        // End of own turn 1: hand cleaned, Empower has 1 turn left
        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(List.of(keep), mage.getHand());
        assertEquals(List.of(drop), mage.getDiscardPile());
        assertTrue(mage.hasStatus(StatusType.EMPOWER));
        assertEquals(1, mage.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());

        // End of own turn 2 without dealing damage: Empower expires
        engine.endTurn(state, CombatRole.MAGE);
        assertFalse(mage.hasStatus(StatusType.EMPOWER));
    }
}
