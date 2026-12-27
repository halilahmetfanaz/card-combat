package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.BossIntentType;
import com.fanaz.tactical_combat.domain.CombatRole;

public record BossIntentDto(
        BossIntentType actionType,
        int computedDamage,
        int shieldAmount,
        CombatRole targetRole,
        String description
) {
}
