package com.popcon.common.constant;

import java.time.ZoneId;

/**
 * 정책값 모음 (AGENTS.md 8장, 기능설계서 9장).
 * 코드에 숫자를 직접 쓰지 말고 여기 값을 쓴다.
 */
public final class Policy {

    private Policy() {
    }

    /** 모든 시각 판단 기준 (공통 규칙 1) */
    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    /** 로그인 실패 잠금: 5회 실패 시 10분 */
    public static final int LOGIN_MAX_FAIL = 5;
    public static final int LOGIN_LOCK_MINUTES = 10;

    /** 이메일 인증·재설정 링크 유효 시간 (분) */
    public static final int EMAIL_TOKEN_MINUTES = 30;

    /**
     * [M-10] 인증 메일 재발송 간격 (초). 메일 폭탄 방지.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int EMAIL_RESEND_COOLDOWN_SECONDS = 60;

    /**
     * [N-04] 메일 발송 재시도 최대 횟수. 넘으면 FAILED.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int MAIL_MAX_RETRY = 5;

    /** [N-04] 커밋 직후 발송이 실패·누락된 메일을 재시도 스케줄러가 집어 가기까지 기다리는 시간 (초) */
    public static final int MAIL_RETRY_GRACE_SECONDS = 60;

    /** [T-06] 좌석 선점 유지 시간 (분) */
    public static final int SEAT_HOLD_MINUTES = 5;

    /** [T-07] 결제 제한 시간 (분). 결제 시작 시 선점을 이 시간만큼 한 번 연장한다 */
    public static final int PAYMENT_LIMIT_MINUTES = 3;

    /** [T-06] 선점 요청 제한: 회원당 10초에 5회 */
    public static final int HOLD_RATE_LIMIT_COUNT = 5;
    public static final int HOLD_RATE_LIMIT_WINDOW_SECONDS = 10;
}
