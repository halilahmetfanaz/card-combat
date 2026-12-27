package com.fanaz.tactical_combat.domain;

import java.util.Objects;

/**
 * Tracks a mandatory player lock selection triggered by a played card (e.g., Lock Draw 4).
 */
public record PendingLockChoice(
        CombatRole actorRole,
        int requiredCount,
        String sourceCardName
) {
    public PendingLockChoice {
        Objects.requireNonNull(actorRole, "actorRole must not be null");
        if (!actorRole.isHero()) {
            throw new IllegalArgumentException("Pending lock actor must be a hero: " + actorRole);
        }
        if (requiredCount <= 0) {
            throw new IllegalArgumentException("requiredCount must be positive");
        }
        Objects.requireNonNull(sourceCardName, "sourceCardName must not be null");
    }

    public String prompt() {
        return requiredCount == 1
                ? "Choose 1 card to lock"
                : "Choose " + requiredCount + " cards to lock";
    }
}
