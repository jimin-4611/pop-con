package com.popcon.waitlist.dto;

import java.time.LocalDateTime;
import java.util.List;

/** [W-01][W-03] 취소표 대기열 API 요청·응답. 시각은 서버 기준(Asia/Seoul) LocalDateTime */
public final class WaitlistDtos {
    private WaitlistDtos() {
    }

    /**
     * 등급(가격)별 상태. 공통 규칙 3: available 0 그리고 holding 0일 때만 soldOut.
     * holding은 "결제 진행 중 n석", offered는 대기자·당첨자에게 구매권으로 잡혀 있는 좌석
     */
    public record Tier(int price, int total, int available, int holding, int offered, boolean soldOut) {}

    /** 내 대기 한 건. rank는 WAITING일 때 내 순번(1부터), 아니면 null */
    public record MyWaitlist(long waitlistId, long eventId, long ticketingId, String title, String venue,
                             LocalDateTime showStartsAt, int qty, List<Integer> prices, String status,
                             Integer rank, LocalDateTime createdAt, LocalDateTime closedAt, List<Offer> offers,
                             Integer roundNo) {}

    public record Offer(long offerId, long seatId, String seatName, int price, String status,
                        LocalDateTime expiresAt, Long reservationId) {}

    /**
     * 티켓팅 상세의 대기 신청 영역.
     * joinable: 지금 이 회원이 신청할 수 있는지 (blockReason이 이유), maxQty: 신청 가능한 최대 매수 (한도 - 보유 매수)
     */
    public record WaitlistStatus(long ticketingId, LocalDateTime serverNow, List<Tier> tiers, int waitingCount,
                                 boolean joinable, String blockReason, int maxQty, MyWaitlist mine) {}

    /** 대기 신청. prices가 비면 모든 등급 */
    public record JoinRequest(Integer qty, List<Integer> prices) {}

    public record MyWaitlists(LocalDateTime serverNow, List<MyWaitlist> waitlists) {}
}
