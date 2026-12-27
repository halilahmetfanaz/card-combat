package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BossIntentType;
import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.MarkState;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.web.dto.CardDto;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import com.fanaz.tactical_combat.web.dto.StatusDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class BufferMarkCardTest {

    private CombatEngine engine;
    private CombatState state;
    private CombatantState jugg;
    private CombatantState mage;
    private CombatantState buffer;
    private CombatantState boss;

    @BeforeEach
    void setUp() {
        engine = new CombatEngine(
                new DeckHandler(new Random(42L)),
                new BossAiPlanner(new Random(123L))
        );
        jugg = CombatantState.createJuggernaut("jugg");
        mage = CombatantState.createMage("mage");
        buffer = CombatantState.createBuffer("buffer");
        boss = CombatantState.createBoss("boss");
        state = new CombatState("buffer-batch-5", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void bufferDeckFactoryContainsCompleteEighteenCardDeckWithTwoMarks() {
        List<CardInstance> deck = BufferDeckFactory.createDeck();

        assertEquals(18, deck.size());
        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(18, uniqueIds.size());

        Map<String, Long> countsByName = deck.stream()
                .collect(Collectors.groupingBy(CardInstance::name, Collectors.counting()));
        assertEquals(3L, countsByName.get(BufferDeckFactory.CLASSIC_STRIKE_NAME));
        assertEquals(3L, countsByName.get(BufferDeckFactory.FIELD_MEDIC_NAME));
        assertEquals(2L, countsByName.get(BufferDeckFactory.MARK_NAME));
        assertEquals(2L, countsByName.get(BufferDeckFactory.TACTICAL_ORDER_NAME));
        assertEquals(2L, countsByName.get(BufferDeckFactory.EMPOWER_NAME));
        assertEquals(2L, countsByName.get(BufferDeckFactory.ENFEEBLE_NAME));
        assertEquals(1L, countsByName.get(BufferDeckFactory.TURN_ORDER_NAME));
        assertEquals(1L, countsByName.get(BufferDeckFactory.ARMOR_PIERCER_NAME));
        assertEquals(1L, countsByName.get(BufferDeckFactory.CORROSIVE_BLAST_NAME));
        assertEquals(1L, countsByName.get(BufferDeckFactory.POCKET_SAND_NAME));

        List<CardInstance> marks = deck.stream()
                .filter(c -> BufferDeckFactory.MARK_NAME.equals(c.name()))
                .toList();
        for (CardInstance mark : marks) {
            assertEquals(CombatRole.BUFFER, mark.ownerRole());
            assertEquals(1, mark.cost());
            assertTrue(mark.tags().isEmpty());
            assertEquals(EffectSpec.ApplyMark.single(), mark.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, mark.onDiscardSpec());
        }
    }

    @Test
    void markCapsAtTwoRefreshesRemainingTurnsAndExpiresAfterTwoFullBossTurns() {
        populateBasicDeck(jugg, 10);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);

        engine.startCombat(state);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);

        CardInstance mark1 = BufferDeckFactory.mark(1);
        buffer.getHand().clear();
        buffer.getHand().add(mark1);

        // Turn 1 Buffer applies 1 Mark -> MarkState(1, 2); this round's locked Intent is unchanged
        engine.executePlayCard(state, CombatRole.BUFFER, mark1.id(), CombatRole.BOSS);
        assertEquals(new MarkState(1, 2), boss.getMarkState());
        assertEquals(BossIntentType.SINGLE_ATTACK, boss.getCurrentIntent().actionType());
        assertTrue(boss.hasStatus(StatusType.MARK));

        // Turn 1 Boss acts (Boss turn #1) -> Turn 2 EFFECTS_PHASE decrements remainingTurns 2 -> 1
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);
        assertEquals(2, state.getTurnNumber());
        assertEquals(new MarkState(1, 1), boss.getMarkState());
        // Still Marked at Turn 2 lock -> Boss still attacks (Single Strike) WITH +8 Reactive Shield stacked on top
        assertEquals(BossIntentType.SINGLE_ATTACK, boss.getCurrentIntent().actionType());
        assertEquals(BossAiPlanner.REACTIVE_SHIELD_PHASE_1, boss.getCurrentIntent().shieldAmount());

        // Turn 2 Boss acts (Boss turn #2) -> Turn 3 EFFECTS_PHASE decrements remainingTurns 1 -> 0 (expires!)
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);
        assertEquals(3, state.getTurnNumber());
        assertEquals(MarkState.NONE, boss.getMarkState());
        assertFalse(boss.hasStatus(StatusType.MARK));
    }

    @Test
    void reapplyingMarkStacksToCapTwoAndRefreshesRemainingTurnsToTwo() {
        populateBasicDeck(jugg, 10);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);

        engine.startCombat(state);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);

        // Apply 1 Mark -> (1, 2)
        CardInstance m1 = BufferDeckFactory.mark(1);
        buffer.getHand().clear();
        buffer.getHand().add(m1);
        engine.executePlayCard(state, CombatRole.BUFFER, m1.id(), CombatRole.BOSS);
        assertEquals(new MarkState(1, 2), boss.getMarkState());

        // Advance past Boss turn 1 -> Turn 2 EFFECTS_PHASE -> (1, 1)
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);
        assertEquals(new MarkState(1, 1), boss.getMarkState());

        // Turn 2 Buffer applies Mark -> (2, 2) (stacks 1->2, refreshes remainingTurns to 2)
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        CardInstance m2 = BufferDeckFactory.mark(2);
        buffer.getHand().clear();
        buffer.getHand().add(m2);
        engine.executePlayCard(state, CombatRole.BUFFER, m2.id(), CombatRole.BOSS);
        assertEquals(new MarkState(2, 2), boss.getMarkState());

        // Advance past Boss turn 2 -> Turn 3 EFFECTS_PHASE -> (2, 1) (stacks stay 2 while turns decrement!)
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);
        assertEquals(new MarkState(2, 1), boss.getMarkState());

        // Reapplying Mark at cap=2 stays at 2 and refreshes remainingTurns back to 2
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        CardInstance m3 = BufferDeckFactory.mark(3);
        buffer.getHand().clear();
        buffer.getHand().add(m3);
        engine.executePlayCard(state, CombatRole.BUFFER, m3.id(), null);
        assertEquals(new MarkState(2, 2), boss.getMarkState());
    }

    @Test
    void oneMarkGivesBufferTwoXNormalDamageAndResetsState() {
        boss.setShield(5);
        engine.applyEmpower(buffer, 3);
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 1));

        CardInstance mark = BufferDeckFactory.mark(1);
        CardInstance strike1 = BufferDeckFactory.classicStrike(1);
        CardInstance strike2 = BufferDeckFactory.classicStrike(2);
        buffer.getHand().addAll(List.of(mark, strike1, strike2));

        engine.executePlayCard(state, CombatRole.BUFFER, mark.id(), CombatRole.BOSS);
        // 1 Mark on Buffer hit: floor((6 + 3) * 2.0 * 1.25) = 22 normal damage -> 5 shield + 17 HP
        engine.executePlayCard(state, CombatRole.BUFFER, strike1.id(), CombatRole.BOSS);
        assertEquals(0, boss.getShield());
        assertEquals(413, boss.getHp());
        assertEquals(MarkState.NONE, boss.getMarkState());
        assertFalse(buffer.hasStatus(StatusType.EMPOWER));

        // Second Buffer hit has no Mark: floor(6 * 1.25) = 7
        engine.executePlayCard(state, CombatRole.BUFFER, strike2.id(), CombatRole.BOSS);
        assertEquals(406, boss.getHp());
    }

    @Test
    void oneMarkHealsNonBufferHitterForSixtyPercentOfHpDamageOnlyAndConsumesEvenOnZeroHpDamage() {
        // Case A: Boss has 4 shield, Juggernaut deals 9 damage -> 4 shield + 5 HP dmg -> heals floor(5 * 60%) = 3 HP
        engine.applyMark(state, buffer, boss, 1);
        boss.setShield(4);
        jugg.setHp(50);
        mage.setHp(30);
        buffer.setHp(40);
        engine.applyEmpower(jugg, 3); // Juggernaut deals 6 + 3 = 9 (NOT 2x!)

        DamageResult res1 = engine.applyDamage(state, jugg, boss, 6, false);
        assertEquals(9, res1.rawOutgoing());
        assertEquals(4, res1.shieldAbsorbed());
        assertEquals(5, res1.hpDamage());
        assertTrue(res1.markConsumed());
        assertEquals(MarkState.NONE, boss.getMarkState());

        // Only Juggernaut (hitter) healed by floor(5 * 0.60) = 3; Mage & Buffer unchanged
        assertEquals(53, jugg.getHp());
        assertEquals(30, mage.getHp());
        assertEquals(40, buffer.getHp());

        // Case B: Boss shield absorbs 100% of Mage's hit (hpDamage == 0) -> 0 heal, Mark STILL consumed & reset
        engine.applyMark(state, buffer, boss, 1);
        boss.setShield(20);
        DamageResult res2 = engine.applyDamage(state, mage, boss, 6, false);
        assertEquals(6, res2.shieldAbsorbed());
        assertEquals(0, res2.hpDamage());
        assertTrue(res2.markConsumed());
        assertEquals(MarkState.NONE, boss.getMarkState());
        assertEquals(30, mage.getHp());
    }

    @Test
    void twoMarksGivesBufferTwoXComputedTrueDamageConsumesEmpowerAndLeavesArmorPiercer() {
        boss.setShield(30);
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ARMOR_PIERCED, 1));
        engine.applyEmpower(buffer, 3);
        buffer.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1));

        CardInstance mark1 = BufferDeckFactory.mark(1);
        CardInstance mark2 = BufferDeckFactory.mark(2);
        CardInstance strike = BufferDeckFactory.classicStrike(1);
        buffer.getHand().addAll(List.of(mark1, mark2, strike));

        engine.executePlayCard(state, CombatRole.BUFFER, mark1.id(), CombatRole.BOSS);
        engine.executePlayCard(state, CombatRole.BUFFER, mark2.id(), CombatRole.BOSS);
        assertEquals(new MarkState(2, 2), boss.getMarkState());

        // Buffer 2-Mark override: floor((6 + 3) * 2.0 * 1.25 * 0.75) = 16 True Damage straight to HP!
        engine.executePlayCard(state, CombatRole.BUFFER, strike.id(), CombatRole.BOSS);

        assertEquals(414, boss.getHp());
        assertEquals(30, boss.getShield()); // Boss shield completely bypassed
        assertEquals(MarkState.NONE, boss.getMarkState()); // All 2 Marks reset to 0
        assertFalse(buffer.hasStatus(StatusType.EMPOWER)); // Buffer Empower consumed
        assertTrue(boss.hasStatus(StatusType.ARMOR_PIERCED)); // Armor Piercer NOT consumed by 2-Mark override
    }

    @Test
    void twoMarksHealsAllLivingTeammatesForFortyPercentOfHpDamageOnlyAndResetsAllStacks() {
        engine.applyMark(state, buffer, boss, 2);
        assertEquals(new MarkState(2, 2), boss.getMarkState());

        boss.setShield(3);
        jugg.setHp(50);
        mage.setHp(0); // Dead ally must NOT be healed
        buffer.setHp(48); // Near maxHp (50) -> clamped at 50

        // Juggernaut deals 10 normal damage -> 3 shield + 7 HP dmg -> floor(7 * 40%) = 2 HP to all living teammates
        DamageResult res = engine.applyDamage(state, jugg, boss, 10, false);
        assertEquals(10, res.rawOutgoing());
        assertEquals(3, res.shieldAbsorbed());
        assertEquals(7, res.hpDamage());
        assertTrue(res.markConsumed());
        assertEquals(MarkState.NONE, boss.getMarkState()); // ALL stacks reset to 0 immediately

        assertEquals(52, jugg.getHp()); // 50 + 2
        assertEquals(0, mage.getHp()); // Dead stays dead
        assertEquals(50, buffer.getHp()); // 48 + 2 = 50 (clamped)

        // Exact integer arithmetic check for 35 HP damage: 35 * 40 / 100 = 14 (no IEEE-754 floor drift)
        engine.applyMark(state, buffer, boss, 2);
        jugg.setHp(40);
        buffer.setHp(20);
        engine.applyDamage(state, jugg, boss, 35, false);
        assertEquals(54, jugg.getHp());
        assertEquals(34, buffer.getHp());
    }

    @Test
    void trueDamageArmorPiercerBurnAndThornDoNotConsumeMark() {
        // 1. Armor Piercer on teammate hit with 2 Marks -> True Damage, does NOT consume Mark or trigger Mark heal
        engine.applyMark(state, buffer, boss, 2);
        boss.putStatus(StatusInstance.ofStacks(StatusType.ARMOR_PIERCED, 1));
        boss.setShield(15);
        jugg.setHp(50);

        DamageResult apRes = engine.applyDamage(state, jugg, boss, 6, false);
        assertTrue(apRes.trueDamage());
        assertFalse(apRes.markConsumed());
        assertEquals(424, boss.getHp());
        assertEquals(15, boss.getShield());
        assertEquals(50, jugg.getHp()); // No Mark heal triggered
        assertEquals(new MarkState(2, 2), boss.getMarkState());
        assertFalse(boss.hasStatus(StatusType.ARMOR_PIERCED));

        // 2. Direct true damage does NOT consume Mark
        DamageResult trueRes = engine.applyDamage(state, buffer, boss, 5, true);
        assertFalse(trueRes.markConsumed());
        assertEquals(new MarkState(2, 2), boss.getMarkState());

        // 3. Thorn reflection does NOT consume Mark
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        engine.applyDamage(state, boss, jugg, 10, false);
        assertEquals(new MarkState(2, 2), boss.getMarkState());

        // 4. Burn DOT in EFFECTS_PHASE does NOT consume Mark stacks (only decrements remainingTurns 2 -> 1)
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 3));
        populateBasicDeck(jugg, 6);
        populateBasicDeck(mage, 6);
        populateBasicDeck(buffer, 6);
        engine.resolveEffectsPhase(state);
        assertEquals(new MarkState(2, 1), boss.getMarkState());
    }

    @Test
    void markRejectsAllyTargetAndDtoMapperExposesCardSummaryAndTimedMarkStatus() {
        CardInstance mark = BufferDeckFactory.mark(1);
        buffer.getHand().add(mark);

        // Cannot target an ally
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.BUFFER, mark.id(), CombatRole.JUGGERNAUT));
        assertEquals(3, buffer.getEnergy());
        assertEquals(1, buffer.getHand().size());
        assertEquals(MarkState.NONE, boss.getMarkState());

        // Card DTO summary
        CombatStateResponse beforePlay = CombatDtoMapper.toResponse(state);
        CardDto markDto = beforePlay.party().get(CombatRole.BUFFER).hand().get(0);
        assertEquals("Apply 1 Mark (max 2, 2 turns)", markDto.effectSummary());

        // Play Mark with null targetRole -> defaults to BOSS and syncs StatusDto(MARK, 1, 2)
        engine.executePlayCard(state, CombatRole.BUFFER, mark.id(), null);
        CombatStateResponse afterPlay = CombatDtoMapper.toResponse(state);
        StatusDto markStatusDto = afterPlay.boss().statuses().stream()
                .filter(s -> s.type() == StatusType.MARK)
                .findFirst()
                .orElseThrow();
        assertEquals(1, markStatusDto.stacks());
        assertEquals(2, markStatusDto.remainingTurns());
    }

    private void populateBasicDeck(CombatantState hero, int count) {
        for (int i = 1; i <= count; i++) {
            hero.getDrawPile().add(new CardInstance(
                    hero.getRole() + "-basic-" + i,
                    "Basic-" + i,
                    hero.getRole(),
                    1,
                    Set.of(),
                    EffectSpec.DealDamage.normal(6),
                    null
            ));
        }
    }
}
