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

    /** [S] 자연어 검색용 선택 조건. null이면 조건에서 뺀다 */
    private LocalDate dateFrom;
    private LocalDate dateTo;
    private Integer maxPrice;
    /** 지역 코드가 없는 지역: 장소 주소에 들어 있는 지역 이름 */
    private String addressKeyword;
    /** 소개 태그(event_tag)에 들어 있는 말. 앞의 #은 뗀다 */
    private String tag;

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
    public LocalDate getDateFrom() { return dateFrom; }
    public void setDateFrom(LocalDate dateFrom) { this.dateFrom = dateFrom; }
    public LocalDate getDateTo() { return dateTo; }
    public void setDateTo(LocalDate dateTo) { this.dateTo = dateTo; }
    public Integer getMaxPrice() { return maxPrice; }
    public void setMaxPrice(Integer maxPrice) { this.maxPrice = maxPrice; }
    public String getAddressKeyword() { return addressKeyword; }
    public void setAddressKeyword(String addressKeyword) {
        this.addressKeyword = (addressKeyword == null || addressKeyword.isBlank()) ? null : addressKeyword.trim();
    }
    public String getTag() { return tag; }
    public void setTag(String tag) {
        String value = tag == null ? "" : tag.strip().replaceFirst("^#+", "").strip();
        this.tag = value.isEmpty() ? null : value;
    }
    public LocalDate getToday() { return today; }
    public void setToday(LocalDate today) { this.today = today; }
}
