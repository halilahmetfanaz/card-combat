(function () {
    "use strict";

    const HERO_ORDER = ["BUFFER", "JUGGERNAUT", "MAGE"];

    const ALLY_TARGET_CARDS = new Set([
        "Field Medic",
        "Tactical Order",
        "Empower",
        "Turn Order",
        "Shield Battery"
    ]);

    const DEBUFF_STATUSES = new Set([
        "BURN",
        "FREEZE",
        "ELECTRIC",
        "MARK",
        "VULNERABLE",
        "ENFEEBLE",
        "STUN",
        "MISS_CHANCE",
        "ARMOR_PIERCED"
    ]);

    let combatState = null;
    let previousLogLength = 0;
    let selectedChoiceCardIds = [];
    let busy = false;

    const els = {
        seedInput: document.getElementById("seed-input"),
        startBtn: document.getElementById("start-btn"),
        refreshBtn: document.getElementById("refresh-btn"),
        sessionMeta: document.getElementById("session-meta"),
        errorBanner: document.getElementById("error-banner"),
        outcomeBanner: document.getElementById("outcome-banner"),
        pendingPanel: document.getElementById("pending-choice-panel"),
        bossPanel: document.getElementById("boss-panel"),
        partyContainer: document.getElementById("party-container"),
        bonusQueue: document.getElementById("bonus-queue"),
        combatLog: document.getElementById("combat-log"),
        logCount: document.getElementById("log-count")
    };

    els.startBtn.addEventListener("click", startNewCombat);
    els.refreshBtn.addEventListener("click", refreshCombat);

    async function apiRequest(url, options) {
        setBusy(true);
        clearError();
        try {
            const response = await fetch(url, {
                headers: { "Content-Type": "application/json" },
                ...options
            });
            const text = await response.text();
            const data = text ? JSON.parse(text) : null;
            if (!response.ok) {
                const msg = (data && data.message)
                    ? `${response.status} ${data.error || ""}: ${data.message}`.trim()
                    : `HTTP ${response.status}`;
                throw new Error(msg);
            }
            return data;
        } catch (err) {
            showError(err.message || "Request failed");
            return null;
        } finally {
            setBusy(false);
        }
    }

    function setBusy(isBusy) {
        busy = isBusy;
        updateTopButtons();
    }

    function showError(message) {
        els.errorBanner.textContent = message;
        els.errorBanner.classList.remove("hidden");
    }

    function clearError() {
        els.errorBanner.textContent = "";
        els.errorBanner.classList.add("hidden");
    }

    function applyNewState(newState, resetLogBaseline) {
        if (!newState) {
            return;
        }
        if (resetLogBaseline || !combatState || combatState.sessionId !== newState.sessionId) {
            previousLogLength = 0;
        } else {
            previousLogLength = (combatState.combatLog || []).length;
        }
        combatState = newState;
        selectedChoiceCardIds = [];
        render();
    }

    async function startNewCombat() {
        const rawSeed = els.seedInput.value.trim();
        let body = {};
        if (rawSeed !== "") {
            const parsed = Number(rawSeed);
            if (!Number.isInteger(parsed)) {
                showError("Seed must be an integer.");
                return;
            }
            body = { seed: parsed };
        }
        const data = await apiRequest("/combat/start", {
            method: "POST",
            body: JSON.stringify(body)
        });
        applyNewState(data, true);
    }

    async function refreshCombat() {
        if (!combatState) {
            return;
        }
        const data = await apiRequest(`/combat/${encodeURIComponent(combatState.sessionId)}`, {
            method: "GET"
        });
        applyNewState(data, false);
    }

    async function playCard(cardId, targetRole) {
        if (!combatState || busy) {
            return;
        }
        const data = await apiRequest(`/combat/${encodeURIComponent(combatState.sessionId)}/play-card`, {
            method: "POST",
            body: JSON.stringify({
                actorRole: combatState.activeActorRole,
                cardId,
                targetRole: targetRole || null
            })
        });
        applyNewState(data, false);
    }

    async function submitPendingChoice() {
        if (!combatState || busy) {
            return;
        }
        const pending = getActivePendingChoice();
        if (!pending) {
            return;
        }
        if (selectedChoiceCardIds.length !== pending.dto.requiredCount) {
            showError(`Select exactly ${pending.dto.requiredCount} card(s).`);
            return;
        }
        const endpoint = pending.kind === "discard" ? "discard" : "lock";
        const data = await apiRequest(`/combat/${encodeURIComponent(combatState.sessionId)}/${endpoint}`, {
            method: "POST",
            body: JSON.stringify({
                actorRole: pending.dto.actorRole,
                cardIds: selectedChoiceCardIds
            })
        });
        applyNewState(data, false);
    }

    async function endTurn() {
        if (!combatState || busy) {
            return;
        }
        const data = await apiRequest(`/combat/${encodeURIComponent(combatState.sessionId)}/end-turn`, {
            method: "POST",
            body: JSON.stringify({
                actorRole: combatState.activeActorRole
            })
        });
        applyNewState(data, false);
    }

    function isCombatFinished() {
        return !combatState || combatState.phase === "VICTORY" || combatState.phase === "DEFEAT";
    }

    function getActivePendingChoice() {
        if (!combatState) {
            return null;
        }
        if (combatState.pendingDiscard) {
            return { kind: "discard", dto: combatState.pendingDiscard };
        }
        if (combatState.pendingLock) {
            return { kind: "lock", dto: combatState.pendingLock };
        }
        return null;
    }

    function isCardEligibleForPendingChoice(pending, card) {
        if (!pending) {
            return false;
        }
        if (pending.kind === "discard") {
            return true;
        }
        return Boolean(card.playable);
    }

    function toggleChoiceCard(cardId) {
        const pending = getActivePendingChoice();
        if (!pending) {
            return;
        }
        const required = pending.dto.requiredCount;
        const idx = selectedChoiceCardIds.indexOf(cardId);
        if (idx >= 0) {
            selectedChoiceCardIds.splice(idx, 1);
        } else if (required === 1) {
            selectedChoiceCardIds = [cardId];
        } else if (selectedChoiceCardIds.length < required) {
            selectedChoiceCardIds.push(cardId);
        } else {
            showError(`You can only select ${required} card(s). Deselect one first.`);
            return;
        }
        clearError();
        renderPendingChoice();
        renderParty();
    }

    function updateTopButtons() {
        const hasSession = Boolean(combatState);
        const finished = isCombatFinished();
        const hasPending = Boolean(getActivePendingChoice());

        els.startBtn.disabled = busy;
        els.refreshBtn.disabled = busy || !hasSession;
        const endTurnBtn = document.getElementById("end-turn-btn");
        if (endTurnBtn) {
            endTurnBtn.disabled = busy || !hasSession || finished || hasPending || !combatState.activeActorRole;
        }
    }

    function render() {
        updateTopButtons();
        renderHeaderAndOutcome();
        renderPendingChoice();
        renderBoss();
        renderParty();
        renderCombatLog();
    }

    function renderHeaderAndOutcome() {
        if (!combatState) {
            els.sessionMeta.textContent = "No active session";
            els.outcomeBanner.classList.add("hidden");
            els.bonusQueue.textContent = "";
            return;
        }

        const actorLabel = combatState.activeActorRole || "NONE";
        els.sessionMeta.textContent =
            `Session: ${combatState.sessionId} | Turn: ${combatState.turnNumber} | Phase: ${combatState.phase} | Active: ${actorLabel}`;

        const bonusQueue = combatState.bonusTurnQueue || [];
        els.bonusQueue.textContent = bonusQueue.length > 0
            ? `Bonus Turn Queue (FIFO): ${bonusQueue.join(" -> ")}`
            : "Bonus Turn Queue: empty";

        if (combatState.phase === "VICTORY") {
            els.outcomeBanner.textContent = "VICTORY! The Boss has been defeated.";
            els.outcomeBanner.className = "banner banner-victory";
        } else if (combatState.phase === "DEFEAT") {
            els.outcomeBanner.textContent = "DEFEAT! The party has fallen.";
            els.outcomeBanner.className = "banner banner-defeat";
        } else {
            els.outcomeBanner.className = "banner hidden";
            els.outcomeBanner.textContent = "";
        }
    }

    function renderPendingChoice() {
        const pending = getActivePendingChoice();
        if (!pending) {
            els.pendingPanel.classList.add("hidden");
            els.pendingPanel.innerHTML = "";
            return;
        }

        const { kind, dto } = pending;
        const title = kind === "discard" ? "Pending Discard Choice" : "Pending Lock Choice";
        const actionLabel = kind === "discard" ? "Confirm Discard" : "Confirm Lock";
        const canSubmit = !busy && selectedChoiceCardIds.length === dto.requiredCount;

        els.pendingPanel.classList.remove("hidden");
        els.pendingPanel.innerHTML = `
            <div class="section-header">
                <h2>${escapeHtml(title)} (${escapeHtml(dto.actorRole)})</h2>
                <span>Selected: <strong>${selectedChoiceCardIds.length} / ${dto.requiredCount}</strong></span>
            </div>
            <div><strong>${escapeHtml(dto.sourceCardName)}:</strong> ${escapeHtml(dto.prompt)}</div>
            <div class="muted">Click card(s) in ${escapeHtml(dto.actorRole)}'s hand to select.</div>
            <div class="pending-actions">
                <button type="button" id="confirm-pending-btn" class="btn-primary" ${canSubmit ? "" : "disabled"}>
                    ${escapeHtml(actionLabel)}
                </button>
            </div>
        `;

        const confirmBtn = document.getElementById("confirm-pending-btn");
        if (confirmBtn) {
            confirmBtn.addEventListener("click", submitPendingChoice);
        }
    }

    function renderBoss() {
        if (!combatState || !combatState.boss) {
            els.bossPanel.innerHTML = '<h2>Boss</h2><div class="muted">No combat loaded.</div>';
            return;
        }

        const boss = combatState.boss;
        const hpPct = boss.maxHp > 0 ? Math.max(0, Math.min(100, (boss.hp / boss.maxHp) * 100)) : 0;

        const intent = boss.currentIntent;
        let intentHtml = '<div class="muted">Intent: None</div>';
        if (intent) {
            const parts = [intent.actionType];
            if (intent.computedDamage > 0) {
                parts.push(intent.actionType === "AOE_ATTACK"
                    ? `DMG ${intent.computedDamage} to each hero`
                    : `DMG ${intent.computedDamage}`);
            }
            if (intent.shieldAmount > 0) {
                parts.push(`SHIELD +${intent.shieldAmount}`);
            }
            if (intent.targetRole) {
                parts.push(`Target: ${intent.targetRole}`);
            }
            // Description embeds the unmodified base value (e.g. "Single Strike (18)"); for attacks show only
            // the action name so the final damage (incl. Strength/Enfeeble/Vulnerable) above is the only number.
            const rawDescription = intent.description || "";
            const description = intent.computedDamage > 0
                ? rawDescription.replace(/\s*\(\d+\)\s*$/, "")
                : rawDescription;
            const hasMissChance = (boss.statuses || []).some((s) => s.type === "MISS_CHANCE" && s.stacks > 0);
            const missNote = hasMissChance && intent.computedDamage > 0
                ? '<div class="muted">Miss Chance active: each hit has a 20% chance to miss.</div>'
                : "";
            intentHtml = `
                <div class="intent-box">
                    <strong>Boss Intent:</strong> ${escapeHtml(parts.join(" | "))}
                    <div class="muted">${escapeHtml(description)}</div>
                    ${missNote}
                </div>
            `;
        }

        const bossFlags = [];
        if (boss.flags) {
            if (boss.flags.phase2Triggered) bossFlags.push("PHASE_2_TRIGGERED");
            if (boss.flags.phase3Triggered) bossFlags.push("PHASE_3_TRIGGERED");
            if (boss.flags.softEnrageActive) bossFlags.push("SOFT_ENRAGE");
        }

        els.bossPanel.innerHTML = `
            <div class="boss-top">
                <h2>BOSS (Phase ${boss.bossPhase}${boss.alive ? "" : " - DEFEATED"})</h2>
                <span class="muted">ID: ${escapeHtml(boss.id)}</span>
            </div>
            <div class="stats-row">
                <span class="stat-item">
                    HP: ${boss.hp} / ${boss.maxHp}
                    <span class="hp-bar-wrap"><span class="hp-bar hp-bar-boss" style="width:${hpPct}%"></span></span>
                </span>
                <span class="stat-item">Shield: ${boss.shield}</span>
            </div>
            ${intentHtml}
            <div>
                <span class="muted">Buffs / Debuffs / Stacks:</span>
                <div class="badges-row">${renderStatusesHtml(boss.statuses)}</div>
            </div>
            ${bossFlags.length > 0 ? `
                <div>
                    <span class="muted">Flags:</span>
                    <div class="badges-row">${bossFlags.map((f) => `<span class="badge badge-flag">${escapeHtml(f)}</span>`).join("")}</div>
                </div>
            ` : ""}
        `;
    }

    function renderParty() {
        if (!combatState || !combatState.party) {
            els.partyContainer.innerHTML = "";
            return;
        }

        const pending = getActivePendingChoice();
        const finished = isCombatFinished();
        const roles = HERO_ORDER.filter((r) => combatState.party[r]);

        els.partyContainer.innerHTML = roles.map((role) => {
            const hero = combatState.party[role];
            const isActive = !finished && combatState.activeActorRole === role;
            const hpPct = hero.maxHp > 0 ? Math.max(0, Math.min(100, (hero.hp / hero.maxHp) * 100)) : 0;

            const heroFlags = [];
            if (hero.flags) {
                if (hero.flags.taunt) heroFlags.push("TAUNT");
                if (hero.flags.riskyShield) heroFlags.push("RISKY_SHIELD");
                if (hero.flags.retainingShield) heroFlags.push("RETAINING_SHIELD");
            }

            const cardsHtml = (hero.hand || []).length > 0
                ? hero.hand.map((card) => renderCardHtml(hero, card, isActive, finished, pending)).join("")
                : '<div class="muted">Hand is empty.</div>';

            const endTurnBtnHtml = isActive
                ? `<button type="button" id="end-turn-btn" class="btn-primary" ${busy || pending ? "disabled" : ""}>End Turn</button>`
                : "";

            return `
                <article class="hero-card ${isActive ? "active-turn" : ""} ${hero.alive ? "" : "dead"}">
                    <div class="hero-header">
                        <h3>
                            ${escapeHtml(role)}
                            ${isActive ? '<span class="badge badge-buff">ACTIVE TURN</span>' : ""}
                            ${hero.alive ? "" : '<span class="badge badge-debuff">DEAD</span>'}
                        </h3>
                        <div class="hero-header-right">
                            <span class="piles-line">
                                Draw: <strong>${hero.drawPileSize}</strong> |
                                Discard: <strong>${hero.discardPileSize}</strong> |
                                Exhaust: <strong>${hero.exhaustPileSize}</strong> |
                                Hand: <strong>${(hero.hand || []).length}</strong>
                            </span>
                            ${endTurnBtnHtml}
                        </div>
                    </div>
                    <div class="stats-row">
                        <span class="stat-item">
                            HP: ${hero.hp} / ${hero.maxHp}
                            <span class="hp-bar-wrap"><span class="hp-bar" style="width:${hpPct}%"></span></span>
                        </span>
                        <span class="stat-item">Shield: ${hero.shield}</span>
                        <span class="stat-item">Energy: ${hero.energy} / ${hero.maxEnergy}</span>
                    </div>
                    <div class="badges-row">
                        ${renderStatusesAndFlagsHtml(hero.statuses, heroFlags)}
                    </div>
                    <div class="hand-grid">${cardsHtml}</div>
                </article>
            `;
        }).join("");

        const endTurnBtn = document.getElementById("end-turn-btn");
        if (endTurnBtn) {
            endTurnBtn.addEventListener("click", endTurn);
        }

        els.partyContainer.querySelectorAll("[data-play-card-id]").forEach((btn) => {
            btn.addEventListener("click", () => {
                const cardId = btn.getAttribute("data-play-card-id");
                const targetRole = btn.getAttribute("data-target-role") || null;
                playCard(cardId, targetRole);
            });
        });

        els.partyContainer.querySelectorAll("[data-hand-choice-card-id]").forEach((cardEl) => {
            cardEl.addEventListener("click", () => {
                toggleChoiceCard(cardEl.getAttribute("data-hand-choice-card-id"));
            });
        });
    }

    function renderCardHtml(hero, card, isActive, finished, pending) {
        const isPendingActor = pending && pending.dto.actorRole === hero.role;
        const choiceEligible = isPendingActor && isCardEligibleForPendingChoice(pending, card);
        const choiceSelected = choiceEligible && selectedChoiceCardIds.includes(card.id);

        const canPlayNow = isActive && !finished && !pending && hero.alive
            && card.playable && card.cost >= 0 && hero.energy >= card.cost;

        const costLabel = card.cost >= 0 ? `${card.cost}E` : "X";

        const badges = [];
        if (card.stance) {
            badges.push(`<span class="badge badge-stance-${card.stance.toLowerCase()}">${escapeHtml(card.stance)}</span>`);
        }
        (card.tags || []).forEach((tag) => {
            badges.push(`<span class="badge badge-tag">${escapeHtml(tag)}</span>`);
        });
        if (!card.playable) {
            badges.push('<span class="badge badge-debuff">NOT PLAYABLE</span>');
        }

        let actionsHtml = "";
        if (isPendingActor) {
            const label = pending.kind === "discard"
                ? (choiceSelected ? "Selected for discard" : "Click to select for discard")
                : (choiceEligible
                    ? (choiceSelected ? "Selected to lock" : "Click to select to lock")
                    : "Ineligible to lock");
            actionsHtml = `<span class="muted">${escapeHtml(label)}</span>`;
        } else if (isActive && !finished) {
            if (ALLY_TARGET_CARDS.has(card.name)) {
                actionsHtml = HERO_ORDER.map((targetRole) => {
                    const targetHero = combatState.party[targetRole];
                    const targetAlive = targetHero && targetHero.alive;
                    const disabled = busy || !canPlayNow || !targetAlive;
                    const shortLabel = targetRole === hero.role ? `${targetRole} (self)` : targetRole;
                    return `
                        <button type="button"
                                class="btn-small"
                                data-play-card-id="${escapeHtml(card.id)}"
                                data-target-role="${escapeHtml(targetRole)}"
                                ${disabled ? "disabled" : ""}>
                            -> ${escapeHtml(shortLabel)}${targetAlive ? "" : " [DEAD]"}
                        </button>
                    `;
                }).join("");
            } else {
                const disabledReason = getPlayDisabledReason(hero, card, pending);
                actionsHtml = `
                    <button type="button"
                            class="btn-small btn-primary"
                            data-play-card-id="${escapeHtml(card.id)}"
                            ${busy || !canPlayNow ? "disabled" : ""}>
                        Play
                    </button>
                    ${disabledReason ? `<span class="muted">${escapeHtml(disabledReason)}</span>` : ""}
                `;
            }
        } else {
            const statusText = card.playable ? "Playable on own turn" : "Not playable";
            actionsHtml = `<span class="muted">${escapeHtml(statusText)}</span>`;
        }

        const classes = [
            "card-box",
            card.playable ? "" : "unplayable",
            choiceEligible ? "choice-eligible" : "",
            choiceSelected ? "choice-selected" : ""
        ].filter(Boolean).join(" ");

        const choiceAttr = choiceEligible ? `data-hand-choice-card-id="${escapeHtml(card.id)}"` : "";

        const displaySummary = formatDisplaySummary(card.effectSummary || "");
        const livePreviewHtml = card.livePreview
            ? `<div class="card-live-preview">${escapeHtml(card.livePreview)}</div>`
            : "";
        const keywordsHtml = (card.keywordDetails && card.keywordDetails.length > 0)
            ? `<ul class="card-keywords">${card.keywordDetails.map((k) => `<li>${escapeHtml(k)}</li>`).join("")}</ul>`
            : "";

        return `
            <div class="${classes}" ${choiceAttr}>
                <div>
                    <div class="card-header">
                        <span class="card-name">${escapeHtml(card.name)}</span>
                        <span class="card-cost">${escapeHtml(costLabel)}</span>
                    </div>
                    ${badges.length > 0 ? `<div class="badges-row">${badges.join("")}</div>` : ""}
                    <div class="card-summary">${escapeHtml(displaySummary)}</div>
                </div>
                <div class="card-footer">
                    ${livePreviewHtml}
                    ${keywordsHtml}
                    <div class="card-actions">${actionsHtml}</div>
                </div>
            </div>
        `;
    }

    function formatDisplaySummary(summary) {
        return summary
            .replace("deal floor(1.5x) true damage", "deal 1.5x BURN as true damage")
            .replace("round_half_up(unique player-created buffs/debuffs / 2)", "half of unique active player buffs/debuffs (rounded up)")
            .replace("(floor(shield/4), min +1)", "(+1 per 4 shield, min +1)");
    }

    function getPlayDisabledReason(hero, card, pending) {
        if (pending) return "Resolve pending choice";
        if (!card.playable) return "Not playable";
        if (hero.energy < card.cost) return "Not enough energy";
        return "";
    }

    function renderStatusesAndFlagsHtml(statuses, flags) {
        const hasStatuses = statuses && statuses.length > 0;
        const hasFlags = flags && flags.length > 0;
        if (!hasStatuses && !hasFlags) {
            return '<span class="muted">No active statuses or flags</span>';
        }
        const statusPart = hasStatuses ? renderStatusesHtml(statuses) : "";
        const flagPart = hasFlags
            ? flags.map((f) => `<span class="badge badge-flag">${escapeHtml(f)}</span>`).join("")
            : "";
        return statusPart + flagPart;
    }

    function renderStatusesHtml(statuses) {
        if (!statuses || statuses.length === 0) {
            return '<span class="muted">None</span>';
        }
        return statuses.map((s) => {
            const cls = DEBUFF_STATUSES.has(s.type) ? "badge-debuff" : "badge-buff";
            const turns = s.remainingTurns != null ? ` (${s.remainingTurns}t)` : "";
            return `<span class="badge ${cls}">${escapeHtml(s.type)}: ${s.stacks}${escapeHtml(turns)}</span>`;
        }).join("");
    }

    function renderCombatLog() {
        const logs = (combatState && combatState.combatLog) ? combatState.combatLog : [];
        els.logCount.textContent = `${logs.length} ${logs.length === 1 ? "entry" : "entries"}`;
        els.combatLog.innerHTML = logs.map((entry, idx) => {
            const isNew = idx >= previousLogLength && previousLogLength > 0;
            return `<li class="${isNew ? "log-new" : ""}">${escapeHtml(entry)}</li>`;
        }).join("");
        els.combatLog.scrollTop = els.combatLog.scrollHeight;
    }

    function escapeHtml(value) {
        return String(value)
            .replace(/&/g, "&amp;")
            .replace(/</g, "&lt;")
            .replace(/>/g, "&gt;")
            .replace(/"/g, "&quot;")
            .replace(/'/g, "&#39;");
    }

    // Automatically start a combat session on page load for quick testing.
    startNewCombat();
})();
