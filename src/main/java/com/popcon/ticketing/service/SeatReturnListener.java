package com.popcon.ticketing.service;

import java.util.List;

/**
 * [T-13][W-03] 좌석 반환 훅 (공통 규칙 2: 반환 좌석은 대기열 배정을 먼저 거친다).
 * 이 인터페이스를 구현한 빈이 있으면 {@link SeatReturnService}가 좌석을 AVAILABLE로 바꾸기 전에 부른다.
 * 빈이 없으면 예전처럼 바로 AVAILABLE로 바꾼다. 여러 개면 {@code @Order} 순서로, 앞 리스너가 가져간 좌석을 뺀 나머지를 넘긴다.
 *
 * <p>호출 시점과 약속
 * <ul>
 *   <li>좌석을 반환하는 쪽 트랜잭션 안에서, 좌석 행을 seat_id 오름차순으로 FOR UPDATE 잠근 뒤에 부른다.
 *       리스너가 같은 좌석을 다시 잠가도 되고(같은 트랜잭션이라 바로 통과), 다른 좌석을 더 잠그면 안 된다.</li>
 *   <li>넘어오는 좌석은 실제로 반환될 좌석만이다 (선점 반환: 그 회원의 HOLD, 판매 반환: BOOKED).</li>
 *   <li>가져간 좌석의 layout_seat 상태는 리스너가 같은 트랜잭션에서 직접 바꾼다.
 *       예: 대기자에게 구매권을 주면 status = 'HOLD', hold_member_id = 대기자, hold_expires_at = 구매권 만료 시각.
 *       SeatReturnService는 가져간 좌석을 건드리지 않는다.</li>
 *   <li>예외를 던지면 반환하던 일(취소·만료 등) 전체가 롤백된다.</li>
 *   <li>알림은 {@code NotificationService.notifyAfterCommit}으로 보낸다 (커밋 후).</li>
 * </ul>
 */
public interface SeatReturnListener {

    /**
     * @param eventId 좌석이 속한 행사(회차) ID
     * @param seatIds 반환될 좌석 ID (seat_id 오름차순, 바꿀 수 없는 목록)
     * @return 이 리스너가 가져간 좌석 ID. seatIds 안의 값만 인정한다. 없으면 빈 목록
     */
    List<Long> beforeSeatsReturned(long eventId, List<Long> seatIds);
}
