package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.CombatRole;

import java.util.List;

public record CombatantDto(
        String id,
        CombatRole role,
        int hp,
        int maxHp,
        int shield,
        int energy,
        int maxEnergy,
        boolean alive,
        List<CardDto> hand,
        int drawPileSize,
        int discardPileSize,
        int exhaustPileSize,
        List<StatusDto> statuses,
        FlagsDto flags,
        int bossPhase,
        BossIntentDto currentIntent
) {
}
