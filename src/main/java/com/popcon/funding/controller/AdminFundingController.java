package com.popcon.funding.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.dto.FundingDtos.AdminFundingRow;
import com.popcon.funding.dto.FundingDtos.FundingEditView;
import com.popcon.funding.dto.FundingDtos.RejectRequest;
import com.popcon.funding.service.FundingAdminService;
import com.popcon.member.security.LoginMember;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

/** [F] 관리자 펀딩 심사 (/api/admin/** 는 ROLE_ADMIN) */
@RestController
@RequestMapping("/api/admin/fundings")
public class AdminFundingController {
    private final FundingAdminService service;

    public AdminFundingController(FundingAdminService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminFundingRow>> list(@RequestParam(name = "status", defaultValue = "PENDING") String status,
                                                              @ModelAttribute PageRequest page,
                                                              @AuthenticationPrincipal LoginMember member) {
        return FundingApiController.noStore(service.list(MyFundingController.memberId(member), status, page));
    }

    @GetMapping("/{fundingId}")
    public ResponseEntity<FundingEditView> detail(@PathVariable("fundingId") long fundingId,
                                                  @AuthenticationPrincipal LoginMember member) {
        return FundingApiController.noStore(service.detail(MyFundingController.memberId(member), fundingId));
    }

    @PostMapping("/{fundingId}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable("fundingId") long fundingId, @AuthenticationPrincipal LoginMember member) {
        service.approve(MyFundingController.memberId(member), fundingId);
    }

    @PostMapping("/{fundingId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@PathVariable("fundingId") long fundingId, @RequestBody RejectRequest request,
                       @AuthenticationPrincipal LoginMember member) {
        service.reject(MyFundingController.memberId(member), fundingId, request == null ? null : request.reason());
    }
}
