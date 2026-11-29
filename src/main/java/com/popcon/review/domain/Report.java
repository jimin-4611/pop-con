package com.popcon.review.domain;

/** [C] report 테이블 한 줄 (처리에 필요한 컬럼). 컬럼 순서 = 생성자 순서 */
public record Report(Long reportId, Long reporterMemberId, String targetType, Long targetId, String status) {

    public static final String PENDING = "PENDING";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String REJECTED = "REJECTED";

    /** 이 파트(행사·리뷰)에서 받는 신고 대상. FUNDING 등은 해당 파트가 추가한다 */
    public enum TargetType { EVENT, REVIEW }

    /** report.reason_code */
    public enum Reason { SPAM, ABUSE, FALSE_INFO, COPYRIGHT, ETC }
}
