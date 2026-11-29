package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;

import java.time.LocalDateTime;

/**
 * [T-08][T-20] 예매 확정·반환 뒤에 다른 기능(그룹 예매 등)이 이어서 상태를 바꾸는 훅.
 * {@link ReservationStateService}가 예매 행과 좌석을 잠그고 상태를 바꾼 뒤, 같은 트랜잭션 안에서 부른다.
 * 예외를 던지면 확정·반환 전체가 롤백된다 (결제 결과 메시지는 다시 온다). 알림은 notifyAfterCommit으로 보낸다.
 * 잠금 순서: 예매 → 좌석 → (리스너가 잠그는 행). 리스너는 다른 예매 행을 잠그지 않는다.
 */
public interface ReservationOutcomeListener {

    /** 결제 승인으로 예매가 PENDING → CONFIRMED가 된 뒤 */
    default void afterConfirmed(LockedReservation reservation, LocalDateTime now) {
    }

    /** 결제 실패(CANCELLED)·선점 만료(EXPIRED)로 좌석이 반환된 뒤 */
    default void afterReleased(LockedReservation reservation, String status, LocalDateTime now) {
    }
}
