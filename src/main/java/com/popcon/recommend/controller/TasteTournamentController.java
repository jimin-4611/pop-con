package com.popcon.recommend.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.recommend.dto.TournamentDtos.PickRequest;
import com.popcon.recommend.dto.TournamentDtos.StartRequest;
import com.popcon.recommend.dto.TournamentDtos.TournamentView;
import com.popcon.recommend.service.TasteTournamentService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** [R-08] 취향 월드컵 진행, [R-09] 결과. 로그인 필요 (/api/my/**) */
@RestController
@RequestMapping("/api/my/taste-worldcup")
public class TasteTournamentController {

    private final TasteTournamentService service;

    public TasteTournamentController(TasteTournamentService service) {
        this.service = service;
    }

    /** 진행 중인 판. 없으면 204 */
    @GetMapping("/current")
    public ResponseEntity<TournamentView> current(@AuthenticationPrincipal LoginMember member) {
        TournamentView view = service.current(PreferenceController.memberId(member));
        if (view == null) return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }

    /** 새 판 (진행 중이던 판은 그만둔 것으로). size = 8 / 16 */
    @PostMapping
    public TournamentView start(@AuthenticationPrincipal LoginMember member,
                                @RequestBody(required = false) StartRequest request) {
        return service.start(PreferenceController.memberId(member), request == null ? null : request.size());
    }

    @PostMapping("/{tournamentId}/picks")
    public TournamentView pick(@AuthenticationPrincipal LoginMember member,
                               @PathVariable("tournamentId") long tournamentId,
                               @RequestBody PickRequest request) {
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return service.pick(PreferenceController.memberId(member), tournamentId, request.roundSize(),
                request.matchNo(), request.pickedEventId());
    }
}
