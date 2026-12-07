package com.popcon.search.mapper;

import com.popcon.search.dto.SearchHistoryRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [S] 회원 최근 검색어 (member_search_history). 모든 쿼리는 member_id로 범위를 좁힌다 */
@Mapper
public interface SearchHistoryMapper {

    /** 회원 행을 잠그고 회원 상태를 돌려준다. 회원이 없으면 null */
    String lockMemberStatus(@Param("memberId") long memberId);

    /** 같은 검색어가 있으면 시각만 갱신 (uk_member_search_keyword) */
    int upsert(@Param("memberId") long memberId, @Param("keyword") String keyword,
               @Param("searchedAt") LocalDateTime searchedAt);

    List<SearchHistoryRow> findRecent(@Param("memberId") long memberId, @Param("limit") int limit);

    /** 최근 keep개만 남기고 지운다 */
    int deleteOlderThanRecent(@Param("memberId") long memberId, @Param("keep") int keep);

    int deleteById(@Param("memberId") long memberId, @Param("historyId") long historyId);

    int deleteAll(@Param("memberId") long memberId);
}
