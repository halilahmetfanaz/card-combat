package com.fanaz.tactical_combat.domain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class CombatState {

    private final String sessionId;
    private int turnNumber;
    private TurnPhase phase;
    private final Deque<CombatRole> cycleQueue = new ArrayDeque<>();
    private final Deque<CombatRole> bonusTurnQueue = new ArrayDeque<>();
    private final CombatantState boss;
    private final Map<CombatRole, CombatantState> party = new EnumMap<>(CombatRole.class);
    private final List<String> combatLog = new ArrayList<>();

    private CombatRole activeActorRole;
    private PendingDiscardChoice pendingDiscardChoice;
    private PendingLockChoice pendingLockChoice;
    private int bonusTurnsInCurrentCycle;
    private int bossActionIndex;
    private CombatRole plannedBossTarget;
    private BossRoundPlan lockedBossPlan;

    public CombatState(String sessionId, CombatantState boss, List<CombatantState> heroes) {
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId must not be null");
        this.boss = Objects.requireNonNull(boss, "boss must not be null");
        if (boss.getRole() != CombatRole.BOSS) {
            throw new IllegalArgumentException("boss must have role BOSS");
        }
        Objects.requireNonNull(heroes, "heroes must not be null");
        for (CombatantState hero : heroes) {
            Objects.requireNonNull(hero, "hero must not be null");
            if (!hero.getRole().isHero()) {
                throw new IllegalArgumentException("Party member cannot have role BOSS");
            }
            if (party.put(hero.getRole(), hero) != null) {
                throw new IllegalArgumentException("Duplicate hero role in party: " + hero.getRole());
            }
        }
        this.turnNumber = 1;
        this.phase = TurnPhase.EFFECTS_PHASE;
    }

    public String getSessionId() {
        return sessionId;
    }

    public int getTurnNumber() {
        return turnNumber;
    }

    public void setTurnNumber(int turnNumber) {
        if (turnNumber < 1) {
            throw new IllegalArgumentException("turnNumber must be >= 1");
        }
        this.turnNumber = turnNumber;
    }

    public TurnPhase getPhase() {
        return phase;
    }

    public void setPhase(TurnPhase phase) {
        this.phase = Objects.requireNonNull(phase, "phase must not be null");
    }

    public Deque<CombatRole> getCycleQueue() {
        return cycleQueue;
    }

    public Deque<CombatRole> getBonusTurnQueue() {
        return bonusTurnQueue;
    }

    public CombatantState getBoss() {
        return boss;
    }

    public Map<CombatRole, CombatantState> getParty() {
        return party;
    }

    public CombatantState getHero(CombatRole role) {
        if (role == null || !role.isHero()) {
            throw new IllegalArgumentException("Expected a hero role, got: " + role);
        }
        CombatantState hero = party.get(role);
        if (hero == null) {
            throw new IllegalArgumentException("Hero not present in party: " + role);
        }
        return hero;
    }

    public List<CombatantState> getLivingHeroes() {
        return party.values().stream()
                .filter(CombatantState::isAlive)
                .toList();
    }

    public boolean isBossDefeated() {
        return boss.isDead();
    }

    public boolean isPartyWiped() {
        return party.values().stream().allMatch(CombatantState::isDead);
    }

    public List<String> getCombatLog() {
        return combatLog;
    }

    public void log(String entry) {
        Objects.requireNonNull(entry, "log entry must not be null");
        combatLog.add(entry);
    }

    public CombatRole getActiveActorRole() {
        return activeActorRole;
    }

    public void setActiveActorRole(CombatRole activeActorRole) {
        this.activeActorRole = activeActorRole;
    }

    public PendingDiscardChoice getPendingDiscardChoice() {
        return pendingDiscardChoice;
    }

    public void setPendingDiscardChoice(PendingDiscardChoice pendingDiscardChoice) {
        this.pendingDiscardChoice = pendingDiscardChoice;
    }

    public boolean hasPendingDiscardChoice() {
        return pendingDiscardChoice != null;
    }

    public PendingLockChoice getPendingLockChoice() {
        return pendingLockChoice;
    }

    public void setPendingLockChoice(PendingLockChoice pendingLockChoice) {
        this.pendingLockChoice = pendingLockChoice;
    }

    public boolean hasPendingLockChoice() {
        return pendingLockChoice != null;
    }

    public int getBonusTurnsInCurrentCycle() {
        return bonusTurnsInCurrentCycle;
    }

    public void setBonusTurnsInCurrentCycle(int bonusTurnsInCurrentCycle) {
        this.bonusTurnsInCurrentCycle = Math.max(0, bonusTurnsInCurrentCycle);
    }

    public int getBossActionIndex() {
        return bossActionIndex;
    }

    public void setBossActionIndex(int bossActionIndex) {
        this.bossActionIndex = Math.max(0, bossActionIndex);
    }

    public CombatRole getPlannedBossTarget() {
        return plannedBossTarget;
    }

    public void setPlannedBossTarget(CombatRole plannedBossTarget) {
        this.plannedBossTarget = plannedBossTarget;
    }

    public BossRoundPlan getLockedBossPlan() {
        return lockedBossPlan;
    }

    public void setLockedBossPlan(BossRoundPlan lockedBossPlan) {
        this.lockedBossPlan = lockedBossPlan;
    }
}
