package com.fanaz.tactical_combat.engine;

public record PostBossShieldResult(
        int riskyTrueDamage,
        int carriedOverShield,
        int expiredShield
) {
}
