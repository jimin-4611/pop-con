package com.popcon.ticketbook.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketbook.dto.TicketbookDtos.Entry;
import com.popcon.ticketbook.dto.TicketbookDtos.RecapStats;
import com.popcon.ticketbook.dto.TicketbookDtos.RecordRequest;
import com.popcon.ticketbook.dto.TicketbookDtos.TicketbookPage;
import com.popcon.ticketbook.service.TicketbookException;
import com.popcon.ticketbook.service.TicketbookService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * [H-01] 티켓북, [H-02] 관람 메모·별점, [H-04] 연말 결산 API (/api/my/**, 로그인 필요).
 * 정지 회원은 조회만 된다 (메모 저장 PUT은 SuspendedMemberInterceptor가 막는다).
 */
@RestController
@RequestMapping("/api/my")
public class TicketbookApiController {

    private final TicketbookService ticketbookService;

    public TicketbookApiController(TicketbookService ticketbookService) {
        this.ticketbookService = ticketbookService;
    }

    @GetMapping("/ticketbook")
    public ResponseEntity<TicketbookPage> ticketbook(@RequestParam(name = "year", required = false) Integer year,
                                                     @AuthenticationPrincipal LoginMember member) {
        return noStore(ticketbookService.ticketbook(memberId(member), year));
    }

    @PutMapping("/ticketbook/{eventId}/record")
    public ResponseEntity<Entry> saveRecord(@PathVariable("eventId") long eventId, @RequestBody RecordRequest request,
                                            @AuthenticationPrincipal LoginMember member) {
        return noStore(ticketbookService.saveRecord(memberId(member), eventId, request));
    }

    @GetMapping("/recap/{year}")
    public ResponseEntity<RecapStats> recap(@PathVariable("year") int year,
                                            @AuthenticationPrincipal LoginMember member) {
        return noStore(ticketbookService.recap(memberId(member), year));
    }

    @ExceptionHandler(TicketbookException.class)
    public ResponseEntity<Map<String, String>> handle(TicketbookException e) {
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getMessage()));
    }

    private static long memberId(LoginMember member) {
        if (member == null) throw new TicketbookException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
