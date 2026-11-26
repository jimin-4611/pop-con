-- [T-07][T-08][T-09][T-10][T-16][T-21] 팀 개발 DB용: 결제·티켓·환불·양도 테이블과 공연 시각 컬럼.
-- docker/loadtest/mysql/03-payment.sql + 05-ticketing-after-sale.sql 을 적용한 뒤의 최종 모양과 같다.
-- 두 파일은 compose.loadtest.yaml 이 01-schema.sql 뒤에 따로 실행하므로, 충돌하지 않게 01-schema.sql 대신 이 파일에 둔다.
-- 부하 테스트 쪽 DDL을 바꾸면 이 파일도 같이 맞춘다.
-- TODO(확인 필요): 스키마 담당자 검토 후 기준 스키마(payment / payment_reconcile 등)와 맞출 것. docs/ticketing-schema-proposal.md 참고.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

-- 취소 기한(시작 24시간 전), 양도 기한(시작 3시간 전), 검표 시간(시작 2시간 전 ~ 종료)을 판단할 공연 시각.
-- 현재 팀 스키마는 행사 날짜(start_date)만 있어서, 값이 없으면 행사 시작일 0시 / 종료일 다음날 0시로 본다.
ALTER TABLE ticketing
  ADD COLUMN show_starts_at DATETIME NULL COMMENT '공연 시작 시각 (한국 시간). 없으면 행사 시작일 0시로 본다',
  ADD COLUMN show_ends_at DATETIME NULL COMMENT '공연 종료 시각 (한국 시간). 없으면 행사 종료일 다음날 0시로 본다';

-- 결제는 예매(RESERVATION) 말고 양도 수락(TRANSFER)도 받는다. 주문 ID는 종류별로 유일하다.
CREATE TABLE payment (
  payment_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '결제 ID',
  order_type VARCHAR(12) NOT NULL DEFAULT 'RESERVATION' COMMENT 'RESERVATION(order_id = 예매 ID) / TRANSFER(order_id = 양도 ID)',
  order_id BIGINT NOT NULL COMMENT '주문 ID. 예매 ID(reservation.reservation_id)와 같다',
  member_id BIGINT NOT NULL COMMENT '결제한 회원 ID',
  amount INT NOT NULL COMMENT '결제 금액. 원 단위. 결제 서버가 예매 상세에서 다시 계산',
  status VARCHAR(10) NOT NULL COMMENT 'REQUESTED(PG 요청 전·중) / UNKNOWN(PG 응답 불명) / APPROVED / FAILED',
  pg_tid VARCHAR(64) NULL COMMENT 'PG 거래 ID',
  fail_reason VARCHAR(200) NULL COMMENT '실패 사유',
  requested_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '결제 요청 시각',
  approved_at DATETIME(3) NULL COMMENT 'PG 승인 시각',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정 시각',
  PRIMARY KEY (payment_id),
  UNIQUE KEY uk_payment_order (order_type, order_id),
  KEY idx_payment_status_updated (status, updated_at),
  CONSTRAINT chk_payment_status CHECK (status IN ('REQUESTED', 'UNKNOWN', 'APPROVED', 'FAILED')),
  CONSTRAINT chk_payment_amount CHECK (amount >= 0),
  CONSTRAINT chk_payment_order_type CHECK (order_type IN ('RESERVATION', 'TRANSFER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='PG 테스트 결제 승인 기록 (주문당 1건)';

-- 결제 서버(payment-server)가 쓴다. Spring 본 앱은 쓰지 않는다.
CREATE TABLE payment_outbox (
  outbox_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '아웃박스 ID. 발행 순서',
  order_id BIGINT NOT NULL COMMENT '주문 ID',
  event_type VARCHAR(30) NOT NULL COMMENT 'PAYMENT_RESULT(예매 결제) / TRANSFER_PAYMENT_RESULT(양도 결제)',
  payload JSON NOT NULL COMMENT 'RabbitMQ로 보낼 메시지 본문',
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING(발행 대기) / PUBLISHED(브로커 확인 받음)',
  attempt_count INT NOT NULL DEFAULT 0 COMMENT '발행 실패 횟수',
  last_error VARCHAR(300) NULL COMMENT '마지막 발행 실패 사유',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '생성 시각',
  published_at DATETIME(3) NULL COMMENT '발행 확인 시각',
  PRIMARY KEY (outbox_id),
  UNIQUE KEY uk_outbox_order_type (order_id, event_type),
  KEY idx_outbox_status (status, outbox_id),
  CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='결제 결과 발행 대기 기록 (트랜잭셔널 아웃박스)';

CREATE TABLE ticket (
  ticket_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '티켓 ID. QR에 들어간다',
  reservation_item_id BIGINT NOT NULL COMMENT '이 티켓이 나온 좌석별 예매 상세 ID',
  member_id BIGINT NOT NULL COMMENT '현재 소유 회원 ID',
  event_id BIGINT NOT NULL COMMENT '행사 ID. 다른 행사 티켓 검표 거부용',
  seat_id BIGINT NOT NULL COMMENT '좌석 ID',
  status VARCHAR(12) NOT NULL DEFAULT 'ISSUED'
      COMMENT 'ISSUED(사용 가능) / TRANSFERRING(양도 진행 중, QR 사용 불가) / USED(입장 완료) / VOID(취소·양도로 무효)',
  qr_secret CHAR(64) NOT NULL COMMENT '회전 QR HMAC 비밀키 (16진수). 화면에 내려주지 않는다',
  received_by_transfer TINYINT(1) NOT NULL DEFAULT 0 COMMENT '양도로 받은 티켓이면 1. 다시 양도할 수 없다',
  issued_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '발급 시각',
  used_at DATETIME NULL COMMENT '입장 처리 시각',
  checked_by_member_id BIGINT NULL COMMENT '검표한 관계자 회원 ID',
  voided_at DATETIME NULL COMMENT '무효 처리 시각',
  PRIMARY KEY (ticket_id),
  UNIQUE KEY uk_ticket_item (reservation_item_id),
  KEY idx_ticket_member (member_id, status),
  KEY idx_ticket_event (event_id, status),
  CONSTRAINT fk_ticket_item FOREIGN KEY (reservation_item_id) REFERENCES reservation_item (reservation_item_id),
  CONSTRAINT chk_ticket_status CHECK (status IN ('ISSUED', 'TRANSFERRING', 'USED', 'VOID'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='좌석별 모바일 티켓 (회전 QR)';

CREATE TABLE ticket_transfer (
  transfer_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '양도 ID. 양도 결제의 주문 ID',
  ticket_id BIGINT NOT NULL COMMENT '양도하는 티켓 ID',
  sender_member_id BIGINT NOT NULL COMMENT '양도인 회원 ID',
  recipient_member_id BIGINT NOT NULL COMMENT '받는 회원 ID',
  price INT NOT NULL COMMENT '양도가. 항상 구매가(정가)',
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING'
      COMMENT 'PENDING(수락 대기) / PAYING(수락·결제 중) / COMPLETED / DECLINED(거절) / CANCELLED(철회) / EXPIRED / FAILED(결제 실패)',
  expires_at DATETIME NOT NULL COMMENT '수락·결제 기한. 24시간과 양도 마감(시작 3시간 전) 중 빠른 쪽',
  active_ticket_id BIGINT GENERATED ALWAYS AS (CASE WHEN status IN ('PENDING', 'PAYING') THEN ticket_id ELSE NULL END) STORED
      COMMENT '진행 중 양도만 티켓 ID를 가져 티켓당 진행 중 양도 1건을 보장',
  new_reservation_id BIGINT NULL COMMENT '성사 시 받는 사람에게 만든 예매 ID',
  new_ticket_id BIGINT NULL COMMENT '성사 시 새로 발급한 티켓 ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '양도 등록 시각',
  accepted_at DATETIME NULL COMMENT '받는 사람이 수락(결제 시작)한 시각',
  completed_at DATETIME NULL COMMENT '종료 시각 (성사·거절·철회·만료·실패)',
  PRIMARY KEY (transfer_id),
  UNIQUE KEY uk_transfer_active_ticket (active_ticket_id),
  KEY idx_transfer_recipient (recipient_member_id, status),
  KEY idx_transfer_sender (sender_member_id, status),
  KEY idx_transfer_status_expires (status, expires_at),
  CONSTRAINT fk_transfer_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (ticket_id),
  CONSTRAINT chk_transfer_status CHECK (status IN ('PENDING', 'PAYING', 'COMPLETED', 'DECLINED', 'CANCELLED', 'EXPIRED', 'FAILED')),
  CONSTRAINT chk_transfer_price CHECK (price >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='정가 지정 양도 (T-21)';

CREATE TABLE payment_refund (
  refund_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '환불 ID. PG 부분 취소의 멱등 키',
  payment_id BIGINT NOT NULL COMMENT '환불할 결제 ID',
  reason VARCHAR(16) NOT NULL COMMENT 'CANCEL(예매 취소) / TRANSFER(양도 성사로 양도인 환불) / TRANSFER_VOID(성사 안 된 양도 결제 환불)',
  amount INT NOT NULL COMMENT '돌려줄 금액. 원 단위 (수수료를 뺀 값)',
  fee INT NOT NULL DEFAULT 0 COMMENT '취소 수수료. 원 단위',
  status VARCHAR(10) NOT NULL DEFAULT 'REQUESTED' COMMENT 'REQUESTED(처리 대기·재시도) / DONE(PG 취소 완료)',
  attempt_count INT NOT NULL DEFAULT 0 COMMENT 'PG 취소 실패 횟수',
  last_error VARCHAR(300) NULL COMMENT '마지막 실패 사유',
  pg_cancel_tid VARCHAR(64) NULL COMMENT 'PG 취소 거래 ID',
  reservation_id BIGINT NULL COMMENT '취소한 예매 ID (CANCEL)',
  transfer_id BIGINT NULL COMMENT '관련 양도 ID (TRANSFER, TRANSFER_VOID)',
  requested_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '환불 요청 시각',
  completed_at DATETIME(3) NULL COMMENT 'PG 취소 완료 시각',
  PRIMARY KEY (refund_id),
  KEY idx_refund_status (status, refund_id),
  KEY idx_refund_payment (payment_id),
  KEY idx_refund_reservation (reservation_id),
  CONSTRAINT fk_refund_payment FOREIGN KEY (payment_id) REFERENCES payment (payment_id),
  CONSTRAINT chk_refund_status CHECK (status IN ('REQUESTED', 'DONE')),
  CONSTRAINT chk_refund_reason CHECK (reason IN ('CANCEL', 'TRANSFER', 'TRANSFER_VOID')),
  CONSTRAINT chk_refund_amount CHECK (amount >= 0 AND fee >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='환불 요청과 처리 결과. 결제 서버가 건별로 처리·재시도 (T-10, T-21, T-22)';

-- 이 파일 전에 확정된 예매(02-demo.sql 등)에도 티켓을 만든다
INSERT INTO ticket (reservation_item_id, member_id, event_id, seat_id, status, qr_secret)
SELECT ri.reservation_item_id, r.member_id, ri.event_id, ri.seat_id, 'ISSUED', SHA2(CONCAT(UUID(), RAND()), 256)
  FROM reservation_item ri
  JOIN reservation r ON r.reservation_id = ri.reservation_id
 WHERE ri.status = 'CONFIRMED'
   AND NOT EXISTS (SELECT 1 FROM ticket t WHERE t.reservation_item_id = ri.reservation_item_id);
