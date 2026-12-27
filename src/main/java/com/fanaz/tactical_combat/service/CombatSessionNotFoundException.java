package com.fanaz.tactical_combat.service;

public class CombatSessionNotFoundException extends RuntimeException {

    public CombatSessionNotFoundException(String sessionId) {
        super("Combat session not found: " + sessionId);
    }
}
