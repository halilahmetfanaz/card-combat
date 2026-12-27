package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import com.fanaz.tactical_combat.web.dto.CardDto;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class JuggernautSupportAndDebuffCardsTest {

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
        state = new CombatState("juggernaut-batch-3", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void juggernautDeckFactoryContainsExactBatchThreeCards() {
        List<CardInstance> deck = JuggernautDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> batteries = deck.stream()
                .filter(c -> JuggernautDeckFactory.SHIELD_BATTERY_NAME.equals(c.name()))
                .toList();
        assertEquals(2, batteries.size());
        EffectSpec expectedBatterySpec = new EffectSpec.Composite(List.of(
                EffectSpec.GainShield.ally(3),
                new EffectSpec.GrantEnergy(1)
        ));
        for (CardInstance card : batteries) {
            assertEquals(CombatRole.JUGGERNAUT, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(expectedBatterySpec, card.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, card.onDiscardSpec());
        }

        List<CardInstance> vulnStrikes = deck.stream()
                .filter(c -> JuggernautDeckFactory.VULNERABLE_STRIKE_NAME.equals(c.name()))
                .toList();
        assertEquals(2, vulnStrikes.size());
        EffectSpec expectedVulnSpec = new EffectSpec.Composite(List.of(
                EffectSpec.DealDamage.normal(4),
                EffectSpec.ApplyStatus.add(StatusType.VULNERABLE, 1)
        ));
        for (CardInstance card : vulnStrikes) {
            assertEquals(CombatRole.JUGGERNAUT, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(expectedVulnSpec, card.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, card.onDiscardSpec());
        }

        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.shieldBattery(0));
        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.vulnerableStrike(-1));
    }

    @Test
    void shieldBatteryOnAllyGrantsImmediateShieldAndQueuesEnergyForUpcomingTurn() {
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);

        engine.startCombat(state);
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.JUGGERNAUT_TURN, state.getPhase());

        CardInstance battery1 = JuggernautDeckFactory.shieldBattery(1);
        CardInstance battery2 = JuggernautDeckFactory.shieldBattery(2);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(battery1, battery2));

        // Play Shield Battery twice on MAGE -> immediate 6 shield (3+3) and +2 pending energy
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, battery1.id(), CombatRole.MAGE);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, battery2.id(), CombatRole.MAGE);

        assertEquals(1, jugg.getEnergy());
        assertEquals(6, mage.getShield());
        assertEquals(2, mage.getPendingBonusEnergy());
        assertEquals(0, jugg.getShield());

        // Juggernaut ends turn -> MAGE starts same-cycle turn with 5 Energy (3 base + 2 pending) and 6 shield
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(TurnPhase.MAGE_TURN, state.getPhase());
        assertEquals(5, mage.getEnergy());
        assertEquals(0, mage.getPendingBonusEnergy());
        assertEquals(6, mage.getShield());
    }

    @Test
    void shieldBatteryOnSelfDefaultsOnNullAndGrantsImmediateShieldAndEnergy() {
        CardInstance battery1 = JuggernautDeckFactory.shieldBattery(1);
        CardInstance battery2 = JuggernautDeckFactory.shieldBattery(2);
        jugg.getHand().addAll(List.of(battery1, battery2));

        // Null target defaults to self: spends 1E, gains +1E immediately (net 0E) and +3 shield
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, battery1.id(), null);
        assertEquals(3, jugg.getEnergy());
        assertEquals(3, jugg.getShield());
        assertEquals(0, jugg.getPendingBonusEnergy());

        // Explicit JUGGERNAUT target stacks shield to 6 and stays at 3E
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, battery2.id(), CombatRole.JUGGERNAUT);
        assertEquals(3, jugg.getEnergy());
        assertEquals(6, jugg.getShield());
        assertEquals(0, jugg.getPendingBonusEnergy());
        assertEquals(2, jugg.getDiscardPile().size());
    }

    @Test
    void shieldBatteryRejectsBossAndDeadAllyWithoutSpendingEnergyOrCard() {
        CardInstance battery = JuggernautDeckFactory.shieldBattery(1);
        jugg.getHand().add(battery);

        // BOSS rejected with 400
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, battery.id(), CombatRole.BOSS));

        // Dead ally rejected with 409
        mage.setHp(0);
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, battery.id(), CombatRole.MAGE));

        assertEquals(3, jugg.getEnergy());
        assertEquals(1, jugg.getHand().size());
        assertTrue(jugg.getDiscardPile().isEmpty());
        assertEquals(0, boss.getShield());
        assertEquals(0, mage.getShield());
        assertEquals(0, mage.getPendingBonusEnergy());
    }

    @Test
    void vulnerableStrikeDealsFourFirstThenAppliesAdditiveVulnerableAndDecaysInEffectsPhase() {
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);

        engine.startCombat(state);

        CardInstance vuln1 = JuggernautDeckFactory.vulnerableStrike(1);
        CardInstance vuln2 = JuggernautDeckFactory.vulnerableStrike(2);
        CardInstance strike = JuggernautDeckFactory.defaultStrike(1);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(vuln1, vuln2, strike));

        // First Vulnerable Strike (null -> BOSS): deals 4 dmg FIRST (not self-boosted), then applies VULNERABLE(1)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, vuln1.id(), null);
        assertEquals(426, boss.getHp());
        assertEquals(1, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());

        // Second Vulnerable Strike: benefits from existing Vulnerable -> floor(4 * 1.25) = 5 dmg, stacks VULNERABLE -> 2
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, vuln2.id(), CombatRole.BOSS);
        assertEquals(421, boss.getHp());
        assertEquals(2, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());

        // Follow-up Default Strike: floor(6 * 1.25) = 7 dmg, Vulnerable preserved at 2
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike.id(), CombatRole.BOSS);
        assertEquals(414, boss.getHp());
        assertEquals(2, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());
        assertEquals(0, jugg.getEnergy());

        // Finish Turn 1 -> Turn 2 EFFECTS_PHASE decays VULNERABLE 2 -> 1
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);

        assertEquals(2, state.getTurnNumber());
        assertEquals(1, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());

        // Finish Turn 2 -> Turn 3 EFFECTS_PHASE decays VULNERABLE 1 -> expired
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);

        assertEquals(3, state.getTurnNumber());
        assertFalse(boss.hasStatus(StatusType.VULNERABLE));
    }

    @Test
    void vulnerableStrikeRejectsAllyTargetsWithoutSpendingEnergyOrCard() {
        CardInstance vuln = JuggernautDeckFactory.vulnerableStrike(1);
        jugg.getHand().add(vuln);

        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, vuln.id(), CombatRole.JUGGERNAUT));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, vuln.id(), CombatRole.MAGE));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, vuln.id(), CombatRole.BUFFER));

        assertEquals(3, jugg.getEnergy());
        assertEquals(1, jugg.getHand().size());
        assertTrue(jugg.getDiscardPile().isEmpty());
        assertEquals(430, boss.getHp());
        assertFalse(boss.hasStatus(StatusType.VULNERABLE));
    }

    @Test
    void dtoMapperSummarizesBatchThreeCardsCleanly() {
        jugg.getHand().addAll(List.of(
                JuggernautDeckFactory.shieldBattery(1),
                JuggernautDeckFactory.vulnerableStrike(1)
        ));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        List<CardDto> handDtos = response.party().get(CombatRole.JUGGERNAUT).hand();

        assertEquals("Grant 3 shield; Grant +1 Energy", handDtos.get(0).effectSummary());
        assertEquals("Deal 4 damage; Apply VULNERABLE (1)", handDtos.get(1).effectSummary());
    }

    private void populateBasicDeck(CombatantState hero, int count) {
        for (int i = 1; i <= count; i++) {
            hero.getDrawPile().add(new CardInstance(
                    hero.getRole() + "-basic-" + i,
                    "Basic-" + i,
                    hero.getRole(),
                    1,
                    Set.of(),
                    EffectSpec.DealDamage.normal(6),
                    null
            ));
        }
    }
}
