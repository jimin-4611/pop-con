package com.popcon.orderpayment.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * [F][B-04][P] 결제 서버로 결제하는 주문 중 좌석 예매·양도가 아닌 것 (payment.order_type 값과 같다).
 * slug: 화면 주소에 쓰는 이름 (/api/my/order-payments/{slug}/{orderId})
 */
public enum OrderPaymentType {
    FUNDING("funding"),
    STAY("stay"),
    ENTRY("entry");

    private final String slug;

    OrderPaymentType(String slug) {
        this.slug = slug;
    }

    public String slug() {
        return slug;
    }

    public static Optional<OrderPaymentType> fromSlug(String slug) {
        return Arrays.stream(values()).filter(type -> type.slug.equals(slug)).findFirst();
    }

    /** 결제 결과 메시지의 type (payment.order_type) */
    public static Optional<OrderPaymentType> fromOrderType(String orderType) {
        return Arrays.stream(values()).filter(type -> type.name().equals(orderType)).findFirst();
    }
}
