package com.popcon.member.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.dto.AdminActivityRow;
import com.popcon.member.dto.AdminMemberRow;
import com.popcon.member.dto.PartnerRequestRow;
import com.popcon.member.dto.SuspensionHistoryRow;
import com.popcon.member.security.LoginMember;
import com.popcon.member.service.AdminActionException;
import com.popcon.member.service.AdminDashboardService;
import com.popcon.member.service.MemberSuspensionService;
import com.popcon.member.service.PartnerRequestService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 관리자 API. /api/admin/** 는 SecurityConfig에서 ROLE_ADMIN만 통과하고, 서비스가 DB로 한 번 더 확인한다.
 * [A-02] 회원 목록·정지·해제, [A-03] 관계자 신청 승인·반려.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminApiController {

    private final MemberSuspensionService suspensionService;
    private final PartnerRequestService partnerRequestService;
    private final AdminDashboardService dashboardService;

    public AdminApiController(MemberSuspensionService suspensionService,
                              PartnerRequestService partnerRequestService,
                              AdminDashboardService dashboardService) {
        this.suspensionService = suspensionService;
        this.partnerRequestService = partnerRequestService;
        this.dashboardService = dashboardService;
    }

    /** 대시보드: 회원 수, 승인 대기 신청 수, 진행 중 행사 수 */
    @GetMapping("/summary")
    public AdminDashboardService.Summary summary() {
        return dashboardService.summary();
    }

    /** 처리 이력: 정지·해제, 관계자 승인·반려 (최신순) */
    @GetMapping("/activity")
    public PageResponse<AdminActivityRow> activity(PageRequest page) {
        return dashboardService.activity(page);
    }

    public record ReasonRequest(String reason) {
    }

    @GetMapping("/members")
    public PageResponse<AdminMemberRow> members(@RequestParam(name = "status", required = false) String status,
                                                @RequestParam(name = "role", required = false) String role,
                                                @RequestParam(name = "keyword", required = false) String keyword,
                                                PageRequest page) {
        return suspensionService.findMembers(status, role, keyword, page);
    }

    @GetMapping("/members/{memberId}/suspensions")
    public List<SuspensionHistoryRow> suspensions(@PathVariable("memberId") Long memberId) {
        return suspensionService.findHistory(memberId);
    }

    @PostMapping("/members/{memberId}/suspend")
    public ResponseEntity<Void> suspend(@PathVariable("memberId") Long memberId, @RequestBody ReasonRequest body,
                                        @AuthenticationPrincipal LoginMember admin) {
        suspensionService.suspend(memberId, body.reason(), admin.getMemberId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/members/{memberId}/release")
    public ResponseEntity<Void> release(@PathVariable("memberId") Long memberId, @RequestBody ReasonRequest body,
                                        @AuthenticationPrincipal LoginMember admin) {
        suspensionService.release(memberId, body.reason(), admin.getMemberId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/partner-requests")
    public PageResponse<PartnerRequestRow> partnerRequests(
            @RequestParam(name = "status", required = false) String status, PageRequest page) {
        return partnerRequestService.findRequests(status, page);
    }

    @PostMapping("/partner-requests/{requestId}/approve")
    public ResponseEntity<Void> approve(@PathVariable("requestId") Long requestId,
                                        @AuthenticationPrincipal LoginMember admin) {
        partnerRequestService.approve(requestId, admin.getMemberId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/partner-requests/{requestId}/reject")
    public ResponseEntity<Void> reject(@PathVariable("requestId") Long requestId, @RequestBody ReasonRequest body,
                                       @AuthenticationPrincipal LoginMember admin) {
        partnerRequestService.reject(requestId, body.reason(), admin.getMemberId());
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(AdminActionException.class)
    public ResponseEntity<Map<String, String>> handle(AdminActionException e) {
        return ResponseEntity.status(e.getStatus()).body(Map.of("message", e.getMessage()));
    }
}
