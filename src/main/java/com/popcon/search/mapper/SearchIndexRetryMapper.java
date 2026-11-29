package com.popcon.search.mapper;

import com.popcon.search.dto.SearchIndexRetry;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [S] Elasticsearch 색인 실패 재시도 대기열 (search_index_retry) */
@Mapper
public interface SearchIndexRetryMapper {

    /** 같은 행사의 PENDING 줄이 있으면 새로 넣지 않고 그 줄을 갱신한다 (서비스에서 먼저 updatePending을 부른다) */
    int insert(@Param("eventId") long eventId, @Param("action") String action,
               @Param("lastError") String lastError, @Param("nextRetryAt") LocalDateTime nextRetryAt);

    /** 같은 행사의 PENDING 줄을 최신 작업으로 바꾼다. 바뀐 줄 수 */
    int updatePending(@Param("eventId") long eventId, @Param("action") String action,
                      @Param("lastError") String lastError);

    List<SearchIndexRetry> findDue(@Param("now") LocalDateTime now, @Param("limit") int limit);

    int markDone(@Param("retryId") long retryId);

    /** 다시 실패. status는 PENDING(다시 시도) 또는 FAILED(한도 초과) */
    int markFailed(@Param("retryId") long retryId, @Param("status") String status,
                   @Param("lastError") String lastError, @Param("nextRetryAt") LocalDateTime nextRetryAt);
}
