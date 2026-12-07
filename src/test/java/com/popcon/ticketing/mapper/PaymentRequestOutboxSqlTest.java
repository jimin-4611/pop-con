package com.popcon.ticketing.mapper;

import com.popcon.common.MapperXml;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [T-07] 결제 요청 아웃박스 SQL (DB 없이 XML을 펼쳐 확인한다).
 * 다시 요청은 거절된 요청만 되돌리고, 큐에 있거나 처리 중인 요청·결제 기록이 생긴 요청은 건드리지 않는다.
 * 실제 MySQL 동작(JSON 함수, 행 잠금)은 이 테스트로 확인하지 않는다.
 */
class PaymentRequestOutboxSqlTest {
    private static final String NS = "com.popcon.ticketing.mapper.PaymentRequestOutboxMapper.";

    private MapperXml xml;

    @BeforeEach
    void setUp() throws Exception {
        xml = MapperXml.load("mapper/ticketing/PaymentRequestOutboxMapper.xml");
    }

    private static Map<String, Object> params(Object... pairs) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    @Test
    void 첫_요청은_그대로_INSERT_IGNORE다() {
        String sql = xml.sql(NS + "insertRequest", params("orderId", 1L, "payload", "{}"));

        assertThat(sql).contains("INSERT IGNORE INTO payment_outbox").contains("'PAYMENT_REQUEST'");
    }

    @Test
    void 되돌리기는_발행이_끝나고_거절됐고_결제_기록이_없는_요청만_새_본문으로_PENDING으로_바꾼다() {
        String sql = xml.sql(NS + "resetRejectedRequest", params("orderId", 1L, "payload", "{}"));

        assertThat(sql)
                .contains("UPDATE payment_outbox")
                .contains("SET status = 'PENDING', payload = ?, attempt_count = 0, last_error = NULL, published_at = NULL")
                .contains("event_type = 'PAYMENT_REQUEST'")
                .contains("AND status = 'PUBLISHED'")
                .contains("AND JSON_EXTRACT(payload, '$.rejectReason') IS NOT NULL")
                .contains("AND NOT EXISTS (SELECT 1 FROM payment p WHERE p.order_type = 'RESERVATION' AND p.order_id = ?)");
        assertThat(xml.bound(NS + "resetRejectedRequest", params("orderId", 1L, "payload", "{}")).getParameterMappings())
                .extracting(mapping -> mapping.getProperty())
                .containsExactly("payload", "orderId", "orderId");
    }

    @Test
    void 거절_표시는_발행된_그_요청에만_남긴다() {
        Map<String, Object> withId = params("orderId", 1L, "requestId", "req-1", "reason", "사유");

        assertThat(xml.sql(NS + "markRejected", withId))
                .contains("SET payload = JSON_SET(payload, '$.rejectReason', ?)")
                .contains("AND status = 'PUBLISHED'")
                .contains("AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.requestId')) = ?");
        assertThat(xml.bound(NS + "markRejected", withId).getParameterMappings())
                .extracting(mapping -> mapping.getProperty())
                .containsExactly("reason", "orderId", "requestId");
    }

    @Test
    void 요청_ID가_없는_예전_거절은_주문의_발행된_요청에_남긴다() {
        String sql = xml.sql(NS + "markRejected", params("orderId", 1L, "requestId", null, "reason", "사유"));

        assertThat(sql).contains("AND status = 'PUBLISHED'").doesNotContain("$.requestId");
    }

    @Test
    void 상태_조회는_요청_상태와_거절_사유를_함께_읽는다() {
        String sql = xml.sql(NS + "findRequest", params("orderId", 1L));

        assertThat(sql).contains("SELECT status, JSON_UNQUOTE(JSON_EXTRACT(payload, '$.rejectReason')) AS reject_reason")
                .contains("event_type = 'PAYMENT_REQUEST'");
    }

    @Test
    void 발행_대기_요청은_시도_횟수를_다_쓴_것을_빼고_시도_횟수와_함께_잠근다() {
        String sql = xml.sql(NS + "lockPendingRequests", params("limit", 100, "maxAttempts", 20));

        assertThat(sql).contains("SELECT outbox_id, order_id, CAST(payload AS CHAR) AS payload, attempt_count")
                .contains("event_type = 'PAYMENT_REQUEST'")
                .contains("AND attempt_count < ?")
                .contains("FOR UPDATE SKIP LOCKED");
    }
}
