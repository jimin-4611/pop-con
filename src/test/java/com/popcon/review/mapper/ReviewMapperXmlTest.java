package com.popcon.review.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [C] DB 없이 리뷰 매퍼 XML을 읽어 본다 */
class ReviewMapperXmlTest {

    private final Configuration config = new Configuration();

    @BeforeEach
    void parse() throws Exception {
        config.setMapUnderscoreToCamelCase(true);
        String path = "mapper/review/ReviewMapper.xml";
        try (InputStream in = Resources.getResourceAsStream(path)) {
            new XMLMapperBuilder(in, config, path, config.getSqlFragments()).parse();
        }
    }

    @Test
    void 메서드마다_SQL이_있다() {
        for (Method method : ReviewMapper.class.getDeclaredMethods()) {
            String id = ReviewMapper.class.getName() + "." + method.getName();
            assertThat(config.hasStatement(id)).as(id).isTrue();
        }
        assertThat(config.getIncompleteStatements()).isEmpty();
    }

    @Test
    void 관리자_숨김은_작성자가_지운_리뷰도_숨긴다() {
        // 신고된 리뷰를 작성자가 먼저 지우면 숨김을 피하고 다시 써서 공개할 수 있었다 (BBB-3)
        assertThat(sql("hide", Map.of("reviewId", 1L)))
                .isEqualTo("UPDATE review SET status = 'HIDDEN' WHERE review_id = ? AND status IN ('VISIBLE', 'DELETED')");
        // 다시 쓰기(revive)는 지운 리뷰만이라 숨긴 리뷰는 살아나지 않는다
        assertThat(sql("revive", Map.of("reviewId", 1L, "memberId", 2L, "rating", 5, "content", "x")))
                .endsWith("AND status = 'DELETED'");
    }

    @Test
    void 예매자_리뷰는_회차_종료_시각을_본다() {
        String sql = sql("countEndedBookings",
                Map.of("memberId", 1L, "eventId", 2L, "now", LocalDateTime.of(2026, 12, 7, 4, 50)));
        assertThat(sql).contains("COALESCE(s.ends_at, tg.show_ends_at,")
                .contains("COALESCE(s.ends_at, TIMESTAMP(DATE_ADD(e.end_date, INTERVAL 1 DAY))) <= ?");
    }

    private String sql(String id, Map<String, Object> params) {
        return config.getMappedStatement(ReviewMapper.class.getName() + "." + id)
                .getBoundSql(params).getSql().replaceAll("\\s+", " ").trim();
    }
}
