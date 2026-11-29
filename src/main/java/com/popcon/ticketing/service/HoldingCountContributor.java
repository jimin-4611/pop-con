package com.popcon.ticketing.service;

/**
 * [T-06][T-20] 공통 규칙 4의 보유 매수 중 reservation_item·양도로 잡히지 않는 몫을 더하는 훅.
 * 보유 매수 = 확정 + 선점 + 구매권 + 그룹 예매 선택 + 수락 대기 중 양도.
 * 확정·선점(reservation_item PENDING/CONFIRMED)과 받는 양도는 {@link HoldingCountService}가 직접 센다.
 * 그룹 예매(좌석 배정 전 참여 자리), 대기열·추첨 구매권처럼 다른 기능이 가진 몫은 이 인터페이스를 구현한 빈이 센다.
 *
 * <p>약속
 * <ul>
 *   <li>reservation_item(PENDING/CONFIRMED)으로 이미 잡힌 좌석은 세지 않는다 (두 번 세지 않기).
 *       예: 구매권을 받아 결제 중이면 reservation_item이 있으므로 구매권 쪽에서는 빼고 센다.</li>
 *   <li>호출하는 쪽이 회원 행(member FOR UPDATE)을 잠근 트랜잭션 안에서 부른다. 다른 행을 잠그지 않는다.</li>
 *   <li>여러 개면 모두 더한다. 순서는 상관없다.</li>
 * </ul>
 * TODO(확인 필요): 대기열(W)·추첨(L) 구매권이 생기면 그 파트에서 이 인터페이스를 구현한다.
 */
public interface HoldingCountContributor {

    /** 이 회원이 이 행사(회차)에서 가진, reservation_item에 없는 보유 매수 */
    int countHoldings(long memberId, long eventId);
}
