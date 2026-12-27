package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CardTag;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.ElementalStance;
import com.fanaz.tactical_combat.domain.MageDeckFactory;
import com.fanaz.tactical_combat.domain.MarkState;
import com.fanaz.tactical_combat.domain.PendingLockChoice;
import com.fanaz.tactical_combat.domain.StatusInstance;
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

class MageAdvancedTempoAndFinishersTest {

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
        state = new CombatState("mage-batch-4", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void mageDeckFactoryContainsComplete28CardDeckAndExactBatchFourCards() {
        List<CardInstance> deck = MageDeckFactory.createDeck();
        assertEquals(28, deck.size());

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(28, uniqueIds.size());

        assertEquals(1, deck.stream().filter(c -> MageDeckFactory.ENERGY_MULTIPLIER_NAME.equals(c.name())).count());
        assertEquals(1, deck.stream().filter(c -> MageDeckFactory.LOCK_DRAW_4_NAME.equals(c.name())).count());
        assertEquals(1, deck.stream().filter(c -> MageDeckFactory.STACK_EXPLODE_NAME.equals(c.name())).count());
        assertEquals(1, deck.stream().filter(c -> MageDeckFactory.DISCARD_FINISHER_NAME.equals(c.name())).count());

        assertEquals(ElementalStance.BURN, MageDeckFactory.stackExplode(1).stance());
        assertNull(MageDeckFactory.energyMultiplier(1).stance());
        assertNull(MageDeckFactory.lockDraw4(1).stance());
        assertNull(MageDeckFactory.discardFinisher(1).stance());

        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.energyMultiplier(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.lockDraw4(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.stackExplode(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.discardFinisher(0));
    }

    @Test
    void energyMultiplierCountsDistinctPlayerCreatedStatusesHalfUpUncappedAndExcludesBossEffects() {
        // Verify half-up rounding helper directly
        assertEquals(0, CombatEngine.roundHalfUpDiv2(0));
        assertEquals(1, CombatEngine.roundHalfUpDiv2(1)); // 0.5 -> 1
        assertEquals(1, CombatEngine.roundHalfUpDiv2(2)); // 1.0 -> 1
        assertEquals(2, CombatEngine.roundHalfUpDiv2(3)); // 1.5 -> 2
        assertEquals(2, CombatEngine.roundHalfUpDiv2(4)); // 2.0 -> 2
        assertEquals(3, CombatEngine.roundHalfUpDiv2(5)); // 2.5 -> 3
        assertEquals(4, CombatEngine.roundHalfUpDiv2(7)); // 3.5 -> 4
        assertEquals(5, CombatEngine.roundHalfUpDiv2(9)); // 4.5 -> 5 (uncapped)

        // Boss-created effects must NOT be counted: Boss STRENGTH (Soft Enrage) & Enfeeble on heroes
        boss.putStatus(StatusInstance.ofStacks(StatusType.STRENGTH, 6));
        jugg.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 2));
        mage.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1));
        assertEquals(0, engine.countPlayerCreatedStatuses(state));

        // Add 9 distinct player-created statuses/flags (stack sizes > 1 still count as 1 distinct status each):
        // On Boss (5): BURN(8), FREEZE(4), MARK(2), VULNERABLE(3), MISS_CHANCE(1)
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 8));
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 4));
        engine.applyMark(state, buffer, boss, 2);
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 3));
        boss.putStatus(StatusInstance.ofStacks(StatusType.MISS_CHANCE, 1));
        // On living heroes (4 unique): Juggernaut THORN(4) + TAUNT + RISKY_SHIELD, Mage EMPOWER(3)
        // Duplicate EMPOWER on Juggernaut and Buffer must STILL count as 1 globally!
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 4));
        jugg.getFlags().setTaunt(true);
        jugg.getFlags().setRiskyShield(true);
        engine.applyEmpower(mage, 3);
        engine.applyEmpower(jugg, 5);
        engine.applyEmpower(buffer, 2);
        assertEquals(9, engine.countPlayerCreatedStatuses(state));

        // Play Energy Multiplier (1E, self-only): spends 1E (3 -> 2), gains round_half_up(9 / 2) = +5E -> 7E (uncapped!)
        CardInstance em = MageDeckFactory.energyMultiplier(1);
        mage.getHand().add(em);
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, em.id(), CombatRole.BOSS));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, em.id(), CombatRole.JUGGERNAUT));

        engine.executePlayCard(state, CombatRole.MAGE, em.id(), null);
        assertEquals(7, mage.getEnergy());
        assertTrue(mage.getDiscardPile().contains(em));
        assertTrue(mage.getExhaustPile().isEmpty());
    }

    @Test
    void lockDraw4DrawsFourPromptsForAnyPlayableCardAvoidsUnplayableAndUnlocksOnDiscardOrEndTurn() {
        CardInstance lockDraw4 = MageDeckFactory.lockDraw4(1);
        CardInstance preExistingInHand = MageDeckFactory.sparkAndStack(1);
        CardInstance ash = MageDeckFactory.phoenixAsh(1);
        CardInstance ward = MageDeckFactory.hybridWard(1);
        CardInstance freeDiscard = MageDeckFactory.freeDiscard(1);
        CardInstance turner = MageDeckFactory.burnTurner(1);

        mage.getHand().addAll(List.of(lockDraw4, preExistingInHand));
        mage.getDrawPile().addAll(List.of(ash, ward, freeDiscard, turner));

        // Self-only validation
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, lockDraw4.id(), CombatRole.BOSS));

        // Play Lock Draw 4 (1E) -> draws 4 cards, sets pending lock choice (requiredCount = 1)
        engine.executePlayCard(state, CombatRole.MAGE, lockDraw4.id(), null);
        assertEquals(2, mage.getEnergy());
        assertEquals(5, mage.getHand().size());
        assertTrue(state.hasPendingLockChoice());
        PendingLockChoice pending = state.getPendingLockChoice();
        assertEquals(CombatRole.MAGE, pending.actorRole());
        assertEquals(1, pending.requiredCount());
        assertEquals("Choose 1 card to lock", pending.prompt());

        // Blocks play-card and end-turn until resolved
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, turner.id(), null));
        assertThrows(IllegalStateException.class,
                () -> engine.endTurn(state, CombatRole.MAGE));

        // Rejects already-UNPLAYABLE Phoenix Ash, wrong count, unknown ID
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingLock(state, CombatRole.MAGE, List.of(ash.id())));
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingLock(state, CombatRole.MAGE, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingLock(state, CombatRole.MAGE, List.of("missing-id")));
        assertTrue(state.hasPendingLockChoice());

        // Player can lock a card that was ALREADY in hand before Lock Draw 4 (or any playable card in hand)
        List<CardInstance> locked = engine.resolvePendingLock(state, CombatRole.MAGE, List.of(ward.id()));
        assertEquals(1, locked.size());
        assertTrue(locked.get(0).isLocked());
        assertFalse(locked.get(0).isPlayable());
        assertFalse(state.hasPendingLockChoice());

        // Locked card cannot be played (409) and shows playable=false in DTO
        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, ward.id(), null));
        CombatStateResponse dto = CombatDtoMapper.toResponse(state);
        CardDto wardDto = dto.party().get(CombatRole.MAGE).hand().stream()
                .filter(c -> c.id().equals(ward.id()))
                .findFirst().orElseThrow();
        assertFalse(wardDto.playable());
        assertTrue(wardDto.tags().contains(CardTag.LOCKED));

        // Locked card CAN still be explicitly discarded, triggers Hybrid Ward onDiscard, and strips LOCKED tag!
        engine.executePlayCard(state, CombatRole.MAGE, freeDiscard.id(), null);
        engine.resolvePendingDiscard(state, CombatRole.MAGE, List.of(ward.id()));
        assertEquals(4, mage.getShield());
        assertEquals(2, boss.getStatus(StatusType.BURN).orElseThrow().stacks());
        CardInstance wardInDiscard = mage.getDiscardPile().stream()
                .filter(c -> c.id().equals(ward.id()))
                .findFirst().orElseThrow();
        assertFalse(wardInDiscard.isLocked(), "LOCKED must clear when discarded");
        assertTrue(wardInDiscard.isPlayable());
    }

    @Test
    void lockDraw4SkipsPromptWhenOnlyUnplayableCardsExistAndEndTurnClearsLocks() {
        // Case 1: Only Phoenix Ash + 2nd Combustion Aura (while Combustion Aura is active) in hand ->
        // both are unplayable, so Lock Draw 4 must NOT create a pending lock choice!
        CardInstance aura1 = MageDeckFactory.combustionAura(1);
        CardInstance aura2 = MageDeckFactory.combustionAura(2);
        CardInstance lockDraw4 = MageDeckFactory.lockDraw4(1);
        CardInstance ash = MageDeckFactory.phoenixAsh(1);
        mage.getHand().addAll(List.of(aura1, lockDraw4));
        mage.getDrawPile().addAll(List.of(ash, aura2));

        engine.executePlayCard(state, CombatRole.MAGE, aura1.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, lockDraw4.id(), null);
        assertFalse(state.hasPendingLockChoice());
        assertEquals(List.of(ash, aura2, aura1), mage.getHand());

        // Also if another playable card IS present, attempting to lock the 2nd Combustion Aura is rejected
        CardInstance spark = MageDeckFactory.sparkAndStack(1);
        mage.getHand().clear();
        mage.getHand().addAll(List.of(lockDraw4, aura2, spark));
        mage.resetEnergyForTurn();
        engine.executePlayCard(state, CombatRole.MAGE, lockDraw4.id(), null);
        assertTrue(state.hasPendingLockChoice());
        assertThrows(IllegalArgumentException.class,
                () -> engine.resolvePendingLock(state, CombatRole.MAGE, List.of(aura2.id())));
        engine.resolvePendingLock(state, CombatRole.MAGE, List.of(spark.id()));
        assertFalse(state.hasPendingLockChoice());

        // Case 2: Card locked in hand unlocks automatically at end of Mage's turn
        engine.endTurn(state, CombatRole.MAGE);
        CardInstance sparkInDiscard = mage.getDiscardPile().stream()
                .filter(c -> c.id().equals(spark.id()))
                .findFirst().orElseThrow();
        assertFalse(sparkInDiscard.isLocked(), "LOCKED must clear at end of Mage's turn");
        assertTrue(sparkInDiscard.isPlayable());
    }

    @Test
    void stackExplodeBurnDealsFloor1_5xUniqueTrueDamageWithoutModifiersOrElectricProcAndResetsOnlyBurn() {
        boss.setShield(30);
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 5));     // floor(5 * 1.5) = 7
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 6));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 4));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 2));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ARMOR_PIERCED, 1));
        engine.applyMark(state, buffer, boss, 1);
        engine.applyEmpower(mage, 5);

        CardInstance explode = MageDeckFactory.stackExplode(1); // default BURN stance
        mage.getHand().add(explode);

        // Must target null or BOSS only
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, explode.id(), CombatRole.MAGE));

        engine.executePlayCard(state, CombatRole.MAGE, explode.id(), CombatRole.BOSS);

        // Exactly 7 true damage (370 -> 363), shield untouched (30), NO Electric proc,
        // Empower / Mark / Armor Piercer NOT consumed, ONLY BURN reset to 0 (FREEZE=6, ELECTRIC=4 intact)
        assertEquals(423, boss.getHp());
        assertEquals(30, boss.getShield());
        assertFalse(boss.hasStatus(StatusType.BURN));
        assertEquals(6, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertEquals(4, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());
        assertTrue(mage.hasStatus(StatusType.EMPOWER));
        assertEquals(1, boss.getMarkState().stacks());
        assertTrue(boss.hasStatus(StatusType.ARMOR_PIERCED));
        assertEquals(1, mage.getEnergy());
    }

    @Test
    void stackExplodeFreezeStunsAtFiveOrMoreAndStillResetsWhenBelowFive() {
        // Case 1: FREEZE == 5 -> STUN applied, FREEZE reset to 0, BURN untouched
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 5));
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 3));
        CardInstance freezeTurner = MageDeckFactory.freezeTurner(1);
        CardInstance explode = MageDeckFactory.stackExplode(1);
        mage.getHand().addAll(List.of(freezeTurner, explode));

        engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, explode.id(), null);

        assertTrue(boss.hasStatus(StatusType.STUN));
        assertFalse(boss.hasStatus(StatusType.FREEZE));
        assertEquals(3, boss.getStatus(StatusType.BURN).orElseThrow().stacks());

        // Case 2: FREEZE == 4 (< 5) -> NO STUN, FREEZE STILL reset to 0
        boss.removeStatus(StatusType.STUN);
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 4));
        mage.resetEnergyForTurn();
        mage.getHand().add(MageDeckFactory.stackExplode(1).withStance(ElementalStance.FREEZE));
        engine.executePlayCard(state, CombatRole.MAGE, explode.id(), CombatRole.BOSS);

        assertFalse(boss.hasStatus(StatusType.STUN));
        assertFalse(boss.hasStatus(StatusType.FREEZE));
    }

    @Test
    void stackExplodeElectricGrantsEnergyAndDrawPerThreeStacksAndStillResetsBelowThree() {
        // Case 1: ELECTRIC == 7 -> 7 / 3 = 2 -> +2 Energy, draw 2 cards, ELECTRIC reset to 0 (BURN untouched)
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 7));
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 4));
        CardInstance electricTurner = MageDeckFactory.electricTurner(1);
        CardInstance explode = MageDeckFactory.stackExplode(1);
        CardInstance draw1 = MageDeckFactory.sparkAndStack(1);
        CardInstance draw2 = MageDeckFactory.sparkAndStack(2);
        mage.getHand().addAll(List.of(electricTurner, explode));
        mage.getDrawPile().addAll(List.of(draw1, draw2));

        engine.executePlayCard(state, CombatRole.MAGE, electricTurner.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, explode.id(), null);

        // Energy: 3 - 2 + 2 = 3; drew 2 cards; ELECTRIC reset to 0; BURN untouched
        assertEquals(3, mage.getEnergy());
        assertEquals(List.of(draw1, draw2), mage.getHand());
        assertFalse(boss.hasStatus(StatusType.ELECTRIC));
        assertEquals(4, boss.getStatus(StatusType.BURN).orElseThrow().stacks());

        // Case 2: ELECTRIC == 2 (< 3) -> +0 Energy/draw, ELECTRIC STILL reset to 0
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 2));
        mage.getHand().clear();
        mage.getHand().add(MageDeckFactory.stackExplode(1).withStance(ElementalStance.ELECTRIC));
        engine.executePlayCard(state, CombatRole.MAGE, explode.id(), CombatRole.BOSS);

        assertEquals(1, mage.getEnergy()); // 3 - 2 + 0 = 1
        assertTrue(mage.getHand().isEmpty());
        assertFalse(boss.hasStatus(StatusType.ELECTRIC));
    }

    @Test
    void discardFinisherDealsFivePlusTwoPerExplicitDiscardThisTurnAsNormalHeroDamageAndResetsNextTurn() {
        CardInstance finisher = MageDeckFactory.discardFinisher(1);
        CardInstance d1 = MageDeckFactory.burnTurner(1);
        CardInstance d2 = MageDeckFactory.freezeTurner(1);
        CardInstance d3 = MageDeckFactory.electricTurner(1);
        mage.getHand().addAll(List.of(finisher, d1, d2, d3));

        // Rejects hero targets
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, finisher.id(), CombatRole.MAGE));

        // Perform 3 explicit discards this turn -> base = 5 + 2*3 = 11
        engine.discardCardFromHand(state, mage, d1.id());
        engine.discardCardFromHand(state, mage, d2.id());
        engine.discardCardFromHand(state, mage, d3.id());
        assertEquals(3, mage.getExplicitDiscardsThisTurn());

        // Normal hero damage: with Empower (+3) and Vulnerable (+25%) and Boss ELECTRIC (4):
        // floor((11 + 3) * 1.25) = floor(17.5) = 17 normal dmg + 4 ELECTRIC proc = 21 total dmg (370 -> 349)
        engine.applyEmpower(mage, 3);
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 2));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 4));

        engine.executePlayCard(state, CombatRole.MAGE, finisher.id(), CombatRole.BOSS);
        assertEquals(409, boss.getHp());
        assertFalse(mage.hasStatus(StatusType.EMPOWER));
        assertEquals(1, mage.getEnergy());
        assertEquals(3, mage.getExplicitDiscardsThisTurn(), "Discard Finisher must not reset discard counter");

        // Next turn: explicitDiscardsThisTurn resets to 0 -> base damage is 5
        engine.endTurn(state, CombatRole.MAGE);
        assertEquals(0, mage.getExplicitDiscardsThisTurn());
        boss.removeStatus(StatusType.VULNERABLE);
        boss.removeStatus(StatusType.ELECTRIC);
        mage.resetEnergyForTurn();
        mage.getHand().add(finisher);

        engine.executePlayCard(state, CombatRole.MAGE, finisher.id(), null);
        assertEquals(404, boss.getHp()); // 409 - 5 = 404
    }

    @Test
    void dtoMapperSummarizesBatchFourCardsAndPendingLockCleanly() {
        mage.getHand().addAll(List.of(
                MageDeckFactory.energyMultiplier(1),
                MageDeckFactory.lockDraw4(1),
                MageDeckFactory.stackExplode(1),
                MageDeckFactory.discardFinisher(1)
        ));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        assertNull(response.pendingLock());
        List<CardDto> dtos = response.party().get(CombatRole.MAGE).hand();

        assertEquals("Gain Energy equal to round_half_up(unique player-created buffs/debuffs / 2)", dtos.get(0).effectSummary());
        assertEquals("Draw 4 cards; Choose 1 playable card in hand to lock until end of turn", dtos.get(1).effectSummary());
        assertEquals(ElementalStance.BURN, dtos.get(2).stance());
        assertEquals("Explode BURN stack on Boss (deal floor(1.5x) true damage; reset BURN to 0)", dtos.get(2).effectSummary());
        assertEquals("Deal 5 damage (+ 2 per explicit discard this turn)", dtos.get(3).effectSummary());

        // Verify stance-aware summaries update when card stance switches
        mage.getHand().set(2, MageDeckFactory.stackExplode(1).withStance(ElementalStance.ELECTRIC));
        CombatStateResponse afterSwitch = CombatDtoMapper.toResponse(state);
        assertEquals(
                "Explode ELECTRIC stack on Boss (+1 Energy & draw 1 card per 3 stacks; reset ELECTRIC to 0)",
                afterSwitch.party().get(CombatRole.MAGE).hand().get(2).effectSummary()
        );

        // Trigger Lock Draw 4 to verify PendingLockDto serialization
        mage.getDrawPile().add(MageDeckFactory.sparkAndStack(1));
        engine.executePlayCard(state, CombatRole.MAGE, MageDeckFactory.lockDraw4(1).id(), null);
        CombatStateResponse withPendingLock = CombatDtoMapper.toResponse(state);
        assertNotNull(withPendingLock.pendingLock());
        assertEquals(CombatRole.MAGE, withPendingLock.pendingLock().actorRole());
        assertEquals(1, withPendingLock.pendingLock().requiredCount());
        assertEquals("Choose 1 card to lock", withPendingLock.pendingLock().prompt());
    }
}
