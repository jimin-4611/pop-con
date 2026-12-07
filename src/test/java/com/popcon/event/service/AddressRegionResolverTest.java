package com.popcon.event.service;

import com.popcon.event.domain.Region;
import com.popcon.event.service.AddressRegionResolver.RegionCodes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** [P][C] 관계자 주소 → 장소 시·도/시·군·구 코드 (BBB-11: 등록한 행사가 ?sido= 지역 필터에 걸리게) */
class AddressRegionResolverTest {

    private static Region region(String code, String parent, String name, int level, String aliases) {
        Region region = new Region();
        region.setRegionCode(code);
        region.setParentCode(parent);
        region.setName(name);
        region.setLevel(level);
        region.setAliases(aliases);
        return region;
    }

    private static final List<Region> REGIONS = List.of(
            region("11", null, "서울특별시", 1, null),
            region("11140", "11", "중구", 2, null),
            region("11200", "11", "성동구", 2, null),
            region("26", null, "부산광역시", 1, null),
            region("26110", "26", "중구", 2, null),
            region("41", null, "경기도", 1, null),
            region("41111", "41", "수원시 장안구", 2, null),
            region("41115", "41", "수원시 팔달구", 2, null),
            region("41461", "41", "용인시 처인구", 2, null),
            region("43", null, "충청북도", 1, null),
            region("43111", "43", "청주시 상당구", 2, null),
            region("36", null, "세종특별자치시", 1, "세종"),
            region("50", null, "제주특별자치도", 1, "제주"),
            region("50110", "50", "제주시", 2, null));

    private static RegionCodes resolve(String address) {
        return AddressRegionResolver.resolve(address, REGIONS);
    }

    @Test
    void 우편번호_검색의_줄인_시도_이름도_찾는다() {
        assertThat(resolve("서울 중구 세종대로 110")).isEqualTo(new RegionCodes("11", "11140"));
        assertThat(resolve("부산 중구 중앙대로 1")).isEqualTo(new RegionCodes("26", "26110"));
        assertThat(resolve("서울특별시 성동구 왕십리로 1")).isEqualTo(new RegionCodes("11", "11200"));
        assertThat(resolve("충북 청주시 상당구 상당로 1")).isEqualTo(new RegionCodes("43", "43111"));
        assertThat(resolve("세종 한누리대로 2130")).isEqualTo(new RegionCodes("36", null));
        assertThat(resolve("제주특별자치도 제주시 문연로 6")).isEqualTo(new RegionCodes("50", "50110"));
    }

    @Test
    void 구가_있는_시는_두_낱말로_찾고_구를_모르면_비운다() {
        assertThat(resolve("경기 수원시 팔달구 효원로 1")).isEqualTo(new RegionCodes("41", "41115"));
        assertThat(resolve("경기 수원시 어딘가")).isEqualTo(new RegionCodes("41", null));
    }

    @Test
    void 모르는_주소는_비워_둔다() {
        assertThat(resolve("Seoul Jung-gu")).isEqualTo(RegionCodes.NONE);
        assertThat(resolve("서울시 회차로 1")).as("직접 친 '서울시'는 시·도만").isEqualTo(new RegionCodes("11", null));
        assertThat(resolve("서울 없는구 1")).isEqualTo(new RegionCodes("11", null));
    }
}
