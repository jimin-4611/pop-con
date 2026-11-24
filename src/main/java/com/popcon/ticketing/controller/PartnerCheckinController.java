package com.popcon.ticketing.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.dto.AfterSaleDtos.CheckinRequest;
import com.popcon.ticketing.dto.AfterSaleDtos.CheckinResult;
import com.popcon.ticketing.dto.AfterSaleDtos.CheckinSummary;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.TicketCheckService;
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

/** [T-16] 관계자 검표. /api/partner/** 라 ROLE_PARTNER만 들어오고, 행사 소유자 확인은 서비스에서 한다 */
@RestController
@Profile("cluster")
public class PartnerCheckinController {
    private final TicketCheckService ticketCheckService;

    public PartnerCheckinController(TicketCheckService ticketCheckService) {
        this.ticketCheckService = ticketCheckService;
    }

    @GetMapping("/api/partner/ticketing/{ticketingId}/checkin")
    public ResponseEntity<CheckinSummary> summary(@PathVariable("ticketingId") long ticketingId,
                                                  @AuthenticationPrincipal LoginMember member) {
        return noStore(ticketCheckService.summary(ticketingId, partnerId(member)));
    }

    @PostMapping("/api/partner/ticketing/{ticketingId}/checkin")
    public ResponseEntity<CheckinResult> checkin(@PathVariable("ticketingId") long ticketingId,
                                                 @RequestBody CheckinRequest request,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(ticketCheckService.checkin(ticketingId, partnerId(member), request.payload()));
    }

    private static long partnerId(LoginMember member) {
        if (member == null) throw new BookingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        if (member.isSuspended()) throw new BookingException(HttpStatus.FORBIDDEN, "이용이 제한된 계정이에요.");
        return member.getMemberId();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
