package com.popcon.recommend.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

/** [R-08] 회원 취향 점수 (member_taste). 모든 쿼리는 member_id로 범위를 묶는다 */
@Mapper
public interface MemberTasteMapper {

    record TasteRow(String tasteType, String tasteKey, BigDecimal score) {}

    List<TasteRow> findByMember(@Param("memberId") long memberId);

    /** 점수를 더한다 (없으면 만든다). 재고가 아닌 누적 점수라 조건 없이 더한다 */
    int addScore(@Param("memberId") long memberId, @Param("tasteType") String tasteType,
                 @Param("tasteKey") String tasteKey, @Param("delta") BigDecimal delta);
}
