package com.fanaz.tactical_combat.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Handles deck, hand, reshuffle, overflow, and discard rules per CONTEXT.md.
 */
public class DeckHandler {

    public static final int TURN_DRAW_COUNT = 4;
    public static final int MAX_HAND_SIZE = 8;

    private final Random random;

    public DeckHandler() {
        this(new Random());
    }

    public DeckHandler(Random random) {
        this.random = Objects.requireNonNull(random, "random must not be null");
    }

    public record DrawResult(
            List<CardInstance> drawnToHand,
            List<CardInstance> overflowedToDiscard,
            int reshuffleCount
    ) {
        public DrawResult {
            drawnToHand = List.copyOf(drawnToHand);
            overflowedToDiscard = List.copyOf(overflowedToDiscard);
        }

        public int totalDrawn() {
            return drawnToHand.size() + overflowedToDiscard.size();
        }
    }

    public record DiscardResult(
            CardInstance discardedCard,
            boolean shouldTriggerOnDiscard
    ) {
        public DiscardResult {
            Objects.requireNonNull(discardedCard, "discardedCard must not be null");
        }
    }

    public record EndTurnDiscardResult(
            List<CardInstance> discarded,
            List<CardInstance> retained
    ) {
        public EndTurnDiscardResult {
            discarded = List.copyOf(discarded);
            retained = List.copyOf(retained);
        }
    }

    public void shuffleDrawPile(CombatantState combatant) {
        Objects.requireNonNull(combatant, "combatant must not be null");
        Collections.shuffle(combatant.getDrawPile(), random);
    }

    /**
     * Draws 4 cards at the start of a character's turn.
     * Existing RETAIN cards remain in hand; any card drawn beyond MAX_HAND_SIZE (8)
     * overflows straight to discardPile without firing onDiscard hooks.
     */
    public DrawResult drawForTurnStart(CombatantState combatant) {
        return drawCards(combatant, TURN_DRAW_COUNT);
    }

    /**
     * Draws up to {@code count} cards from drawPile.
     * If drawPile is empty mid-draw and discardPile is non-empty, discardPile is
     * shuffled into drawPile and drawing continues.
     * If hand is already at MAX_HAND_SIZE (8), the drawn card goes straight to
     * discardPile (overflow does NOT fire onDiscard hooks).
     */
    public DrawResult drawCards(CombatantState combatant, int count) {
        Objects.requireNonNull(combatant, "combatant must not be null");
        if (count < 0) {
            throw new IllegalArgumentException("draw count must not be negative");
        }
        if (count == 0) {
            return new DrawResult(List.of(), List.of(), 0);
        }

        List<CardInstance> drawnToHand = new ArrayList<>();
        List<CardInstance> overflowedToDiscard = new ArrayList<>();
        int reshuffleCount = 0;

        List<CardInstance> drawPile = combatant.getDrawPile();
        List<CardInstance> discardPile = combatant.getDiscardPile();
        List<CardInstance> hand = combatant.getHand();

        for (int i = 0; i < count; i++) {
            if (drawPile.isEmpty()) {
                if (discardPile.isEmpty()) {
                    break;
                }
                drawPile.addAll(discardPile);
                discardPile.clear();
                Collections.shuffle(drawPile, random);
                reshuffleCount++;
            }

            CardInstance top = drawPile.remove(0);
            if (hand.size() < MAX_HAND_SIZE) {
                hand.add(top);
                drawnToHand.add(top);
            } else {
                discardPile.add(top);
                overflowedToDiscard.add(top);
            }
        }

        return new DrawResult(drawnToHand, overflowedToDiscard, reshuffleCount);
    }

    /**
     * Explicitly discards a card from hand by card id.
     * Explicit discards may fire onDiscard hooks if the card has a discard trigger.
     */
    public DiscardResult discardFromHandExplicitly(CombatantState combatant, String cardId) {
        Objects.requireNonNull(combatant, "combatant must not be null");
        Objects.requireNonNull(cardId, "cardId must not be null");

        List<CardInstance> hand = combatant.getHand();
        Iterator<CardInstance> iterator = hand.iterator();
        while (iterator.hasNext()) {
            CardInstance card = iterator.next();
            if (card.id().equals(cardId)) {
                iterator.remove();
                CardInstance unlockedCard = card.withoutTag(CardTag.LOCKED);
                combatant.getDiscardPile().add(unlockedCard);
                return new DiscardResult(unlockedCard, unlockedCard.hasDiscardTrigger());
            }
        }
        throw new IllegalArgumentException("Card not found in hand: " + cardId);
    }

    /**
     * End-of-turn hand cleanup: RETAIN cards stay in hand (with temporary LOCKED cleared);
     * all other cards move to discardPile (with temporary LOCKED cleared). Does NOT fire onDiscard hooks.
     */
    public EndTurnDiscardResult discardHandAtTurnEnd(CombatantState combatant) {
        Objects.requireNonNull(combatant, "combatant must not be null");

        List<CardInstance> discarded = new ArrayList<>();
        List<CardInstance> retained = new ArrayList<>();

        List<CardInstance> hand = combatant.getHand();
        for (int i = 0; i < hand.size(); ) {
            CardInstance card = hand.get(i).withoutTag(CardTag.LOCKED);
            if (card.isRetained()) {
                hand.set(i, card);
                retained.add(card);
                i++;
            } else {
                hand.remove(i);
                combatant.getDiscardPile().add(card);
                discarded.add(card);
            }
        }

        return new EndTurnDiscardResult(discarded, retained);
    }

    /**
     * Moves a played card from hand (if still present) to exhaustPile when tagged EXHAUST,
     * otherwise to discardPile.
     */
    public void movePlayedCardAfterResolution(CombatantState combatant, CardInstance card) {
        Objects.requireNonNull(combatant, "combatant must not be null");
        Objects.requireNonNull(card, "card must not be null");

        combatant.getHand().remove(card);
        if (card.isExhaust()) {
            combatant.getExhaustPile().add(card);
        } else {
            combatant.getDiscardPile().add(card);
        }
    }
}
