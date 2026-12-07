package com.popcon.recommend.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [R-08] DB 없이 취향 월드컵 매퍼 XML을 읽어 본다 (행사 매퍼 조각을 include 하므로 함께 읽는다) */
class TasteTournamentMapperXmlTest {

    @Test
    void 메서드마다_SQL이_있고_시작_전에_회원_행을_잠근다() throws Exception {
        Configuration config = new Configuration();
        config.setMapUnderscoreToCamelCase(true);
        for (String path : List.of("mapper/event/EventMapper.xml", "mapper/recommend/TasteTournamentMapper.xml")) {
            try (InputStream in = Resources.getResourceAsStream(path)) {
                new XMLMapperBuilder(in, config, path, config.getSqlFragments()).parse();
            }
        }
        for (Method method : TasteTournamentMapper.class.getDeclaredMethods()) {
            String id = TasteTournamentMapper.class.getName() + "." + method.getName();
            assertThat(config.hasStatement(id)).as(id).isTrue();
        }
        assertThat(config.getIncompleteStatements()).isEmpty();

        String sql = config.getMappedStatement(TasteTournamentMapper.class.getName() + ".lockMember")
                .getBoundSql(Map.of()).getSql().replaceAll("\\s+", " ").trim();
        assertThat(sql).isEqualTo("SELECT member_id FROM member WHERE member_id = ? FOR UPDATE");
    }
}
