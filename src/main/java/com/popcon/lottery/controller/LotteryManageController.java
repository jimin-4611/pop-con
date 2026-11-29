package com.popcon.lottery.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.lottery.dto.LotteryDtos.LotteryForm;
import com.popcon.lottery.dto.LotteryDtos.ManagedTicketing;
import com.popcon.lottery.service.LotteryManageService;
import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.service.BookingException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * [L-01] 추첨 설정. /api/partner/** 는 ROLE_PARTNER(자기 행사만, 소유자 검증은 서비스), /api/admin/** 는 ROLE_ADMIN (SecurityConfig).
 */
@RestController
@Profile("cluster")
public class LotteryManageController {
    private final LotteryManageService service;

    public LotteryManageController(LotteryManageService service) {
        this.service = service;
    }

    @GetMapping("/api/partner/lottery/ticketings")
    public ResponseEntity<PageResponse<ManagedTicketing>> partnerList(@ModelAttribute PageRequest page,
                                                                      @AuthenticationPrincipal LoginMember member) {
        return noStore(service.list(actorId(member), page));
    }

    @PutMapping("/api/partner/ticketing/{ticketingId}/lottery")
    public ResponseEntity<ManagedTicketing> partnerSave(@PathVariable("ticketingId") long ticketingId,
                                                        @RequestBody LotteryForm form,
                                                        @AuthenticationPrincipal LoginMember member) {
        return noStore(service.save(actorId(member), ticketingId, form));
    }

    @PostMapping("/api/partner/ticketing/{ticketingId}/lottery/cancel")
    public ResponseEntity<ManagedTicketing> partnerCancel(@PathVariable("ticketingId") long ticketingId,
                                                          @AuthenticationPrincipal LoginMember member) {
        return noStore(service.cancel(actorId(member), ticketingId));
    }

    @GetMapping("/api/admin/lottery/ticketings")
    public ResponseEntity<PageResponse<ManagedTicketing>> adminList(@ModelAttribute PageRequest page,
                                                                    @AuthenticationPrincipal LoginMember member) {
        requireAdminSession(member);
        return noStore(service.list(null, page));
    }

    @PutMapping("/api/admin/ticketing/{ticketingId}/lottery")
    public ResponseEntity<ManagedTicketing> adminSave(@PathVariable("ticketingId") long ticketingId,
                                                      @RequestBody LotteryForm form,
                                                      @AuthenticationPrincipal LoginMember member) {
        requireAdminSession(member);
        return noStore(service.save(null, ticketingId, form));
    }

    @PostMapping("/api/admin/ticketing/{ticketingId}/lottery/cancel")
    public ResponseEntity<ManagedTicketing> adminCancel(@PathVariable("ticketingId") long ticketingId,
                                                        @AuthenticationPrincipal LoginMember member) {
        requireAdminSession(member);
        return noStore(service.cancel(null, ticketingId));
    }

    /** 관계자 ID (소유자 검증용). 정지 계정은 설정을 바꿀 수 없다 */
    private static long actorId(LoginMember member) {
        if (member == null) throw new BookingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        if (member.isSuspended()) throw new BookingException(HttpStatus.FORBIDDEN, "이용이 제한된 계정이에요.");
        return member.getMemberId();
    }

    /** 역할 검사는 SecurityConfig가 한다. 여기서는 로그인 세션만 확인 */
    private static void requireAdminSession(LoginMember member) {
        if (member == null) throw new BookingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
