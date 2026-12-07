package com.popcon.ticketing.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.member.service.AdminActionException;
import com.popcon.ticketing.dto.TicketingReviewRow;
import com.popcon.ticketing.service.TicketingReviewService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/ticketing")
public class TicketingReviewController {
    private final TicketingReviewService service;

    public TicketingReviewController(TicketingReviewService service) {
        this.service = service;
    }

    public record Rejection(String reason) {}

    /** [P] version: 관리자가 본 목록 행의 version */
    public record Approval(Integer version) {}

    @GetMapping
    public PageResponse<TicketingReviewRow> list(@AuthenticationPrincipal LoginMember admin,
            @RequestParam(name = "status", defaultValue = "PENDING") TicketingReviewService.Status status,
            PageRequest page) {
        return service.list(adminId(admin), status, page);
    }

    @PostMapping("/{eventId}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@AuthenticationPrincipal LoginMember admin, @PathVariable("eventId") long eventId,
                        @RequestBody(required = false) Approval approval) {
        if (approval == null || approval.version() == null) {
            throw new AdminActionException(HttpStatus.BAD_REQUEST, "심사한 내용의 버전 정보가 없어요. 목록을 새로 불러와 주세요.");
        }
        service.approve(adminId(admin), eventId, approval.version());
    }

    @PostMapping("/{eventId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@AuthenticationPrincipal LoginMember admin, @PathVariable("eventId") long eventId,
                       @RequestBody Rejection rejection) {
        service.reject(adminId(admin), eventId, rejection.reason());
    }

    @ExceptionHandler(AdminActionException.class)
    public ResponseEntity<Map<String, String>> handle(AdminActionException error) {
        return ResponseEntity.status(error.getStatus()).body(Map.of("message", error.getMessage()));
    }

    /** [A] 목록 필터에 없는 심사 상태 (?status=FOO) */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> invalidFilter() {
        return ResponseEntity.badRequest().body(Map.of("message", INVALID_STATUS_MESSAGE));
    }

    public static final String INVALID_STATUS_MESSAGE = "심사 상태는 PENDING, APPROVED, REJECTED 중 하나로 골라 주세요.";

    private Long adminId(LoginMember admin) {
        return admin == null ? null : admin.getMemberId();
    }
}
