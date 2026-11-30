package com.popcon.notification.domain;

/**
 * notification.type 값. 새 유형이 필요하면 여기에 더한다 (DDL은 VARCHAR(30)이라 바꿀 필요 없음).
 * TODO(확인 필요): 기능설계서의 알림 유형 목록과 맞출 것.
 */
public final class NotificationType {

    private NotificationType() {
    }

    /** [W-03] 취소표 구매권 배정 */
    public static final String WAITLIST_OFFER = "WAITLIST_OFFER";
    /** [L] 추첨 당첨·낙첨 발표 */
    public static final String LOTTERY_RESULT = "LOTTERY_RESULT";
    /** [T-21] 양도 요청·수락·거절 */
    public static final String TICKET_TRANSFER = "TICKET_TRANSFER";
    /** [T-08] 예매 확정 */
    public static final String BOOKING_CONFIRMED = "BOOKING_CONFIRMED";
    /** [P] 입장권 구매 취소 */
    public static final String BOOKING_CANCELLED = "BOOKING_CANCELLED";
    /** [T] 그룹 예매 초대·결과 */
    public static final String GROUP_BOOKING = "GROUP_BOOKING";
    /** [F] 펀딩 소식·결과 */
    public static final String FUNDING = "FUNDING";
    /** [B] 숙소 예약 */
    public static final String STAY = "STAY";
    /** [N-03] 관계자 전환 신청 승인·반려 (A-03) */
    public static final String PARTNER_REQUEST = "PARTNER_REQUEST";
    /** [N-03] 관계자가 올린 행사·티켓팅 심사 승인·반려 */
    public static final String EVENT_REVIEW = "EVENT_REVIEW";
    /** 운영 공지 등 그 밖의 알림 */
    public static final String SYSTEM = "SYSTEM";
}
