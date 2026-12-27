package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.CombatRole;

public record EndTurnRequest(CombatRole actorRole) {
}
