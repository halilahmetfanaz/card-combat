package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CardTag;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.ElementalStance;
import com.fanaz.tactical_combat.domain.MageDeckFactory;
import com.fanaz.tactical_combat.domain.PendingDiscardChoice;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import com.fanaz.tactical_combat.web.dto.CardDto;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class MageDiscardCoreAndTriggersTest {

    private CombatEngine engine;
    private CombatState state;
    private CombatantState jugg;
    private CombatantState mage;
    private CombatantState buffer;
    private CombatantState boss;

    @BeforeEach
    void setUp() {
        engine = new CombatEngine(new DeckHandler(new Random(42L)));
        jugg = CombatantState.createJuggernaut("jugg");
        mage = CombatantState.createMage("mage");
        buffer = CombatantState.createBuffer("buffer");
        boss = CombatantState.createBoss("boss");
        state = new CombatState("mage-batch-3", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void mageDeckFactoryContainsExactBatchThreeCards() {
        List<CardInstance> deck = MageDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        assertEquals(3, deck.stream().filter(c -> MageDeckFactory.DRAW_2_DISCARD_1_NAME.equals(c.name())).count());
        assertEquals(2, deck.stream().filter(c -> MageDeckFactory.FREE_DISCARD_NAME.equals(c.name())).count());
        assertEquals(2, deck.stream().filter(c -> MageDeckFactory.PHOENIX_ASH_NAME.equals(c.name())).count());
        assertEquals(2, deck.stream().filter(c -> MageDeckFactory.HYBRID_WARD_NAME.equals(c.name())).count());
        assertEquals(2, deck.stream().filter(c -> MageDeckFactory.MANA_TAP_NAME.equals(c.name())).count());
        assertEquals(1, deck.stream().filter(c -> MageDeckFactory.HEAVY_CYCLE_NAME.equals(c.name())).count());

        CardInstance phoenixAsh = MageDeckFactory.phoenixAsh(1);
        assertEquals(-1, phoenixAsh.cost());
        assertFalse(phoenixAsh.isPlayable());
        assertTrue(phoenixAsh.isUnplayable());
        assertTrue(phoenixAsh.hasTag(CardTag.DISCARD_TRIGGER));

        CardInstance hybridWard = MageDeckFactory.hybridWard(1);
        assertEquals(1, hybridWard.cost());
        assertTrue(hybridWard.isPlayable());
        assertTrue(hybridWard.hasTag(CardTag.DISCARD_TRIGGER));

        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.draw2Discard1(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.freeDiscard(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.phoenixAsh(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.hybridWard(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.manaTap(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.heavyCycle(0));
    }

    @Test
    void draw2Discard1DrawsFirstThenPromptsPlayerAndBlocksOtherActionsUntilResolved() {
        CardInstance draw2Discard1 = MageDeckFactory.draw2Discard1(1);
        CardInstance drawn1 = MageDeckFactory.sparkAndStack(1);
        CardInstance drawn2 = MageDeckFactory.freezeTurner(1);
        mage.getHand().add(draw2Discard1);
        mage.getDrawPile().addAll(List.of(drawn1, drawn2));

        engine.executePlayCard(state, CombatRole.MAGE, draw2Discard1.id(), null);

        // Drew 2 cards first, played card moved to discardPile, pending discard asks for 1
        assertEquals(2, mage.getEnergy());
        assertEquals(List.of(drawn1, drawn2), mage.getHand());
        assertTrue(mage.getDiscardPile().contains(draw2Discard1));
        assertTrue(state.hasPendingDiscardChoice());
        PendingDiscardChoice pending = state.getPendingDiscardChoice();
        assertEquals(CombatRole.MAGE, pending.actorRole());
        assertEquals(1, pending.requiredCount());
        assertEquals("Choose 1 card to discard", pending.prompt());

        // Cannot play another card or end turn while pending discard is unresolved
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, drawn2.id(), null));
        assertThrows(IllegalStateException.class,
                () -> engine.endTurn(state, CombatRole.MAGE));

        // Bad discard submissions fail without clearing pending choice
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(drawn1.id(), drawn2.id())));
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of("not-in-hand")));
        assertThrows(IllegalStateException.class,
                () -> engine.resolvePendingDiscard(state, CombatRole.JUGGERNAUT, List.of(drawn1.id())));
        assertTrue(state.hasPendingDiscardChoice());

        // Player chooses one of the newly drawn cards to discard
        List<CardInstance> discarded = engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(drawn1.id()));
        assertEquals(List.of(drawn1), discarded);
        assertFalse(state.hasPendingDiscardChoice());
        assertEquals(List.of(drawn2), mage.getHand());
        assertTrue(mage.getDiscardPile().contains(drawn1));

        // Now Mage can play remaining cards and end turn normally
        engine.executePlayCard(state, CombatRole.MAGE, drawn2.id(), null);
        assertTrue(mage.getHand().isEmpty());
    }

    @Test
    void freeDiscardWorksAtZeroCostAndIsStillPlayableWithEmptyHand() {
        CardInstance free1 = MageDeckFactory.freeDiscard(1);
        CardInstance free2 = MageDeckFactory.freeDiscard(2);
        CardInstance fodder = MageDeckFactory.sparkAndStack(1);
        mage.getHand().addAll(List.of(free1, fodder));

        // Playable with a card to discard
        engine.executePlayCard(state, CombatRole.MAGE, free1.id(), CombatRole.MAGE);
        assertEquals(3, mage.getEnergy());
        assertTrue(state.hasPendingDiscardChoice());
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(fodder.id()));
        assertTrue(mage.getHand().isEmpty());
        assertFalse(state.hasPendingDiscardChoice());

        // Still playable even with 0 other cards in hand (no pending discard created)
        mage.getHand().add(free2);
        engine.executePlayCard(state, CombatRole.MAGE, free2.id(), null);
        assertEquals(3, mage.getEnergy());
        assertFalse(state.hasPendingDiscardChoice());
        assertTrue(mage.getDiscardPile().contains(free2));
    }

    @Test
    void phoenixAshIsUnplayableReturnsToTopOfDrawPileAndAppliesActiveStackOnExplicitDiscardOnly() {
        CardInstance ash = MageDeckFactory.phoenixAsh(1);
        CardInstance freeDiscard = MageDeckFactory.freeDiscard(1);
        CardInstance existingTop = MageDeckFactory.sparkAndStack(1);
        mage.getHand().addAll(List.of(ash, freeDiscard));
        mage.getDrawPile().add(existingTop);

        // Cannot be played directly
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, ash.id(), null));

        // Switch Phoenix Ash in hand to ELECTRIC stance via Electric Turner, then discard via Free Discard
        CardInstance electricTurner = MageDeckFactory.electricTurner(1);
        mage.getHand().add(electricTurner);
        engine.executePlayCard(state, CombatRole.MAGE, electricTurner.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, freeDiscard.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ash.id()));

        // Phoenix Ash goes to TOP of drawPile (index 0) keeping ELECTRIC stance, NOT discardPile, and applies +1 ELECTRIC
        assertFalse(mage.getDiscardPile().stream().anyMatch(c -> c.id().equals(ash.id())));
        assertEquals(ash.id(), mage.getDrawPile().get(0).id());
        assertEquals(ElementalStance.ELECTRIC, mage.getDrawPile().get(0).stance());
        assertEquals(existingTop, mage.getDrawPile().get(1));
        assertEquals(1, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());

        // Very next draw draws Phoenix Ash from top of drawPile with ELECTRIC stance preserved
        DeckHandler.DrawResult nextDraw = engine.getDeckHandler().drawCards(mage, 1);
        assertEquals(1, nextDraw.drawnToHand().size());
        assertEquals(ash.id(), nextDraw.drawnToHand().get(0).id());
        assertEquals(ElementalStance.ELECTRIC, nextDraw.drawnToHand().get(0).stance());

        // End-of-turn discard does NOT fire Phoenix Ash onDiscard hook
        engine.endTurn(state, CombatRole.MAGE);
        assertTrue(mage.getDiscardPile().stream().anyMatch(c -> c.id().equals(ash.id())));
        assertEquals(1, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());
    }

    @Test
    void hybridWardGivesShieldWhenPlayedAndShieldPlusTwoActiveStacksWhenExplicitlyDiscarded() {
        CardInstance ward1 = MageDeckFactory.hybridWard(1);
        CardInstance ward2 = MageDeckFactory.hybridWard(2);
        CardInstance freeDiscard = MageDeckFactory.freeDiscard(1);
        mage.getHand().addAll(List.of(ward1, ward2, freeDiscard));

        // Played normally (1E): +4 self shield ONLY, 0 stacks to Boss
        engine.executePlayCard(state, CombatRole.MAGE, ward1.id(), null);
        assertEquals(4, mage.getShield());
        assertEquals(2, mage.getEnergy());
        assertFalse(boss.hasStatus(StatusType.BURN));

        // Switch Hybrid Ward #2 in hand to FREEZE via Freeze Turner, then discard -> +4 shield (4 -> 8) & +2 FREEZE
        CardInstance freezeTurner = MageDeckFactory.freezeTurner(1);
        mage.getHand().add(freezeTurner);
        engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, freeDiscard.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ward2.id()));
        assertEquals(8, mage.getShield());
        assertEquals(2, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertTrue(mage.getDiscardPile().stream().anyMatch(c -> c.id().equals(ward2.id()) && c.stance() == ElementalStance.FREEZE));

        // End-of-turn discard does NOT fire Hybrid Ward hook
        mage.getHand().add(ward1);
        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(8, mage.getShield());
        assertEquals(2, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
    }

    @Test
    void manaTapRefundsDiscardedCardCostAndGrantsZeroWhenHandEmptyOrUnplayableDiscarded() {
        // 1. Discard Heavy Cycle (cost 2) -> spends 1E (3 -> 2), gains +2E (2 -> 4)
        CardInstance tap1 = MageDeckFactory.manaTap(1);
        CardInstance heavyCycle = MageDeckFactory.heavyCycle(1);
        mage.getHand().addAll(List.of(tap1, heavyCycle));

        engine.executePlayCard(state, CombatRole.MAGE, tap1.id(), null);
        assertEquals(2, mage.getEnergy());
        assertTrue(state.hasPendingDiscardChoice());
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(heavyCycle.id()));
        assertEquals(4, mage.getEnergy());

        // 2. Discard Spark & Stack (cost 1) -> spends 1E (4 -> 3), gains +1E (3 -> 4)
        CardInstance tap2 = MageDeckFactory.manaTap(2);
        CardInstance spark = MageDeckFactory.sparkAndStack(1);
        mage.getHand().addAll(List.of(tap2, spark));
        engine.executePlayCard(state, CombatRole.MAGE, tap2.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(spark.id()));
        assertEquals(4, mage.getEnergy());

        // 3. Discard Burn Turner (cost 0) -> spends 1E (4 -> 3), gains +0E (stays 3)
        CardInstance turner = MageDeckFactory.burnTurner(1);
        mage.getHand().addAll(List.of(tap1, turner));
        engine.executePlayCard(state, CombatRole.MAGE, tap1.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(turner.id()));
        assertEquals(3, mage.getEnergy());

        // 4. Discard Phoenix Ash (UNPLAYABLE, cost -1) -> spends 1E (3 -> 2), gains +0E (stays 2), Ash triggers!
        CardInstance ash = MageDeckFactory.phoenixAsh(1);
        mage.getHand().addAll(List.of(tap2, ash));
        engine.executePlayCard(state, CombatRole.MAGE, tap2.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ash.id()));
        assertEquals(2, mage.getEnergy());
        assertEquals(1, boss.getStatus(StatusType.BURN).orElseThrow().stacks());
        assertEquals(ash, mage.getDrawPile().get(0));

        // 5. Play Mana Tap with 0 other cards in hand -> playable, spends 1E (2 -> 1), NO refund, NO pending discard
        mage.getHand().add(tap1);
        engine.executePlayCard(state, CombatRole.MAGE, tap1.id(), null);
        assertEquals(1, mage.getEnergy());
        assertFalse(state.hasPendingDiscardChoice());
    }

    @Test
    void heavyCycleDrawsFourThenPromptsPlayerToDiscardTwoDistinctCards() {
        CardInstance heavyCycle = MageDeckFactory.heavyCycle(1);
        CardInstance ash = MageDeckFactory.phoenixAsh(1);
        CardInstance ward = MageDeckFactory.hybridWard(1);
        CardInstance spark = MageDeckFactory.sparkAndStack(1);
        CardInstance turner = MageDeckFactory.burnTurner(1);
        mage.getHand().add(heavyCycle);
        mage.getDrawPile().addAll(List.of(ash, ward, spark, turner));

        engine.executePlayCard(state, CombatRole.MAGE, heavyCycle.id(), null);
        assertEquals(1, mage.getEnergy());
        assertEquals(4, mage.getHand().size());
        assertTrue(state.hasPendingDiscardChoice());
        assertEquals(2, state.getPendingDiscardChoice().requiredCount());
        assertEquals("Choose 2 cards to discard", state.getPendingDiscardChoice().prompt());

        // Rejects duplicate card IDs
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ash.id(), ash.id())));
        assertTrue(state.hasPendingDiscardChoice());

        // Resolve discarding Phoenix Ash + Hybrid Ward
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ash.id(), ward.id()));
        assertFalse(state.hasPendingDiscardChoice());
        assertEquals(List.of(spark, turner), mage.getHand());
        assertEquals(ash, mage.getDrawPile().get(0));
        assertEquals(4, mage.getShield());
        // Phoenix Ash (+1 BURN) + Hybrid Ward (+2 BURN) = 3 BURN
        assertEquals(3, boss.getStatus(StatusType.BURN).orElseThrow().stacks());
    }

    @Test
    void onDiscardFiresBeforeCombustionAuraIncludingOverheatTrueDamage() {
        CardInstance aura = MageDeckFactory.combustionAura(1);
        CardInstance d1 = MageDeckFactory.sparkAndStack(1);
        CardInstance d2 = MageDeckFactory.sparkAndStack(2);
        CardInstance d3 = MageDeckFactory.stackDraw(1);
        CardInstance ward = MageDeckFactory.hybridWard(1);
        CardInstance ash = MageDeckFactory.phoenixAsh(1);
        mage.getHand().addAll(List.of(aura, d1, d2, d3, ward, ash));

        engine.executePlayCard(state, CombatRole.MAGE, aura.id(), null);
        engine.discardCardFromHand(state, mage, d1.id()); // discard #1 -> +2 BURN (total 2)
        engine.discardCardFromHand(state, mage, d2.id()); // discard #2 -> +2 BURN (total 4)
        engine.discardCardFromHand(state, mage, d3.id()); // discard #3 -> +2 BURN (total 6)
        assertEquals(45, mage.getHp());

        // Discard #4 = Hybrid Ward:
        // 1) Hybrid Ward onDiscard fires FIRST: +4 shield, +2 BURN (6 -> 8)
        // 2) Combustion Aura fires SECOND: +2 BURN (8 -> 10), deals 3 TRUE damage (bypasses 4 shield!)
        engine.discardCardFromHand(state, mage, ward.id());
        assertEquals(4, mage.getShield());
        assertEquals(42, mage.getHp());
        assertEquals(10, boss.getStatus(StatusType.BURN).orElseThrow().stacks());

        // Discard #5 = Phoenix Ash with Mage at exact lethal (4 HP, recoil = 5 - 1 = 4):
        // 1) Phoenix Ash onDiscard fires FIRST: returns to top of drawPile & +1 BURN (10 -> 11)
        // 2) Combustion Aura fires SECOND: +2 BURN (11 -> 13) & deals 4 true damage killing Mage
        jugg.setHp(0);
        buffer.setHp(0);
        mage.setHp(4);
        engine.discardCardFromHand(state, mage, ash.id());

        assertEquals(ash, mage.getDrawPile().get(0));
        assertEquals(13, boss.getStatus(StatusType.BURN).orElseThrow().stacks());
        assertEquals(0, mage.getHp());
        assertEquals(TurnPhase.DEFEAT, state.getPhase());

        // Verify log order confirms Phoenix Ash returned to top BEFORE Combustion Aura overheat
        List<String> logs = state.getCombatLog();
        int ashIdx = -1;
        int auraOverheatIdx = -1;
        for (int i = 0; i < logs.size(); i++) {
            if (logs.get(i).contains("returned Phoenix Ash to top of draw pile")) {
                ashIdx = i;
            }
            if (logs.get(i).contains("Combustion Aura overheat on discard #5")) {
                auraOverheatIdx = i;
            }
        }
        assertTrue(ashIdx >= 0 && auraOverheatIdx > ashIdx, "onDiscard must resolve before Combustion Aura");
    }

    @Test
    void allPlayableBatchThreeCardsAreSelfOnlyAndDtoMapperSummarizesThemCleanly() {
        List<CardInstance> selfCards = List.of(
                MageDeckFactory.draw2Discard1(1),
                MageDeckFactory.freeDiscard(1),
                MageDeckFactory.hybridWard(1),
                MageDeckFactory.manaTap(1),
                MageDeckFactory.heavyCycle(1)
        );
        mage.getHand().addAll(selfCards);

        for (CardInstance card : selfCards) {
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.MAGE, card.id(), CombatRole.BOSS));
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.MAGE, card.id(), CombatRole.JUGGERNAUT));
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.MAGE, card.id(), CombatRole.BUFFER));
        }
        assertEquals(3, mage.getEnergy());

        mage.getHand().add(MageDeckFactory.phoenixAsh(1));
        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        assertNull(response.pendingDiscard());
        List<CardDto> dtos = response.party().get(CombatRole.MAGE).hand();

        assertEquals("Draw 2 cards; Discard 1 card", dtos.get(0).effectSummary());
        assertEquals("Discard 1 card", dtos.get(1).effectSummary());
        assertEquals("Gain 4 shield; On discard: Gain 4 shield; Apply 2 BURN stacks", dtos.get(2).effectSummary());
        assertEquals("Discard 1 card and gain Energy equal to its cost", dtos.get(3).effectSummary());
        assertEquals("Draw 4 cards; Discard 2 cards", dtos.get(4).effectSummary());
        assertEquals("Unplayable; On discard: Return to top of draw pile; Apply 1 BURN stack", dtos.get(5).effectSummary());
        assertFalse(dtos.get(5).playable());
    }
}
