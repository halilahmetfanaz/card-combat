package com.fanaz.tactical_combat.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Factory for Buffer's complete 18-card character deck as specified in CONTEXT.md Section 8.A:
 * Classic Strike (x3), Field Medic (x3), Mark (x2), Tactical Order (x2),
 * Empower (x2), Enfeeble (x2), Turn Order (x1), Armor Piercer (x1),
 * Corrosive Blast (x1), Pocket Sand (x1).
 */
public final class BufferDeckFactory {

    public static final String CLASSIC_STRIKE_NAME = "Classic Strike";
    public static final int CLASSIC_STRIKE_COST = 1;
    public static final int CLASSIC_STRIKE_DAMAGE = 6;
    public static final int CLASSIC_STRIKE_COPIES = 3;

    public static final String FIELD_MEDIC_NAME = "Field Medic";
    public static final int FIELD_MEDIC_COST = 1;
    public static final int FIELD_MEDIC_HEAL = 4;
    public static final int FIELD_MEDIC_COPIES = 3;

    public static final String MARK_NAME = "Mark";
    public static final int MARK_COST = 1;
    public static final int MARK_COPIES = 2;

    public static final String TACTICAL_ORDER_NAME = "Tactical Order";
    public static final int TACTICAL_ORDER_COST = 1;
    public static final int TACTICAL_ORDER_ENERGY = 1;
    public static final int TACTICAL_ORDER_DRAW = 1;
    public static final int TACTICAL_ORDER_COPIES = 2;

    public static final String EMPOWER_NAME = "Empower";
    public static final int EMPOWER_COST = 1;
    public static final int EMPOWER_FLAT_BONUS = 3;
    public static final int EMPOWER_COPIES = 2;

    public static final String ENFEEBLE_NAME = "Enfeeble";
    public static final int ENFEEBLE_COST = 1;
    public static final int ENFEEBLE_STACKS = 2;
    public static final int ENFEEBLE_COPIES = 2;

    public static final String ARMOR_PIERCER_NAME = "Armor Piercer";
    public static final int ARMOR_PIERCER_COST = 1;
    public static final int ARMOR_PIERCER_COPIES = 1;

    public static final String CORROSIVE_BLAST_NAME = "Corrosive Blast";
    public static final int CORROSIVE_BLAST_COST = 1;
    public static final int CORROSIVE_BLAST_SHRED = 8;
    public static final int CORROSIVE_BLAST_COPIES = 1;

    public static final String POCKET_SAND_NAME = "Pocket Sand";
    public static final int POCKET_SAND_COST = 0;
    public static final int POCKET_SAND_STACKS = 1;
    public static final int POCKET_SAND_COPIES = 1;

    public static final String TURN_ORDER_NAME = "Turn Order";
    public static final int TURN_ORDER_COST = 1;
    public static final int TURN_ORDER_COPIES = 1;

    private BufferDeckFactory() {
    }

    public static CardInstance classicStrike(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-classic-strike-" + copyIndex,
                CLASSIC_STRIKE_NAME,
                CombatRole.BUFFER,
                CLASSIC_STRIKE_COST,
                Set.of(),
                EffectSpec.DealDamage.normal(CLASSIC_STRIKE_DAMAGE),
                null
        );
    }

    public static CardInstance fieldMedic(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-field-medic-" + copyIndex,
                FIELD_MEDIC_NAME,
                CombatRole.BUFFER,
                FIELD_MEDIC_COST,
                Set.of(),
                new EffectSpec.Heal(FIELD_MEDIC_HEAL),
                null
        );
    }

    public static CardInstance mark(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-mark-" + copyIndex,
                MARK_NAME,
                CombatRole.BUFFER,
                MARK_COST,
                Set.of(),
                EffectSpec.ApplyMark.single(),
                null
        );
    }

    public static CardInstance tacticalOrder(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-tactical-order-" + copyIndex,
                TACTICAL_ORDER_NAME,
                CombatRole.BUFFER,
                TACTICAL_ORDER_COST,
                Set.of(),
                new EffectSpec.Composite(List.of(
                        new EffectSpec.GrantEnergy(TACTICAL_ORDER_ENERGY),
                        new EffectSpec.DrawCards(TACTICAL_ORDER_DRAW)
                )),
                null
        );
    }

    public static CardInstance empower(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-empower-" + copyIndex,
                EMPOWER_NAME,
                CombatRole.BUFFER,
                EMPOWER_COST,
                Set.of(),
                new EffectSpec.ApplyEmpower(EMPOWER_FLAT_BONUS),
                null
        );
    }

    public static CardInstance enfeeble(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-enfeeble-" + copyIndex,
                ENFEEBLE_NAME,
                CombatRole.BUFFER,
                ENFEEBLE_COST,
                Set.of(),
                EffectSpec.ApplyStatus.refresh(StatusType.ENFEEBLE, ENFEEBLE_STACKS),
                null
        );
    }

    public static CardInstance armorPiercer(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-armor-piercer-" + copyIndex,
                ARMOR_PIERCER_NAME,
                CombatRole.BUFFER,
                ARMOR_PIERCER_COST,
                Set.of(),
                EffectSpec.ApplyStatus.refresh(StatusType.ARMOR_PIERCED, 1),
                null
        );
    }

    public static CardInstance corrosiveBlast(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-corrosive-blast-" + copyIndex,
                CORROSIVE_BLAST_NAME,
                CombatRole.BUFFER,
                CORROSIVE_BLAST_COST,
                Set.of(),
                new EffectSpec.ShredShield(CORROSIVE_BLAST_SHRED),
                null
        );
    }

    public static CardInstance pocketSand(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-pocket-sand-" + copyIndex,
                POCKET_SAND_NAME,
                CombatRole.BUFFER,
                POCKET_SAND_COST,
                Set.of(),
                EffectSpec.ApplyStatus.add(StatusType.MISS_CHANCE, POCKET_SAND_STACKS),
                null
        );
    }

    public static CardInstance turnOrder(int copyIndex) {
        validateCopyIndex(copyIndex);
        return new CardInstance(
                "buffer-turn-order-" + copyIndex,
                TURN_ORDER_NAME,
                CombatRole.BUFFER,
                TURN_ORDER_COST,
                Set.of(),
                EffectSpec.QueueBonusTurn.single(),
                null
        );
    }

    public static List<CardInstance> createDeck() {
        List<CardInstance> deck = new ArrayList<>();
        for (int i = 1; i <= CLASSIC_STRIKE_COPIES; i++) {
            deck.add(classicStrike(i));
        }
        for (int i = 1; i <= FIELD_MEDIC_COPIES; i++) {
            deck.add(fieldMedic(i));
        }
        for (int i = 1; i <= MARK_COPIES; i++) {
            deck.add(mark(i));
        }
        for (int i = 1; i <= TACTICAL_ORDER_COPIES; i++) {
            deck.add(tacticalOrder(i));
        }
        for (int i = 1; i <= EMPOWER_COPIES; i++) {
            deck.add(empower(i));
        }
        for (int i = 1; i <= ENFEEBLE_COPIES; i++) {
            deck.add(enfeeble(i));
        }
        for (int i = 1; i <= ARMOR_PIERCER_COPIES; i++) {
            deck.add(armorPiercer(i));
        }
        for (int i = 1; i <= CORROSIVE_BLAST_COPIES; i++) {
            deck.add(corrosiveBlast(i));
        }
        for (int i = 1; i <= POCKET_SAND_COPIES; i++) {
            deck.add(pocketSand(i));
        }
        for (int i = 1; i <= TURN_ORDER_COPIES; i++) {
            deck.add(turnOrder(i));
        }
        return deck;
    }

    private static void validateCopyIndex(int copyIndex) {
        if (copyIndex <= 0) {
            throw new IllegalArgumentException("copyIndex must be positive");
        }
    }
}
