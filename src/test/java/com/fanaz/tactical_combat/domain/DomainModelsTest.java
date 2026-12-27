package com.fanaz.tactical_combat.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DomainModelsTest {

    @Test
    void factoryStatsMatchContextSpec() {
        CombatantState jugg = CombatantState.createJuggernaut("jugg-1");
        CombatantState buffer = CombatantState.createBuffer("buf-1");
        CombatantState mage = CombatantState.createMage("mage-1");
        CombatantState boss = CombatantState.createBoss("boss-1");

        assertEquals(70, jugg.getMaxHp());
        assertEquals(3, jugg.getMaxEnergy());
        assertEquals(50, buffer.getMaxHp());
        assertEquals(3, buffer.getMaxEnergy());
        assertEquals(45, mage.getMaxHp());
        assertEquals(3, mage.getMaxEnergy());
        assertEquals(165, jugg.getMaxHp() + buffer.getMaxHp() + mage.getMaxHp());

        assertEquals(430, boss.getMaxHp());
        assertEquals(0, boss.getMaxEnergy());
        assertEquals(1, boss.getBossPhase());
    }

    @Test
    void hpClampingAndStatusLifecycle() {
        CombatantState mage = CombatantState.createMage("mage-1");

        mage.setHp(999);
        assertEquals(45, mage.getHp());
        assertTrue(mage.isAlive());

        mage.setHp(-10);
        assertEquals(0, mage.getHp());
        assertTrue(mage.isDead());

        StatusInstance empower = StatusInstance.ofTimed(StatusType.EMPOWER, 3, 2);
        mage.putStatus(empower);
        assertTrue(mage.hasStatus(StatusType.EMPOWER));
        assertEquals(3, mage.getStatus(StatusType.EMPOWER).orElseThrow().stacks());

        StatusInstance expired = empower.decrementRemainingTurns().decrementRemainingTurns();
        assertTrue(expired.isExpired());
        mage.putStatus(expired);
        assertFalse(mage.hasStatus(StatusType.EMPOWER));
    }

    @Test
    void cardInstancePlayabilityAndDiscardTriggerFlags() {
        CardInstance normal = new CardInstance(
                "c1", "Default Strike", CombatRole.JUGGERNAUT, 1,
                Set.of(), new EffectSpec.Placeholder("Deal 6 dmg"), null
        );
        assertTrue(normal.isPlayable());
        assertFalse(normal.hasDiscardTrigger());

        CardInstance phoenixAsh = new CardInstance(
                "c2", "Phoenix Ash", CombatRole.MAGE, -1,
                Set.of(CardTag.UNPLAYABLE, CardTag.DISCARD_TRIGGER),
                EffectSpec.None.INSTANCE,
                new EffectSpec.Placeholder("Draw top & +1 stack")
        );
        assertFalse(phoenixAsh.isPlayable());
        assertTrue(phoenixAsh.isUnplayable());
        assertTrue(phoenixAsh.hasDiscardTrigger());

        CardInstance lockedCard = new CardInstance(
                "c3", "Locked Spark", CombatRole.MAGE, 1,
                Set.of(CardTag.LOCKED),
                new EffectSpec.Placeholder("Deal 3 dmg"),
                null
        );
        assertFalse(lockedCard.isPlayable());
        assertTrue(lockedCard.isLocked());
    }

    @Test
    void combatStatePartyManagementAndVictoryChecks() {
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");

        CombatState state = new CombatState("sess-1", boss, List.of(jugg, mage, buffer));

        assertEquals(1, state.getTurnNumber());
        assertEquals(TurnPhase.EFFECTS_PHASE, state.getPhase());
        assertEquals(3, state.getLivingHeroes().size());
        assertFalse(state.isBossDefeated());
        assertFalse(state.isPartyWiped());

        mage.setHp(0);
        assertEquals(2, state.getLivingHeroes().size());
        assertFalse(state.isPartyWiped());

        boss.setHp(0);
        assertTrue(state.isBossDefeated());

        state.log("Boss defeated");
        assertEquals(List.of("Boss defeated"), state.getCombatLog());
    }
}
