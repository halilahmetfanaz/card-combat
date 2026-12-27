package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.StatusType;

public record StatusDto(
        StatusType type,
        int stacks,
        Integer remainingTurns
) {
}
