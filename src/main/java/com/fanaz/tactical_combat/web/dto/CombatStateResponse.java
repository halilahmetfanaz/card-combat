package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.TurnPhase;

import java.util.List;
import java.util.Map;

public record CombatStateResponse(
        String sessionId,
        int turnNumber,
        TurnPhase phase,
        CombatRole activeActorRole,
        PendingDiscardDto pendingDiscard,
        PendingLockDto pendingLock,
        CombatantDto boss,
        Map<CombatRole, CombatantDto> party,
        List<CombatRole> bonusTurnQueue,
        List<String> combatLog
) {
}
