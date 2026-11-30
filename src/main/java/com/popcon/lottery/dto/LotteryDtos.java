package com.popcon.lottery.dto;

import java.time.LocalDateTime;
import java.util.List;

/** [L-01~L-05] 추첨 API 요청·응답. 시각은 서버 기준(Asia/Seoul) LocalDateTime */
public final class LotteryDtos {
    private LotteryDtos() {
    }

    /** 응모할 수 있는 등급 (가격과 좌석 수) */
    public record PriceTier(int price, int seats) {}

    /**
     * 티켓팅 상세의 추첨 영역. lottery=false면 추첨 판매가 아니다 (나머지 값은 비어 있다).
     * phase: READY(응모 전) / OPEN(응모 중) / CLOSED(응모 마감, 추첨 대기) / DRAWN(발표, 당첨 결제 중) / COMPLETED / CANCELLED
     */
    public record LotteryInfo(long ticketingId, boolean lottery, LocalDateTime serverNow, Long lotteryId,
                              LocalDateTime entryOpensAt, LocalDateTime entryClosesAt, LocalDateTime drawAt,
                              int maxQty, String phase, List<PriceTier> tiers, int entryCount,
                              boolean enterable, String blockReason, int myMaxQty, MyEntry mine) {}

    /** 응모. prices는 희망 순위 순서 (첫 번째가 1순위) */
    public record EntryRequest(Integer qty, List<Integer> prices) {}

    public record MyEntry(long entryId, long lotteryId, long eventId, long ticketingId, String title, String venue,
                          LocalDateTime showStartsAt, int qty, List<Integer> prices, String status,
                          LocalDateTime drawAt, LocalDateTime payDeadlineAt, LocalDateTime createdAt,
                          List<WinSeat> seats, Integer roundNo) {}

    public record WinSeat(long winSeatId, long seatId, String seatName, int price, String status, Long reservationId) {}

    public record MyEntries(LocalDateTime serverNow, List<MyEntry> entries) {}

    /** 관계자·관리자: 추첨 설정 저장 */
    public record LotteryForm(LocalDateTime entryOpensAt, LocalDateTime entryClosesAt, LocalDateTime drawAt,
                              Integer maxQty) {}

    /** 관계자·관리자 설정 화면의 티켓팅 한 줄 */
    public record ManagedTicketing(long ticketingId, long eventId, String title, String eventStatus,
                                   LocalDateTime opensAt, LocalDateTime closesAt, LocalDateTime showStartsAt,
                                   int maxPerMember, Long lotteryId, LocalDateTime entryOpensAt,
                                   LocalDateTime entryClosesAt, LocalDateTime drawAt, Integer maxQty,
                                   String phase, int entryCount, boolean editable, Integer roundNo) {}
}
