package com.popcon.search.dto;

/** [S] search_index_retry 한 줄 (재시도 대상). 컬럼 순서 = 생성자 순서 */
public record SearchIndexRetry(Long retryId, Long eventId, String action, Integer attemptCount) {
}
