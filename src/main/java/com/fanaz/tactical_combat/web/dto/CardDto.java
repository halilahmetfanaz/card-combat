package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.CardTag;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.ElementalStance;

import java.util.List;
import java.util.Set;

public record CardDto(
        String id,
        String name,
        CombatRole ownerRole,
        int cost,
        Set<CardTag> tags,
        ElementalStance stance,
        boolean playable,
        String effectSummary,
        String livePreview,
        List<String> keywordDetails
) {
}
