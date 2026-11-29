package com.popcon.waitlist.mapper;

import com.popcon.lottery.mapper.LotteryMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [W][L] MyBatis XML이 DB 없이도 읽히는지 (문법, resultType 클래스, 인터페이스 메서드와 id 짝) 확인한다.
 * 실제 SQL 실행은 DB가 있어야 하므로 WaitlistOfferConcurrencyIntegrationTest(@Disabled)에서 본다.
 */
class WaitlistLotteryMapperXmlTest {

    @ParameterizedTest
    @ValueSource(strings = {"mapper/waitlist/WaitlistMapper.xml", "mapper/lottery/LotteryMapper.xml"})
    void XML이_읽히고_인터페이스_메서드마다_문장이_있다(String resource) throws Exception {
        Configuration configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        try (InputStream in = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, configuration, resource, configuration.getSqlFragments()).parse();
        }
        Class<?> mapper = resource.contains("lottery") ? LotteryMapper.class : WaitlistMapper.class;
        List<String> missing = Arrays.stream(mapper.getDeclaredMethods())
                .filter(method -> !method.isDefault() && !java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                .map(Method::getName)
                .filter(name -> !configuration.hasStatement(mapper.getName() + "." + name))
                .toList();
        assertThat(missing).isEmpty();

        // 동적 SQL(foreach·if)을 실제로 펼쳐 본다. ${} 는 쓰지 않는다 (AGENTS.md 3장)
        for (MappedStatement statement : configuration.getMappedStatements()) {
            BoundSql sql = statement.getBoundSql(sampleParameters());
            assertThat(sql.getSql()).doesNotContain("${");
        }
    }

    private static Map<String, Object> sampleParameters() {
        Map<String, Object> params = new HashMap<>() {
            @Override
            public Object get(Object key) {
                return super.containsKey(key) ? super.get(key) : 1L;
            }

            @Override
            public boolean containsKey(Object key) {
                return true;
            }
        };
        params.put("seatIds", List.of(1L, 2L));
        params.put("prices", List.of(50000, 30000));
        params.put("waitlistIds", List.of(1L));
        params.put("entryIds", List.of(1L));
        params.put("offerIds", List.of(1L));
        params.put("winSeatIds", List.of(1L));
        params.put("offers", List.of(new WaitlistMapper.NewOffer(1, 1, 1, 1, java.time.LocalDateTime.now(), 12)));
        params.put("ownerMemberId", null);
        return params;
    }
}
