package com.popcon.entry.controller;

import com.popcon.entry.service.EntryException;
import com.popcon.entry.service.EntryTicketService;
import com.popcon.member.security.LoginMember;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * [P] 입장권 API. 권종 목록은 비회원 공개(GET /api/events/**), 선점·확정·포기·내 구매·구매 취소는 로그인 회원
 * (/api/booking/**, /api/my/** 는 SecurityConfig anyRequest().authenticated()).
 */
@RestController
public class EntryTicketController {

    private final EntryTicketService service;

    public EntryTicketController(EntryTicketService service) {
        this.service = service;
    }

    public record HoldRequest(Long ticketTypeId, Integer qty) {
    }

    @GetMapping("/api/events/{eventId}/entry-tickets")
    public EntryTicketService.EntryTickets types(@PathVariable("eventId") long eventId) {
        EntryTicketService.EntryTickets tickets = service.listTypes(eventId);
        if (tickets == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return tickets;
    }

    @PostMapping("/api/booking/entry/holds")
    @ResponseStatus(HttpStatus.CREATED)
    public EntryTicketService.HoldView hold(@AuthenticationPrincipal LoginMember member,
                                            @RequestBody HoldRequest request) {
        if (request.ticketTypeId() == null || request.qty() == null) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "권종과 매수를 골라 주세요.");
        }
        return service.hold(requireLogin(member), request.ticketTypeId(), request.qty());
    }

    @GetMapping("/api/booking/entry/holds/{holdId}")
    public EntryTicketService.HoldView find(@AuthenticationPrincipal LoginMember member,
                                            @PathVariable("holdId") long holdId) {
        return service.findOwn(requireLogin(member), holdId);
    }

    @PostMapping("/api/booking/entry/holds/{holdId}/confirm")
    public EntryTicketService.HoldView confirm(@AuthenticationPrincipal LoginMember member,
                                               @PathVariable("holdId") long holdId) {
        return service.confirm(requireLogin(member), holdId);
    }

    @DeleteMapping("/api/booking/entry/holds/{holdId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@AuthenticationPrincipal LoginMember member, @PathVariable("holdId") long holdId) {
        service.release(requireLogin(member), holdId);
    }

    @GetMapping("/api/my/entry-purchases")
    public List<EntryTicketService.HoldView> mine(@AuthenticationPrincipal LoginMember member) {
        return service.myHolds(requireLogin(member));
    }

    /** [P] 확정 구매 취소 (구매 단위). 결제한 구매는 전액 환불 요청을 남긴다 */
    @PostMapping("/api/my/entry-purchases/{holdId}/cancel")
    public EntryTicketService.HoldView cancel(@AuthenticationPrincipal LoginMember member,
                                              @PathVariable("holdId") long holdId) {
        return service.cancel(requireLogin(member), holdId);
    }

    @ExceptionHandler(EntryException.class)
    public ResponseEntity<Map<String, String>> handle(EntryException error) {
        return ResponseEntity.status(error.getStatus()).body(Map.of("message", error.getMessage()));
    }

    private static long requireLogin(LoginMember member) {
        if (member == null) {
            throw new EntryException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        }
        return member.getMemberId();
    }
}
