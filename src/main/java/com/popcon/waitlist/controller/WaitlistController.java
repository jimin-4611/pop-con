package com.popcon.waitlist.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.dto.AfterSaleDtos.CancelResult;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.dto.WaitlistDtos.JoinRequest;
import com.popcon.waitlist.dto.WaitlistDtos.MyWaitlist;
import com.popcon.waitlist.dto.WaitlistDtos.MyWaitlists;
import com.popcon.waitlist.dto.WaitlistDtos.WaitlistStatus;
import com.popcon.waitlist.service.WaitlistOfferService;
import com.popcon.waitlist.service.WaitlistService;
import com.popcon.waitlist.service.WaitlistTransferService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * [W-01] 대기 신청·조회·취소, [W-04] 구매권 구매·포기, [W][T-21] 대기열 양도.
 * 대기 상태 조회(GET /api/ticketing/{id}/waitlist)만 비회원 공개이고 나머지는 로그인 필요 (SecurityConfig).
 * 정지 계정은 새 신청·구매를 못 하고, 조회·대기 취소·구매권 포기는 할 수 있다.
 */
@RestController
@Profile("cluster")
public class WaitlistController {
    private final WaitlistService waitlistService;
    private final WaitlistOfferService offerService;
    private final WaitlistTransferService transferService;

    public WaitlistController(WaitlistService waitlistService, WaitlistOfferService offerService,
                              WaitlistTransferService transferService) {
        this.waitlistService = waitlistService;
        this.offerService = offerService;
        this.transferService = transferService;
    }

    @GetMapping("/api/ticketing/{ticketingId}/waitlist")
    public ResponseEntity<WaitlistStatus> status(@PathVariable("ticketingId") long ticketingId,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(waitlistService.status(ticketingId, member == null ? null : member.getMemberId()));
    }

    @PostMapping("/api/ticketing/{ticketingId}/waitlist")
    public ResponseEntity<MyWaitlist> join(@PathVariable("ticketingId") long ticketingId,
                                           @RequestBody JoinRequest request,
                                           @AuthenticationPrincipal LoginMember member) {
        return noStore(waitlistService.join(ticketingId, activeMemberId(member), request));
    }

    @GetMapping("/api/my/waitlists")
    public ResponseEntity<MyWaitlists> mine(@AuthenticationPrincipal LoginMember member) {
        return noStore(waitlistService.mine(memberId(member)));
    }

    @PostMapping("/api/my/waitlists/{waitlistId}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable("waitlistId") long waitlistId,
                                       @AuthenticationPrincipal LoginMember member) {
        waitlistService.cancel(memberId(member), waitlistId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /** 구매권 좌석으로 결제 전 예매를 만든다. 이후 결제는 /api/ticketing/reservations/{reservationId}/payment/** */
    @PostMapping("/api/my/waitlists/{waitlistId}/purchase")
    public ResponseEntity<HoldResponse> purchase(@PathVariable("waitlistId") long waitlistId,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(offerService.purchase(activeMemberId(member), waitlistId));
    }

    @PostMapping("/api/my/waitlists/{waitlistId}/decline")
    public ResponseEntity<Void> decline(@PathVariable("waitlistId") long waitlistId,
                                        @AuthenticationPrincipal LoginMember member) {
        offerService.decline(memberId(member), waitlistId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/api/my/tickets/{ticketId}/waitlist-transfer")
    public ResponseEntity<CancelResult> transferToWaitlist(@PathVariable("ticketId") long ticketId,
                                                           @AuthenticationPrincipal LoginMember member) {
        return noStore(transferService.transferToWaitlist(activeMemberId(member), ticketId));
    }

    static long memberId(LoginMember member) {
        if (member == null) throw new BookingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    /** 새 거래(신청·구매·양도)는 정지 계정을 막는다 (AGENTS.md 7장) */
    static long activeMemberId(LoginMember member) {
        long id = memberId(member);
        if (member.isSuspended()) throw new BookingException(HttpStatus.FORBIDDEN, "이용이 제한된 계정이에요.");
        return id;
    }

    static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
