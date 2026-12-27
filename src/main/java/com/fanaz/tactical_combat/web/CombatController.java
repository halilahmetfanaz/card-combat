package com.fanaz.tactical_combat.web;

import com.fanaz.tactical_combat.domain.CombatRole;
import com.fanaz.tactical_combat.domain.CombatState;
import com.fanaz.tactical_combat.service.CombatSessionService;
import com.fanaz.tactical_combat.web.dto.CombatDtoMapper;
import com.fanaz.tactical_combat.web.dto.CombatLogResponse;
import com.fanaz.tactical_combat.web.dto.CombatStateResponse;
import com.fanaz.tactical_combat.web.dto.DiscardCardsRequest;
import com.fanaz.tactical_combat.web.dto.EndTurnRequest;
import com.fanaz.tactical_combat.web.dto.LockCardsRequest;
import com.fanaz.tactical_combat.web.dto.PlayCardRequest;
import com.fanaz.tactical_combat.web.dto.StartCombatRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/combat")
public class CombatController {

    private final CombatSessionService combatSessionService;

    public CombatController(CombatSessionService combatSessionService) {
        this.combatSessionService = combatSessionService;
    }

    @PostMapping("/start")
    @ResponseStatus(HttpStatus.CREATED)
    public CombatStateResponse startCombat(@RequestBody(required = false) StartCombatRequest request) {
        Long seed = (request != null) ? request.seed() : null;
        CombatState state = combatSessionService.startCombat(seed);
        return CombatDtoMapper.toResponse(state);
    }

    @GetMapping("/{id}")
    public CombatStateResponse getCombat(@PathVariable String id) {
        CombatState state = combatSessionService.getCombat(id);
        return CombatDtoMapper.toResponse(state);
    }

    @GetMapping("/{id}/log")
    public CombatLogResponse getCombatLog(@PathVariable String id) {
        CombatState state = combatSessionService.getCombat(id);
        return CombatDtoMapper.toLogResponse(state);
    }

    @PostMapping("/{id}/play-card")
    public CombatStateResponse playCard(
            @PathVariable String id,
            @Valid @RequestBody PlayCardRequest request
    ) {
        CombatState state = combatSessionService.playCard(
                id,
                request.actorRole(),
                request.cardId(),
                request.targetRole()
        );
        return CombatDtoMapper.toResponse(state);
    }

    @PostMapping("/{id}/discard")
    public CombatStateResponse discardCards(
            @PathVariable String id,
            @Valid @RequestBody DiscardCardsRequest request
    ) {
        CombatState state = combatSessionService.discardCards(
                id,
                request.actorRole(),
                request.cardIds()
        );
        return CombatDtoMapper.toResponse(state);
    }

    @PostMapping("/{id}/lock")
    public CombatStateResponse lockCards(
            @PathVariable String id,
            @Valid @RequestBody LockCardsRequest request
    ) {
        CombatState state = combatSessionService.lockCards(
                id,
                request.actorRole(),
                request.cardIds()
        );
        return CombatDtoMapper.toResponse(state);
    }

    @PostMapping("/{id}/end-turn")
    public CombatStateResponse endTurn(
            @PathVariable String id,
            @RequestBody(required = false) EndTurnRequest request
    ) {
        CombatRole actorRole = (request != null) ? request.actorRole() : null;
        CombatState state = combatSessionService.endTurn(id, actorRole);
        return CombatDtoMapper.toResponse(state);
    }
}
