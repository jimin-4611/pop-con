package com.popcon.search.repository;

import com.popcon.search.domain.EventSearchDocument;

import java.time.LocalDate;
import java.util.List;

/**
 * [S] 행사 검색 엔진 (Elasticsearch events 색인). 서비스는 이 인터페이스만 쓴다 (단위 테스트에서 가짜로 바꾼다).
 * 모든 메서드는 엔진에 닿지 못하면 {@link SearchEngineException}을 던진다.
 */
public interface EventSearchEngine {

    /** 색인이 없으면 nori 분석기 설정으로 만든다. 새로 만들었으면 true */
    boolean ensureIndex();

    void upsert(List<EventSearchDocument> documents);

    void delete(long eventId);

    /** 전체 색인 뒤 정리: syncedAt이 이 값보다 작은 문서(이번 작업에서 다시 넣지 않은 행사)를 지운다 */
    long deleteNotSyncedSince(long syncedAt);

    Hits search(Query query);

    /**
     * @param keyword  검색어 (필수)
     * @param category 카테고리 코드 (PERFORMANCE 등), 없으면 전체
     * @param today    이 날짜 이전에 끝난 행사는 뺀다
     */
    record Query(String keyword, String category, LocalDate today, int offset, int size) {
    }

    /**
     * @param titleHighlight 검색어에 맞은 부분을 {@link #HIGHLIGHT_START}·{@link #HIGHLIGHT_END}로 감싼 제목. 없으면 null.
     *                       HTML 태그가 아니라서 화면은 글자로만 다룬다 (XSS 방지)
     */
    record Hit(long eventId, String titleHighlight) {
    }

    record Hits(long total, List<Hit> hits) {
    }

    /** 하이라이트 표시용 글자 (유니코드 사용자 영역). 행사 제목에 들어갈 일이 없는 글자다 */
    String HIGHLIGHT_START = "";
    String HIGHLIGHT_END = "";

    class SearchEngineException extends RuntimeException {
        public SearchEngineException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
