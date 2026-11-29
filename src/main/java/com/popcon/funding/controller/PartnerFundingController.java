package com.popcon.funding.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.dto.FundingDtos.BackerRow;
import com.popcon.funding.dto.FundingDtos.FundingEditView;
import com.popcon.funding.dto.FundingDtos.FundingForm;
import com.popcon.funding.dto.FundingDtos.PartnerFundingRow;
import com.popcon.funding.dto.FundingDtos.PostForm;
import com.popcon.funding.dto.FundingDtos.SavedFunding;
import com.popcon.funding.dto.FundingDtos.VersionRequest;
import com.popcon.funding.service.FundingPartnerService;
import com.popcon.member.security.LoginMember;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** [F] 관계자 펀딩 관리 (/api/partner/** 는 ROLE_PARTNER). 행사 주최 유형·소유자 검증은 서비스가 한다 */
@RestController
@RequestMapping("/api/partner/fundings")
public class PartnerFundingController {
    private final FundingPartnerService service;

    public PartnerFundingController(FundingPartnerService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<PageResponse<PartnerFundingRow>> list(@ModelAttribute PageRequest page,
                                                                @AuthenticationPrincipal LoginMember member) {
        return FundingApiController.noStore(service.list(MyFundingController.memberId(member), page));
    }

    @GetMapping("/{fundingId}")
    public ResponseEntity<FundingEditView> detail(@PathVariable("fundingId") long fundingId,
                                                  @AuthenticationPrincipal LoginMember member) {
        return FundingApiController.noStore(service.detail(MyFundingController.memberId(member), fundingId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SavedFunding create(@RequestBody FundingForm form, @AuthenticationPrincipal LoginMember member) {
        return service.create(MyFundingController.memberId(member), form);
    }

    @PutMapping("/{fundingId}")
    public SavedFunding update(@PathVariable("fundingId") long fundingId, @RequestBody FundingForm form,
                               @AuthenticationPrincipal LoginMember member) {
        return service.update(MyFundingController.memberId(member), fundingId, form);
    }

    @PostMapping("/{fundingId}/submit")
    public SavedFunding submit(@PathVariable("fundingId") long fundingId, @RequestBody VersionRequest request,
                               @AuthenticationPrincipal LoginMember member) {
        return service.submit(MyFundingController.memberId(member), fundingId, request == null ? null : request.version());
    }

    @PostMapping("/{fundingId}/cancel")
    public SavedFunding cancel(@PathVariable("fundingId") long fundingId, @AuthenticationPrincipal LoginMember member) {
        return service.cancel(MyFundingController.memberId(member), fundingId);
    }

    @PostMapping("/{fundingId}/notices")
    @ResponseStatus(HttpStatus.CREATED)
    public void notice(@PathVariable("fundingId") long fundingId, @RequestBody PostForm form,
                       @AuthenticationPrincipal LoginMember member) {
        service.postNotice(MyFundingController.memberId(member), fundingId, form == null ? null : form.content());
    }

    @GetMapping("/{fundingId}/backers")
    public ResponseEntity<PageResponse<BackerRow>> backers(@PathVariable("fundingId") long fundingId,
                                                           @ModelAttribute PageRequest page,
                                                           @AuthenticationPrincipal LoginMember member) {
        return FundingApiController.noStore(service.backers(MyFundingController.memberId(member), fundingId, page));
    }
}
