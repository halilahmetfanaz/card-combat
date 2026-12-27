package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.TurnPhase;

import java.util.List;

public record CombatLogResponse(
        String sessionId,
        int turnNumber,
        TurnPhase phase,
        List<String> combatLog
) {
}
