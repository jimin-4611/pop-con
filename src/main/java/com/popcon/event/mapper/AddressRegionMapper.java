package com.popcon.event.mapper;

import com.popcon.event.domain.Region;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** [P][C] 관계자가 입력한 주소에서 시·도/시·군·구 코드를 찾을 때 쓰는 지역 목록 */
@Mapper
public interface AddressRegionMapper {

    /** 시·도(1)와 시·군·구(2) 전체 */
    List<Region> findAll();
}
