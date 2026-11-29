package com.popcon.review.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.member.service.AdminActionException;
import com.popcon.review.dto.AdminReportRow;
import com.popcon.review.service.ReportService;
import com.popcon.review.service.ReviewException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** [C] 관리자 신고 처리. /api/admin/** 는 ROLE_ADMIN (SecurityConfig), 서비스에서 DB로 다시 확인한다 */
@RestController
@RequestMapping("/api/admin/reports")
public class AdminReportController {

    private final ReportService reportService;

    public AdminReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    public record HideResult(int closedReports) {
    }

    @GetMapping
    public PageResponse<AdminReportRow> list(@AuthenticationPrincipal LoginMember admin,
                                             @RequestParam(name = "status", defaultValue = "PENDING") String status,
                                             PageRequest page) {
        return reportService.adminList(adminId(admin), status, page);
    }

    /** 대상 숨김 + 같은 대상 신고 모두 처리 */
    @PostMapping("/{reportId}/hide")
    public HideResult hide(@AuthenticationPrincipal LoginMember admin, @PathVariable("reportId") long reportId) {
        return new HideResult(reportService.hideTarget(adminId(admin), reportId));
    }

    /** 문제 없음 */
    @PostMapping("/{reportId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@AuthenticationPrincipal LoginMember admin, @PathVariable("reportId") long reportId) {
        reportService.dismiss(adminId(admin), reportId);
    }

    @ExceptionHandler(ReviewException.class)
    public ResponseEntity<Map<String, String>> handle(ReviewException error) {
        return ResponseEntity.status(error.getStatus()).body(Map.of("message", error.getMessage()));
    }

    @ExceptionHandler(AdminActionException.class)
    public ResponseEntity<Map<String, String>> handle(AdminActionException error) {
        return ResponseEntity.status(error.getStatus()).body(Map.of("message", error.getMessage()));
    }

    private static Long adminId(LoginMember admin) {
        return admin == null ? null : admin.getMemberId();
    }
}
