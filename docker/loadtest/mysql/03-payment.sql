-- [T-07][T-08] 부하 테스트 환경 전용 결제·아웃박스 테이블.
-- 팀 기준 스키마(popcorn_schema.sql)에는 아직 없다. 스키마 담당자 검토 전까지 compose.loadtest.yaml의
-- 빈 MySQL 볼륨을 처음 만들 때만 실행된다. 팀 공용 docker/team-dev 스키마에는 넣지 않는다.
-- TODO(확인 필요): 기준 스키마의 payment / payment_reconcile 테이블과 컬럼을 맞출지 스키마 담당자와 결정.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

CREATE TABLE payment (
  payment_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '결제 ID',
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
  UNIQUE KEY uk_payment_order (order_id),
  KEY idx_payment_status_updated (status, updated_at),
  CONSTRAINT fk_payment_reservation FOREIGN KEY (order_id) REFERENCES reservation (reservation_id),
  CONSTRAINT chk_payment_status CHECK (status IN ('REQUESTED', 'UNKNOWN', 'APPROVED', 'FAILED')),
  CONSTRAINT chk_payment_amount CHECK (amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='PG 테스트 결제 승인 기록 (주문당 1건)';

CREATE TABLE payment_outbox (
  outbox_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '아웃박스 ID. 발행 순서',
  order_id BIGINT NOT NULL COMMENT '주문 ID',
  event_type VARCHAR(30) NOT NULL COMMENT '메시지 종류. PAYMENT_RESULT',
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
