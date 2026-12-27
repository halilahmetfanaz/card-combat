package com.fanaz.tactical_combat.web;

import com.fanaz.tactical_combat.domain.BufferDeckFactory;
import com.fanaz.tactical_combat.domain.JuggernautDeckFactory;
import com.fanaz.tactical_combat.domain.MageDeckFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CombatControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void fullRestCombatFlowStartPlayCardEndTurnAutoBossAndStateGets() throws Exception {
        // 1. POST /combat/start with deterministic seed (Turn 1 starts on BUFFER)
        MvcResult startResult = mockMvc.perform(post("/combat/start")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seed\": 42}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionId", not(emptyOrNullString())))
                .andExpect(jsonPath("$.turnNumber").value(1))
                .andExpect(jsonPath("$.phase").value("BUFFER_TURN"))
                .andExpect(jsonPath("$.activeActorRole").value("BUFFER"))
                .andExpect(jsonPath("$.boss.hp").value(430))
                .andExpect(jsonPath("$.boss.currentIntent.actionType").value("SINGLE_ATTACK"))
                .andExpect(jsonPath("$.party.BUFFER.energy").value(3))
                .andExpect(jsonPath("$.party.BUFFER.hand", hasSize(4)))
                .andExpect(jsonPath("$.party.BUFFER.drawPileSize").value(BufferDeckFactory.createDeck().size() - 4))
                .andReturn();

        String startJson = startResult.getResponse().getContentAsString();
        String sessionId = JsonPath.read(startJson, "$.sessionId");
        String firstCardId = JsonPath.read(startJson, "$.party.BUFFER.hand[0].id");
        String firstCardName = JsonPath.read(startJson, "$.party.BUFFER.hand[0].name");
        int firstCardCost = JsonPath.read(startJson, "$.party.BUFFER.hand[0].cost");
        boolean isTacticalOrder = BufferDeckFactory.TACTICAL_ORDER_NAME.equals(firstCardName);
        int expectedEnergyAfterPlay = 3 - firstCardCost + (isTacticalOrder ? 1 : 0);
        int expectedHandAfterPlay = isTacticalOrder ? 4 : 3;

        // 2. GET /combat/{id} and GET /combat/{id}/log
        mockMvc.perform(get("/combat/{id}", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(sessionId))
                .andExpect(jsonPath("$.phase").value("BUFFER_TURN"));

        mockMvc.perform(get("/combat/{id}/log", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(sessionId))
                .andExpect(jsonPath("$.combatLog", not(empty())));

        // 3. POST /combat/{id}/play-card (actorRole inferred from activeActorRole)
        mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardId\": \"" + firstCardId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.party.BUFFER.energy").value(expectedEnergyAfterPlay))
                .andExpect(jsonPath("$.party.BUFFER.hand", hasSize(expectedHandAfterPlay)))
                .andExpect(jsonPath("$.party.BUFFER.discardPileSize").value(1));

        // 4. POST /combat/{id}/end-turn through BUFFER -> JUGGERNAUT -> MAGE -> auto Boss -> Turn 2
        mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phase").value("JUGGERNAUT_TURN"))
                .andExpect(jsonPath("$.activeActorRole").value("JUGGERNAUT"))
                .andExpect(jsonPath("$.party.JUGGERNAUT.hand", hasSize(4)));

        mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phase").value("MAGE_TURN"))
                .andExpect(jsonPath("$.activeActorRole").value("MAGE"))
                .andExpect(jsonPath("$.party.MAGE.hand", hasSize(Math.min(4, MageDeckFactory.createDeck().size()))));

        mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.turnNumber").value(2))
                .andExpect(jsonPath("$.phase").value("BUFFER_TURN"))
                .andExpect(jsonPath("$.activeActorRole").value("BUFFER"))
                .andExpect(jsonPath("$.combatLog", hasItem(containsString("BOSS ended turn"))));
    }

    @Test
    void errorDtosReturnProperHttpStatuses() throws Exception {
        // 404 for unknown session
        mockMvc.perform(get("/combat/non-existent-id"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.path").value("/combat/non-existent-id"));

        // Start a session (no body)
        MvcResult startResult = mockMvc.perform(post("/combat/start"))
                .andExpect(status().isCreated())
                .andReturn();
        String sessionId = JsonPath.read(startResult.getResponse().getContentAsString(), "$.sessionId");

        // 400 validation error for blank cardId
        mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardId\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // 400 for card not in hand
        mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardId\": \"missing-card\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // 409 conflict for wrong optional actorRole
        mockMvc.perform(post("/combat/{id}/end-turn", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actorRole\": \"MAGE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // 409 conflict for POST /discard when no pending discard exists
        mockMvc.perform(post("/combat/{id}/discard", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardIds\": [\"any-id\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // 400 validation error for POST /discard with null cardIds
        mockMvc.perform(post("/combat/{id}/discard", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // 409 conflict for POST /lock when no pending lock exists
        mockMvc.perform(post("/combat/{id}/lock", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardIds\": [\"any-id\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // 400 validation error for POST /lock with null cardIds
        mockMvc.perform(post("/combat/{id}/lock", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void restDiscardEndpointResolvesPendingDiscardAndBlocksEndTurnUntilResolved() throws Exception {
        // Start with seed 42 and advance Juggernaut -> Mage until Mage draws a discard card
        MvcResult startResult = mockMvc.perform(post("/combat/start")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seed\": 42}"))
                .andExpect(status().isCreated())
                .andReturn();
        String sessionId = JsonPath.read(startResult.getResponse().getContentAsString(), "$.sessionId");

        // Advance to Mage's turn (end Buffer -> Juggernaut turns)
        mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeActorRole").value("JUGGERNAUT"));
        String stateJson = mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeActorRole").value("MAGE"))
                .andReturn().getResponse().getContentAsString();

        // Find a discard card in Mage's hand across at most a few turns
        String discardTriggerCardId = null;
        for (int attempt = 0; attempt < 5 && discardTriggerCardId == null; attempt++) {
            java.util.List<String> ids = JsonPath.read(stateJson, "$.party.MAGE.hand[*].id");
            java.util.List<String> names = JsonPath.read(stateJson, "$.party.MAGE.hand[*].name");
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                if (MageDeckFactory.DRAW_2_DISCARD_1_NAME.equals(name)
                        || MageDeckFactory.FREE_DISCARD_NAME.equals(name)
                        || MageDeckFactory.MANA_TAP_NAME.equals(name)
                        || MageDeckFactory.HEAVY_CYCLE_NAME.equals(name)) {
                    discardTriggerCardId = ids.get(i);
                    break;
                }
            }
            if (discardTriggerCardId == null) {
                // End Mage -> Buffer (auto Boss) -> Juggernaut -> Mage
                mockMvc.perform(post("/combat/{id}/end-turn", sessionId)).andExpect(status().isOk());
                mockMvc.perform(post("/combat/{id}/end-turn", sessionId)).andExpect(status().isOk());
                stateJson = mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString();
            }
        }
        org.junit.jupiter.api.Assertions.assertNotNull(discardTriggerCardId, "Mage should draw a discard card");

        // Play the discard card -> pendingDiscard must be populated
        String afterPlayJson = mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardId\": \"" + discardTriggerCardId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingDiscard.actorRole").value("MAGE"))
                .andExpect(jsonPath("$.pendingDiscard.requiredCount", greaterThanOrEqualTo(1)))
                .andReturn().getResponse().getContentAsString();

        // End-turn must be blocked (409) until pendingDiscard is resolved
        mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // Resolve via POST /combat/{id}/discard -> pendingDiscard clears to null
        int requiredCount = JsonPath.read(afterPlayJson, "$.pendingDiscard.requiredCount");
        java.util.List<String> handIds = JsonPath.read(afterPlayJson, "$.party.MAGE.hand[*].id");
        String cardIdsJson = handIds.subList(0, requiredCount).stream()
                .map(id -> "\"" + id + "\"")
                .reduce((a, b) -> a + "," + b)
                .orElse("");

        mockMvc.perform(post("/combat/{id}/discard", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardIds\": [" + cardIdsJson + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingDiscard").value(nullValue()));

        // End-turn succeeds once resolved
        mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeActorRole").value("BUFFER"));
    }
}
