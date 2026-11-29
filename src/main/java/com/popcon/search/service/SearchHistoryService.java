package com.popcon.search.service;

import org.springframework.beans.factory.annotation.Autowired;
import com.popcon.common.constant.Policy;
import com.popcon.search.dto.SearchHistoryRow;
import com.popcon.search.mapper.SearchHistoryMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/** [S] 로그인 회원의 최근 검색어. 회원당 Policy.SEARCH_HISTORY_SIZE개까지만 남긴다 */
@Service
public class SearchHistoryService {

    private final SearchHistoryMapper mapper;
    private final Clock clock;

    @Autowired
    public SearchHistoryService(SearchHistoryMapper mapper) {
        this(mapper, Clock.system(Policy.ZONE));
    }

    SearchHistoryService(SearchHistoryMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 검색어 정리: 앞뒤 공백 제거, 연속 공백 하나로. 비었거나 너무 길면 null (저장하지 않음) */
    public static String normalize(String keyword) {
        if (keyword == null) return null;
        String k = keyword.trim().replaceAll("\\s+", " ");
        if (k.isEmpty() || k.length() > Policy.SEARCH_MAX_KEYWORD_LENGTH) return null;
        return k;
    }

    @Transactional
    public void record(long memberId, String keyword) {
        String k = normalize(keyword);
        if (k == null) return;
        mapper.upsert(memberId, k, LocalDateTime.now(clock).withNano(0));
        mapper.deleteOlderThanRecent(memberId, Policy.SEARCH_HISTORY_SIZE);
    }

    @Transactional(readOnly = true)
    public List<SearchHistoryRow> recent(long memberId) {
        return mapper.findRecent(memberId, Policy.SEARCH_HISTORY_SIZE);
    }

    /** @return 지웠으면 true (남의 기록이면 false) */
    @Transactional
    public boolean delete(long memberId, long historyId) {
        return mapper.deleteById(memberId, historyId) == 1;
    }

    @Transactional
    public int clear(long memberId) {
        return mapper.deleteAll(memberId);
    }
}
