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

    /**
     * [S] 자연어 검색: 질문 최대 길이, IP당 분당 호출 수, 해석 결과 캐시 시간.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int AI_SEARCH_MAX_QUERY_LENGTH = 200;
    public static final int AI_SEARCH_PER_MINUTE = 10;
    public static final int AI_SEARCH_CACHE_HOURS = 24;

    /**
     * [T] 행사 등록 좌석 배치도 사진 분석: 회원당 분당 호출 수, 사진(base64) 최대 길이.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int AI_SEAT_MAP_PER_MINUTE = 3;
    public static final int AI_SEAT_MAP_MAX_IMAGE_CHARS = 6_000_000;
}
