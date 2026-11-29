package com.popcon.stay.service;

import com.popcon.seller.mapper.ProductMapper;
import com.popcon.seller.mapper.SellerMapper;
import com.popcon.stay.mapper.StayMapper;
import com.popcon.stay.mapper.StayReservationMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [E][B] DB 없이 매퍼 XML을 MyBatis로 읽어 본다: XML 문법, 다른 매퍼 조각(include) 참조,
 * 인터페이스 메서드마다 같은 id의 SQL이 있는지. 결과 레코드 생성자 매핑은 실제 DB에서만 확인된다.
 */
class SellerStayMapperXmlTest {

    private static final List<String> XML = List.of(
            "mapper/event/EventMapper.xml",
            "mapper/seller/SellerMapper.xml",
            "mapper/seller/ProductMapper.xml",
            "mapper/stay/StayMapper.xml",
            "mapper/stay/StayReservationMapper.xml");

    @Test
    void 매퍼_XML을_읽고_모든_메서드에_SQL이_있다() throws Exception {
        Configuration config = new Configuration();
        config.setMapUnderscoreToCamelCase(true);
        for (String path : XML) {
            try (InputStream in = Resources.getResourceAsStream(path)) {
                new XMLMapperBuilder(in, config, path, config.getSqlFragments()).parse();
            }
        }
        for (Class<?> mapper : List.of(SellerMapper.class, ProductMapper.class, StayMapper.class, StayReservationMapper.class)) {
            for (Method method : mapper.getDeclaredMethods()) {
                String id = mapper.getName() + "." + method.getName();
                assertThat(config.hasStatement(id)).as(id).isTrue();
            }
        }
        assertThat(config.getIncompleteStatements()).isEmpty();
    }
}
