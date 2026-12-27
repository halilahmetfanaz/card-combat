## 0. Scope Guard & Phase 1 Non-Goals
- **Active Phase:** Spring Boot REST/service prototype with in-memory session state. Keep engine classes framework-light so unit/console tests can run without spinning up HTTP endpoints
- **Non-Goals (Do NOT implement in Phase 1):** No JPA/Hibernate entities, no MySQL/PostgreSQL/Neon connection, no auth/security, no extra characters beyond the 3 below
- **Agent Rule:** Read-only on `CONTEXT.md`. Propose summary diffs for the user to paste; do not alter architecture rules autonomously

## 1. Core Deck & Hand Rules
- Two piles per character: `drawPile` and `discardPile` (plus `exhaustPile` in implemented state)
- Reshuffle: Empty `drawPile` on draw -> shuffle `discardPile` into `drawPile` and continue
- Turn-start draw: 4 cards + any `pendingBonusDraw` on character turn start; hand cap 8 (overflow to `discardPile` without firing `onDiscard`)
- Manual End Turn: Turns advance ONLY on explicit End Turn (0 energy does NOT auto-advance)

## 2. Economy, Stats & Formulas
- Energy: 3/character/turn (9 team total). Reference ratios: 1E ~ 6 dmg, 1E ~ 5 shield, 1E ~ 4 heal
- Pacing: ~18-turn balance anchor (no hard turn cap; ends at HP <= 0)
- Party (165 HP): Juggernaut (70), Buffer (50), Mage (45)
- Boss: 430 HP base, ~50 shield budget (~480 eff. HP) across Phases 1–3 with Soft Enrage

---CURRENT STATE & NEXT TASK --------

Status       : Core domain, engine, aggressive locked-intent Boss AI, thin
               Spring Boot REST API, default static test frontend, and all
               3 hero decks (Buffer 18, Juggernaut 17, Mage 28) implemented
               and verified (149/149 JUnit + MockMvc tests passing).

Implemented Packages (com.fanaz.tactical_combat):
- domain  : CombatState (with pendingDiscardChoice, pendingLockChoice,
            lockedBossPlan), BossRoundPlan (round-start locked Boss action),
            CombatantState (shared hero/boss, BOSS_MAX_HP=430, exhaustPile,
            pendingBonusEnergy/pendingBonusDraw, synced MarkState,
            combustionAuraStance, combustionAuraDiscardsThisTurn,
            explicitDiscardsThisTurn; no hero-level activeStance),
            CardInstance (immutable, nullable ElementalStance stance,
            withStance/withTag/withoutTag), ElementalStance (BURN,
            FREEZE, ELECTRIC), PendingDiscardChoice, PendingLockChoice,
            StatusInstance, StatusType (with isDebuff(), ARMOR_PIERCED,
            COMBUSTION_AURA), StatusStackMode (ADD, REFRESH), TargetScope
            (SELF, ALLY), CombatantFlagType (TAUNT, RISKY_SHIELD,
            RETAINING_SHIELD), MarkState, EffectSpec (sealed: DealDamage,
            GainShield [TargetScope], ShredShield, Heal, ApplyEmpower,
            ApplyMark, ApplyStatus [TargetScope], ApplyActiveStanceStacks,
            GrantEnergy [TargetScope], MultiplyEnergyFromStatuses,
            DrawCards [TargetScope], DiscardCards, LockCards,
            ReturnDiscardedCardToTopOfDrawPile, StackExplode,
            DiscardFinisher, QueueBonusTurn, SetFlag, SwitchStance,
            ConvertShieldToEmpower, DealDamageAndApplyStatusIfExceeds,
            Composite [ordered], None, Placeholder), BufferDeckFactory
            (18 cards), JuggernautDeckFactory (17 cards), MageDeckFactory
            (28 cards), BossIntent, CombatantFlags, DeckHandler
            (draw/reshuffle/overflow/explicit-discard/end-turn unlock/exhaust).
- engine  : CombatEngine (pre-spend recursive target validation including
            SELF-only vs ALLY vs BOSS scopes and Boss+SELF Composites,
            isCardCurrentlyPlayable, mid-resolution hand removal, ordered
            Composite execution, computeOutgoingDamage / static
            calculateOutgoingDamage, applyDamage + Electricity on-hit proc,
            shield/shred/heal, Empower, MarkState, ApplyStatus,
            applyElementalStacks, applyFlag, Thorn + post-Boss Taunt/Thorn
            cleanup, Risky/Retaining shield resolution,
            ConvertShieldToEmpower, conditional HP-damage status triggers,
            Miss Chance, discardCardFromHand [onDiscard -> Combustion Aura],
            resolvePendingDiscard, resolvePendingLock,
            countPlayerCreatedStatuses / static
            countActivePlayerCreatedStatuses [globally unique] +
            roundHalfUpDiv2, StackExplode, DiscardFinisher, EFFECTS_PHASE,
            BUFFER->JUGGERNAUT->MAGE->[FIFO bonusTurnQueue]->BOSS turn loop,
            resolveBossTurn with attack-before-shield hybrid ordering),
            BossAiPlanner (round-start lockRoundAction, aggressive phase
            script & transitions, Mark reactive shield overlay,
            pendingSoftEnrageStrength incl. P3 transition, seeded
            rollChance()).
- service : CombatSessionService (in-memory ConcurrentHashMap sessions with
            per-session seeded Random; all 3 heroes wired to their full
            deck factories; supports playCard, discardCards, lockCards,
            endTurn).
- web     : CombatController (POST /combat/start, POST /combat/{id}/play-card,
            POST /combat/{id}/discard, POST /combat/{id}/lock,
            POST /combat/{id}/end-turn, GET /combat/{id},
            GET /combat/{id}/log), DTOs (CardDto with stance, dynamic
            playable, livePreview & keywordDetails; CombatStateResponse with
            pendingDiscard & pendingLock; CombatantDto without activeStance)
            + CombatDtoMapper (exhaustive stance-aware EffectSpec summaries,
            exact livePreview math, per-card keyword glossary),
            CombatExceptionHandler (400/404/409).
- static  : Default prototype frontend (src/main/resources/static/index.html,
            styles.css, app.js) served at / — session/seed controls, Boss
            HP/shield/intent/statuses/flags, Party in BUFFER->JUGGERNAUT->
            MAGE order with stats/piles/hands/livePreview/keywordDetails,
            inline End Turn on the active hero, ally target buttons, sticky
            right sidebar with scrollable Combat Log and bottom pending
            discard/lock confirmation (cards selected directly from hand).

Confirmed Gameplay & API Decisions:
- Turn Order     : Base cycle is BUFFER -> JUGGERNAUT -> MAGE -> [FIFO
                   bonusTurnQueue] -> BOSS (repeated each round after
                   EFFECTS_PHASE). Buffer acting first means ally tempo
                   buffs (Tactical Order) land same-round on Juggernaut/Mage.
                   Bonus turns from Turn Order still drain after all 3 base
                   hero turns and immediately before Boss.
- Turn Draw      : Always draw 4 cards + any pendingBonusDraw (RETAIN cards
                   add on top; >8 overflows to discardPile). Overflow does
                   NOT fire onDiscard; if drawPile is empty while hand is
                   full (8), reshuffle discardPile and mill overflow back.
                   Played cards leave hand before effect execution and move
                   to discard/exhaust after (prevents false 8-card overflow
                   and self-redraw on reshuffle).
- Target Rules   : Targets are validated recursively (including Composite)
                   before spending energy. null defaults to BOSS for enemy
                   effects (damage, shield shred, debuffs, Mark, active
                   stance stacks, Stack Explode, Discard Finisher,
                   conditional on-hit debuffs), self for SELF-only effects
                   (GainShield.self, DrawCards.self, GrantEnergy.self,
                   ApplyStatus.self*, DiscardCards, LockCards, SetFlag,
                   SwitchStance, ConvertShieldToEmpower,
                   MultiplyEnergyFromStatuses), and self for ALLY effects
                   (heal, GainShield.ally, Empower, ally energy/draw, Turn
                   Order). In Boss+SELF Composites (e.g. Stack Draw), only
                   null/BOSS are accepted and self sub-effects resolve to
                   actor. SELF-only effects reject other heroes and Boss
                   with 400; invalid explicit targets -> 400; dead ally
                   targets on ALLY effects -> 409.
- Pending Choices: Explicit discard cards (Draw 2 Discard 1, Free Discard,
                   Mana Tap, Heavy Cycle) and Lock Draw 4 draw first (if
                   applicable), then create PendingDiscardChoice /
                   PendingLockChoice on CombatState (min(required,
                   eligible)). While a pending choice exists, /play-card,
                   /end-turn, and the other pending endpoint return 409
                   until resolved via POST /combat/{id}/discard or
                   POST /combat/{id}/lock.
- Buffs & Tempo  : GrantEnergy / DrawCards apply immediately on active actor
                   (self) or queue into pendingBonusEnergy / pendingBonusDraw
                   for inactive allies (consumed at startHeroTurn including
                   bonus turns). Shield Battery targets any living ally
                   including self (+3 immediate shield, +1 Energy /
                   pendingBonusEnergy). Empower stacks additively and
                   refreshes to 2 own action turns. Turn Order is
                   non-exhaust, allows self and duplicate targets in strict
                   FIFO (addLast) order.
- Stances & Tank : Taunt Stance (x1) and Thorn Stance (x2) coexist (not
                   mutually exclusive). THORN stacks additively (+4 per
                   play). Both taunt and THORN clear at end of Boss turn in
                   cleanupAfterBossTurn. Shield Shatter is self-only,
                   playable at any shield (including 0), consumes all
                   shield, and grants max(1, floor(shield / 4)) Empower.
                   Heavy Concussion applies STUN (1, REFRESH) only when HP
                   damage dealt (after Boss shield absorption) > 8.
- Mage Stances   : Elemental stance (default BURN) lives on elemental cards
                   (Spark & Stack, Stack Draw, Combustion Aura, Phoenix Ash,
                   Hybrid Ward, Stack Explode), not on Mage. Burn/Freeze/
                   Electric Turner (x2 each, 0E, SELF-only, always playable)
                   switch all stance-bearing cards currently in Mage's hand,
                   and that stance persists across discard, reshuffle, and
                   redraw until another Turner changes it.
- Mage Core &    : Electricity procs on any hero damage hit to Boss (normal,
  Discard Engine   True Damage, Armor Piercer, 2-Mark override), hitting
                   Boss shield first then HP with no modifiers, as a
                   separate proc (not triggered by Burn DOT, Thorn, or Burn
                   Stack Explode; decays -1/turn in EFFECTS_PHASE).
                   Combustion Aura (1E, normal discard, 1-turn) locks its
                   card stance on play, makes the 2nd copy unplayable while
                   active, applies +2 of that element per explicit discard
                   after activation, and deals (discards - 1) True Damage
                   to Mage starting on the 4th discard. Explicit discards
                   fire card onDiscard FIRST (Phoenix Ash -> top of drawPile
                   + 1 stance stack; Hybrid Ward -> +4 self shield + 2
                   stance stacks), then Combustion Aura SECOND. Mana Tap
                   is playable at 0 cards (0 refund) and grants
                   max(0, discarded.cost()) Energy.
- Mage Tempo &   : Energy Multiplier (1E, SELF-only) counts globally unique
  Finishers        active player-created statuses/flags (duplicate status
                   types across heroes count as 1; excludes Boss STRENGTH
                   and hero debuffs like Boss-applied ENFEEBLE) and grants
                   round_half_up(count / 2) Energy immediately (uncapped).
                   Lock Draw 4 draws 4 then lets player lock 1 currently
                   playable card from anywhere in hand (excludes UNPLAYABLE,
                   LOCKED, and active-Aura 2nd Combustion Aura); LOCKED
                   lasts until end of Mage's turn or explicit discard (can
                   still be discarded). Stack Explode (2E, null/BOSS)
                   detonates and resets only its card stance (BURN:
                   floor(1.5x) unique True Damage ignoring modifiers & not
                   triggering ELECTRIC; FREEZE: STUN if >=5, still resets if
                   <5; ELECTRIC: +1E & draw 1 per 3, still resets if <3).
                   Discard Finisher (2E, null/BOSS) deals 5 + 2 *
                   explicitDiscardsThisTurn normal hero damage (counter
                   resets at turn end).
- Debuffs/Stacks : Vulnerable (+25%) and Enfeeble (-25%) last the full turn
                   and decay -1/turn (Enfeeble card applies 2 stacks in
                   REFRESH mode; AoE counts as 1 turn; Vulnerable Strike
                   deals 4 dmg first then applies 1 stack in ADD mode).
                   Pocket Sand (0E) applies 1 MISS_CHANCE (20% seeded roll,
                   -1/turn; rolls independently per hero on AoE, skipping
                   dmg/Thorn/AoE Enfeeble on miss). Armor Piercer sets
                   one-shot ARMOR_PIERCED (does not decay in EFFECTS_PHASE;
                   converts next normal hit to True Damage without
                   consuming Empower/Mark). True Damage bypasses shield and
                   all modifiers (no Empower or Mark consumption), except
                   Buffer's 2-Mark override.
- MarkState      : Stored on Boss as MarkState(stacks, remainingTurns),
                   synced to StatusType.MARK (cap 2, reapply refreshes
                   remainingTurns to 2, decrements -1/turn in EFFECTS_PHASE
                   for 2 full Boss turns). Qualifying hit = normal hero hit
                   (consumes/resets all stacks even at 0 HP dmg; True Damage,
                   Armor Piercer, Burn, and Thorn do not consume). 1 Mark:
                   Buffer 2x normal dmg / teammate floor(60% HP dmg) self-heal.
                   2 Marks: Buffer 2x full-formula True Damage override
                   (consumes Empower, leaves ARMOR_PIERCED) / teammate
                   floor(40% HP dmg) heal to all living allies.
- EFFECTS_PHASE  : Burn hits Boss shield first then HP (-1/turn). Freeze
                   heals the living ally with lowest HP% (hp/maxHp) and
                   decays -1/turn. Mark decays via remainingTurns (-1/turn).
                   ELECTRIC, VULNERABLE, ENFEEBLE, MISS_CHANCE decay
                   -1/turn. Boss shield resets to 0 at start of Boss turn.
- Boss AI & REST : Boss action is LOCKED at round start (BossRoundPlan in
                   EFFECTS_PHASE) and executed exactly as shown in Intent;
                   Mark and HP-threshold triggers apply on next round's
                   lock. Live modifiers still update Intent immediately:
                   Stun (skip & defer one-shot transitions), Taunt
                   (retarget single attacks), and Strength (incl. pending
                   Soft Enrage & P3 activation) / Enfeeble / Vulnerable.
                   Every non-stunned Boss turn attacks:
                   * P1 rotation: Warmup Poke (12), Single Strike (18),
                     Shield Bash (10 single + 10 shield).
                   * P2 transition (<300 HP, one-shot): AoE 8 + 20 shield.
                   * P2 rotation: Sweeping Enfeeble AoE (8), Crushing Blow
                     (20), Sweeping Wave AoE (7).
                   * P3 transition (<150 HP, one-shot): AoE 10 (+2 Soft
                     Enrage = 12) + 15 shield & activates Soft Enrage.
                   * P3 rotation: Heavy Slam (25), Cataclysm AoE (10).
                   * Mark Reactive Shield: if Marked at round lock, stacks
                     +8 (P1) / +10 (P2) / +12 (P3) shield ON TOP of any
                     non-stunned action (including P2/P3 transitions).
                   * Hybrid Attack+Shield turns resolve attack FIRST (Thorn
                     hits Boss HP directly), then gain shield AFTER (if Boss
                     is alive, even if attack missed via Miss Chance).
                   Boss currentIntent becomes null on VICTORY/DEFEAT. REST
                   /end-turn auto-runs resolveBossTurn() after the last hero
                   (and any FIFO bonus turns; warning logged at >=3 in one
                   cycle). /play-card, /discard, /lock, and /end-turn infer
                   activeActorRole (validated if explicitly passed).