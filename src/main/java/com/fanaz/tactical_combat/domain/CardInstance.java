package com.fanaz.tactical_combat.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

public record CardInstance(
        String id,
        String name,
        CombatRole ownerRole,
        int cost,
        Set<CardTag> tags,
        EffectSpec effectSpec,
        EffectSpec onDiscardSpec,
        ElementalStance stance
) {
    public CardInstance(
            String id,
            String name,
            CombatRole ownerRole,
            int cost,
            Set<CardTag> tags,
            EffectSpec effectSpec,
            EffectSpec onDiscardSpec
    ) {
        this(id, name, ownerRole, cost, tags, effectSpec, onDiscardSpec, null);
    }

    public CardInstance {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(ownerRole, "ownerRole must not be null");
        tags = (tags == null || tags.isEmpty())
                ? Collections.emptySet()
                : Collections.unmodifiableSet(EnumSet.copyOf(tags));
        effectSpec = effectSpec == null ? EffectSpec.None.INSTANCE : effectSpec;
        onDiscardSpec = onDiscardSpec == null ? EffectSpec.None.INSTANCE : onDiscardSpec;
        if (cost < 0 && !tags.contains(CardTag.UNPLAYABLE)) {
            throw new IllegalArgumentException("Playable card cost must not be negative");
        }
    }

    public boolean hasTag(CardTag tag) {
        return tags.contains(tag);
    }

    public boolean hasStance() {
        return stance != null;
    }

    public CardInstance withStance(ElementalStance newStance) {
        return new CardInstance(id, name, ownerRole, cost, tags, effectSpec, onDiscardSpec, newStance);
    }

    public CardInstance withTag(CardTag tag) {
        Objects.requireNonNull(tag, "tag must not be null");
        if (tags.contains(tag)) {
            return this;
        }
        EnumSet<CardTag> updated = tags.isEmpty() ? EnumSet.noneOf(CardTag.class) : EnumSet.copyOf(tags);
        updated.add(tag);
        return new CardInstance(id, name, ownerRole, cost, updated, effectSpec, onDiscardSpec, stance);
    }

    public CardInstance withoutTag(CardTag tag) {
        Objects.requireNonNull(tag, "tag must not be null");
        if (!tags.contains(tag)) {
            return this;
        }
        EnumSet<CardTag> updated = EnumSet.copyOf(tags);
        updated.remove(tag);
        return new CardInstance(id, name, ownerRole, cost, updated, effectSpec, onDiscardSpec, stance);
    }

    public boolean isRetained() {
        return hasTag(CardTag.RETAIN);
    }

    public boolean isExhaust() {
        return hasTag(CardTag.EXHAUST);
    }

    public boolean isLocked() {
        return hasTag(CardTag.LOCKED);
    }

    public boolean isUnplayable() {
        return hasTag(CardTag.UNPLAYABLE);
    }

    public boolean isPlayable() {
        return !isUnplayable() && !isLocked();
    }

    public boolean hasDiscardTrigger() {
        return hasTag(CardTag.DISCARD_TRIGGER) || !(onDiscardSpec instanceof EffectSpec.None);
    }
}
