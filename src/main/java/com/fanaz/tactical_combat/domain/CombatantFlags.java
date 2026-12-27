package com.fanaz.tactical_combat.domain;

public class CombatantFlags {

    private boolean taunt;
    private boolean riskyShield;
    private boolean retainingShield;
    private boolean phase2Triggered;
    private boolean phase3Triggered;
    private boolean softEnrageActive;

    public boolean isTaunt() {
        return taunt;
    }

    public void setTaunt(boolean taunt) {
        this.taunt = taunt;
    }

    public boolean isRiskyShield() {
        return riskyShield;
    }

    public void setRiskyShield(boolean riskyShield) {
        this.riskyShield = riskyShield;
    }

    public boolean isRetainingShield() {
        return retainingShield;
    }

    public void setRetainingShield(boolean retainingShield) {
        this.retainingShield = retainingShield;
    }

    public boolean isPhase2Triggered() {
        return phase2Triggered;
    }

    public void setPhase2Triggered(boolean phase2Triggered) {
        this.phase2Triggered = phase2Triggered;
    }

    public boolean isPhase3Triggered() {
        return phase3Triggered;
    }

    public void setPhase3Triggered(boolean phase3Triggered) {
        this.phase3Triggered = phase3Triggered;
    }

    public boolean isSoftEnrageActive() {
        return softEnrageActive;
    }

    public void setSoftEnrageActive(boolean softEnrageActive) {
        this.softEnrageActive = softEnrageActive;
    }
}
