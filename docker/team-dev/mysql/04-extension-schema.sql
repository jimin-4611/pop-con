-- [공통] 팀 개발 DB용: 확장·후속 기능 테이블 (티켓북·결산, 회차·입장권, 리뷰·신고, 검색 기록, 그룹 예매,
--        대기열·추첨, 알림·추천, 펀딩, 판매처, 숙소).
-- team-dev(compose.team-dev.yaml)와 loadtest(compose.loadtest.yaml)가 01~03 다음에 이 파일을 같이 쓴다.
-- 기준 설계서·popcorn_schema.sql이 저장소에 없어서, 사용자 승인 아래 AGENTS.md 9장 테이블 이름에 맞춰 새로 설계했다.
-- TODO(확인 필요): 스키마 담당자 검토 후 기준 스키마와 맞출 것. docs/schema-extension-proposal.md 참고.
-- 공유 원격 DB에는 반영하지 않았다. 로컬 docker 볼륨이 비어 있을 때만 실행된다 (docker-entrypoint-initdb.d).
--
-- 규칙
--  * 회차: 지금 팀 스키마는 행사(event) 1건 = 티켓팅(ticketing) 1건 = 배치도 1개다. 그래서 좌석 기반 기능
--    (대기열·추첨·그룹 예매)은 event_id를 "회차"로 쓴다. event_schedule이 판매 단위가 되면 schedule_id로 옮긴다.
--  * 등급: seat_grade 테이블이 아직 없어서 등급(가격대)은 좌석 가격(layout_seat.price) 값으로 표현한다.
--  * 진행 중 1건 제한은 active_* 생성 컬럼 + UNIQUE로 DB가 보장한다 (03 파일의 ticket_transfer와 같은 방식).
--  * 수량 컬럼(total/sold/held/offered)은 AGENTS.md 4장 ② 조건부 UPDATE로만 바꾼다.
--  * 외래 키는 파일 맨 끝에서 한꺼번에 추가한다. 생성 컬럼의 바탕 컬럼에 걸린 FK는 CASCADE를 쓸 수 없어 RESTRICT다.
--  * CREATE TABLE은 IF NOT EXISTS지만 맨 끝 FK 추가(ALTER)는 다시 실행하면 이름 중복으로 실패한다. 빈 DB에서 한 번만 돌린다.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

-- =====================================================================
-- 1. 회원·티켓북·결산 (H)
-- 비밀번호 재설정은 email_verification.purpose = 'RESET', 탈퇴는 member.status = 'WITHDRAWN'을 그대로 쓴다.
-- =====================================================================

CREATE TABLE IF NOT EXISTS member_preference (
  member_id BIGINT NOT NULL COMMENT '회원 ID',
  pref_type VARCHAR(10) NOT NULL COMMENT 'CATEGORY(행사 카테고리) / GENRE(genre_id) / REGION(시·도 코드)',
  pref_value VARCHAR(30) NOT NULL COMMENT '고른 값. 예: PERFORMANCE, 12, 11',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '선택 시각',
  PRIMARY KEY (member_id, pref_type, pref_value),
  CONSTRAINT chk_member_preference_type CHECK (pref_type IN ('CATEGORY', 'GENRE', 'REGION'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원이 직접 고른 관심사 (가입·설정 화면, 추천 초기값)';

CREATE TABLE IF NOT EXISTS viewing_record (
  record_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '관람 기록 ID',
  member_id BIGINT NOT NULL COMMENT '관람한 회원 ID',
  event_id BIGINT NOT NULL COMMENT '관람한 행사 ID',
  ticket_id BIGINT NULL COMMENT '근거 티켓 ID. 직접 추가한 기록은 NULL',
  source VARCHAR(10) NOT NULL DEFAULT 'TICKET' COMMENT 'TICKET(입장 처리된 티켓에서 생성) / MANUAL(회원이 직접 추가)',
  viewed_at DATETIME NOT NULL COMMENT '관람 시각 (입장 시각 또는 회원이 고른 날짜 0시)',
  rating TINYINT NULL COMMENT '나만 보는 별점 1~5. 없으면 NULL',
  memo VARCHAR(1000) NULL COMMENT '나만 보는 관람 메모',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (record_id),
  UNIQUE KEY uk_viewing_record_ticket (ticket_id),
  KEY idx_viewing_record_member (member_id, viewed_at),
  KEY idx_viewing_record_event (event_id),
  CONSTRAINT chk_viewing_record_source CHECK (source IN ('TICKET', 'MANUAL')),
  CONSTRAINT chk_viewing_record_rating CHECK (rating IS NULL OR rating BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='티켓북: 회원별 관람 기록';

CREATE TABLE IF NOT EXISTS yearly_recap (
  recap_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '결산 ID',
  member_id BIGINT NOT NULL COMMENT '회원 ID',
  recap_year SMALLINT NOT NULL COMMENT '결산 연도. 예: 2026',
  stats JSON NOT NULL COMMENT '집계 결과 (관람 수, 카테고리·장르 비율, 자주 간 장소, 월별 수 등)',
  share_token CHAR(32) NULL COMMENT '공유 링크 토큰. 공유하지 않으면 NULL',
  generated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '집계 시각. 오래되면 다시 집계',
  PRIMARY KEY (recap_id),
  UNIQUE KEY uk_yearly_recap_member_year (member_id, recap_year),
  UNIQUE KEY uk_yearly_recap_share (share_token)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='연간 결산 캐시 (회원·연도당 1건)';

-- =====================================================================
-- 2. 행사: 회차, 입장권, 리뷰, 신고, 검색 (P, C, S)
-- =====================================================================

CREATE TABLE IF NOT EXISTS event_schedule (
  schedule_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '회차 ID',
  event_id BIGINT NOT NULL COMMENT '행사 ID',
  ticketing_id BIGINT NULL COMMENT '이 회차를 파는 지정석 티켓팅 ID. 입장권·정보 행사는 NULL',
  round_no SMALLINT NOT NULL COMMENT '회차 번호. 행사 안에서 1부터',
  starts_at DATETIME NOT NULL COMMENT '회차 시작 시각 (한국 시간)',
  ends_at DATETIME NOT NULL COMMENT '회차 종료 시각 (한국 시간)',
  status VARCHAR(10) NOT NULL DEFAULT 'SCHEDULED' COMMENT 'SCHEDULED(예정) / CANCELLED(회차 취소)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (schedule_id),
  UNIQUE KEY uk_event_schedule_round (event_id, round_no),
  KEY idx_event_schedule_starts (event_id, starts_at),
  KEY idx_event_schedule_ticketing (ticketing_id),
  CONSTRAINT chk_event_schedule_time CHECK (starts_at < ends_at),
  CONSTRAINT chk_event_schedule_status CHECK (status IN ('SCHEDULED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사 회차 (공연 일시)';

CREATE TABLE IF NOT EXISTS entry_ticket_type (
  ticket_type_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '입장권 권종 ID',
  event_id BIGINT NOT NULL COMMENT '행사 ID (sale_type = ENTRY)',
  schedule_id BIGINT NULL COMMENT '회차·입장일 ID. 운영 기간 전체에 쓰는 권종이면 NULL',
  name VARCHAR(50) NOT NULL COMMENT '권종 이름. 예: 일반, 얼리버드, 주말',
  price INT NOT NULL COMMENT '1매 가격. 원 단위 (무료=0)',
  total_qty INT NOT NULL COMMENT '총 판매 수량',
  sold_qty INT NOT NULL DEFAULT 0 COMMENT '결제 완료 수량',
  held_qty INT NOT NULL DEFAULT 0 COMMENT '결제 대기 선점 수량 (entry_hold HOLD 합계)',
  offered_qty INT NOT NULL DEFAULT 0 COMMENT '구매권으로 잡아 둔 수량',
  max_per_member TINYINT NOT NULL DEFAULT 4 COMMENT '1인 최대 구매 매수 (1~4)',
  sale_starts_at DATETIME NULL COMMENT '판매 시작 시각. NULL이면 행사 예매 시작 시각',
  sale_ends_at DATETIME NULL COMMENT '판매 종료 시각. NULL이면 행사 예매 종료 시각',
  sort_order SMALLINT NOT NULL DEFAULT 0 COMMENT '화면 표시 순서',
  status VARCHAR(10) NOT NULL DEFAULT 'ON_SALE' COMMENT 'ON_SALE(판매 중) / STOPPED(판매 중지)',
  version INT NOT NULL DEFAULT 0 COMMENT '권종 정보 동시 수정 방지 버전 (수량 변경에는 쓰지 않는다)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (ticket_type_id),
  KEY idx_entry_ticket_type_event (event_id, sort_order),
  KEY idx_entry_ticket_type_schedule (schedule_id),
  CONSTRAINT chk_entry_ticket_type_qty CHECK (total_qty >= 0 AND sold_qty >= 0 AND held_qty >= 0 AND offered_qty >= 0
      AND sold_qty + held_qty + offered_qty <= total_qty),
  CONSTRAINT chk_entry_ticket_type_price CHECK (price >= 0),
  CONSTRAINT chk_entry_ticket_type_max CHECK (max_per_member BETWEEN 1 AND 4),
  CONSTRAINT chk_entry_ticket_type_status CHECK (status IN ('ON_SALE', 'STOPPED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='입장권 권종과 재고 (ENTRY 행사)';

CREATE TABLE IF NOT EXISTS entry_hold (
  hold_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '입장권 구매 ID. 결제 주문 ID로 쓴다',
  ticket_type_id BIGINT NOT NULL COMMENT '권종 ID',
  member_id BIGINT NOT NULL COMMENT '구매 회원 ID',
  qty TINYINT NOT NULL COMMENT '매수',
  unit_price INT NOT NULL COMMENT '구매 당시 1매 가격. 원 단위. 서버에서 산정',
  status VARCHAR(10) NOT NULL DEFAULT 'HOLD'
      COMMENT 'HOLD(결제 대기, held_qty에 포함) / CONFIRMED(결제 완료, sold_qty로 이동) / RELEASED(포기·결제 실패) / EXPIRED(시간 초과) / CANCELLED(구매 취소)',
  expires_at DATETIME NOT NULL COMMENT '선점 만료 시각',
  confirmed_at DATETIME NULL COMMENT '결제 완료 시각',
  cancelled_at DATETIME NULL COMMENT '반환·취소 시각',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (hold_id),
  KEY idx_entry_hold_type_status (ticket_type_id, status),
  KEY idx_entry_hold_member (member_id, status),
  KEY idx_entry_hold_expiry (status, expires_at),
  CONSTRAINT chk_entry_hold_qty CHECK (qty BETWEEN 1 AND 4),
  CONSTRAINT chk_entry_hold_price CHECK (unit_price >= 0),
  CONSTRAINT chk_entry_hold_status CHECK (status IN ('HOLD', 'CONFIRMED', 'RELEASED', 'EXPIRED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='입장권 선점·구매 (결제 전 held_qty, 결제 후 sold_qty)';

CREATE TABLE IF NOT EXISTS review (
  review_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '리뷰 ID',
  event_id BIGINT NOT NULL COMMENT '행사 ID',
  member_id BIGINT NOT NULL COMMENT '작성 회원 ID',
  ticket_id BIGINT NULL COMMENT '관람 근거 티켓 ID. 관람 인증 리뷰가 아니면 NULL',
  rating TINYINT NOT NULL COMMENT '별점 1~5',
  content VARCHAR(2000) NOT NULL COMMENT '리뷰 내용',
  status VARCHAR(10) NOT NULL DEFAULT 'VISIBLE' COMMENT 'VISIBLE / HIDDEN(관리자 숨김) / DELETED(작성자 삭제)',
  report_count INT NOT NULL DEFAULT 0 COMMENT '받은 신고 수',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '작성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (review_id),
  UNIQUE KEY uk_review_member_event (member_id, event_id),
  KEY idx_review_event (event_id, status, created_at),
  CONSTRAINT chk_review_rating CHECK (rating BETWEEN 1 AND 5),
  CONSTRAINT chk_review_status CHECK (status IN ('VISIBLE', 'HIDDEN', 'DELETED')),
  CONSTRAINT chk_review_report_count CHECK (report_count >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사 리뷰 (회원·행사당 1건)';

CREATE TABLE IF NOT EXISTS report (
  report_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '신고 ID',
  reporter_member_id BIGINT NOT NULL COMMENT '신고한 회원 ID',
  target_type VARCHAR(15) NOT NULL COMMENT 'EVENT / REVIEW / FUNDING / FUNDING_POST / STAY_REVIEW',
  target_id BIGINT NOT NULL COMMENT '신고 대상 ID (target_type 테이블의 기본 키)',
  reason_code VARCHAR(20) NOT NULL COMMENT 'SPAM / ABUSE / FALSE_INFO / COPYRIGHT / ETC',
  detail VARCHAR(500) NULL COMMENT '추가 설명',
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING(처리 대기) / ACCEPTED(조치함) / REJECTED(문제 없음)',
  handled_by BIGINT NULL COMMENT '처리한 관리자 회원 ID',
  handled_at DATETIME NULL COMMENT '처리 시각',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '신고 시각',
  PRIMARY KEY (report_id),
  UNIQUE KEY uk_report_once (reporter_member_id, target_type, target_id),
  KEY idx_report_status (status, created_at),
  KEY idx_report_target (target_type, target_id),
  CONSTRAINT chk_report_target_type CHECK (target_type IN ('EVENT', 'REVIEW', 'FUNDING', 'FUNDING_POST', 'STAY_REVIEW')),
  CONSTRAINT chk_report_status CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='신고 (회원·대상당 1건)';

CREATE TABLE IF NOT EXISTS member_search_history (
  history_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '검색 기록 ID',
  member_id BIGINT NOT NULL COMMENT '검색한 회원 ID',
  keyword VARCHAR(100) NOT NULL COMMENT '검색어 (앞뒤 공백 제거)',
  searched_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '마지막 검색 시각. 같은 검색어면 이 값만 갱신',
  PRIMARY KEY (history_id),
  UNIQUE KEY uk_member_search_keyword (member_id, keyword),
  KEY idx_member_search_recent (member_id, searched_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원 최근 검색어';

CREATE TABLE IF NOT EXISTS search_index_retry (
  retry_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '재시도 ID',
  event_id BIGINT NOT NULL COMMENT '색인할 행사 ID',
  action VARCHAR(10) NOT NULL COMMENT 'UPSERT(색인·갱신) / DELETE(색인 삭제)',
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING(재시도 대기) / DONE / FAILED(한도 초과)',
  attempt_count INT NOT NULL DEFAULT 0 COMMENT '실패 횟수',
  last_error VARCHAR(500) NULL COMMENT '마지막 실패 사유',
  next_retry_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '다음 재시도 시각',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (retry_id),
  KEY idx_search_index_retry_due (status, next_retry_at),
  KEY idx_search_index_retry_event (event_id),
  CONSTRAINT chk_search_index_retry_action CHECK (action IN ('UPSERT', 'DELETE')),
  CONSTRAINT chk_search_index_retry_status CHECK (status IN ('PENDING', 'DONE', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Elasticsearch 색인 실패 재시도 대기열 (DB가 기준)';

-- =====================================================================
-- 3. 티켓팅: 그룹 예매 (T)
-- 선착순 지정석 행사에서만 쓴다 (공통 규칙 6). 정원 4명, 선점·결제 제한 8분.
-- =====================================================================

CREATE TABLE IF NOT EXISTS group_booking (
  group_booking_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '그룹 예매 ID',
  event_id BIGINT NOT NULL COMMENT '행사(회차) ID',
  leader_member_id BIGINT NOT NULL COMMENT '방장 회원 ID',
  invite_code CHAR(12) NOT NULL COMMENT '초대 코드 (추측 불가능한 무작위 값)',
  max_members TINYINT NOT NULL DEFAULT 4 COMMENT '정원 (방장 포함)',
  status VARCHAR(10) NOT NULL DEFAULT 'OPEN'
      COMMENT 'OPEN(모집·좌석 선택 중) / PAYING(결제 중) / COMPLETED(전원 결제) / FAILED(시간 초과·결제 실패, 좌석 반환) / CANCELLED(방장 해산)',
  expires_at DATETIME NOT NULL COMMENT '선점·결제 제한 시각 (생성 + 8분)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  closed_at DATETIME NULL COMMENT '종료 시각 (완료·실패·해산)',
  PRIMARY KEY (group_booking_id),
  UNIQUE KEY uk_group_booking_invite (invite_code),
  KEY idx_group_booking_event (event_id, status),
  KEY idx_group_booking_expiry (status, expires_at),
  CONSTRAINT chk_group_booking_max CHECK (max_members BETWEEN 2 AND 4),
  CONSTRAINT chk_group_booking_status CHECK (status IN ('OPEN', 'PAYING', 'COMPLETED', 'FAILED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='그룹 예매 세션 (T)';

CREATE TABLE IF NOT EXISTS group_booking_member (
  group_booking_id BIGINT NOT NULL COMMENT '그룹 예매 ID',
  member_id BIGINT NOT NULL COMMENT '참여 회원 ID',
  event_id BIGINT NOT NULL COMMENT '행사(회차) ID. 회원당 진행 중 세션 1개 제한용 (group_booking.event_id와 같다)',
  role VARCHAR(10) NOT NULL DEFAULT 'MEMBER' COMMENT 'LEADER(방장) / MEMBER',
  seat_id BIGINT NULL COMMENT '이 회원이 고른 좌석 ID (layout_seat HOLD). 아직 안 골랐으면 NULL',
  status VARCHAR(10) NOT NULL DEFAULT 'JOINED' COMMENT 'JOINED(참여 중) / PAID(결제 완료) / LEFT(나감) / FAILED(세션 실패)',
  reservation_id BIGINT NULL COMMENT '결제 시 만든 예매 ID',
  active_event_id BIGINT GENERATED ALWAYS AS (CASE WHEN status IN ('JOINED', 'PAID') THEN event_id ELSE NULL END) STORED
      COMMENT '진행 중 참여만 행사 ID를 가져 회원·회차당 그룹 예매 세션 1개를 보장 (공통 규칙 5)',
  joined_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '참여 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (group_booking_id, member_id),
  UNIQUE KEY uk_group_member_active_event (member_id, active_event_id),
  UNIQUE KEY uk_group_member_seat (group_booking_id, seat_id),
  KEY idx_group_member_member (member_id, status),
  CONSTRAINT chk_group_member_role CHECK (role IN ('LEADER', 'MEMBER')),
  CONSTRAINT chk_group_member_status CHECK (status IN ('JOINED', 'PAID', 'LEFT', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='그룹 예매 참여자와 고른 좌석 (1인 1석)';

-- =====================================================================
-- 4. 대기열·추첨 (W, L)
-- 대기열(waitlist)은 매진 회차의 취소표를 기다리는 줄이다. 대기실(waitingRoom, T-18)과 다르다.
-- =====================================================================

CREATE TABLE IF NOT EXISTS waitlist (
  waitlist_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '대기 ID. 작을수록 먼저 신청 (배정 순서)',
  event_id BIGINT NOT NULL COMMENT '행사(회차) ID',
  member_id BIGINT NOT NULL COMMENT '대기 회원 ID',
  qty TINYINT NOT NULL COMMENT '원하는 매수 (한도 - 보유 매수 이내)',
  status VARCHAR(10) NOT NULL DEFAULT 'WAITING'
      COMMENT 'WAITING(대기 중) / OFFERED(구매권 받음) / COMPLETED(구매 완료) / CANCELLED(본인 취소·직접 예매로 자동 취소) / EXPIRED(구매권 만료) / CLOSED(판매 종료)',
  active_event_id BIGINT GENERATED ALWAYS AS (CASE WHEN status IN ('WAITING', 'OFFERED') THEN event_id ELSE NULL END) STORED
      COMMENT '진행 중 대기만 행사 ID를 가져 회원·회차당 대기 1건을 보장 (공통 규칙 5)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '신청 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  closed_at DATETIME NULL COMMENT '종료 시각 (완료·취소·만료·마감)',
  PRIMARY KEY (waitlist_id),
  UNIQUE KEY uk_waitlist_member_active_event (member_id, active_event_id),
  KEY idx_waitlist_event_queue (event_id, status, waitlist_id),
  KEY idx_waitlist_member (member_id, created_at),
  CONSTRAINT chk_waitlist_qty CHECK (qty BETWEEN 1 AND 4),
  CONSTRAINT chk_waitlist_status CHECK (status IN ('WAITING', 'OFFERED', 'COMPLETED', 'CANCELLED', 'EXPIRED', 'CLOSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='취소표 대기열 (W)';

CREATE TABLE IF NOT EXISTS waitlist_grade (
  waitlist_id BIGINT NOT NULL COMMENT '대기 ID',
  price INT NOT NULL COMMENT '받을 수 있는 좌석 가격(등급). layout_seat.price 값. 행이 없으면 모든 등급',
  PRIMARY KEY (waitlist_id, price),
  CONSTRAINT chk_waitlist_grade_price CHECK (price >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='대기 신청 등급(가격대) 조건';

CREATE TABLE IF NOT EXISTS waitlist_offer (
  offer_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '구매권 ID',
  waitlist_id BIGINT NOT NULL COMMENT '대기 ID',
  event_id BIGINT NOT NULL COMMENT '행사(회차) ID',
  member_id BIGINT NOT NULL COMMENT '구매권 받은 회원 ID',
  seat_id BIGINT NOT NULL COMMENT '배정한 좌석 ID. 구매권 동안 layout_seat는 이 회원 HOLD(만료 = expires_at)',
  status VARCHAR(10) NOT NULL DEFAULT 'OFFERED'
      COMMENT 'OFFERED(구매 가능) / PURCHASED(결제 완료) / DECLINED(포기) / EXPIRED(30분 초과) / CLOSED(판매 종료로 회수)',
  expires_at DATETIME NOT NULL COMMENT '구매권 만료 시각 (배정 + 30분)',
  issued_hour TINYINT NOT NULL COMMENT '발급 시(0~23). 23~08시 발급분은 만료 제재(W-07) 집계에서 뺀다',
  reservation_id BIGINT NULL COMMENT '구매 시 만든 예매 ID',
  active_seat_id BIGINT GENERATED ALWAYS AS (CASE WHEN status = 'OFFERED' THEN seat_id ELSE NULL END) STORED
      COMMENT '유효한 구매권만 좌석 ID를 가져 좌석당 구매권 1건을 보장',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '배정 시각',
  completed_at DATETIME NULL COMMENT '종료 시각 (구매·포기·만료·회수)',
  PRIMARY KEY (offer_id),
  UNIQUE KEY uk_waitlist_offer_active_seat (active_seat_id),
  KEY idx_waitlist_offer_waitlist (waitlist_id),
  KEY idx_waitlist_offer_member (member_id, status, created_at),
  KEY idx_waitlist_offer_expiry (status, expires_at),
  CONSTRAINT chk_waitlist_offer_status CHECK (status IN ('OFFERED', 'PURCHASED', 'DECLINED', 'EXPIRED', 'CLOSED')),
  CONSTRAINT chk_waitlist_offer_hour CHECK (issued_hour BETWEEN 0 AND 23)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='대기열 구매권 (좌석 1석당 1행)';

CREATE TABLE IF NOT EXISTS lottery (
  lottery_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '추첨 ID',
  event_id BIGINT NOT NULL COMMENT '행사(회차) ID. 추첨 회차는 대기실·그룹 예매를 쓰지 않는다',
  entry_opens_at DATETIME NOT NULL COMMENT '응모 시작 시각',
  entry_closes_at DATETIME NOT NULL COMMENT '응모 마감 시각',
  draw_at DATETIME NOT NULL COMMENT '추첨 예정 시각',
  max_qty TINYINT NOT NULL DEFAULT 2 COMMENT '1인 응모 최대 매수 (1~2)',
  status VARCHAR(10) NOT NULL DEFAULT 'READY'
      COMMENT 'READY(응모 전) / OPEN(응모 중) / CLOSED(응모 마감) / DRAWN(추첨 완료, 결제 대기) / COMPLETED(당첨 결제 마감) / CANCELLED',
  drawn_at DATETIME NULL COMMENT '실제 추첨 시각',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (lottery_id),
  UNIQUE KEY uk_lottery_event (event_id),
  KEY idx_lottery_status (status, draw_at),
  CONSTRAINT chk_lottery_period CHECK (entry_opens_at < entry_closes_at AND entry_closes_at <= draw_at),
  CONSTRAINT chk_lottery_max_qty CHECK (max_qty BETWEEN 1 AND 2),
  CONSTRAINT chk_lottery_status CHECK (status IN ('READY', 'OPEN', 'CLOSED', 'DRAWN', 'COMPLETED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='추첨 판매 설정 (회차당 1건)';

CREATE TABLE IF NOT EXISTS lottery_entry (
  entry_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '응모 ID',
  lottery_id BIGINT NOT NULL COMMENT '추첨 ID',
  member_id BIGINT NOT NULL COMMENT '응모 회원 ID',
  qty TINYINT NOT NULL COMMENT '응모 매수 (1~2, 한도 - 보유 매수 이내)',
  status VARCHAR(10) NOT NULL DEFAULT 'APPLIED'
      COMMENT 'APPLIED(응모) / CANCELLED(응모 취소) / WON(당첨, 결제 대기) / LOST(낙첨) / PAID(당첨 결제 완료) / FORFEITED(결제 기한 초과·포기)',
  active_lottery_id BIGINT GENERATED ALWAYS AS (CASE WHEN status <> 'CANCELLED' THEN lottery_id ELSE NULL END) STORED
      COMMENT '취소하지 않은 응모만 추첨 ID를 가져 회원·회차당 응모 1건을 보장 (공통 규칙 5)',
  pay_deadline_at DATETIME NULL COMMENT '당첨 결제 기한 (발표 + 24시간)',
  result_at DATETIME NULL COMMENT '당첨·낙첨 확정 시각',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '응모 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (entry_id),
  UNIQUE KEY uk_lottery_entry_member_active (member_id, active_lottery_id),
  KEY idx_lottery_entry_lottery (lottery_id, status),
  KEY idx_lottery_entry_deadline (status, pay_deadline_at),
  CONSTRAINT chk_lottery_entry_qty CHECK (qty BETWEEN 1 AND 2),
  CONSTRAINT chk_lottery_entry_status CHECK (status IN ('APPLIED', 'CANCELLED', 'WON', 'LOST', 'PAID', 'FORFEITED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='추첨 응모 (L)';

CREATE TABLE IF NOT EXISTS lottery_entry_grade (
  entry_id BIGINT NOT NULL COMMENT '응모 ID',
  price INT NOT NULL COMMENT '응모한 좌석 가격(등급). layout_seat.price 값',
  priority TINYINT NOT NULL DEFAULT 1 COMMENT '희망 순위. 1이 가장 원하는 등급',
  PRIMARY KEY (entry_id, price),
  UNIQUE KEY uk_lottery_entry_grade_priority (entry_id, priority),
  CONSTRAINT chk_lottery_entry_grade_price CHECK (price >= 0),
  CONSTRAINT chk_lottery_entry_grade_priority CHECK (priority >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='응모 희망 등급(가격대)';

CREATE TABLE IF NOT EXISTS lottery_win_seat (
  win_seat_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '당첨 좌석 ID',
  lottery_id BIGINT NOT NULL COMMENT '추첨 ID',
  entry_id BIGINT NOT NULL COMMENT '당첨 응모 ID',
  seat_id BIGINT NOT NULL COMMENT '배정 좌석 ID. 결제 기한 동안 layout_seat는 당첨자 HOLD',
  status VARCHAR(10) NOT NULL DEFAULT 'OFFERED' COMMENT 'OFFERED(결제 대기) / PAID(결제 완료) / RETURNED(기한 초과·포기로 반환)',
  reservation_id BIGINT NULL COMMENT '결제 시 만든 예매 ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '배정 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (win_seat_id),
  UNIQUE KEY uk_lottery_win_seat (lottery_id, seat_id),
  KEY idx_lottery_win_entry (entry_id),
  CONSTRAINT chk_lottery_win_seat_status CHECK (status IN ('OFFERED', 'PAID', 'RETURNED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='추첨 당첨 좌석 배정';

-- =====================================================================
-- 5. 알림·추천·취향 월드컵 (N, R)
-- =====================================================================

CREATE TABLE IF NOT EXISTS notification (
  notification_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '알림 ID',
  member_id BIGINT NOT NULL COMMENT '받는 회원 ID',
  type VARCHAR(30) NOT NULL COMMENT 'WAITLIST_OFFER / LOTTERY_RESULT / TICKET_TRANSFER / BOOKING_CONFIRMED / GROUP_BOOKING / FUNDING / STAY / SYSTEM',
  title VARCHAR(100) NOT NULL COMMENT '알림 제목',
  body VARCHAR(500) NULL COMMENT '알림 본문',
  link_url VARCHAR(300) NULL COMMENT '누르면 이동할 화면 경로. 예: /my/tickets',
  read_at DATETIME NULL COMMENT '읽은 시각. NULL이면 안 읽음',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각 (원래 일이 커밋된 뒤)',
  PRIMARY KEY (notification_id),
  KEY idx_notification_member (member_id, notification_id),
  KEY idx_notification_unread (member_id, read_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원 알림함 (커밋 후 생성, 공통 규칙 9)';

CREATE TABLE IF NOT EXISTS member_taste (
  member_id BIGINT NOT NULL COMMENT '회원 ID',
  taste_type VARCHAR(10) NOT NULL COMMENT 'CATEGORY / GENRE / TAG / REGION',
  taste_key VARCHAR(50) NOT NULL COMMENT '취향 값. 예: PERFORMANCE, genre_id, 태그 이름, 시·도 코드',
  score DECIMAL(10,3) NOT NULL DEFAULT 0 COMMENT '취향 점수. 찜·예매·관람·월드컵 선택으로 올라간다',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '마지막 계산 시각',
  PRIMARY KEY (member_id, taste_type, taste_key),
  KEY idx_member_taste_score (member_id, taste_type, score),
  CONSTRAINT chk_member_taste_type CHECK (taste_type IN ('CATEGORY', 'GENRE', 'TAG', 'REGION'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='추천용 회원 취향 점수 (행동 기반 계산 결과)';

CREATE TABLE IF NOT EXISTS taste_tournament (
  tournament_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '취향 월드컵 ID',
  member_id BIGINT NOT NULL COMMENT '참여 회원 ID',
  round_size TINYINT NOT NULL COMMENT '시작 강 수 (8 / 16)',
  status VARCHAR(12) NOT NULL DEFAULT 'IN_PROGRESS' COMMENT 'IN_PROGRESS / COMPLETED / ABANDONED',
  winner_event_id BIGINT NULL COMMENT '우승 행사 ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '시작 시각',
  completed_at DATETIME NULL COMMENT '완료 시각',
  PRIMARY KEY (tournament_id),
  KEY idx_taste_tournament_member (member_id, created_at),
  CONSTRAINT chk_taste_tournament_size CHECK (round_size IN (8, 16)),
  CONSTRAINT chk_taste_tournament_status CHECK (status IN ('IN_PROGRESS', 'COMPLETED', 'ABANDONED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='취향 월드컵 한 판';

CREATE TABLE IF NOT EXISTS taste_tournament_pick (
  pick_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '선택 ID',
  tournament_id BIGINT NOT NULL COMMENT '취향 월드컵 ID',
  round_size TINYINT NOT NULL COMMENT '이 경기가 속한 강 (16 / 8 / 4 / 2)',
  match_no TINYINT NOT NULL COMMENT '강 안의 경기 번호. 1부터',
  left_event_id BIGINT NOT NULL COMMENT '왼쪽 후보 행사 ID',
  right_event_id BIGINT NOT NULL COMMENT '오른쪽 후보 행사 ID',
  picked_event_id BIGINT NOT NULL COMMENT '고른 행사 ID (왼쪽 또는 오른쪽)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '선택 시각',
  PRIMARY KEY (pick_id),
  UNIQUE KEY uk_taste_pick_match (tournament_id, round_size, match_no),
  CONSTRAINT chk_taste_pick_side CHECK (picked_event_id = left_event_id OR picked_event_id = right_event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='취향 월드컵 경기별 선택';

-- =====================================================================
-- 6. 확장: 펀딩 (F)
-- =====================================================================

CREATE TABLE IF NOT EXISTS funding_type (
  type_code VARCHAR(20) NOT NULL COMMENT '펀딩 유형 코드. 예: BUS(팬 버스), AD(생일·응원 광고), GOODS(굿즈), ETC',
  name VARCHAR(50) NOT NULL COMMENT '화면 표시 이름',
  description VARCHAR(300) NULL COMMENT '유형 설명',
  sort_order SMALLINT NOT NULL DEFAULT 0 COMMENT '표시 순서',
  active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '새 펀딩 개설 가능 여부',
  PRIMARY KEY (type_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='펀딩 유형 코드표';

CREATE TABLE IF NOT EXISTS funding (
  funding_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '펀딩 ID',
  type_code VARCHAR(20) NOT NULL COMMENT '펀딩 유형 코드',
  creator_member_id BIGINT NOT NULL COMMENT '개설 회원 ID (이메일 인증 필수)',
  event_id BIGINT NULL COMMENT '연결 행사 ID. 없으면 NULL',
  title VARCHAR(100) NOT NULL COMMENT '펀딩 제목',
  summary VARCHAR(300) NULL COMMENT '한 줄 소개',
  description MEDIUMTEXT NULL COMMENT '상세 소개',
  image_url VARCHAR(500) NULL COMMENT '대표 이미지 주소',
  goal_amount INT NOT NULL COMMENT '목표 금액. 원 단위',
  pledged_amount BIGINT NOT NULL DEFAULT 0 COMMENT '모인 금액 (유효한 후원 합계). 조건부 UPDATE로만 바꾼다',
  backer_count INT NOT NULL DEFAULT 0 COMMENT '후원 건수',
  wish_count INT NOT NULL DEFAULT 0 COMMENT '찜 수',
  starts_at DATETIME NOT NULL COMMENT '모집 시작 시각',
  ends_at DATETIME NOT NULL COMMENT '모집 종료 시각',
  status VARCHAR(10) NOT NULL DEFAULT 'DRAFT'
      COMMENT 'DRAFT / PENDING(심사 중) / OPEN(모집 중) / SUCCEEDED(목표 달성 마감) / FAILED(미달 마감) / CANCELLED / REJECTED',
  reject_reason VARCHAR(500) NULL COMMENT '반려 사유',
  version INT NOT NULL DEFAULT 0 COMMENT '펀딩 정보 동시 수정 방지 버전',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (funding_id),
  KEY idx_funding_list (status, ends_at),
  KEY idx_funding_creator (creator_member_id, status),
  KEY idx_funding_event (event_id),
  KEY idx_funding_type (type_code),
  CONSTRAINT chk_funding_period CHECK (starts_at < ends_at),
  CONSTRAINT chk_funding_amount CHECK (goal_amount > 0 AND pledged_amount >= 0 AND backer_count >= 0 AND wish_count >= 0),
  CONSTRAINT chk_funding_status CHECK (status IN ('DRAFT', 'PENDING', 'OPEN', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='팬 펀딩';

CREATE TABLE IF NOT EXISTS funding_reward (
  reward_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '리워드 ID',
  funding_id BIGINT NOT NULL COMMENT '펀딩 ID',
  name VARCHAR(100) NOT NULL COMMENT '리워드 이름',
  description VARCHAR(500) NULL COMMENT '리워드 설명',
  price INT NOT NULL COMMENT '1개 후원 금액. 원 단위',
  total_qty INT NOT NULL COMMENT '총 수량',
  sold_qty INT NOT NULL DEFAULT 0 COMMENT '후원된 수량. 조건부 UPDATE로만 바꾼다',
  max_per_member TINYINT NOT NULL DEFAULT 4 COMMENT '1인 최대 수량',
  sort_order SMALLINT NOT NULL DEFAULT 0 COMMENT '표시 순서',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (reward_id),
  KEY idx_funding_reward_funding (funding_id, sort_order),
  CONSTRAINT chk_funding_reward_qty CHECK (total_qty >= 0 AND sold_qty >= 0 AND sold_qty <= total_qty),
  CONSTRAINT chk_funding_reward_price CHECK (price >= 0),
  CONSTRAINT chk_funding_reward_max CHECK (max_per_member >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='펀딩 리워드와 수량';

CREATE TABLE IF NOT EXISTS funding_bus (
  bus_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '버스 ID',
  funding_id BIGINT NOT NULL COMMENT '펀딩 ID (type_code = BUS)',
  route_name VARCHAR(100) NOT NULL COMMENT '노선 이름. 예: 부산 → 고척 1호차',
  departure_place VARCHAR(200) NOT NULL COMMENT '출발 장소',
  departure_at DATETIME NOT NULL COMMENT '출발 시각',
  return_at DATETIME NULL COMMENT '복귀 출발 시각. 편도면 NULL',
  total_seats INT NOT NULL COMMENT '총 좌석 수',
  sold_seats INT NOT NULL DEFAULT 0 COMMENT '판매 좌석 수. 조건부 UPDATE로만 바꾼다',
  min_passengers INT NOT NULL DEFAULT 1 COMMENT '운행 최소 인원',
  status VARCHAR(10) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN / CONFIRMED(운행 확정) / CANCELLED(인원 미달 등)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (bus_id),
  KEY idx_funding_bus_funding (funding_id),
  CONSTRAINT chk_funding_bus_seats CHECK (total_seats > 0 AND sold_seats >= 0 AND sold_seats <= total_seats
      AND min_passengers >= 1),
  CONSTRAINT chk_funding_bus_status CHECK (status IN ('OPEN', 'CONFIRMED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='팬 버스 펀딩의 차량·좌석';

CREATE TABLE IF NOT EXISTS funding_pledge (
  pledge_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '후원 ID. 결제 주문 ID로 쓴다',
  funding_id BIGINT NOT NULL COMMENT '펀딩 ID',
  reward_id BIGINT NOT NULL COMMENT '리워드 ID',
  member_id BIGINT NOT NULL COMMENT '후원 회원 ID',
  bus_id BIGINT NULL COMMENT '버스 펀딩이면 탑승 버스 ID',
  qty INT NOT NULL COMMENT '리워드 수량 (버스면 좌석 수)',
  amount INT NOT NULL COMMENT '후원 금액. 원 단위. 서버에서 리워드 가격으로 다시 계산',
  status VARCHAR(10) NOT NULL DEFAULT 'PLEDGED'
      COMMENT 'PLEDGED(후원, 결제 완료) / CANCELLED(마감 전 취소, 환불) / REFUNDED(펀딩 실패로 환불)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '후원 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  cancelled_at DATETIME NULL COMMENT '취소·환불 시각',
  PRIMARY KEY (pledge_id),
  KEY idx_funding_pledge_funding (funding_id, status),
  KEY idx_funding_pledge_member (member_id, created_at),
  KEY idx_funding_pledge_reward (reward_id),
  KEY idx_funding_pledge_bus (bus_id),
  CONSTRAINT chk_funding_pledge_qty CHECK (qty >= 1 AND amount >= 0),
  CONSTRAINT chk_funding_pledge_status CHECK (status IN ('PLEDGED', 'CANCELLED', 'REFUNDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='펀딩 후원 내역';

CREATE TABLE IF NOT EXISTS funding_ad (
  ad_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '광고 ID',
  funding_id BIGINT NOT NULL COMMENT '펀딩 ID (type_code = AD)',
  ad_place VARCHAR(200) NOT NULL COMMENT '광고 장소. 예: 2호선 삼성역 스크린도어',
  ad_starts_on DATE NOT NULL COMMENT '게재 시작일',
  ad_ends_on DATE NOT NULL COMMENT '게재 종료일',
  design_url VARCHAR(500) NULL COMMENT '시안 이미지 주소',
  status VARCHAR(10) NOT NULL DEFAULT 'PLANNED' COMMENT 'PLANNED(준비) / RUNNING(게재 중) / DONE(게재 완료) / CANCELLED',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (ad_id),
  UNIQUE KEY uk_funding_ad_funding (funding_id),
  CONSTRAINT chk_funding_ad_period CHECK (ad_starts_on <= ad_ends_on),
  CONSTRAINT chk_funding_ad_status CHECK (status IN ('PLANNED', 'RUNNING', 'DONE', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='응원 광고 펀딩의 게재 정보 (펀딩당 1건)';

CREATE TABLE IF NOT EXISTS funding_post (
  post_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '게시글 ID',
  funding_id BIGINT NOT NULL COMMENT '펀딩 ID',
  author_member_id BIGINT NOT NULL COMMENT '작성 회원 ID',
  post_type VARCHAR(10) NOT NULL COMMENT 'NOTICE(개설자 소식) / COMMENT(응원 댓글)',
  content VARCHAR(2000) NOT NULL COMMENT '내용',
  status VARCHAR(10) NOT NULL DEFAULT 'VISIBLE' COMMENT 'VISIBLE / HIDDEN(관리자 숨김) / DELETED(작성자 삭제)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '작성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (post_id),
  KEY idx_funding_post_funding (funding_id, post_type, created_at),
  KEY idx_funding_post_author (author_member_id),
  CONSTRAINT chk_funding_post_type CHECK (post_type IN ('NOTICE', 'COMMENT')),
  CONSTRAINT chk_funding_post_status CHECK (status IN ('VISIBLE', 'HIDDEN', 'DELETED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='펀딩 소식·응원 댓글';

CREATE TABLE IF NOT EXISTS funding_wish (
  member_id BIGINT NOT NULL COMMENT '찜한 회원 ID',
  funding_id BIGINT NOT NULL COMMENT '찜한 펀딩 ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '찜한 시각',
  PRIMARY KEY (member_id, funding_id),
  KEY idx_funding_wish_funding (funding_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='펀딩 찜 (회원·펀딩당 1건)';

-- =====================================================================
-- 7. 확장: 판매처 (E). 실제 판매는 외부 링크로 보낸다.
-- =====================================================================

CREATE TABLE IF NOT EXISTS seller (
  seller_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '판매처 ID',
  member_id BIGINT NOT NULL COMMENT '판매처 관계자 회원 ID (member_partner_type = SELLER)',
  name VARCHAR(100) NOT NULL COMMENT '판매처 이름',
  description VARCHAR(500) NULL COMMENT '소개',
  logo_url VARCHAR(500) NULL COMMENT '로고 이미지 주소',
  homepage_url VARCHAR(500) NULL COMMENT '판매처 홈페이지 주소',
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / HIDDEN(관리자 숨김)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (seller_id),
  UNIQUE KEY uk_seller_member (member_id),
  CONSTRAINT chk_seller_status CHECK (status IN ('ACTIVE', 'HIDDEN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='굿즈·상품 판매처 (관계자 1명당 1곳)';

CREATE TABLE IF NOT EXISTS product_link (
  link_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '상품 링크 ID',
  seller_id BIGINT NOT NULL COMMENT '판매처 ID',
  title VARCHAR(150) NOT NULL COMMENT '상품 이름',
  image_url VARCHAR(500) NULL COMMENT '상품 이미지 주소',
  price INT NULL COMMENT '표시 가격. 원 단위. 모르면 NULL',
  external_url VARCHAR(500) NOT NULL COMMENT '구매 페이지 주소 (http/https만)',
  status VARCHAR(10) NOT NULL DEFAULT 'VISIBLE' COMMENT 'VISIBLE / HIDDEN(판매처·관리자 숨김)',
  click_count BIGINT NOT NULL DEFAULT 0 COMMENT '누적 클릭 수',
  wish_count INT NOT NULL DEFAULT 0 COMMENT '찜 수',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (link_id),
  KEY idx_product_link_seller (seller_id, status),
  CONSTRAINT chk_product_link_price CHECK (price IS NULL OR price >= 0),
  CONSTRAINT chk_product_link_status CHECK (status IN ('VISIBLE', 'HIDDEN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='판매처 상품 외부 링크';

CREATE TABLE IF NOT EXISTS product_link_event (
  link_id BIGINT NOT NULL COMMENT '상품 링크 ID',
  event_id BIGINT NOT NULL COMMENT '연결 행사 ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '연결 시각',
  PRIMARY KEY (link_id, event_id),
  KEY idx_product_link_event_event (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='상품 링크와 행사 연결 (행사 상세에 상품 표시)';

CREATE TABLE IF NOT EXISTS product_click_daily (
  link_id BIGINT NOT NULL COMMENT '상품 링크 ID',
  stat_date DATE NOT NULL COMMENT '집계 날짜 (한국 시간)',
  click_count INT NOT NULL DEFAULT 0 COMMENT '그날 클릭 수. INSERT ... ON DUPLICATE KEY UPDATE로 올린다',
  PRIMARY KEY (link_id, stat_date),
  KEY idx_product_click_daily_date (stat_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='상품 링크 일별 클릭 수';

CREATE TABLE IF NOT EXISTS product_wish (
  member_id BIGINT NOT NULL COMMENT '찜한 회원 ID',
  link_id BIGINT NOT NULL COMMENT '찜한 상품 링크 ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '찜한 시각',
  PRIMARY KEY (member_id, link_id),
  KEY idx_product_wish_link (link_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='상품 찜 (회원·상품당 1건)';

-- =====================================================================
-- 8. 확장: 숙소 (B)
-- 재고는 room_inventory(객실 유형·날짜당 1행). 여러 날을 잡을 때는 날짜 오름차순으로 차감한다.
-- =====================================================================

CREATE TABLE IF NOT EXISTS stay (
  stay_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '숙소 ID',
  owner_member_id BIGINT NOT NULL COMMENT '숙소 관계자 회원 ID (member_partner_type = STAY)',
  name VARCHAR(100) NOT NULL COMMENT '숙소 이름',
  stay_type VARCHAR(12) NOT NULL COMMENT 'HOTEL / MOTEL / GUESTHOUSE / PENSION / ETC',
  description MEDIUMTEXT NULL COMMENT '숙소 소개',
  address VARCHAR(200) NOT NULL COMMENT '주소',
  sido_code VARCHAR(10) NULL COMMENT '시·도 코드',
  sigungu_code VARCHAR(10) NULL COMMENT '시·군·구 코드',
  lat DECIMAL(10,7) NULL COMMENT '위도 (행사장 주변 숙소 찾기)',
  lng DECIMAL(10,7) NULL COMMENT '경도',
  phone VARCHAR(20) NULL COMMENT '연락처',
  check_in_time TIME NOT NULL DEFAULT '15:00:00' COMMENT '체크인 시각',
  check_out_time TIME NOT NULL DEFAULT '11:00:00' COMMENT '체크아웃 시각',
  status VARCHAR(10) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / PENDING(심사 중) / APPROVED / REJECTED / HIDDEN',
  reject_reason VARCHAR(500) NULL COMMENT '반려·숨김 사유',
  rating_avg DECIMAL(3,2) NULL COMMENT '리뷰 평균 별점 (리뷰 저장 시 다시 계산)',
  review_count INT NOT NULL DEFAULT 0 COMMENT '리뷰 수',
  version INT NOT NULL DEFAULT 0 COMMENT '숙소 정보 동시 수정 방지 버전',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (stay_id),
  KEY idx_stay_owner (owner_member_id, status),
  KEY idx_stay_region (status, sido_code, sigungu_code),
  KEY idx_stay_lat_lng (lat, lng),
  CONSTRAINT chk_stay_type CHECK (stay_type IN ('HOTEL', 'MOTEL', 'GUESTHOUSE', 'PENSION', 'ETC')),
  CONSTRAINT chk_stay_status CHECK (status IN ('DRAFT', 'PENDING', 'APPROVED', 'REJECTED', 'HIDDEN')),
  CONSTRAINT chk_stay_review_count CHECK (review_count >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='숙소';

CREATE TABLE IF NOT EXISTS stay_image (
  image_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '이미지 ID',
  stay_id BIGINT NOT NULL COMMENT '숙소 ID',
  image_url VARCHAR(500) NOT NULL COMMENT '이미지 주소',
  sort_order SMALLINT NOT NULL DEFAULT 0 COMMENT '표시 순서. 0이 대표 이미지',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '등록 시각',
  PRIMARY KEY (image_id),
  KEY idx_stay_image_stay (stay_id, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='숙소 사진';

CREATE TABLE IF NOT EXISTS room_type (
  room_type_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '객실 유형 ID',
  stay_id BIGINT NOT NULL COMMENT '숙소 ID',
  name VARCHAR(100) NOT NULL COMMENT '객실 유형 이름. 예: 스탠다드 더블',
  description VARCHAR(1000) NULL COMMENT '객실 설명',
  capacity TINYINT NOT NULL COMMENT '최대 투숙 인원',
  base_price INT NOT NULL COMMENT '기본 1박 가격. 원 단위 (날짜별 가격이 없을 때)',
  room_count INT NOT NULL COMMENT '보유 객실 수 (재고 생성 기본값)',
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / HIDDEN(판매 중지)',
  sort_order SMALLINT NOT NULL DEFAULT 0 COMMENT '표시 순서',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (room_type_id),
  KEY idx_room_type_stay (stay_id, sort_order),
  CONSTRAINT chk_room_type_capacity CHECK (capacity >= 1),
  CONSTRAINT chk_room_type_price CHECK (base_price >= 0 AND room_count >= 0),
  CONSTRAINT chk_room_type_status CHECK (status IN ('ACTIVE', 'HIDDEN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='숙소 객실 유형';

CREATE TABLE IF NOT EXISTS room_inventory (
  room_type_id BIGINT NOT NULL COMMENT '객실 유형 ID',
  stay_date DATE NOT NULL COMMENT '숙박 날짜 (체크인 기준 1박)',
  total_qty INT NOT NULL COMMENT '그날 판매 객실 수',
  sold_qty INT NOT NULL DEFAULT 0 COMMENT '예약된 객실 수 (결제 대기 포함). 조건부 UPDATE로만 바꾼다',
  price INT NOT NULL COMMENT '그날 1박 가격. 원 단위',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (room_type_id, stay_date),
  KEY idx_room_inventory_date (stay_date),
  CONSTRAINT chk_room_inventory_qty CHECK (total_qty >= 0 AND sold_qty >= 0 AND sold_qty <= total_qty),
  CONSTRAINT chk_room_inventory_price CHECK (price >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='객실 유형·날짜별 재고와 가격';

CREATE TABLE IF NOT EXISTS stay_reservation (
  stay_reservation_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '숙소 예약 ID. 결제 주문 ID로 쓴다',
  stay_id BIGINT NOT NULL COMMENT '숙소 ID',
  member_id BIGINT NOT NULL COMMENT '예약 회원 ID',
  event_id BIGINT NULL COMMENT '함께 보는 행사 ID (행사 상세에서 들어온 예약). 없으면 NULL',
  check_in_date DATE NOT NULL COMMENT '체크인 날짜',
  check_out_date DATE NOT NULL COMMENT '체크아웃 날짜',
  guest_count TINYINT NOT NULL COMMENT '투숙 인원',
  guest_name VARCHAR(50) NOT NULL COMMENT '투숙자 이름',
  guest_phone VARCHAR(20) NOT NULL COMMENT '투숙자 연락처 (숫자만)',
  total_amount INT NOT NULL COMMENT '총액. 원 단위. 서버에서 room_inventory 가격으로 계산',
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING'
      COMMENT 'PENDING(결제 대기, 재고 잡힘) / CONFIRMED / CANCELLED(취소, 재고 반환) / EXPIRED(결제 시간 초과, 재고 반환)',
  expires_at DATETIME NULL COMMENT '결제 제한 시각 (PENDING일 때)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '예약 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  cancelled_at DATETIME NULL COMMENT '취소·만료 시각',
  PRIMARY KEY (stay_reservation_id),
  KEY idx_stay_reservation_member (member_id, created_at),
  KEY idx_stay_reservation_stay (stay_id, check_in_date),
  KEY idx_stay_reservation_expiry (status, expires_at),
  CONSTRAINT chk_stay_reservation_dates CHECK (check_in_date < check_out_date),
  CONSTRAINT chk_stay_reservation_guest CHECK (guest_count >= 1 AND total_amount >= 0),
  CONSTRAINT chk_stay_reservation_status CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='숙소 예약';

CREATE TABLE IF NOT EXISTS stay_reservation_item (
  item_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '숙소 예약 상세 ID',
  stay_reservation_id BIGINT NOT NULL COMMENT '숙소 예약 ID',
  room_type_id BIGINT NOT NULL COMMENT '객실 유형 ID',
  stay_date DATE NOT NULL COMMENT '숙박 날짜 (1박)',
  qty TINYINT NOT NULL COMMENT '객실 수',
  unit_price INT NOT NULL COMMENT '예약 당시 1박 가격. 원 단위',
  PRIMARY KEY (item_id),
  UNIQUE KEY uk_stay_item_night (stay_reservation_id, room_type_id, stay_date),
  KEY idx_stay_item_inventory (room_type_id, stay_date),
  CONSTRAINT chk_stay_item_qty CHECK (qty >= 1 AND unit_price >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='숙소 예약 상세 (객실 유형·날짜별)';

CREATE TABLE IF NOT EXISTS stay_review (
  stay_review_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '숙소 리뷰 ID',
  stay_id BIGINT NOT NULL COMMENT '숙소 ID',
  stay_reservation_id BIGINT NOT NULL COMMENT '근거 예약 ID (체크아웃이 지난 확정 예약만)',
  member_id BIGINT NOT NULL COMMENT '작성 회원 ID',
  rating TINYINT NOT NULL COMMENT '별점 1~5',
  content VARCHAR(2000) NOT NULL COMMENT '리뷰 내용',
  status VARCHAR(10) NOT NULL DEFAULT 'VISIBLE' COMMENT 'VISIBLE / HIDDEN(관리자 숨김) / DELETED(작성자 삭제)',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '작성 시각',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (stay_review_id),
  UNIQUE KEY uk_stay_review_reservation (stay_reservation_id),
  KEY idx_stay_review_stay (stay_id, status, created_at),
  KEY idx_stay_review_member (member_id),
  CONSTRAINT chk_stay_review_rating CHECK (rating BETWEEN 1 AND 5),
  CONSTRAINT chk_stay_review_status CHECK (status IN ('VISIBLE', 'HIDDEN', 'DELETED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='숙소 리뷰 (예약당 1건)';

-- =====================================================================
-- 9. 기존 테이블 변경
-- 이 장은 기존 테이블(01~03)을 바꾸지 않는다. 기존 테이블 변경은 파일 맨 끝 구역(예: "[결제] 주문 유형 추가")에 두고
-- docs/schema-extension-proposal.md에 같이 적는다.
-- =====================================================================

-- =====================================================================
-- 10. 외래 키 (01-schema.sql처럼 테이블을 다 만든 뒤 추가)
-- =====================================================================

ALTER TABLE member_preference
  ADD CONSTRAINT fk_member_preference_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE;

ALTER TABLE viewing_record
  ADD CONSTRAINT fk_viewing_record_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_viewing_record_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_viewing_record_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (ticket_id) ON DELETE SET NULL;

ALTER TABLE yearly_recap
  ADD CONSTRAINT fk_yearly_recap_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE;

ALTER TABLE event_schedule
  ADD CONSTRAINT fk_event_schedule_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_event_schedule_ticketing FOREIGN KEY (ticketing_id) REFERENCES ticketing (ticketing_id) ON DELETE SET NULL;

ALTER TABLE entry_ticket_type
  ADD CONSTRAINT fk_entry_ticket_type_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_entry_ticket_type_schedule FOREIGN KEY (schedule_id) REFERENCES event_schedule (schedule_id) ON DELETE RESTRICT;

ALTER TABLE entry_hold
  ADD CONSTRAINT fk_entry_hold_type FOREIGN KEY (ticket_type_id) REFERENCES entry_ticket_type (ticket_type_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_entry_hold_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT;

ALTER TABLE review
  ADD CONSTRAINT fk_review_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_review_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_review_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (ticket_id) ON DELETE SET NULL;

ALTER TABLE report
  ADD CONSTRAINT fk_report_reporter FOREIGN KEY (reporter_member_id) REFERENCES member (member_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_report_handled_by FOREIGN KEY (handled_by) REFERENCES member (member_id) ON DELETE RESTRICT;

ALTER TABLE member_search_history
  ADD CONSTRAINT fk_member_search_history_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE;

ALTER TABLE search_index_retry
  ADD CONSTRAINT fk_search_index_retry_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE CASCADE;

ALTER TABLE group_booking
  ADD CONSTRAINT fk_group_booking_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_group_booking_leader FOREIGN KEY (leader_member_id) REFERENCES member (member_id) ON DELETE RESTRICT;

ALTER TABLE group_booking_member
  ADD CONSTRAINT fk_group_member_booking FOREIGN KEY (group_booking_id) REFERENCES group_booking (group_booking_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_group_member_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_group_member_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_group_member_seat FOREIGN KEY (seat_id) REFERENCES layout_seat (seat_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_group_member_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT;

ALTER TABLE waitlist
  ADD CONSTRAINT fk_waitlist_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_waitlist_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT;

ALTER TABLE waitlist_grade
  ADD CONSTRAINT fk_waitlist_grade_waitlist FOREIGN KEY (waitlist_id) REFERENCES waitlist (waitlist_id) ON DELETE CASCADE;

ALTER TABLE waitlist_offer
  ADD CONSTRAINT fk_waitlist_offer_waitlist FOREIGN KEY (waitlist_id) REFERENCES waitlist (waitlist_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_waitlist_offer_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_waitlist_offer_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_waitlist_offer_seat FOREIGN KEY (seat_id) REFERENCES layout_seat (seat_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_waitlist_offer_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT;

ALTER TABLE lottery
  ADD CONSTRAINT fk_lottery_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE RESTRICT;

ALTER TABLE lottery_entry
  ADD CONSTRAINT fk_lottery_entry_lottery FOREIGN KEY (lottery_id) REFERENCES lottery (lottery_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_lottery_entry_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT;

ALTER TABLE lottery_entry_grade
  ADD CONSTRAINT fk_lottery_entry_grade_entry FOREIGN KEY (entry_id) REFERENCES lottery_entry (entry_id) ON DELETE CASCADE;

ALTER TABLE lottery_win_seat
  ADD CONSTRAINT fk_lottery_win_seat_lottery FOREIGN KEY (lottery_id) REFERENCES lottery (lottery_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_lottery_win_seat_entry FOREIGN KEY (entry_id) REFERENCES lottery_entry (entry_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_lottery_win_seat_seat FOREIGN KEY (seat_id) REFERENCES layout_seat (seat_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_lottery_win_seat_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT;

ALTER TABLE notification
  ADD CONSTRAINT fk_notification_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE;

ALTER TABLE member_taste
  ADD CONSTRAINT fk_member_taste_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE;

ALTER TABLE taste_tournament
  ADD CONSTRAINT fk_taste_tournament_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_taste_tournament_winner FOREIGN KEY (winner_event_id) REFERENCES event (event_id) ON DELETE SET NULL;

ALTER TABLE taste_tournament_pick
  ADD CONSTRAINT fk_taste_pick_tournament FOREIGN KEY (tournament_id) REFERENCES taste_tournament (tournament_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_taste_pick_left FOREIGN KEY (left_event_id) REFERENCES event (event_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_taste_pick_right FOREIGN KEY (right_event_id) REFERENCES event (event_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_taste_pick_picked FOREIGN KEY (picked_event_id) REFERENCES event (event_id) ON DELETE CASCADE;

ALTER TABLE funding
  ADD CONSTRAINT fk_funding_type FOREIGN KEY (type_code) REFERENCES funding_type (type_code) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_funding_creator FOREIGN KEY (creator_member_id) REFERENCES member (member_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_funding_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE SET NULL;

ALTER TABLE funding_reward
  ADD CONSTRAINT fk_funding_reward_funding FOREIGN KEY (funding_id) REFERENCES funding (funding_id) ON DELETE RESTRICT;

ALTER TABLE funding_bus
  ADD CONSTRAINT fk_funding_bus_funding FOREIGN KEY (funding_id) REFERENCES funding (funding_id) ON DELETE RESTRICT;

ALTER TABLE funding_pledge
  ADD CONSTRAINT fk_funding_pledge_funding FOREIGN KEY (funding_id) REFERENCES funding (funding_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_funding_pledge_reward FOREIGN KEY (reward_id) REFERENCES funding_reward (reward_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_funding_pledge_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_funding_pledge_bus FOREIGN KEY (bus_id) REFERENCES funding_bus (bus_id) ON DELETE RESTRICT;

ALTER TABLE funding_ad
  ADD CONSTRAINT fk_funding_ad_funding FOREIGN KEY (funding_id) REFERENCES funding (funding_id) ON DELETE CASCADE;

ALTER TABLE funding_post
  ADD CONSTRAINT fk_funding_post_funding FOREIGN KEY (funding_id) REFERENCES funding (funding_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_funding_post_author FOREIGN KEY (author_member_id) REFERENCES member (member_id) ON DELETE RESTRICT;

ALTER TABLE funding_wish
  ADD CONSTRAINT fk_funding_wish_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_funding_wish_funding FOREIGN KEY (funding_id) REFERENCES funding (funding_id) ON DELETE CASCADE;

ALTER TABLE seller
  ADD CONSTRAINT fk_seller_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT;

ALTER TABLE product_link
  ADD CONSTRAINT fk_product_link_seller FOREIGN KEY (seller_id) REFERENCES seller (seller_id) ON DELETE RESTRICT;

ALTER TABLE product_link_event
  ADD CONSTRAINT fk_product_link_event_link FOREIGN KEY (link_id) REFERENCES product_link (link_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_product_link_event_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE CASCADE;

ALTER TABLE product_click_daily
  ADD CONSTRAINT fk_product_click_daily_link FOREIGN KEY (link_id) REFERENCES product_link (link_id) ON DELETE CASCADE;

ALTER TABLE product_wish
  ADD CONSTRAINT fk_product_wish_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_product_wish_link FOREIGN KEY (link_id) REFERENCES product_link (link_id) ON DELETE CASCADE;

ALTER TABLE stay
  ADD CONSTRAINT fk_stay_owner FOREIGN KEY (owner_member_id) REFERENCES member (member_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_stay_sido FOREIGN KEY (sido_code) REFERENCES region (region_code) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_stay_sigungu FOREIGN KEY (sigungu_code) REFERENCES region (region_code) ON DELETE RESTRICT;

ALTER TABLE stay_image
  ADD CONSTRAINT fk_stay_image_stay FOREIGN KEY (stay_id) REFERENCES stay (stay_id) ON DELETE CASCADE;

ALTER TABLE room_type
  ADD CONSTRAINT fk_room_type_stay FOREIGN KEY (stay_id) REFERENCES stay (stay_id) ON DELETE RESTRICT;

ALTER TABLE room_inventory
  ADD CONSTRAINT fk_room_inventory_room_type FOREIGN KEY (room_type_id) REFERENCES room_type (room_type_id) ON DELETE RESTRICT;

ALTER TABLE stay_reservation
  ADD CONSTRAINT fk_stay_reservation_stay FOREIGN KEY (stay_id) REFERENCES stay (stay_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_stay_reservation_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_stay_reservation_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE SET NULL;

ALTER TABLE stay_reservation_item
  ADD CONSTRAINT fk_stay_item_reservation FOREIGN KEY (stay_reservation_id) REFERENCES stay_reservation (stay_reservation_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_stay_item_inventory FOREIGN KEY (room_type_id, stay_date) REFERENCES room_inventory (room_type_id, stay_date) ON DELETE RESTRICT;

ALTER TABLE stay_review
  ADD CONSTRAINT fk_stay_review_stay FOREIGN KEY (stay_id) REFERENCES stay (stay_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_stay_review_reservation FOREIGN KEY (stay_reservation_id) REFERENCES stay_reservation (stay_reservation_id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_stay_review_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT;

-- 펀딩 유형 기본값 (코드표). TODO(확인 필요): 설계서의 펀딩 유형 목록과 맞출 것
INSERT IGNORE INTO funding_type (type_code, name, description, sort_order) VALUES
  ('BUS', '팬 버스', '공연장까지 함께 가는 전세 버스', 1),
  ('AD', '응원 광고', '생일·데뷔 기념 지하철·옥외 광고', 2),
  ('GOODS', '굿즈 제작', '팬이 함께 만드는 비공식 굿즈', 3),
  ('ETC', '기타', '그 밖의 팬 프로젝트', 9);

-- =====================================================================
-- [N·R] notify-recommend 영역 추가분 (알림·추천·취향 월드컵)
-- TODO(확인 필요): 기준 스키마에 없는 테이블. 스키마 담당자 검토 후 기준 스키마와 맞출 것.
-- =====================================================================

-- [R-08] 취향 월드컵 대진표. taste_tournament_pick에는 경기 결과만 있어 첫 강의 후보 순서를 따로 둔다.
-- 다음 강 대진은 앞 강의 승자를 경기 번호 순서대로 두 개씩 묶어 만든다 (서버 계산).
CREATE TABLE IF NOT EXISTS taste_tournament_entry (
  tournament_id BIGINT NOT NULL COMMENT '취향 월드컵 ID',
  seed_no TINYINT NOT NULL COMMENT '첫 강 대진 순서. 1부터 (1·2가 1경기, 3·4가 2경기 ...)',
  event_id BIGINT NOT NULL COMMENT '후보 행사 ID',
  PRIMARY KEY (tournament_id, seed_no),
  UNIQUE KEY uk_taste_entry_event (tournament_id, event_id),
  KEY idx_taste_entry_event (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='취향 월드컵 후보 행사 (첫 강 대진 순서)';

ALTER TABLE taste_tournament_entry
  ADD CONSTRAINT fk_taste_entry_tournament FOREIGN KEY (tournament_id) REFERENCES taste_tournament (tournament_id) ON DELETE CASCADE,
  ADD CONSTRAINT fk_taste_entry_event FOREIGN KEY (event_id) REFERENCES event (event_id) ON DELETE CASCADE;

-- =====================================================================
-- [F] 펀딩 추가 (feature/F-funding). 위 6장 펀딩 테이블을 고친다. 이 구역은 펀딩 담당만 고친다.
-- 후원은 "선점(PENDING) → 결제 확정(PLEDGED)" 두 단계다. 선점할 때 리워드 수량·버스 좌석을 조건부 UPDATE로 잡고,
-- 시간 안에 결제하지 않으면 EXPIRED로 바꾸며 수량을 돌려준다 (AGENTS.md 4장 ②).
-- 결제 확정(PLEDGED)은 결제 서버의 결제 결과 메시지로 한다 (파일 맨 끝 "[결제] 주문 유형 추가"의 payment.order_type = FUNDING).
-- =====================================================================

ALTER TABLE funding_pledge DROP CHECK chk_funding_pledge_status;

ALTER TABLE funding_pledge
  MODIFY status VARCHAR(10) NOT NULL DEFAULT 'PENDING'
      COMMENT 'PENDING(선점, 결제 대기) / PLEDGED(후원, 결제 완료) / EXPIRED(결제 시간 초과로 수량 반환) / CANCELLED(마감 전 취소, 환불) / REFUNDED(펀딩 실패·취소로 환불)',
  ADD COLUMN hold_expires_at DATETIME NULL COMMENT '선점(PENDING) 만료 시각. 지나면 EXPIRED로 바꾸고 수량을 돌려준다' AFTER status,
  ADD COLUMN pledged_at DATETIME NULL COMMENT '결제 확정(PLEDGED) 시각' AFTER hold_expires_at,
  ADD KEY idx_funding_pledge_hold (status, hold_expires_at),
  ADD CONSTRAINT chk_funding_pledge_status CHECK (status IN ('PENDING', 'PLEDGED', 'EXPIRED', 'CANCELLED', 'REFUNDED')),
  ADD CONSTRAINT chk_funding_pledge_hold CHECK (status <> 'PENDING' OR hold_expires_at IS NOT NULL);

-- =====================================================================
-- [P-03] 등록한 티켓팅 수정. 기존 seat_layout 테이블에 컬럼 1개를 더한다. 이 구역은 P-03 담당만 고친다.
-- 판매 좌석의 기준은 계속 layout_seat·layout_object다. editor_draft는 편집 화면을 다시 여는 데만 쓰고 서버는 좌석으로 믿지 않는다.
-- TODO(확인 필요): 스키마 담당자 검토 후 기준 스키마(popcorn_schema.sql)에 반영할 것.
-- =====================================================================

ALTER TABLE seat_layout
  ADD COLUMN editor_draft JSON NULL
      COMMENT '[P-03] 좌석 배치 편집기 상태(JSON 객체). 수정 화면 복원용이고 판매 좌석의 기준은 layout_seat·layout_object다. 이 컬럼 전에 만든 배치도는 NULL'
      AFTER version;

-- =====================================================================
-- [공통] 성능 인덱스. 기존 테이블에 인덱스만 더한다 (컬럼·제약은 바꾸지 않는다).
-- TODO(확인 필요): 스키마 담당자 검토 후 기준 스키마(popcorn_schema.sql)에 반영할 것.
--                  이미 만든 로컬 볼륨에는 이 CREATE INDEX를 직접 실행해야 한다.
-- =====================================================================

-- [S] 검색 색인 델타 동기화(SearchEventMapper.findChangedIndexRows)가 30초마다
--     updated_at > ? ORDER BY updated_at, event_id로 읽는다. 인덱스가 없으면 event 전체를 읽고 정렬한다
CREATE INDEX idx_event_updated ON event (updated_at, event_id);

-- =====================================================================
-- [결제] 주문 유형 추가 ([F] 펀딩 후원, [B-04][B-05] 숙소 예약, [P] 입장권). 03 파일의 결제 테이블을 고친다.
-- 펀딩 후원·숙소 예약·입장권도 결제 서버(payment-server)로 PG 테스트 결제를 한다. order_id가 가리키는 행:
-- FUNDING = funding_pledge.pledge_id / STAY = stay_reservation.stay_reservation_id / ENTRY = entry_hold.hold_id.
-- 이 주문들의 환불은 payment_refund.payment_id로 결제를 가리키고 reservation_id·transfer_id는 비운다.
-- 이미 만든 로컬 볼륨에는 이 ALTER를 직접 실행해야 한다.
-- TODO(확인 필요): 스키마 담당자 검토 후 03 파일과 기준 스키마(popcorn_schema.sql)에 반영할 것.
-- =====================================================================

ALTER TABLE payment DROP CHECK chk_payment_order_type;

ALTER TABLE payment
  MODIFY order_type VARCHAR(12) NOT NULL DEFAULT 'RESERVATION'
      COMMENT 'RESERVATION(order_id = 예매 ID) / TRANSFER(양도 ID) / FUNDING(펀딩 후원 ID) / STAY(숙소 예약 ID) / ENTRY(입장권 구매 ID)',
  MODIFY order_id BIGINT NOT NULL COMMENT '주문 ID. order_type이 가리키는 테이블의 ID',
  ADD CONSTRAINT chk_payment_order_type CHECK (order_type IN ('RESERVATION', 'TRANSFER', 'FUNDING', 'STAY', 'ENTRY'));

ALTER TABLE payment_outbox
  MODIFY event_type VARCHAR(30) NOT NULL
      COMMENT 'PAYMENT_RESULT(예매) / TRANSFER_PAYMENT_RESULT(양도) / FUNDING_PAYMENT_RESULT / STAY_PAYMENT_RESULT / ENTRY_PAYMENT_RESULT';

ALTER TABLE payment_refund DROP CHECK chk_refund_reason;

ALTER TABLE payment_refund
  MODIFY reason VARCHAR(16) NOT NULL
      COMMENT 'CANCEL(예매·후원·숙소 예약 취소) / TRANSFER(양도 성사로 양도인 환불) / TRANSFER_VOID(성사 안 된 양도 결제 환불) / FUNDING_FAIL(펀딩 실패·취소, 버스 운행 취소) / ORDER_VOID(승인됐지만 주문을 확정하지 못한 결제)',
  ADD CONSTRAINT chk_refund_reason CHECK (reason IN ('CANCEL', 'TRANSFER', 'TRANSFER_VOID', 'FUNDING_FAIL', 'ORDER_VOID'));

-- =====================================================================
-- [P][T] 회차별 판매. 기존 event·event_schedule 테이블을 고친다. 이 구역은 P/T 티켓팅 담당만 고친다.
-- 회차 1개 = 행사(event) 1건 + 티켓팅 1건 + 배치도 1개다. 1회차가 대표 행사(parent_event_id NULL)이고 목록·검색·추천·찜에
-- 나온다. 2회차부터는 대표 행사를 가리키는 숨은 행사다. 선점·매수 제한·대기열·추첨·그룹 예매·양도·티켓은 지금처럼
-- event_id(= 회차)로 판다. event_schedule.event_id는 항상 대표 행사, ticketing_id는 그 회차의 티켓팅이다.
-- TODO(확인 필요): 기능설계서는 회차별 판매를 schedule_seat(회차별 좌석 상태)로 설계했다. 지금은 사용자 승인 아래
--                  회차마다 숨은 행사를 두는 방식으로 대신했다. 스키마 담당자 검토 후 기준 스키마(popcorn_schema.sql)에 반영할 것.
-- 이미 만든 로컬 볼륨에는 이 ALTER를 직접 실행해야 한다. 예전 단일 공연(회차 행 없음)은 그대로 동작한다 (백필 없음).
-- =====================================================================

ALTER TABLE event
  ADD COLUMN parent_event_id BIGINT NULL
      COMMENT '[P][T] 회차 행사의 대표 행사(1회차) ID. 대표·단일 행사는 NULL. NULL이 아니면 목록·검색·추천·찜에 나오지 않는다'
      AFTER layout_id,
  ADD KEY idx_event_parent (parent_event_id, status),
  ADD CONSTRAINT fk_event_parent FOREIGN KEY (parent_event_id) REFERENCES event (event_id) ON DELETE RESTRICT;

-- 티켓팅 1건은 회차 1개만 판다. UNIQUE가 FK 인덱스를 대신하므로 일반 인덱스는 지운다
ALTER TABLE event_schedule
  ADD UNIQUE KEY uk_event_schedule_ticketing (ticketing_id);

ALTER TABLE event_schedule
  DROP INDEX idx_event_schedule_ticketing;
