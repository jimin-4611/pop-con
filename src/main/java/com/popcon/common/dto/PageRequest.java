package com.popcon.common.dto;

/**
 * 공통 페이징 요청 (AGENTS.md 2장: 요청 page, size).
 * page는 1부터 시작한다. 1보다 작으면 1, MAX_PAGE보다 크면 MAX_PAGE로 보정한다.
 * size는 1보다 작으면 기본값, MAX_SIZE보다 크면 MAX_SIZE로 보정한다.
 */
public class PageRequest {

    public static final int DEFAULT_SIZE = 12;
    public static final int MAX_SIZE = 60;
    /**
     * 페이지 번호 상한. 크면 (page - 1) * size가 int를 넘어 음수 OFFSET(SQL 오류)이 되거나, DB가 앞쪽 행을 모두 읽고 버린다.
     * 상한을 넘으면 상한 페이지로 보정한다 (빈 목록).
     * TODO(확인 필요): 기능설계서에 없는 값. 팀 확인 후 확정.
     */
    public static final int MAX_PAGE = 10_000;

    private int page = 1;
    private int size = DEFAULT_SIZE;

    public PageRequest() {
    }

    public PageRequest(int page, int size) {
        setPage(page);
        setSize(size);
    }

    /** 목록마다 기본 크기가 다를 때 (예: 리뷰 10개). size가 1보다 작으면 defaultSize를 쓴다 */
    public PageRequest(int page, int size, int defaultSize) {
        setPage(page);
        setSize(size < 1 ? defaultSize : size);
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = Math.min(Math.max(page, 1), MAX_PAGE);
    }

    public int getSize() {
        return size;
    }

    public void setSize(int size) {
        this.size = size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
    }

    /** SQL LIMIT #{offset}, #{size} 용 */
    public int getOffset() {
        return (page - 1) * size;
    }
}
