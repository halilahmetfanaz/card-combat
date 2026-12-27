package com.fanaz.tactical_combat.web;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RestEndToEndTraceTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void completeHttpAndEngineTraceUntilCombatEndPlusErrorDtos() throws Exception {
        System.out.println("=== FULL HTTP + ENGINE E2E TRACE START ===");

        // 1. Start session over HTTP
        MvcResult startRes = mockMvc.perform(post("/combat/start")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seed\": 101}"))
                .andExpect(status().isCreated())
                .andReturn();

        String stateJson = startRes.getResponse().getContentAsString();
        String sessionId = JsonPath.read(stateJson, "$.sessionId");
        System.out.printf("POST /combat/start -> HTTP %d | sessionId=%s%n",
                startRes.getResponse().getStatus(), sessionId);
        printHttpSnapshot("Initial State", stateJson);

        // 2. Verify GET /combat/{id} & GET /combat/{id}/log
        MvcResult getRes = mockMvc.perform(get("/combat/{id}", sessionId))
                .andExpect(status().isOk())
                .andReturn();
        MvcResult logRes = mockMvc.perform(get("/combat/{id}/log", sessionId))
                .andExpect(status().isOk())
                .andReturn();
        System.out.printf("GET /combat/%s -> HTTP %d | GET /log -> HTTP %d (entries=%d)%n",
                sessionId,
                getRes.getResponse().getStatus(),
                logRes.getResponse().getStatus(),
                ((List<?>) JsonPath.read(logRes.getResponse().getContentAsString(), "$.combatLog")).size());

        // 3. Verify Error DTOs mid-combat
        System.out.println("\n--- Error DTO Checks ---");
        checkError("GET unknown session (404)",
                mockMvc.perform(get("/combat/does-not-exist")).andReturn(), 404);
        checkError("POST blank cardId (400)",
                mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardId\": \"\"}")).andReturn(), 400);
        checkError("POST missing cardId in hand (400)",
                mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardId\": \"no-such-card\"}")).andReturn(), 400);
        checkError("POST malformed JSON (400)",
                mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad-json")).andReturn(), 400);
        checkError("POST wrong actorRole on end-turn (409)",
                mockMvc.perform(post("/combat/{id}/end-turn", sessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actorRole\": \"MAGE\"}")).andReturn(), 409);

        // 4. Play full combat loop strictly via HTTP (/play-card + /end-turn) until VICTORY or DEFEAT
        System.out.println("\n--- Full HTTP Turn Loop ---");
        int safetySteps = 0;
        int lastLoggedTurn = 0;
        boolean verifiedInsufficientEnergy = false;

        while (safetySteps++ < 150) {
            String phase = JsonPath.read(stateJson, "$.phase");
            if ("VICTORY".equals(phase) || "DEFEAT".equals(phase)) {
                break;
            }

            int turnNumber = JsonPath.read(stateJson, "$.turnNumber");
            String activeActor = JsonPath.read(stateJson, "$.activeActorRole");
            if (turnNumber != lastLoggedTurn) {
                lastLoggedTurn = turnNumber;
                printHttpSnapshot("Turn " + turnNumber + " Start", stateJson);
            }

            // Play up to 3 affordable playable cards
            for (int plays = 0; plays < 3; plays++) {
                phase = JsonPath.read(stateJson, "$.phase");
                if ("VICTORY".equals(phase) || "DEFEAT".equals(phase)) {
                    break;
                }
                int energy = JsonPath.read(stateJson, "$.party." + activeActor + ".energy");
                List<String> handIds = JsonPath.read(stateJson, "$.party." + activeActor + ".hand[*].id");
                List<Integer> handCosts = JsonPath.read(stateJson, "$.party." + activeActor + ".hand[*].cost");
                List<Boolean> handPlayable = JsonPath.read(stateJson, "$.party." + activeActor + ".hand[*].playable");
                String affordableCardId = null;
                for (int i = 0; i < handIds.size(); i++) {
                    if (Boolean.TRUE.equals(handPlayable.get(i)) && handCosts.get(i) <= energy) {
                        affordableCardId = handIds.get(i);
                        break;
                    }
                }
                if (affordableCardId == null) {
                    break;
                }

                MvcResult playRes = mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"cardId\": \"" + affordableCardId + "\"}"))
                        .andExpect(status().isOk())
                        .andReturn();
                stateJson = playRes.getResponse().getContentAsString();

                // If the played card created a pending discard choice, resolve it via POST /combat/{id}/discard
                Object pendingDiscard = JsonPath.read(stateJson, "$.pendingDiscard");
                if (pendingDiscard != null) {
                    int requiredCount = JsonPath.read(stateJson, "$.pendingDiscard.requiredCount");
                    List<String> currentHandIds = JsonPath.read(stateJson, "$.party." + activeActor + ".hand[*].id");
                    List<String> chosenIds = currentHandIds.subList(0, requiredCount);
                    String cardIdsJson = chosenIds.stream()
                            .map(id -> "\"" + id + "\"")
                            .reduce((a, b) -> a + "," + b)
                            .orElse("");
                    MvcResult discardRes = mockMvc.perform(post("/combat/{id}/discard", sessionId)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"cardIds\": [" + cardIdsJson + "]}"))
                            .andExpect(status().isOk())
                            .andReturn();
                    stateJson = discardRes.getResponse().getContentAsString();
                }

                // If the played card created a pending lock choice, resolve it via POST /combat/{id}/lock
                Object pendingLock = JsonPath.read(stateJson, "$.pendingLock");
                if (pendingLock != null) {
                    int requiredCount = JsonPath.read(stateJson, "$.pendingLock.requiredCount");
                    List<String> currentHandIds = JsonPath.read(stateJson, "$.party." + activeActor + ".hand[*].id");
                    List<Boolean> currentHandPlayable = JsonPath.read(stateJson, "$.party." + activeActor + ".hand[*].playable");
                    java.util.List<String> chosenLockIds = new java.util.ArrayList<>();
                    for (int i = 0; i < currentHandIds.size() && chosenLockIds.size() < requiredCount; i++) {
                        if (Boolean.TRUE.equals(currentHandPlayable.get(i))) {
                            chosenLockIds.add(currentHandIds.get(i));
                        }
                    }
                    String lockIdsJson = chosenLockIds.stream()
                            .map(id -> "\"" + id + "\"")
                            .reduce((a, b) -> a + "," + b)
                            .orElse("");
                    MvcResult lockRes = mockMvc.perform(post("/combat/{id}/lock", sessionId)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"cardIds\": [" + lockIdsJson + "]}"))
                            .andExpect(status().isOk())
                            .andReturn();
                    stateJson = lockRes.getResponse().getContentAsString();
                }
            }

            // Once on Turn 1 Juggernaut at 0 energy with 1 card left in hand, verify 409 insufficient energy
            phase = JsonPath.read(stateJson, "$.phase");
            if (!verifiedInsufficientEnergy && !"VICTORY".equals(phase) && !"DEFEAT".equals(phase)) {
                List<String> remainingIds = JsonPath.read(stateJson, "$.party." + activeActor + ".hand[*].id");
                int energy = JsonPath.read(stateJson, "$.party." + activeActor + ".energy");
                if (energy == 0 && !remainingIds.isEmpty()) {
                    checkError("POST insufficient energy (409)",
                            mockMvc.perform(post("/combat/{id}/play-card", sessionId)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"cardId\": \"" + remainingIds.get(0) + "\"}")).andReturn(), 409);
                    verifiedInsufficientEnergy = true;
                }
            }

            if ("VICTORY".equals(phase) || "DEFEAT".equals(phase)) {
                break;
            }

            // End turn over HTTP (auto-triggers Boss turn when last hero finishes)
            MvcResult endRes = mockMvc.perform(post("/combat/{id}/end-turn", sessionId))
                    .andExpect(status().isOk())
                    .andReturn();
            stateJson = endRes.getResponse().getContentAsString();
        }

        // 5. Verify terminal state: VICTORY or DEFEAT, Boss currentIntent MUST be null
        String finalPhase = JsonPath.read(stateJson, "$.phase");
        Object finalIntent = JsonPath.read(stateJson, "$.boss.currentIntent");
        printHttpSnapshot("FINAL STATE (" + finalPhase + ")", stateJson);

        assertTrue("VICTORY".equals(finalPhase) || "DEFEAT".equals(finalPhase),
                "Expected combat to finish, got: " + finalPhase);
        assertNull(finalIntent, "Boss currentIntent must be null on " + finalPhase);
        assertTrue(verifiedInsufficientEnergy, "Should have verified 409 insufficient energy");

        // 6. Verify acting after combat finished returns 409 Conflict ErrorResponse
        checkError("POST end-turn after combat finished (409)",
                mockMvc.perform(post("/combat/{id}/end-turn", sessionId)).andReturn(), 409);

        // Print last 10 combat log entries from GET /combat/{id}/log
        String finalLogJson = mockMvc.perform(get("/combat/{id}/log", sessionId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> logEntries = JsonPath.read(finalLogJson, "$.combatLog");
        System.out.println("\n--- Last 10 Combat Log Entries (via GET /log) ---");
        int startIdx = Math.max(0, logEntries.size() - 10);
        for (int i = startIdx; i < logEntries.size(); i++) {
            System.out.printf("%03d. %s%n", i + 1, logEntries.get(i));
        }

        System.out.println("=== FULL HTTP + ENGINE E2E TRACE END ===");
    }

    private void checkError(String label, MvcResult result, int expectedStatus) throws Exception {
        int actualStatus = result.getResponse().getStatus();
        String body = result.getResponse().getContentAsString();
        assertEquals(expectedStatus, actualStatus, label + " -> unexpected HTTP status");
        int dtoStatus = JsonPath.read(body, "$.status");
        String dtoError = JsonPath.read(body, "$.error");
        String dtoMessage = JsonPath.read(body, "$.message");
        assertEquals(expectedStatus, dtoStatus);
        assertNotNull(dtoError);
        assertNotNull(dtoMessage);
        System.out.printf("  [OK] %s -> HTTP %d (%s): %s%n", label, actualStatus, dtoError, dtoMessage);
    }

    private void printHttpSnapshot(String label, String json) {
        int turn = JsonPath.read(json, "$.turnNumber");
        String phase = JsonPath.read(json, "$.phase");
        Object actor = JsonPath.read(json, "$.activeActorRole");
        int bossHp = JsonPath.read(json, "$.boss.hp");
        int bossShield = JsonPath.read(json, "$.boss.shield");
        int bossPhase = JsonPath.read(json, "$.boss.bossPhase");
        Object intentObj = JsonPath.read(json, "$.boss.currentIntent");
        String intentDesc = intentObj == null ? "null" : JsonPath.read(json, "$.boss.currentIntent.description");
        int juggHp = JsonPath.read(json, "$.party.JUGGERNAUT.hp");
        int mageHp = JsonPath.read(json, "$.party.MAGE.hp");
        int bufHp = JsonPath.read(json, "$.party.BUFFER.hp");

        System.out.printf(
                "[%s] Turn=%d Phase=%s Actor=%s | BOSS=%d/430(Sh:%d,P%d) Intent=%s | JUGG=%d MAGE=%d BUF=%d%n",
                label, turn, phase, actor, bossHp, bossShield, bossPhase, intentDesc, juggHp, mageHp, bufHp
        );
    }
}
