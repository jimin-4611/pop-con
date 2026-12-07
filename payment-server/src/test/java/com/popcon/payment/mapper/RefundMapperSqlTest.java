package com.popcon.payment.mapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [T-10] 환불 처리 SQL (DB 없이 XML을 펼쳐 확인한다). 새 건과 실패한 건을 따로 고르고, 실패한 건은 실패 횟수가 적은 것부터 고른다.
 * 실제 MySQL 동작(SKIP LOCKED, 간격 계산)은 이 테스트로 확인하지 않는다.
 */
class RefundMapperSqlTest {
    private static final String NS = "com.popcon.payment.mapper.RefundMapper.";

    private MapperXml xml;

    @BeforeEach
    void setUp() throws Exception {
        xml = MapperXml.load("mapper/RefundMapper.xml");
    }

    private static Map<String, Object> retryParams(List<Long> excludeIds) {
        Map<String, Object> params = new HashMap<>();
        params.put("excludeIds", excludeIds);
        params.put("limit", 1);
        params.put("retryBaseSeconds", 2);
        params.put("maxAttempts", 12);
        return params;
    }

    @Test
    void 새_건은_한_번도_시도하지_않은_것만_ID_순서로_고른다() {
        String sql = xml.sql(NS + "lockFresh", Map.of("afterId", 0L, "limit", 1));

        assertThat(sql).contains("r.status = 'REQUESTED' AND r.attempt_count = 0 AND r.refund_id > ?")
                .contains("ORDER BY r.refund_id")
                .contains("FOR UPDATE OF r SKIP LOCKED");
    }

    @Test
    void 실패한_건은_간격이_지난_것을_실패_횟수가_적은_것부터_고르고_이번_실행에서_다룬_건은_뺀다() {
        String sql = xml.sql(NS + "lockRetry", retryParams(List.of(3L, 5L)));

        assertThat(sql).contains("r.attempt_count > 0 AND r.attempt_count < ?")
                .contains("r.requested_at <= NOW(3) - INTERVAL (? * (POW(2, r.attempt_count) - 1)) SECOND")
                .contains("AND r.refund_id NOT IN ( ? , ? )")
                .contains("ORDER BY r.attempt_count, r.refund_id")
                .contains("FOR UPDATE OF r SKIP LOCKED");
    }

    @Test
    void 뺄_건이_없으면_NOT_IN을_넣지_않는다() {
        assertThat(xml.sql(NS + "lockRetry", retryParams(List.of()))).doesNotContain("NOT IN");
    }

    @Test
    void 재시도를_다_쓴_건은_REQUESTED이고_시도_횟수가_상한_이상인_건이다() {
        assertThat(xml.sql(NS + "countExhausted", Map.of("maxAttempts", 12)))
                .contains("WHERE status = 'REQUESTED' AND attempt_count >= ?");
        assertThat(xml.sql(NS + "findExhaustedIds", Map.of("maxAttempts", 12, "limit", 20)))
                .contains("WHERE status = 'REQUESTED' AND attempt_count >= ?")
                .contains("LIMIT ?");
    }
}
