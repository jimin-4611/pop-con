package com.popcon.common.dto;

/**
 * 공통 페이징 요청 (AGENTS.md 2장: 요청 page, size).
 * page는 1부터 시작한다. 잘못된 값은 기본값으로 보정한다.
 */
public class PageRequest {

    public static final int DEFAULT_SIZE = 12;
    public static final int MAX_SIZE = 60;

    private int page = 1;
    private int size = DEFAULT_SIZE;

    public PageRequest() {
    }

    public PageRequest(int page, int size) {
        setPage(page);
        setSize(size);
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = Math.max(page, 1);
    }

    public int getSize() {
        return size;
    }

    public void setSize(int size) {
        this.size = (size < 1 || size > MAX_SIZE) ? DEFAULT_SIZE : size;
    }

    /** SQL LIMIT #{offset}, #{size} 용 */
    public int getOffset() {
        return (page - 1) * size;
    }
}
