package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatLogTraceTest {

    @Test
    void printsReadableMultiTurnCombatTraceWithBonusTurnAndBossPhases() {
        CombatEngine engine = new CombatEngine(
                new DeckHandler(new Random(7L)),
                new BossAiPlanner(new Random(7L))
        );

        CombatantState jugg = CombatantState.createJuggernaut("jugg");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");

        fillDeck(jugg, "Strike", EffectSpec.DealDamage.normal(6), "Shield", new EffectSpec.GainShield(5));
        fillDeck(mage, "Arcane Bolt", EffectSpec.DealDamage.normal(6), "Ward", new EffectSpec.GainShield(4));
        fillDeck(buffer, "Classic Strike", EffectSpec.DealDamage.normal(6), "Field Medic", new EffectSpec.Heal(4));

        CombatState state = new CombatState("trace-demo", boss, List.of(jugg, mage, buffer));

        System.out.println("=== COMBAT TRACE START ===");
        engine.startCombat(state);
        printSnapshot("Turn 1 Start", state);

        // --- TURN 1 (BUFFER -> JUGGERNAUT -> MAGE -> BONUS_TURN -> BOSS) ---
        // Buffer: Empowers Buffer (+3), queues Buffer bonus turn
        engine.applyEmpower(buffer, 3);
        engine.queueBonusTurn(state, CombatRole.BUFFER);
        engine.endTurn(state, CombatRole.BUFFER);

        // Juggernaut: shields up + Taunt + Thorn, plays first Strike
        engine.applyShield(state, jugg, 10);
        jugg.getFlags().setTaunt(true);
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, jugg.getHand().get(0).id(), CombatRole.BOSS);
        engine.endTurn(state, CombatRole.JUGGERNAUT);

        // Mage: applies Burn (6) and Freeze (4), plays a card
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 6));
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 4));
        engine.executePlayCard(state, CombatRole.MAGE, mage.getHand().get(0).id(), CombatRole.BOSS);
        engine.endTurn(state, CombatRole.MAGE);

        // Bonus Turn (Buffer): Marks Boss (1 Mark -> 2x on Buffer's hit), burst hit with Empower + 1 Mark -> (20 + 3) * 2 = 46 dmg!
        assertEquals(TurnPhase.BONUS_TURN, state.getPhase());
        assertEquals(CombatRole.BUFFER, state.getActiveActorRole());
        engine.applyMark(state, buffer, boss, 1);
        engine.applyDamage(state, buffer, boss, 20, false);
        engine.endTurn(state, CombatRole.BUFFER);

        // Boss Turn 1: hits Taunting Juggernaut (12 dmg -> 10 shield + 2 HP, takes 4 Thorn)
        assertEquals(TurnPhase.BOSS_TURN, state.getPhase());
        engine.resolveBossTurn(state);
        printSnapshot("After Turn 1 Boss + Turn 2 EFFECTS_PHASE", state);

        // --- TURN 2 (Push Boss below 300 HP mid-round; this round's locked action still executes) ---
        engine.applyDamage(state, jugg, boss, 120, false);
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state); // Executes the action locked at the start of Turn 2
        assertEquals(1, boss.getBossPhase());
        assertEquals("Phase 2 Transition: Shockwave AoE & Shield", boss.getCurrentIntent().description());
        printSnapshot("After Turn 2 Boss (Phase 2 Transition locked for Turn 3)", state);

        // --- TURN 3 (Boss executes locked Phase 2 transition: AoE 8 + 20 shield) ---
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state); // Phase 2 transition: Shockwave AoE (8) + Shield (20)
        assertEquals(2, boss.getBossPhase());
        printSnapshot("After Turn 3 Boss (Phase 2 Transition)", state);

        // --- TURN 4 (Push Boss below 150 HP + Stun Boss -> Phase 3 deferred) ---
        engine.applyDamage(state, jugg, boss, 160, false); // breaks remaining shield + HP
        boss.putStatus(StatusInstance.ofStacks(StatusType.STUN, 1));
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state); // Stunned! Phase 3 waits
        assertEquals(2, boss.getBossPhase());
        printSnapshot("After Turn 4 Boss (Stunned, Phase 3 Deferred)", state);

        // --- TURN 5 (Boss enters Phase 3 + Soft Enrage, then party finishes Boss) ---
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state); // Phase 3 transition: Cataclysmic Surge AoE (10+2) + Shield (15) + Soft Enrage
        assertEquals(3, boss.getBossPhase());
        assertTrue(boss.getFlags().isSoftEnrageActive());
        printSnapshot("After Turn 5 Boss (Phase 3 + Soft Enrage)", state);

        // --- TURN 6 (Finishing blow) ---
        engine.applyDamage(state, jugg, boss, 200, false);
        assertEquals(TurnPhase.VICTORY, state.getPhase());
        assertNull(boss.getCurrentIntent());
        printSnapshot("Combat End", state);

        System.out.println("\n=== FULL COMBAT LOG ===");
        for (int i = 0; i < state.getCombatLog().size(); i++) {
            System.out.printf("%02d. %s%n", i + 1, state.getCombatLog().get(i));
        }
        System.out.println("=== COMBAT TRACE END ===");
    }

    private void fillDeck(CombatantState hero, String nameA, EffectSpec specA, String nameB, EffectSpec specB) {
        for (int i = 1; i <= 6; i++) {
            hero.getDrawPile().add(new CardInstance(
                    hero.getRole() + "-a" + i, nameA, hero.getRole(), 1, Set.of(), specA, null
            ));
            hero.getDrawPile().add(new CardInstance(
                    hero.getRole() + "-b" + i, nameB, hero.getRole(), 1, Set.of(), specB, null
            ));
        }
    }

    private void printSnapshot(String label, CombatState state) {
        CombatantState boss = state.getBoss();
        CombatantState jugg = state.getHero(CombatRole.JUGGERNAUT);
        CombatantState mage = state.getHero(CombatRole.MAGE);
        CombatantState buffer = state.getHero(CombatRole.BUFFER);
        System.out.printf(
                "[%s] Turn=%d Phase=%s | BOSS HP=%d/%d Sh=%d P%d Intent=%s | JUGG=%d/%d(Sh:%d) MAGE=%d/%d(Sh:%d) BUF=%d/%d(Sh:%d)%n",
                label,
                state.getTurnNumber(),
                state.getPhase(),
                boss.getHp(), boss.getMaxHp(), boss.getShield(), boss.getBossPhase(),
                boss.getCurrentIntent() != null ? boss.getCurrentIntent().description() : "none",
                jugg.getHp(), jugg.getMaxHp(), jugg.getShield(),
                mage.getHp(), mage.getMaxHp(), mage.getShield(),
                buffer.getHp(), buffer.getMaxHp(), buffer.getShield()
        );
    }
}
