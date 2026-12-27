package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.CombatRole;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record DiscardCardsRequest(
        @NotNull(message = "cardIds must not be null")
        List<String> cardIds,
        CombatRole actorRole
) {
}
