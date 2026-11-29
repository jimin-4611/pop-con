package com.popcon.ticketing.service;

/**
 * [W][L] 티켓팅 흐름에 대기열(W)·추첨(L)이 끼어드는 지점. {@link SeatReturnListener}와 같은 방식이다.
 * 구현한 빈이 없으면 티켓팅은 예전과 똑같이 동작한다. 여러 개면 모두 부른다 (매수는 더한다).
 * 모든 메서드는 부르는 쪽 트랜잭션 안에서 실행된다. 막아야 하면 {@link BookingException}을 던진다.
 */
public interface TicketingSaleHook {

    /** [L] 공통 규칙 6: 추첨 회차는 대기실을 쓰지 않는다. false면 대기실 입장을 받지 않는다 */
    default boolean allowsWaitingRoom(long ticketingId) {
        return true;
    }

    /** [T-06] 직접 선점 직전 (회원 행을 잠근 뒤). 예: 추첨 회차는 직접 예매 불가 */
    default void beforeDirectHold(long eventId, long memberId) {
    }

    /**
     * 공통 규칙 4: 보유 매수에 더할 매수. 예약(reservation_item PENDING·CONFIRMED)과 양도 수락 대기는
     * 티켓팅이 이미 세므로, 그 밖의 것(아직 예매로 만들지 않은 구매권·당첨 좌석 등)만 돌려준다.
     */
    default int extraHoldingSeats(long eventId, long memberId) {
        return 0;
    }

    /** [T-08] 예매가 확정된 직후 (좌석 BOOKED·티켓 발급과 같은 트랜잭션) */
    default void afterReservationConfirmed(long reservationId, long eventId, long memberId) {
    }

    /** [T-21] 지정 양도 등록 직전. 예: 대기자가 있는 회차는 대기열 양도만 */
    default void beforeDirectTransfer(long eventId, long senderMemberId) {
    }
}
