-- =====================================================================
-- 팝콘(Pop-Connect) 부분 생성 스크립트: 회원 마무리 (파트 1) + 메일 발송함
-- 대상 기능: M-03, M-08, M-10, N-04, A-02, A-03
-- 기준: 팝콘_DB설계서_v1.1.docx 6-1장, 6-13장, 5-2장 (상세 기능설계서 v1.6 기준)
-- 추가 테이블: partner_request, partner_request_type, member_partner_type,
--              member_suspension, mail_outbox (5개)
-- 선행 조건: member 테이블이 있어야 한다 (popcorn_schema_member_collect.txt)
-- DBMS: MySQL 8.0 / InnoDB / utf8mb4 / utf8mb4_0900_ai_ci / Asia/Seoul
--
-- 사용법 (로컬):
--   mysql -u root -p popcon < sql/schema_member_admin.sql
-- 주의: DROP TABLE IF EXISTS 로 시작하므로 이 5개 테이블의 기존 데이터는 지워진다.
-- 정식 스키마(popcorn_schema.sql) 반영은 스키마 담당자가 한다 (AGENTS.md 0-5).
-- =====================================================================

SET NAMES utf8mb4;
SET time_zone = '+09:00';
SET FOREIGN_KEY_CHECKS = 0;

-- =====================================================================
-- 6-1. 회원 · 권한 · 관리자 (파트 1)
-- =====================================================================

-- partner_request : 관계자 전환 신청
-- 유저가 관계자 권한을 신청한 기록. 대기 중(PENDING) 신청은 회원당 1건.
DROP TABLE IF EXISTS partner_request;
CREATE TABLE partner_request (
  request_id               BIGINT NOT NULL AUTO_INCREMENT COMMENT 'ID',
  member_id                BIGINT NOT NULL COMMENT '신청 회원',
  organization             VARCHAR(100) NOT NULL COMMENT '소속(단체명)',
  contact                  VARCHAR(50) NOT NULL COMMENT '담당자 연락처',
  biz_no                   VARCHAR(12) NULL COMMENT '사업자등록번호 (선택)',
  introduction             VARCHAR(1000) NULL COMMENT '소개',
  status                   VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED',
  reject_reason            VARCHAR(500) NULL COMMENT '반려 사유',
  pending_member_id        BIGINT GENERATED ALWAYS AS (IF(status = 'PENDING', member_id, NULL)) STORED COMMENT '생성 컬럼: status=''PENDING''이면 member_id, 아니면 NULL. 대기 중 중복 신청을 DB가 막는다',
  reviewed_by              BIGINT NULL COMMENT '처리한 관리자',
  reviewed_at              DATETIME NULL COMMENT '처리 시각',
  created_at               DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (request_id),
  UNIQUE KEY uk_partner_request_pending (pending_member_id),
  KEY idx_partner_request_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관계자 전환 신청';

-- partner_request_type : 관계자 신청 유형
-- 한 신청에서 고른 관계자 유형(복수 선택).
DROP TABLE IF EXISTS partner_request_type;
CREATE TABLE partner_request_type (
  request_id               BIGINT NOT NULL COMMENT '신청',
  partner_type             VARCHAR(10) NOT NULL COMMENT 'ORGANIZER(행사 주최) / STAY(숙소) / SELLER(판매처)',
  PRIMARY KEY (request_id, partner_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관계자 신청 유형';

-- member_partner_type : 회원 관계자 유형
-- 승인된 관계자 유형. 승인된 유형의 메뉴만 연다. 한 계정이 여러 유형을 가질 수 있다.
DROP TABLE IF EXISTS member_partner_type;
CREATE TABLE member_partner_type (
  member_id                BIGINT NOT NULL COMMENT '회원',
  partner_type             VARCHAR(10) NOT NULL COMMENT 'ORGANIZER / STAY / SELLER',
  request_id               BIGINT NULL COMMENT '승인 근거가 된 신청',
  approved_at              DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '승인 시각',
  PRIMARY KEY (member_id, partner_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원 관계자 유형';

-- member_suspension : 계정 정지 이력
-- 계정 정지·해제 기록. 사유 필수.
DROP TABLE IF EXISTS member_suspension;
CREATE TABLE member_suspension (
  suspension_id            BIGINT NOT NULL AUTO_INCREMENT COMMENT 'ID',
  member_id                BIGINT NOT NULL COMMENT '대상 회원',
  action                   VARCHAR(10) NOT NULL COMMENT 'SUSPEND / RELEASE',
  reason                   VARCHAR(500) NOT NULL COMMENT '사유',
  admin_id                 BIGINT NOT NULL COMMENT '처리 관리자',
  created_at               DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (suspension_id),
  KEY idx_suspension_member (member_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='계정 정지 이력';

-- =====================================================================
-- 6-13. 알림 · 메일 (파트 4) — M-10 인증 메일에 필요해서 함께 만든다
-- =====================================================================

-- mail_outbox : 메일 발송함
-- 메일 발송 요청과 결과. 실패하면 재시도한다. 발송 후 본문은 비워도 된다.
DROP TABLE IF EXISTS mail_outbox;
CREATE TABLE mail_outbox (
  mail_id                  BIGINT NOT NULL AUTO_INCREMENT COMMENT 'ID',
  member_id                BIGINT NULL COMMENT '받는 회원',
  to_email                 VARCHAR(100) NOT NULL COMMENT '받는 주소',
  mail_type                VARCHAR(30) NOT NULL COMMENT 'SIGNUP_VERIFY / PASSWORD_RESET / FIND_ID / 알림 유형',
  subject                  VARCHAR(200) NOT NULL COMMENT '제목',
  body                     MEDIUMTEXT NULL COMMENT '본문',
  status                   VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SENT / FAILED',
  retry_count              TINYINT NOT NULL DEFAULT 0 COMMENT '재시도 횟수',
  last_error               VARCHAR(500) NULL COMMENT '마지막 오류',
  sent_at                  DATETIME NULL COMMENT '발송 시각',
  created_at               DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
  PRIMARY KEY (mail_id),
  KEY idx_mail_outbox_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='메일 발송함';

-- =====================================================================
-- 외래 키 (설계서 5-2)
-- =====================================================================

ALTER TABLE partner_request ADD CONSTRAINT fk_partner_request_member_id FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT;  -- 1:N
ALTER TABLE partner_request ADD CONSTRAINT fk_partner_request_reviewed_by FOREIGN KEY (reviewed_by) REFERENCES member (member_id) ON DELETE RESTRICT;  -- 1:N 선택
ALTER TABLE partner_request_type ADD CONSTRAINT fk_partner_request_type_request_id FOREIGN KEY (request_id) REFERENCES partner_request (request_id) ON DELETE CASCADE;  -- 1:N
ALTER TABLE member_partner_type ADD CONSTRAINT fk_member_partner_type_member_id FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE;  -- 1:N
ALTER TABLE member_partner_type ADD CONSTRAINT fk_member_partner_type_request_id FOREIGN KEY (request_id) REFERENCES partner_request (request_id) ON DELETE RESTRICT;  -- 1:N 선택
ALTER TABLE member_suspension ADD CONSTRAINT fk_member_suspension_member_id FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE RESTRICT;  -- 1:N
ALTER TABLE member_suspension ADD CONSTRAINT fk_member_suspension_admin_id FOREIGN KEY (admin_id) REFERENCES member (member_id) ON DELETE RESTRICT;  -- 1:N
ALTER TABLE mail_outbox ADD CONSTRAINT fk_mail_outbox_member_id FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE SET NULL;  -- 1:N 선택

SET FOREIGN_KEY_CHECKS = 1;
