package com.popcon.search.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [S] DB 없이 최근 검색어 매퍼 XML을 읽어 본다 */
class SearchHistoryMapperXmlTest {

    @Test
    void 메서드마다_SQL이_있고_저장_전에_회원_행을_잠근다() throws Exception {
        Configuration config = new Configuration();
        config.setMapUnderscoreToCamelCase(true);
        String path = "mapper/search/SearchHistoryMapper.xml";
        try (InputStream in = Resources.getResourceAsStream(path)) {
            new XMLMapperBuilder(in, config, path, config.getSqlFragments()).parse();
        }
        for (Method method : SearchHistoryMapper.class.getDeclaredMethods()) {
            String id = SearchHistoryMapper.class.getName() + "." + method.getName();
            assertThat(config.hasStatement(id)).as(id).isTrue();
        }

        String sql = config.getMappedStatement(SearchHistoryMapper.class.getName() + ".lockMemberStatus")
                .getBoundSql(Map.of("memberId", 1L)).getSql().replaceAll("\\s+", " ").trim();
        assertThat(sql).isEqualTo("SELECT status FROM member WHERE member_id = ? FOR UPDATE");
    }
}
