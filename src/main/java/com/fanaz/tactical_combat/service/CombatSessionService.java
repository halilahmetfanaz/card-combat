package com.fanaz.tactical_combat.service;

import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.domain.CombatantState;
import com.fanaz.tactical_combat.domain.DeckHandler;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.MageDeckFactory;
import com.fanaz.tactical_combat.domain.TurnPhase;
import com.fanaz.tactical_combat.engine.BossAiPlanner;
import com.fanaz.tactical_combat.engine.CombatEngine;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory combat session manager delegating all gameplay rules to CombatEngine.
 */
@Service
public class CombatSessionService {

    private final Map<String, SessionEntry> sessions = new ConcurrentHashMap<>();

    private record SessionEntry(CombatState state, CombatEngine engine) {
    }

    public CombatState startCombat(Long seed) {
        String sessionId = UUID.randomUUID().toString();
        long resolvedSeed = (seed != null) ? seed : new Random().nextLong();

        DeckHandler deckHandler = new DeckHandler(new Random(resolvedSeed));
        BossAiPlanner bossAiPlanner = new BossAiPlanner(new Random(resolvedSeed ^ 0x9E3779B97F4A7C15L));
        CombatEngine engine = new CombatEngine(deckHandler, bossAiPlanner);

        CombatantState juggernaut = CombatantState.createJuggernaut("juggernaut");
        CombatantState mage = CombatantState.createMage("mage");
        CombatantState buffer = CombatantState.createBuffer("buffer");
        CombatantState boss = CombatantState.createBoss("boss");

        juggernaut.getDrawPile().addAll(JuggernautDeckFactory.createDeck());
        mage.getDrawPile().addAll(MageDeckFactory.createDeck());
        buffer.getDrawPile().addAll(BufferDeckFactory.createDeck());

        deckHandler.shuffleDrawPile(juggernaut);
        deckHandler.shuffleDrawPile(mage);
        deckHandler.shuffleDrawPile(buffer);

        CombatState state = new CombatState(sessionId, boss, List.of(juggernaut, mage, buffer));
        engine.startCombat(state);

        sessions.put(sessionId, new SessionEntry(state, engine));
        return state;
    }

    public CombatState getCombat(String sessionId) {
        return getEntry(sessionId).state();
    }

    public CombatState playCard(String sessionId, CombatRole optionalActorRole, String cardId, CombatRole targetRole) {
        SessionEntry entry = getEntry(sessionId);
        synchronized (entry) {
            CombatState state = entry.state();
            CombatRole activeActor = resolveAndValidateActor(state, optionalActorRole);
            entry.engine().executePlayCard(state, activeActor, cardId, targetRole);
            return state;
        }
    }

    public CombatState discardCards(String sessionId, CombatRole optionalActorRole, List<String> cardIds) {
        SessionEntry entry = getEntry(sessionId);
        synchronized (entry) {
            CombatState state = entry.state();
            CombatRole activeActor = resolveAndValidateActor(state, optionalActorRole);
            entry.engine().resolvePendingDiscard(state, activeActor, cardIds);
            return state;
        }
    }

    public CombatState lockCards(String sessionId, CombatRole optionalActorRole, List<String> cardIds) {
        SessionEntry entry = getEntry(sessionId);
        synchronized (entry) {
            CombatState state = entry.state();
            CombatRole activeActor = resolveAndValidateActor(state, optionalActorRole);
            entry.engine().resolvePendingLock(state, activeActor, cardIds);
            return state;
        }
    }

    public CombatState endTurn(String sessionId, CombatRole optionalActorRole) {
        SessionEntry entry = getEntry(sessionId);
        synchronized (entry) {
            CombatState state = entry.state();
            CombatEngine engine = entry.engine();

            CombatRole activeActor = resolveAndValidateActor(state, optionalActorRole);
            engine.endTurn(state, activeActor);

            if (state.getPhase() == TurnPhase.BOSS_TURN && !engine.isCombatFinished(state)) {
                engine.resolveBossTurn(state);
            }
            return state;
        }
    }

    private SessionEntry getEntry(String sessionId) {
        SessionEntry entry = sessions.get(sessionId);
        if (entry == null) {
            throw new CombatSessionNotFoundException(sessionId);
        }
        return entry;
    }

    private CombatRole resolveAndValidateActor(CombatState state, CombatRole optionalActorRole) {
        if (state.getPhase() == TurnPhase.VICTORY || state.getPhase() == TurnPhase.DEFEAT) {
            throw new IllegalStateException("Combat is already finished: " + state.getPhase());
        }
        CombatRole activeActor = state.getActiveActorRole();
        if (activeActor == null || !activeActor.isHero()) {
            throw new IllegalStateException("No hero is currently active (phase: " + state.getPhase() + ")");
        }
        if (optionalActorRole != null && optionalActorRole != activeActor) {
            throw new IllegalStateException("It is currently " + activeActor + "'s turn, not " + optionalActorRole);
        }
        return activeActor;
    }
}
