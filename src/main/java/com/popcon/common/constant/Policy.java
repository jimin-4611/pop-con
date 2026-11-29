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

    /**
     * [H-04] 연말 결산 캐시(yearly_recap) 유지 시간 (분). 지나면 티켓으로 다시 집계한다.
     * 메모·별점을 고치면 그 해 캐시는 바로 지운다.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int RECAP_CACHE_MINUTES = 60;

    // ---------- [S][C][P] 검색·리뷰·신고·입장권 (파트 2) ----------
    // TODO(확인 필요): 아래 값은 기능설계서 9장에 없어 임시로 정했다. 팀 확인 후 확정.

    /** [S] 통합 검색어 최대 길이 (member_search_history.keyword VARCHAR(100)) */
    public static final int SEARCH_MAX_KEYWORD_LENGTH = 100;
    /** [S] 최근 검색어 보관·표시 개수 (회원당) */
    public static final int SEARCH_HISTORY_SIZE = 10;
    /** [S] Elasticsearch 호출이 실패하면 이 시간(초) 동안은 바로 MySQL 검색으로 처리한다 */
    public static final int SEARCH_ENGINE_COOLDOWN_SECONDS = 30;
    /** [S] 색인 실패 재시도: 최대 횟수, 첫 대기 시간(초, 실패할 때마다 2배) */
    public static final int SEARCH_INDEX_MAX_RETRY = 5;
    public static final int SEARCH_INDEX_RETRY_BASE_SECONDS = 60;

    /** [C] 리뷰 내용 최대 길이 (review.content VARCHAR(2000)), 신고 추가 설명 최대 길이 (report.detail VARCHAR(500)) */
    public static final int REVIEW_MAX_LENGTH = 2000;
    public static final int REPORT_DETAIL_MAX_LENGTH = 500;

    /** [P] 입장권 선점 유지 시간 (분). 좌석 선점과 같은 값 */
    public static final int ENTRY_HOLD_MINUTES = SEAT_HOLD_MINUTES;
    /** [P] 일반예매 등록 한 번에 만들 수 있는 회차(방문 시간대) 수 */
    public static final int ENTRY_MAX_SCHEDULES = 200;

    /** [T-20] 그룹 예매 정원 (방장 포함). 1인 1석 */
    public static final int GROUP_BOOKING_MAX_MEMBERS = 4;

    /**
     * [T-20] 그룹 예매 좌석을 고를 수 있는 최소 인원 (방장 포함).
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int GROUP_BOOKING_MIN_MEMBERS = 2;

    /**
     * [T-20] 그룹 예매 선점·결제 제한 (분). 세션을 만든 때부터 센다 (group_booking.expires_at).
     * TODO(확인 필요): 설계서가 "좌석 선점부터"를 뜻하는지 확인. 지금은 DDL 주석대로 생성 + 8분.
     */
    public static final int GROUP_BOOKING_LIMIT_MINUTES = 8;

    // ---- [W][L] 대기열·추첨 ----

    /** [W-03] 구매권 유효 시간 (분). 좌석 배정 시각부터 센다 */
    public static final int WAITLIST_OFFER_MINUTES = 30;

    /** [W-07] 구매권 만료 제재: 최근 이 기간(일) 안에 이 횟수만큼 만료되면 대기 신청을 이 기간(일) 동안 막는다 */
    public static final int OFFER_EXPIRY_SANCTION_COUNT = 15;
    public static final int OFFER_EXPIRY_SANCTION_WINDOW_DAYS = 30;
    public static final int OFFER_EXPIRY_BAN_DAYS = 7;

    /** [W-07] 이 시각(시)부터 다음 날 이 시각(시) 전까지 발급한 구매권은 만료 제재 집계에서 뺀다 (23~08시) */
    public static final int OFFER_SANCTION_EXCLUDE_FROM_HOUR = 23;
    public static final int OFFER_SANCTION_EXCLUDE_TO_HOUR = 8;

    /** [W-03] 좌석 반환 한 번에 살펴볼 대기자 수 (회차당 대기 순서대로) */
    public static final int WAITLIST_ASSIGN_SCAN_LIMIT = 200;

    /** [L] 추첨 응모 매수 (1~2매), 당첨 결제 기한 (시간, 발표부터) */
    public static final int LOTTERY_MIN_QTY = 1;
    public static final int LOTTERY_MAX_QTY = 2;
    public static final int LOTTERY_PAY_HOURS = 24;

    // ===== [N][R] 알림·추천·취향 월드컵 =====

    /** [R-01] 추천 대상 기간: 오늘부터 이 기간 안에 열리는(진행 중 포함) 행사만 (일) */
    public static final int RECOMMEND_WINDOW_DAYS = 14;

    /** [R-05] 발견 슬롯: 추천 목록에서 이 개수마다 1개는 취향 밖 새 행사 */
    public static final int RECOMMEND_DISCOVERY_EVERY = 5;

    /**
     * [R-01] 추천 목록 최대 개수, 점수를 매길 후보 행사 최대 수.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int RECOMMEND_MAX_ITEMS = 20;
    public static final int RECOMMEND_CANDIDATE_LIMIT = 300;

    /** [R-06] 코스 추천 반경 (m) */
    public static final int COURSE_RADIUS_METERS = 2000;

    /**
     * [R-06] 코스에 담을 주변 행사 수, 도보 시간 계산용 걸음 속도 (m/분).
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int COURSE_MAX_SPOTS = 4;
    public static final int COURSE_WALK_METERS_PER_MINUTE = 67;

    /** [R-08] 취향 월드컵 시작 강 수 (DDL chk_taste_tournament_size: 8 / 16) */
    public static final int TASTE_TOURNAMENT_DEFAULT_SIZE = 8;

    /**
     * [R-02] 관심사 고르기 최대 개수 (카테고리 / 지역).
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int PREFERENCE_MAX_CATEGORIES = 6;
    public static final int PREFERENCE_MAX_REGIONS = 5;

    /**
     * [N-05] 알림 실시간 연결(SSE) 유지 시간 (분)과 회원당 동시 연결 수. 끊기면 브라우저가 다시 붙는다.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int NOTIFICATION_STREAM_MINUTES = 10;
    public static final int NOTIFICATION_STREAM_MAX_PER_MEMBER = 5;

    // ----- [F] 펀딩 (확장). TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정 -----

    /** [F] 후원 선점(PENDING) 유지 시간 (분). 이 안에 결제하지 않으면 리워드 수량·버스 좌석을 돌려준다 */
    public static final int FUNDING_PLEDGE_HOLD_MINUTES = 10;

    /** [F] 리워드 1인 최대 수량의 상한 (funding_reward.max_per_member) */
    public static final int FUNDING_MAX_PER_MEMBER_LIMIT = 10;

    /** [F] 펀딩 하나에 둘 수 있는 리워드 수·버스 수 */
    public static final int FUNDING_MAX_REWARDS = 10;
    public static final int FUNDING_MAX_BUSES = 10;

    /** [F] 목표 금액·리워드 가격 상한 (원). funding.goal_amount, funding_pledge.amount가 INT라 넘치지 않게 둔다 */
    public static final int FUNDING_MAX_GOAL_AMOUNT = 1_000_000_000;
    public static final int FUNDING_MAX_REWARD_PRICE = 10_000_000;

    /** [F] 모집 기간 최대 일수 */
    public static final int FUNDING_MAX_PERIOD_DAYS = 90;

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
