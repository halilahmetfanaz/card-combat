package com.fanaz.tactical_combat.engine;

public record DamageResult(
        int rawOutgoing,
        int shieldAbsorbed,
        int hpDamage,
        int thornReflected,
        boolean trueDamage,
        boolean empowerConsumed,
        boolean markConsumed
) {
}
