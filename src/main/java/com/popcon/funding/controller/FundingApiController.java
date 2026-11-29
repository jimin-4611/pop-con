package com.popcon.funding.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.dto.FundingDtos.FundingCard;
import com.popcon.funding.dto.FundingDtos.FundingDetail;
import com.popcon.funding.dto.FundingDtos.FundingTypeView;
import com.popcon.funding.dto.FundingDtos.PostView;
import com.popcon.funding.service.FundingQueryService;
import com.popcon.member.security.LoginMember;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** [F] 펀딩 공개 조회. 비회원도 본다 (SecurityConfig의 GET /api/fundings/** 공개 규칙) */
@RestController
public class FundingApiController {
    private final FundingQueryService queryService;

    public FundingApiController(FundingQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/api/funding-types")
    public List<FundingTypeView> types() {
        return queryService.types();
    }

    /** state: ALL / ONGOING / UPCOMING / CLOSED, sort: ENDING(마감 임박) / LATEST / POPULAR */
    @GetMapping("/api/fundings")
    public ResponseEntity<PageResponse<FundingCard>> list(@RequestParam(name = "typeCode", required = false) String typeCode,
                                                         @RequestParam(name = "eventId", required = false) Long eventId,
                                                         @RequestParam(name = "state", required = false) String state,
                                                         @RequestParam(name = "sort", required = false) String sort,
                                                         @ModelAttribute PageRequest page) {
        return noStore(queryService.list(typeCode, eventId, state, sort, page));
    }

    @GetMapping("/api/fundings/{fundingId}")
    public ResponseEntity<FundingDetail> detail(@PathVariable("fundingId") long fundingId,
                                                @AuthenticationPrincipal LoginMember member) {
        return noStore(queryService.detail(fundingId, member == null ? null : member.getMemberId()));
    }

    /** type: NOTICE(개설자 소식) / COMMENT(응원 댓글) */
    @GetMapping("/api/fundings/{fundingId}/posts")
    public ResponseEntity<PageResponse<PostView>> posts(@PathVariable("fundingId") long fundingId,
                                                        @RequestParam(name = "type", defaultValue = "COMMENT") String type,
                                                        @ModelAttribute PageRequest page,
                                                        @AuthenticationPrincipal LoginMember member) {
        return noStore(queryService.posts(fundingId, type, member == null ? null : member.getMemberId(), page));
    }

    /** 모인 금액·남은 수량이 계속 바뀌므로 캐시하지 않는다 */
    static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
