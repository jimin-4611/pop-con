package com.popcon.stay.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.stay.dto.StayDtos.AdminStayRow;
import com.popcon.stay.dto.StayDtos.Rejection;
import com.popcon.stay.service.StayAdminService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** [B-01] 관리자 숙소 심사. /api/admin/** 는 ROLE_ADMIN만, 처리 직전 AdminGuard가 DB로 다시 확인한다 */
@RestController
@RequestMapping("/api/admin/stays")
public class StayAdminController {

    private final StayAdminService service;

    public StayAdminController(StayAdminService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<AdminStayRow> list(@AuthenticationPrincipal LoginMember admin,
                                           @RequestParam(name = "status", defaultValue = "PENDING") String status,
                                           @ModelAttribute PageRequest page) {
        return service.list(StayControllers.adminId(admin), status, page);
    }

    @PostMapping("/{stayId}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@AuthenticationPrincipal LoginMember admin, @PathVariable("stayId") long stayId) {
        service.approve(StayControllers.adminId(admin), stayId);
    }

    @PostMapping("/{stayId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@AuthenticationPrincipal LoginMember admin, @PathVariable("stayId") long stayId,
                       @RequestBody Rejection rejection) {
        service.reject(StayControllers.adminId(admin), stayId, rejection.reason());
    }

    @PostMapping("/{stayId}/hide")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hide(@AuthenticationPrincipal LoginMember admin, @PathVariable("stayId") long stayId,
                     @RequestBody Rejection rejection) {
        service.hide(StayControllers.adminId(admin), stayId, rejection.reason());
    }
}
