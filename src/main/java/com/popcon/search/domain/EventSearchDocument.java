package com.popcon.search.domain;

import java.time.LocalDate;
import java.util.List;

/**
 * [S] Elasticsearch events 색인 문서 한 건 (기준 데이터는 MySQL event 테이블).
 * syncedAt: 이 문서를 넣은 색인 작업 번호. 전체 색인 뒤 이보다 오래된 문서는 지운다 (DB에서 사라진 행사 정리).
 */
public record EventSearchDocument(
        long eventId,
        String title,
        String venueName,
        String address,
        String organizerName,
        List<String> tags,
        String category,
        String categoryLabel,
        String genreName,
        String saleType,
        LocalDate startDate,
        LocalDate endDate,
        long syncedAt
) {
}
