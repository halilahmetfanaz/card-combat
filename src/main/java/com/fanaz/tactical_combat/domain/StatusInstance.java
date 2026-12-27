package com.fanaz.tactical_combat.domain;

import java.util.Objects;

/**
 * Immutable status/stack entry on a combatant.
 *
 * @param type           The status type (e.g., BURN, MARK, EMPOWER, STUN).
 * @param stacks         Magnitude or stack count (e.g., Burn stacks, flat Empower bonus, Thorn value).
 * @param remainingTurns Optional turn duration limit (null if not turn-duration bounded).
 */
public record StatusInstance(
        StatusType type,
        int stacks,
        Integer remainingTurns
) {
    public StatusInstance {
        Objects.requireNonNull(type, "type must not be null");
        if (stacks < 0) {
            throw new IllegalArgumentException("stacks must not be negative");
        }
        if (remainingTurns != null && remainingTurns < 0) {
            throw new IllegalArgumentException("remainingTurns must not be negative");
        }
    }

    public static StatusInstance ofStacks(StatusType type, int stacks) {
        return new StatusInstance(type, stacks, null);
    }

    public static StatusInstance ofTimed(StatusType type, int stacks, int remainingTurns) {
        return new StatusInstance(type, stacks, remainingTurns);
    }

    public StatusInstance withStacks(int newStacks) {
        return new StatusInstance(type, Math.max(0, newStacks), remainingTurns);
    }

    public StatusInstance addStacks(int delta) {
        return new StatusInstance(type, Math.max(0, stacks + delta), remainingTurns);
    }

    public StatusInstance decrementStacks() {
        return withStacks(stacks - 1);
    }

    public StatusInstance decrementRemainingTurns() {
        if (remainingTurns == null) {
            return this;
        }
        return new StatusInstance(type, stacks, Math.max(0, remainingTurns - 1));
    }

    public boolean isExpired() {
        return stacks <= 0 || (remainingTurns != null && remainingTurns <= 0);
    }
}
