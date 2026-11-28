-- Team development database only. Existing local schema, exported without data.

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `category_mapping` (
  `mapping_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `source_id` bigint NOT NULL COMMENT '출처',
  `source_value` varchar(100) NOT NULL COMMENT '출처의 분류값',
  `category` varchar(20) NOT NULL COMMENT '팝콘 카테고리',
  `genre_id` int DEFAULT NULL COMMENT '팝콘 장르',
  PRIMARY KEY (`mapping_id`),
  UNIQUE KEY `uk_category_mapping` (`source_id`,`source_value`),
  KEY `fk_category_mapping_genre_id` (`genre_id`),
  CONSTRAINT `fk_category_mapping_genre_id` FOREIGN KEY (`genre_id`) REFERENCES `genre` (`genre_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_category_mapping_source_id` FOREIGN KEY (`source_id`) REFERENCES `collect_source` (`source_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='출처 분류 매핑';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `collect_log` (
  `log_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `source_id` bigint NOT NULL COMMENT '출처',
  `trigger_type` varchar(10) NOT NULL COMMENT 'SCHEDULED / MANUAL',
  `started_at` datetime NOT NULL COMMENT '시작',
  `ended_at` datetime DEFAULT NULL COMMENT '종료',
  `status` varchar(10) NOT NULL DEFAULT 'RUNNING' COMMENT 'RUNNING / SUCCESS / FAILED',
  `collected_count` int NOT NULL DEFAULT '0' COMMENT '수집',
  `new_count` int NOT NULL DEFAULT '0' COMMENT '신규',
  `updated_count` int NOT NULL DEFAULT '0' COMMENT '갱신',
  `merged_count` int NOT NULL DEFAULT '0' COMMENT '병합',
  `failed_count` int NOT NULL DEFAULT '0' COMMENT '실패',
  `error_message` text COMMENT '오류 메시지',
  PRIMARY KEY (`log_id`),
  KEY `idx_collect_log_source` (`source_id`,`started_at`),
  CONSTRAINT `fk_collect_log_source_id` FOREIGN KEY (`source_id`) REFERENCES `collect_source` (`source_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='수집 이력';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `collect_source` (
  `source_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `code` varchar(30) NOT NULL COMMENT '출처 코드 (EventCollector.sourceCode())',
  `name` varchar(100) NOT NULL COMMENT '이름',
  `source_type` varchar(10) NOT NULL COMMENT 'API / CRAWL',
  `target` varchar(10) NOT NULL DEFAULT 'EVENT' COMMENT 'EVENT / STAY (B-01 숙소 수집)',
  `target_categories` varchar(200) DEFAULT NULL COMMENT '대상 카테고리 (쉼표 구분)',
  `cron_expr` varchar(50) NOT NULL COMMENT '실행 주기',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '사용 여부',
  `running` tinyint(1) NOT NULL DEFAULT '0' COMMENT '실행 중 플래그 (동시 실행 방지)',
  `running_since` datetime DEFAULT NULL COMMENT '실행 시작 시각 (멈춘 플래그 정리용)',
  `last_run_at` datetime DEFAULT NULL COMMENT '마지막 실행 시각',
  `last_collected_count` int DEFAULT NULL COMMENT '직전 수집 건수 (급감 감지)',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (`source_id`),
  UNIQUE KEY `uk_collect_source_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='수집 출처';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `email_verification` (
  `verification_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `member_id` bigint NOT NULL COMMENT '회원',
  `token` char(64) NOT NULL COMMENT '추측 불가능한 토큰 (SecureRandom 32바이트 hex)',
  `purpose` varchar(10) NOT NULL COMMENT 'SIGNUP / RESET',
  `expires_at` datetime NOT NULL COMMENT '만료 시각 (발급 + 30분)',
  `used_at` datetime DEFAULT NULL COMMENT '사용 시각. 사용 후 재사용 불가',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (`verification_id`),
  UNIQUE KEY `uk_email_verification_token` (`token`),
  KEY `idx_email_verification_member` (`member_id`,`purpose`),
  CONSTRAINT `fk_email_verification_member_id` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='이메일 인증 토큰';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `event` (
  `event_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `title` varchar(200) NOT NULL COMMENT '제목',
  `normalized_title` varchar(200) NOT NULL COMMENT '공백·특수문자를 뺀 제목 (중복 판별 D-05)',
  `category` varchar(20) NOT NULL COMMENT 'PERFORMANCE / MOVIE / EXHIBITION / POPUP / COLLAB_CAFE / FESTIVAL',
  `genre_id` int DEFAULT NULL COMMENT '세부 장르',
  `sale_type` varchar(10) NOT NULL COMMENT 'SEAT / ENTRY / INFO',
  `source` varchar(10) NOT NULL COMMENT 'INTERNAL / API / CRAWL (최초 출처)',
  `status` varchar(10) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / PENDING / APPROVED / ENDED / REJECTED / HIDDEN / SUSPENDED',
  `description` mediumtext COMMENT '소개 (크롤링 행사는 저장하지 않음)',
  `poster_url` varchar(500) DEFAULT NULL COMMENT '포스터 주소',
  `poster_source` varchar(10) NOT NULL DEFAULT 'NONE' COMMENT 'UPLOAD / API_URL / NONE',
  `age_rating` varchar(20) DEFAULT NULL COMMENT '관람 등급',
  `running_minutes` smallint DEFAULT NULL COMMENT '소요 시간(분)',
  `start_date` date NOT NULL COMMENT '운영 시작일',
  `end_date` date NOT NULL COMMENT '운영 종료일',
  `min_price` int DEFAULT NULL COMMENT '최저가 (무료=0)',
  `max_price` int DEFAULT NULL COMMENT '최고가',
  `price_text` varchar(200) DEFAULT NULL COMMENT '가격 파싱 실패 시 원문',
  `venue_id` bigint DEFAULT NULL COMMENT '장소',
  `owner_member_id` bigint DEFAULT NULL COMMENT '등록 관계자 (수집 행사는 NULL)',
  `layout_id` bigint DEFAULT NULL COMMENT '사용 배치도 (SEAT만)',
  `grade_layout_version` int DEFAULT NULL COMMENT '등급을 마지막으로 저장한 시점의 배치도 version',
  `max_per_member` tinyint NOT NULL DEFAULT '4' COMMENT '회차당 1인 최대 매수 (1~4)',
  `organizer_name` varchar(100) DEFAULT NULL COMMENT '주최·출연 표시 (검색 대상)',
  `source_url` varchar(500) DEFAULT NULL COMMENT '정보 출처 원문 링크',
  `locked_fields` json DEFAULT NULL COMMENT '관리자가 고친 항목 이름 배열. 수집 갱신이 덮어쓰지 않음',
  `view_count` bigint NOT NULL DEFAULT '0' COMMENT '누적 조회 수',
  `wish_count` int NOT NULL DEFAULT '0' COMMENT '찜 수',
  `reject_reason` varchar(500) DEFAULT NULL COMMENT '반려·숨김 사유',
  `approved_at` datetime DEFAULT NULL COMMENT '승인 시각 (발견 슬롯 R-05의 신규 판단)',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  `starts_at` datetime DEFAULT NULL COMMENT '단일 행사 개최 시작 시각',
  `ends_at` datetime DEFAULT NULL COMMENT '단일 행사 개최 종료 시각',
  `booking_opens_at` datetime DEFAULT NULL COMMENT '예매 접수 시작 시각',
  `booking_closes_at` datetime DEFAULT NULL COMMENT '예매 접수 종료 시각',
  PRIMARY KEY (`event_id`),
  UNIQUE KEY `uk_event_single_layout` (`layout_id`),
  UNIQUE KEY `uk_event_layout_pair` (`event_id`,`layout_id`),
  KEY `idx_event_list` (`status`,`category`,`end_date`),
  KEY `idx_event_period` (`status`,`start_date`,`end_date`),
  KEY `idx_event_owner` (`owner_member_id`,`status`),
  KEY `idx_event_dedup` (`normalized_title`,`venue_id`,`start_date`),
  KEY `idx_event_venue` (`venue_id`),
  KEY `fk_event_genre_id` (`genre_id`),
  CONSTRAINT `fk_event_genre_id` FOREIGN KEY (`genre_id`) REFERENCES `genre` (`genre_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_event_owner_member_id` FOREIGN KEY (`owner_member_id`) REFERENCES `member` (`member_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_event_single_layout` FOREIGN KEY (`layout_id`) REFERENCES `seat_layout` (`layout_id`),
  CONSTRAINT `fk_event_venue_id` FOREIGN KEY (`venue_id`) REFERENCES `venue` (`venue_id`) ON DELETE RESTRICT,
  CONSTRAINT `chk_event_booking_time` CHECK ((((`booking_opens_at` is null) and (`booking_closes_at` is null)) or ((`booking_opens_at` is not null) and (`booking_closes_at` is not null) and (`booking_opens_at` < `booking_closes_at`)))),
  CONSTRAINT `chk_event_max_per_member` CHECK ((`max_per_member` between 1 and 4)),
  CONSTRAINT `chk_event_period` CHECK ((`start_date` <= `end_date`)),
  CONSTRAINT `chk_event_single_time` CHECK ((((`starts_at` is null) and (`ends_at` is null)) or ((`starts_at` is not null) and (`ends_at` is not null) and (`starts_at` < `ends_at`))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `event_link` (
  `link_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `event_id` bigint NOT NULL COMMENT '행사',
  `provider` varchar(50) NOT NULL COMMENT '예매처 이름',
  `url` varchar(1000) NOT NULL COMMENT '링크',
  `source_id` bigint DEFAULT NULL COMMENT '이 링크를 가져온 수집 출처 (수동 등록은 NULL)',
  `sort_order` tinyint NOT NULL DEFAULT '0' COMMENT '표시 순서',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (`link_id`),
  KEY `idx_event_link_event` (`event_id`),
  KEY `fk_event_link_source_id` (`source_id`),
  CONSTRAINT `fk_event_link_event_id` FOREIGN KEY (`event_id`) REFERENCES `event` (`event_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_event_link_source_id` FOREIGN KEY (`source_id`) REFERENCES `collect_source` (`source_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='예매처 링크';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `event_operating_hour` (
  `operating_hour_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `event_id` bigint NOT NULL COMMENT '행사',
  `day_of_week` tinyint NOT NULL COMMENT '1~7',
  `open_time` time NOT NULL COMMENT '개장',
  `close_time` time NOT NULL COMMENT '폐장 (자정을 넘기면 다음 날 시각)',
  PRIMARY KEY (`operating_hour_id`),
  KEY `idx_operating_hour_event` (`event_id`,`day_of_week`),
  CONSTRAINT `fk_event_operating_hour_event_id` FOREIGN KEY (`event_id`) REFERENCES `event` (`event_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사 운영 시간';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `event_source_map` (
  `source_map_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `event_id` bigint NOT NULL COMMENT '행사',
  `source_id` bigint NOT NULL COMMENT '수집 출처',
  `external_id` varchar(100) NOT NULL COMMENT '출처 측 행사 ID',
  `missing_count` tinyint NOT NULL DEFAULT '0' COMMENT '연속 미수집 횟수. 3이면 검수 목록으로 (D-09)',
  `last_seen_at` datetime NOT NULL COMMENT '마지막으로 수집된 시각',
  `merge_type` varchar(10) NOT NULL DEFAULT 'ORIGIN' COMMENT 'ORIGIN(최초) / AUTO(자동 병합) / MANUAL(관리자 병합)',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (`source_map_id`),
  UNIQUE KEY `uk_event_source_external` (`source_id`,`external_id`),
  KEY `idx_event_source_map_event` (`event_id`),
  CONSTRAINT `fk_event_source_map_event_id` FOREIGN KEY (`event_id`) REFERENCES `event` (`event_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_event_source_map_source_id` FOREIGN KEY (`source_id`) REFERENCES `collect_source` (`source_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사 출처 연결';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `event_tag` (
  `event_id` bigint NOT NULL COMMENT '행사',
  `tag` varchar(30) NOT NULL COMMENT '태그',
  PRIMARY KEY (`event_id`,`tag`),
  KEY `idx_event_tag_tag` (`tag`),
  CONSTRAINT `fk_event_tag_event_id` FOREIGN KEY (`event_id`) REFERENCES `event` (`event_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사 태그';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `genre` (
  `genre_id` int NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `category` varchar(20) NOT NULL COMMENT 'PERFORMANCE / MOVIE / EXHIBITION / POPUP / COLLAB_CAFE / FESTIVAL',
  `name` varchar(30) NOT NULL COMMENT '장르 이름',
  `sort_order` smallint NOT NULL DEFAULT '0' COMMENT '표시 순서',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '사용 여부',
  PRIMARY KEY (`genre_id`),
  UNIQUE KEY `uk_genre_category_name` (`category`,`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='세부 장르';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `layout_object` (
  `object_id` bigint NOT NULL AUTO_INCREMENT COMMENT '시설·배치 객체 ID',
  `layout_id` bigint NOT NULL COMMENT '소속 배치도 ID',
  `object_type` varchar(30) NOT NULL COMMENT '시설 종류. 예: WALL / ENTRANCE / EXIT / BOOTH / PATH',
  `name` varchar(100) NOT NULL COMMENT '시설 표시 이름',
  `grid_column` smallint NOT NULL COMMENT '객체 왼쪽 위의 열 위치. 1부터 시작',
  `grid_row` smallint NOT NULL COMMENT '객체 왼쪽 위의 행 위치. 1부터 시작',
  `width_cells` smallint NOT NULL DEFAULT '1' COMMENT '객체가 차지하는 가로 칸 수',
  `height_cells` smallint NOT NULL DEFAULT '1' COMMENT '객체가 차지하는 세로 칸 수',
  `rotation_degrees` smallint NOT NULL DEFAULT '0' COMMENT '회전 방향. 0~359도',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (`object_id`),
  KEY `idx_object_layout` (`layout_id`),
  CONSTRAINT `fk_object_layout` FOREIGN KEY (`layout_id`) REFERENCES `seat_layout` (`layout_id`),
  CONSTRAINT `chk_object_position` CHECK (((`grid_column` >= 1) and (`grid_row` >= 1))),
  CONSTRAINT `chk_object_rotation` CHECK ((`rotation_degrees` between 0 and 359)),
  CONSTRAINT `chk_object_size` CHECK (((`width_cells` > 0) and (`height_cells` > 0)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='벽·출입구·부스·동선 등 예매 대상 이외의 배치 객체';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `layout_seat` (
  `seat_id` bigint NOT NULL AUTO_INCREMENT COMMENT '좌석 ID. 좌표를 수정해도 유지',
  `layout_id` bigint NOT NULL COMMENT '소속 배치도 ID',
  `name` varchar(50) NOT NULL COMMENT '좌석 이름. 예: A1',
  `grid_column` smallint NOT NULL COMMENT '왼쪽부터 센 열 위치. 1부터 시작',
  `grid_row` smallint NOT NULL COMMENT '위쪽부터 센 행 위치. 1부터 시작',
  `price` int NOT NULL DEFAULT '0' COMMENT '현재 좌석 가격. 원 단위',
  `status` varchar(10) NOT NULL DEFAULT 'AVAILABLE' COMMENT 'AVAILABLE / HOLD / BOOKED',
  `hold_member_id` bigint DEFAULT NULL COMMENT '결제 전 선점 중인 회원 ID',
  `hold_expires_at` datetime DEFAULT NULL COMMENT '선점 만료 시각',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (`seat_id`),
  UNIQUE KEY `uk_layout_seat_name` (`layout_id`,`name`),
  UNIQUE KEY `uk_layout_seat_position` (`layout_id`,`grid_column`,`grid_row`),
  UNIQUE KEY `uk_layout_seat_pair` (`layout_id`,`seat_id`),
  KEY `idx_layout_seat_status` (`layout_id`,`status`),
  KEY `idx_seat_hold_expiry` (`status`,`hold_expires_at`),
  KEY `idx_seat_hold_member` (`hold_member_id`),
  CONSTRAINT `fk_seat_hold_member` FOREIGN KEY (`hold_member_id`) REFERENCES `member` (`member_id`),
  CONSTRAINT `fk_seat_layout` FOREIGN KEY (`layout_id`) REFERENCES `seat_layout` (`layout_id`),
  CONSTRAINT `chk_seat_hold` CHECK ((((`status` = _utf8mb4'HOLD') and (`hold_member_id` is not null) and (`hold_expires_at` is not null)) or ((`status` <> _utf8mb4'HOLD') and (`hold_member_id` is null) and (`hold_expires_at` is null)))),
  CONSTRAINT `chk_seat_position` CHECK (((`grid_column` >= 1) and (`grid_row` >= 1))),
  CONSTRAINT `chk_seat_price` CHECK ((`price` >= 0)),
  CONSTRAINT `chk_seat_status` CHECK ((`status` in (_utf8mb4'AVAILABLE',_utf8mb4'HOLD',_utf8mb4'BOOKED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사 전용 좌석의 위치·가격·선점 상태';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mail_outbox` (
  `mail_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `member_id` bigint DEFAULT NULL COMMENT '받는 회원',
  `to_email` varchar(100) NOT NULL COMMENT '받는 주소',
  `mail_type` varchar(30) NOT NULL COMMENT 'SIGNUP_VERIFY / PASSWORD_RESET / FIND_ID / 알림 유형',
  `subject` varchar(200) NOT NULL COMMENT '제목',
  `body` mediumtext COMMENT '본문',
  `status` varchar(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SENT / FAILED',
  `retry_count` tinyint NOT NULL DEFAULT '0' COMMENT '재시도 횟수',
  `last_error` varchar(500) DEFAULT NULL COMMENT '마지막 오류',
  `sent_at` datetime DEFAULT NULL COMMENT '발송 시각',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (`mail_id`),
  KEY `idx_mail_outbox_status` (`status`,`created_at`),
  KEY `fk_mail_outbox_member_id` (`member_id`),
  CONSTRAINT `fk_mail_outbox_member_id` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='메일 발송함';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `member` (
  `member_id` bigint NOT NULL AUTO_INCREMENT COMMENT '회원 ID (AUTO_INCREMENT)',
  `login_id` varchar(20) DEFAULT NULL COMMENT '아이디. 영문·숫자 4~20자. 탈퇴 시 NULL',
  `password` varchar(100) DEFAULT NULL COMMENT 'BCrypt 해시. 소셜 전용 계정·탈퇴 시 NULL',
  `name` varchar(50) DEFAULT NULL COMMENT '이름. 탈퇴 시 NULL',
  `nickname` varchar(30) NOT NULL COMMENT '닉네임 (결산 공유·리뷰 표시용)',
  `email` varchar(100) DEFAULT NULL COMMENT '이메일. 탈퇴 시 NULL',
  `email_verified` tinyint(1) NOT NULL DEFAULT '0' COMMENT '이메일 인증 여부. 0이면 예매·응모·펀딩 개설 불가',
  `phone` varchar(20) DEFAULT NULL COMMENT '휴대폰 번호(숫자만). 본인인증 없이 형식만 검사. 탈퇴 시 NULL',
  `birth_date` date DEFAULT NULL COMMENT '생년월일. 탈퇴 시 NULL',
  `gender` varchar(1) DEFAULT NULL COMMENT 'M / F. 탈퇴 시 NULL',
  `terms_agreed_at` datetime DEFAULT NULL COMMENT '필수 약관(만14세·이용약관·개인정보·본인확인) 동의 시각',
  `marketing_agreed` tinyint(1) NOT NULL DEFAULT '0' COMMENT '마케팅(알림톡/SMS) 수신 동의 (선택)',
  `role` varchar(20) NOT NULL DEFAULT 'ROLE_USER' COMMENT 'ROLE_USER / ROLE_PARTNER / ROLE_ADMIN',
  `status` varchar(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / SUSPENDED(제한 모드) / WITHDRAWN',
  `fail_count` tinyint NOT NULL DEFAULT '0' COMMENT '연속 로그인 실패 횟수',
  `locked_until` datetime DEFAULT NULL COMMENT '로그인 잠금 해제 시각 (5회 실패 시 +10분)',
  `waitlist_banned_until` datetime DEFAULT NULL COMMENT '대기 신청 제한 종료 시각 (W-07)',
  `last_login_at` datetime DEFAULT NULL COMMENT '마지막 로그인 시각',
  `withdrawn_at` datetime DEFAULT NULL COMMENT '탈퇴 시각',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (`member_id`),
  UNIQUE KEY `uk_member_login_id` (`login_id`),
  UNIQUE KEY `uk_member_email` (`email`),
  KEY `idx_member_status` (`status`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `member_partner_type` (
  `member_id` bigint NOT NULL COMMENT '회원',
  `partner_type` varchar(10) NOT NULL COMMENT 'ORGANIZER / STAY / SELLER',
  `request_id` bigint DEFAULT NULL COMMENT '승인 근거가 된 신청',
  `approved_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '승인 시각',
  PRIMARY KEY (`member_id`,`partner_type`),
  KEY `fk_member_partner_type_request_id` (`request_id`),
  CONSTRAINT `fk_member_partner_type_member_id` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_member_partner_type_request_id` FOREIGN KEY (`request_id`) REFERENCES `partner_request` (`request_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원 관계자 유형';
/*!40101 SET character_set_client = @saved_cs_client */;
-- [M-09] 소셜 로그인 연결. TODO(확인 필요): popcorn_schema.sql 기준 정의와 컬럼 대조
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `member_social` (
  `social_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `member_id` bigint NOT NULL COMMENT '연결된 회원',
  `provider` varchar(10) NOT NULL COMMENT 'KAKAO / NAVER / GOOGLE',
  `provider_user_id` varchar(100) NOT NULL COMMENT '소셜 서비스가 준 사용자 고유 ID',
  `provider_email` varchar(100) DEFAULT NULL COMMENT '소셜 계정 이메일 (제공 동의 시에만)',
  `connected_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '연결 시각',
  `last_login_at` datetime DEFAULT NULL COMMENT '이 소셜 계정으로 마지막 로그인한 시각',
  PRIMARY KEY (`social_id`),
  UNIQUE KEY `uk_member_social_provider_user` (`provider`,`provider_user_id`),
  UNIQUE KEY `uk_member_social_member_provider` (`member_id`,`provider`),
  CONSTRAINT `fk_member_social_member_id` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원 소셜 로그인 연결 (회원·서비스당 1건)';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `member_suspension` (
  `suspension_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `member_id` bigint NOT NULL COMMENT '대상 회원',
  `action` varchar(10) NOT NULL COMMENT 'SUSPEND / RELEASE',
  `reason` varchar(500) NOT NULL COMMENT '사유',
  `admin_id` bigint NOT NULL COMMENT '처리 관리자',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (`suspension_id`),
  KEY `idx_suspension_member` (`member_id`,`created_at`),
  KEY `fk_member_suspension_admin_id` (`admin_id`),
  CONSTRAINT `fk_member_suspension_admin_id` FOREIGN KEY (`admin_id`) REFERENCES `member` (`member_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_member_suspension_member_id` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='계정 정지 이력';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `merge_candidate` (
  `candidate_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `event_id` bigint NOT NULL COMMENT '새로 들어온 행사',
  `target_event_id` bigint NOT NULL COMMENT '같다고 의심되는 기존 행사',
  `similarity` decimal(4,3) NOT NULL COMMENT '제목 유사도 0~1',
  `status` varchar(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / MERGED / REJECTED / UNMERGED',
  `reviewed_by` bigint DEFAULT NULL COMMENT '처리 관리자',
  `reviewed_at` datetime DEFAULT NULL COMMENT '처리 시각',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (`candidate_id`),
  UNIQUE KEY `uk_merge_candidate_pair` (`event_id`,`target_event_id`),
  KEY `idx_merge_candidate_status` (`status`,`created_at`),
  KEY `fk_merge_candidate_target_event_id` (`target_event_id`),
  KEY `fk_merge_candidate_reviewed_by` (`reviewed_by`),
  CONSTRAINT `fk_merge_candidate_event_id` FOREIGN KEY (`event_id`) REFERENCES `event` (`event_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_merge_candidate_reviewed_by` FOREIGN KEY (`reviewed_by`) REFERENCES `member` (`member_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_merge_candidate_target_event_id` FOREIGN KEY (`target_event_id`) REFERENCES `event` (`event_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='병합 후보';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `partner_request` (
  `request_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `member_id` bigint NOT NULL COMMENT '신청 회원',
  `organization` varchar(100) NOT NULL COMMENT '소속(단체명)',
  `contact` varchar(50) NOT NULL COMMENT '담당자 연락처',
  `manager_name` varchar(50) DEFAULT NULL COMMENT '담당자명',
  `contact_email` varchar(100) DEFAULT NULL COMMENT '답변 받을 이메일 (회원 이메일과 별개)',
  `planned_event_name` varchar(100) DEFAULT NULL COMMENT '팝업(행사) 이름',
  `expected_daily_visitors` int DEFAULT NULL COMMENT '일일 예상 방문자 수',
  `privacy_agreed_at` datetime DEFAULT NULL COMMENT '신청 정보 개인정보처리방침 동의 시각',
  `biz_no` varchar(12) DEFAULT NULL COMMENT '사업자등록번호 (선택)',
  `introduction` varchar(1000) DEFAULT NULL COMMENT '소개',
  `status` varchar(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED',
  `reject_reason` varchar(500) DEFAULT NULL COMMENT '반려 사유',
  `pending_member_id` bigint GENERATED ALWAYS AS (if((`status` = _utf8mb4'PENDING'),`member_id`,NULL)) STORED COMMENT '생성 컬럼: status=''PENDING''이면 member_id, 아니면 NULL. 대기 중 중복 신청을 DB가 막는다',
  `reviewed_by` bigint DEFAULT NULL COMMENT '처리한 관리자',
  `reviewed_at` datetime DEFAULT NULL COMMENT '처리 시각',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (`request_id`),
  UNIQUE KEY `uk_partner_request_pending` (`pending_member_id`),
  KEY `idx_partner_request_status` (`status`,`created_at`),
  KEY `fk_partner_request_member_id` (`member_id`),
  KEY `fk_partner_request_reviewed_by` (`reviewed_by`),
  CONSTRAINT `fk_partner_request_member_id` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_partner_request_reviewed_by` FOREIGN KEY (`reviewed_by`) REFERENCES `member` (`member_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관계자 전환 신청';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `partner_request_type` (
  `request_id` bigint NOT NULL COMMENT '신청',
  `partner_type` varchar(10) NOT NULL COMMENT 'ORGANIZER(행사 주최) / STAY(숙소) / SELLER(판매처)',
  PRIMARY KEY (`request_id`,`partner_type`),
  CONSTRAINT `fk_partner_request_type_request_id` FOREIGN KEY (`request_id`) REFERENCES `partner_request` (`request_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관계자 신청 유형';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `raw_event` (
  `raw_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `source_id` bigint NOT NULL COMMENT '출처',
  `log_id` bigint DEFAULT NULL COMMENT '수집 실행',
  `external_id` varchar(100) NOT NULL COMMENT '외부 ID',
  `payload` json NOT NULL COMMENT '원본 데이터 (사실 정보만)',
  `payload_hash` char(64) NOT NULL COMMENT '원본 해시. 직전과 같으면 처리 생략',
  `collected_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '수집 시각',
  `processed` tinyint(1) NOT NULL DEFAULT '0' COMMENT '처리 여부',
  `process_result` varchar(10) DEFAULT NULL COMMENT 'NEW / UPDATED / MERGED / CANDIDATE / SKIPPED / FAILED',
  `event_id` bigint DEFAULT NULL COMMENT '반영된 행사',
  `error_message` varchar(1000) DEFAULT NULL COMMENT '처리 실패 사유',
  PRIMARY KEY (`raw_id`),
  KEY `idx_raw_event_unprocessed` (`processed`,`collected_at`),
  KEY `idx_raw_event_external` (`source_id`,`external_id`),
  KEY `fk_raw_event_log_id` (`log_id`),
  KEY `fk_raw_event_event_id` (`event_id`),
  CONSTRAINT `fk_raw_event_event_id` FOREIGN KEY (`event_id`) REFERENCES `event` (`event_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_raw_event_log_id` FOREIGN KEY (`log_id`) REFERENCES `collect_log` (`log_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_raw_event_source_id` FOREIGN KEY (`source_id`) REFERENCES `collect_source` (`source_id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='수집 원본';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `region` (
  `region_code` varchar(10) NOT NULL COMMENT '지역 코드 (시·도 2자리, 시·군·구 5자리)',
  `parent_code` varchar(10) DEFAULT NULL COMMENT '상위 시·도 코드. 시·도는 NULL',
  `name` varchar(30) NOT NULL COMMENT '지역 이름',
  `level` tinyint NOT NULL COMMENT '1=시·도, 2=시·군·구',
  `aliases` varchar(200) DEFAULT NULL COMMENT '별칭 (자연어 검색 S-05용, 쉼표 구분)',
  PRIMARY KEY (`region_code`),
  KEY `idx_region_parent` (`parent_code`),
  CONSTRAINT `fk_region_parent_code` FOREIGN KEY (`parent_code`) REFERENCES `region` (`region_code`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='지역 코드';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `reservation` (
  `reservation_id` bigint NOT NULL AUTO_INCREMENT COMMENT '예매 ID',
  `member_id` bigint NOT NULL COMMENT '예매한 회원 ID',
  `event_id` bigint NOT NULL COMMENT '예매 대상 단일 행사 ID',
  `status` varchar(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / CONFIRMED / CANCELLED / EXPIRED',
  `total_amount` int NOT NULL COMMENT '예매 총액. 원 단위. 서버에서 산정',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '예매 생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '예매 수정 시각',
  PRIMARY KEY (`reservation_id`),
  UNIQUE KEY `uk_reservation_event_pair` (`reservation_id`,`event_id`),
  KEY `idx_reservation_member` (`member_id`,`created_at`),
  KEY `idx_reservation_event` (`event_id`,`status`),
  CONSTRAINT `fk_reservation_event` FOREIGN KEY (`event_id`) REFERENCES `event` (`event_id`),
  CONSTRAINT `fk_reservation_member` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`),
  CONSTRAINT `chk_reservation_amount` CHECK ((`total_amount` >= 0)),
  CONSTRAINT `chk_reservation_status` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'CONFIRMED',_utf8mb4'CANCELLED',_utf8mb4'EXPIRED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원별 단일 티켓팅 예매 내역';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `reservation_item` (
  `reservation_item_id` bigint NOT NULL AUTO_INCREMENT COMMENT '좌석별 예매 상세 ID',
  `reservation_id` bigint NOT NULL COMMENT '예매 ID',
  `event_id` bigint NOT NULL COMMENT '예매와 좌석의 행사 일치 검증용 행사 ID',
  `layout_id` bigint NOT NULL COMMENT '행사와 좌석의 배치도 일치 검증용 배치도 ID',
  `seat_id` bigint NOT NULL COMMENT '선택한 좌석 ID',
  `unit_price` int NOT NULL COMMENT '구매 당시 좌석 가격. 원 단위',
  `status` varchar(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / CONFIRMED / CANCELLED / EXPIRED',
  `active_seat_id` bigint GENERATED ALWAYS AS ((case when (`status` in (_utf8mb4'PENDING',_utf8mb4'CONFIRMED')) then `seat_id` else NULL end)) STORED COMMENT '진행 중·확정 예매에만 좌석 ID를 유지하여 중복 예매 방지',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '상세 생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '상세 수정 시각',
  PRIMARY KEY (`reservation_item_id`),
  UNIQUE KEY `uk_reservation_seat` (`reservation_id`,`seat_id`),
  UNIQUE KEY `uk_active_reserved_seat` (`active_seat_id`),
  KEY `idx_item_event_layout` (`event_id`,`layout_id`),
  KEY `idx_item_layout_seat` (`layout_id`,`seat_id`),
  KEY `fk_item_reservation_event` (`reservation_id`,`event_id`),
  CONSTRAINT `fk_item_event_layout` FOREIGN KEY (`event_id`, `layout_id`) REFERENCES `event` (`event_id`, `layout_id`),
  CONSTRAINT `fk_item_layout_seat` FOREIGN KEY (`layout_id`, `seat_id`) REFERENCES `layout_seat` (`layout_id`, `seat_id`),
  CONSTRAINT `fk_item_reservation_event` FOREIGN KEY (`reservation_id`, `event_id`) REFERENCES `reservation` (`reservation_id`, `event_id`),
  CONSTRAINT `chk_item_price` CHECK ((`unit_price` >= 0)),
  CONSTRAINT `chk_item_status` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'CONFIRMED',_utf8mb4'CANCELLED',_utf8mb4'EXPIRED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='좌석별 예매와 구매 당시 가격. 취소·만료 이력 유지';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `seat_layout` (
  `layout_id` bigint NOT NULL AUTO_INCREMENT COMMENT '배치도 ID',
  `owner_member_id` bigint NOT NULL COMMENT '배치도를 만든 회원 ID',
  `name` varchar(100) NOT NULL COMMENT '배치도 이름',
  `grid_columns` smallint NOT NULL COMMENT '전체 가로 칸 수',
  `grid_rows` smallint NOT NULL COMMENT '전체 세로 칸 수',
  `version` int NOT NULL DEFAULT '0' COMMENT '배치도 동시 수정 방지 버전',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (`layout_id`),
  KEY `idx_layout_owner` (`owner_member_id`),
  CONSTRAINT `fk_layout_owner` FOREIGN KEY (`owner_member_id`) REFERENCES `member` (`member_id`),
  CONSTRAINT `chk_layout_dimensions` CHECK (((`grid_columns` > 0) and (`grid_rows` > 0))),
  CONSTRAINT `chk_layout_version` CHECK ((`version` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='단일 티켓팅의 격자 배치도';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ticketing` (
  `ticketing_id` bigint NOT NULL AUTO_INCREMENT COMMENT '티켓팅 ID',
  `event_id` bigint NOT NULL COMMENT '행사 ID',
  `seat_layout_id` bigint NOT NULL COMMENT '예매할 지정석 배치도 ID',
  `booking_opens_at` datetime NOT NULL COMMENT '티켓팅 오픈 시각 (한국 시간)',
  `booking_closes_at` datetime NOT NULL COMMENT '티켓팅 마감 시각 (한국 시간)',
  `max_per_member` tinyint NOT NULL COMMENT '1인 최대 예매 매수 (1~4)',
  PRIMARY KEY (`ticketing_id`),
  UNIQUE KEY `uk_ticketing_event` (`event_id`),
  KEY `idx_ticketing_event_layout` (`event_id`,`seat_layout_id`),
  CONSTRAINT `fk_ticketing_event_layout` FOREIGN KEY (`event_id`, `seat_layout_id`) REFERENCES `event` (`event_id`, `layout_id`) ON DELETE RESTRICT,
  CONSTRAINT `chk_ticketing_booking_period` CHECK ((`booking_opens_at` < `booking_closes_at`)),
  CONSTRAINT `chk_ticketing_max_per_member` CHECK ((`max_per_member` between 1 and 4))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사별 단일 지정석 티켓팅';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `venue` (
  `venue_id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `name` varchar(100) NOT NULL COMMENT '장소 이름',
  `address` varchar(200) NOT NULL COMMENT '주소',
  `sido_code` varchar(10) DEFAULT NULL COMMENT '시·도 코드',
  `sigungu_code` varchar(10) DEFAULT NULL COMMENT '시·군·구 코드',
  `lat` decimal(10,7) DEFAULT NULL COMMENT '위도',
  `lng` decimal(10,7) DEFAULT NULL COMMENT '경도',
  `created_by` bigint DEFAULT NULL COMMENT '등록한 회원 (수집 장소는 NULL)',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
  PRIMARY KEY (`venue_id`),
  KEY `idx_venue_region` (`sido_code`,`sigungu_code`),
  KEY `idx_venue_name` (`name`),
  KEY `idx_venue_lat_lng` (`lat`,`lng`),
  KEY `fk_venue_sigungu_code` (`sigungu_code`),
  KEY `fk_venue_created_by` (`created_by`),
  CONSTRAINT `fk_venue_created_by` FOREIGN KEY (`created_by`) REFERENCES `member` (`member_id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_venue_sido_code` FOREIGN KEY (`sido_code`) REFERENCES `region` (`region_code`) ON DELETE RESTRICT,
  CONSTRAINT `fk_venue_sigungu_code` FOREIGN KEY (`sigungu_code`) REFERENCES `region` (`region_code`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='장소';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `wishlist`
-- [C-07] 행사 찜. 기준 DDL이 없어 event/WishlistMapper.xml 기준으로 만들었다.
-- TODO(확인 필요): 스키마 담당자가 기준 스키마의 wishlist 정의와 맞출 것.
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `wishlist` (
  `member_id` bigint NOT NULL COMMENT '찜한 회원 ID',
  `event_id` bigint NOT NULL COMMENT '찜한 행사 ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '찜한 시각 (목록 정렬 기준)',
  PRIMARY KEY (`member_id`,`event_id`),
  KEY `idx_wishlist_member_created` (`member_id`,`created_at`),
  KEY `idx_wishlist_event` (`event_id`),
  CONSTRAINT `fk_wishlist_member_id` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wishlist_event_id` FOREIGN KEY (`event_id`) REFERENCES `event` (`event_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사 찜 (회원·행사당 1건)';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

