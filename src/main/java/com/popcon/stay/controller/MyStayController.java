package com.popcon.stay.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.stay.dto.StayDtos.MyReservation;
import com.popcon.stay.dto.StayDtos.ReservationResult;
import com.popcon.stay.dto.StayDtos.ReserveRequest;
import com.popcon.stay.dto.StayDtos.ReviewRequest;
import com.popcon.stay.service.StayBookingService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * [B-04][B-05][B-06] 내 숙소 예약 (로그인 필수: /api/my/** 는 SecurityConfig의 anyRequest().authenticated()).
 * 정지 회원의 POST는 SuspendedMemberInterceptor가 막는다.
 * TODO(확인 필요): 정지 회원도 숙소 예약 취소는 할 수 있어야 하는지 (AGENTS.md 7장은 "기존 예매 취소" 허용).
 */
@RestController
@RequestMapping("/api/my/stays/reservations")
public class MyStayController {

    private final StayBookingService service;

    public MyStayController(StayBookingService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<MyReservation> list(@AuthenticationPrincipal LoginMember member,
                                            @ModelAttribute PageRequest page) {
        return service.myReservations(StayControllers.memberId(member), page);
    }

    @PostMapping
    public ReservationResult reserve(@AuthenticationPrincipal LoginMember member,
                                     @RequestBody ReserveRequest request) {
        return service.reserve(StayControllers.memberId(member), request);
    }

    /** 테스트 결제 확정 (결제 서버 연동 전) */
    @PostMapping("/{stayReservationId}/pay")
    public ReservationResult pay(@AuthenticationPrincipal LoginMember member,
                                 @PathVariable("stayReservationId") long stayReservationId) {
        return service.confirmTestPayment(StayControllers.memberId(member), stayReservationId);
    }

    @PostMapping("/{stayReservationId}/cancel")
    public ReservationResult cancel(@AuthenticationPrincipal LoginMember member,
                                    @PathVariable("stayReservationId") long stayReservationId) {
        return service.cancel(StayControllers.memberId(member), stayReservationId);
    }

    @PostMapping("/{stayReservationId}/review")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void review(@AuthenticationPrincipal LoginMember member,
                       @PathVariable("stayReservationId") long stayReservationId,
                       @RequestBody ReviewRequest request) {
        service.review(StayControllers.memberId(member), stayReservationId, request);
    }
}
