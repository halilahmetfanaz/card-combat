package com.fanaz.tactical_combat.domain;

import java.util.Objects;

/**
 * Boss action locked in at the start of a round (EFFECTS_PHASE). The Boss executes exactly
 * this action on its turn. Only live modifiers still apply: Stun (skips the turn), Taunt
 * (redirects single-target attacks), and damage modifiers (Strength/Enfeeble/Vulnerable).
 * The single-target hero is resolved live from {@link CombatState#getPlannedBossTarget()}.
 */
public record BossRoundPlan(
        BossIntentType type,
        int baseDamage,
        int shieldAmount,
        boolean appliesEnfeebleToAll,
        boolean triggersPhase2,
        boolean triggersPhase3,
        boolean advancesRotation,
        String description
) {
    public BossRoundPlan {
        Objects.requireNonNull(type, "type must not be null");
        description = description == null ? "" : description;
    }
}
