package com.popcon.recommend.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.recommend.dto.PreferenceDtos.PreferenceRequest;
import com.popcon.recommend.dto.PreferenceDtos.PreferenceView;
import com.popcon.recommend.service.PreferenceService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** [R-02] 내 관심사 (카테고리·지역). /api/my/** 는 로그인 필요 */
@RestController
@RequestMapping("/api/my/preferences")
public class PreferenceController {

    private final PreferenceService service;

    public PreferenceController(PreferenceService service) {
        this.service = service;
    }

    @GetMapping
    public PreferenceView get(@AuthenticationPrincipal LoginMember member) {
        return service.get(memberId(member));
    }

    /** 고른 값 전체로 바꾼다 (빈 목록이면 지움). 정지 회원은 SuspendedMemberInterceptor가 막는다 */
    @PutMapping
    public PreferenceView update(@AuthenticationPrincipal LoginMember member,
                                 @RequestBody(required = false) PreferenceRequest request) {
        PreferenceRequest body = request == null ? new PreferenceRequest(null, null) : request;
        return service.update(memberId(member), body.categories(), body.regions());
    }

    static long memberId(LoginMember member) {
        if (member == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return member.getMemberId();
    }
}
