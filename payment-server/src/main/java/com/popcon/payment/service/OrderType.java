package com.popcon.payment.service;

import org.springframework.http.HttpStatus;

/**
 * [T-07][T-21][F][B-04][P] 결제 주문 종류 (payment.order_type). order_id가 가리키는 행:
 * 예매(reservation) / 양도(ticket_transfer) / 펀딩 후원(funding_pledge) / 숙소 예약(stay_reservation) / 입장권 선점(entry_hold).
 * keyPrefix: PG 주문 키의 종류 글자 / eventType: 결과 메시지의 아웃박스 종류 (payment_outbox는 order_id + event_type이 유일)
 */
public enum OrderType {
    RESERVATION("R", "PAYMENT_RESULT", "POP-CON 좌석 예매"),
    TRANSFER("T", "TRANSFER_PAYMENT_RESULT", "POP-CON 티켓 양도"),
    FUNDING("F", "FUNDING_PAYMENT_RESULT", "POP-CON 펀딩 후원"),
    STAY("S", "STAY_PAYMENT_RESULT", "POP-CON 숙소 예약"),
    ENTRY("E", "ENTRY_PAYMENT_RESULT", "POP-CON 입장권 예매");

    private final String keyPrefix;
    private final String eventType;
    private final String orderName;

    OrderType(String keyPrefix, String eventType, String orderName) {
        this.keyPrefix = keyPrefix;
        this.eventType = eventType;
        this.orderName = orderName;
    }

    public String keyPrefix() {
        return keyPrefix;
    }

    public String eventType() {
        return eventType;
    }

    public String orderName() {
        return orderName;
    }

    /** 메인 앱이 보낸 값. 비어 있으면 예매(예전 요청 형식) */
    public static OrderType parse(String value) {
        if (value == null || value.isBlank()) return RESERVATION;
        try {
            return valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "주문 종류가 올바르지 않아요.");
        }
    }
}
