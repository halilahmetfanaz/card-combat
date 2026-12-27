package com.fanaz.tactical_combat.domain;

/**
 * Deterministic Mark state stored on Boss per CONTEXT.md Section 8.A.
 * Cap is 2 stacks; reapplying at 2 keeps stacks at 2 and refreshes remainingTurns to 2.
 */
public record MarkState(int stacks, int remainingTurns) {

    public static final int MAX_STACKS = 2;
    public static final int DEFAULT_DURATION_TURNS = 2;
    public static final MarkState NONE = new MarkState(0, 0);

    public MarkState {
        if (stacks < 0 || stacks > MAX_STACKS) {
            throw new IllegalArgumentException("Mark stacks must be between 0 and " + MAX_STACKS + ", got: " + stacks);
        }
        if (remainingTurns < 0) {
            throw new IllegalArgumentException("remainingTurns must not be negative: " + remainingTurns);
        }
        if (stacks == 0 || remainingTurns == 0) {
            stacks = 0;
            remainingTurns = 0;
        }
    }

    public boolean isActive() {
        return stacks > 0 && remainingTurns > 0;
    }

    public MarkState applyStacks(int addedStacks) {
        if (addedStacks <= 0) {
            throw new IllegalArgumentException("addedStacks must be positive");
        }
        int updatedStacks = Math.min(MAX_STACKS, this.stacks + addedStacks);
        return new MarkState(updatedStacks, DEFAULT_DURATION_TURNS);
    }

    public MarkState decrementRemainingTurns() {
        if (!isActive() || remainingTurns <= 1) {
            return NONE;
        }
        return new MarkState(stacks, remainingTurns - 1);
    }

    public MarkState clear() {
        return NONE;
    }
}
