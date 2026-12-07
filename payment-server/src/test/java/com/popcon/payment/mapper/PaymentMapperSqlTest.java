package com.popcon.payment.mapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [T-07] 결과 불명확 결제 재확인 SQL (DB 없이 XML을 펼쳐 확인한다).
 * 오래 손대지 않은 건부터 돌아가며 고르고, 최대 재확인 시간이 지난 건은 따로 한 번만 고른다.
 */
class PaymentMapperSqlTest {
    private static final String NS = "com.popcon.payment.mapper.PaymentMapper.";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 10, 0);

    private MapperXml xml;

    @BeforeEach
    void setUp() throws Exception {
        xml = MapperXml.load("mapper/PaymentMapper.xml");
    }

    @Test
    void 재확인은_최대_시간_안의_건을_수정_시각_순서로_고른다() {
        String sql = xml.sql(NS + "findUnresolved", Map.of("before", NOW, "giveUpBefore", NOW.minusMinutes(30), "limit", 50));

        assertThat(sql).contains("p.status IN ('REQUESTED', 'UNKNOWN') AND p.updated_at <= ?")
                .contains("AND p.requested_at > ?")
                .contains("ORDER BY p.updated_at, p.payment_id");
    }

    @Test
    void 최대_시간이_지난_건은_아직_멈춤으로_표시하지_않은_것만_고른다() {
        String sql = xml.sql(NS + "findExpiredUnresolved",
                Map.of("giveUpBefore", NOW.minusMinutes(30), "maxUnresolvedSeconds", 1800L, "limit", 50));

        assertThat(sql).contains("p.status IN ('REQUESTED', 'UNKNOWN') AND p.requested_at <= ?")
                .contains("AND p.updated_at < p.requested_at + INTERVAL ? SECOND");
    }

    @Test
    void 수정_시각_올리기는_최대_시간_전까지만이고_멈춤_표시는_그_뒤로_둔다() {
        Map<String, Object> params = Map.of("paymentId", 1L, "maxUnresolvedSeconds", 1800L);

        assertThat(xml.sql(NS + "touchUnresolved", params))
                .contains("SET updated_at = LEAST(CURRENT_TIMESTAMP(3), requested_at + INTERVAL ? SECOND - INTERVAL 1 SECOND)")
                .contains("status IN ('REQUESTED', 'UNKNOWN')");
        assertThat(xml.sql(NS + "markGivenUp", params))
                .contains("SET updated_at = GREATEST(CURRENT_TIMESTAMP(3), requested_at + INTERVAL ? SECOND)")
                .contains("status IN ('REQUESTED', 'UNKNOWN')");
    }
}
