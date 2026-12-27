package com.fanaz.tactical_combat.domain;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class CombatantState {

    public static final int DEFAULT_HERO_ENERGY = 3;
    public static final int JUGGERNAUT_MAX_HP = 70;
    public static final int BUFFER_MAX_HP = 50;
    public static final int MAGE_MAX_HP = 45;
    public static final int BOSS_MAX_HP = 430;

    private final String id;
    private final CombatRole role;
    private int hp;
    private final int maxHp;
    private int shield;
    private int energy;
    private final int maxEnergy;
    private int pendingBonusEnergy;
    private int pendingBonusDraw;

    private final List<CardInstance> drawPile = new ArrayList<>();
    private final List<CardInstance> discardPile = new ArrayList<>();
    private final List<CardInstance> hand = new ArrayList<>();
    private final List<CardInstance> exhaustPile = new ArrayList<>();

    private final Map<StatusType, StatusInstance> statuses = new EnumMap<>(StatusType.class);
    private final CombatantFlags flags = new CombatantFlags();
    private MarkState markState = MarkState.NONE;

    private ElementalStance combustionAuraStance;
    private int combustionAuraDiscardsThisTurn;
    private int explicitDiscardsThisTurn;
    private int bossPhase;
    private BossIntent currentIntent;

    public CombatantState(String id, CombatRole role, int maxHp, int maxEnergy) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.role = Objects.requireNonNull(role, "role must not be null");
        if (maxHp <= 0) {
            throw new IllegalArgumentException("maxHp must be positive");
        }
        if (maxEnergy < 0) {
            throw new IllegalArgumentException("maxEnergy must not be negative");
        }
        this.maxHp = maxHp;
        this.hp = maxHp;
        this.maxEnergy = maxEnergy;
        this.energy = maxEnergy;
        this.bossPhase = (role == CombatRole.BOSS) ? 1 : 0;
    }

    public static CombatantState createJuggernaut(String id) {
        return new CombatantState(id, CombatRole.JUGGERNAUT, JUGGERNAUT_MAX_HP, DEFAULT_HERO_ENERGY);
    }

    public static CombatantState createBuffer(String id) {
        return new CombatantState(id, CombatRole.BUFFER, BUFFER_MAX_HP, DEFAULT_HERO_ENERGY);
    }

    public static CombatantState createMage(String id) {
        return new CombatantState(id, CombatRole.MAGE, MAGE_MAX_HP, DEFAULT_HERO_ENERGY);
    }

    public static CombatantState createBoss(String id) {
        return new CombatantState(id, CombatRole.BOSS, BOSS_MAX_HP, 0);
    }

    public String getId() {
        return id;
    }

    public CombatRole getRole() {
        return role;
    }

    public int getHp() {
        return hp;
    }

    public void setHp(int hp) {
        this.hp = Math.max(0, Math.min(hp, maxHp));
    }

    public int getMaxHp() {
        return maxHp;
    }

    public boolean isAlive() {
        return hp > 0;
    }

    public boolean isDead() {
        return hp <= 0;
    }

    public int getShield() {
        return shield;
    }

    public void setShield(int shield) {
        this.shield = Math.max(0, shield);
    }

    public int getEnergy() {
        return energy;
    }

    public void setEnergy(int energy) {
        this.energy = Math.max(0, energy);
    }

    public int getMaxEnergy() {
        return maxEnergy;
    }

    public void resetEnergyForTurn() {
        this.energy = this.maxEnergy;
    }

    public int getPendingBonusEnergy() {
        return pendingBonusEnergy;
    }

    public void addPendingBonusEnergy(int delta) {
        if (delta < 0) {
            throw new IllegalArgumentException("pending bonus energy delta must not be negative");
        }
        this.pendingBonusEnergy += delta;
    }

    public int consumePendingBonusEnergy() {
        int amount = this.pendingBonusEnergy;
        this.pendingBonusEnergy = 0;
        return amount;
    }

    public int getPendingBonusDraw() {
        return pendingBonusDraw;
    }

    public void addPendingBonusDraw(int delta) {
        if (delta < 0) {
            throw new IllegalArgumentException("pending bonus draw delta must not be negative");
        }
        this.pendingBonusDraw += delta;
    }

    public int consumePendingBonusDraw() {
        int amount = this.pendingBonusDraw;
        this.pendingBonusDraw = 0;
        return amount;
    }

    public List<CardInstance> getDrawPile() {
        return drawPile;
    }

    public List<CardInstance> getDiscardPile() {
        return discardPile;
    }

    public List<CardInstance> getHand() {
        return hand;
    }

    public List<CardInstance> getExhaustPile() {
        return exhaustPile;
    }

    public Map<StatusType, StatusInstance> getStatuses() {
        return statuses;
    }

    public Optional<StatusInstance> getStatus(StatusType type) {
        return Optional.ofNullable(statuses.get(type));
    }

    public boolean hasStatus(StatusType type) {
        StatusInstance instance = statuses.get(type);
        return instance != null && !instance.isExpired();
    }

    public void putStatus(StatusInstance status) {
        Objects.requireNonNull(status, "status must not be null");
        if (status.type() == StatusType.MARK) {
            if (status.isExpired()) {
                setMarkState(MarkState.NONE);
            } else {
                int clampedStacks = Math.min(MarkState.MAX_STACKS, status.stacks());
                int turns = (status.remainingTurns() != null)
                        ? status.remainingTurns()
                        : MarkState.DEFAULT_DURATION_TURNS;
                setMarkState(new MarkState(clampedStacks, turns));
            }
            return;
        }
        if (status.isExpired()) {
            statuses.remove(status.type());
        } else {
            statuses.put(status.type(), status);
        }
    }

    public void removeStatus(StatusType type) {
        if (type == StatusType.MARK) {
            this.markState = MarkState.NONE;
        }
        statuses.remove(type);
    }

    public MarkState getMarkState() {
        return markState;
    }

    public void setMarkState(MarkState markState) {
        this.markState = (markState == null || !markState.isActive()) ? MarkState.NONE : markState;
        if (this.markState.isActive()) {
            statuses.put(
                    StatusType.MARK,
                    StatusInstance.ofTimed(StatusType.MARK, this.markState.stacks(), this.markState.remainingTurns())
            );
        } else {
            statuses.remove(StatusType.MARK);
        }
    }

    public CombatantFlags getFlags() {
        return flags;
    }

    public ElementalStance getCombustionAuraStance() {
        return combustionAuraStance;
    }

    public void setCombustionAuraStance(ElementalStance combustionAuraStance) {
        this.combustionAuraStance = combustionAuraStance;
    }

    public int getCombustionAuraDiscardsThisTurn() {
        return combustionAuraDiscardsThisTurn;
    }

    public int incrementCombustionAuraDiscardsThisTurn() {
        return ++this.combustionAuraDiscardsThisTurn;
    }

    public void resetCombustionAuraDiscardsThisTurn() {
        this.combustionAuraDiscardsThisTurn = 0;
    }

    public int getExplicitDiscardsThisTurn() {
        return explicitDiscardsThisTurn;
    }

    public int incrementExplicitDiscardsThisTurn() {
        return ++this.explicitDiscardsThisTurn;
    }

    public void resetExplicitDiscardsThisTurn() {
        this.explicitDiscardsThisTurn = 0;
    }

    public int getBossPhase() {
        return bossPhase;
    }

    public void setBossPhase(int bossPhase) {
        this.bossPhase = bossPhase;
    }

    public BossIntent getCurrentIntent() {
        return currentIntent;
    }

    public void setCurrentIntent(BossIntent currentIntent) {
        this.currentIntent = currentIntent;
    }
}
