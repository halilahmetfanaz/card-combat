package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BossIntentType;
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

class JuggernautStanceCardsTest {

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
        state = new CombatState("juggernaut-batch-2", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void juggernautDeckFactoryContainsExactBatchTwoStanceCards() {
        List<CardInstance> deck = JuggernautDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> taunts = deck.stream()
                .filter(c -> JuggernautDeckFactory.TAUNT_STANCE_NAME.equals(c.name()))
                .toList();
        assertEquals(1, taunts.size());
        EffectSpec expectedTauntSpec = new EffectSpec.Composite(List.of(
                EffectSpec.GainShield.self(4),
                EffectSpec.SetFlag.taunt()
        ));
        for (CardInstance card : taunts) {
            assertEquals(CombatRole.JUGGERNAUT, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(expectedTauntSpec, card.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, card.onDiscardSpec());
        }

        List<CardInstance> thorns = deck.stream()
                .filter(c -> JuggernautDeckFactory.THORN_STANCE_NAME.equals(c.name()))
                .toList();
        assertEquals(2, thorns.size());
        EffectSpec expectedThornSpec = new EffectSpec.Composite(List.of(
                EffectSpec.GainShield.self(3),
                EffectSpec.ApplyStatus.add(StatusType.THORN, 4)
        ));
        for (CardInstance card : thorns) {
            assertEquals(CombatRole.JUGGERNAUT, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(expectedThornSpec, card.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, card.onDiscardSpec());
        }

        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.tauntStance(0));
        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.thornStance(-1));
    }

    @Test
    void tauntStanceGainsFourShieldLocksBossIntentAndClearsAfterBossTurn() {
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);

        engine.startCombat(state);
        // Force planned Boss target to MAGE so we verify Taunt overrides Intent and attack
        state.setPlannedBossTarget(CombatRole.MAGE);
        engine.updateBossIntent(state);
        assertEquals(BossIntentType.SINGLE_ATTACK, boss.getCurrentIntent().actionType());
        assertEquals(CombatRole.MAGE, boss.getCurrentIntent().targetRole());

        CardInstance taunt = JuggernautDeckFactory.tauntStance(1);
        jugg.getHand().clear();
        jugg.getHand().add(taunt);

        // Play Taunt Stance with null target (defaults to self)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, taunt.id(), null);
        assertEquals(4, jugg.getShield());
        assertTrue(jugg.getFlags().isTaunt());
        assertEquals(2, jugg.getEnergy());
        assertEquals(CombatRole.JUGGERNAUT, boss.getCurrentIntent().targetRole());

        // Advance to Boss turn -> Boss Warmup Poke (12) hits Juggernaut (4 shield + 8 HP), Mage untouched
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());

        engine.resolveBossTurn(state);
        assertEquals(62, jugg.getHp());
        assertEquals(45, mage.getHp());
        assertFalse(jugg.getFlags().isTaunt());
        assertEquals(0, jugg.getShield());
    }

    @Test
    void thornStanceGainsThreeShieldStacksAdditivelyReflectsPerHitAndClearsAfterBossTurn() {
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);

        engine.startCombat(state);
        state.setPlannedBossTarget(CombatRole.JUGGERNAUT);
        engine.updateBossIntent(state);

        CardInstance thorn1 = JuggernautDeckFactory.thornStance(1);
        CardInstance thorn2 = JuggernautDeckFactory.thornStance(2);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(thorn1, thorn2));

        // Play both copies in one turn -> 6 shield (3+3) and 8 Thorn (4+4)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, thorn1.id(), null);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, thorn2.id(), CombatRole.JUGGERNAUT);

        assertEquals(6, jugg.getShield());
        assertEquals(8, jugg.getStatus(StatusType.THORN).orElseThrow().stacks());
        assertEquals(1, jugg.getEnergy());

        // Boss hits Juggernaut for 12 (6 shield + 6 HP) -> reflects 8 dmg to Boss (370 -> 362)
        // Then Thorn clears at end of Boss turn
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);

        assertEquals(64, jugg.getHp());
        assertEquals(422, boss.getHp());
        assertFalse(jugg.hasStatus(StatusType.THORN));
    }

    @Test
    void tauntStanceAndThornStanceCoexistAndSynergizeAgainstBoss() {
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);

        engine.startCombat(state);
        state.setPlannedBossTarget(CombatRole.BUFFER);
        engine.updateBossIntent(state);

        CardInstance taunt = JuggernautDeckFactory.tauntStance(1);
        CardInstance thorn = JuggernautDeckFactory.thornStance(1);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(taunt, thorn));

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, taunt.id(), null);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, thorn.id(), null);

        // Both stances active together: 4 + 3 = 7 shield, Taunt = true, Thorn = 4
        assertEquals(7, jugg.getShield());
        assertTrue(jugg.getFlags().isTaunt());
        assertEquals(4, jugg.getStatus(StatusType.THORN).orElseThrow().stacks());
        assertEquals(CombatRole.JUGGERNAUT, boss.getCurrentIntent().targetRole());

        // Boss single-target redirected to Juggernaut (12 dmg -> 7 shield + 5 HP), takes 4 Thorn
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);

        assertEquals(65, jugg.getHp());
        assertEquals(50, buffer.getHp());
        assertEquals(426, boss.getHp());
        assertFalse(jugg.getFlags().isTaunt());
        assertFalse(jugg.hasStatus(StatusType.THORN));
    }

    @Test
    void stanceCardsRejectOtherHeroesAndBossWithoutSpendingEnergyOrCard() {
        CardInstance taunt = JuggernautDeckFactory.tauntStance(1);
        CardInstance thorn = JuggernautDeckFactory.thornStance(1);
        jugg.getHand().addAll(List.of(taunt, thorn));

        for (CardInstance card : List.of(taunt, thorn)) {
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, card.id(), CombatRole.MAGE));
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, card.id(), CombatRole.BUFFER));
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, card.id(), CombatRole.BOSS));
        }

        assertEquals(3, jugg.getEnergy());
        assertEquals(2, jugg.getHand().size());
        assertTrue(jugg.getDiscardPile().isEmpty());
        assertEquals(0, jugg.getShield());
        assertFalse(jugg.getFlags().isTaunt());
        assertFalse(jugg.hasStatus(StatusType.THORN));
        assertEquals(0, mage.getShield());
        assertFalse(mage.hasStatus(StatusType.THORN));
    }

    @Test
    void dtoMapperSummarizesBatchTwoStanceCardsCleanly() {
        jugg.getHand().addAll(List.of(
                JuggernautDeckFactory.tauntStance(1),
                JuggernautDeckFactory.thornStance(1)
        ));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        List<CardDto> handDtos = response.party().get(CombatRole.JUGGERNAUT).hand();

        assertEquals("Gain 4 shield; Activate Taunt", handDtos.get(0).effectSummary());
        assertEquals("Gain 3 shield; Apply THORN (4)", handDtos.get(1).effectSummary());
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
