package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BossIntentType;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.ElementalStance;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.MageDeckFactory;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end readable log trace verifying every implemented Mage card (all 28 cards / 16 types)
 * across Batches 1-4, including card-level stances, pending discard/lock prompts, and engine logs.
 */
class MageDeckTraceTest {

    @Test
    void traceAllMageCardsWithEngineLogs() {
        System.out.println("================================================================");
        System.out.println("=== MAGE FULL 28-CARD DECK VERIFICATION TRACE ===");
        System.out.println("================================================================");

        // 0. Print full 28-card Mage deck breakdown with cost and card-level stance
        List<CardInstance> fullDeck = MageDeckFactory.createDeck();
        assertEquals(28, fullDeck.size());
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (CardInstance card : fullDeck) {
            String costLabel = card.isUnplayable() ? "UN" : card.cost() + "E";
            String stanceLabel = card.hasStance() ? "stance=" + card.stance() : "non-elemental";
            counts.merge(card.name() + " (" + costLabel + ", " + stanceLabel + ")", 1, Integer::sum);
        }
        System.out.println("\n[DECK] MageDeckFactory.createDeck() -> " + fullDeck.size() + " cards:");
        counts.forEach((label, count) -> System.out.printf("  - %-48s x%d%n", label, count));

        traceScenario1TurnersCardStancesAndElectricity();
        traceScenario2StackBuildersAndCombustionAura();
        traceScenario3DiscardCoreAndTriggers();
        traceScenario4AdvancedTempoAndFinishers();

        System.out.println("\n================================================================");
        System.out.println("=== MAGE VERIFICATION TRACE COMPLETE ===");
        System.out.println("================================================================");
    }

    private void traceScenario1TurnersCardStancesAndElectricity() {
        System.out.println("\n--- SCENARIO 1: Batch 1 (Card-Level Turners + Persistent Stances + Electricity Proc) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        CombatState state = new CombatState("mage-trace-1", boss, List.of(jugg, mage, buffer));

        CardInstance freezeTurner = MageDeckFactory.freezeTurner(1);
        CardInstance electricTurner = MageDeckFactory.electricTurner(1);
        CardInstance burnTurner = MageDeckFactory.burnTurner(1);
        CardInstance spark = MageDeckFactory.sparkAndStack(1);
        CardInstance freeDiscard = MageDeckFactory.freeDiscard(1);
        mage.getHand().addAll(List.of(freezeTurner, electricTurner, burnTurner, spark, freeDiscard));

        // Spark starts in BURN; Free Discard has null stance
        assertEquals(ElementalStance.BURN, spark.stance());
        assertNull(freeDiscard.stance());

        // Freeze Turner switches elemental cards in hand -> FREEZE (0E), non-elemental stays null
        engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), null);
        assertEquals(ElementalStance.FREEZE, findCard(mage.getHand(), spark.id()).stance());
        assertNull(findCard(mage.getHand(), freeDiscard.id()).stance());

        // Electric Turner switches elemental cards in hand -> ELECTRIC (0E)
        engine.executePlayCard(state, CombatRole.MAGE, electricTurner.id(), null);
        assertEquals(ElementalStance.ELECTRIC, findCard(mage.getHand(), spark.id()).stance());

        // End turn + redraw proves ELECTRIC stance persists on the card across discard & reshuffle
        engine.endTurn(state, CombatRole.MAGE);
        engine.getDeckHandler().drawCards(mage, 5);
        assertEquals(ElementalStance.ELECTRIC, findCard(mage.getHand(), spark.id()).stance());
        System.out.println("  After discard + redraw, Spark & Stack kept stance="
                + findCard(mage.getHand(), spark.id()).stance());

        // Electricity on-hit proc: Boss has 5 ELECTRIC & 8 shield; Juggernaut hits for 6 ->
        // 6 absorbed by shield (2 left), then ELECTRIC deals 5 (2 shield + 3 HP -> 367 HP); stacks stay 5
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 5));
        boss.setShield(8);
        CardInstance strike = JuggernautDeckFactory.defaultStrike(1);
        jugg.getHand().add(strike);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike.id(), CombatRole.BOSS);
        assertEquals(0, boss.getShield());
        assertEquals(427, boss.getHp());
        assertEquals(5, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());

        // Burn DOT & Thorn do NOT trigger Electricity; EFFECTS_PHASE decays ELECTRIC 5 -> 4
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 3));
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        engine.resolveBossBasicAttack(state, CombatRole.JUGGERNAUT, 10); // Boss takes 4 Thorn only -> 363 HP
        assertEquals(423, boss.getHp());
        engine.resolveEffectsPhase(state); // Burn deals 3 (360 HP, Burn 3->2), Electric decays 5->4
        assertEquals(420, boss.getHp());
        assertEquals(4, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());

        printLog("Scenario 1 Result: BOSS=" + boss.getHp() + "/430(Sh:" + boss.getShield()
                + ", BURN=2, ELECTRIC=4) | Spark stance persisted as ELECTRIC", state);
    }

    private void traceScenario2StackBuildersAndCombustionAura() {
        System.out.println("\n--- SCENARIO 2: Batch 2 (Spark & Stack, Stack Draw, Combustion Aura + 4th Discard Recoil) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        CombatState state = new CombatState("mage-trace-2", boss, List.of(jugg, mage, buffer));

        // 2a. Spark & Stack (ELECTRIC stance) with 2 pre-existing ELECTRIC: 3 dmg -> triggers 2 ELECTRIC -> then +2 ELECTRIC (total 4)
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 2));
        CardInstance spark = MageDeckFactory.sparkAndStack(1).withStance(ElementalStance.ELECTRIC);
        CardInstance stackDraw = MageDeckFactory.stackDraw(1); // default BURN
        CardInstance drawnCard = MageDeckFactory.burnTurner(1);
        mage.getHand().addAll(List.of(spark, stackDraw));
        mage.getDrawPile().add(drawnCard);

        engine.executePlayCard(state, CombatRole.MAGE, spark.id(), CombatRole.BOSS);
        assertEquals(425, boss.getHp());
        assertEquals(4, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());

        // 2b. Stack Draw (BURN stance): +2 BURN, then self-draws 1 card
        engine.executePlayCard(state, CombatRole.MAGE, stackDraw.id(), null);
        assertEquals(2, boss.getStatus(StatusType.BURN).orElseThrow().stacks());
        assertTrue(mage.getHand().contains(drawnCard));

        // 2c. Combustion Aura in FREEZE stance: locks FREEZE for 1 turn, disables 2nd copy, +2 FREEZE/discard, 4th discard = 3 True Dmg
        mage.getHand().clear();
        mage.resetEnergyForTurn();
        mage.setShield(10); // proves recoil is True Damage bypassing shield
        CardInstance freezeTurner = MageDeckFactory.freezeTurner(1);
        CardInstance aura1 = MageDeckFactory.combustionAura(1);
        CardInstance aura2 = MageDeckFactory.combustionAura(2);
        CardInstance f1 = MageDeckFactory.sparkAndStack(2);
        CardInstance f2 = MageDeckFactory.stackDraw(2);
        CardInstance f3 = MageDeckFactory.freeDiscard(1);
        CardInstance f4 = MageDeckFactory.freeDiscard(2);
        mage.getHand().addAll(List.of(freezeTurner, aura1, aura2, f1, f2, f3, f4));

        engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, aura1.id(), null);
        assertEquals(ElementalStance.FREEZE, mage.getCombustionAuraStance());
        assertFalse(CombatEngine.isCardCurrentlyPlayable(mage, findCard(mage.getHand(), aura2.id())));

        // 4 explicit discards -> +8 FREEZE total, 4th discard deals 3 True Damage (45 -> 42 HP, 10 shield untouched)
        engine.discardCardFromHand(state, mage, f1.id());
        engine.discardCardFromHand(state, mage, f2.id());
        engine.discardCardFromHand(state, mage, f3.id());
        engine.discardCardFromHand(state, mage, f4.id());
        assertEquals(8, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertEquals(42, mage.getHp());
        assertEquals(10, mage.getShield());

        // End of turn fades Combustion Aura (2nd copy playable next turn), FREEZE stays on Boss
        engine.endTurn(state, CombatRole.MAGE);
        assertFalse(mage.hasStatus(StatusType.COMBUSTION_AURA));
        assertEquals(8, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());

        printLog("Scenario 2 Result: BOSS=" + boss.getHp() + "/430(BURN=2, FREEZE=8, ELECTRIC=4) | MAGE="
                + mage.getHp() + "/45(Sh:" + mage.getShield() + ", Aura faded)", state);
    }

    private void traceScenario3DiscardCoreAndTriggers() {
        System.out.println("\n--- SCENARIO 3: Batch 3 (Draw 2 Discard 1, Free Discard, Phoenix Ash, Hybrid Ward, Mana Tap, Heavy Cycle) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        CombatState state = new CombatState("mage-trace-3", boss, List.of(jugg, mage, buffer));

        // 3a. Draw 2, Discard 1 -> draws Phoenix Ash (ELECTRIC) + Hybrid Ward (FREEZE), player chooses Phoenix Ash
        CardInstance draw2Discard1 = MageDeckFactory.draw2Discard1(1);
        CardInstance ash = MageDeckFactory.phoenixAsh(1).withStance(ElementalStance.ELECTRIC);
        CardInstance ward = MageDeckFactory.hybridWard(1).withStance(ElementalStance.FREEZE);
        mage.getHand().add(draw2Discard1);
        mage.getDrawPile().addAll(List.of(ash, ward));

        engine.executePlayCard(state, CombatRole.MAGE, draw2Discard1.id(), null);
        assertTrue(state.hasPendingDiscardChoice());
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ash.id()));
        assertEquals(ash, mage.getDrawPile().get(0)); // Phoenix Ash back on TOP of drawPile with ELECTRIC stance!
        assertEquals(1, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());

        // 3b. Free Discard on Hybrid Ward (FREEZE) -> +4 self shield AND +2 FREEZE to Boss
        CardInstance freeDiscard = MageDeckFactory.freeDiscard(1);
        mage.getHand().add(freeDiscard);
        engine.executePlayCard(state, CombatRole.MAGE, freeDiscard.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ward.id()));
        assertEquals(4, mage.getShield());
        assertEquals(2, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());

        // 3c. Mana Tap (1E) discarding Heavy Cycle (2E) -> spends 1E, refunds +2E (net +1E: 2 -> 3E)
        CardInstance manaTap = MageDeckFactory.manaTap(1);
        CardInstance heavyCycle = MageDeckFactory.heavyCycle(1);
        mage.getHand().addAll(List.of(manaTap, heavyCycle));
        engine.executePlayCard(state, CombatRole.MAGE, manaTap.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(heavyCycle.id()));
        assertEquals(3, mage.getEnergy());

        // 3d. Heavy Cycle (2E) draws 4 (top card is Phoenix Ash!) -> player chooses 2 cards to discard
        mage.getHand().clear();
        mage.getHand().add(heavyCycle);
        mage.getDrawPile().addAll(List.of(
                MageDeckFactory.sparkAndStack(1),
                MageDeckFactory.stackDraw(1),
                MageDeckFactory.burnTurner(1)
        ));
        engine.executePlayCard(state, CombatRole.MAGE, heavyCycle.id(), null);
        assertEquals(2, state.getPendingDiscardChoice().requiredCount());
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ash.id(), "mage-burn-turner-1"));
        assertEquals(2, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());
        assertEquals(ash, mage.getDrawPile().get(0));

        printLog("Scenario 3 Result: BOSS(FREEZE=2, ELECTRIC=2) | MAGE(Sh:" + mage.getShield()
                + ", Energy=" + mage.getEnergy() + ", TopOfDraw=" + mage.getDrawPile().get(0).name()
                + "[" + mage.getDrawPile().get(0).stance() + "])", state);
    }

    private void traceScenario4AdvancedTempoAndFinishers() {
        System.out.println("\n--- SCENARIO 4: Batch 4 (Energy Multiplier, Lock Draw 4, Stack Explode x3, Discard Finisher) ---");
        CombatEngine engine = new CombatEngine(new DeckHandler(new Random(42L)), new BossAiPlanner(new Random(42L)));
        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");
        CombatState state = new CombatState("mage-trace-4", boss, List.of(jugg, mage, buffer));

        // 4a. Energy Multiplier: 5 unique player statuses (BURN, FREEZE, ELECTRIC, MARK, EMPOWER[on 2 heroes = 1!])
        // Boss STRENGTH & hero ENFEEBLE excluded -> round_half_up(5/2) = +3 Energy immediately (3 - 1 + 3 = 5E)
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 5));
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 5));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 7));
        boss.putStatus(StatusInstance.ofStacks(StatusType.STRENGTH, 4)); // excluded (Boss buff)
        engine.applyMark(state, buffer, boss, 1);
        engine.applyEmpower(mage, 3);
        engine.applyEmpower(jugg, 3); // duplicate EMPOWER still counts as 1 globally!
        jugg.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1)); // excluded (Boss debuff on hero)

        CardInstance energyMult = MageDeckFactory.energyMultiplier(1);
        mage.getHand().add(energyMult);
        assertEquals(5, engine.countPlayerCreatedStatuses(state));
        engine.executePlayCard(state, CombatRole.MAGE, energyMult.id(), null);
        assertEquals(5, mage.getEnergy());

        // 4b. Lock Draw 4: draws 4, player chooses Spark & Stack to lock (Phoenix Ash unchoosable),
        // then Free Discard discards the locked card (clearing LOCKED!)
        CardInstance lockDraw4 = MageDeckFactory.lockDraw4(1);
        CardInstance ash = MageDeckFactory.phoenixAsh(1);
        CardInstance spark = MageDeckFactory.sparkAndStack(1);
        CardInstance free1 = MageDeckFactory.freeDiscard(1);
        CardInstance free2 = MageDeckFactory.freeDiscard(2);
        mage.getHand().add(lockDraw4);
        mage.getDrawPile().addAll(List.of(ash, spark, free1, free2));

        engine.executePlayCard(state, CombatRole.MAGE, lockDraw4.id(), null);
        assertTrue(state.hasPendingLockChoice());
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingLock(state, CombatRole.MAGE, List.of(ash.id())));
        engine.resolvePendingLock(state, CombatRole.MAGE, List.of(spark.id()));
        assertTrue(findCard(mage.getHand(), spark.id()).isLocked());

        // Discard locked Spark & Stack + Phoenix Ash -> 2 explicit discards this turn!
        engine.executePlayCard(state, CombatRole.MAGE, free1.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(spark.id()));
        assertFalse(findCard(mage.getDiscardPile(), spark.id()).isLocked());
        engine.executePlayCard(state, CombatRole.MAGE, free2.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ash.id()));
        assertEquals(2, mage.getExplicitDiscardsThisTurn());

        // 4c. Stack Explode in BURN (6 BURN -> floor(9.0)=9 unique true dmg, ignores shield/Empower/Mark, NO Electric proc)
        boss.setShield(20);
        CardInstance explodeBurn = MageDeckFactory.stackExplode(1); // default BURN
        mage.getHand().add(explodeBurn);
        CombatStateResponse beforeExplodeDto = CombatDtoMapper.toResponse(state);
        System.out.println("  Stack Explode DTO (BURN): " + beforeExplodeDto.party().get(CombatRole.MAGE)
                .hand().stream().filter(c -> c.id().equals(explodeBurn.id())).findFirst().orElseThrow().effectSummary());
        engine.executePlayCard(state, CombatRole.MAGE, explodeBurn.id(), CombatRole.BOSS);
        assertEquals(421, boss.getHp()); // 430 - 9 = 421
        assertEquals(20, boss.getShield());
        assertFalse(boss.hasStatus(StatusType.BURN));
        assertTrue(mage.hasStatus(StatusType.EMPOWER)); // unconsumed!

        // 4d. Stack Explode in FREEZE (5 FREEZE -> STUNNED, resets FREEZE only)
        mage.setEnergy(6);
        CardInstance explodeFreeze = MageDeckFactory.stackExplode(1).withStance(ElementalStance.FREEZE);
        mage.getHand().add(explodeFreeze);
        engine.executePlayCard(state, CombatRole.MAGE, explodeFreeze.id(), CombatRole.BOSS);
        assertTrue(boss.hasStatus(StatusType.STUN));
        assertEquals(BossIntentType.STUNNED, boss.getCurrentIntent().actionType());
        assertFalse(boss.hasStatus(StatusType.FREEZE));

        // 4e. Stack Explode in ELECTRIC (7 ELECTRIC -> 7/3 = +2E & draw 2, resets ELECTRIC only)
        mage.getDrawPile().add(MageDeckFactory.stackDraw(1));
        CardInstance explodeElec = MageDeckFactory.stackExplode(1).withStance(ElementalStance.ELECTRIC);
        mage.getHand().add(explodeElec);
        engine.executePlayCard(state, CombatRole.MAGE, explodeElec.id(), CombatRole.BOSS);
        assertEquals(4, mage.getEnergy()); // 4 - 2 + 2 = 4
        assertFalse(boss.hasStatus(StatusType.ELECTRIC));

        // 4f. Discard Finisher (2E): 2 explicit discards this turn -> base = 5 + 2*2 = 9 normal dmg
        // With +3 Empower = 12 dmg absorbed by 20 Boss shield (8 shield left), consumes Empower & Mark!
        CardInstance finisher = MageDeckFactory.discardFinisher(1);
        mage.getHand().add(finisher);
        engine.executePlayCard(state, CombatRole.MAGE, finisher.id(), CombatRole.BOSS);
        assertEquals(8, boss.getShield());
        assertFalse(mage.hasStatus(StatusType.EMPOWER));

        printLog("Scenario 4 Result: BOSS=" + boss.getHp() + "/430(Sh:" + boss.getShield()
                + ", STUNNED) | MAGE(Energy=" + mage.getEnergy()
                + ", explicitDiscardsThisTurn=" + mage.getExplicitDiscardsThisTurn() + ")", state);
    }

    private CardInstance findCard(List<CardInstance> cards, String id) {
        return cards.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    private void printLog(String header, CombatState state) {
        System.out.println("  " + header);
        List<String> log = state.getCombatLog();
        for (int i = 0; i < log.size(); i++) {
            System.out.printf("    %02d. %s%n", i + 1, log.get(i));
        }
    }
}
