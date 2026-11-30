package com.popcon.common;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.session.Configuration;

import java.io.InputStream;
import java.util.Map;

/** 테스트용: DB 없이 MyBatis XML을 읽어 문장 하나를 펼친 SQL을 돌려준다 (동적 SQL·bind 포함) */
public final class MapperXml {
    private final Configuration configuration = new Configuration();

    private MapperXml() {
        configuration.setMapUnderscoreToCamelCase(true);
    }

    /** 다른 XML의 &lt;include&gt;를 쓰는 XML이면 그 XML을 먼저 넘긴다 */
    public static MapperXml load(String... resources) throws Exception {
        MapperXml xml = new MapperXml();
        for (String resource : resources) {
            try (InputStream in = Resources.getResourceAsStream(resource)) {
                new XMLMapperBuilder(in, xml.configuration, resource, xml.configuration.getSqlFragments()).parse();
            }
        }
        return xml;
    }

    public BoundSql bound(String statementId, Object parameter) {
        return configuration.getMappedStatement(statementId).getBoundSql(parameter);
    }

    public String sql(String statementId, Map<String, ?> parameter) {
        return bound(statementId, parameter).getSql().replaceAll("\s+", " ");
    }
}
