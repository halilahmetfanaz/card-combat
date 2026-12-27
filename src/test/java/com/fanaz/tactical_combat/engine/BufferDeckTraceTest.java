package com.fanaz.tactical_combat.engine;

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
import com.fanaz.tactical_combat.domain.TurnPhase;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end readable log trace verifying every implemented Buffer card (all 18 cards / 10 types)
 * against CONTEXT.md Section 8.A and confirmed gameplay decisions.
 */
class BufferDeckTraceTest {

    @Test
    void traceAllBufferCardsWithEngineLogs() {
        System.out.println("================================================================");
        System.out.println("=== BUFFER FULL 18-CARD DECK VERIFICATION TRACE ===");
        System.out.println("================================================================");

        // 0. Print full 18-card Buffer deck breakdown
        List<CardInstance> fullDeck = BufferDeckFactory.createDeck();
        assertEquals(18, fullDeck.size());
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (CardInstance card : fullDeck) {
            counts.merge(card.name() + " (" + card.cost() + "E)", 1, Integer::sum);
        }
        System.out.println("\n[DECK] BufferDeckFactory.createDeck() -> " + fullDeck.size() + " cards:");
        counts.forEach((label, count) -> System.out.printf("  - %-24s x%d%n", label, count));

        traceScenario1BasicCards();
        traceScenario2BuffsAndTurnOrder();
        traceScenario3DebuffsAndArmorPiercer();
        traceScenario4MarkVariantsAndExpiry();

        System.out.println("\n================================================================");
        System.out.println("=== BUFFER VERIFICATION TRACE COMPLETE ===");
        System.out.println("================================================================");
    }

    private void traceScenario1BasicCards() {
        System.out.println("\n--- SCENARIO 1: Basic Cards (Classic Strike, Field Medic) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        CombatState state = new CombatState("trace-basic", boss, List.of(jugg, mage, buffer));

        jugg.setHp(62);
        buffer.setHp(48);
        CardInstance strike = BufferDeckFactory.classicStrike(1);
        CardInstance medicAlly = BufferDeckFactory.fieldMedic(1);
        CardInstance medicSelf = BufferDeckFactory.fieldMedic(2);
        buffer.getHand().addAll(List.of(strike, medicAlly, medicSelf));

        engine.executePlayCard(state, CombatRole.BUFFER, strike.id(), CombatRole.BOSS);
        engine.executePlayCard(state, CombatRole.BUFFER, medicAlly.id(), CombatRole.JUGGERNAUT);
        engine.executePlayCard(state, CombatRole.BUFFER, medicSelf.id(), null); // defaults to self

        assertEquals(424, boss.getHp());
        assertEquals(66, jugg.getHp());
        assertEquals(50, buffer.getHp());
        assertEquals(0, buffer.getEnergy());
        printLog("Scenario 1 Result: BOSS=" + boss.getHp() + "/430 | JUGG=" + jugg.getHp()
                + "/70 | BUF=" + buffer.getHp() + "/50 | Energy=" + buffer.getEnergy(), state);
    }

    private void traceScenario2BuffsAndTurnOrder() {
        System.out.println("\n--- SCENARIO 2: Buffs (Tactical Order, Empower) + Turn Order FIFO ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        populateBasicDeck(jugg, 12);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);
        CombatState state = new CombatState("trace-buffs", boss, List.of(jugg, mage, buffer));

        engine.startCombat(state);

        CardInstance tacticalOrder = BufferDeckFactory.tacticalOrder(1);
        CardInstance empower = BufferDeckFactory.empower(1);
        CardInstance turnOrder = BufferDeckFactory.turnOrder(1);
        buffer.getHand().clear();
        buffer.getHand().addAll(List.of(tacticalOrder, empower, turnOrder));

        // Turn 1 starts on BUFFER: spends 3E to supercharge Juggernaut and queue a bonus turn before Boss
        engine.executePlayCard(state, CombatRole.BUFFER, tacticalOrder.id(), CombatRole.JUGGERNAUT);
        engine.executePlayCard(state, CombatRole.BUFFER, empower.id(), CombatRole.JUGGERNAUT);
        engine.executePlayCard(state, CombatRole.BUFFER, turnOrder.id(), CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.BUFFER);

        // Juggernaut starts Turn 1 immediately with 4E (3+1) and 5 cards (4+1), attacks with Empower (6+3=9 dmg)
        assertEquals(TurnPhase.JUGGERNAUT_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertEquals(4, jugg.getEnergy());
        assertEquals(5, jugg.getHand().size());

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, jugg.getHand().get(0).id(), CombatRole.BOSS);
        assertEquals(421, boss.getHp());
        assertFalse(jugg.hasStatus(StatusType.EMPOWER));

        // Juggernaut -> Mage -> Juggernaut BONUS_TURN before Boss
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.JUGGERNAUT, state.getActiveActorRole());
        assertEquals(3, jugg.getEnergy());
        assertEquals(4, jugg.getHand().size());

        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());
        engine.resolveBossTurn(state);
        assertEquals(2, state.getTurnNumber());
        assertEquals(TurnPhase.BUFFER_TURN, state.getPhase());
        assertEquals(3, buffer.getEnergy());
        assertEquals(4, buffer.getHand().size());

        printLog("Scenario 2 Result: Turn=" + state.getTurnNumber() + " Phase=" + state.getPhase()
                + " | BOSS=" + boss.getHp() + "/430 | JUGG Energy=" + jugg.getEnergy()
                + " Hand=" + jugg.getHand().size(), state);
    }

    private void traceScenario3DebuffsAndArmorPiercer() {
        System.out.println("\n--- SCENARIO 3: Debuffs (Enfeeble, Corrosive Blast, Armor Piercer, Pocket Sand) ---");
        // Scripted AoE miss rolls: JUGG=0.05 (miss), MAGE=0.50 (hit), BUF=0.15 (miss)
        CombatEngine engine = new CombatEngine(
                new DeckHandler(new Random(42L)),
                new BossAiPlanner(new ScriptedRandom(List.of(0.05, 0.50, 0.15)))
        );
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        populateBasicDeck(jugg, 10);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);
        CombatState state = new CombatState("trace-debuffs", boss, List.of(jugg, mage, buffer));

        boss.setBossPhase(2);
        boss.getFlags().setPhase2Triggered(true);
        boss.setHp(200);
        boss.setShield(30);
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));

        engine.startCombat(state);
        System.out.println("  Boss Intent before Enfeeble: " + boss.getCurrentIntent());

        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);

        CardInstance enfeeble1 = BufferDeckFactory.enfeeble(1);
        CardInstance enfeeble2 = BufferDeckFactory.enfeeble(2);
        CardInstance corrosive = BufferDeckFactory.corrosiveBlast(1);
        CardInstance armorPiercer = BufferDeckFactory.armorPiercer(1);
        CardInstance pocketSand = BufferDeckFactory.pocketSand(1);
        CardInstance strike = BufferDeckFactory.classicStrike(1);
        buffer.setEnergy(5); // showcase all debuffs + follow-up hit in one trace
        buffer.getHand().clear();
        buffer.getHand().addAll(List.of(enfeeble1, enfeeble2, corrosive, armorPiercer, pocketSand, strike));

        // Enfeeble x2 -> sets 2 stacks and refreshes to 2 (not 4); Boss Intent drops 8 -> 6
        engine.executePlayCard(state, CombatRole.BUFFER, enfeeble1.id(), CombatRole.BOSS);
        engine.executePlayCard(state, CombatRole.BUFFER, enfeeble2.id(), CombatRole.BOSS);
        System.out.println("  Boss Intent after Enfeeble x2: " + boss.getCurrentIntent()
                + " | ENFEEBLE stacks=" + boss.getStatus(StatusType.ENFEEBLE).orElseThrow().stacks());

        // Corrosive Blast shreds 8 shield (30 -> 22)
        engine.executePlayCard(state, CombatRole.BUFFER, corrosive.id(), CombatRole.BOSS);
        // Armor Piercer applies one-shot ARMOR_PIERCED(1) (0 direct dmg)
        engine.executePlayCard(state, CombatRole.BUFFER, armorPiercer.id(), CombatRole.BOSS);
        // Pocket Sand costs 0E and applies MISS_CHANCE(1)
        engine.executePlayCard(state, CombatRole.BUFFER, pocketSand.id(), CombatRole.BOSS);
        // Classic Strike (6) converts to 6 True Damage bypassing 22 shield (200 -> 194, shield stays 22)
        engine.executePlayCard(state, CombatRole.BUFFER, strike.id(), CombatRole.BOSS);
        assertEquals(194, boss.getHp());
        assertEquals(22, boss.getShield());

        // Boss AoE (enfeebled 8 -> 6): JUGG misses (no Thorn), MAGE hit for 6, BUF misses;
        // Turn 2 EFFECTS_PHASE decays ENFEEBLE 2 -> 1 (AoE = 1 turn) and MISS_CHANCE 1 -> 0
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);

        assertEquals(70, jugg.getHp());
        assertEquals(39, mage.getHp());
        assertEquals(50, buffer.getHp());
        assertEquals(1, boss.getStatus(StatusType.ENFEEBLE).orElseThrow().stacks());
        assertFalse(boss.hasStatus(StatusType.MISS_CHANCE));

        printLog("Scenario 3 Result: BOSS=" + boss.getHp() + "/430(ENFEEBLE="
                + boss.getStatus(StatusType.ENFEEBLE).orElseThrow().stacks()
                + ", MISS=" + boss.hasStatus(StatusType.MISS_CHANCE) + ") | JUGG=" + jugg.getHp()
                + " MAGE=" + mage.getHp() + " BUF=" + buffer.getHp(), state);
    }

    private void traceScenario4MarkVariantsAndExpiry() {
        System.out.println("\n--- SCENARIO 4: Mark (1-Mark, 2-Mark Override, Teammate Heals, 2-Turn Expiry) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        populateBasicDeck(jugg, 10);
        populateBasicDeck(mage, 10);
        populateBasicDeck(buffer, 10);
        CombatState state = new CombatState("trace-mark", boss, List.of(jugg, mage, buffer));

        // 4a: 1 Mark + Buffer hit -> 2x normal damage
        boss.setShield(5);
        engine.applyEmpower(buffer, 3);
        CardInstance mark1 = BufferDeckFactory.mark(1);
        CardInstance strike1 = BufferDeckFactory.classicStrike(1);
        buffer.getHand().addAll(List.of(mark1, strike1));
        engine.executePlayCard(state, CombatRole.BUFFER, mark1.id(), CombatRole.BOSS);
        engine.executePlayCard(state, CombatRole.BUFFER, strike1.id(), CombatRole.BOSS); // (6+3)*2=18 -> 5sh + 13hp
        assertEquals(417, boss.getHp());
        assertEquals(MarkState.NONE, boss.getMarkState());

        // 4b: 1 Mark + Teammate (Juggernaut) hit -> normal 1x dmg, 60% HP-only self heal (shield dmg excluded)
        engine.applyMark(state, buffer, boss, 1);
        boss.setShield(4);
        jugg.setHp(50);
        engine.applyDamage(state, jugg, boss, 9, false); // 4 shield + 5 HP dmg -> floor(5 * 60%) = 3 self heal
        assertEquals(53, jugg.getHp());
        assertEquals(MarkState.NONE, boss.getMarkState());

        // 4c: 2 Marks + Buffer hit -> 2x computed True Damage bypassing shield, leaves Armor Piercer untouched
        boss.setShield(30);
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ARMOR_PIERCED, 1));
        engine.applyEmpower(buffer, 3);
        buffer.setEnergy(3);
        CardInstance m2a = BufferDeckFactory.mark(1);
        CardInstance m2b = BufferDeckFactory.mark(2);
        CardInstance strike2 = BufferDeckFactory.classicStrike(2);
        buffer.getHand().addAll(List.of(m2a, m2b, strike2));
        engine.executePlayCard(state, CombatRole.BUFFER, m2a.id(), CombatRole.BOSS);
        engine.executePlayCard(state, CombatRole.BUFFER, m2b.id(), CombatRole.BOSS);
        engine.executePlayCard(state, CombatRole.BUFFER, strike2.id(), CombatRole.BOSS); // floor((6+3)*2*1.25)=22 True Dmg
        assertEquals(390, boss.getHp());
        assertEquals(30, boss.getShield());
        assertTrue(boss.hasStatus(StatusType.ARMOR_PIERCED));
        assertEquals(MarkState.NONE, boss.getMarkState());
        boss.removeStatus(StatusType.ARMOR_PIERCED);
        boss.removeStatus(StatusType.VULNERABLE);

        // 4d: 2 Marks + Teammate hit -> 40% HP-only heal to all living teammates, resets all 2 stacks
        engine.applyMark(state, buffer, boss, 2);
        boss.setShield(3);
        jugg.setHp(50);
        mage.setHp(0); // dead -> skipped
        buffer.setHp(46);
        engine.applyDamage(state, jugg, boss, 10, false); // 3 shield + 7 HP dmg -> floor(7 * 40%) = 2 to living party
        assertEquals(52, jugg.getHp());
        assertEquals(0, mage.getHp());
        assertEquals(48, buffer.getHp());
        assertEquals(MarkState.NONE, boss.getMarkState());

        // 4e: 2-Boss-turn expiry via EFFECTS_PHASE
        boss.setShield(0);
        engine.startCombat(state);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.applyMark(state, buffer, boss, 1); // Turn 1 Buffer -> MarkState(1, 2)
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state); // Turn 1 Boss -> Turn 2 EFFECTS_PHASE -> MarkState(1, 1)
        assertEquals(new MarkState(1, 1), boss.getMarkState());
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state); // Turn 2 Boss -> Turn 3 EFFECTS_PHASE -> MarkState.NONE
        assertEquals(MarkState.NONE, boss.getMarkState());

        printLog("Scenario 4 Result: Turn=" + state.getTurnNumber() + " BOSS=" + boss.getHp()
                + "/430 MarkState=" + boss.getMarkState() + " | JUGG=" + jugg.getHp()
                + " MAGE=" + mage.getHp() + " BUF=" + buffer.getHp(), state);
    }

    private void printLog(String header, CombatState state) {
        System.out.println("  " + header);
        List<String> log = state.getCombatLog();
        for (int i = 0; i < log.size(); i++) {
            System.out.printf("    %02d. %s%n", i + 1, log.get(i));
        }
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
