package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.ElementalStance;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.MageDeckFactory;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TurnPhase;
import com.fanaz.tactical_combat.service.CombatSessionService;
import com.fanaz.tactical_combat.web.dto.CardDto;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class MageTurnersAndElectricityTest {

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
        state = new CombatState("mage-batch-1", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void elementalMageCardsDefaultToBurnStanceWhileNonElementalCardsHaveNullStance() {
        assertEquals(ElementalStance.BURN, MageDeckFactory.sparkAndStack(1).stance());
        assertEquals(ElementalStance.BURN, MageDeckFactory.stackDraw(1).stance());
        assertEquals(ElementalStance.BURN, MageDeckFactory.combustionAura(1).stance());
        assertEquals(ElementalStance.BURN, MageDeckFactory.phoenixAsh(1).stance());
        assertEquals(ElementalStance.BURN, MageDeckFactory.hybridWard(1).stance());
        assertEquals(ElementalStance.BURN, MageDeckFactory.stackExplode(1).stance());

        assertNull(MageDeckFactory.burnTurner(1).stance());
        assertNull(MageDeckFactory.freezeTurner(1).stance());
        assertNull(MageDeckFactory.electricTurner(1).stance());
        assertNull(MageDeckFactory.freeDiscard(1).stance());
        assertNull(MageDeckFactory.discardFinisher(1).stance());
    }

    @Test
    void mageDeckFactoryContainsExactBatchOneTurnerCards() {
        List<CardInstance> deck = MageDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> burnCards = deck.stream()
                .filter(c -> MageDeckFactory.BURN_TURNER_NAME.equals(c.name()))
                .toList();
        assertEquals(2, burnCards.size());
        for (CardInstance burn : burnCards) {
            assertEquals(CombatRole.MAGE, burn.ownerRole());
            assertEquals(0, burn.cost());
            assertTrue(burn.tags().isEmpty());
            assertEquals(new EffectSpec.SwitchStance(ElementalStance.BURN), burn.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, burn.onDiscardSpec());
        }

        List<CardInstance> freezeCards = deck.stream()
                .filter(c -> MageDeckFactory.FREEZE_TURNER_NAME.equals(c.name()))
                .toList();
        assertEquals(2, freezeCards.size());
        for (CardInstance freeze : freezeCards) {
            assertEquals(CombatRole.MAGE, freeze.ownerRole());
            assertEquals(0, freeze.cost());
            assertTrue(freeze.tags().isEmpty());
            assertEquals(new EffectSpec.SwitchStance(ElementalStance.FREEZE), freeze.effectSpec());
        }

        List<CardInstance> electricCards = deck.stream()
                .filter(c -> MageDeckFactory.ELECTRIC_TURNER_NAME.equals(c.name()))
                .toList();
        assertEquals(2, electricCards.size());
        for (CardInstance electric : electricCards) {
            assertEquals(CombatRole.MAGE, electric.ownerRole());
            assertEquals(0, electric.cost());
            assertTrue(electric.tags().isEmpty());
            assertEquals(new EffectSpec.SwitchStance(ElementalStance.ELECTRIC), electric.effectSpec());
        }

        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.burnTurner(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.freezeTurner(-1));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.electricTurner(0));
    }

    @Test
    void turnersSwitchElementalCardsInHandPersistentlyAtZeroCostAndRemainAlwaysPlayable() {
        CardInstance burnTurner = MageDeckFactory.burnTurner(1);
        CardInstance freezeTurner = MageDeckFactory.freezeTurner(1);
        CardInstance electricTurner = MageDeckFactory.electricTurner(1);
        CardInstance spark = MageDeckFactory.sparkAndStack(1);
        CardInstance nonElemental = MageDeckFactory.freeDiscard(1);
        mage.getHand().addAll(List.of(burnTurner, freezeTurner, electricTurner, spark, nonElemental));

        // Spark starts in BURN; Burn Turner is still playable at 0E
        assertEquals(ElementalStance.BURN, spark.stance());
        engine.executePlayCard(state, CombatRole.MAGE, burnTurner.id(), null);
        assertEquals(ElementalStance.BURN, findHandCard(spark.id()).stance());
        assertNull(findHandCard(nonElemental.id()).stance());
        assertEquals(3, mage.getEnergy());

        // Freeze Turner switches elemental cards in hand to FREEZE (non-elemental stays null)
        engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), CombatRole.MAGE);
        assertEquals(ElementalStance.FREEZE, findHandCard(spark.id()).stance());
        assertNull(findHandCard(nonElemental.id()).stance());
        assertEquals(3, mage.getEnergy());

        // Electric Turner switches elemental cards in hand to ELECTRIC
        engine.executePlayCard(state, CombatRole.MAGE, electricTurner.id(), null);
        assertEquals(ElementalStance.ELECTRIC, findHandCard(spark.id()).stance());
        assertEquals(3, mage.getEnergy());

        // Changed stance PERSISTS across end-of-turn discard -> reshuffle -> redraw
        engine.endTurn(state, CombatRole.MAGE);
        CardInstance sparkInDiscard = mage.getDiscardPile().stream()
                .filter(c -> c.id().equals(spark.id()))
                .findFirst().orElseThrow();
        assertEquals(ElementalStance.ELECTRIC, sparkInDiscard.stance());

        engine.getDeckHandler().drawCards(mage, 5);
        assertEquals(ElementalStance.ELECTRIC, findHandCard(spark.id()).stance());
    }

    private CardInstance findHandCard(String id) {
        return mage.getHand().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void turnersRejectOtherHeroesAndBossWithoutSpendingCard() {
        CardInstance freezeTurner = MageDeckFactory.freezeTurner(1);
        CardInstance spark = MageDeckFactory.sparkAndStack(1);
        mage.getHand().addAll(List.of(freezeTurner, spark));

        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), CombatRole.JUGGERNAUT));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), CombatRole.BUFFER));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), CombatRole.BOSS));

        buffer.setHp(0);
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), CombatRole.BUFFER));

        assertEquals(ElementalStance.BURN, findHandCard(spark.id()).stance());
        assertEquals(2, mage.getHand().size());
        assertTrue(mage.getDiscardPile().isEmpty());
    }

    @Test
    void electricityTriggersOnNormalHitHitsShieldFirstThenHpAndDoesNotDecrementOnHit() {
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 5));
        boss.setShield(8);
        CardInstance strike1 = JuggernautDeckFactory.defaultStrike(1);
        CardInstance strike2 = JuggernautDeckFactory.defaultStrike(2);
        jugg.getHand().addAll(List.of(strike1, strike2));

        // First hit: 6 dmg absorbed by 8 shield (2 shield left) -> Electric 5 hits 2 shield + 3 HP
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike1.id(), CombatRole.BOSS);
        assertEquals(0, boss.getShield());
        assertEquals(427, boss.getHp());
        assertEquals(5, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());

        // Second hit: 6 dmg to HP -> 421 HP, then Electric 5 to HP -> 416 HP (stacks still 5)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike2.id(), CombatRole.BOSS);
        assertEquals(416, boss.getHp());
        assertEquals(5, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());
    }

    @Test
    void electricityTriggersOnTrueDamageArmorPiercerAndTwoMarkOverride() {
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 4));
        boss.setShield(10);

        // 1. Direct True Damage hit (5 true dmg -> 425 HP, shield still 10) -> Electric 4 hits shield (10 -> 6)
        engine.applyDamage(state, mage, boss, 5, true);
        assertEquals(425, boss.getHp());
        assertEquals(6, boss.getShield());
        assertEquals(4, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());

        // 2. Armor Piercer hit (6 true dmg -> 419 HP, shield still 6) -> Electric 4 hits shield (6 -> 2)
        CardInstance piercer = BufferDeckFactory.armorPiercer(1);
        CardInstance strike = BufferDeckFactory.classicStrike(1);
        buffer.getHand().addAll(List.of(piercer, strike));
        engine.executePlayCard(state, CombatRole.BUFFER, piercer.id(), CombatRole.BOSS);
        engine.executePlayCard(state, CombatRole.BUFFER, strike.id(), CombatRole.BOSS);
        assertEquals(419, boss.getHp());
        assertEquals(2, boss.getShield());

        // 3. 2-Mark Buffer override (6 * 2 = 12 true dmg -> 407 HP, shield still 2) -> Electric 4 hits 2 shield + 2 HP (405 HP)
        engine.applyMark(state, buffer, boss, 2);
        CardInstance strike2 = BufferDeckFactory.classicStrike(2);
        buffer.getHand().add(strike2);
        engine.executePlayCard(state, CombatRole.BUFFER, strike2.id(), CombatRole.BOSS);
        assertEquals(405, boss.getHp());
        assertEquals(0, boss.getShield());
    }

    @Test
    void electricityIsUnaffectedByModifiersAndIsolatedFromMarkHealAndHeavyConcussionThreshold() {
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 6));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 2));
        engine.applyMark(state, buffer, boss, 1);
        jugg.setHp(50);

        // Heavy Concussion: base 3, Vulnerable +25% -> floor(3 * 1.25) = 3 HP dmg (<= 8, must NOT stun)
        // Mark 1 heal: floor(3 * 60%) = 1 HP (must NOT include Electric's 6 dmg)
        // Electric: deals flat 6 dmg (not boosted by Vulnerable), total Boss HP = 370 - 3 - 6 = 361
        CardInstance concussion = JuggernautDeckFactory.heavyConcussion(1);
        jugg.getHand().add(concussion);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, concussion.id(), CombatRole.BOSS);

        assertEquals(421, boss.getHp());
        assertFalse(boss.hasStatus(StatusType.STUN), "Electric proc must not inflate Heavy Concussion threshold");
        assertEquals(51, jugg.getHp(), "Electric proc must not inflate Mark heal");
        assertEquals(6, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());
    }

    @Test
    void burnDotAndThornDoNotTriggerElectricityAndEffectsPhaseDecaysElectricByOne() {
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 4));
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 3));
        jugg.putStatus(StatusInstance.ofStacks(StatusType.THORN, 5));

        // Thorn reflection when Boss hits Juggernaut: Boss takes 5 Thorn dmg only (no Electric proc)
        engine.resolveBossBasicAttack(state, CombatRole.JUGGERNAUT, 10);
        assertEquals(425, boss.getHp());
        assertEquals(4, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());

        // EFFECTS_PHASE: Burn deals 3 dmg (no Electric proc), Burn decays 3 -> 2, Electric decays 4 -> 3
        engine.resolveEffectsPhase(state);
        assertEquals(422, boss.getHp());
        assertEquals(2, boss.getStatus(StatusType.BURN).orElseThrow().stacks());
        assertEquals(3, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());
    }

    @Test
    void electricityKillTriggersVictoryAndSkipsIfPrimaryHitAlreadyKilledBoss() {
        // Case 1: Primary hit leaves Boss at 3 HP, Electric (4) finishes Boss -> VICTORY
        boss.setHp(9);
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 4));
        CardInstance strike = JuggernautDeckFactory.defaultStrike(1);
        jugg.getHand().add(strike);

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike.id(), CombatRole.BOSS);
        assertEquals(0, boss.getHp());
        assertEquals(TurnPhase.VICTORY, state.getPhase());
        assertNull(boss.getCurrentIntent());

        // Case 2: Primary hit kills Boss directly -> Electric does NOT log a proc
        CombatantState boss2 = CombatantState.createBoss("boss-2");
        boss2.setHp(5);
        boss2.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 4));
        CombatantState jugg2 = CombatantState.createJuggernaut("jugg-2");
        CombatState state2 = new CombatState("mage-batch-1-kill", boss2, List.of(jugg2, CombatantState.createMage("m2"), CombatantState.createBuffer("b2")));
        CardInstance strike2 = JuggernautDeckFactory.defaultStrike(2);
        jugg2.getHand().add(strike2);

        engine.executePlayCard(state2, CombatRole.JUGGERNAUT, strike2.id(), CombatRole.BOSS);
        assertEquals(TurnPhase.VICTORY, state2.getPhase());
        assertTrue(state2.getCombatLog().stream().noneMatch(entry -> entry.contains("ELECTRIC triggered")));
    }

    @Test
    void dtoMapperSummarizesTurnersAndExposesCardLevelStances() {
        mage.getHand().addAll(List.of(
                MageDeckFactory.burnTurner(1),
                MageDeckFactory.freezeTurner(1),
                MageDeckFactory.electricTurner(1),
                MageDeckFactory.sparkAndStack(1)
        ));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        List<CardDto> handDtos = response.party().get(CombatRole.MAGE).hand();

        assertEquals("Switch elemental cards in hand to BURN stance", handDtos.get(0).effectSummary());
        assertEquals("Switch elemental cards in hand to FREEZE stance", handDtos.get(1).effectSummary());
        assertEquals("Switch elemental cards in hand to ELECTRIC stance", handDtos.get(2).effectSummary());
        assertNull(handDtos.get(0).stance());
        assertEquals(ElementalStance.BURN, handDtos.get(3).stance());
    }

    @Test
    void combatSessionServiceLoadsMageDeckFromMageDeckFactoryWithDefaultBurnElementalCards() {
        CombatSessionService service = new CombatSessionService();
        CombatState sessionState = service.startCombat(42L);

        CombatantState sessionMage = sessionState.getHero(CombatRole.MAGE);
        List<CardInstance> allMageCards = new ArrayList<>();
        allMageCards.addAll(sessionMage.getHand());
        allMageCards.addAll(sessionMage.getDrawPile());
        allMageCards.addAll(sessionMage.getDiscardPile());

        Set<String> expectedIds = MageDeckFactory.createDeck().stream()
                .map(CardInstance::id)
                .collect(Collectors.toSet());
        Set<String> actualIds = allMageCards.stream()
                .map(CardInstance::id)
                .collect(Collectors.toSet());
        assertEquals(expectedIds, actualIds);
        assertTrue(allMageCards.stream()
                .filter(CardInstance::hasStance)
                .allMatch(c -> c.stance() == ElementalStance.BURN));
    }
}
