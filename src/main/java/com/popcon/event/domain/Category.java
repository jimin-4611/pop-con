package com.popcon.event.domain;

/** 행사 카테고리 (AGENTS.md 7장). DB에는 name()이 저장된다. */
public enum Category {
    PERFORMANCE("공연"),
    MOVIE("영화"),
    EXHIBITION("전시"),
    POPUP("팝업스토어"),
    COLLAB_CAFE("콜라보카페"),
    FESTIVAL("축제");

    private final String label;

    Category(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** 잘못된 값은 null (= 전체) */
    public static Category fromParam(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Category.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
