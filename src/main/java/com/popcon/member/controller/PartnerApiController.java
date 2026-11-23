package com.popcon.member.controller;

import com.popcon.event.ai.SeatMapAnalysis;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.PartnerRequest;
import com.popcon.member.dto.PartnerTypeRow;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import com.popcon.member.security.LoginMember;
import com.popcon.member.service.AdminActionException;
import com.popcon.member.service.PartnerSeatMapService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 관계자 API. /api/partner/** 는 SecurityConfig에서 ROLE_PARTNER만 통과하고, 여기서 DB로 한 번 더 확인한다
 * (세션의 권한은 로그인 시점 값이다).
 * [M-08] 내 관계자 정보: 승인받은 유형과 승인된 신청 내용. 읽기만 한다.
 * TODO(확인 필요): 기능설계서에 없는 경로. 팀 확인 후 확정한다.
 */
@RestController
@RequestMapping("/api/partner")
public class PartnerApiController {

    private final MemberMapper memberMapper;
    private final PartnerRequestMapper requestMapper;
    private final PartnerSeatMapService seatMapService;

    public PartnerApiController(MemberMapper memberMapper, PartnerRequestMapper requestMapper,
                                PartnerSeatMapService seatMapService) {
        this.memberMapper = memberMapper;
        this.requestMapper = requestMapper;
        this.seatMapService = seatMapService;
    }

    /** imageBase64: data URL 앞부분("data:image/jpeg;base64,")을 뗀 값 */
    public record SeatMapRequest(String imageBase64, String mediaType) {
    }

    /** 승인된 신청이 없으면(직접 권한을 받은 계정) 신청 관련 값은 null */
    public record PartnerProfile(String organization, String managerName, String contact, String contactEmail,
                                 String bizNo, String introduction, String plannedEventName,
                                 LocalDateTime requestedAt, LocalDateTime approvedAt, List<PartnerTypeRow> types) {
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(@AuthenticationPrincipal LoginMember loginMember) {
        Member member = activePartner(loginMember);
        if (member == null) {
            return forbidden();
        }
        PartnerRequest approved = requestMapper.findLatestApprovedByMemberId(member.getMemberId());
        List<PartnerTypeRow> types = requestMapper.findApprovedTypes(member.getMemberId());
        if (approved == null) {
            return ResponseEntity.ok(new PartnerProfile(null, null, null, null, null, null, null, null, null, types));
        }
        return ResponseEntity.ok(new PartnerProfile(approved.getOrganization(), approved.getManagerName(),
                approved.getContact(), approved.getContactEmail(), approved.getBizNo(), approved.getIntroduction(),
                approved.getPlannedEventName(), approved.getCreatedAt(), approved.getReviewedAt(), types));
    }

    /**
     * 행사 등록: 좌석 배치도 사진을 읽어 구역 초안을 돌려준다. 저장은 하지 않는다.
     * TODO(확인 필요): 기능설계서에 없는 경로. 팀 확인 후 확정한다.
     */
    @PostMapping("/seat-map/analyze")
    public ResponseEntity<?> analyzeSeatMap(@RequestBody SeatMapRequest body,
                                            @AuthenticationPrincipal LoginMember loginMember) {
        Member member = activePartner(loginMember);
        if (member == null) {
            return forbidden();
        }
        SeatMapAnalysis result = seatMapService.analyze(member.getMemberId(), body.imageBase64(), body.mediaType());
        return ResponseEntity.ok(result);
    }

    @ExceptionHandler(AdminActionException.class)
    public ResponseEntity<Map<String, String>> handle(AdminActionException e) {
        return ResponseEntity.status(e.getStatus()).body(Map.of("message", e.getMessage()));
    }

    /**
     * 세션 권한은 로그인 시점 값이라 DB로 다시 확인한다. 정지 회원은 조회만 되고,
     * 상태를 바꾸는 요청(POST)은 SuspendedMemberInterceptor가 먼저 막는다.
     */
    private Member activePartner(LoginMember loginMember) {
        Member member = memberMapper.findById(loginMember.getMemberId());
        boolean ok = member != null && "ROLE_PARTNER".equals(member.getRole()) && !"WITHDRAWN".equals(member.getStatus());
        return ok ? member : null;
    }

    private static ResponseEntity<Map<String, String>> forbidden() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "관계자 권한이 없습니다."));
    }
}
