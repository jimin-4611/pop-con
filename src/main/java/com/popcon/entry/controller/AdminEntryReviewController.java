package com.popcon.entry.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.entry.dto.EntryRows.EntryReviewRow;
import com.popcon.entry.service.EntryReviewService;
import com.popcon.member.security.LoginMember;
import com.popcon.member.service.AdminActionException;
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

import java.util.Map;

/** [P] 관리자 일반예매 행사 심사. /api/admin/** 는 ROLE_ADMIN, 서비스에서 DB로 다시 확인 */
@RestController
@RequestMapping("/api/admin/entry-events")
public class AdminEntryReviewController {

    private final EntryReviewService service;

    public AdminEntryReviewController(EntryReviewService service) {
        this.service = service;
    }

    public record Rejection(String reason) {
    }

    @GetMapping
    public PageResponse<EntryReviewRow> list(@AuthenticationPrincipal LoginMember admin,
                                             @RequestParam(name = "status", defaultValue = "PENDING")
                                             EntryReviewService.Status status,
                                             PageRequest page) {
        return service.list(adminId(admin), status, page);
    }

    @PostMapping("/{eventId}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@AuthenticationPrincipal LoginMember admin, @PathVariable("eventId") long eventId) {
        service.approve(adminId(admin), eventId);
    }

    @PostMapping("/{eventId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@AuthenticationPrincipal LoginMember admin, @PathVariable("eventId") long eventId,
                       @RequestBody Rejection rejection) {
        service.reject(adminId(admin), eventId, rejection == null ? null : rejection.reason());
    }

    @ExceptionHandler(AdminActionException.class)
    public ResponseEntity<Map<String, String>> handle(AdminActionException error) {
        return ResponseEntity.status(error.getStatus()).body(Map.of("message", error.getMessage()));
    }

    private static Long adminId(LoginMember admin) {
        return admin == null ? null : admin.getMemberId();
    }
}
