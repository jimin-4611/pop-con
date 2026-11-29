package com.popcon.search.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * [S] 색인용 행사 한 줄 (SearchEventMapper.findIndexRows). 컬럼 순서 = 생성자 순서.
 * visible: 화면에 보이는 행사인지 (EventMapper visibleCondition). false면 색인에서 지운다.
 */
public record EventIndexRow(Long eventId, String title, String category, String genreName, String saleType,
                            LocalDate startDate, LocalDate endDate, String venueName, String venueAddress,
                            String organizerName, Boolean visible, LocalDateTime updatedAt) {

    public boolean isVisible() {
        return Boolean.TRUE.equals(visible);
    }
}
