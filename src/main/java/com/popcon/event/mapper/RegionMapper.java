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
}
