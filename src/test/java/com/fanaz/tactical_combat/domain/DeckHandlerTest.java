package com.fanaz.tactical_combat.domain;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DeckHandlerTest {

    private static CardInstance card(String id, CardTag... tags) {
        return new CardInstance(
                id,
                "Card-" + id,
                CombatRole.MAGE,
                1,
                Set.of(tags),
                new EffectSpec.Placeholder("effect-" + id),
                EffectSpec.None.INSTANCE
        );
    }

    @Test
    void drawForTurnStartAlwaysDrawsFourEvenWithRetainedCards() {
        DeckHandler handler = new DeckHandler(new Random(42L));
        CombatantState mage = CombatantState.createMage("mage");

        mage.getHand().add(card("ret-1", CardTag.RETAIN));
        mage.getHand().add(card("ret-2", CardTag.RETAIN));
        for (int i = 1; i <= 6; i++) {
            mage.getDrawPile().add(card("d-" + i));
        }

        DeckHandler.DrawResult result = handler.drawForTurnStart(mage);

        assertEquals(4, result.drawnToHand().size());
        assertTrue(result.overflowedToDiscard().isEmpty());
        assertEquals(0, result.reshuffleCount());
        assertEquals(6, mage.getHand().size());
        assertEquals(2, mage.getDrawPile().size());
    }

    @Test
    void drawReshufflesDiscardIntoDrawMidDraw() {
        DeckHandler handler = new DeckHandler(new Random(7L));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");

        jugg.getDrawPile().add(card("d-1"));
        jugg.getDrawPile().add(card("d-2"));
        jugg.getDiscardPile().add(card("disc-1"));
        jugg.getDiscardPile().add(card("disc-2"));
        jugg.getDiscardPile().add(card("disc-3"));

        DeckHandler.DrawResult result = handler.drawForTurnStart(jugg);

        assertEquals(4, result.drawnToHand().size());
        assertEquals(1, result.reshuffleCount());
        assertEquals(4, jugg.getHand().size());
        assertEquals(1, jugg.getDrawPile().size());
        assertTrue(jugg.getDiscardPile().isEmpty());
    }

    @Test
    void drawStopsCleanlyWhenBothDrawAndDiscardAreEmpty() {
        DeckHandler handler = new DeckHandler(new Random(1L));
        CombatantState buffer = CombatantState.createBuffer("buf");

        buffer.getDrawPile().add(card("only-1"));

        DeckHandler.DrawResult result = handler.drawForTurnStart(buffer);

        assertEquals(1, result.drawnToHand().size());
        assertEquals(0, result.reshuffleCount());
        assertEquals(1, buffer.getHand().size());
        assertTrue(buffer.getDrawPile().isEmpty());
        assertTrue(buffer.getDiscardPile().isEmpty());
    }

    @Test
    void handCapEightOverflowsExtraCardsDirectlyToDiscard() {
        DeckHandler handler = new DeckHandler(new Random(10L));
        CombatantState mage = CombatantState.createMage("mage");

        for (int i = 1; i <= 6; i++) {
            mage.getHand().add(card("h-" + i));
        }
        for (int i = 1; i <= 4; i++) {
            mage.getDrawPile().add(card("d-" + i, CardTag.DISCARD_TRIGGER));
        }

        DeckHandler.DrawResult result = handler.drawForTurnStart(mage);

        assertEquals(2, result.drawnToHand().size());
        assertEquals(2, result.overflowedToDiscard().size());
        assertEquals(DeckHandler.MAX_HAND_SIZE, mage.getHand().size());
        assertEquals(2, mage.getDiscardPile().size());
        assertTrue(mage.getDrawPile().isEmpty());
    }

    @Test
    void overflowWhenHandIsFullAndDrawPileEmptyReshufflesAndMillsToDiscard() {
        DeckHandler handler = new DeckHandler(new Random(99L));
        CombatantState mage = CombatantState.createMage("mage");

        for (int i = 1; i <= DeckHandler.MAX_HAND_SIZE; i++) {
            mage.getHand().add(card("h-" + i));
        }
        mage.getDiscardPile().add(card("disc-1"));
        mage.getDiscardPile().add(card("disc-2"));

        DeckHandler.DrawResult result = handler.drawCards(mage, 1);

        assertTrue(result.drawnToHand().isEmpty());
        assertEquals(1, result.overflowedToDiscard().size());
        assertEquals(1, result.reshuffleCount());
        assertEquals(DeckHandler.MAX_HAND_SIZE, mage.getHand().size());
        assertEquals(1, mage.getDrawPile().size());
        assertEquals(1, mage.getDiscardPile().size());
    }

    @Test
    void explicitDiscardFlagsOnDiscardTriggerAndThrowsWhenMissing() {
        DeckHandler handler = new DeckHandler(new Random(5L));
        CombatantState mage = CombatantState.createMage("mage");

        CardInstance normal = card("n-1");
        CardInstance ash = card("ash-1", CardTag.UNPLAYABLE, CardTag.DISCARD_TRIGGER);
        mage.getHand().add(normal);
        mage.getHand().add(ash);

        DeckHandler.DiscardResult normalRes = handler.discardFromHandExplicitly(mage, "n-1");
        assertEquals(normal, normalRes.discardedCard());
        assertFalse(normalRes.shouldTriggerOnDiscard());

        DeckHandler.DiscardResult ashRes = handler.discardFromHandExplicitly(mage, "ash-1");
        assertEquals(ash, ashRes.discardedCard());
        assertTrue(ashRes.shouldTriggerOnDiscard());

        assertTrue(mage.getHand().isEmpty());
        assertEquals(2, mage.getDiscardPile().size());
        assertThrows(IllegalArgumentException.class,
                () -> handler.discardFromHandExplicitly(mage, "does-not-exist"));
    }

    @Test
    void endTurnDiscardKeepsRetainCardsAndDiscardsOthers() {
        DeckHandler handler = new DeckHandler(new Random(3L));
        CombatantState mage = CombatantState.createMage("mage");

        CardInstance retained = card("r-1", CardTag.RETAIN);
        CardInstance normal = card("n-1");
        CardInstance ash = card("ash-1", CardTag.DISCARD_TRIGGER);
        mage.getHand().add(retained);
        mage.getHand().add(normal);
        mage.getHand().add(ash);

        DeckHandler.EndTurnDiscardResult result = handler.discardHandAtTurnEnd(mage);

        assertEquals(1, result.retained().size());
        assertEquals(retained, result.retained().get(0));
        assertEquals(2, result.discarded().size());
        assertEquals(1, mage.getHand().size());
        assertEquals(2, mage.getDiscardPile().size());
    }

    @Test
    void playedCardMovesToExhaustOrDiscardPile() {
        DeckHandler handler = new DeckHandler(new Random(3L));
        CombatantState buffer = CombatantState.createBuffer("buf");

        CardInstance exhaustCard = card("ex-1", CardTag.EXHAUST);
        CardInstance normalCard = card("n-1");
        buffer.getHand().add(exhaustCard);
        buffer.getHand().add(normalCard);

        handler.movePlayedCardAfterResolution(buffer, exhaustCard);
        handler.movePlayedCardAfterResolution(buffer, normalCard);

        assertTrue(buffer.getHand().isEmpty());
        assertEquals(1, buffer.getExhaustPile().size());
        assertEquals(exhaustCard, buffer.getExhaustPile().get(0));
        assertEquals(1, buffer.getDiscardPile().size());
        assertEquals(normalCard, buffer.getDiscardPile().get(0));
    }
}
