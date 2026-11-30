package com.popcon.orderpayment.service;

import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderSnapshot;

/**
 * [F][B-04][P] 결제 서버로 결제하는 주문 (펀딩 후원, 숙소 예약, 입장권 선점). 도메인 서비스가 구현한다.
 * 결제 가능 여부(본인·결제 대기·기한·금액)는 결제 서버가 결제 준비와 승인 직전에 주문 행을 잠그고 다시 확인한다.
 */
public interface PayableOrder {

    OrderPaymentType type();

    /** 본인 주문의 지금 상태. 없거나 다른 회원의 주문이면 null */
    OrderSnapshot findOrder(long memberId, long orderId);

    /**
     * RabbitMQ 결제 결과 반영. 승인이면 결제 완료로, 거절이면 잡아 둔 수량을 돌려준다.
     * 주문 행을 잠그고 상태를 다시 보므로 같은 메시지가 다시 와도 한 번만 바뀐다.
     * 승인됐는데 주문을 확정할 수 없으면(모집 종료 등) 주문을 닫고 환불(ORDER_VOID)을 남긴다.
     */
    void applyPaymentResult(long orderId, boolean approved);

    /** 결제 서버가 없는 환경(local 프로필)의 결제 건너뛰기(테스트). popcon.payment.allow-skip은 부르는 쪽이 확인한다 */
    void confirmWithoutPayment(long memberId, long orderId);
}
