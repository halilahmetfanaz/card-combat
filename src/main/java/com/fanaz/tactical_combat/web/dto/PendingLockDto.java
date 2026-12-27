package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.CombatRole;

public record PendingLockDto(
        CombatRole actorRole,
        int requiredCount,
        String sourceCardName,
        String prompt
) {
}
