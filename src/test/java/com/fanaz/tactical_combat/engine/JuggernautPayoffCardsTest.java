package com.fanaz.tactical_combat.engine;

import com.fanaz.tactical_combat.domain.BossIntentType;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.EffectSpec;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.StatusStackMode;
import com.fanaz.tactical_combat.domain.StatusType;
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

class JuggernautPayoffCardsTest {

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
        state = new CombatState("juggernaut-batch-4", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void juggernautDeckFactoryContainsCompleteSeventeenCardDeckAndBatchFourCards() {
        List<CardInstance> deck = JuggernautDeckFactory.createDeck();

        assertEquals(17, deck.size());
        Set<String> uniqueIds = deck.stream().map(CardInstance::id).collect(Collectors.toSet());
        assertEquals(17, uniqueIds.size());

        List<CardInstance> riskyShields = deck.stream()
                .filter(c -> JuggernautDeckFactory.RISKY_SHIELD_NAME.equals(c.name()))
                .toList();
        assertEquals(1, riskyShields.size());
        CardInstance risky = riskyShields.get(0);
        assertEquals(CombatRole.JUGGERNAUT, risky.ownerRole());
        assertEquals(2, risky.cost());
        assertTrue(risky.tags().isEmpty());
        assertEquals(new EffectSpec.Composite(List.of(
                EffectSpec.GainShield.self(15),
                EffectSpec.SetFlag.riskyShield()
        )), risky.effectSpec());

        List<CardInstance> retainingShields = deck.stream()
                .filter(c -> JuggernautDeckFactory.RETAINING_SHIELD_NAME.equals(c.name()))
                .toList();
        assertEquals(1, retainingShields.size());
        CardInstance retaining = retainingShields.get(0);
        assertEquals(CombatRole.JUGGERNAUT, retaining.ownerRole());
        assertEquals(1, retaining.cost());
        assertTrue(retaining.tags().isEmpty());
        assertEquals(new EffectSpec.Composite(List.of(
                EffectSpec.GainShield.self(4),
                EffectSpec.SetFlag.retainingShield()
        )), retaining.effectSpec());

        List<CardInstance> shatters = deck.stream()
                .filter(c -> JuggernautDeckFactory.SHIELD_SHATTER_NAME.equals(c.name()))
                .toList();
        assertEquals(1, shatters.size());
        CardInstance shatter = shatters.get(0);
        assertEquals(CombatRole.JUGGERNAUT, shatter.ownerRole());
        assertEquals(1, shatter.cost());
        assertTrue(shatter.tags().isEmpty());
        assertEquals(new EffectSpec.ConvertShieldToEmpower(4, 1), shatter.effectSpec());

        List<CardInstance> concussions = deck.stream()
                .filter(c -> JuggernautDeckFactory.HEAVY_CONCUSSION_NAME.equals(c.name()))
                .toList();
        assertEquals(1, concussions.size());
        CardInstance concussion = concussions.get(0);
        assertEquals(CombatRole.JUGGERNAUT, concussion.ownerRole());
        assertEquals(1, concussion.cost());
        assertTrue(concussion.tags().isEmpty());
        assertEquals(new EffectSpec.DealDamageAndApplyStatusIfExceeds(
                3, 8, StatusType.STUN, 1, StatusStackMode.REFRESH
        ), concussion.effectSpec());

        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.riskyShield(0));
        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.retainingShield(0));
        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.shieldShatter(0));
        assertThrows(IllegalArgumentException.class, () -> JuggernautDeckFactory.heavyConcussion(0));
    }

    @Test
    void riskyShieldAndRetainingShieldCardsResolveInExactOrderAfterBossHits() {
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);

        engine.startCombat(state);
        state.setPlannedBossTarget(CombatRole.JUGGERNAUT);
        engine.updateBossIntent(state);

        CardInstance risky = JuggernautDeckFactory.riskyShield(1);
        CardInstance retaining = JuggernautDeckFactory.retainingShield(1);
        jugg.getHand().clear();
        jugg.getHand().addAll(List.of(risky, retaining));

        // Play Risky Shield (2E -> +15 shield, riskyShield=true) and Retaining Shield (1E -> +4 shield, retainingShield=true)
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, risky.id(), null);
        assertEquals(1, jugg.getEnergy());
        assertEquals(15, jugg.getShield());
        assertTrue(jugg.getFlags().isRiskyShield());

        engine.executePlayCard(state, CombatRole.JUGGERNAUT, retaining.id(), CombatRole.JUGGERNAUT);
        assertEquals(0, jugg.getEnergy());
        assertEquals(19, jugg.getShield());
        assertTrue(jugg.getFlags().isRetainingShield());

        // Boss Warmup Poke deals 12 -> 7 total shield remains
        // Risky Shield penalty deals 7 True Damage (70 -> 63 HP), then Retaining Shield carries over 7 shield to Turn 2
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);

        assertEquals(2, state.getTurnNumber());
        assertEquals(63, jugg.getHp());
        assertEquals(7, jugg.getShield());
        assertFalse(jugg.getFlags().isRiskyShield());
        assertFalse(jugg.getFlags().isRetainingShield());
    }

    @Test
    void shieldShatterConsumesAllShieldAndGrantsFloorDivFourOrMinimumOneEmpower() {
        CardInstance shatter1 = JuggernautDeckFactory.shieldShatter(1);
        CardInstance shatter2 = JuggernautDeckFactory.shieldShatter(1);
        CardInstance shatter3 = JuggernautDeckFactory.shieldShatter(1);
        CardInstance strike = JuggernautDeckFactory.defaultStrike(1);

        // Case 1: 15 shield -> floor(15/4) = +3 Empower, shield drops to 0
        jugg.setShield(15);
        jugg.getHand().add(shatter1);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shatter1.id(), null);
        assertEquals(0, jugg.getShield());
        assertEquals(3, jugg.getStatus(StatusType.EMPOWER).orElseThrow().stacks());
        assertEquals(2, jugg.getStatus(StatusType.EMPOWER).orElseThrow().remainingTurns());

        // Case 2: 3 shield (floor(3/4) == 0) -> grants minimum +1 Empower (stacks additively 3 + 1 = 4)
        jugg.setShield(3);
        jugg.getHand().add(shatter2);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shatter2.id(), CombatRole.JUGGERNAUT);
        assertEquals(0, jugg.getShield());
        assertEquals(4, jugg.getStatus(StatusType.EMPOWER).orElseThrow().stacks());

        // Consume Empower with Default Strike (6 + 4 = 10 dmg)
        jugg.getHand().add(strike);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, strike.id(), CombatRole.BOSS);
        assertEquals(420, boss.getHp());
        assertFalse(jugg.hasStatus(StatusType.EMPOWER));

        // Case 3: 0 shield -> still playable, grants minimum +1 Empower for first hit
        jugg.resetEnergyForTurn();
        jugg.getHand().add(shatter3);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, shatter3.id(), null);
        assertEquals(0, jugg.getShield());
        assertEquals(1, jugg.getStatus(StatusType.EMPOWER).orElseThrow().stacks());
    }

    @Test
    void heavyConcussionStunsBossOnlyWhenHpDamageStrictlyExceedsEightAfterShield() {
        populateBasicDeck(jugg, 8);
        populateBasicDeck(mage, 8);
        populateBasicDeck(buffer, 8);
        engine.startCombat(state);

        // Case 1: Base 3 dmg (<= 8) -> no Stun
        CardInstance c1 = JuggernautDeckFactory.heavyConcussion(1);
        jugg.getHand().clear();
        jugg.getHand().add(c1);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, c1.id(), null);
        assertEquals(427, boss.getHp());
        assertFalse(boss.hasStatus(StatusType.STUN));

        // Case 2: Exactly 8 HP dmg (3 base + 5 Empower = 8, not > 8) -> no Stun
        engine.applyEmpower(jugg, 5);
        CardInstance c2 = JuggernautDeckFactory.heavyConcussion(1);
        jugg.getHand().add(c2);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, c2.id(), CombatRole.BOSS);
        assertEquals(419, boss.getHp());
        assertFalse(boss.hasStatus(StatusType.STUN));

        // Case 3: Boss has 5 shield, Juggernaut has +10 Empower -> 13 raw, 5 absorbed, 8 HP dmg (not > 8) -> no Stun
        boss.setShield(5);
        engine.applyEmpower(jugg, 10);
        CardInstance c3 = JuggernautDeckFactory.heavyConcussion(1);
        jugg.getHand().add(c3);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, c3.id(), CombatRole.BOSS);
        assertEquals(0, boss.getShield());
        assertEquals(411, boss.getHp());
        assertFalse(boss.hasStatus(StatusType.STUN));

        // Case 4: Boss has 5 shield, Juggernaut has +11 Empower -> 14 raw, 5 absorbed, 9 HP dmg (> 8) -> STUN!
        jugg.resetEnergyForTurn();
        boss.setShield(5);
        engine.applyEmpower(jugg, 11);
        CardInstance c4 = JuggernautDeckFactory.heavyConcussion(1);
        jugg.getHand().add(c4);
        engine.executePlayCard(state, CombatRole.JUGGERNAUT, c4.id(), CombatRole.BOSS);
        assertEquals(0, boss.getShield());
        assertEquals(402, boss.getHp());
        assertTrue(boss.hasStatus(StatusType.STUN));
        assertEquals(BossIntentType.STUNNED, boss.getCurrentIntent().actionType());

        // Boss skips turn and clears Stun
        engine.endTurn(state, CombatRole.JUGGERNAUT);
        engine.endTurn(state, CombatRole.MAGE);
        engine.endTurn(state, CombatRole.BUFFER);
        engine.resolveBossTurn(state);
        assertFalse(boss.hasStatus(StatusType.STUN));
        assertEquals(70, jugg.getHp());
        assertEquals(45, mage.getHp());
        assertEquals(50, buffer.getHp());
    }

    @Test
    void batchFourCardsRejectInvalidTargetsWithoutSpendingEnergyOrCard() {
        CardInstance risky = JuggernautDeckFactory.riskyShield(1);
        CardInstance retaining = JuggernautDeckFactory.retainingShield(1);
        CardInstance shatter = JuggernautDeckFactory.shieldShatter(1);
        CardInstance concussion = JuggernautDeckFactory.heavyConcussion(1);
        jugg.getHand().addAll(List.of(risky, retaining, shatter, concussion));

        for (CardInstance selfCard : List.of(risky, retaining, shatter)) {
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, selfCard.id(), CombatRole.MAGE));
            assertThrows(IllegalArgumentException.class,
                    () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, selfCard.id(), CombatRole.BOSS));
        }

        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, concussion.id(), CombatRole.JUGGERNAUT));
        assertThrows(IllegalArgumentException.class,
                () -> engine.executePlayCard(state, CombatRole.JUGGERNAUT, concussion.id(), CombatRole.MAGE));

        assertEquals(3, jugg.getEnergy());
        assertEquals(4, jugg.getHand().size());
        assertTrue(jugg.getDiscardPile().isEmpty());
        assertEquals(430, boss.getHp());
    }

    @Test
    void dtoMapperSummarizesBatchFourCardsCleanly() {
        jugg.getHand().addAll(List.of(
                JuggernautDeckFactory.riskyShield(1),
                JuggernautDeckFactory.retainingShield(1),
                JuggernautDeckFactory.shieldShatter(1),
                JuggernautDeckFactory.heavyConcussion(1)
        ));

        CombatStateResponse response = CombatDtoMapper.toResponse(state);
        List<CardDto> handDtos = response.party().get(CombatRole.JUGGERNAUT).hand();

        assertEquals("Gain 15 shield; Activate Risky Shield", handDtos.get(0).effectSummary());
        assertEquals("Gain 4 shield; Activate Retaining Shield", handDtos.get(1).effectSummary());
        assertEquals("Consume all shield to gain Empower (floor(shield/4), min +1)", handDtos.get(2).effectSummary());
        assertEquals("Deal 3 damage; apply STUN (1) if HP damage > 8", handDtos.get(3).effectSummary());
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
