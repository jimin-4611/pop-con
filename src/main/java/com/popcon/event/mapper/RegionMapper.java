package com.popcon.event.mapper;

import com.popcon.event.domain.Region;
import com.popcon.event.dto.RegionCount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface RegionMapper {

    Region findById(String regionCode);

    /** 진행 중·예정 행사가 있는 시·도 */
    List<RegionCount> findSidoWithEventCount(@Param("today") LocalDate today);

    /** 시·도 아래 진행 중·예정 행사가 있는 시·군·구 */
    List<RegionCount> findSigunguWithEventCount(@Param("sidoCode") String sidoCode,
                                                @Param("today") LocalDate today);

    /**
     * [S] 자연어 검색: 시·도 아래에서 이름이 같은 시·군·구 코드. 없으면 null.
     * 구가 따로 있는 시(수원시 등)는 장소가 구 코드로 저장되므로 null을 돌려 주소 검색으로 넘긴다
     */
    String findSigunguCodeByName(@Param("sidoCode") String sidoCode, @Param("name") String name);
}
