package com.popcon.common.dto;

import java.util.List;

/**
 * 공통 페이징 응답 (AGENTS.md 2장: 목록, 전체 건수, 페이지 정보).
 */
public class PageResponse<T> {

    private static final int PAGE_BLOCK = 5;

    private final List<T> content;
    private final long totalCount;
    private final int page;
    private final int size;

    public PageResponse(List<T> content, long totalCount, PageRequest request) {
        this.content = content;
        this.totalCount = totalCount;
        this.page = request.getPage();
        this.size = request.getSize();
    }

    public List<T> getContent() {
        return content;
    }

    public long getTotalCount() {
        return totalCount;
    }

    public int getPage() {
        return page;
    }

    public int getSize() {
        return size;
    }

    public int getTotalPages() {
        return (int) Math.max(1, (totalCount + size - 1) / size);
    }

    public boolean isHasPrev() {
        return page > 1;
    }

    public boolean isHasNext() {
        return page < getTotalPages();
    }

    /** 화면 페이지 번호 묶음 시작 (5개 단위) */
    public int getStartPage() {
        return ((page - 1) / PAGE_BLOCK) * PAGE_BLOCK + 1;
    }

    public int getEndPage() {
        return Math.min(getStartPage() + PAGE_BLOCK - 1, getTotalPages());
    }

    public boolean isEmpty() {
        return content == null || content.isEmpty();
    }
}
