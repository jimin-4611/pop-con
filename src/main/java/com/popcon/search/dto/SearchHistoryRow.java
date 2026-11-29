package com.popcon.search.dto;

import java.time.LocalDateTime;

/** [S] 최근 검색어 한 줄 (member_search_history) */
public record SearchHistoryRow(Long historyId, String keyword, LocalDateTime searchedAt) {
}
