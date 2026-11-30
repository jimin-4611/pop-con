package com.popcon.notification.service;

/**
 * [N-03][P][T] 알림 문구의 행사 이름. 회차로 나눠 파는 행사면 "제목 n회차"로 어느 회차인지 밝힌다.
 * 회차가 없는 단일 공연(roundNo null)은 제목 그대로.
 */
public final class EventLabel {

    private EventLabel() {
    }

    public static String withRound(String title, Integer roundNo) {
        return roundNo == null ? title : title + " " + roundNo + "회차";
    }

    /** 행사 이름이 없던 알림 본문 앞에 붙이는 "제목 n회차 · ". 행사를 못 찾았으면(title null) 빈 문자열 */
    public static String prefix(String title, Integer roundNo) {
        return title == null ? "" : withRound(title, roundNo) + " · ";
    }
}
