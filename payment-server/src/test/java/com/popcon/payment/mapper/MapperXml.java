package com.popcon.payment.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;

import java.io.InputStream;
import java.util.Map;

/** 테스트용: DB 없이 MyBatis XML을 읽어 문장 하나를 펼친 SQL을 돌려준다 (메인 앱 테스트의 MapperXml과 같은 방식) */
final class MapperXml {
    private final Configuration configuration = new Configuration();

    private MapperXml(String resource) throws Exception {
        configuration.setMapUnderscoreToCamelCase(true);
        try (InputStream in = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, configuration, resource, configuration.getSqlFragments()).parse();
        }
    }

    static MapperXml load(String resource) throws Exception {
        return new MapperXml(resource);
    }

    String sql(String statementId, Map<String, ?> parameter) {
        return configuration.getMappedStatement(statementId).getBoundSql(parameter).getSql().replaceAll("\\s+", " ");
    }
}
