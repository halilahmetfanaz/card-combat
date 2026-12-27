package com.fanaz.tactical_combat.domain;

import java.util.Objects;

/**
 * Tracks a mandatory player discard selection triggered by a played card
 * (e.g., Draw 2 Discard 1, Free Discard, Mana Tap, Heavy Cycle).
 */
public record PendingDiscardChoice(
        CombatRole actorRole,
        int requiredCount,
        String sourceCardName,
        boolean refundDiscardedCostAsEnergy
) {
    public PendingDiscardChoice {
        Objects.requireNonNull(actorRole, "actorRole must not be null");
        if (!actorRole.isHero()) {
            throw new IllegalArgumentException("Pending discard actor must be a hero: " + actorRole);
        }
        if (requiredCount <= 0) {
            throw new IllegalArgumentException("requiredCount must be positive");
        }
        Objects.requireNonNull(sourceCardName, "sourceCardName must not be null");
    }

    public String prompt() {
        return requiredCount == 1
                ? "Choose 1 card to discard"
                : "Choose " + requiredCount + " cards to discard";
    }
}
