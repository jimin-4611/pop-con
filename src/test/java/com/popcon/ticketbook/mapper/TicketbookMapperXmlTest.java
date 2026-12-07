package com.popcon.ticketbook.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [H-02] DB 없이 티켓북 매퍼 XML을 읽어 본다 */
class TicketbookMapperXmlTest {

    @Test
    void 메서드마다_SQL이_있고_관람_기록은_한_문장_upsert로_본인_기록만_고친다() throws Exception {
        Configuration config = new Configuration();
        config.setMapUnderscoreToCamelCase(true);
        String path = "mapper/ticketbook/TicketbookMapper.xml";
        try (InputStream in = Resources.getResourceAsStream(path)) {
            new XMLMapperBuilder(in, config, path, config.getSqlFragments()).parse();
        }
        for (Method method : TicketbookMapper.class.getDeclaredMethods()) {
            String id = TicketbookMapper.class.getName() + "." + method.getName();
            assertThat(config.hasStatement(id)).as(id).isTrue();
        }
        assertThat(config.getIncompleteStatements()).isEmpty();

        String sql = config.getMappedStatement(TicketbookMapper.class.getName() + ".upsertRecord")
                .getBoundSql(Map.of()).getSql().replaceAll("\\s+", " ");
        assertThat(sql).startsWith("INSERT INTO viewing_record")
                .contains("ON DUPLICATE KEY UPDATE")
                .contains("rating = IF(member_id = ?, ?, rating)")
                .contains("memo = IF(member_id = ?, ?, memo)");
    }
}
