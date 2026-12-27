package com.fanaz.tactical_combat.web;

import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.CardInstance;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.ElementalStance;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.MageDeckFactory;
import com.fanaz.tactical_combat.domain.MarkState;
import com.fanaz.tactical_combat.domain.StatusInstance;
import com.fanaz.tactical_combat.domain.StatusType;
import com.fanaz.tactical_combat.web.dto.CardDto;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatDtoMapperCardInfoTest {

    private CombatantState jugg;
    private CombatantState mage;
    private CombatantState buffer;
    private CombatantState boss;
    private CombatState state;

    @BeforeEach
    void setUp() {
        jugg = CombatantState.createJuggernaut("jugg");
        mage = CombatantState.createMage("mage");
        buffer = CombatantState.createBuffer("buffer");
        boss = CombatantState.createBoss("boss");
        state = new CombatState("card-info-test", boss, List.of(jugg, mage, buffer));
    }

    @Test
    void cardsIncludeKeywordExplanationsForBuffsDebuffsStacksAndFlags() {
        buffer.getHand().add(BufferDeckFactory.enfeeble(1));
        buffer.getHand().add(BufferDeckFactory.mark(1));
        jugg.getHand().add(JuggernautDeckFactory.tauntStance(1));
        jugg.getHand().add(JuggernautDeckFactory.riskyShield(1));
        mage.getHand().add(MageDeckFactory.combustionAura(1).withStance(ElementalStance.FREEZE));
        mage.getHand().add(MageDeckFactory.phoenixAsh(1).withStance(ElementalStance.ELECTRIC));

        CombatStateResponse dto = CombatDtoMapper.toResponse(state);

        CardDto enfeeble = dto.party().get(CombatRole.BUFFER).hand().get(0);
        assertNull(enfeeble.livePreview());
        assertTrue(enfeeble.keywordDetails().stream().anyMatch(k -> k.startsWith("Enfeeble:") && k.contains("25% less")));

        CardDto mark = dto.party().get(CombatRole.BUFFER).hand().get(1);
        assertTrue(mark.keywordDetails().stream().anyMatch(k -> k.startsWith("Mark:") && k.contains("2x")));

        CardDto taunt = dto.party().get(CombatRole.JUGGERNAUT).hand().get(0);
        assertTrue(taunt.keywordDetails().stream().anyMatch(k -> k.startsWith("Taunt:")));

        CardDto risky = dto.party().get(CombatRole.JUGGERNAUT).hand().get(1);
        assertTrue(risky.keywordDetails().stream().anyMatch(k -> k.startsWith("Risky Shield:")));

        CardDto auraFreeze = dto.party().get(CombatRole.MAGE).hand().get(0);
        assertTrue(auraFreeze.keywordDetails().stream().anyMatch(k -> k.startsWith("Combustion Aura:")));
        assertTrue(auraFreeze.keywordDetails().stream().anyMatch(k -> k.startsWith("Freeze:")));

        CardDto ashElectric = dto.party().get(CombatRole.MAGE).hand().get(1);
        assertNull(ashElectric.livePreview());
        assertTrue(ashElectric.keywordDetails().stream().anyMatch(k -> k.startsWith("Electric:")));
    }

    @Test
    void stackExplodeLivePreviewReflectsCurrentBossElementalStacks() {
        boss.putStatus(StatusInstance.ofStacks(StatusType.BURN, 5));     // floor(5 * 1.5) = 7
        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 5));   // >= 5 -> STUN
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 7)); // 7 / 3 = 2

        CardInstance burnExplode = MageDeckFactory.stackExplode(1).withStance(ElementalStance.BURN);
        CardInstance freezeExplode = MageDeckFactory.stackExplode(1).withStance(ElementalStance.FREEZE);
        CardInstance electricExplode = MageDeckFactory.stackExplode(1).withStance(ElementalStance.ELECTRIC);

        mage.getHand().addAll(List.of(burnExplode, freezeExplode, electricExplode));
        CombatStateResponse dto = CombatDtoMapper.toResponse(state);
        List<CardDto> hand = dto.party().get(CombatRole.MAGE).hand();

        assertEquals("Now: deals 7 true damage (from 5 BURN; resets BURN to 0)", hand.get(0).livePreview());
        assertEquals("Now: STUNS Boss (5/5 FREEZE; resets FREEZE to 0)", hand.get(1).livePreview());
        assertEquals("Now: +2 Energy & draw 2 cards (from 7 ELECTRIC; resets ELECTRIC to 0)", hand.get(2).livePreview());

        boss.putStatus(StatusInstance.ofStacks(StatusType.FREEZE, 4));
        CardDto freezeUnderThreshold = CombatDtoMapper.toResponse(state).party().get(CombatRole.MAGE).hand().get(1);
        assertEquals("Now: no Stun (4/5 FREEZE; resets FREEZE to 0)", freezeUnderThreshold.livePreview());
    }

    @Test
    void scalingAndMultiplierCardsShowExactLiveOutput() {
        // Discard Finisher: 3 explicit discards -> base 5 + 2*3 = 11; +3 Empower -> 14; Vulnerable -> floor(17.5) = 17; +4 Electric proc
        mage.incrementExplicitDiscardsThisTurn();
        mage.incrementExplicitDiscardsThisTurn();
        mage.incrementExplicitDiscardsThisTurn();
        mage.putStatus(StatusInstance.ofTimed(StatusType.EMPOWER, 3, 2));
        boss.putStatus(StatusInstance.ofStacks(StatusType.VULNERABLE, 1));
        boss.putStatus(StatusInstance.ofStacks(StatusType.ELECTRIC, 4));
        boss.putStatus(StatusInstance.ofStacks(StatusType.STRENGTH, 2)); // excluded from Energy Multiplier
        jugg.putStatus(StatusInstance.ofStacks(StatusType.ENFEEBLE, 1)); // excluded from Energy Multiplier
        jugg.getFlags().setTaunt(true);

        mage.getHand().add(MageDeckFactory.discardFinisher(1));
        mage.getHand().add(MageDeckFactory.energyMultiplier(1));

        // Shield Shatter: 12 shield -> +3 Empower
        jugg.setShield(12);
        jugg.getHand().add(JuggernautDeckFactory.shieldShatter(1));

        // Heavy Concussion: base 3, Jugg Enfeeble (-25%) + Boss Vulnerable (+25%) -> floor(3 * 1.25 * 0.75) = 2 HP dmg -> no STUN
        jugg.getHand().add(JuggernautDeckFactory.heavyConcussion(1));

        // Buffer Classic Strike with 2 Marks + Boss Vulnerable: floor(6 * 2 * 1.25) = 15 true damage override
        boss.setMarkState(new MarkState(2, 2));
        buffer.getHand().add(BufferDeckFactory.classicStrike(1));

        CombatStateResponse dto = CombatDtoMapper.toResponse(state);

        CardDto discardFinisher = dto.party().get(CombatRole.MAGE).hand().get(0);
        assertNotNull(discardFinisher.livePreview());
        assertTrue(discardFinisher.livePreview().contains("deals 17 damage"));
        assertTrue(discardFinisher.livePreview().contains("base 11 from 3 discards"));
        assertTrue(discardFinisher.livePreview().contains("+4 Electric proc"));

        // Unique active player statuses/flags: Boss(VULNERABLE, ELECTRIC, MARK) + Mage(EMPOWER) + Jugg(TAUNT) = 5 -> roundHalfUp(5/2) = +3 Energy
        CardDto energyMultiplier = dto.party().get(CombatRole.MAGE).hand().get(1);
        assertEquals("Now: +3 Energy (from 5 unique active player statuses/flags)", energyMultiplier.livePreview());

        CardDto shieldShatter = dto.party().get(CombatRole.JUGGERNAUT).hand().get(0);
        assertEquals("Now: consumes 12 shield -> +3 Empower", shieldShatter.livePreview());

        CardDto heavyConcussion = dto.party().get(CombatRole.JUGGERNAUT).hand().get(1);
        assertTrue(heavyConcussion.livePreview().contains("deals 2 damage"));
        assertTrue(heavyConcussion.livePreview().contains("no STUN"));

        CardDto bufferStrike = dto.party().get(CombatRole.BUFFER).hand().get(0);
        assertTrue(bufferStrike.livePreview().contains("deals 15 true damage"));
        assertTrue(bufferStrike.livePreview().contains("2-Mark 2x override"));

        // Boost Juggernaut Empower so Heavy Concussion exceeds 8 HP dmg -> triggers STUN
        jugg.removeStatus(StatusType.ENFEEBLE);
        jugg.putStatus(StatusInstance.ofTimed(StatusType.EMPOWER, 6, 2)); // (3 + 6) * 1.25 = 11 > 8
        CardDto stunnedConcussion = CombatDtoMapper.toResponse(state).party().get(CombatRole.JUGGERNAUT).hand().get(1);
        assertTrue(stunnedConcussion.livePreview().contains("deals 11 damage"));
        assertTrue(stunnedConcussion.livePreview().contains("triggers STUN"));
        assertFalse(stunnedConcussion.livePreview().contains("no STUN"));
    }
}
