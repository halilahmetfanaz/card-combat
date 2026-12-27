package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import com.fanaz.tactical_combat.web.dto.CardDto;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class BufferDebuffCardsTest {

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
        state = new CombatState("buffer-batch-3", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void bufferDeckFactoryContainsExactBatchThreeDebuffCards() {
        List<CardInstance> deck = BufferDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> enfeebles = deck.stream()
                .filter(c -> BufferDeckFactory.ENFEEBLE_NAME.equals(c.name()))
                .toList();
        assertEquals(2, enfeebles.size());
        for (CardInstance card : enfeebles) {
            assertEquals(CombatRole.BUFFER, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(EffectSpec.ApplyStatus.refresh(StatusType.ENFEEBLE, 2), card.effectSpec());
        }

        List<CardInstance> armorPiercers = deck.stream()
                .filter(c -> BufferDeckFactory.ARMOR_PIERCER_NAME.equals(c.name()))
                .toList();
        assertEquals(1, armorPiercers.size());
        CardInstance ap = armorPiercers.get(0);
        assertEquals(CombatRole.BUFFER, ap.ownerRole());
        assertEquals(1, ap.cost());
        assertTrue(ap.tags().isEmpty());
        assertEquals(EffectSpec.ApplyStatus.refresh(StatusType.ARMOR_PIERCED, 1), ap.effectSpec());

        List<CardInstance> corrosiveBlasts = deck.stream()
                .filter(c -> BufferDeckFactory.CORROSIVE_BLAST_NAME.equals(c.name()))
                .toList();
        assertEquals(1, corrosiveBlasts.size());
        CardInstance cb = corrosiveBlasts.get(0);
        assertEquals(CombatRole.BUFFER, cb.ownerRole());
        assertEquals(1, cb.cost());
        assertTrue(cb.tags().isEmpty());
        assertEquals(new EffectSpec.ShredShield(8), cb.effectSpec());

        List<CardInstance> pocketSands = deck.stream()
                .filter(c -> BufferDeckFactory.POCKET_SAND_NAME.equals(c.name()))
                .toList();
        assertEquals(1, pocketSands.size());
        CardInstance ps = pocketSands.get(0);
        assertEquals(CombatRole.BUFFER, ps.ownerRole());
        assertEquals(0, ps.cost());
        assertTrue(ps.tags().isEmpty());
        assertEquals(EffectSpec.ApplyStatus.add(StatusType.MISS_CHANCE, 1), ps.effectSpec());
    }

    @Test
    void enfeebleAppliesTwoStacksRefreshesInsteadOfStackingAndCountsAoeAsOneTurn() {
        populateBasicDeck(jugg, 10);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);

        // Configure Phase 2 already triggered so Boss step 0 is Sweeping Enfeeble AoE (8)
        boss.setBossPhase(2);
        boss.getFlags().setPhase2Triggered(true);
        boss.setHp(200);

        engine.startCombat(state);
        assertEquals(8, boss.getCurrentIntent().computedDamage());

        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);

        CardInstance enfeeble1 = BufferDeckFactory.enfeeble(1);
        CardInstance enfeeble2 = BufferDeckFactory.enfeeble(2);
        buffer.getHand().clear();
        buffer.getHand().addAll(List.of(enfeeble1, enfeeble2));

        // First Enfeeble sets Boss ENFEEBLE to 2 and immediately reduces Intent damage (8 * 0.75 = 6)
        engine.executePlayCard(state, CombatRole.BUFFER, enfeeble1.id(), CombatRole.BOSS);
        assertEquals(2, boss.getStatus(StatusType.ENFEEBLE).orElseThrow().stacks());
        assertEquals(6, boss.getCurrentIntent().computedDamage());

        // Second Enfeeble in same turn refreshes to 2 (must NOT stack to 4)
        engine.executePlayCard(state, CombatRole.BUFFER, enfeeble2.id(), CombatRole.BOSS);
        assertEquals(2, boss.getStatus(StatusType.ENFEEBLE).orElseThrow().stacks());

        // End Buffer turn -> Boss performs AoE (hits all 3 heroes for 6 dmg each) -> Turn 2 EFFECTS_PHASE decays by 1
        engine.endTurn(state, CombatRole.BUFFER);
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());
        engine.resolveBossTurn(state);

        // All 3 heroes took enfeebled AoE damage (6 each)
        assertEquals(64, jugg.getHp());
        assertEquals(39, mage.getHp());
        assertEquals(44, buffer.getHp());
        // Multi-target AoE counted as 1 turn: decayed 2 -> 1 in Turn 2 EFFECTS_PHASE (not consumed per hero)
        assertEquals(1, boss.getStatus(StatusType.ENFEEBLE).orElseThrow().stacks());

        // Re-applying Enfeeble when Boss has 1 stack refreshes back to 2 (not 3)
        CardInstance enfeebleRefresh = BufferDeckFactory.enfeeble(1);
        buffer.getHand().add(enfeebleRefresh);
        buffer.resetEnergyForTurn();
        engine.executePlayCard(state, CombatRole.BUFFER, enfeebleRefresh.id(), null);
        assertEquals(2, boss.getStatus(StatusType.ENFEEBLE).orElseThrow().stacks());
    }

    @Test
    void armorPiercerDoesNoDirectDamageAndConvertsOnlyNextHitToTrueDamage() {
        boss.setShield(30);
        boss.putStatus(StatusInstance.ofStacks(StatusType.MARK, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 1));
        engine.applyEmpower(jugg, 3);

        CardInstance armorPiercer = BufferDeckFactory.armorPiercer(1);
        CardInstance corrosiveBlast = BufferDeckFactory.corrosiveBlast(1);
        buffer.getHand().addAll(List.of(armorPiercer, corrosiveBlast));

        // Armor Piercer itself deals 0 damage and sets one-shot ARMOR_PIERCED flag (1 stack)
        engine.executePlayCard(state, CombatRole.BUFFER, armorPiercer.id(), CombatRole.BOSS);
        assertEquals(430, boss.getHp());
        assertEquals(30, boss.getShield());
        assertEquals(1, boss.getStatus(StatusType.ARMOR_PIERCED).orElseThrow().stacks());

        // Corrosive Blast shreds shield (30 -> 22) and must NOT consume ARMOR_PIERCED
        engine.executePlayCard(state, CombatRole.BUFFER, corrosiveBlast.id(), CombatRole.BOSS);
        assertEquals(22, boss.getShield());
        assertEquals(1, boss.getStatus(StatusType.ARMOR_PIERCED).orElseThrow().stacks());

        // ARMOR_PIERCED also persists across EFFECTS_PHASE (even when Burn ticks)
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 2));
        populateBasicDeck(jugg, 6);
        populateBasicDeck(mage, 6);
        populateBasicDeck(buffer, 6);
        engine.resolveEffectsPhase(state);
        assertEquals(20, boss.getShield()); // Burn hit shield (22 -> 20)
        assertEquals(1, boss.getStatus(StatusType.ARMOR_PIERCED).orElseThrow().stacks());

        // Next hero attack (Buffer Classic Strike, base 6) becomes True Damage via Armor Piercer:
        // bypasses 20 shield, ignores Empower(+3), 1-Mark(2x), Vulnerable(+25%), does not consume Empower/Mark
        engine.applyEmpower(buffer, 3);
        boss.putStatus(StatusInstance.ofStacks(StatusType.MARK, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 1));
        CardInstance strike1 = BufferDeckFactory.classicStrike(1);
        CardInstance strike2 = BufferDeckFactory.classicStrike(2);
        buffer.resetEnergyForTurn();
        buffer.getHand().clear();
        buffer.getHand().addAll(List.of(strike1, strike2));

        engine.executePlayCard(state, CombatRole.BUFFER, strike1.id(), CombatRole.BOSS);
        assertEquals(424, boss.getHp()); // 6 true damage straight to HP
        assertEquals(20, boss.getShield()); // shield untouched
        assertFalse(boss.hasStatus(StatusType.ARMOR_PIERCED)); // consumed after 1 hit
        assertTrue(buffer.hasStatus(StatusType.EMPOWER)); // not consumed by true damage
        assertTrue(boss.hasStatus(StatusType.MARK)); // not consumed by true damage

        // Second attack resolves normally: (6 + 3) * 2.0 * 1.25 = 22 -> breaks 20 shield, deals 2 HP dmg
        engine.executePlayCard(state, CombatRole.BUFFER, strike2.id(), CombatRole.BOSS);
        assertEquals(0, boss.getShield());
        assertEquals(422, boss.getHp());
        assertFalse(buffer.hasStatus(StatusType.EMPOWER));
        assertFalse(boss.hasStatus(StatusType.MARK));
    }

    @Test
    void corrosiveBlastShredsUpToEightShieldClampsAtZeroAndIsPlayableAtZeroShield() {
        CardInstance blast1 = BufferDeckFactory.corrosiveBlast(1);
        CardInstance blast2 = BufferDeckFactory.corrosiveBlast(2);
        CardInstance blast3 = BufferDeckFactory.corrosiveBlast(3);
        buffer.getHand().addAll(List.of(blast1, blast2, blast3));

        boss.setShield(12);

        // Shred 8 from 12 -> 4 remaining, HP untouched
        engine.executePlayCard(state, CombatRole.BUFFER, blast1.id(), CombatRole.BOSS);
        assertEquals(4, boss.getShield());
        assertEquals(430, boss.getHp());

        // Shred 8 from 4 -> clamped at 0, HP untouched
        engine.executePlayCard(state, CombatRole.BUFFER, blast2.id(), null);
        assertEquals(0, boss.getShield());
        assertEquals(430, boss.getHp());

        // Playable even at 0 shield -> stays 0 and moves to discardPile
        engine.executePlayCard(state, CombatRole.BUFFER, blast3.id(), CombatRole.BOSS);
        assertEquals(0, boss.getShield());
        assertEquals(430, boss.getHp());
        assertEquals(3, buffer.getDiscardPile().size());
    }

    @Test
    void pocketSandCostsZeroAppliesMissChanceSkipsThornOnSingleMissAndDecaysAfterTurn() {
        // Scripted Random: nextDouble() returns 0.10 (< 0.20 => MISS)
        CombatEngine missEngine = new CombatEngine(
                new DeckHandler(new Random(42L)),
                new BossAiPlanner(new ScriptedRandom(List.of(0.10)))
        );

        jugg.getFlags().setTaunt(true);
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        buffer.setEnergy(0); // Verify 0E cost works at 0 energy

        CardInstance pocketSand = BufferDeckFactory.pocketSand(1);
        buffer.getHand().add(pocketSand);

        missEngine.executePlayCard(state, CombatRole.BUFFER, pocketSand.id(), CombatRole.BOSS);
        assertEquals(0, buffer.getEnergy());
        assertEquals(1, boss.getStatus(StatusType.MISS_CHANCE).orElseThrow().stacks());

        // Boss single-target attack misses Juggernaut -> 0 dmg, no Thorn reflected
        populateBasicDeck(jugg, 6);
        populateBasicDeck(mage, 6);
        populateBasicDeck(buffer, 6);
        missEngine.resolveBossTurn(state);

        assertEquals(70, jugg.getHp());
        assertEquals(430, boss.getHp()); // Thorn did NOT trigger on missed attack
        assertFalse(boss.hasStatus(StatusType.MISS_CHANCE)); // Decayed 1 -> 0 in Turn 2 EFFECTS_PHASE
        assertTrue(state.getCombatLog().stream().anyMatch(log -> log.contains("BOSS missed JUGGERNAUT")));
    }

    @Test
    void pocketSandRollsIndependentlyPerHeroOnAoeAndSkipsThornAndAoeEnfeebleOnMiss() {
        // Living hero order in party map: JUGGERNAUT, MAGE, BUFFER
        // Rolls: JUGG = 0.05 (miss), MAGE = 0.50 (hit), BUFFER = 0.19 (miss)
        CombatEngine scriptedEngine = new CombatEngine(
                new DeckHandler(new Random(42L)),
                new BossAiPlanner(new ScriptedRandom(List.of(0.05, 0.50, 0.19)))
        );

        boss.setBossPhase(2);
        boss.getFlags().setPhase2Triggered(true);
        boss.setHp(200); // Phase 2 step 0 = Sweeping Enfeeble AoE (8)
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        // Seed 1 stack of ENFEEBLE on all heroes so after Boss AoE (+1 on hit) + Turn 2 decay (-1),
        // only heroes that were actually hit still have 1 stack remaining.
        jugg.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1));
        mage.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1));
        buffer.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1));

        CardInstance pocketSand = BufferDeckFactory.pocketSand(1);
        buffer.getHand().add(pocketSand);
        scriptedEngine.executePlayCard(state, CombatRole.BUFFER, pocketSand.id(), CombatRole.BOSS);

        populateBasicDeck(jugg, 6);
        populateBasicDeck(mage, 6);
        populateBasicDeck(buffer, 6);
        scriptedEngine.resolveBossTurn(state);

        // Juggernaut dodged -> full HP, no Thorn reflected, no AoE Enfeeble (1 -> 0 after decay)
        assertEquals(70, jugg.getHp());
        assertEquals(200, boss.getHp());
        assertFalse(jugg.hasStatus(StatusType.ENFEEBLE));

        // Mage got hit -> 45 - 8 = 37 HP and received +1 AoE Enfeeble (1 + 1 - 1 = 1 remaining)
        assertEquals(37, mage.getHp());
        assertEquals(1, mage.getStatus(StatusType.ENFEEBLE).orElseThrow().stacks());

        // Buffer dodged -> full HP, no AoE Enfeeble (1 -> 0 after decay)
        assertEquals(50, buffer.getHp());
        assertFalse(buffer.hasStatus(StatusType.ENFEEBLE));

        assertTrue(state.getCombatLog().stream().anyMatch(log -> log.contains("BOSS missed JUGGERNAUT")));
        assertTrue(state.getCombatLog().stream().anyMatch(log -> log.contains("BOSS missed BUFFER")));
        assertFalse(state.getCombatLog().stream().anyMatch(log -> log.contains("BOSS missed MAGE")));
    }

    @Test
    void debuffCardsRejectAllyTargetsWithoutSpendingEnergyOrRemovingCard() {
        CardInstance enfeeble = BufferDeckFactory.enfeeble(1);
        CardInstance armorPiercer = BufferDeckFactory.armorPiercer(1);
        CardInstance corrosiveBlast = BufferDeckFactory.corrosiveBlast(1);
        CardInstance pocketSand = BufferDeckFactory.pocketSand(1);
        buffer.getHand().addAll(List.of(enfeeble, armorPiercer, corrosiveBlast, pocketSand));

        for (CardInstance card : List.of(enfeeble, armorPiercer, corrosiveBlast, pocketSand)) {
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.BUFFER, card.id(), CombatRole.JUGGERNAUT),
                    "Expected ally target rejection for " + card.name());
        }

        assertEquals(3, buffer.getEnergy());
        assertEquals(4, buffer.getHand().size());
        assertTrue(buffer.getDiscardPile().isEmpty());
    }

    @Test
    void dtoMapperSummarizesBatchThreeDebuffCardsCleanly() {
        buffer.getHand().addAll(List.of(
                BufferDeckFactory.enfeeble(1),
                BufferDeckFactory.armorPiercer(1),
                BufferDeckFactory.corrosiveBlast(1),
                BufferDeckFactory.pocketSand(1)
        ));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        List<CardDto> handDtos = response.party().get(CombatRole.BUFFER).hand();

        assertEquals("Apply ENFEEBLE (2)", handDtos.get(0).effectSummary());
        assertEquals("Next hit deals True Damage bypassing shield", handDtos.get(1).effectSummary());
        assertEquals("Shred 8 shield", handDtos.get(2).effectSummary());
        assertEquals("Apply Miss Chance (1)", handDtos.get(3).effectSummary());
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

    /**
     * Deterministic Random returning scripted double rolls for miss-chance tests.
     */
    private static final class ScriptedRandom extends Random {
        private final Deque<Double> doubles;

        private ScriptedRandom(List<Double> values) {
            super(0L);
            this.doubles = new ArrayDeque<>(values);
        }

        @Override
        public double nextDouble() {
            return doubles.isEmpty() ? 0.99 : doubles.pollFirst();
        }
    }
}
