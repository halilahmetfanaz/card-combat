package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CardTag;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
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

class BufferBuffCardsTest {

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
        state = new CombatState("buffer-batch-2", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void bufferDeckFactoryContainsBatchTwoBuffCards() {
        List<CardInstance> deck = BufferDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> tacticalOrders = deck.stream()
                .filter(c -> BufferDeckFactory.TACTICAL_ORDER_NAME.equals(c.name()))
                .toList();
        assertEquals(2, tacticalOrders.size());
        EffectSpec expectedTacticalOrderSpec = new EffectSpec.Composite(List.of(
                new EffectSpec.GrantEnergy(1),
                new EffectSpec.DrawCards(1)
        ));
        for (CardInstance card : tacticalOrders) {
            assertEquals(CombatRole.BUFFER, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(expectedTacticalOrderSpec, card.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, card.onDiscardSpec());
        }

        List<CardInstance> empowers = deck.stream()
                .filter(c -> BufferDeckFactory.EMPOWER_NAME.equals(c.name()))
                .toList();
        assertEquals(2, empowers.size());
        for (CardInstance card : empowers) {
            assertEquals(CombatRole.BUFFER, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(new EffectSpec.ApplyEmpower(3), card.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, card.onDiscardSpec());
        }
    }

    @Test
    void tacticalOrderOnInactiveAllyQueuesPendingEnergyAndDrawForNextTurnAndStacks() {
        populateBasicDeck(jugg, 12);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);

        engine.startCombat(state);
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());

        CardInstance order1 = BufferDeckFactory.tacticalOrder(1);
        CardInstance order2 = BufferDeckFactory.tacticalOrder(2);
        buffer.getHand().clear();
        buffer.getHand().addAll(List.of(order1, order2));

        // Play Tactical Order twice targeting inactive ally JUGGERNAUT
        engine.executePlayCard(state, CombatRole.BUFFER, order1.id(), CombatRole.JUGGERNAUT);
        engine.executePlayCard(state, CombatRole.BUFFER, order2.id(), CombatRole.JUGGERNAUT);

        assertEquals(1, buffer.getEnergy());
        assertEquals(2, jugg.getPendingBonusEnergy());
        assertEquals(2, jugg.getPendingBonusDraw());
        assertTrue(jugg.getHand().isEmpty());

        // End Buffer's turn -> Juggernaut starts Turn 1 immediately with stacked pending buffs
        engine.endTurn(state, CombatRole.BUFFER);

        assertEquals(1, state.getTurnNumber());
        assertEquals(TurnPhase.JUGGERNAUT_TURN, state.getPhase());
        // Base 3 Energy + 2 pending = 5; Base 4 Draw + 2 pending = 6
        assertEquals(5, jugg.getEnergy());
        assertEquals(6, jugg.getHand().size());
        assertEquals(0, jugg.getPendingBonusEnergy());
        assertEquals(0, jugg.getPendingBonusDraw());
    }

    @Test
    void tacticalOrderPendingBuffsApplyOnBonusTurnImmediatelyAndResetBeforeNextCycle() {
        populateBasicDeck(jugg, 16);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 12);

        engine.startCombat(state);
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());

        // Queue a bonus turn for Buffer, advance through JUGGERNAUT -> MAGE -> BUFFER BONUS_TURN
        engine.queueBonusTurn(state, CombatRole.BUFFER);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.BUFFER, state.getActiveActorRole());

        // On Buffer's bonus turn, play Tactical Order on Juggernaut + queue Juggernaut bonus turn
        CardInstance order = BufferDeckFactory.tacticalOrder(1);
        buffer.getHand().clear();
        buffer.getHand().add(order);
        engine.executePlayCard(state, CombatRole.BUFFER, order.id(), CombatRole.JUGGERNAUT);
        engine.queueBonusTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.BUFFER);

        // Juggernaut's bonus turn triggers pending +1 Energy and +1 Draw
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertEquals(4, jugg.getEnergy());
        assertEquals(5, jugg.getHand().size());
        assertEquals(0, jugg.getPendingBonusEnergy());
        assertEquals(0, jugg.getPendingBonusDraw());

        // End bonus turn -> Boss acts -> Turn 2 BUFFER -> JUGGERNAUT gets normal 3 Energy and 4 cards
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.resolveBossTurn(state);
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.JUGGERNAUT_TURN, state.getPhase());
        assertEquals(3, jugg.getEnergy());
        assertEquals(4, jugg.getHand().size());
    }

    @Test
    void tacticalOrderOnSelfGrantsImmediateEnergyAndDrawWithoutSelfRedrawOrFalseOverflow() {
        // Fill Buffer's hand to MAX_HAND_SIZE (8): Tactical Order + 7 filler cards
        CardInstance order = BufferDeckFactory.tacticalOrder(1);
        buffer.getHand().add(order);
        for (int i = 1; i <= 7; i++) {
            buffer.getHand().add(new CardInstance(
                    "fill-" + i, "Filler " + i, CombatRole.BUFFER, 1,
                    Set.of(), EffectSpec.None.INSTANCE, null
            ));
        }
        // Empty drawPile, 1 card in discardPile -> reshuffle should draw that card, NOT Tactical Order itself
        CardInstance discardCard = BufferDeckFactory.classicStrike(1);
        buffer.getDiscardPile().add(discardCard);

        assertEquals(8, buffer.getHand().size());

        // Play Tactical Order with null targetRole (defaults to self)
        engine.executePlayCard(state, CombatRole.BUFFER, order.id(), null);

        // Spent 1E, gained +1E immediately -> still 3E; no pending carry-over
        assertEquals(3, buffer.getEnergy());
        assertEquals(0, buffer.getPendingBonusEnergy());
        assertEquals(0, buffer.getPendingBonusDraw());

        // Played card left hand (7), drew discardCard into hand (8), played Tactical Order moved to discard
        assertEquals(8, buffer.getHand().size());
        assertTrue(buffer.getHand().contains(discardCard));
        assertFalse(buffer.getHand().contains(order));
        assertEquals(List.of(order), buffer.getDiscardPile());
    }

    @Test
    void empowerAppliesFlatDamageStacksAdditivelyRefreshesTurnsAndConsumesOnHit() {
        CardInstance empower1 = BufferDeckFactory.empower(1);
        CardInstance empower2 = BufferDeckFactory.empower(2);
        buffer.getHand().addAll(List.of(empower1, empower2));

        // Empower target ally (Juggernaut): +3 flat dmg, 2 own turns
        engine.executePlayCard(state, CombatRole.BUFFER, empower1.id(), CombatRole.JUGGERNAUT);
        assertEquals(3, jugg.getStatus(StatusType.EMPOWER).orElseThrow().stacks());
        assertEquals(2, jugg.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());

        // Simulate 1 own turn passing without dealing damage -> 1 turn left
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(1, jugg.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());

        // Second Empower stacks to +6 and refreshes duration back to 2 own turns
        engine.executePlayCard(state, CombatRole.BUFFER, empower2.id(), CombatRole.JUGGERNAUT);
        assertEquals(6, jugg.getStatus(StatusType.EMPOWER).orElseThrow().stacks());
        assertEquals(2, jugg.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());

        // Juggernaut deals 6 base + 6 Empower = 12 damage and consumes Empower
        CardInstance juggStrike = new CardInstance(
                "jugg-s1", "Default Strike", CombatRole.JUGGERNAUT, 1,
                Set.of(), EffectSpec.DealDamage.normal(6), null
        );
        jugg.getHand().add(juggStrike);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, juggStrike.id(), CombatRole.BOSS);

        assertEquals(418, boss.getHp());
        assertFalse(jugg.hasStatus(StatusType.EMPOWER));
    }

    @Test
    void empowerDefaultsToSelfWhenTargetRoleIsNull() {
        CardInstance empower = BufferDeckFactory.empower(1);
        CardInstance strike = BufferDeckFactory.classicStrike(1);
        buffer.getHand().addAll(List.of(empower, strike));

        engine.executePlayCard(state, CombatRole.BUFFER, empower.id(), null);
        assertEquals(3, buffer.getStatus(StatusType.EMPOWER).orElseThrow().stacks());
        assertEquals(2, buffer.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());

        // Buffer attacks immediately: 6 + 3 = 9 damage
        engine.executePlayCard(state, CombatRole.BUFFER, strike.id(), CombatRole.BOSS);
        assertEquals(421, boss.getHp());
        assertFalse(buffer.hasStatus(StatusType.EMPOWER));
    }

    @Test
    void buffCardsRejectBossAndDeadAllyWithoutSpendingEnergyOrRemovingCard() {
        CardInstance order = BufferDeckFactory.tacticalOrder(1);
        CardInstance empower = BufferDeckFactory.empower(1);
        buffer.getHand().addAll(List.of(order, empower));

        // Reject BOSS target -> 400 IllegalArgumentException
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, order.id(), CombatRole.BOSS));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, empower.id(), CombatRole.BOSS));
        assertEquals(3, buffer.getEnergy());
        assertEquals(2, buffer.getHand().size());
        assertTrue(buffer.getDiscardPile().isEmpty());

        // Reject dead ally -> 409 IllegalStateException
        mage.setHp(0);
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, order.id(), CombatRole.MAGE));
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, empower.id(), CombatRole.MAGE));
        assertEquals(3, buffer.getEnergy());
        assertEquals(2, buffer.getHand().size());
        assertEquals(0, mage.getPendingBonusEnergy());
        assertEquals(0, mage.getPendingBonusDraw());
        assertFalse(mage.hasStatus(StatusType.EMPOWER));
    }

    @Test
    void compositeExecutesSubEffectsDeterministicallyInListOrder() {
        // Order A: GrantEnergy(1) -> DrawCards(1) on self works in exact sequence
        // Order B: ApplyEmpower(3) then GainShield(4) vs different ordering test with damage
        CardInstance empowerThenShield = new CardInstance(
                "comp-1", "Empower First", CombatRole.BUFFER, 1, Set.of(),
                new EffectSpec.Composite(List.of(
                        new EffectSpec.ApplyEmpower(3),
                        new EffectSpec.GainShield(4)
                )),
                null
        );
        buffer.getHand().add(empowerThenShield);

        engine.executePlayCard(state, CombatRole.BUFFER, empowerThenShield.id(), CombatRole.JUGGERNAUT);

        assertEquals(3, jugg.getStatus(StatusType.EMPOWER).orElseThrow().stacks());
        assertEquals(4, jugg.getShield());
        // Verify log order confirms Empower executed strictly before Shield
        List<String> log = state.getCombatLog();
        int empowerIdx = indexOfContaining(log, "applied +3 Empower to JUGGERNAUT");
        int shieldIdx = indexOfContaining(log, "JUGGERNAUT gained 4 shield");
        assertTrue(empowerIdx >= 0 && shieldIdx > empowerIdx,
                "Expected Empower log before Shield log, got: " + log);

        // Composite validation rejects empty or null list
        assertThrows(IllegalArgumentException.class, () -> new EffectSpec.Composite(List.of()));
        assertThrows(NullPointerException.class, () -> new EffectSpec.Composite(null));
    }

    @Test
    void dtoMapperSummarizesBatchTwoBuffCardsCleanly() {
        buffer.getHand().add(BufferDeckFactory.tacticalOrder(1));
        buffer.getHand().add(BufferDeckFactory.empower(1));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        List<CardDto> handDtos = response.party().get(CombatRole.BUFFER).hand();

        assertEquals("Grant +1 Energy; Draw 1 card", handDtos.get(0).effectSummary());
        assertEquals("Apply +3 Empower", handDtos.get(1).effectSummary());
    }

    @Test
    void tacticalOrderPendingDrawRespectsHandCapOverflowWithRetainedCards() {
        populateBasicDeck(jugg, 12);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);

        engine.startCombat(state);
        // Give Juggernaut 5 RETAIN cards in hand so when Juggernaut starts Turn 1 right after Buffer,
        // drawing 4 + 1 = 5 overflows 2 cards (cap 8)
        jugg.getHand().clear();
        for (int i = 1; i <= 5; i++) {
            jugg.getHand().add(new CardInstance(
                    "ret-" + i, "Retained " + i, CombatRole.JUGGERNAUT, 1,
                    Set.of(CardTag.RETAIN), EffectSpec.None.INSTANCE, null
            ));
        }

        CardInstance order = BufferDeckFactory.tacticalOrder(1);
        buffer.getHand().clear();
        buffer.getHand().add(order);
        engine.executePlayCard(state, CombatRole.BUFFER, order.id(), CombatRole.JUGGERNAUT);

        engine.endTurn(state, CombatRole.BUFFER);

        // 5 retained + 3 drawn to cap (8), 2 overflowed to discardPile
        assertEquals(TurnPhase.JUGGERNAUT_TURN, state.getPhase());
        assertEquals(8, jugg.getHand().size());
        assertEquals(2, jugg.getDiscardPile().size());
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

    private int indexOfContaining(List<String> lines, String substring) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(substring)) {
                return i;
            }
        }
        return -1;
    }
}
