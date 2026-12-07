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

    /**
     * cancelDeadline: 이 시각이 지나면 취소할 수 없다 (공연 시작 24시간 전). 지났으면 결제 전에 동의를 받는다.
     * paymentSkipAllowed: 테스트 환경에서 결제 건너뛰기 버튼을 보여 줄지 (popcon.payment.allow-skip)
     */
    public record HoldResponse(long reservationId, int totalAmount, LocalDateTime holdExpiresAt,
                               LocalDateTime serverNow, List<Long> seatIds, LocalDateTime cancelDeadline,
                               boolean paymentSkipAllowed) {}

    /**
     * 결제 준비·승인 요청. 취소 기한이 지난 예매는 agreeNoCancel=true여야 결제할 수 있다.
     * paymentKey·orderKey·amount: 토스 결제창 인증 뒤 successUrl로 받은 값 (모의 PG는 비운다)
     */
    public record PayRequest(boolean agreeNoCancel, String paymentKey, String orderKey, Integer amount) {}

    /**
     * 결제창을 열 값 (결제 서버가 정한다). provider: MOCK이면 결제창 없이 바로 승인 요청 / TOSS면 토스 결제창.
     * paymentStatus가 있으면 이미 결제가 시작된 주문이라 결제창을 열지 않는다
     */
    public record PaymentCheckout(String provider, String clientKey, String orderKey, int amount, String orderName,
                                  String paymentStatus) {}

    /**
     * 화면 표시용 상태.
     * HOLDING(선점, 결제 전) / CONFIRMING(결제 승인 처리 중 = 예매 확정 대기) / CONFIRMED / FAILED / EXPIRED / CANCELLED
     * paymentError: 마지막 결제 요청을 결제 서버가 거절한 사유. 이때 상태는 HOLDING이고 선점 시간 안에 다시 결제할 수 있다
     */
    public record ReservationStatus(long reservationId, String displayStatus, String reservationStatus,
                                    String paymentStatus, int totalAmount, LocalDateTime holdExpiresAt,
                                    LocalDateTime serverNow, String paymentError) {}

    /**
     * [T-06][T-07] 이 회차의 내 선점(결제 전·결제 중). 예매 화면에 다시 들어왔을 때 "이어서 결제 / 선점 포기"를 보여 준다.
     * 앞 일곱 값은 {@link HoldResponse}와 같다. displayStatus: HOLDING(결제 전) / CONFIRMING(결제 처리 중)
     * paymentError: 마지막 결제 요청이 거절된 사유 (없으면 null)
     */
    public record MyHold(long reservationId, int totalAmount, LocalDateTime holdExpiresAt, LocalDateTime serverNow,
                         List<Long> seatIds, LocalDateTime cancelDeadline, boolean paymentSkipAllowed,
                         String displayStatus, String paymentError) {}

    /**
     * 결제 서버가 RabbitMQ로 보내는 승인 결과. result: APPROVED / FAILED / REJECTED
     * REJECTED: 결제를 시작하지 못한 결제 요청 (결제 기록 없음). 예매를 취소하지 않는다. reason·requestId는 이때만 온다
     * type: RESERVATION(orderId = 예매 ID) / TRANSFER(orderId = 양도 ID). 예전 메시지는 type이 없어 예매로 본다
     */
    public record PaymentResultMessage(String type, long orderId, long memberId, String result, int amount, String pgTid,
                                       String reason, String requestId) {
        public static final String REJECTED = "REJECTED";

        public PaymentResultMessage(String type, long orderId, long memberId, String result, int amount, String pgTid) {
            this(type, orderId, memberId, result, amount, pgTid, null, null);
        }

        public boolean isTransfer() {
            return "TRANSFER".equals(type);
        }

        public boolean isRejected() {
            return REJECTED.equals(result);
        }
    }
}
