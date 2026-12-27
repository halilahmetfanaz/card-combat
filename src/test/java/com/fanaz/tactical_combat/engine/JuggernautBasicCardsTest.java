package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.MarkState;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TargetScope;
import com.fanaz.tactical_combat.service.CombatSessionService;
import com.fanaz.tactical_combat.web.dto.CardDto;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class JuggernautBasicCardsTest {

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
        state = new CombatState("juggernaut-batch-1", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void juggernautDeckFactoryContainsExactBatchOneCards() {
        List<CardInstance> deck = JuggernautDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> strikes = deck.stream()
                .filter(c -> JuggernautDeckFactory.DEFAULT_STRIKE_NAME.equals(c.name()))
                .toList();
        assertEquals(3, strikes.size());
        for (CardInstance strike : strikes) {
            assertEquals(CombatRole.JUGGERNAUT, strike.ownerRole());
            assertEquals(1, strike.cost());
            assertTrue(strike.tags().isEmpty());
            assertEquals(EffectSpec.DealDamage.normal(6), strike.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, strike.onDiscardSpec());
        }

        List<CardInstance> shields = deck.stream()
                .filter(c -> JuggernautDeckFactory.DEFAULT_SHIELD_NAME.equals(c.name()))
                .toList();
        assertEquals(3, shields.size());
        for (CardInstance shield : shields) {
            assertEquals(CombatRole.JUGGERNAUT, shield.ownerRole());
            assertEquals(1, shield.cost());
            assertTrue(shield.tags().isEmpty());
            assertEquals(EffectSpec.GainShield.self(5), shield.effectSpec());
            assertEquals(TargetScope.SELF, ((EffectSpec.GainShield) shield.effectSpec()).targetScope());
            assertEquals(EffectSpec.None.INSTANCE, shield.onDiscardSpec());
        }

        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.defaultStrike(0));
        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.defaultShield(-1));
    }

    @Test
    void defaultStrikeDealsSixDamageAndInteractsWithEmpowerVulnerableAndMark() {
        CardInstance strike1 = JuggernautDeckFactory.defaultStrike(1);
        CardInstance strike2 = JuggernautDeckFactory.defaultStrike(2);
        jugg.getHand().addAll(List.of(strike1, strike2));

        // Base hit with null target defaults to BOSS -> 6 damage
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike1.id(), null);
        assertEquals(424, boss.getHp());
        assertEquals(2, jugg.getEnergy());

        // With Empower (+3), Vulnerable (+25%), and 1 Mark on Boss:
        // Juggernaut gets 1x Mark multiplier: floor((6 + 3) * 1.25) = 11 dmg,
        // Empower and Mark are consumed, Juggernaut heals floor(11 * 60%) = 6 HP, Vulnerable stays
        jugg.setHp(50);
        engine.applyEmpower(jugg, 3);
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 2));
        engine.applyMark(state, buffer, boss, 1);

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike2.id(), CombatRole.BOSS);
        assertEquals(413, boss.getHp());
        assertEquals(56, jugg.getHp());
        assertFalse(jugg.hasStatus(StatusType.EMPOWER));
        assertEquals(MarkState.NONE, boss.getMarkState());
        assertEquals(2, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());
        assertEquals(1, jugg.getEnergy());
        assertEquals(2, jugg.getDiscardPile().size());
    }

    @Test
    void defaultStrikeRejectsAllyTargetWithoutSpendingEnergyOrCard() {
        CardInstance strike = JuggernautDeckFactory.defaultStrike(1);
        jugg.getHand().add(strike);

        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike.id(), CombatRole.MAGE));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike.id(), CombatRole.JUGGERNAUT));

        assertEquals(3, jugg.getEnergy());
        assertEquals(1, jugg.getHand().size());
        assertTrue(jugg.getDiscardPile().isEmpty());
        assertEquals(45, mage.getHp());
        assertEquals(70, jugg.getHp());
    }

    @Test
    void defaultShieldGainsFiveShieldOnSelfWithNullOrExplicitSelfTargetAndStacks() {
        CardInstance shield1 = JuggernautDeckFactory.defaultShield(1);
        CardInstance shield2 = JuggernautDeckFactory.defaultShield(2);
        jugg.getHand().addAll(List.of(shield1, shield2));

        // Null target defaults to self (JUGGERNAUT): 0 -> 5 shield
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield1.id(), null);
        assertEquals(5, jugg.getShield());
        assertEquals(2, jugg.getEnergy());

        // Explicit JUGGERNAUT target stacks additively: 5 -> 10 shield
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield2.id(), CombatRole.JUGGERNAUT);
        assertEquals(10, jugg.getShield());
        assertEquals(1, jugg.getEnergy());
        assertEquals(2, jugg.getDiscardPile().size());
    }

    @Test
    void defaultShieldRejectsOtherHeroesAndBossWithoutSpendingEnergyOrCard() {
        CardInstance shield = JuggernautDeckFactory.defaultShield(1);
        jugg.getHand().add(shield);

        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield.id(), CombatRole.MAGE));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield.id(), CombatRole.BUFFER));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield.id(), CombatRole.BOSS));

        // Dead ally is still rejected as 400 invalid target for a self-only shield card
        mage.setHp(0);
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield.id(), CombatRole.MAGE));

        assertEquals(3, jugg.getEnergy());
        assertEquals(1, jugg.getHand().size());
        assertTrue(jugg.getDiscardPile().isEmpty());
        assertEquals(0, jugg.getShield());
        assertEquals(0, mage.getShield());
        assertEquals(0, buffer.getShield());
        assertEquals(0, boss.getShield());
    }

    @Test
    void allyScopedGainShieldTargetsAnyLivingAllyAndRejectsBossOrDeadAlly() {
        CardInstance allyShield1 = new CardInstance(
                "ally-shield-1", "Ally Shield", CombatRole.JUGGERNAUT, 1,
                Set.of(), EffectSpec.GainShield.ally(3), null
        );
        CardInstance allyShield2 = new CardInstance(
                "ally-shield-2", "Ally Shield", CombatRole.JUGGERNAUT, 1,
                Set.of(), EffectSpec.GainShield.ally(3), null
        );
        jugg.getHand().addAll(List.of(allyShield1, allyShield2));

        // Explicit ally target works
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, allyShield1.id(), CombatRole.MAGE);
        assertEquals(3, mage.getShield());
        assertEquals(0, jugg.getShield());

        // Boss rejected (400)
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, allyShield2.id(), CombatRole.BOSS));

        // Dead ally rejected (409)
        buffer.setHp(0);
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, allyShield2.id(), CombatRole.BUFFER));

        // Null defaults to self
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, allyShield2.id(), null);
        assertEquals(3, jugg.getShield());
    }

    @Test
    void dtoMapperSummarizesBatchOneJuggernautCardsAndAllyShieldCleanly() {
        CardInstance allyShield = new CardInstance(
                "ally-shield-dto", "Ally Shield", CombatRole.JUGGERNAUT, 1,
                Set.of(), EffectSpec.GainShield.ally(3), null
        );
        jugg.getHand().addAll(List.of(
                JuggernautDeckFactory.defaultStrike(1),
                JuggernautDeckFactory.defaultShield(1),
                allyShield
        ));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        List<CardDto> handDtos = response.party().get(CombatRole.JUGGERNAUT).hand();

        assertEquals("Deal 6 damage", handDtos.get(0).effectSummary());
        assertEquals("Gain 5 shield", handDtos.get(1).effectSummary());
        assertEquals("Grant 3 shield", handDtos.get(2).effectSummary());
    }

    @Test
    void combatSessionServiceLoadsJuggernautDeckFromFactoryReplacingPrototypeDeck() {
        CombatSessionService service = new CombatSessionService();
        CombatState sessionState = service.startCombat(42L);

        int expectedDeckSize = JuggernautDeckFactory.createDeck().size();
        CombatantState sessionJugg = sessionState.getHero(CombatRole.JUGGERNAUT);

        // Turn 1 starts on BUFFER; advance to JUGGERNAUT -> 4 cards drawn to hand, remaining in drawPile
        assertEquals(0, sessionJugg.getHand().size());
        assertEquals(expectedDeckSize, sessionJugg.getDrawPile().size());
        service.endTurn(sessionState.getSessionId(), CombatRole.BUFFER);

        assertEquals(4, sessionJugg.getHand().size());
        assertEquals(expectedDeckSize - 4, sessionJugg.getDrawPile().size());

        List<CardInstance> allCards = new ArrayList<>();
        allCards.addAll(sessionJugg.getHand());
        allCards.addAll(sessionJugg.getDrawPile());
        assertEquals(expectedDeckSize, allCards.size());
        Set<String> expectedIds = JuggernautDeckFactory.createDeck().stream()
                .map(CardInstance::id)
                .collect(Collectors.toSet());
        Set<String> actualIds = allCards.stream()
                .map(CardInstance::id)
                .collect(Collectors.toSet());
        assertEquals(expectedIds, actualIds);
    }
}
