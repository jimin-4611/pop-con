package com.popcon.waitlist.service;

/**
 * [W][L] 알림을 누르면 열 React 화면 경로 (?tab=으로 화면을 고른다).
 * /popspot/ 은 index.html로 리다이렉트하면서 쿼리를 버리므로 index.html을 바로 가리킨다 (PopspotPageConfig).
 */
public final class WaitlistLinks {
    private WaitlistLinks() {
    }

    /** 내 취소표 대기·추첨 응모 화면 */
    public static final String MY_WAITLIST = "/popspot/index.html?tab=waitlist";

    public static String ticketing(long ticketingId) {
        return "/popspot/index.html?tab=ticketing&ticketingId=" + ticketingId;
    }
}
