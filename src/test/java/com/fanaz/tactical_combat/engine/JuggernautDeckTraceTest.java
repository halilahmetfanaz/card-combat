package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BossIntentType;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.MarkState;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end readable log trace verifying every implemented Juggernaut card (all 18 cards / 10 types)
 * against CONTEXT.md Section 8.B and confirmed gameplay decisions.
 */
class JuggernautDeckTraceTest {

    @Test
    void traceAllJuggernautCardsWithEngineLogs() {
        System.out.println("================================================================");
        System.out.println("=== JUGGERNAUT FULL 17-CARD DECK VERIFICATION TRACE ===");
        System.out.println("================================================================");

        // 0. Print full 17-card Juggernaut deck breakdown
        List<CardInstance> fullDeck = JuggernautDeckFactory.createDeck();
        assertEquals(17, fullDeck.size());
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (CardInstance card : fullDeck) {
            counts.merge(card.name() + " (" + card.cost() + "E)", 1, Integer::sum);
        }
        System.out.println("\n[DECK] JuggernautDeckFactory.createDeck() -> " + fullDeck.size() + " cards:");
        counts.forEach((label, count) -> System.out.printf("  - %-26s x%d%n", label, count));

        traceScenario1BasicCards();
        traceScenario2StancesTauntAndThorn();
        traceScenario3ShieldBatteryAndVulnerableStrike();
        traceScenario4RiskyRetainingShatterAndConcussion();

        System.out.println("\n================================================================");
        System.out.println("=== JUGGERNAUT VERIFICATION TRACE COMPLETE ===");
        System.out.println("================================================================");
    }

    private void traceScenario1BasicCards() {
        System.out.println("\n--- SCENARIO 1: Batch 1 Basic Cards (Default Strike, Default Shield) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        CombatState state = new CombatState("jugg-trace-basic", boss, List.of(jugg, mage, buffer));

        jugg.setHp(60);
        engine.applyEmpower(jugg, 3);
        engine.applyMark(state, buffer, boss, 1);

        CardInstance shield1 = JuggernautDeckFactory.defaultShield(1);
        CardInstance shield2 = JuggernautDeckFactory.defaultShield(2);
        CardInstance strike1 = JuggernautDeckFactory.defaultStrike(1);
        jugg.getHand().addAll(List.of(shield1, shield2, strike1));

        // Self-only Default Shield rejects non-self target (MAGE) without spending energy/card
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield1.id(), CombatRole.MAGE));

        // Play 2x Default Shield on self (null + explicit JUGGERNAUT -> 5 + 5 = 10 shield)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield1.id(), null);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shield2.id(), CombatRole.JUGGERNAUT);

        // Play Default Strike with +3 Empower & 1 Mark on Boss: (6 + 3) = 9 dmg, 60% HP self-heal = +5 HP (60 -> 65)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike1.id(), CombatRole.BOSS);

        assertEquals(10, jugg.getShield());
        assertEquals(65, jugg.getHp());
        assertEquals(421, boss.getHp());
        assertEquals(MarkState.NONE, boss.getMarkState());
        assertFalse(jugg.hasStatus(StatusType.EMPOWER));
        assertEquals(0, jugg.getEnergy());

        printLog("Scenario 1 Result: BOSS=" + boss.getHp() + "/430 | JUGG=" + jugg.getHp()
                + "/70(Sh:" + jugg.getShield() + ") | Energy=" + jugg.getEnergy(), state);
    }

    private void traceScenario2StancesTauntAndThorn() {
        System.out.println("\n--- SCENARIO 2: Batch 2 Stances (Taunt Stance, Thorn Stance x2 Coexist & Post-Boss Clear) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);
        CombatState state = new CombatState("jugg-trace-stances", boss, List.of(jugg, mage, buffer));

        engine.startCombat(state);
        state.setPlannedBossTarget(CombatRole.MAGE);
        engine.updateBossIntent(state);
        System.out.println("  Boss Intent before Taunt Stance: " + boss.getCurrentIntent());

        CardInstance taunt = JuggernautDeckFactory.tauntStance(1);
        CardInstance thorn1 = JuggernautDeckFactory.thornStance(1);
        CardInstance thorn2 = JuggernautDeckFactory.thornStance(2);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(taunt, thorn1, thorn2));

        // Taunt (4 sh) + Thorn x2 (3+3 sh, 4+4=8 additive Thorn) -> 10 shield, Taunt=true, Thorn=8
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, taunt.id(), null);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, thorn1.id(), null);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, thorn2.id(), CombatRole.JUGGERNAUT);
        System.out.println("  Boss Intent after Taunt Stance:  " + boss.getCurrentIntent());

        assertEquals(10, jugg.getShield());
        assertTrue(jugg.getFlags().isTaunt());
        assertEquals(8, jugg.getStatus(StatusType.THORN).orElseThrow().stacks());
        assertEquals(CombatRole.JUGGERNAUT, boss.getCurrentIntent().targetRole());

        // Boss Warmup Poke (12) redirected from Mage -> Juggernaut (10 sh + 2 HP), Boss takes 8 Thorn
        // Post-Boss cleanup clears both Taunt and THORN
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);

        assertEquals(68, jugg.getHp());
        assertEquals(45, mage.getHp());
        assertEquals(422, boss.getHp());
        assertFalse(jugg.getFlags().isTaunt());
        assertFalse(jugg.hasStatus(StatusType.THORN));

        printLog("Scenario 2 Result: Turn=" + state.getTurnNumber() + " | BOSS=" + boss.getHp()
                + "/430 | JUGG=" + jugg.getHp() + "/70(Taunt=" + jugg.getFlags().isTaunt()
                + ", Thorn=" + jugg.hasStatus(StatusType.THORN) + ") | MAGE=" + mage.getHp() + "/45", state);
    }

    private void traceScenario3ShieldBatteryAndVulnerableStrike() {
        System.out.println("\n--- SCENARIO 3: Batch 3 Support & Debuff (Shield Battery, Vulnerable Strike) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);
        CombatState state = new CombatState("jugg-trace-support", boss, List.of(jugg, mage, buffer));

        engine.startCombat(state);
        engine.endTurn(state, CombatRole.BUFFER);

        CardInstance batterySelf = JuggernautDeckFactory.shieldBattery(1);
        CardInstance batteryMage = JuggernautDeckFactory.shieldBattery(2);
        CardInstance vuln1 = JuggernautDeckFactory.vulnerableStrike(1);
        CardInstance vuln2 = JuggernautDeckFactory.vulnerableStrike(2);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(batterySelf, batteryMage, vuln1, vuln2));

        // 1) Shield Battery on self (null) -> +3 shield, net 0E (still 3E)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, batterySelf.id(), null);
        // 2) Shield Battery on MAGE -> immediate +3 shield on Mage, +1 pendingBonusEnergy (Jugg -> 2E)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, batteryMage.id(), CombatRole.MAGE);
        // 3) Vulnerable Strike #1 -> 4 dmg FIRST (not self-boosted), then VULNERABLE(1) (Jugg -> 1E)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, vuln1.id(), CombatRole.BOSS);
        // 4) Vulnerable Strike #2 -> boosted floor(4*1.25)=5 dmg, stacks VULNERABLE -> 2 (Jugg -> 0E)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, vuln2.id(), CombatRole.BOSS);

        assertEquals(3, jugg.getShield());
        assertEquals(3, mage.getShield());
        assertEquals(1, mage.getPendingBonusEnergy());
        assertEquals(421, boss.getHp());
        assertEquals(2, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());

        // End Juggernaut turn -> Mage starts same-cycle turn with 4 Energy (3 + 1) and 3 shield
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        assertEquals(TurnPhase.MAGE_TURN, state.getPhase());
        assertEquals(4, mage.getEnergy());
        assertEquals(3, mage.getShield());

        // Finish Turn 1 -> Turn 2 EFFECTS_PHASE decays VULNERABLE 2 -> 1
        engine.endTurn(state, CombatRole.MAGE);
        engine.resolveBossTurn(state);
        assertEquals(1, boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks());

        printLog("Scenario 3 Result: Turn=" + state.getTurnNumber() + " | BOSS=" + boss.getHp()
                + "/430(VULNERABLE=" + boss.getStatus(StatusType.VULNERABLE).orElseThrow().stacks()
                + ") | MAGE received 4E & 3Sh in Turn 1", state);
    }

    private void traceScenario4RiskyRetainingShatterAndConcussion() {
        System.out.println("\n--- SCENARIO 4: Batch 4 Payoffs (Risky Shield, Retaining Shield, Shield Shatter, Heavy Concussion) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);
        CombatState state = new CombatState("jugg-trace-payoffs", boss, List.of(jugg, mage, buffer));

        engine.startCombat(state);
        state.setPlannedBossTarget(CombatRole.JUGGERNAUT);
        engine.updateBossIntent(state);

        // 4a) Turn 1: Risky Shield (2E -> +15 sh, risky=true) + Retaining Shield (1E -> +4 sh, retain=true) = 19 sh
        CardInstance risky = JuggernautDeckFactory.riskyShield(1);
        CardInstance retaining = JuggernautDeckFactory.retainingShield(1);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(risky, retaining));

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, risky.id(), null);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, retaining.id(), null);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        // Boss hits for 12 -> 7 sh left -> Risky deals 7 True Dmg (70 -> 63 HP) -> Retaining carries 7 sh into Turn 2
        engine.resolveBossTurn(state);

        assertEquals(2, state.getTurnNumber());
        assertEquals(63, jugg.getHp());
        assertEquals(7, jugg.getShield());

        // 4b) Turn 2: Shield Shatter on 7 retained shield -> floor(7/4)=+1 Empower (or at 15 sh -> +3; at 0 sh -> min +1)
        // Add +5 shield first (7 + 5 = 12 shield -> floor(12/4) = +3 Empower), then shatter again at 0 shield -> min +1 (total +4)
        CardInstance defShield = JuggernautDeckFactory.defaultShield(1);
        CardInstance shatter12 = JuggernautDeckFactory.shieldShatter(1);
        CardInstance shatter0 = JuggernautDeckFactory.shieldShatter(2);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(defShield, shatter12, shatter0));

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, defShield.id(), null); // 7 + 5 = 12 sh
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shatter12.id(), null); // 12 sh -> +3 Empower
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shatter0.id(), null);  // 0 sh -> min +1 Empower (total +4)
        assertEquals(0, jugg.getShield());
        assertEquals(4, jugg.getStatus(StatusType.EMPOWER).orElseThrow().stacks());

        // 4c) Heavy Concussion HP-damage > 8 threshold check:
        // First with Boss shield 5 + total +10 Empower (4 existing + 6): 13 raw, 5 sh absorbed, 8 HP dmg -> NO Stun
        jugg.resetEnergyForTurn();
        boss.setShield(5);
        engine.applyEmpower(jugg, 6); // total +10 Empower
        CardInstance concussionNoStun = JuggernautDeckFactory.heavyConcussion(1);
        CardInstance concussionStun = JuggernautDeckFactory.heavyConcussion(2);
        jugg.getHand().addAll(List.of(concussionNoStun, concussionStun));

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, concussionNoStun.id(), CombatRole.BOSS);
        assertEquals(422, boss.getHp());
        assertFalse(boss.hasStatus(StatusType.STUN));

        // Second with Boss shield 5 + 11 Empower: 14 raw, 5 sh absorbed, 9 HP dmg (> 8) -> STUN!
        boss.setShield(5);
        engine.applyEmpower(jugg, 11);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, concussionStun.id(), CombatRole.BOSS);
        assertEquals(413, boss.getHp());
        assertTrue(boss.hasStatus(StatusType.STUN));
        assertEquals(BossIntentType.STUNNED, boss.getCurrentIntent().actionType());

        // Boss skips Turn 2 and clears Stun
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);
        assertFalse(boss.hasStatus(StatusType.STUN));
        assertEquals(63, jugg.getHp());

        printLog("Scenario 4 Result: Turn=" + state.getTurnNumber() + " | BOSS=" + boss.getHp()
                + "/430(Stun cleared) | JUGG=" + jugg.getHp() + "/70(Sh:" + jugg.getShield() + ")", state);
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
}
