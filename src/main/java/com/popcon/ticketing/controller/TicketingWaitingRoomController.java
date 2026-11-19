package com.popcon.ticketing.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.dto.TicketingWaitingStatus;
import com.popcon.ticketing.service.TicketingWaitingRoomService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/ticketing/{ticketingId}/waiting-room")
public class TicketingWaitingRoomController {
    private final TicketingWaitingRoomService service;

    public TicketingWaitingRoomController(TicketingWaitingRoomService service) {
        this.service = service;
    }

    @PostMapping("/join")
    public ResponseEntity<TicketingWaitingStatus> join(@PathVariable("ticketingId") long ticketingId,
                                                       @AuthenticationPrincipal LoginMember member) {
        return response(service.join(ticketingId, memberId(member)));
    }

    @GetMapping("/status")
    public ResponseEntity<TicketingWaitingStatus> status(@PathVariable("ticketingId") long ticketingId,
                                                         @AuthenticationPrincipal LoginMember member) {
        return response(service.status(ticketingId, memberId(member)));
    }

    private static long memberId(LoginMember member) {
        if (member == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (member.isSuspended()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return member.getMemberId();
    }

    private static ResponseEntity<TicketingWaitingStatus> response(TicketingWaitingStatus status) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(status);
    }
}
