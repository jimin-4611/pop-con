package com.popcon.event.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.event.service.WishlistService;
import com.popcon.member.security.LoginMember;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** [C-07] 로그인한 회원의 행사 찜 API. */
@RestController
@RequestMapping("/api/my/wishlist")
public class WishlistController {
    private final WishlistService service;

    public WishlistController(WishlistService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<EventSummaryResponse> list(@AuthenticationPrincipal LoginMember member,
                                                    @ModelAttribute PageRequest page) {
        return service.list(memberId(member), page);
    }

    @PutMapping("/{eventId}")
    public EventSummaryResponse add(@AuthenticationPrincipal LoginMember member, @PathVariable("eventId") long eventId) {
        return service.add(memberId(member), eventId);
    }

    @DeleteMapping("/{eventId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal LoginMember member, @PathVariable("eventId") long eventId) {
        service.remove(memberId(member), eventId);
    }

    private static long memberId(LoginMember member) {
        if (member == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (member.isSuspended()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return member.getMemberId();
    }
}
