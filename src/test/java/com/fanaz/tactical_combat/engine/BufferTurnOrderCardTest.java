package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import com.fanaz.tactical_combat.service.CombatSessionService;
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

class BufferTurnOrderCardTest {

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
        state = new CombatState("buffer-batch-4", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void bufferDeckFactoryContainsExactTurnOrderCard() {
        List<CardInstance> deck = BufferDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> turnOrders = deck.stream()
                .filter(c -> BufferDeckFactory.TURN_ORDER_NAME.equals(c.name()))
                .toList();
        assertEquals(1, turnOrders.size());

        CardInstance card = turnOrders.get(0);
        assertEquals("buffer-turn-order-1", card.id());
        assertEquals(CombatRole.BUFFER, card.ownerRole());
        assertEquals(1, card.cost());
        assertTrue(card.tags().isEmpty());
        assertFalse(card.isExhaust());
        assertEquals(EffectSpec.QueueBonusTurn.single(), card.effectSpec());
        assertEquals(EffectSpec.None.INSTANCE, card.onDiscardSpec());
    }

    @Test
    void turnOrderQueuesAllyBonusTurnBeforeBossWithStandardRulesAndComboBuffs() {
        populateBasicDeck(jugg, 16);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);

        engine.startCombat(state);
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());

        // Buffer plays Tactical Order (1E) + Empower (1E) + Turn Order (1E) all on Juggernaut
        CardInstance tacticalOrder = BufferDeckFactory.tacticalOrder(1);
        CardInstance empower = BufferDeckFactory.empower(1);
        CardInstance turnOrder = BufferDeckFactory.turnOrder(1);
        buffer.getHand().clear();
        buffer.getHand().addAll(List.of(tacticalOrder, empower, turnOrder));

        engine.executePlayCard(state, CombatRole.BUFFER, tacticalOrder.id(), CombatRole.JUGGERNAUT);
        engine.executePlayCard(state, CombatRole.BUFFER, empower.id(), CombatRole.JUGGERNAUT);
        engine.executePlayCard(state, CombatRole.BUFFER, turnOrder.id(), CombatRole.JUGGERNAUT);

        // Turn Order moves to discardPile (not exhaustPile) and stays in BUFFER_TURN until manual End Turn
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
        assertEquals(0, buffer.getEnergy());
        assertTrue(buffer.getDiscardPile().contains(turnOrder));
        assertTrue(buffer.getExhaustPile().isEmpty());
        assertEquals(List.of(CombatRole.JUGGERNAUT), List.copyOf(state.getBonusTurnQueue()));

        // Buffer ends turn -> Juggernaut takes normal Turn 1 with 4E (3+1), 5 cards (4+1), +3 Empower
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.JUGGERNAUT_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertEquals(4, jugg.getEnergy());
        assertEquals(5, jugg.getHand().size());
        assertEquals(3, jugg.getStatus(StatusType.EMPOWER).orElseThrow().stacks());
        assertEquals(2, jugg.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());

        // Juggernaut ends without attacking (Empower 2 -> 1), Mage ends -> Juggernaut BONUS_TURN ahead of Boss
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(1, jugg.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());
        assertEquals(TurnPhase.MAGE_TURN, state.getPhase());
        engine.endTurn(state, CombatRole.MAGE);

        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertEquals(3, jugg.getEnergy());
        assertEquals(4, jugg.getHand().size());

        // Ending bonus turn expires remaining Empower (1 -> 0) and transitions to BOSS_TURN
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertFalse(jugg.hasStatus(StatusType.EMPOWER));
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());
        assertEquals(CombatRole.BOSS, state.getActiveActorRole());

        // Boss resolves turn -> Turn 2 base cycle resumes on BUFFER_TURN
        engine.resolveBossTurn(state);
        assertEquals(2, state.getTurnNumber());
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
        assertEquals(CombatRole.BUFFER, state.getActiveActorRole());
        assertEquals(3, buffer.getEnergy());
        assertEquals(4, buffer.getHand().size());
    }

    @Test
    void turnOrderDefaultsToSelfWhenTargetRoleIsNull() {
        populateBasicDeck(jugg, 10);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);

        engine.startCombat(state);

        CardInstance turnOrder = BufferDeckFactory.turnOrder(1);
        buffer.getHand().clear();
        buffer.getHand().add(turnOrder);

        // null targetRole defaults to BUFFER (self)
        engine.executePlayCard(state, CombatRole.BUFFER, turnOrder.id(), null);
        assertEquals(List.of(CombatRole.BUFFER), List.copyOf(state.getBonusTurnQueue()));

        engine.endTurn(state, CombatRole.BUFFER);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.BUFFER, state.getActiveActorRole());
        assertEquals(3, buffer.getEnergy());
        assertEquals(4, buffer.getHand().size());

        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());
    }

    @Test
    void duplicatePlaysAndBonusTurnChainingFollowStrictFifoOrderAndLogWarningAtThree() {
        populateBasicDeck(jugg, 16);
        populateBasicDeck(mage, 12);
        populateBasicDeck(buffer, 12);

        engine.startCombat(state);

        // Buffer queues BUFFER first, then JUGGERNAUT (duplicate/multi-play in same turn) -> FIFO: [BUFFER, JUGGERNAUT]
        CardInstance to1 = BufferDeckFactory.turnOrder(1);
        CardInstance to2 = BufferDeckFactory.turnOrder(2);
        buffer.getHand().clear();
        buffer.getHand().addAll(List.of(to1, to2));

        engine.executePlayCard(state, CombatRole.BUFFER, to1.id(), CombatRole.BUFFER);
        engine.executePlayCard(state, CombatRole.BUFFER, to2.id(), CombatRole.JUGGERNAUT);
        assertEquals(List.of(CombatRole.BUFFER, CombatRole.JUGGERNAUT), List.copyOf(state.getBonusTurnQueue()));

        // Finish base cycle (BUFFER -> JUGGERNAUT -> MAGE) -> Bonus Turn #1 is BUFFER (FIFO front)
        engine.endTurn(state, CombatRole.BUFFER);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.BUFFER, state.getActiveActorRole());

        // During BUFFER's bonus turn, Buffer plays Turn Order on JUGGERNAUT again (duplicate hero target!)
        // Strict FIFO appends to back: queue becomes [JUGGERNAUT, JUGGERNAUT]
        CardInstance to3 = BufferDeckFactory.turnOrder(3);
        buffer.getHand().add(to3);
        engine.executePlayCard(state, CombatRole.BUFFER, to3.id(), CombatRole.JUGGERNAUT);
        assertEquals(List.of(CombatRole.JUGGERNAUT, CombatRole.JUGGERNAUT), List.copyOf(state.getBonusTurnQueue()));

        // Bonus Turn #2 -> JUGGERNAUT
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertFalse(state.getCombatLog().stream().anyMatch(log -> log.contains("[WARNING] Long bonus-turn chain")));

        // Bonus Turn #3 -> JUGGERNAUT again (duplicate allowed, triggers >=3 warning)
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertTrue(state.getCombatLog().stream().anyMatch(log -> log.contains("[WARNING] Long bonus-turn chain")));

        // After all 3 FIFO bonus turns finish -> BOSS_TURN
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());
    }

    @Test
    void turnOrderRejectsBossAndDeadAllyWithoutSpendingEnergyOrQueueing() {
        CardInstance turnOrder = BufferDeckFactory.turnOrder(1);
        buffer.getHand().add(turnOrder);

        // Cannot target BOSS -> IllegalArgumentException (400)
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, turnOrder.id(), CombatRole.BOSS));
        assertEquals(3, buffer.getEnergy());
        assertEquals(1, buffer.getHand().size());
        assertTrue(state.getBonusTurnQueue().isEmpty());

        // Cannot target dead ally -> IllegalStateException (409)
        mage.setHp(0);
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, turnOrder.id(), CombatRole.MAGE));
        assertEquals(3, buffer.getEnergy());
        assertEquals(1, buffer.getHand().size());
        assertTrue(buffer.getDiscardPile().isEmpty());
        assertTrue(state.getBonusTurnQueue().isEmpty());

        // EffectSpec validation rejects non-positive turns
        assertThrows(IllegalArgumentException.class, () -> new EffectSpec.QueueBonusTurn(0));
        assertThrows(IllegalArgumentException.class, () -> new EffectSpec.QueueBonusTurn(-1));
    }

    @Test
    void sessionServiceDoesNotAutoRunBossUntilBonusTurnFinishes() {
        CombatSessionService service = new CombatSessionService();
        CombatState sessionState = service.startCombat(42L);
        String sessionId = sessionState.getSessionId();

        assertEquals(TurnPhase.BUFFER_TURN, sessionState.getPhase());

        // Place Turn Order directly in Buffer's hand and play via session service
        CardInstance turnOrder = BufferDeckFactory.turnOrder(99);
        sessionState.getHero(CombatRole.BUFFER).getHand().add(turnOrder);
        service.playCard(sessionId, CombatRole.BUFFER, turnOrder.id(), CombatRole.MAGE);

        // Finish base cycle (BUFFER -> JUGGERNAUT -> MAGE) -> transitions to MAGE's BONUS_TURN (Boss does NOT run yet)
        service.endTurn(sessionId, CombatRole.BUFFER);
        service.endTurn(sessionId, CombatRole.JUGGERNAUT);
        service.endTurn(sessionId, CombatRole.MAGE);
        assertEquals(1, sessionState.getTurnNumber());
        assertEquals(TurnPhase.BONUS_TURN, sessionState.getPhase());
        assertEquals(CombatRole.MAGE, sessionState.getActiveActorRole());

        // Ending Mage's bonus turn auto-runs Boss turn and advances to Turn 2 BUFFER_TURN
        service.endTurn(sessionId, CombatRole.MAGE);
        assertEquals(2, sessionState.getTurnNumber());
        assertEquals(TurnPhase.BUFFER_TURN, sessionState.getPhase());
        assertEquals(CombatRole.BUFFER, sessionState.getActiveActorRole());
    }

    @Test
    void dtoMapperSummarizesTurnOrderAndExposesBonusTurnQueue() {
        CardInstance turnOrder = BufferDeckFactory.turnOrder(1);
        buffer.getHand().add(turnOrder);

        CombatStateResponse beforePlay = CombatDtoMapper.toResponse(state);
        CardDto cardDto = beforePlay.party().get(CombatRole.BUFFER).hand().get(0);
        assertEquals("Queue 1 bonus turn before Boss", cardDto.effectSummary());
        assertTrue(beforePlay.bonusTurnQueue().isEmpty());

        engine.executePlayCard(state, CombatRole.BUFFER, turnOrder.id(), CombatRole.MAGE);
        CombatStateResponse afterPlay = CombatDtoMapper.toResponse(state);
        assertEquals(List.of(CombatRole.MAGE), afterPlay.bonusTurnQueue());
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
