package com.popcon.event.service;

import com.popcon.common.MapperXml;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [D] 조회수 +1은 내용 변경이 아니다: event.updated_at(ON UPDATE CURRENT_TIMESTAMP)을 그대로 둬야
 * 검색 색인 델타 동기화(updated_at 기준)가 조회된 행사를 매번 다시 색인하지 않는다.
 */
class EventViewCountSqlTest {

    @Test
    void 조회수를_올려도_updated_at은_그대로_둔다() throws Exception {
        String sql = MapperXml.load("mapper/event/EventMapper.xml")
                .sql("com.popcon.event.mapper.EventMapper.addViewCount", Map.of("eventId", 1L, "delta", 3L));

        // 모은 조회수는 DB에서 더한다 (읽어서 자바에서 계산해 저장하지 않는다)
        assertThat(sql).contains("view_count = view_count + ?").contains("updated_at = updated_at");
    }
}
