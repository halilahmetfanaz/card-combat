package com.fanaz.tactical_combat.domain;

/**
 * Controls how re-applying an existing status updates its stack count.
 */
public enum StatusStackMode {
    /** Adds new stacks on top of existing stacks. */
    ADD,
    /** Refreshes stacks to at least the applied value without exceeding it via repeated casts. */
    REFRESH
}
