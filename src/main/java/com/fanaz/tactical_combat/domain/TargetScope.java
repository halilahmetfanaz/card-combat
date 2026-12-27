package com.fanaz.tactical_combat.domain;

/**
 * Controls which targets a card effect may validly select.
 */
public enum TargetScope {
    /** Targets only the acting combatant (null or actor's own role). */
    SELF,
    /** Targets any living ally (null defaults to the acting combatant). */
    ALLY
}
