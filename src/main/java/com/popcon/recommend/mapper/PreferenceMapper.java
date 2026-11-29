package com.popcon.recommend.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** [R-02] 회원이 직접 고른 관심사 (member_preference). 모든 쿼리는 member_id로 범위를 묶는다 */
@Mapper
public interface PreferenceMapper {

    record PreferenceRow(String prefType, String prefValue) {}

    record RegionOption(String regionCode, String name) {}

    List<PreferenceRow> findByMember(@Param("memberId") long memberId);

    int deleteByMember(@Param("memberId") long memberId, @Param("prefType") String prefType);

    int insertValues(@Param("memberId") long memberId, @Param("prefType") String prefType,
                     @Param("values") List<String> values);

    /** 시·도(level 1) 목록 */
    List<RegionOption> findSidoOptions();

    /** 주어진 코드 중 실제 시·도 코드 수 (검증용) */
    int countSido(@Param("codes") List<String> codes);
}
