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

    /**
     * [M-09] 소셜 가입·로그인 확인 대기 시간 (분). "이미 가입된 계정이에요. 로그인할까요?"에 답할 수 있는 시간.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int SOCIAL_PENDING_MINUTES = 5;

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


    /** [T-06] 좌석 선점 유지 시간 (분) */
    public static final int SEAT_HOLD_MINUTES = 5;

    /** [T-07] 결제 제한 시간 (분). 결제 시작 시 선점을 이 시간만큼 한 번 연장한다 */
    public static final int PAYMENT_LIMIT_MINUTES = 3;

    /** [T-06] 선점 요청 제한: 회원당 10초에 5회 */
    public static final int HOLD_RATE_LIMIT_COUNT = 5;
    public static final int HOLD_RATE_LIMIT_WINDOW_SECONDS = 10;

    /** [T-10] 취소 가능 기한: 공연 시작 이 시간 전까지. 수수료 규칙보다 우선하고, 이후는 양도만 */
    public static final int CANCEL_DEADLINE_HOURS = 24;

    /**
     * [T-10] 예매 다음 날부터의 취소 수수료율 (%). 예매 당일(자정까지)은 무료.
     * TODO(확인 필요): 설계서 미결정 #3 "관람일까지 남은 기간별 비율". 팀에서 구간을 정하면 CancelFeePolicy를 고친다
     */
    public static final int CANCEL_FEE_PERCENT_AFTER_BOOKING_DAY = 0;

    /** [T-16] 회전 QR 갱신 주기 (초). 검표는 현재·직전 구간까지 허용 */
    public static final int QR_WINDOW_SECONDS = 30;

    /** [T-16] 검표 가능 시간: 공연 시작 이 시간 전부터 종료 시각까지 */
    public static final int CHECKIN_OPEN_BEFORE_HOURS = 2;

    /** [T-21] 양도 마감: 공연 시작 이 시간 전까지 (티켓당 1회) */
    public static final int TRANSFER_DEADLINE_HOURS = 3;

    /** [T-21] 지정 양도 수락·결제 기한 (시간). 양도 마감과 중 빠른 쪽 */
    public static final int TRANSFER_ACCEPT_HOURS = 24;

    /*
     * [E-01~E-04] 판매처 상품 링크.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    /** 상품 링크 1개에 연결할 수 있는 행사 수 */
    public static final int SELLER_PRODUCT_MAX_EVENTS = 10;
    /** 판매처 1곳이 등록할 수 있는 상품 링크 수 */
    public static final int SELLER_PRODUCT_MAX = 100;
    /** 행사 상세 "관련 상품"에 보여 줄 최대 개수 */
    public static final int EVENT_PRODUCT_LIST_LIMIT = 12;
    /** 판매처 화면의 일별 클릭 통계 기간 (일) */
    public static final int SELLER_CLICK_STAT_DAYS = 30;

    /*
     * [B-01~B-06] 숙소.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    /** 숙소 예약 결제 제한 시간 (분). 지나면 예약이 만료되고 재고가 돌아간다 */
    public static final int STAY_PAYMENT_MINUTES = 10;
    /** 한 번에 예약할 수 있는 최대 박 수 */
    public static final int STAY_MAX_NIGHTS = 7;
    /** 한 번에 예약할 수 있는 최대 객실 수 */
    public static final int STAY_MAX_ROOMS = 4;
    /** 확정 예약 취소 기한: 체크인 이 일수 전 날까지 (1이면 전날까지 취소 가능, 체크인 당일은 불가). 결제 대기 예약은 언제든 취소 */
    public static final int STAY_CANCEL_DEADLINE_DAYS = 1;
    /** 예약 가능한 가장 먼 체크인 날짜 (오늘부터 일수). 관계자가 재고를 열 수 있는 범위와 같다 */
    public static final int STAY_BOOKABLE_DAYS = 180;
    /** 관계자가 한 번에 재고를 열 수 있는 날짜 수 */
    public static final int STAY_INVENTORY_MAX_DAYS = 92;
    /** 행사장 근처 숙소 반경 (km). 장소 좌표가 없으면 같은 시·군·구로 찾는다 */
    public static final double STAY_NEARBY_RADIUS_KM = 5.0;
    /** 행사 상세 "근처 숙소"에 보여 줄 최대 개수 */
    public static final int STAY_NEARBY_LIMIT = 10;
    /** 숙소 1곳의 사진 수 */
    public static final int STAY_IMAGE_MAX = 10;
}
