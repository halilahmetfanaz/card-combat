package com.fanaz.tactical_combat.web.dto;

import com.fanaz.tactical_combat.domain.BossIntent;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CardTag;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantFlagType;
import com.fanaz.tactical_combat.domain.CombatantFlags;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.ElementalStance;
import com.fanaz.tactical_combat.domain.MarkState;
import com.fanaz.tactical_combat.domain.PendingDiscardChoice;
import com.fanaz.tactical_combat.domain.PendingLockChoice;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TargetScope;
import com.fanaz.tactical_combat.engine.CombatEngine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class CombatDtoMapper {

    private CombatDtoMapper() {
    }

    public static CombatStateResponse toResponse(CombatState state) {
        Map<CombatRole, CombatantDto> partyDtos = new LinkedHashMap<>();
        for (Map.Entry<CombatRole, CombatantState> entry : state.getParty().entrySet()) {
            partyDtos.put(entry.getKey(), toCombatantDto(state, entry.getValue()));
        }

        return new CombatStateResponse(
                state.getSessionId(),
                state.getTurnNumber(),
                state.getPhase(),
                state.getActiveActorRole(),
                toPendingDiscardDto(state.getPendingDiscardChoice()),
                toPendingLockDto(state.getPendingLockChoice()),
                toCombatantDto(state, state.getBoss()),
                partyDtos,
                List.copyOf(state.getBonusTurnQueue()),
                List.copyOf(state.getCombatLog())
        );
    }

    public static CombatLogResponse toLogResponse(CombatState state) {
        return new CombatLogResponse(
                state.getSessionId(),
                state.getTurnNumber(),
                state.getPhase(),
                List.copyOf(state.getCombatLog())
        );
    }

    private static CombatantDto toCombatantDto(CombatState state, CombatantState combatant) {
        List<CardDto> handDtos = combatant.getHand().stream()
                .map(card -> toCardDto(state, combatant, card))
                .toList();

        List<StatusDto> statusDtos = combatant.getStatuses().values().stream()
                .map(CombatDtoMapper::toStatusDto)
                .toList();

        return new CombatantDto(
                combatant.getId(),
                combatant.getRole(),
                combatant.getHp(),
                combatant.getMaxHp(),
                combatant.getShield(),
                combatant.getEnergy(),
                combatant.getMaxEnergy(),
                combatant.isAlive(),
                handDtos,
                combatant.getDrawPile().size(),
                combatant.getDiscardPile().size(),
                combatant.getExhaustPile().size(),
                statusDtos,
                toFlagsDto(combatant.getFlags()),
                combatant.getBossPhase(),
                toIntentDto(combatant.getCurrentIntent())
        );
    }

    private static PendingDiscardDto toPendingDiscardDto(PendingDiscardChoice pending) {
        if (pending == null) {
            return null;
        }
        return new PendingDiscardDto(
                pending.actorRole(),
                pending.requiredCount(),
                pending.sourceCardName(),
                pending.prompt()
        );
    }

    private static PendingLockDto toPendingLockDto(PendingLockChoice pending) {
        if (pending == null) {
            return null;
        }
        return new PendingLockDto(
                pending.actorRole(),
                pending.requiredCount(),
                pending.sourceCardName(),
                pending.prompt()
        );
    }

    private static CardDto toCardDto(CombatState state, CombatantState combatant, CardInstance card) {
        return new CardDto(
                card.id(),
                card.name(),
                card.ownerRole(),
                card.cost(),
                card.tags(),
                card.stance(),
                CombatEngine.isCardCurrentlyPlayable(combatant, card),
                summarizeCard(card),
                buildLivePreview(state, combatant, card),
                collectKeywordDetails(card)
        );
    }

    private static String summarizeCard(CardInstance card) {
        ElementalStance cardStance = card.stance();
        boolean hasOnDiscard = !(card.onDiscardSpec() instanceof EffectSpec.None);
        if (card.isUnplayable() && card.effectSpec() instanceof EffectSpec.None) {
            return hasOnDiscard
                    ? "Unplayable; On discard: " + summarizeEffect(card.onDiscardSpec(), cardStance)
                    : "Unplayable";
        }
        String base = summarizeEffect(card.effectSpec(), cardStance);
        return hasOnDiscard
                ? base + "; On discard: " + summarizeEffect(card.onDiscardSpec(), cardStance)
                : base;
    }

    private static StatusDto toStatusDto(StatusInstance status) {
        return new StatusDto(status.type(), status.stacks(), status.remainingTurns());
    }

    private static FlagsDto toFlagsDto(CombatantFlags flags) {
        return new FlagsDto(
                flags.isTaunt(),
                flags.isRiskyShield(),
                flags.isRetainingShield(),
                flags.isPhase2Triggered(),
                flags.isPhase3Triggered(),
                flags.isSoftEnrageActive()
        );
    }

    private static BossIntentDto toIntentDto(BossIntent intent) {
        if (intent == null) {
            return null;
        }
        return new BossIntentDto(
                intent.actionType(),
                intent.computedDamage(),
                intent.shieldAmount(),
                intent.targetRole(),
                intent.description()
        );
    }

    private static String buildLivePreview(CombatState state, CombatantState actor, CardInstance card) {
        if (!actor.getRole().isHero() || card.effectSpec() instanceof EffectSpec.None) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        collectLivePreviewParts(state, actor, card, card.effectSpec(), parts);
        if (parts.isEmpty()) {
            return null;
        }
        return "Now: " + String.join("; ", parts);
    }

    private static void collectLivePreviewParts(
            CombatState state,
            CombatantState actor,
            CardInstance card,
            EffectSpec spec,
            List<String> parts
    ) {
        CombatantState boss = state.getBoss();
        ElementalStance effectiveStance = (card.stance() != null) ? card.stance() : ElementalStance.BURN;

        switch (spec) {
            case EffectSpec.DealDamage(int baseDamage, boolean trueDamage) -> {
                HitPreview hit = previewHeroHitOnBoss(actor, boss, baseDamage, trueDamage);
                parts.add(formatHitPreview(hit, null));
            }
            case EffectSpec.DealDamageAndApplyStatusIfExceeds(
                    int baseDamage,
                    int damageThreshold,
                    StatusType statusType,
                    int stacks,
                    var stackMode
            ) -> {
                HitPreview hit = previewHeroHitOnBoss(actor, boss, baseDamage, false);
                String thresholdNote = hit.hpDamage() > damageThreshold
                        ? "triggers " + statusType
                        : "no " + statusType + " (needs >" + damageThreshold + " HP dmg)";
                parts.add(formatHitPreview(hit, thresholdNote));
            }
            case EffectSpec.DiscardFinisher(int baseDamage, int damagePerDiscard) -> {
                int discards = actor.getExplicitDiscardsThisTurn();
                int scaledBase = baseDamage + (damagePerDiscard * discards);
                HitPreview hit = previewHeroHitOnBoss(actor, boss, scaledBase, false);
                String discardNote = "base " + scaledBase + " from " + discards
                        + (discards == 1 ? " discard" : " discards");
                parts.add(formatHitPreview(hit, discardNote));
            }
            case EffectSpec.StackExplode ignored -> {
                switch (effectiveStance) {
                    case BURN -> {
                        int burnStacks = boss.getStatus(StatusType.BURN)
                                .map(StatusInstance::stacks)
                                .orElse(0);
                        int dmg = (int) Math.floor(burnStacks * CombatEngine.STACK_EXPLODE_BURN_MULTIPLIER);
                        parts.add("deals " + dmg + " true damage (from " + burnStacks + " BURN; resets BURN to 0)");
                    }
                    case FREEZE -> {
                        int freezeStacks = boss.getStatus(StatusType.FREEZE)
                                .map(StatusInstance::stacks)
                                .orElse(0);
                        int threshold = CombatEngine.STACK_EXPLODE_FREEZE_STUN_THRESHOLD;
                        if (freezeStacks >= threshold) {
                            parts.add("STUNS Boss (" + freezeStacks + "/" + threshold + " FREEZE; resets FREEZE to 0)");
                        } else {
                            parts.add("no Stun (" + freezeStacks + "/" + threshold + " FREEZE; resets FREEZE to 0)");
                        }
                    }
                    case ELECTRIC -> {
                        int electricStacks = boss.getStatus(StatusType.ELECTRIC)
                                .map(StatusInstance::stacks)
                                .orElse(0);
                        int triggers = electricStacks / CombatEngine.STACK_EXPLODE_ELECTRIC_DIVISOR;
                        parts.add("+" + triggers + " Energy & draw " + triggers
                                + (triggers == 1 ? " card" : " cards")
                                + " (from " + electricStacks + " ELECTRIC; resets ELECTRIC to 0)");
                    }
                }
            }
            case EffectSpec.ConvertShieldToEmpower(int shieldPerEmpower, int minimumEmpower) -> {
                int shield = actor.getShield();
                int gain = Math.max(minimumEmpower, shield / shieldPerEmpower);
                parts.add("consumes " + shield + " shield -> +" + gain + " Empower");
            }
            case EffectSpec.MultiplyEnergyFromStatuses ignored -> {
                int distinctCount = CombatEngine.countActivePlayerCreatedStatuses(state);
                int energyGain = CombatEngine.roundHalfUpDiv2(distinctCount);
                parts.add("+" + energyGain + " Energy (from " + distinctCount
                        + " unique active player " + (distinctCount == 1 ? "status/flag" : "statuses/flags") + ")");
            }
            case EffectSpec.ShredShield(int amount) -> {
                int bossShield = boss.getShield();
                int shredded = Math.min(bossShield, amount);
                parts.add("shreds " + shredded + " of Boss's " + bossShield + " shield");
            }
            case EffectSpec.Composite(List<EffectSpec> effects) -> {
                for (EffectSpec sub : effects) {
                    collectLivePreviewParts(state, actor, card, sub, parts);
                }
            }
            default -> {
                // Static non-scaling effects do not need a separate live calculation.
            }
        }
    }

    private record HitPreview(
            int outgoingDamage,
            int shieldAbsorbed,
            int hpDamage,
            boolean trueDamage,
            String modeNote,
            String markHealNote,
            int electricProc
    ) {
    }

    private static HitPreview previewHeroHitOnBoss(
            CombatantState actor,
            CombatantState boss,
            int baseDamage,
            boolean trueDamage
    ) {
        int electricProc = boss.isAlive()
                ? boss.getStatus(StatusType.ELECTRIC).map(StatusInstance::stacks).orElse(0)
                : 0;

        if (trueDamage) {
            int hpDmg = Math.min(boss.getHp(), baseDamage);
            return new HitPreview(baseDamage, 0, hpDmg, true, null, null, electricProc);
        }

        if (actor.getRole() == CombatRole.BUFFER && boss.getMarkState().stacks() == MarkState.MAX_STACKS) {
            int outgoing = CombatEngine.calculateOutgoingDamage(actor, boss, baseDamage);
            int hpDmg = Math.min(boss.getHp(), outgoing);
            return new HitPreview(outgoing, 0, hpDmg, true, "2-Mark 2x override", null, electricProc);
        }

        if (boss.hasStatus(StatusType.ARMOR_PIERCED)) {
            int hpDmg = Math.min(boss.getHp(), baseDamage);
            return new HitPreview(baseDamage, 0, hpDmg, true, "Armor Pierced", null, electricProc);
        }

        int outgoing = CombatEngine.calculateOutgoingDamage(actor, boss, baseDamage);
        int shieldAbsorbed = Math.min(boss.getShield(), outgoing);
        int hpDmg = Math.min(boss.getHp(), Math.max(0, outgoing - shieldAbsorbed));

        String markHealNote = null;
        if (boss.getMarkState().isActive() && actor.getRole() != CombatRole.BUFFER) {
            int marks = boss.getMarkState().stacks();
            if (marks == 1) {
                int heal = (hpDmg * CombatEngine.MARK_1_SELF_HEAL_PCT) / 100;
                markHealNote = "Mark heals self " + heal + " HP";
            } else if (marks == MarkState.MAX_STACKS) {
                int heal = (hpDmg * CombatEngine.MARK_2_TEAM_HEAL_PCT) / 100;
                markHealNote = "2-Mark heals party " + heal + " HP each";
            }
        }

        String modeNote = (actor.getRole() == CombatRole.BUFFER && boss.getMarkState().stacks() == 1)
                ? "1-Mark 2x"
                : null;

        return new HitPreview(outgoing, shieldAbsorbed, hpDmg, false, modeNote, markHealNote, electricProc);
    }

    private static String formatHitPreview(HitPreview hit, String extraNote) {
        StringBuilder sb = new StringBuilder();
        sb.append("deals ").append(hit.outgoingDamage())
                .append(hit.trueDamage() ? " true damage" : " damage");

        List<String> details = new ArrayList<>();
        if (hit.modeNote() != null) {
            details.add(hit.modeNote());
        }
        if (!hit.trueDamage() && hit.shieldAbsorbed() > 0) {
            details.add(hit.shieldAbsorbed() + " to shield, " + hit.hpDamage() + " HP");
        }
        if (extraNote != null) {
            details.add(extraNote);
        }
        if (hit.markHealNote() != null) {
            details.add(hit.markHealNote());
        }
        if (hit.electricProc() > 0) {
            details.add("+" + hit.electricProc() + " Electric proc");
        }

        if (!details.isEmpty()) {
            sb.append(" (").append(String.join("; ", details)).append(")");
        }
        return sb.toString();
    }

    private static List<String> collectKeywordDetails(CardInstance card) {
        Set<String> details = new LinkedHashSet<>();
        ElementalStance cardStance = card.stance();

        collectEffectKeywords(card.effectSpec(), cardStance, details);
        if (!(card.onDiscardSpec() instanceof EffectSpec.None)) {
            collectEffectKeywords(card.onDiscardSpec(), cardStance, details);
        }

        for (CardTag tag : card.tags()) {
            switch (tag) {
                case RETAIN -> details.add("Retain: Stays in hand at end of turn instead of being discarded.");
                case EXHAUST -> details.add("Exhaust: Removed from combat after being played.");
                case LOCKED -> details.add("Locked: Cannot be played until end of turn (can still be discarded).");
                case DISCARD_TRIGGER, UNPLAYABLE -> {
                    // Already clear from the card summary/badge.
                }
            }
        }
        return List.copyOf(details);
    }

    private static void collectEffectKeywords(EffectSpec spec, ElementalStance cardStance, Set<String> details) {
        ElementalStance effectiveStance = (cardStance != null) ? cardStance : ElementalStance.BURN;
        switch (spec) {
            case EffectSpec.DealDamage(int ignoredDmg, boolean trueDamage) -> {
                if (trueDamage) {
                    details.add(explainTrueDamage());
                }
            }
            case EffectSpec.ApplyEmpower ignored -> details.add(explainStatus(StatusType.EMPOWER));
            case EffectSpec.ApplyMark ignored -> details.add(explainStatus(StatusType.MARK));
            case EffectSpec.ApplyStatus(var statusType, int ignoredStacks, var ignoredMode, var ignoredScope) -> {
                details.add(explainStatus(statusType));
                if (statusType == StatusType.COMBUSTION_AURA) {
                    details.add(explainStance(effectiveStance));
                }
            }
            case EffectSpec.ApplyActiveStanceStacks ignored -> details.add(explainStance(effectiveStance));
            case EffectSpec.SwitchStance(ElementalStance stance) -> details.add(explainStance(stance));
            case EffectSpec.StackExplode ignored -> {
                details.add(explainStance(effectiveStance));
                if (effectiveStance == ElementalStance.BURN) {
                    details.add(explainTrueDamage());
                } else if (effectiveStance == ElementalStance.FREEZE) {
                    details.add(explainStatus(StatusType.STUN));
                }
            }
            case EffectSpec.ConvertShieldToEmpower ignored -> details.add(explainStatus(StatusType.EMPOWER));
            case EffectSpec.DealDamageAndApplyStatusIfExceeds(
                    int ignoredBase,
                    int ignoredThreshold,
                    StatusType statusType,
                    int ignoredStacks,
                    var ignoredMode
            ) -> details.add(explainStatus(statusType));
            case EffectSpec.SetFlag(CombatantFlagType flagType) -> details.add(explainFlag(flagType));
            case EffectSpec.QueueBonusTurn ignored ->
                    details.add("Bonus Turn: Target ally takes an extra turn before the Boss acts (FIFO order).");
            case EffectSpec.LockCards ignored ->
                    details.add("Locked: Locked cards cannot be played until end of turn, but can still be discarded.");
            case EffectSpec.GrantEnergy(int ignoredAmount, TargetScope targetScope) -> {
                if (targetScope == TargetScope.ALLY) {
                    details.add("Ally Tempo: Applies immediately on self, or queues for the target ally's next turn.");
                }
            }
            case EffectSpec.DrawCards(int ignoredCount, TargetScope targetScope) -> {
                if (targetScope == TargetScope.ALLY) {
                    details.add("Ally Tempo: Applies immediately on self, or queues for the target ally's next turn.");
                }
            }
            case EffectSpec.Composite(List<EffectSpec> effects) -> {
                for (EffectSpec sub : effects) {
                    collectEffectKeywords(sub, cardStance, details);
                }
            }
            default -> {
                // No extra keyword glossary entry needed.
            }
        }
    }

    private static String explainStance(ElementalStance stance) {
        return switch (stance) {
            case BURN -> explainStatus(StatusType.BURN);
            case FREEZE -> explainStatus(StatusType.FREEZE);
            case ELECTRIC -> explainStatus(StatusType.ELECTRIC);
        };
    }

    private static String explainStatus(StatusType statusType) {
        return switch (statusType) {
            case BURN -> "Burn: Deals stack damage to Boss (shield first, then HP) at start of round, then decays -1.";
            case FREEZE -> "Freeze: Heals the lowest HP% living ally by stack count at start of round, then decays -1.";
            case ELECTRIC -> "Electric: Deals stack damage to Boss (shield first, then HP) on every hero damage hit; decays -1/turn.";
            case MARK -> "Mark: Cap 2, lasts 2 turns; consumed on next normal hero hit. 1 Mark: Buffer 2x dmg / ally self-heals 60% HP dmg. 2 Marks: Buffer 2x True Damage / ally heals party 40% HP dmg.";
            case VULNERABLE -> "Vulnerable: Target takes +25% damage from attacks (decays -1/turn).";
            case ENFEEBLE -> "Enfeeble: Target deals 25% less damage with attacks (decays -1/turn).";
            case EMPOWER -> "Empower: Adds flat bonus damage to target's next normal attack (lasts up to 2 of their turns; consumed on hit).";
            case STUN -> "Stun: Target skips its next turn and clears Stun.";
            case THORN -> "Thorn: Reflects stack damage back at Boss when Boss hits Juggernaut (clears after Boss turn).";
            case TAUNT -> explainFlag(CombatantFlagType.TAUNT);
            case MISS_CHANCE -> "Miss Chance: Boss attacks have a 20% chance to miss each target (decays -1/turn).";
            case ARMOR_PIERCED -> "Armor Pierced: Next normal hero hit on Boss deals True Damage bypassing shield (does not consume Empower or Mark).";
            case STRENGTH -> "Strength: Adds flat bonus damage to attacks.";
            case COMBUSTION_AURA -> "Combustion Aura: 1-turn aura locked to this card's element; each explicit discard adds +2 stacks; 4th+ discard deals (discards - 1) True Damage to Mage.";
        };
    }

    private static String explainFlag(CombatantFlagType flagType) {
        return switch (flagType) {
            case TAUNT -> "Taunt: Forces Boss single-target attacks onto Juggernaut until end of Boss turn.";
            case RISKY_SHIELD -> "Risky Shield: Any shield remaining after Boss turn deals that much True Damage to self.";
            case RETAINING_SHIELD -> "Retaining Shield: Remaining shield carries over after Boss turn instead of expiring.";
        };
    }

    private static String explainTrueDamage() {
        return "True Damage: Bypasses shield and ignores damage modifiers.";
    }

    private static String summarizeEffect(EffectSpec spec, ElementalStance cardStance) {
        ElementalStance effectiveStance = (cardStance != null) ? cardStance : ElementalStance.BURN;
        return switch (spec) {
            case EffectSpec.DealDamage(int baseDamage, boolean trueDamage) ->
                    trueDamage ? "Deal " + baseDamage + " true damage" : "Deal " + baseDamage + " damage";
            case EffectSpec.GainShield(int amount, TargetScope targetScope) ->
                    targetScope == TargetScope.SELF
                            ? "Gain " + amount + " shield"
                            : "Grant " + amount + " shield";
            case EffectSpec.ShredShield(int amount) -> "Shred " + amount + " shield";
            case EffectSpec.Heal(int amount) -> "Heal " + amount + " HP";
            case EffectSpec.ApplyEmpower(int flatBonus) -> "Apply +" + flatBonus + " Empower";
            case EffectSpec.ApplyMark(int stacks) ->
                    stacks == 1 ? "Apply 1 Mark (max 2, 2 turns)" : "Apply " + stacks + " Marks (max 2, 2 turns)";
            case EffectSpec.ApplyStatus(var statusType, int stacks, var stackMode, var targetScope) ->
                    switch (statusType) {
                        case ARMOR_PIERCED -> "Next hit deals True Damage bypassing shield";
                        case MISS_CHANCE -> "Apply Miss Chance (" + stacks + ")";
                        case COMBUSTION_AURA -> "Activate " + effectiveStance
                                + " Combustion Aura for 1 turn (+2 " + effectiveStance
                                + " stacks per explicit discard; 4th+ discard deals (discards-1) true damage to self)";
                        default -> "Apply " + statusType + " (" + stacks + ")";
                    };
            case EffectSpec.ApplyActiveStanceStacks(int stacks) ->
                    stacks == 1
                            ? "Apply 1 " + effectiveStance + " stack"
                            : "Apply " + stacks + " " + effectiveStance + " stacks";
            case EffectSpec.GrantEnergy(int amount, var targetScope) -> "Grant +" + amount + " Energy";
            case EffectSpec.MultiplyEnergyFromStatuses ignored ->
                    "Gain Energy equal to round_half_up(unique player-created buffs/debuffs / 2)";
            case EffectSpec.DrawCards(int count, var targetScope) ->
                    count == 1 ? "Draw 1 card" : "Draw " + count + " cards";
            case EffectSpec.DiscardCards(int count, boolean refundCost) -> {
                String base = count == 1 ? "Discard 1 card" : "Discard " + count + " cards";
                yield refundCost ? base + " and gain Energy equal to its cost" : base;
            }
            case EffectSpec.LockCards(int count) ->
                    count == 1 ? "Choose 1 playable card in hand to lock until end of turn"
                            : "Choose " + count + " playable cards in hand to lock until end of turn";
            case EffectSpec.ReturnDiscardedCardToTopOfDrawPile ignored -> "Return to top of draw pile";
            case EffectSpec.StackExplode ignored -> switch (effectiveStance) {
                case BURN -> "Explode BURN stack on Boss (deal floor(1.5x) true damage; reset BURN to 0)";
                case FREEZE -> "Explode FREEZE stack on Boss (Stun if >= 5; reset FREEZE to 0)";
                case ELECTRIC -> "Explode ELECTRIC stack on Boss (+1 Energy & draw 1 card per 3 stacks; reset ELECTRIC to 0)";
            };
            case EffectSpec.DiscardFinisher(int baseDamage, int damagePerDiscard) ->
                    "Deal " + baseDamage + " damage (+ " + damagePerDiscard + " per explicit discard this turn)";
            case EffectSpec.QueueBonusTurn(int turns) ->
                    turns == 1 ? "Queue 1 bonus turn before Boss" : "Queue " + turns + " bonus turns before Boss";
            case EffectSpec.SetFlag(CombatantFlagType flagType) -> switch (flagType) {
                case TAUNT -> "Activate Taunt";
                case RISKY_SHIELD -> "Activate Risky Shield";
                case RETAINING_SHIELD -> "Activate Retaining Shield";
            };
            case EffectSpec.SwitchStance(var stance) -> "Switch elemental cards in hand to " + stance + " stance";
            case EffectSpec.ConvertShieldToEmpower(int shieldPerEmpower, int minimumEmpower) ->
                    minimumEmpower > 0
                            ? "Consume all shield to gain Empower (floor(shield/" + shieldPerEmpower + "), min +" + minimumEmpower + ")"
                            : "Consume all shield to gain Empower (floor(shield/" + shieldPerEmpower + "))";
            case EffectSpec.DealDamageAndApplyStatusIfExceeds(
                    int baseDamage,
                    int damageThreshold,
                    var statusType,
                    int stacks,
                    var stackMode
            ) -> "Deal " + baseDamage + " damage; apply " + statusType + " (" + stacks
                    + ") if HP damage > " + damageThreshold;
            case EffectSpec.Composite(List<EffectSpec> effects) -> effects.stream()
                    .map(sub -> summarizeEffect(sub, cardStance))
                    .collect(Collectors.joining("; "));
            case EffectSpec.Placeholder(String description) -> description;
            case EffectSpec.None ignored -> "None";
        };
    }
}
