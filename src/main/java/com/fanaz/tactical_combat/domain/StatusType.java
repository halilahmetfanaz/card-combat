package com.fanaz.tactical_combat.domain;

public enum StatusType {
    BURN(true),
    FREEZE(true),
    ELECTRIC(true),
    MARK(true),
    VULNERABLE(true),
    ENFEEBLE(true),
    EMPOWER(false),
    STUN(true),
    THORN(false),
    TAUNT(false),
    MISS_CHANCE(true),
    ARMOR_PIERCED(true),
    STRENGTH(false),
    COMBUSTION_AURA(false);

    private final boolean debuff;

    StatusType(boolean debuff) {
        this.debuff = debuff;
    }

    public boolean isDebuff() {
        return debuff;
    }
}
