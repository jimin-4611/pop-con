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
     * [M-02] IP별 로그인 실패 제한: 같은 IP에서 10분 동안 20회 실패하면 그 창이 끝날 때까지 로그인 시도를 받지 않는다 (429).
     * 계정별 잠금(위)은 계정 하나만 막으므로, 여러 계정을 번갈아 대입하는 경우를 따로 막는다.
     * [M-03] 아이디 찾기·비밀번호 재설정 메일 요청도 같은 IP에서 10분에 10회까지.
     * TODO(확인 필요): 임의 값, 팀 확인 필요. 기능설계서 9장에 없는 값.
     */
    public static final int LOGIN_IP_MAX_FAIL = 20;
    public static final int LOGIN_IP_WINDOW_MINUTES = 10;
    public static final int RECOVERY_IP_MAX_REQUESTS = 10;
    public static final int RECOVERY_IP_WINDOW_MINUTES = 10;

    /**
     * [M-03][M-05][A-02] 세션 무효화 기준 시각(세션 에포크).
     * 비밀번호 재설정·변경, 탈퇴, 관리자 정지·권한 변경 때 Redis에 기준 시각을 적고, 그보다 먼저 로그인한 세션은 다음 요청에서 끊는다.
     * 보관 시간은 세션 유지 시간(30분 미사용 시 만료, ClusterSessionConfig)보다 길게 둔다. 그 안에 쓰이지 않은 세션은 스스로 만료된다.
     * 서버마다 기준 시각을 잠깐 기억해 요청마다 Redis를 읽지 않는다 (다른 서버의 세션은 최대 이 시간만큼 늦게 끊긴다).
     * TODO(확인 필요): 임의 값, 팀 확인 필요. 기능설계서 9장에 없는 값.
     */
    public static final int SESSION_EPOCH_TTL_MINUTES = 60;
    public static final long SESSION_EPOCH_LOCAL_CACHE_MILLIS = 3_000L;
    public static final int SESSION_EPOCH_LOCAL_CACHE_MAX_ENTRIES = 10_000;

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
     * [S] AI 어시스턴트(행사 찾기 + 사이트 이용 안내): 질문 최대 길이, 함께 보내는 앞선 대화 수와 한 마디 최대 길이,
     * 분당 호출 수(회원은 회원별, 비회원은 IP별), 비회원 IP별 하루 호출 수, 답변 캐시 시간.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int ASSISTANT_MAX_QUESTION_LENGTH = 200;
    public static final int ASSISTANT_HISTORY_TURNS = 6;
    public static final int ASSISTANT_HISTORY_TEXT_MAX_LENGTH = 500;
    public static final int ASSISTANT_PER_MINUTE = 10;
    public static final int ASSISTANT_GUEST_PER_DAY = 30;
    public static final int ASSISTANT_CACHE_HOURS = 24;


    /**
     * [공통] 이미지 업로드(포스터·대표 이미지·로고·상품·숙소 사진): 파일 최대 크기와 회원당 시간당 업로드 수.
     * 크기는 application.yaml multipart max-file-size와 같게 둔다.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int UPLOAD_IMAGE_MAX_BYTES = 5 * 1024 * 1024;
    public static final int UPLOAD_IMAGES_PER_HOUR = 60;

    /** [T-06] 좌석 선점 유지 시간 (분) */
    public static final int SEAT_HOLD_MINUTES = 5;

    /** [T-07] 결제 제한 시간 (분). 결제 시작 시 선점을 이 시간만큼 한 번 연장한다 */
    public static final int PAYMENT_LIMIT_MINUTES = 3;

    /** [T-06] 선점 실패 시 대체 좌석을 고를 후보 수 (같은 가격, 원래 자리에서 가까운 순) */
    public static final int SEAT_SUGGESTION_CANDIDATES = 60;

    /** [T-06] 선점 요청 제한: 회원당 10초에 5회 */
    public static final int HOLD_RATE_LIMIT_COUNT = 5;
    public static final int HOLD_RATE_LIMIT_WINDOW_SECONDS = 10;

    /**
     * [T-02] 좌석 배치도: 격자 최대 크기(열·행), 배치도 하나의 최대 좌석·시설물 수,
     * AI 사진 분석 회원당 시간당 횟수와 사진 최대 크기 (application.yaml multipart 한도와 같게 둔다).
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int SEAT_MAP_MAX_COLUMNS = 999;
    public static final int SEAT_MAP_MAX_ROWS = 999;
    public static final int SEAT_MAP_MAX_SEATS = 5000;
    public static final int SEAT_MAP_MAX_FACILITIES = 500;
    public static final int SEAT_MAP_AI_PER_HOUR = 10;
    public static final int SEAT_MAP_AI_MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    /** [P-03] seat_layout.editor_draft(편집기 상태 JSON) 최대 크기. UTF-8 바이트 기준 */
    public static final int SEAT_MAP_EDITOR_DRAFT_MAX_BYTES = 1024 * 1024;

    /** [P][T] 지정석 행사 한 건에 등록할 수 있는 회차 수. 회차마다 배치도 좌석을 복사하므로 상한을 둔다.
     *  TODO(확인 필요): 기능설계서에 회차 수 상한이 없다. 팀 확인 후 확정 */
    public static final int SEAT_MAX_ROUNDS = 30;

    /**
     * [P][C-05] 관계자 등록: 행사 공지 최대 글자 수, 태그 개수·태그당 글자 수(event_tag.tag VARCHAR(30)),
     * 회차 출연진 글자 수(event_schedule.cast_info VARCHAR(500)).
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int EVENT_NOTICE_MAX_LENGTH = 2000;
    public static final int EVENT_MAX_TAGS = 10;
    public static final int EVENT_TAG_MAX_LENGTH = 30;
    public static final int SCHEDULE_CAST_MAX_LENGTH = 500;

    /**
     * [P] 관계자 등록 가격 상한 (좌석 가격·입장권 가격, 원). 1인 최대 매수(4매)를 곱해도 int 합계가 넘치지 않게 둔다.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int REGISTRATION_MAX_PRICE = 10_000_000;

    /**
     * [P] 관계자 등록 날짜(행사 기간·판매 기간·회차)가 오늘에서 앞뒤로 벗어날 수 없는 햇수.
     * DATE·DATETIME 컬럼이 받지 못하는 연도(음수, 10000년 이상)와 0001년 같은 값을 등록 단계에서 막는다.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int REGISTRATION_DATE_RANGE_YEARS = 2;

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

    // ===== [T-18] 대기실 입장과 입장 속도 자동 조절 =====
    // TODO(확인 필요): 설계서 9장은 진입 시작·입장 허용 유효·이탈 판정만 정한다.
    // 첫 입장 인원과 아래 입장 속도·부하 기준은 부하 테스트(docker/loadtest)로 정한 값이라 팀 확인이 필요하다.

    /** [T-18] 대기실 진입 시작: 오픈 이 시간(분) 전부터 줄을 선다. 입장 허용은 오픈 시각부터 */
    public static final int WAITING_ROOM_ENTRY_BEFORE_MINUTES = 10;
    /** [T-18] 입장 허용 유효 시간 (분) */
    public static final int WAITING_ROOM_ADMISSION_MINUTES = 10;
    /** [T-18] 이탈 판정: 이 시간(초) 동안 대기 신호가 없으면 줄에서 뺀다 */
    public static final int WAITING_ROOM_HEARTBEAT_TIMEOUT_SECONDS = 45;
    /** Redis 재시작 뒤 대기자가 기존 순번으로 접속 신호를 복원할 시간 */
    public static final int WAITING_ROOM_RECOVERY_GRACE_SECONDS = 60;
    /** [T-18] 오픈 직후 바로 들여보내는 인원 (회차당) */
    public static final int WAITING_ROOM_INITIAL_ADMISSION = 50;
    /** [T-18] 입장 배치 간격 (밀리초). 배치마다 (입장 속도 × 간격)명씩 들여보낸다 */
    public static final long WAITING_ROOM_ADMIT_INTERVAL_MILLIS = 1_000;

    /*
     * [공통] 서버 메모리 조회 캐시 (common.cache.TtlCache). 자주 읽히지만 잠깐 낡아도 되는 조회 전용 값에만 쓴다.
     * 재고·좌석·매수 판정은 캐시를 쓰지 않고 트랜잭션 안에서 DB로 한다 (공통 규칙 8).
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 부하 측정으로 정한 값이며 팀 확인 후 확정.
     */
    /** [T-06] 좌석 현황 조회(폴링)용 회차 정보 캐시 (밀리초). 선점·결제는 캐시를 쓰지 않는다 */
    public static final long SEAT_STATUS_TICKETING_CACHE_MILLIS = 2_000L;
    /** [T-06] 배치도별 좌석 상태 목록 캐시 (밀리초). 화면이 이만큼 늦게 볼 수 있다 (선점 성공 여부는 DB 잠금이 정한다) */
    public static final long SEAT_STATUS_CACHE_MILLIS = 500L;
    /** [T-06][T-18] 회차 단위 캐시에 두는 최대 회차·배치도 수 */
    public static final int TICKETING_CACHE_MAX_ENTRIES = 1_000;
    /** [T-18] 대기실 입장 요청용 방 설정(오픈·종료 시각, 소유자)·추첨 회차 여부 캐시 (밀리초). 시각 비교는 요청마다 한다 */
    public static final long WAITING_ROOM_CONFIG_CACHE_MILLIS = 2_000L;
    /** [C-05] 행사 조회수를 메모리에 모았다가 DB에 더하는 주기 (밀리초). 조회수가 이만큼 늦게 반영된다 */
    public static final long EVENT_VIEW_COUNT_FLUSH_MILLIS = 5_000L;
    /** [C-05] 지역 이름(시·도, 시·군·구) 캐시 시간 (분)과 최대 개수. 거의 바뀌지 않는 기준 데이터 */
    public static final int REGION_NAME_CACHE_MINUTES = 10;
    public static final int REGION_NAME_CACHE_MAX_ENTRIES = 1_000;
    /** [C] 홈 인기 행사 목록 캐시 시간 (초). 모든 방문자에게 같은 목록 */
    public static final int EVENT_POPULAR_CACHE_SECONDS = 30;

    /** [T-18] 입장 속도 (전체 회차 합, 명/초): 최저 · 시작 · 최고. 최저는 예전 고정값(8초에 8명)과 같다 */
    public static final int ADMISSION_RATE_MIN = 1;
    public static final int ADMISSION_RATE_START = 4;
    public static final int ADMISSION_RATE_MAX = 60;
    /** [T-18] 서버가 여유로울 때 조절마다 더하는 속도 (명/초), 과부하일 때 곱하는 비율 */
    public static final int ADMISSION_RATE_STEP = 4;
    public static final double ADMISSION_RATE_DECREASE = 0.5;
    /** [T-18] 속도를 낮춘 뒤 이 시간(밀리초) 동안은 다시 낮추지 않는다. 측정 구간에 남은 같은 느린 응답으로 연달아 깎지 않게 한다 */
    public static final long ADMISSION_DECREASE_COOLDOWN_MILLIS = 5_000;
    /** [T-18] 입장 속도 조절 주기 (밀리초). 조절은 서버 여러 대 중 한 대만 한다 */
    public static final long ADMISSION_CONTROL_INTERVAL_MILLIS = 2_000;
    /** [T-18] 줄 선 사람이 없는 상태가 이 시간(초) 이어지면 입장 속도를 시작값으로 되돌린다 (다음 오픈 몰림 대비) */
    public static final int ADMISSION_IDLE_RESET_SECONDS = 60;

    /** [T-18] 서버 부하 측정: 예매 API 응답 시간을 모으는 구간 (초), p95를 믿을 최소 요청 수 */
    public static final int SERVER_LOAD_WINDOW_SECONDS = 5;
    public static final int SERVER_LOAD_MIN_REQUESTS = 20;
    /** [T-18] 서버가 이 값을 넘으면 과부하: 예매 API p95 (밀리초), DB 커넥션 대기 스레드 수, CPU 사용률. 절반 이상이 과부하일 때 속도를 낮춘다 */
    public static final long SERVER_LOAD_OVERLOAD_P95_MILLIS = 800;
    public static final int SERVER_LOAD_OVERLOAD_DB_WAITING = 5;
    public static final double SERVER_LOAD_OVERLOAD_CPU = 0.90;
    /** [T-18] 모든 서버가 이 값 아래여야 입장 속도를 올린다 (그 사이면 유지) */
    public static final long SERVER_LOAD_HEALTHY_P95_MILLIS = 400;
    public static final double SERVER_LOAD_HEALTHY_CPU = 0.75;
    /** [T-18] 서버별 부하 보고 유효 시간 (초). 꺼진 서버의 옛 보고는 이 시간이 지나면 무시한다 */
    public static final int SERVER_LOAD_REPORT_TTL_SECONDS = 5;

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
    /**
     * [N-05] 알림 SSE 연결 유지 신호(주석 한 줄) 주기 (초). 프록시(nginx proxy_read_timeout 30초)가
     * 조용한 연결을 끊고 브라우저가 다시 붙는 일을 막는다. 프록시 시간 제한보다 짧게 둔다.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int NOTIFICATION_STREAM_HEARTBEAT_SECONDS = 20;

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

    /**
     * [F] 회원 한 명이 펀딩 하나에 동시에 가질 수 있는 결제 대기(PENDING) 후원 수. 계정 몇 개로 버스 좌석을 계속 묶어 두지 못하게.
     * TODO(확인 필요): 기능설계서 9장에 없는 값 (숙소 STAY_MAX_PENDING_PER_MEMBER와 같게 둠). 팀 확인 후 확정.
     */
    public static final int FUNDING_MAX_PENDING_PER_MEMBER = 2;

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
    /**
     * [E-03] 같은 IP가 같은 상품을 이 시간(분) 안에 다시 눌러도 클릭 수는 한 번만 센다 (이동은 매번 한다).
     * TODO(확인 필요): 임의 값, 팀 확인 필요. 기능설계서 9장에 없는 값.
     */
    public static final int PRODUCT_CLICK_DEDUP_MINUTES = 10;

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
    /**
     * [B-04] 회원 한 명이 동시에 가질 수 있는 결제 대기(PENDING) 숙소 예약 수. 한 계정이 재고를 계속 잡아 두지 못하게.
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 팀 확인 후 확정.
     */
    public static final int STAY_MAX_PENDING_PER_MEMBER = 2;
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
