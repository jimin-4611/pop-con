package com.popcon.orderpayment.dto;

import java.time.LocalDateTime;

/** [F][B-04][P] 펀딩 후원·숙소 예약·입장권 결제 요청·응답 */
public final class OrderPaymentDtos {
    private OrderPaymentDtos() {}

    /** 주문 단계. 도메인마다 다른 상태 이름을 결제 화면이 보는 네 단계로 묶는다 */
    public enum OrderPhase {
        /** 수량을 잡아 두고 결제를 기다리는 중 */
        PENDING,
        /** 결제 완료 */
        PAID,
        /** 결제 기한이 지나 수량을 돌려줌 */
        EXPIRED,
        /** 취소·결제 실패·환불로 끝남 */
        CANCELLED
    }

    /** 본인 주문의 지금 상태. amount는 서버가 계산해 주문에 저장한 금액 */
    public record OrderSnapshot(OrderPhase phase, String orderStatus, int amount, LocalDateTime expiresAt) {}

    /** 토스 결제창 인증 결과. 모의 PG는 비워서 보낸다. 금액은 결제 서버가 주문으로 다시 확인한다 */
    public record PayRequest(String paymentKey, String orderKey, Integer amount) {}

    /** online: 결제 서버를 쓸 수 있는 환경 (cluster 프로필) / skipAllowed: 결제 건너뛰기(테스트) 허용 */
    public record PaymentMode(boolean online, boolean skipAllowed) {}

    /**
     * displayStatus: HOLDING(결제 전) / CONFIRMING(결제 결과 반영 대기) / CONFIRMED / FAILED(결제 거절) /
     * EXPIRED(결제 기한 지남) / CANCELLED(취소. 결제했다면 환불)
     */
    public record OrderPaymentStatus(String orderType, long orderId, String displayStatus, String orderStatus,
                                     String paymentStatus, int amount, LocalDateTime expiresAt,
                                     LocalDateTime serverNow) {}
}
