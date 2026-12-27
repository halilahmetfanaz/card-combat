package com.fanaz.tactical_combat.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Factory for Mage's complete 28-card character deck:
 * - Batch 1: Burn Turner (x2), Freeze Turner (x2), Electric Turner (x2).
 * - Batch 2: Spark & Stack (x2), Stack Draw (x2), Combustion Aura (x2).
 * - Batch 3: Draw 2, Discard 1 (x3), Free Discard (x2), Phoenix Ash (x2),
 *   Hybrid Ward (x2), Mana Tap (x2), Heavy Cycle (x1).
 * - Batch 4: Energy Multiplier (x1), Lock Draw 4 (x1), Stack Explode (x1), Discard Finisher (x1).
 *
 * Elemental stance lives on stance-bearing cards (defaulting to BURN) and is switched
 * persistently in Mage's hand by the Turner cards.
 */
public final class MageDeckFactory {

    public static final int TURNER_COST = 0;

    public static final String BURN_TURNER_NAME = "Burn Turner";
    public static final int BURN_TURNER_COPIES = 2;

    public static final String FREEZE_TURNER_NAME = "Freeze Turner";
    public static final int FREEZE_TURNER_COPIES = 2;

    public static final String ELECTRIC_TURNER_NAME = "Electric Turner";
    public static final int ELECTRIC_TURNER_COPIES = 2;

    public static final String SPARK_AND_STACK_NAME = "Spark & Stack";
    public static final int SPARK_AND_STACK_COST = 1;
    public static final int SPARK_AND_STACK_DAMAGE = 3;
    public static final int SPARK_AND_STACK_STACKS = 2;
    public static final int SPARK_AND_STACK_COPIES = 2;

    public static final String STACK_DRAW_NAME = "Stack Draw";
    public static final int STACK_DRAW_COST = 1;
    public static final int STACK_DRAW_STACKS = 2;
    public static final int STACK_DRAW_DRAW_COUNT = 1;
    public static final int STACK_DRAW_COPIES = 2;

    public static final String COMBUSTION_AURA_NAME = "Combustion Aura";
    public static final int COMBUSTION_AURA_COST = 1;
    public static final int COMBUSTION_AURA_COPIES = 2;

    public static final String DRAW_2_DISCARD_1_NAME = "Draw 2, Discard 1";
    public static final int DRAW_2_DISCARD_1_COST = 1;
    public static final int DRAW_2_DISCARD_1_DRAW = 2;
    public static final int DRAW_2_DISCARD_1_DISCARD = 1;
    public static final int DRAW_2_DISCARD_1_COPIES = 3;

    public static final String FREE_DISCARD_NAME = "Free Discard";
    public static final int FREE_DISCARD_COST = 0;
    public static final int FREE_DISCARD_COUNT = 1;
    public static final int FREE_DISCARD_COPIES = 2;

    public static final String PHOENIX_ASH_NAME = "Phoenix Ash";
    public static final int PHOENIX_ASH_COST = -1;
    public static final int PHOENIX_ASH_STACKS = 1;
    public static final int PHOENIX_ASH_COPIES = 2;

    public static final String HYBRID_WARD_NAME = "Hybrid Ward";
    public static final int HYBRID_WARD_COST = 1;
    public static final int HYBRID_WARD_SHIELD = 4;
    public static final int HYBRID_WARD_ON_DISCARD_STACKS = 2;
    public static final int HYBRID_WARD_COPIES = 2;

    public static final String MANA_TAP_NAME = "Mana Tap";
    public static final int MANA_TAP_COST = 1;
    public static final int MANA_TAP_DISCARD = 1;
    public static final int MANA_TAP_COPIES = 2;

    public static final String HEAVY_CYCLE_NAME = "Heavy Cycle";
    public static final int HEAVY_CYCLE_COST = 2;
    public static final int HEAVY_CYCLE_DRAW = 4;
    public static final int HEAVY_CYCLE_DISCARD = 2;
    public static final int HEAVY_CYCLE_COPIES = 1;

    public static final String ENERGY_MULTIPLIER_NAME = "Energy Multiplier";
    public static final int ENERGY_MULTIPLIER_COST = 1;
    public static final int ENERGY_MULTIPLIER_COPIES = 1;

    public static final String LOCK_DRAW_4_NAME = "Lock Draw 4";
    public static final int LOCK_DRAW_4_COST = 1;
    public static final int LOCK_DRAW_4_DRAW = 4;
    public static final int LOCK_DRAW_4_LOCK = 1;
    public static final int LOCK_DRAW_4_COPIES = 1;

    public static final String STACK_EXPLODE_NAME = "Stack Explode";
    public static final int STACK_EXPLODE_COST = 2;
    public static final int STACK_EXPLODE_COPIES = 1;

    public static final String DISCARD_FINISHER_NAME = "Discard Finisher";
    public static final int DISCARD_FINISHER_COST = 2;
    public static final int DISCARD_FINISHER_BASE_DAMAGE = 5;
    public static final int DISCARD_FINISHER_DAMAGE_PER_DISCARD = 2;
    public static final int DISCARD_FINISHER_COPIES = 1;

    private MageDeckFactory() {
    }

    public static CardInstance burnTurner(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-burn-turner-" + copyIndex,
                BURN_TURNER_NAME,
                CombatRole.MAGE,
                TURNER_COST,
                Set.of(),
                new EffectSpec.SwitchStance(ElementalStance.BURN),
                null
        );
    }

    public static CardInstance freezeTurner(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-freeze-turner-" + copyIndex,
                FREEZE_TURNER_NAME,
                CombatRole.MAGE,
                TURNER_COST,
                Set.of(),
                new EffectSpec.SwitchStance(ElementalStance.FREEZE),
                null
        );
    }

    public static CardInstance electricTurner(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-electric-turner-" + copyIndex,
                ELECTRIC_TURNER_NAME,
                CombatRole.MAGE,
                TURNER_COST,
                Set.of(),
                new EffectSpec.SwitchStance(ElementalStance.ELECTRIC),
                null
        );
    }

    public static CardInstance sparkAndStack(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-spark-and-stack-" + copyIndex,
                SPARK_AND_STACK_NAME,
                CombatRole.MAGE,
                SPARK_AND_STACK_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.DealDamage.normal(SPARK_AND_STACK_DAMAGE),
                        new EffectSpec.ApplyActiveStanceStacks(SPARK_AND_STACK_STACKS)
                )),
                null,
                ElementalStance.BURN
        );
    }

    public static CardInstance stackDraw(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-stack-draw-" + copyIndex,
                STACK_DRAW_NAME,
                CombatRole.MAGE,
                STACK_DRAW_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        new EffectSpec.ApplyActiveStanceStacks(STACK_DRAW_STACKS),
                        EffectSpec.DrawCards.self(STACK_DRAW_DRAW_COUNT)
                )),
                null,
                ElementalStance.BURN
        );
    }

    public static CardInstance combustionAura(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-combustion-aura-" + copyIndex,
                COMBUSTION_AURA_NAME,
                CombatRole.MAGE,
                COMBUSTION_AURA_COST,
                Set.of(),
                EffectSpec.ApplyStatus.selfRefresh(StatusType.COMBUSTION_AURA, 1),
                null,
                ElementalStance.BURN
        );
    }

    public static CardInstance draw2Discard1(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-draw-2-discard-1-" + copyIndex,
                DRAW_2_DISCARD_1_NAME,
                CombatRole.MAGE,
                DRAW_2_DISCARD_1_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.DrawCards.self(DRAW_2_DISCARD_1_DRAW),
                        EffectSpec.DiscardCards.standard(DRAW_2_DISCARD_1_DISCARD)
                )),
                null
        );
    }

    public static CardInstance freeDiscard(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-free-discard-" + copyIndex,
                FREE_DISCARD_NAME,
                CombatRole.MAGE,
                FREE_DISCARD_COST,
                Set.of(),
                EffectSpec.DiscardCards.standard(FREE_DISCARD_COUNT),
                null
        );
    }

    public static CardInstance phoenixAsh(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-phoenix-ash-" + copyIndex,
                PHOENIX_ASH_NAME,
                CombatRole.MAGE,
                PHOENIX_ASH_COST,
                Set.of(CardTag.UNPLAYABLE, CardTag.DISCARD_TRIGGER),
                EffectSpec.None.INSTANCE,
                new EffectSpec.Composite(List.of(
                        EffectSpec.ReturnDiscardedCardToTopOfDrawPile.INSTANCE,
                        new EffectSpec.ApplyActiveStanceStacks(PHOENIX_ASH_STACKS)
                )),
                ElementalStance.BURN
        );
    }

    public static CardInstance hybridWard(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-hybrid-ward-" + copyIndex,
                HYBRID_WARD_NAME,
                CombatRole.MAGE,
                HYBRID_WARD_COST,
                Set.of(CardTag.DISCARD_TRIGGER),
                EffectSpec.GainShield.self(HYBRID_WARD_SHIELD),
                new EffectSpec.Composite(List.of(
                        EffectSpec.GainShield.self(HYBRID_WARD_SHIELD),
                        new EffectSpec.ApplyActiveStanceStacks(HYBRID_WARD_ON_DISCARD_STACKS)
                )),
                ElementalStance.BURN
        );
    }

    public static CardInstance manaTap(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-mana-tap-" + copyIndex,
                MANA_TAP_NAME,
                CombatRole.MAGE,
                MANA_TAP_COST,
                Set.of(),
                EffectSpec.DiscardCards.withCostEnergyRefund(MANA_TAP_DISCARD),
                null
        );
    }

    public static CardInstance heavyCycle(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-heavy-cycle-" + copyIndex,
                HEAVY_CYCLE_NAME,
                CombatRole.MAGE,
                HEAVY_CYCLE_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.DrawCards.self(HEAVY_CYCLE_DRAW),
                        EffectSpec.DiscardCards.standard(HEAVY_CYCLE_DISCARD)
                )),
                null
        );
    }

    public static CardInstance energyMultiplier(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-energy-multiplier-" + copyIndex,
                ENERGY_MULTIPLIER_NAME,
                CombatRole.MAGE,
                ENERGY_MULTIPLIER_COST,
                Set.of(),
                EffectSpec.MultiplyEnergyFromStatuses.INSTANCE,
                null
        );
    }

    public static CardInstance lockDraw4(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-lock-draw-4-" + copyIndex,
                LOCK_DRAW_4_NAME,
                CombatRole.MAGE,
                LOCK_DRAW_4_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        EffectSpec.DrawCards.self(LOCK_DRAW_4_DRAW),
                        new EffectSpec.LockCards(LOCK_DRAW_4_LOCK)
                )),
                null
        );
    }

    public static CardInstance stackExplode(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-stack-explode-" + copyIndex,
                STACK_EXPLODE_NAME,
                CombatRole.MAGE,
                STACK_EXPLODE_COST,
                Set.of(),
                EffectSpec.StackExplode.INSTANCE,
                null,
                ElementalStance.BURN
        );
    }

    public static CardInstance discardFinisher(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "mage-discard-finisher-" + copyIndex,
                DISCARD_FINISHER_NAME,
                CombatRole.MAGE,
                DISCARD_FINISHER_COST,
                Set.of(),
                new EffectSpec.DiscardFinisher(DISCARD_FINISHER_BASE_DAMAGE, DISCARD_FINISHER_DAMAGE_PER_DISCARD),
                null
        );
    }

    public static List<CardInstance> createDeck() {
        List<CardInstance> deck = new ArrayList<>();
        for (int i = 1; i <= BURN_TURNER_COPIES; i++) {
            deck.add(burnTurner(i));
        }
        for (int i = 1; i <= FREEZE_TURNER_COPIES; i++) {
            deck.add(freezeTurner(i));
        }
        for (int i = 1; i <= ELECTRIC_TURNER_COPIES; i++) {
            deck.add(electricTurner(i));
        }
        for (int i = 1; i <= SPARK_AND_STACK_COPIES; i++) {
            deck.add(sparkAndStack(i));
        }
        for (int i = 1; i <= STACK_DRAW_COPIES; i++) {
            deck.add(stackDraw(i));
        }
        for (int i = 1; i <= COMBUSTION_AURA_COPIES; i++) {
            deck.add(combustionAura(i));
        }
        for (int i = 1; i <= DRAW_2_DISCARD_1_COPIES; i++) {
            deck.add(draw2Discard1(i));
        }
        for (int i = 1; i <= FREE_DISCARD_COPIES; i++) {
            deck.add(freeDiscard(i));
        }
        for (int i = 1; i <= PHOENIX_ASH_COPIES; i++) {
            deck.add(phoenixAsh(i));
        }
        for (int i = 1; i <= HYBRID_WARD_COPIES; i++) {
            deck.add(hybridWard(i));
        }
        for (int i = 1; i <= MANA_TAP_COPIES; i++) {
            deck.add(manaTap(i));
        }
        for (int i = 1; i <= HEAVY_CYCLE_COPIES; i++) {
            deck.add(heavyCycle(i));
        }
        for (int i = 1; i <= ENERGY_MULTIPLIER_COPIES; i++) {
            deck.add(energyMultiplier(i));
        }
        for (int i = 1; i <= LOCK_DRAW_4_COPIES; i++) {
            deck.add(lockDraw4(i));
        }
        for (int i = 1; i <= STACK_EXPLODE_COPIES; i++) {
            deck.add(stackExplode(i));
        }
        for (int i = 1; i <= DISCARD_FINISHER_COPIES; i++) {
            deck.add(discardFinisher(i));
        }
        return deck;
    }

    private static void validateCopyIndex(int copyIndex) {
        if (copyIndex <= 0) {
            throw new IllegalArgumentException("copyIndex must be positive");
        }
    }
}
