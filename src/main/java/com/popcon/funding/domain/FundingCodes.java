package com.popcon.funding.domain;

import java.util.Set;

/**
 * [F] 펀딩 상태·코드값. DDL(04-extension-schema.sql 6장과 [F] 추가 구역)의 CHECK 값과 같아야 한다.
 */
public final class FundingCodes {

    private FundingCodes() {
    }

    // funding.status
    public static final String DRAFT = "DRAFT";
    public static final String PENDING = "PENDING";
    public static final String OPEN = "OPEN";
    public static final String SUCCEEDED = "SUCCEEDED";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";
    public static final String REJECTED = "REJECTED";

    /** 관계자가 내용을 고칠 수 있는 상태 (심사 전·반려 후). 모집이 시작되면 소식(NOTICE)으로만 알린다 */
    public static final Set<String> EDITABLE = Set.of(DRAFT, REJECTED);

    /** 관계자가 펀딩을 접을 수 있는 상태 */
    public static final Set<String> CANCELLABLE = Set.of(DRAFT, PENDING, REJECTED, OPEN);

    /** 상세 화면을 누구나 볼 수 있는 상태. 목록에는 CANCELLED를 빼고 보여 준다 */
    public static final Set<String> PUBLIC_DETAIL = Set.of(OPEN, SUCCEEDED, FAILED, CANCELLED);

    /**
     * 화면 표시용 진행 단계 (SQL CASE로 계산). OPEN을 시각으로 나눈다.
     * UPCOMING(오픈 예정) / ONGOING(모집 중) / CLOSING(마감, 정산 대기) / 그 밖에는 status 그대로
     */
    public static final String PHASE_UPCOMING = "UPCOMING";
    public static final String PHASE_ONGOING = "ONGOING";
    public static final String PHASE_CLOSING = "CLOSING";

    // funding_type.type_code 중 화면·검증이 다른 유형
    public static final String TYPE_BUS = "BUS";
    public static final String TYPE_AD = "AD";

    // funding_pledge.status
    public static final String PLEDGE_PENDING = "PENDING";
    public static final String PLEDGE_PLEDGED = "PLEDGED";
    public static final String PLEDGE_EXPIRED = "EXPIRED";
    public static final String PLEDGE_CANCELLED = "CANCELLED";
    public static final String PLEDGE_REFUNDED = "REFUNDED";

    // funding_bus.status
    public static final String BUS_OPEN = "OPEN";
    public static final String BUS_CONFIRMED = "CONFIRMED";
    public static final String BUS_CANCELLED = "CANCELLED";

    // funding_post
    public static final String POST_NOTICE = "NOTICE";
    public static final String POST_COMMENT = "COMMENT";
    public static final String POST_VISIBLE = "VISIBLE";
    public static final String POST_DELETED = "DELETED";

    /** funding_post.content VARCHAR(2000) */
    public static final int POST_MAX_LENGTH = 2000;
}
