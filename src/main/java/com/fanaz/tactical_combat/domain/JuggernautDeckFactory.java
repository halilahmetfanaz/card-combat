package com.fanaz.tactical_combat.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Factory for Juggernaut's complete 17-card character deck:
 * Default Strike (x3), Default Shield (x3), Taunt Stance (x1), Thorn Stance (x2),
 * Shield Battery (x2), Vulnerable Strike (x2), Risky Shield (x1), Shield Shatter (x1),
 * Retaining Shield (x1), Heavy Concussion (x1).
 */
public final class JuggernautDeckFactory {

    public static final String DEFAULT_STRIKE_NAME = "Default Strike";
    public static final int DEFAULT_STRIKE_COST = 1;
    public static final int DEFAULT_STRIKE_DAMAGE = 6;
    public static final int DEFAULT_STRIKE_COPIES = 3;

    public static final String DEFAULT_SHIELD_NAME = "Default Shield";
    public static final int DEFAULT_SHIELD_COST = 1;
    public static final int DEFAULT_SHIELD_AMOUNT = 5;
    public static final int DEFAULT_SHIELD_COPIES = 3;

    public static final String TAUNT_STANCE_NAME = "Taunt Stance";
    public static final int TAUNT_STANCE_COST = 1;
    public static final int TAUNT_STANCE_SHIELD = 4;
    public static final int TAUNT_STANCE_COPIES = 1;

    public static final String THORN_STANCE_NAME = "Thorn Stance";
    public static final int THORN_STANCE_COST = 1;
    public static final int THORN_STANCE_SHIELD = 3;
    public static final int THORN_STANCE_THORN = 4;
    public static final int THORN_STANCE_COPIES = 2;

    public static final String SHIELD_BATTERY_NAME = "Shield Battery";
    public static final int SHIELD_BATTERY_COST = 1;
    public static final int SHIELD_BATTERY_SHIELD = 3;
    public static final int SHIELD_BATTERY_ENERGY = 1;
    public static final int SHIELD_BATTERY_COPIES = 2;

    public static final String VULNERABLE_STRIKE_NAME = "Vulnerable Strike";
    public static final int VULNERABLE_STRIKE_COST = 1;
    public static final int VULNERABLE_STRIKE_DAMAGE = 4;
    public static final int VULNERABLE_STRIKE_STACKS = 1;
    public static final int VULNERABLE_STRIKE_COPIES = 2;

    public static final String RISKY_SHIELD_NAME = "Risky Shield";
    public static final int RISKY_SHIELD_COST = 2;
    public static final int RISKY_SHIELD_AMOUNT = 15;
    public static final int RISKY_SHIELD_COPIES = 1;

    public static final String SHIELD_SHATTER_NAME = "Shield Shatter";
    public static final int SHIELD_SHATTER_COST = 1;
    public static final int SHIELD_SHATTER_DIVISOR = 4;
    public static final int SHIELD_SHATTER_MIN_EMPOWER = 1;
    public static final int SHIELD_SHATTER_COPIES = 1;

    public static final String RETAINING_SHIELD_NAME = "Retaining Shield";
    public static final int RETAINING_SHIELD_COST = 1;
    public static final int RETAINING_SHIELD_AMOUNT = 4;
    public static final int RETAINING_SHIELD_COPIES = 1;

    public static final String HEAVY_CONCUSSION_NAME = "Heavy Concussion";
    public static final int HEAVY_CONCUSSION_COST = 1;
    public static final int HEAVY_CONCUSSION_DAMAGE = 3;
    public static final int HEAVY_CONCUSSION_STUN_THRESHOLD = 8;
    public static final int HEAVY_CONCUSSION_COPIES = 1;

    private JuggernautDeckFactory() {
    }

    public static CardInstance defaultStrike(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-default-strike-" + copyIndex,
                DEFAULT_STRIKE_NAME,
                CombatRole.JUGGERNAUT,
                DEFAULT_STRIKE_COST,
                Set.of(),
                EffectSpec.DealDamage.normal(DEFAULT_STRIKE_DAMAGE),
                null
        );
    }

    public static CardInstance defaultShield(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-default-shield-" + copyIndex,
                DEFAULT_SHIELD_NAME,
                CombatRole.JUGGERNAUT,
                DEFAULT_SHIELD_COST,
                Set.of(),
                EffectSpec.GainShield.self(DEFAULT_SHIELD_AMOUNT),
                null
        );
    }

    public static CardInstance tauntStance(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-taunt-stance-" + copyIndex,
                TAUNT_STANCE_NAME,
                CombatRole.JUGGERNAUT,
                TAUNT_STANCE_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.GainShield.self(TAUNT_STANCE_SHIELD),
                        EffectSpec.SetFlag.taunt()
                )),
                null
        );
    }

    public static CardInstance thornStance(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-thorn-stance-" + copyIndex,
                THORN_STANCE_NAME,
                CombatRole.JUGGERNAUT,
                THORN_STANCE_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.GainShield.self(THORN_STANCE_SHIELD),
                        EffectSpec.ApplyStatus.add(StatusType.THORN, THORN_STANCE_THORN)
                )),
                null
        );
    }

    public static CardInstance shieldBattery(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-shield-battery-" + copyIndex,
                SHIELD_BATTERY_NAME,
                CombatRole.JUGGERNAUT,
                SHIELD_BATTERY_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.GainShield.ally(SHIELD_BATTERY_SHIELD),
                        new EffectSpec.GrantEnergy(SHIELD_BATTERY_ENERGY)
                )),
                null
        );
    }

    public static CardInstance vulnerableStrike(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-vulnerable-strike-" + copyIndex,
                VULNERABLE_STRIKE_NAME,
                CombatRole.JUGGERNAUT,
                VULNERABLE_STRIKE_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.DealDamage.normal(VULNERABLE_STRIKE_DAMAGE),
                        EffectSpec.ApplyStatus.add(StatusType.VULNERABLE, VULNERABLE_STRIKE_STACKS)
                )),
                null
        );
    }

    public static CardInstance riskyShield(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-risky-shield-" + copyIndex,
                RISKY_SHIELD_NAME,
                CombatRole.JUGGERNAUT,
                RISKY_SHIELD_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.GainShield.self(RISKY_SHIELD_AMOUNT),
                        EffectSpec.SetFlag.riskyShield()
                )),
                null
        );
    }

    public static CardInstance shieldShatter(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-shield-shatter-" + copyIndex,
                SHIELD_SHATTER_NAME,
                CombatRole.JUGGERNAUT,
                SHIELD_SHATTER_COST,
                Set.of(),
                new EffectSpec.ConvertShieldToEmpower(SHIELD_SHATTER_DIVISOR, SHIELD_SHATTER_MIN_EMPOWER),
                null
        );
    }

    public static CardInstance retainingShield(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-retaining-shield-" + copyIndex,
                RETAINING_SHIELD_NAME,
                CombatRole.JUGGERNAUT,
                RETAINING_SHIELD_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.GainShield.self(RETAINING_SHIELD_AMOUNT),
                        EffectSpec.SetFlag.retainingShield()
                )),
                null
        );
    }

    public static CardInstance heavyConcussion(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "juggernaut-heavy-concussion-" + copyIndex,
                HEAVY_CONCUSSION_NAME,
                CombatRole.JUGGERNAUT,
                HEAVY_CONCUSSION_COST,
                Set.of(),
                new EffectSpec.DealDamageAndApplyStatusIfExceeds(
                        HEAVY_CONCUSSION_DAMAGE,
                        HEAVY_CONCUSSION_STUN_THRESHOLD,
                        StatusType.STUN,
                        1,
                        StatusStackMode.REFRESH
                ),
                null
        );
    }

    public static List<CardInstance> createDeck() {
        List<CardInstance> deck = new ArrayList<>();
        for (int i = 1; i <= DEFAULT_STRIKE_COPIES; i++) {
            deck.add(defaultStrike(i));
        }
        for (int i = 1; i <= DEFAULT_SHIELD_COPIES; i++) {
            deck.add(defaultShield(i));
        }
        for (int i = 1; i <= TAUNT_STANCE_COPIES; i++) {
            deck.add(tauntStance(i));
        }
        for (int i = 1; i <= THORN_STANCE_COPIES; i++) {
            deck.add(thornStance(i));
        }
        for (int i = 1; i <= SHIELD_BATTERY_COPIES; i++) {
            deck.add(shieldBattery(i));
        }
        for (int i = 1; i <= VULNERABLE_STRIKE_COPIES; i++) {
            deck.add(vulnerableStrike(i));
        }
        for (int i = 1; i <= RISKY_SHIELD_COPIES; i++) {
            deck.add(riskyShield(i));
        }
        for (int i = 1; i <= SHIELD_SHATTER_COPIES; i++) {
            deck.add(shieldShatter(i));
        }
        for (int i = 1; i <= RETAINING_SHIELD_COPIES; i++) {
            deck.add(retainingShield(i));
        }
        for (int i = 1; i <= HEAVY_CONCUSSION_COPIES; i++) {
            deck.add(heavyConcussion(i));
        }
        return deck;
    }

    private static void validateCopyIndex(int copyIndex) {
        if (copyIndex <= 0) {
            throw new IllegalArgumentException("copyIndex must be positive");
        }
    }
}
