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
}
