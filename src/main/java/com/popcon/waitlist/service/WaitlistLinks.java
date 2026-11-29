package com.popcon.waitlist.service;

/** [W][L] 알림을 누르면 열 React 화면 경로 (frontend는 /popspot/ 아래, ?tab=으로 화면을 고른다) */
public final class WaitlistLinks {
    private WaitlistLinks() {
    }

    /** 내 취소표 대기·추첨 응모 화면 */
    public static final String MY_WAITLIST = "/popspot/?tab=waitlist";

    public static String ticketing(long ticketingId) {
        return "/popspot/?tab=ticketing&ticketingId=" + ticketingId;
    }
}
