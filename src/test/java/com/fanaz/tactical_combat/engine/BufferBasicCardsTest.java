package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import com.fanaz.tactical_combat.service.CombatSessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class BufferBasicCardsTest {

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
        state = new CombatState("buffer-batch-1", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void bufferDeckFactoryContainsExactBatchOneCards() {
        List<CardInstance> deck = BufferDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> strikes = deck.stream()
                .filter(c -> BufferDeckFactory.CLASSIC_STRIKE_NAME.equals(c.name()))
                .toList();
        assertEquals(3, strikes.size());
        for (CardInstance strike : strikes) {
            assertEquals(CombatRole.BUFFER, strike.ownerRole());
            assertEquals(1, strike.cost());
            assertTrue(strike.tags().isEmpty());
            assertEquals(EffectSpec.DealDamage.normal(6), strike.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, strike.onDiscardSpec());
        }

        List<CardInstance> medics = deck.stream()
                .filter(c -> BufferDeckFactory.FIELD_MEDIC_NAME.equals(c.name()))
                .toList();
        assertEquals(3, medics.size());
        for (CardInstance medic : medics) {
            assertEquals(CombatRole.BUFFER, medic.ownerRole());
            assertEquals(1, medic.cost());
            assertTrue(medic.tags().isEmpty());
            assertEquals(new EffectSpec.Heal(4), medic.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, medic.onDiscardSpec());
        }
    }

    @Test
    void classicStrikeDealsSixDamageAndTriggersMarkAndVulnerable() {
        CardInstance strike1 = BufferDeckFactory.classicStrike(1);
        CardInstance strike2 = BufferDeckFactory.classicStrike(2);
        buffer.getHand().addAll(List.of(strike1, strike2));

        // Base hit with null target defaults to BOSS -> 6 damage
        engine.executePlayCard(state, CombatRole.BUFFER, strike1.id(), null);
        assertEquals(424, boss.getHp());
        assertEquals(2, buffer.getEnergy());

        // With Mark (2x) + Vulnerable (+25%): floor(6 * 2.0 * 1.25) = 15; Mark consumed, Vulnerable preserved
        boss.putStatus(StatusInstance.ofStacks(StatusType.MARK, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 2));

        engine.executePlayCard(state, CombatRole.BUFFER, strike2.id(), CombatRole.BOSS);
        assertEquals(409, boss.getHp());
        assertFalse(boss.hasStatus(StatusType.MARK));
        assertEquals(2, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());
        assertEquals(1, buffer.getEnergy());
        assertEquals(2, buffer.getDiscardPile().size());
    }

    @Test
    void classicStrikeRejectsAllyTargetWithoutSpendingEnergyOrCard() {
        CardInstance strike = BufferDeckFactory.classicStrike(1);
        buffer.getHand().add(strike);

        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, strike.id(), CombatRole.JUGGERNAUT));

        assertEquals(3, buffer.getEnergy());
        assertEquals(1, buffer.getHand().size());
        assertTrue(buffer.getDiscardPile().isEmpty());
        assertEquals(70, jugg.getHp());
    }

    @Test
    void fieldMedicHealsTargetAllyOrSelfByDefaultAndClampsAtMaxHp() {
        CardInstance medic1 = BufferDeckFactory.fieldMedic(1);
        CardInstance medic2 = BufferDeckFactory.fieldMedic(2);
        buffer.getHand().addAll(List.of(medic1, medic2));

        mage.setHp(38);
        buffer.setHp(48);

        // Explicit ally target: heals Mage 38 -> 42
        engine.executePlayCard(state, CombatRole.BUFFER, medic1.id(), CombatRole.MAGE);
        assertEquals(42, mage.getHp());
        assertEquals(2, buffer.getEnergy());

        // Null target defaults to self: heals Buffer 48 -> 50 (clamped at maxHp)
        engine.executePlayCard(state, CombatRole.BUFFER, medic2.id(), null);
        assertEquals(50, buffer.getHp());
        assertEquals(1, buffer.getEnergy());
        assertEquals(2, buffer.getDiscardPile().size());
    }

    @Test
    void fieldMedicRejectsBossAndDeadAllyWithoutSpendingEnergyOrCard() {
        CardInstance medic = BufferDeckFactory.fieldMedic(1);
        buffer.getHand().add(medic);

        // Cannot heal Boss
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, medic.id(), CombatRole.BOSS));
        assertEquals(3, buffer.getEnergy());
        assertEquals(1, buffer.getHand().size());

        // Cannot heal dead ally
        mage.setHp(0);
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, medic.id(), CombatRole.MAGE));
        assertEquals(3, buffer.getEnergy());
        assertEquals(1, buffer.getHand().size());
        assertTrue(buffer.getDiscardPile().isEmpty());
    }

    @Test
    void combatSessionServiceLoadsBufferDeckFromFactory() {
        CombatSessionService service = new CombatSessionService();
        CombatState sessionState = service.startCombat(42L);

        int expectedDeckSize = BufferDeckFactory.createDeck().size();
        CombatantState sessionBuffer = sessionState.getHero(CombatRole.BUFFER);

        // Turn 1 starts on BUFFER -> 4 cards drawn to hand, leaving expectedDeckSize - 4 in drawPile
        assertEquals(TurnPhase.BUFFER_TURN, sessionState.getPhase());
        assertEquals(4, sessionBuffer.getHand().size());
        assertEquals(expectedDeckSize - 4, sessionBuffer.getDrawPile().size());
    }
}
