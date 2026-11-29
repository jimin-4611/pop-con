package com.popcon.lottery.controller;

import com.popcon.lottery.dto.LotteryDtos.EntryRequest;
import com.popcon.lottery.dto.LotteryDtos.LotteryInfo;
import com.popcon.lottery.dto.LotteryDtos.MyEntries;
import com.popcon.lottery.dto.LotteryDtos.MyEntry;
import com.popcon.lottery.service.LotteryService;
import com.popcon.lottery.service.LotteryWinService;
import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.service.BookingException;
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
 * [L-01] 추첨 안내, [L-02] 응모·취소, [L-04] 당첨 좌석 결제·포기, [L-05] 내 응모.
 * 추첨 안내(GET /api/ticketing/{id}/lottery)만 비회원 공개 (SecurityConfig). 결제는 기존 예매 결제 API를 쓴다.
 */
@RestController
@Profile("cluster")
public class LotteryController {
    private final LotteryService lotteryService;
    private final LotteryWinService winService;

    public LotteryController(LotteryService lotteryService, LotteryWinService winService) {
        this.lotteryService = lotteryService;
        this.winService = winService;
    }

    @GetMapping("/api/ticketing/{ticketingId}/lottery")
    public ResponseEntity<LotteryInfo> info(@PathVariable("ticketingId") long ticketingId,
                                            @AuthenticationPrincipal LoginMember member) {
        return noStore(lotteryService.info(ticketingId, member == null ? null : member.getMemberId()));
    }

    @PostMapping("/api/ticketing/{ticketingId}/lottery/entries")
    public ResponseEntity<MyEntry> enter(@PathVariable("ticketingId") long ticketingId,
                                         @RequestBody EntryRequest request,
                                         @AuthenticationPrincipal LoginMember member) {
        return noStore(lotteryService.enter(ticketingId, activeMemberId(member), request));
    }

    @GetMapping("/api/my/lottery-entries")
    public ResponseEntity<MyEntries> mine(@AuthenticationPrincipal LoginMember member) {
        return noStore(lotteryService.mine(memberId(member)));
    }

    @PostMapping("/api/my/lottery-entries/{entryId}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable("entryId") long entryId,
                                       @AuthenticationPrincipal LoginMember member) {
        lotteryService.cancel(memberId(member), entryId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /** 당첨 좌석으로 결제 전 예매를 만든다. 이후 결제는 /api/ticketing/reservations/{reservationId}/payment/** */
    @PostMapping("/api/my/lottery-entries/{entryId}/purchase")
    public ResponseEntity<HoldResponse> purchase(@PathVariable("entryId") long entryId,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(winService.purchase(activeMemberId(member), entryId));
    }

    @PostMapping("/api/my/lottery-entries/{entryId}/forfeit")
    public ResponseEntity<Void> forfeit(@PathVariable("entryId") long entryId,
                                        @AuthenticationPrincipal LoginMember member) {
        winService.forfeit(memberId(member), entryId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static long memberId(LoginMember member) {
        if (member == null) throw new BookingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    /** 새 거래(응모·결제)는 정지 계정을 막는다 (AGENTS.md 7장) */
    private static long activeMemberId(LoginMember member) {
        long id = memberId(member);
        if (member.isSuspended()) throw new BookingException(HttpStatus.FORBIDDEN, "이용이 제한된 계정이에요.");
        return id;
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
