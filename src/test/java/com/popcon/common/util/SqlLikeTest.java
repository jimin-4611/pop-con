package com.popcon.common.util;

import com.popcon.common.MapperXml;
import com.popcon.event.dto.EventSearchCondition;
import org.apache.ibatis.mapping.BoundSql;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** LIKE 검색어의 %, _ 는 와일드카드가 아니라 글자 그대로 찾는다 */
class SqlLikeTest {

    @Test
    void 와일드카드와_이스케이프_문자를_이스케이프한다() {
        assertThat(SqlLike.escape("100%")).isEqualTo("100!%");
        assertThat(SqlLike.escape("A_B!")).isEqualTo("A!_B!!");
        assertThat(SqlLike.escape("지브리")).isEqualTo("지브리");
        assertThat(SqlLike.escape(null)).isNull();
    }

    @Test
    void 행사_검색은_이스케이프한_검색어와_ESCAPE를_쓴다() throws Exception {
        EventSearchCondition condition = new EventSearchCondition();
        condition.setKeyword("100%");
        condition.setAddressKeyword("대구_");
        condition.setTag("#5_0%");

        BoundSql bound = MapperXml.load("mapper/event/EventMapper.xml")
                .bound("com.popcon.event.mapper.EventMapper.countAll", condition);

        assertThat(bound.getAdditionalParameter("keywordLike")).isEqualTo("100!%");
        assertThat(bound.getAdditionalParameter("addressLike")).isEqualTo("대구!_");
        assertThat(bound.getAdditionalParameter("tagLike")).as("앞의 #은 떼고 찾는다").isEqualTo("5!_0!%");
        assertThat(bound.getSql()).contains("ESCAPE '!'").contains("event_tag").doesNotContain("#{keyword}");
    }

    @Test
    void 관리자_회원_검색과_판매처_행사_검색도_이스케이프한다() throws Exception {
        Map<String, Object> params = new HashMap<>();
        params.put("status", null);
        params.put("role", null);
        params.put("keyword", "a_b");
        params.put("today", java.time.LocalDate.of(2026, 12, 1));
        params.put("limit", 10);
        params.put("page", new com.popcon.common.dto.PageRequest());
        MapperXml xml = MapperXml.load("mapper/event/EventMapper.xml", "mapper/member/MemberMapper.xml",
                "mapper/seller/SellerMapper.xml");

        BoundSql member = xml.bound("com.popcon.member.mapper.MemberMapper.countAdminPage", params);
        BoundSql seller = xml.bound("com.popcon.seller.mapper.SellerMapper.searchEvents", params);

        assertThat(member.getAdditionalParameter("keywordLike")).isEqualTo("a!_b");
        assertThat(seller.getAdditionalParameter("keywordLike")).isEqualTo("a!_b");
        assertThat(member.getSql()).contains("ESCAPE '!'");
        assertThat(seller.getSql()).contains("ESCAPE '!'");
    }
}
