package com.popcon.event.dto;

import com.popcon.common.dto.PageRequest;
import com.popcon.event.domain.Category;

import java.time.LocalDate;

/**
 * 행사 목록 검색 조건. 정렬은 허용 목록(Sort)으로만 받아 XML에서 choose로 분기한다 (${} 금지).
 */
public class EventSearchCondition extends PageRequest {

    public enum Sort { LATEST, POPULAR, ENDING }

    private Category category;
    private String keyword;
    private String sidoCode;
    private String sigunguCode;
    private Sort sort = Sort.LATEST;

    /** 서버 날짜. 종료된 행사 제외용 */
    private LocalDate today;

    public Category getCategory() { return category; }
    public void setCategory(Category category) { this.category = category; }
    public String getKeyword() { return keyword; }
    public void setKeyword(String keyword) {
        this.keyword = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
    }
    public String getSidoCode() { return sidoCode; }
    public void setSidoCode(String sidoCode) {
        this.sidoCode = (sidoCode == null || sidoCode.isBlank()) ? null : sidoCode;
    }
    public String getSigunguCode() { return sigunguCode; }
    public void setSigunguCode(String sigunguCode) {
        this.sigunguCode = (sigunguCode == null || sigunguCode.isBlank()) ? null : sigunguCode;
    }
    public Sort getSort() { return sort; }
    public void setSort(Sort sort) { this.sort = sort == null ? Sort.LATEST : sort; }
    public LocalDate getToday() { return today; }
    public void setToday(LocalDate today) { this.today = today; }
}
