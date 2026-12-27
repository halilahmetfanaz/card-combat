package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.ElementalStance;
import com.fanaz.tactical_combat.domain.MageDeckFactory;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.domain.TargetScope;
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

class MageStackBuildersAndAuraTest {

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
        state = new CombatState("mage-batch-2", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void mageDeckFactoryContainsExactBatchTwoCards() {
        List<CardInstance> deck = MageDeckFactory.createDeck();

        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(deck.size(), uniqueIds.size());

        List<CardInstance> sparkCards = deck.stream()
                .filter(c -> MageDeckFactory.SPARK_AND_STACK_NAME.equals(c.name()))
                .toList();
        assertEquals(2, sparkCards.size());
        for (CardInstance card : sparkCards) {
            assertEquals(CombatRole.MAGE, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(new EffectSpec.Composite(List.of(
                    EffectSpec.DealDamage.normal(3),
                    new EffectSpec.ApplyActiveStanceStacks(2)
            )), card.effectSpec());
            assertEquals(EffectSpec.None.INSTANCE, card.onDiscardSpec());
        }

        List<CardInstance> stackDrawCards = deck.stream()
                .filter(c -> MageDeckFactory.STACK_DRAW_NAME.equals(c.name()))
                .toList();
        assertEquals(2, stackDrawCards.size());
        for (CardInstance card : stackDrawCards) {
            assertEquals(CombatRole.MAGE, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(new EffectSpec.Composite(List.of(
                    new EffectSpec.ApplyActiveStanceStacks(2),
                    EffectSpec.DrawCards.self(1)
            )), card.effectSpec());
        }

        List<CardInstance> auraCards = deck.stream()
                .filter(c -> MageDeckFactory.COMBUSTION_AURA_NAME.equals(c.name()))
                .toList();
        assertEquals(2, auraCards.size());
        for (CardInstance card : auraCards) {
            assertEquals(CombatRole.MAGE, card.ownerRole());
            assertEquals(1, card.cost());
            assertTrue(card.tags().isEmpty());
            assertEquals(EffectSpec.ApplyStatus.selfRefresh(StatusType.COMBUSTION_AURA, 1), card.effectSpec());
            assertEquals(TargetScope.SELF, ((EffectSpec.ApplyStatus) card.effectSpec()).targetScope());
        }

        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.sparkAndStack(0));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.stackDraw(-1));
        assertThrows(IllegalArgumentException.class, () -> MageDeckFactory.combustionAura(0));
    }

    @Test
    void sparkAndStackDealsDamageBeforeApplyingActiveStanceStacksAcrossStances() {
        CardInstance spark1 = MageDeckFactory.sparkAndStack(1);
        CardInstance spark2 = MageDeckFactory.sparkAndStack(2);
        CardInstance electricTurner = MageDeckFactory.electricTurner(1);
        mage.getHand().addAll(List.of(spark1, spark2, electricTurner));

        // Default BURN stance, null target -> 3 dmg + 2 BURN
        engine.executePlayCard(state, CombatRole.MAGE, spark1.id(), null);
        assertEquals(427, boss.getHp());
        assertEquals(2, boss.getStatus(StatusType.BURN).orElseThrow().stacks());
        assertEquals(2, mage.getEnergy());

        // Switch to ELECTRIC with 2 pre-existing ELECTRIC stacks on Boss:
        // Damage (3) resolves FIRST -> triggers pre-existing ELECTRIC (2), NOT 4 -> total 5 dmg (367 -> 362)
        // THEN applies +2 ELECTRIC -> total 4 ELECTRIC
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 2));
        engine.executePlayCard(state, CombatRole.MAGE, electricTurner.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, spark2.id(), CombatRole.BOSS);

        assertEquals(422, boss.getHp());
        assertEquals(4, boss.getStatus(StatusType.ELECTRIC).orElseThrow().stacks());
        assertEquals(1, mage.getEnergy());
    }

    @Test
    void sparkAndStackRejectsAllyTargetsAndSkipsStacksIfPrimaryHitKillsBoss() {
        CardInstance spark = MageDeckFactory.sparkAndStack(1);
        mage.getHand().add(spark);

        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, spark.id(), CombatRole.MAGE));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, spark.id(), CombatRole.JUGGERNAUT));
        assertEquals(3, mage.getEnergy());
        assertEquals(1, mage.getHand().size());

        // Killing Boss on the 3 damage hit stops before applying BURN stacks
        boss.setHp(3);
        engine.executePlayCard(state, CombatRole.MAGE, spark.id(), CombatRole.BOSS);
        assertEquals(TurnPhase.VICTORY, state.getPhase());
        assertFalse(boss.hasStatus(StatusType.BURN));
    }

    @Test
    void stackDrawAppliesActiveStacksThenDrawsForMageAndRejectsNonBossTargets() {
        CardInstance freezeTurner = MageDeckFactory.freezeTurner(1);
        CardInstance stackDraw1 = MageDeckFactory.stackDraw(1);
        CardInstance stackDraw2 = MageDeckFactory.stackDraw(2);
        CardInstance drawCandidate = MageDeckFactory.burnTurner(1);
        mage.getHand().addAll(List.of(freezeTurner, stackDraw1, stackDraw2));
        mage.getDrawPile().add(drawCandidate);

        // Must reject MAGE, JUGGERNAUT, BUFFER (400) without spending energy or card
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, stackDraw1.id(), CombatRole.MAGE));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, stackDraw1.id(), CombatRole.JUGGERNAUT));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, stackDraw1.id(), CombatRole.BUFFER));
        assertEquals(3, mage.getEnergy());
        assertEquals(3, mage.getHand().size());
        assertFalse(boss.hasStatus(StatusType.BURN));

        // Switch to FREEZE and play with explicit BOSS target -> +2 FREEZE, draws 1 card into Mage hand
        engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, stackDraw1.id(), CombatRole.BOSS);

        assertEquals(2, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertTrue(mage.getHand().contains(drawCandidate));
        assertEquals(2, mage.getEnergy());

        // Play 2nd copy with null target -> reshuffles discard (freezeTurner + stackDraw1) to draw 1 card
        engine.executePlayCard(state, CombatRole.MAGE, stackDraw2.id(), null);
        assertEquals(4, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertEquals(1, mage.getEnergy());
        assertEquals(2, mage.getHand().size());
        assertTrue(mage.getDiscardPile().stream().anyMatch(c -> c.id().equals(stackDraw2.id()) && c.stance() == ElementalStance.FREEZE));
    }

    @Test
    void combustionAuraLocksItsCardStanceAppliesTwoStacksPerExplicitDiscardAndDealsTrueDamageFromFourthDiscard() {
        CardInstance preDiscard = MageDeckFactory.sparkAndStack(1);
        CardInstance freezeTurner = MageDeckFactory.freezeTurner(1);
        CardInstance electricTurner = MageDeckFactory.electricTurner(1);
        CardInstance aura1 = MageDeckFactory.combustionAura(1);
        CardInstance d1 = MageDeckFactory.sparkAndStack(2);
        CardInstance d2 = MageDeckFactory.stackDraw(1);
        CardInstance d3 = MageDeckFactory.stackDraw(2);
        CardInstance d4 = MageDeckFactory.burnTurner(1);
        CardInstance d5 = MageDeckFactory.combustionAura(2);
        mage.getHand().addAll(List.of(preDiscard, freezeTurner, electricTurner, aura1, d1, d2, d3, d4, d5));

        // Explicit discard BEFORE activating Combustion Aura: does NOT apply stacks or advance counter
        engine.discardCardFromHand(state, mage, preDiscard.id());
        assertFalse(boss.hasStatus(StatusType.BURN));
        assertEquals(0, mage.getCombustionAuraDiscardsThisTurn());
        assertEquals(45, mage.getHp());

        // Switch Combustion Aura card in hand to FREEZE stance, then play it -> locks FREEZE for this turn!
        engine.executePlayCard(state, CombatRole.MAGE, freezeTurner.id(), null);
        engine.executePlayCard(state, CombatRole.MAGE, aura1.id(), null);
        assertTrue(mage.hasStatus(StatusType.COMBUSTION_AURA));
        assertEquals(ElementalStance.FREEZE, mage.getCombustionAuraStance());
        assertEquals(2, mage.getEnergy());
        assertTrue(mage.getDiscardPile().stream().anyMatch(c -> c.id().equals(aura1.id())));
        assertTrue(mage.getExhaustPile().isEmpty());

        // Playing Electric Turner AFTER activating Combustion Aura does NOT change active Aura's locked FREEZE element
        engine.executePlayCard(state, CombatRole.MAGE, electricTurner.id(), null);

        // Give Mage 10 shield to prove 4th+ recoil is True Damage bypassing shield
        mage.setShield(10);

        // Discard #1: +2 FREEZE, 0 self-damage
        engine.discardCardFromHand(state, mage, d1.id());
        assertEquals(2, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertFalse(boss.hasStatus(StatusType.ELECTRIC));
        assertEquals(45, mage.getHp());
        assertEquals(10, mage.getShield());

        // Discard #2: +2 FREEZE (total 4), 0 self-damage
        engine.discardCardFromHand(state, mage, d2.id());
        assertEquals(4, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertEquals(45, mage.getHp());

        // Discard #3: +2 FREEZE (total 6), 0 self-damage
        engine.discardCardFromHand(state, mage, d3.id());
        assertEquals(6, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertEquals(45, mage.getHp());

        // Discard #4: +2 FREEZE (total 8), 4 - 1 = 3 TRUE damage (bypasses 10 shield)
        engine.discardCardFromHand(state, mage, d4.id());
        assertEquals(8, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertEquals(42, mage.getHp());
        assertEquals(10, mage.getShield());

        // Discard #5: +2 FREEZE (total 10), 5 - 1 = 4 TRUE damage (42 -> 38 HP, shield still 10)
        engine.discardCardFromHand(state, mage, d5.id());
        assertEquals(10, boss.getStatus(StatusType.FREEZE).orElseThrow().stacks());
        assertEquals(38, mage.getHp());
        assertEquals(10, mage.getShield());
    }

    @Test
    void secondCombustionAuraIsUnplayableWhileActiveAndReactivatesAfterEndTurn() {
        CardInstance aura1 = MageDeckFactory.combustionAura(1);
        CardInstance aura2 = MageDeckFactory.combustionAura(2);
        CardInstance leftover = MageDeckFactory.sparkAndStack(1);
        mage.getHand().addAll(List.of(aura1, aura2, leftover));

        // Self-only validation rejects other heroes and Boss
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, aura1.id(), CombatRole.JUGGERNAUT));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, aura1.id(), CombatRole.BUFFER));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, aura1.id(), CombatRole.BOSS));

        // Before playing: both copies are playable in DTO
        assertTrue(CombatEngine.isCardCurrentlyPlayable(mage, aura2));

        // Play first copy
        engine.executePlayCard(state, CombatRole.MAGE, aura1.id(), CombatRole.MAGE);
        assertTrue(mage.hasStatus(StatusType.COMBUSTION_AURA));
        assertEquals(2, mage.getEnergy());

        // Second copy becomes unplayable in both DTO and CombatEngine
        assertFalse(CombatEngine.isCardCurrentlyPlayable(mage, aura2));
        CombatStateResponse activeDto = CombatDtoMapper.toResponse(state);
        CardDto aura2Dto = activeDto.party().get(CombatRole.MAGE).hand().stream()
                .filter(c -> c.id().equals(aura2.id()))
                .findFirst().orElseThrow();
        assertFalse(aura2Dto.playable());

        assertThrows(IllegalStateException.class,
                () -> engine.executePlayCard(state, CombatRole.MAGE, aura2.id(), null));
        assertEquals(2, mage.getEnergy());
        assertTrue(mage.getHand().contains(aura2));

        // End of turn discards leftover + aura2 WITHOUT triggering Combustion Aura, and fades the buff
        engine.endTurn(state, CombatRole.MAGE);
        assertFalse(mage.hasStatus(StatusType.COMBUSTION_AURA));
        assertEquals(0, mage.getCombustionAuraDiscardsThisTurn());
        assertFalse(boss.hasStatus(StatusType.BURN));

        // Next turn: aura2 is playable again
        mage.getHand().add(aura2);
        mage.resetEnergyForTurn();
        assertTrue(CombatEngine.isCardCurrentlyPlayable(mage, aura2));
        engine.executePlayCard(state, CombatRole.MAGE, aura2.id(), null);
        assertTrue(mage.hasStatus(StatusType.COMBUSTION_AURA));
    }

    @Test
    void handCapOverflowDoesNotTriggerCombustionAuraAndAppliedStacksDecayNormallyInEffectsPhase() {
        CardInstance aura = MageDeckFactory.combustionAura(1);
        CardInstance stackDraw = MageDeckFactory.stackDraw(1);
        mage.getHand().add(aura);
        engine.executePlayCard(state, CombatRole.MAGE, aura.id(), null);

        // Fill Mage hand to 8 cards including stackDraw; playing stackDraw leaves 7, so fill to 9?
        // Easier: fill hand to 8 with dummy cards, draw 1 via DeckHandler (overflows to discard)
        for (int i = 1; i <= DeckHandler.MAX_HAND_SIZE; i++) {
            mage.getHand().add(new CardInstance(
                    "filler-" + i, "Filler", CombatRole.MAGE, 1, Set.of(), EffectSpec.None.INSTANCE, null));
        }
        mage.getDrawPile().add(stackDraw);
        DeckHandler.DrawResult overflowResult = engine.getDeckHandler().drawCards(mage, 1);
        assertEquals(1, overflowResult.overflowedToDiscard().size());
        assertFalse(boss.hasStatus(StatusType.BURN), "Hand-cap overflow must not trigger Combustion Aura");
        assertEquals(0, mage.getCombustionAuraDiscardsThisTurn());

        // Trigger one explicit discard -> +2 BURN, end turn -> aura fades, BURN stays and decays -1 in EFFECTS_PHASE
        engine.discardCardFromHand(state, mage, "filler-1");
        assertEquals(2, boss.getStatus(StatusType.BURN).orElseThrow().stacks());

        engine.endTurn(state, CombatRole.MAGE);
        assertFalse(mage.hasStatus(StatusType.COMBUSTION_AURA));
        assertEquals(2, boss.getStatus(StatusType.BURN).orElseThrow().stacks());

        engine.resolveEffectsPhase(state);
        assertEquals(428, boss.getHp());
        assertEquals(1, boss.getStatus(StatusType.BURN).orElseThrow().stacks());
    }

    @Test
    void combustionAuraOverheatKillingLastHeroTriggersDefeat() {
        jugg.setHp(0);
        buffer.setHp(0);
        mage.setHp(3);

        CardInstance aura = MageDeckFactory.combustionAura(1);
        mage.getHand().add(aura);
        for (int i = 1; i <= 4; i++) {
            mage.getHand().add(new CardInstance(
                    "burn-fodder-" + i, "Fodder", CombatRole.MAGE, 1, Set.of(), EffectSpec.None.INSTANCE, null));
        }

        engine.executePlayCard(state, CombatRole.MAGE, aura.id(), null);
        engine.discardCardFromHand(state, mage, "burn-fodder-1");
        engine.discardCardFromHand(state, mage, "burn-fodder-2");
        engine.discardCardFromHand(state, mage, "burn-fodder-3");
        assertEquals(3, mage.getHp());

        // 4th discard deals 3 true damage -> Mage HP 0 -> party wiped -> DEFEAT
        engine.discardCardFromHand(state, mage, "burn-fodder-4");
        assertEquals(0, mage.getHp());
        assertEquals(TurnPhase.DEFEAT, state.getPhase());
        assertNull(boss.getCurrentIntent());
    }

    @Test
    void dtoMapperSummarizesBatchTwoCardsCleanly() {
        mage.getHand().addAll(List.of(
                MageDeckFactory.sparkAndStack(1),
                MageDeckFactory.stackDraw(1),
                MageDeckFactory.combustionAura(1)
        ));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        List<CardDto> handDtos = response.party().get(CombatRole.MAGE).hand();

        assertEquals("Deal 3 damage; Apply 2 BURN stacks", handDtos.get(0).effectSummary());
        assertEquals("Apply 2 BURN stacks; Draw 1 card", handDtos.get(1).effectSummary());
        assertEquals(
                "Activate BURN Combustion Aura for 1 turn (+2 BURN stacks per explicit discard; 4th+ discard deals (discards-1) true damage to self)",
                handDtos.get(2).effectSummary()
        );
        assertTrue(handDtos.get(2).playable());
    }

    @Test
    void combatSessionServiceLoadsBatchTwoMageCardsFromFactory() {
        CombatSessionService service = new CombatSessionService();
        CombatState sessionState = service.startCombat(42L);

        CombatantState sessionMage = sessionState.getHero(CombatRole.MAGE);
        List<CardInstance> allMageCards = new ArrayList<>();
        allMageCards.addAll(sessionMage.getHand());
        allMageCards.addAll(sessionMage.getDrawPile());
        allMageCards.addAll(sessionMage.getDiscardPile());

        assertEquals(MageDeckFactory.createDeck().size(), allMageCards.size());
        Set<String> expectedIds = MageDeckFactory.createDeck().stream()
                .map(CardInstance::id)
                .collect(Collectors.toSet());
        Set<String> actualIds = allMageCards.stream()
                .map(CardInstance::id)
                .collect(Collectors.toSet());
        assertEquals(expectedIds, actualIds);
    }
}
