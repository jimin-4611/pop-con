package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingMember;
import org.springframework.http.HttpStatus;

/**
 * [T-06][T-20] 좌석을 잡기 전 회원 확인: ACTIVE이고 이메일 인증을 마친 회원만 (대기열·추첨·입장권·숙소와 같은 기준).
 * 세션의 회원 정보는 로그인 시점 값이라 DB로 다시 본다 (다른 브라우저에서 탈퇴·정지된 경우).
 * 회원 행을 잠근(lockMember) 뒤에 불러야 확인과 선점 사이에 상태가 바뀌지 않는다.
 */
public final class BookingMemberGate {

    private BookingMemberGate() {
    }

    public static void requireBookable(TicketingBookingMapper mapper, long memberId) {
        requireBookable(mapper.findBookingMember(memberId));
    }

    /** 이미 읽은(잠그면서 읽은) 회원 값으로 확인한다. 없는 회원이면 null */
    public static void requireBookable(BookingMember member) {
        if (member == null || !"ACTIVE".equals(member.status())) {
            throw new BookingException(HttpStatus.FORBIDDEN, "이용이 제한된 계정이에요.");
        }
        if (!member.emailVerified()) {
            throw new BookingException(HttpStatus.FORBIDDEN, "이메일 인증을 마쳐야 예매할 수 있어요.");
        }
    }
}
