package com.popcon.funding.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.dto.FundingDtos.FundingCard;
import com.popcon.funding.dto.FundingDtos.PledgeRequest;
import com.popcon.funding.dto.FundingDtos.PledgeView;
import com.popcon.funding.dto.FundingDtos.PostForm;
import com.popcon.funding.service.FundingException;
import com.popcon.funding.service.FundingPledgeService;
import com.popcon.funding.service.FundingPostService;
import com.popcon.funding.service.FundingWishService;
import com.popcon.member.security.LoginMember;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * [F] 로그인 회원의 후원·찜·응원 댓글 (/api/my/** 는 로그인 필요).
 * 정지 계정의 POST·PUT·DELETE는 SuspendedMemberInterceptor가 막는다.
 * TODO(확인 필요): 정지 계정도 후원 취소는 되게 할지 (예매 취소처럼). 된다면 인터셉터 허용 경로에 취소 API를 더한다.
 */
@RestController
public class MyFundingController {
    private final FundingPledgeService pledgeService;
    private final FundingWishService wishService;
    private final FundingPostService postService;

    public MyFundingController(FundingPledgeService pledgeService, FundingWishService wishService,
                               FundingPostService postService) {
        this.pledgeService = pledgeService;
        this.wishService = wishService;
        this.postService = postService;
    }

    @GetMapping("/api/my/funding-pledges")
    public ResponseEntity<PageResponse<PledgeView>> pledges(@ModelAttribute PageRequest page,
                                                            @AuthenticationPrincipal LoginMember member) {
        return FundingApiController.noStore(pledgeService.myPledges(memberId(member), page));
    }

    @GetMapping("/api/my/funding-pledges/{pledgeId}")
    public ResponseEntity<PledgeView> pledge(@PathVariable("pledgeId") long pledgeId,
                                             @AuthenticationPrincipal LoginMember member) {
        return FundingApiController.noStore(pledgeService.myPledge(memberId(member), pledgeId));
    }

    /** 화면이 테스트 결제 버튼을 보여 줄지 */
    @GetMapping("/api/my/funding-payment")
    public Map<String, Boolean> paymentMode() {
        return Map.of("testPayment", pledgeService.isTestPaymentEnabled());
    }

    /** 후원 선점. 금액은 받지 않는다 */
    @PostMapping("/api/my/fundings/{fundingId}/pledges")
    @ResponseStatus(HttpStatus.CREATED)
    public PledgeView createPledge(@PathVariable("fundingId") long fundingId, @RequestBody PledgeRequest request,
                                   @AuthenticationPrincipal LoginMember member) {
        return pledgeService.pledge(memberId(member), fundingId, request);
    }

    /** TODO(확인 필요): 결제 서버 FUNDING 연동 전 테스트 결제 확정 */
    @PostMapping("/api/my/funding-pledges/{pledgeId}/test-pay")
    public PledgeView testPay(@PathVariable("pledgeId") long pledgeId, @AuthenticationPrincipal LoginMember member) {
        return pledgeService.confirmTestPayment(memberId(member), pledgeId);
    }

    @PostMapping("/api/my/funding-pledges/{pledgeId}/cancel")
    public PledgeView cancel(@PathVariable("pledgeId") long pledgeId, @AuthenticationPrincipal LoginMember member) {
        return pledgeService.cancel(memberId(member), pledgeId);
    }

    @GetMapping("/api/my/funding-wishes")
    public ResponseEntity<PageResponse<FundingCard>> wishes(@ModelAttribute PageRequest page,
                                                            @AuthenticationPrincipal LoginMember member) {
        return FundingApiController.noStore(wishService.myWishes(memberId(member), page));
    }

    @PutMapping("/api/my/funding-wishes/{fundingId}")
    public Map<String, Boolean> wish(@PathVariable("fundingId") long fundingId,
                                     @AuthenticationPrincipal LoginMember member) {
        return Map.of("wished", wishService.wish(memberId(member), fundingId));
    }

    @DeleteMapping("/api/my/funding-wishes/{fundingId}")
    public Map<String, Boolean> unwish(@PathVariable("fundingId") long fundingId,
                                       @AuthenticationPrincipal LoginMember member) {
        return Map.of("wished", wishService.unwish(memberId(member), fundingId));
    }

    @PostMapping("/api/my/fundings/{fundingId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public void comment(@PathVariable("fundingId") long fundingId, @RequestBody PostForm form,
                        @AuthenticationPrincipal LoginMember member) {
        postService.comment(memberId(member), fundingId, form == null ? null : form.content());
    }

    @DeleteMapping("/api/my/funding-posts/{postId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePost(@PathVariable("postId") long postId, @AuthenticationPrincipal LoginMember member) {
        postService.deleteOwn(memberId(member), postId);
    }

    static long memberId(LoginMember member) {
        if (member == null) throw new FundingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }
}
