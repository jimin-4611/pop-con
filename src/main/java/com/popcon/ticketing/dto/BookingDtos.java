package com.popcon.ticketing.dto;

import java.time.LocalDateTime;
import java.util.List;

/** [T-06][T-07][T-08] 좌석 선점·결제 요청·예매 상태 API의 요청/응답 */
public final class BookingDtos {
    private BookingDtos() {
    }

    /** 좌석 화면용. 회차 전체 좌석 상태를 한 번에 내려준다 */
    public record SeatStatus(long seatId, String status) {}

    public record HoldRequest(List<Long> seatIds) {}

    public record HoldResponse(long reservationId, int totalAmount, LocalDateTime holdExpiresAt,
                               LocalDateTime serverNow, List<Long> seatIds) {}

    /**
     * 화면 표시용 상태.
     * HOLDING(선점, 결제 전) / CONFIRMING(결제 승인 처리 중 = 예매 확정 대기) / CONFIRMED / FAILED / EXPIRED / CANCELLED
     */
    public record ReservationStatus(long reservationId, String displayStatus, String reservationStatus,
                                    String paymentStatus, int totalAmount, LocalDateTime holdExpiresAt,
                                    LocalDateTime serverNow) {}

    /** 결제 서버가 RabbitMQ로 보내는 승인 결과. result: APPROVED / FAILED */
    public record PaymentResultMessage(long orderId, long memberId, String result, int amount, String pgTid) {}
}
