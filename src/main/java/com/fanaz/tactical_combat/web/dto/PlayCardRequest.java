package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.CombatRole;
import jakarta.validation.constraints.NotBlank;

public record PlayCardRequest(
        @NotBlank(message = "cardId must not be blank")
        String cardId,
        CombatRole targetRole,
        CombatRole actorRole
) {
}
