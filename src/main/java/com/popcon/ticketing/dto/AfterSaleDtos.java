package com.popcon.ticketing.dto;

import java.time.LocalDateTime;
import java.util.List;

/** [T-09][T-10][T-16][T-21] 예매 후 기능(예매 내역, 취소, 모바일 티켓, 검표, 양도) 요청/응답 */
public final class AfterSaleDtos {
    private AfterSaleDtos() {
    }

    /**
     * 예매 내역 한 건. 기한과 가능 여부는 서버 시각으로 계산해서 내려준다. roundNo: [P][T] 회차 (없으면 null)
     * cancelClosed·transferClosed: 취소·양도 기한이 지났는지 (서버 시각 기준).
     * cancelFeePercent: 지금 취소하면 붙는 수수료 비율(%). 환불 = 금액 - 금액 × 비율 / 100 (원 미만 버림)
     */
    public record ReservationSummary(long reservationId, String reservationNo, long ticketingId, String eventTitle,
                                     String venue, LocalDateTime showStartsAt, String status, int totalAmount,
                                     LocalDateTime createdAt, LocalDateTime cancelDeadline,
                                     LocalDateTime transferDeadline, List<ReservationSeat> seats,
                                     List<Refund> refunds, Integer roundNo, boolean cancelClosed,
                                     boolean transferClosed, int cancelFeePercent) {}

    public record ReservationSeat(long reservationItemId, String seatName, int unitPrice, String status,
                                  Long ticketId, String ticketStatus, boolean receivedByTransfer,
                                  Long transferId, String transferStatus, String transferPartnerNickname,
                                  LocalDateTime transferExpiresAt, boolean cancellable, boolean transferable) {}

    public record Refund(String reason, int amount, int fee, String status, LocalDateTime requestedAt) {}

    /** 좌석을 고르지 않으면 이 예매의 확정 좌석 전체 */
    public record CancelRequest(List<Long> reservationItemIds) {}

    public record CancelResult(long reservationId, String reservationStatus, int refundAmount, int fee) {}

    /** QR 화면. payload는 ISSUED일 때만. 30초 구간이 끝나는 시각(windowEndsAt)에 다시 받아 간다 */
    public record TicketQr(long ticketId, String status, String eventTitle, String venue, String seatName,
                           LocalDateTime showStartsAt, LocalDateTime usedAt, String payload,
                           long windowEndsAt, long serverNow, Integer roundNo) {}

    public record CheckinRequest(String payload) {}

    /** 검표 결과. ok=false면 reason에 거부 사유 */
    public record CheckinResult(boolean ok, String reason, Long ticketId, String seatName, String holderNickname,
                                LocalDateTime usedAt, int issued, int used) {}

    public record CheckinSummary(long ticketingId, String eventTitle, LocalDateTime showStartsAt,
                                 LocalDateTime showEndsAt, LocalDateTime opensAt, boolean open, int issued, int used) {}

    public record TransferRequest(String recipientLoginId) {}
}
