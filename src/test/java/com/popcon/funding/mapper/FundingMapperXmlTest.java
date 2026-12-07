package com.popcon.funding.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [F] DB 없이 펀딩 매퍼 XML을 읽어 본다: 메서드마다 SQL이 있는지, 선점이 쓰는 잠금 SQL이 맞는지 */
class FundingMapperXmlTest {

    private static Configuration config;

    @BeforeAll
    static void parse() throws Exception {
        config = new Configuration();
        config.setMapUnderscoreToCamelCase(true);
        for (String path : List.of("mapper/funding/FundingMapper.xml", "mapper/funding/FundingPledgeMapper.xml")) {
            try (InputStream in = Resources.getResourceAsStream(path)) {
                new XMLMapperBuilder(in, config, path, config.getSqlFragments()).parse();
            }
        }
    }

    private static String sql(Class<?> mapper, String id) {
        return config.getMappedStatement(mapper.getName() + "." + id).getBoundSql(Map.of()).getSql()
                .replaceAll("\\s+", " ").trim();
    }

    @Test
    void 매퍼_XML을_읽고_모든_메서드에_SQL이_있다() {
        for (Class<?> mapper : List.of(FundingMapper.class, FundingPledgeMapper.class)) {
            for (Method method : mapper.getDeclaredMethods()) {
                String id = mapper.getName() + "." + method.getName();
                assertThat(config.hasStatement(id)).as(id).isTrue();
            }
        }
        assertThat(config.getIncompleteStatements()).isEmpty();
    }

    @Test
    void 선점은_회원_행을_FOR_UPDATE로_펀딩_행을_FOR_SHARE로_잠근다() {
        assertThat(sql(FundingPledgeMapper.class, "lockMember"))
                .isEqualTo("SELECT member_id FROM member WHERE member_id = ? FOR UPDATE");
        assertThat(sql(FundingMapper.class, "lockByIdForShare"))
                .startsWith("SELECT").contains("FROM funding WHERE funding_id = ?").endsWith("FOR SHARE");
        assertThat(sql(FundingMapper.class, "lockById")).endsWith("FOR UPDATE");
    }

    @Test
    void 결제_대기_건수는_이_펀딩의_만료되지_않은_PENDING만_센다() {
        assertThat(sql(FundingPledgeMapper.class, "countPendingPledges"))
                .contains("member_id = ?").contains("funding_id = ?")
                .contains("status = 'PENDING'").contains("hold_expires_at > ?");
    }
}
