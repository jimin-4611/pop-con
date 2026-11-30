package com.popcon.orderpayment.service;

import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.mapper.OrderPaymentMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * [F][B-04][B-05][P] 도메인 서비스가 주문을 바꾸기 전에 보는 결제 기록과, 결제된 주문을 닫을 때 남기는 환불 요청.
 * 모두 호출한 서비스의 트랜잭션 안에서 주문 행을 잠근 뒤에 부른다.
 */
@Service
public class OrderPaymentLedger {

    /** payment_refund.reason */
    public enum RefundReason {
        /** 회원이 결제한 주문을 취소 */
        CANCEL,
        /** 펀딩 실패·취소, 버스 운행 취소 */
        FUNDING_FAIL,
        /** 승인됐지만 주문을 확정하지 못한 결제 (모집 종료 등) */
        ORDER_VOID
    }

    private final OrderPaymentMapper mapper;

    public OrderPaymentLedger(OrderPaymentMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 결제가 진행 중이거나 승인돼 결과 반영을 기다리면 true. 이때는 주문을 만료·취소하지 않는다
     * (돈이 나갔을 수 있는 주문의 수량을 다른 회원에게 팔지 않게). 거절(FAILED)이나 결제 기록 없음은 false.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isPaymentActive(OrderPaymentType type, long orderId) {
        String status = mapper.lockPaymentStatus(type.name(), orderId);
        return status != null && !"FAILED".equals(status);
    }

    /** 승인된 결제가 있으면 전액 환불 요청을 남긴다. 결제 없이 확정한 주문(테스트)은 남길 것이 없다. @return 남긴 건수 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int requestRefund(OrderPaymentType type, List<Long> orderIds, RefundReason reason) {
        if (orderIds.isEmpty()) return 0;
        return mapper.insertFullRefunds(type.name(), orderIds, reason.name());
    }

    public String paymentStatus(OrderPaymentType type, long orderId) {
        return mapper.findPaymentStatus(type.name(), orderId);
    }
}
