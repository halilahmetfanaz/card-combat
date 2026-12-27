package com.fanaz.tactical_combat.web.dto;

public record FlagsDto(
        boolean taunt,
        boolean riskyShield,
        boolean retainingShield,
        boolean phase2Triggered,
        boolean phase3Triggered,
        boolean softEnrageActive
) {
}
