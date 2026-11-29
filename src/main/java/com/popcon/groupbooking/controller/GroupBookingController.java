package com.popcon.groupbooking.controller;

import com.popcon.groupbooking.dto.GroupBookingDtos.GroupView;
import com.popcon.groupbooking.dto.GroupBookingDtos.InvitePreview;
import com.popcon.groupbooking.dto.GroupBookingDtos.SeatSelectionRequest;
import com.popcon.groupbooking.service.GroupBookingService;
import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.service.BookingException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * [T-20] 그룹 예매: 만들기, 초대 코드로 참여·나가기, 방장의 좌석 선택·해산, 방 상태 조회.
 * 모두 로그인 필요 (SecurityConfig anyRequest().authenticated()). 결제는 /api/ticketing/reservations/{id}/payment… (T-07)
 */
@RestController
@Profile("cluster")
public class GroupBookingController {
    private final GroupBookingService service;

    public GroupBookingController(GroupBookingService service) {
        this.service = service;
    }

    @PostMapping("/api/ticketing/{ticketingId}/groups")
    public ResponseEntity<GroupView> create(@PathVariable("ticketingId") long ticketingId,
                                            @AuthenticationPrincipal LoginMember member) {
        return noStore(service.create(ticketingId, activeMemberId(member)));
    }

    /** 진행 중이거나 마지막으로 참여한 그룹. 없으면 204 */
    @GetMapping("/api/ticketing/{ticketingId}/groups/mine")
    public ResponseEntity<GroupView> mine(@PathVariable("ticketingId") long ticketingId,
                                          @AuthenticationPrincipal LoginMember member) {
        GroupView view = service.mine(ticketingId, memberId(member));
        return view == null ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build() : noStore(view);
    }

    @GetMapping("/api/ticketing/groups/invite/{inviteCode}")
    public ResponseEntity<InvitePreview> preview(@PathVariable("inviteCode") String inviteCode,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(service.preview(inviteCode, memberId(member)));
    }

    @PostMapping("/api/ticketing/groups/invite/{inviteCode}/join")
    public ResponseEntity<GroupView> join(@PathVariable("inviteCode") String inviteCode,
                                          @AuthenticationPrincipal LoginMember member) {
        return noStore(service.join(inviteCode, activeMemberId(member)));
    }

    @GetMapping("/api/ticketing/groups/{groupId}")
    public ResponseEntity<GroupView> view(@PathVariable("groupId") long groupId,
                                          @AuthenticationPrincipal LoginMember member) {
        return noStore(service.view(groupId, memberId(member)));
    }

    @PostMapping("/api/ticketing/groups/{groupId}/seats")
    public ResponseEntity<GroupView> selectSeats(@PathVariable("groupId") long groupId,
                                                 @RequestBody SeatSelectionRequest request,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(service.selectSeats(groupId, activeMemberId(member), request.seatIds()));
    }

    @PostMapping("/api/ticketing/groups/{groupId}/leave")
    public ResponseEntity<Void> leave(@PathVariable("groupId") long groupId,
                                      @AuthenticationPrincipal LoginMember member) {
        service.leave(groupId, activeMemberId(member));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/api/ticketing/groups/{groupId}/disband")
    public ResponseEntity<GroupView> disband(@PathVariable("groupId") long groupId,
                                             @AuthenticationPrincipal LoginMember member) {
        return noStore(service.disband(groupId, activeMemberId(member)));
    }

    @ExceptionHandler(BookingException.class)
    public ResponseEntity<Map<String, String>> handle(BookingException e) {
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getMessage()));
    }

    private static long memberId(LoginMember member) {
        if (member == null) throw new BookingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    /** 정지 계정은 기존 예매 조회·취소만 가능 (AGENTS.md 7장). 그룹 방 조회는 둔다 */
    private static long activeMemberId(LoginMember member) {
        long memberId = memberId(member);
        if (member.isSuspended()) throw new BookingException(HttpStatus.FORBIDDEN, "이용이 제한된 계정이에요.");
        return memberId;
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
