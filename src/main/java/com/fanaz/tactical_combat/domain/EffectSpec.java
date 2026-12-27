package com.fanaz.tactical_combat.domain;

import java.util.List;
import java.util.Objects;

/**
 * Sealed hierarchy for card effects.
 * Supports composable primitive effects executed deterministically in order via {@link Composite}.
 */
public sealed interface EffectSpec
        permits EffectSpec.None,
                EffectSpec.Placeholder,
                EffectSpec.DealDamage,
                EffectSpec.GainShield,
                EffectSpec.ShredShield,
                EffectSpec.Heal,
                EffectSpec.ApplyEmpower,
                EffectSpec.ApplyMark,
                EffectSpec.ApplyStatus,
                EffectSpec.ApplyActiveStanceStacks,
                EffectSpec.GrantEnergy,
                EffectSpec.MultiplyEnergyFromStatuses,
                EffectSpec.DrawCards,
                EffectSpec.DiscardCards,
                EffectSpec.LockCards,
                EffectSpec.ReturnDiscardedCardToTopOfDrawPile,
                EffectSpec.StackExplode,
                EffectSpec.DiscardFinisher,
                EffectSpec.QueueBonusTurn,
                EffectSpec.SetFlag,
                EffectSpec.SwitchStance,
                EffectSpec.ConvertShieldToEmpower,
                EffectSpec.DealDamageAndApplyStatusIfExceeds,
                EffectSpec.Composite {

    record None() implements EffectSpec {
        public static final None INSTANCE = new None();
    }

    record Placeholder(String description) implements EffectSpec {
        public Placeholder {
            Objects.requireNonNull(description, "description must not be null");
        }
    }

    record DealDamage(int baseDamage, boolean trueDamage) implements EffectSpec {
        public DealDamage {
            if (baseDamage < 0) {
                throw new IllegalArgumentException("baseDamage must not be negative");
            }
        }

        public static DealDamage normal(int baseDamage) {
            return new DealDamage(baseDamage, false);
        }

        public static DealDamage trueDamage(int amount) {
            return new DealDamage(amount, true);
        }
    }

    record GainShield(int amount, TargetScope targetScope) implements EffectSpec {
        public GainShield {
            if (amount < 0) {
                throw new IllegalArgumentException("shield amount must not be negative");
            }
            Objects.requireNonNull(targetScope, "targetScope must not be null");
        }

        public GainShield(int amount) {
            this(amount, TargetScope.ALLY);
        }

        public static GainShield self(int amount) {
            return new GainShield(amount, TargetScope.SELF);
        }

        public static GainShield ally(int amount) {
            return new GainShield(amount, TargetScope.ALLY);
        }
    }

    record ShredShield(int amount) implements EffectSpec {
        public ShredShield {
            if (amount < 0) {
                throw new IllegalArgumentException("shred amount must not be negative");
            }
        }
    }

    record Heal(int amount) implements EffectSpec {
        public Heal {
            if (amount < 0) {
                throw new IllegalArgumentException("heal amount must not be negative");
            }
        }
    }

    record ApplyEmpower(int flatBonus) implements EffectSpec {
        public ApplyEmpower {
            if (flatBonus <= 0) {
                throw new IllegalArgumentException("flatBonus must be positive");
            }
        }
    }

    record ApplyMark(int stacks) implements EffectSpec {
        public ApplyMark {
            if (stacks <= 0) {
                throw new IllegalArgumentException("mark stacks must be positive");
            }
        }

        public static ApplyMark single() {
            return new ApplyMark(1);
        }
    }

    record ApplyStatus(
            StatusType statusType,
            int stacks,
            StatusStackMode stackMode,
            TargetScope targetScope
    ) implements EffectSpec {
        public ApplyStatus {
            Objects.requireNonNull(statusType, "statusType must not be null");
            Objects.requireNonNull(stackMode, "stackMode must not be null");
            Objects.requireNonNull(targetScope, "targetScope must not be null");
            if (stacks <= 0) {
                throw new IllegalArgumentException("stacks must be positive");
            }
        }

        public ApplyStatus(StatusType statusType, int stacks, StatusStackMode stackMode) {
            this(statusType, stacks, stackMode, TargetScope.ALLY);
        }

        public static ApplyStatus add(StatusType statusType, int stacks) {
            return new ApplyStatus(statusType, stacks, StatusStackMode.ADD, TargetScope.ALLY);
        }

        public static ApplyStatus refresh(StatusType statusType, int stacks) {
            return new ApplyStatus(statusType, stacks, StatusStackMode.REFRESH, TargetScope.ALLY);
        }

        public static ApplyStatus selfAdd(StatusType statusType, int stacks) {
            return new ApplyStatus(statusType, stacks, StatusStackMode.ADD, TargetScope.SELF);
        }

        public static ApplyStatus selfRefresh(StatusType statusType, int stacks) {
            return new ApplyStatus(statusType, stacks, StatusStackMode.REFRESH, TargetScope.SELF);
        }
    }

    record ApplyActiveStanceStacks(int stacks) implements EffectSpec {
        public ApplyActiveStanceStacks {
            if (stacks <= 0) {
                throw new IllegalArgumentException("active stance stacks must be positive");
            }
        }
    }

    record GrantEnergy(int amount, TargetScope targetScope) implements EffectSpec {
        public GrantEnergy {
            if (amount < 0) {
                throw new IllegalArgumentException("energy amount must not be negative");
            }
            Objects.requireNonNull(targetScope, "targetScope must not be null");
        }

        public GrantEnergy(int amount) {
            this(amount, TargetScope.ALLY);
        }

        public static GrantEnergy self(int amount) {
            return new GrantEnergy(amount, TargetScope.SELF);
        }

        public static GrantEnergy ally(int amount) {
            return new GrantEnergy(amount, TargetScope.ALLY);
        }
    }

    record DrawCards(int count, TargetScope targetScope) implements EffectSpec {
        public DrawCards {
            if (count < 0) {
                throw new IllegalArgumentException("draw count must not be negative");
            }
            Objects.requireNonNull(targetScope, "targetScope must not be null");
        }

        public DrawCards(int count) {
            this(count, TargetScope.ALLY);
        }

        public static DrawCards self(int count) {
            return new DrawCards(count, TargetScope.SELF);
        }

        public static DrawCards ally(int count) {
            return new DrawCards(count, TargetScope.ALLY);
        }
    }

    record DiscardCards(int count, boolean refundDiscardedCostAsEnergy) implements EffectSpec {
        public DiscardCards {
            if (count <= 0) {
                throw new IllegalArgumentException("discard count must be positive");
            }
        }

        public static DiscardCards standard(int count) {
            return new DiscardCards(count, false);
        }

        public static DiscardCards withCostEnergyRefund(int count) {
            return new DiscardCards(count, true);
        }
    }

    record ReturnDiscardedCardToTopOfDrawPile() implements EffectSpec {
        public static final ReturnDiscardedCardToTopOfDrawPile INSTANCE = new ReturnDiscardedCardToTopOfDrawPile();
    }

    record MultiplyEnergyFromStatuses() implements EffectSpec {
        public static final MultiplyEnergyFromStatuses INSTANCE = new MultiplyEnergyFromStatuses();
    }

    record LockCards(int count) implements EffectSpec {
        public LockCards {
            if (count <= 0) {
                throw new IllegalArgumentException("lock count must be positive");
            }
        }
    }

    record StackExplode() implements EffectSpec {
        public static final StackExplode INSTANCE = new StackExplode();
    }

    record DiscardFinisher(int baseDamage, int damagePerDiscard) implements EffectSpec {
        public DiscardFinisher {
            if (baseDamage < 0) {
                throw new IllegalArgumentException("baseDamage must not be negative");
            }
            if (damagePerDiscard < 0) {
                throw new IllegalArgumentException("damagePerDiscard must not be negative");
            }
        }
    }

    record QueueBonusTurn(int turns) implements EffectSpec {
        public QueueBonusTurn {
            if (turns <= 0) {
                throw new IllegalArgumentException("turns must be positive");
            }
        }

        public static QueueBonusTurn single() {
            return new QueueBonusTurn(1);
        }
    }

    record SetFlag(CombatantFlagType flagType) implements EffectSpec {
        public SetFlag {
            Objects.requireNonNull(flagType, "flagType must not be null");
        }

        public static SetFlag taunt() {
            return new SetFlag(CombatantFlagType.TAUNT);
        }

        public static SetFlag riskyShield() {
            return new SetFlag(CombatantFlagType.RISKY_SHIELD);
        }

        public static SetFlag retainingShield() {
            return new SetFlag(CombatantFlagType.RETAINING_SHIELD);
        }
    }

    record SwitchStance(ElementalStance stance) implements EffectSpec {
        public SwitchStance {
            Objects.requireNonNull(stance, "stance must not be null");
        }
    }

    record ConvertShieldToEmpower(int shieldPerEmpower, int minimumEmpower) implements EffectSpec {
        public ConvertShieldToEmpower {
            if (shieldPerEmpower <= 0) {
                throw new IllegalArgumentException("shieldPerEmpower must be positive");
            }
            if (minimumEmpower < 0) {
                throw new IllegalArgumentException("minimumEmpower must not be negative");
            }
        }
    }

    record DealDamageAndApplyStatusIfExceeds(
            int baseDamage,
            int damageThreshold,
            StatusType statusType,
            int stacks,
            StatusStackMode stackMode
    ) implements EffectSpec {
        public DealDamageAndApplyStatusIfExceeds {
            if (baseDamage < 0) {
                throw new IllegalArgumentException("baseDamage must not be negative");
            }
            if (damageThreshold < 0) {
                throw new IllegalArgumentException("damageThreshold must not be negative");
            }
            Objects.requireNonNull(statusType, "statusType must not be null");
            Objects.requireNonNull(stackMode, "stackMode must not be null");
            if (stacks <= 0) {
                throw new IllegalArgumentException("stacks must be positive");
            }
        }
    }

    record Composite(List<EffectSpec> effects) implements EffectSpec {
        public Composite {
            Objects.requireNonNull(effects, "effects must not be null");
            effects = List.copyOf(effects);
            if (effects.isEmpty()) {
                throw new IllegalArgumentException("composite effects must not be empty");
            }
        }
    }
}
