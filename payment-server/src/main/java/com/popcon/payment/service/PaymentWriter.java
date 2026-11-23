package com.popcon.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.payment.mapper.OutboxMapper;
import com.popcon.payment.mapper.PaymentMapper;
import com.popcon.payment.mapper.PaymentMapper.OrderRow;
import com.popcon.payment.mapper.PaymentMapper.PaymentRow;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/** [T-07] 결제 기록 트랜잭션. PG 호출(네트워크)은 트랜잭션 밖에서 한다 */
@Service
@Profile("payment")
public class PaymentWriter {
    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    static final String EVENT_TYPE = "PAYMENT_RESULT";

    private final PaymentMapper paymentMapper;
    private final OutboxMapper outboxMapper;
    private final ObjectMapper objectMapper;

    public PaymentWriter(PaymentMapper paymentMapper, OutboxMapper outboxMapper, ObjectMapper objectMapper) {
        this.paymentMapper = paymentMapper;
        this.outboxMapper = outboxMapper;
        this.objectMapper = objectMapper;
    }

    public record Begin(boolean started, PaymentRow payment) {}

    /**
     * 주문과 금액을 확인하고 REQUESTED 기록을 먼저 커밋한다 (PG 호출 전에 주문 ID를 남겨 두는 것).
     * 이미 결제 기록이 있으면 새로 시작하지 않는다 → 결제 버튼 연타에도 PG 승인은 한 번만 시작된다.
     */
    @Transactional
    public Begin begin(long orderId, long memberId) {
        OrderRow order = paymentMapper.lockOrder(orderId);
        if (order == null || order.memberId() != memberId) {
            throw new PaymentException(HttpStatus.NOT_FOUND, "주문을 찾을 수 없어요.");
        }
        PaymentRow existing = paymentMapper.findPayment(orderId);
        if (existing != null) return new Begin(false, existing);
        if (!"PENDING".equals(order.status())) {
            throw new PaymentException(HttpStatus.CONFLICT, "결제할 수 없는 주문이에요. (" + order.status() + ")");
        }
        int items = paymentMapper.countPendingItems(orderId);
        if (items == 0 || paymentMapper.countValidHolds(orderId, memberId, LocalDateTime.now(ZONE)) != items) {
            throw new PaymentException(HttpStatus.CONFLICT, "좌석 선점 시간이 지났어요. 좌석을 다시 선택해 주세요.");
        }
        int amount = paymentMapper.sumPendingItemAmount(orderId);
        if (amount != order.totalAmount()) {
            throw new PaymentException(HttpStatus.CONFLICT, "주문 금액이 맞지 않아요.");
        }
        paymentMapper.insertPayment(orderId, memberId, amount);
        return new Begin(true, new PaymentRow(orderId, memberId, amount, "REQUESTED"));
    }

    /** 승인·거절 결과와 발행할 메시지(아웃박스)를 같은 트랜잭션에 저장한다. 이미 확정된 결과면 아무것도 안 한다 */
    @Transactional
    public boolean complete(PaymentRow payment, boolean approved, String pgTid, String failReason) {
        String status = approved ? "APPROVED" : "FAILED";
        if (paymentMapper.completePayment(payment.orderId(), status, pgTid, failReason) == 0) return false;
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("orderId", payment.orderId());
        message.put("memberId", payment.memberId());
        message.put("result", status);
        message.put("amount", payment.amount());
        message.put("pgTid", pgTid);
        outboxMapper.insertOutbox(payment.orderId(), EVENT_TYPE, toJson(message));
        return true;
    }

    @Transactional
    public void markUnknown(long orderId) {
        paymentMapper.markUnknown(orderId);
    }

    private String toJson(Map<String, Object> message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
