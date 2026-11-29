package com.popcon.recommend.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.recommend.dto.RecommendationDtos.CourseResponse;
import com.popcon.recommend.dto.RecommendationDtos.RecommendationResponse;
import com.popcon.recommend.service.RecommendationService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * [R-01] 내 맞춤 추천 (로그인 필요, /api/my/**), [R-06] 행사 주변 코스 추천 (비회원 공개 GET, /api/events/**).
 */
@RestController
public class RecommendationController {

    private final RecommendationService service;

    public RecommendationController(RecommendationService service) {
        this.service = service;
    }

    @GetMapping("/api/my/recommendations")
    public ResponseEntity<RecommendationResponse> recommendations(@AuthenticationPrincipal LoginMember member,
                                                                  @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.recommend(PreferenceController.memberId(member), size));
    }

    @GetMapping("/api/events/{eventId}/course")
    public CourseResponse course(@PathVariable("eventId") long eventId) {
        return service.course(eventId);
    }
}
