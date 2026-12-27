package com.fanaz.tactical_combat.domain;

import java.util.Objects;

public record BossIntent(
        BossIntentType actionType,
        int computedDamage,
        int shieldAmount,
        CombatRole targetRole,
        String description
) {
    public BossIntent {
        Objects.requireNonNull(actionType, "actionType must not be null");
        if (computedDamage < 0) {
            throw new IllegalArgumentException("computedDamage must not be negative");
        }
        if (shieldAmount < 0) {
            throw new IllegalArgumentException("shieldAmount must not be negative");
        }
        description = description == null ? "" : description;
    }
}
