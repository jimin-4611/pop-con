package com.popcon.common.dto;

import java.util.List;

/**
 * 공통 페이징 응답 (AGENTS.md 2장: 목록, 전체 건수, 페이지 정보).
 *
 * 마지막 페이지를 넘은 요청: page는 실제로 조회한 페이지(요청값, MAX_PAGE 상한)를 그대로 돌려주고 content는 비어 있다.
 * 다른 페이지 정보는 그 상태에 맞춘다: hasNext=false, hasPrev=true, 번호 묶음(startPage~endPage)은 마지막 묶음.
 * (응답의 page를 마지막 페이지로 바꾸면 비어 있는 content와 맞지 않으므로 바꾸지 않는다)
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

    /** 화면 페이지 번호 묶음 시작 (5개 단위). 마지막 페이지를 넘은 요청이면 마지막 묶음 (항상 startPage <= endPage) */
    public int getStartPage() {
        int current = Math.min(page, getTotalPages());
        return ((current - 1) / PAGE_BLOCK) * PAGE_BLOCK + 1;
    }

    public int getEndPage() {
        return Math.min(getStartPage() + PAGE_BLOCK - 1, getTotalPages());
    }

    public boolean isEmpty() {
        return content == null || content.isEmpty();
    }
}
