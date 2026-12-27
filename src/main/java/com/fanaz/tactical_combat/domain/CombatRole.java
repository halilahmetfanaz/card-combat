package com.fanaz.tactical_combat.domain;

public enum CombatRole {
    JUGGERNAUT,
    MAGE,
    BUFFER,
    BOSS;

    public boolean isHero() {
        return this != BOSS;
    }
}
