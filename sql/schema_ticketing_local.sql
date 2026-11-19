-- [T-01][T-06][T-08] 로컬 학습용 단일 티켓팅 스키마
-- 대상 DB: popcon_local. 행사당 배치도 하나, 티켓팅/공연 한 번을 전제로 한다.
-- 기존 event/member/venue를 재사용한다. 팀 공통 popcorn_schema.sql과 별도로 검토할 초안이다.
-- 빈 격자는 저장하지 않는다. 좌표 시작은 왼쪽 위 (1, 1)이다.
-- 좌석/시설이 배치도 범위 안에 있는지, 시설끼리 겹치는지는 이후 Service에서 검증한다.
-- 선점은 좌석 ID 오름차순 SELECT ... FOR UPDATE 후 같은 트랜잭션에서 갱신한다.
-- 좌석 이동은 ID를 유지하고, 배치도 수정은 version 조건부 UPDATE로 제어한다.

USE popcon_local;
SET NAMES utf8mb4;
SET time_zone = '+09:00';

DROP PROCEDURE IF EXISTS apply_local_single_ticketing_schema;
DELIMITER $$
CREATE PROCEDURE apply_local_single_ticketing_schema()
BEGIN
  IF DATABASE() <> 'popcon_local' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'This migration requires popcon_local.';
  END IF;

  CREATE TABLE IF NOT EXISTS seat_layout (
    layout_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '배치도 ID',
    owner_member_id BIGINT NOT NULL COMMENT '배치도를 만든 회원 ID',
    name VARCHAR(100) NOT NULL COMMENT '배치도 이름',
    grid_columns SMALLINT NOT NULL COMMENT '전체 가로 칸 수',
    grid_rows SMALLINT NOT NULL COMMENT '전체 세로 칸 수',
    version INT NOT NULL DEFAULT 0 COMMENT '배치도 동시 수정 방지 버전',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
    PRIMARY KEY (layout_id),
    KEY idx_layout_owner (owner_member_id),
    CONSTRAINT fk_layout_owner FOREIGN KEY (owner_member_id) REFERENCES member (member_id),
    CONSTRAINT chk_layout_dimensions CHECK (grid_columns > 0 AND grid_rows > 0),
    CONSTRAINT chk_layout_version CHECK (version >= 0)
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='단일 티켓팅의 격자 배치도';

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND COLUMN_NAME = 'starts_at') THEN
    ALTER TABLE event ADD COLUMN starts_at DATETIME NULL COMMENT '단일 행사 개최 시작 시각';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND COLUMN_NAME = 'ends_at') THEN
    ALTER TABLE event ADD COLUMN ends_at DATETIME NULL COMMENT '단일 행사 개최 종료 시각';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND COLUMN_NAME = 'booking_opens_at') THEN
    ALTER TABLE event ADD COLUMN booking_opens_at DATETIME NULL COMMENT '예매 접수 시작 시각';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND COLUMN_NAME = 'booking_closes_at') THEN
    ALTER TABLE event ADD COLUMN booking_closes_at DATETIME NULL COMMENT '예매 접수 종료 시각';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND INDEX_NAME = 'uk_event_single_layout') THEN
    ALTER TABLE event ADD UNIQUE KEY uk_event_single_layout (layout_id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND INDEX_NAME = 'uk_event_layout_pair') THEN
    ALTER TABLE event ADD UNIQUE KEY uk_event_layout_pair (event_id, layout_id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
      WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND CONSTRAINT_NAME = 'fk_event_single_layout') THEN
    ALTER TABLE event ADD CONSTRAINT fk_event_single_layout
      FOREIGN KEY (layout_id) REFERENCES seat_layout (layout_id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
      WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND CONSTRAINT_NAME = 'chk_event_single_time') THEN
    ALTER TABLE event ADD CONSTRAINT chk_event_single_time CHECK (
      (starts_at IS NULL AND ends_at IS NULL)
      OR (starts_at IS NOT NULL AND ends_at IS NOT NULL AND starts_at < ends_at)
    );
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
      WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'event' AND CONSTRAINT_NAME = 'chk_event_booking_time') THEN
    ALTER TABLE event ADD CONSTRAINT chk_event_booking_time CHECK (
      (booking_opens_at IS NULL AND booking_closes_at IS NULL)
      OR (booking_opens_at IS NOT NULL AND booking_closes_at IS NOT NULL AND booking_opens_at < booking_closes_at)
    );
  END IF;

  CREATE TABLE IF NOT EXISTS layout_seat (
    seat_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '좌석 ID. 좌표를 수정해도 유지',
    layout_id BIGINT NOT NULL COMMENT '소속 배치도 ID',
    name VARCHAR(50) NOT NULL COMMENT '좌석 이름. 예: A1',
    grid_column SMALLINT NOT NULL COMMENT '왼쪽부터 센 열 위치. 1부터 시작',
    grid_row SMALLINT NOT NULL COMMENT '위쪽부터 센 행 위치. 1부터 시작',
    price INT NOT NULL DEFAULT 0 COMMENT '현재 좌석 가격. 원 단위',
    status VARCHAR(10) NOT NULL DEFAULT 'AVAILABLE' COMMENT 'AVAILABLE / HOLD / BOOKED',
    hold_member_id BIGINT NULL COMMENT '결제 전 선점 중인 회원 ID',
    hold_expires_at DATETIME NULL COMMENT '선점 만료 시각',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
    PRIMARY KEY (seat_id),
    UNIQUE KEY uk_layout_seat_name (layout_id, name),
    UNIQUE KEY uk_layout_seat_position (layout_id, grid_column, grid_row),
    UNIQUE KEY uk_layout_seat_pair (layout_id, seat_id),
    KEY idx_layout_seat_status (layout_id, status),
    KEY idx_seat_hold_expiry (status, hold_expires_at),
    KEY idx_seat_hold_member (hold_member_id),
    CONSTRAINT fk_seat_layout FOREIGN KEY (layout_id) REFERENCES seat_layout (layout_id),
    CONSTRAINT fk_seat_hold_member FOREIGN KEY (hold_member_id) REFERENCES member (member_id),
    CONSTRAINT chk_seat_position CHECK (grid_column >= 1 AND grid_row >= 1),
    CONSTRAINT chk_seat_price CHECK (price >= 0),
    CONSTRAINT chk_seat_status CHECK (status IN ('AVAILABLE', 'HOLD', 'BOOKED')),
    CONSTRAINT chk_seat_hold CHECK (
      (status = 'HOLD' AND hold_member_id IS NOT NULL AND hold_expires_at IS NOT NULL)
      OR (status <> 'HOLD' AND hold_member_id IS NULL AND hold_expires_at IS NULL)
    )
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='행사 전용 좌석의 위치·가격·선점 상태';

  CREATE TABLE IF NOT EXISTS layout_object (
    object_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '시설·배치 객체 ID',
    layout_id BIGINT NOT NULL COMMENT '소속 배치도 ID',
    object_type VARCHAR(30) NOT NULL COMMENT '시설 종류. 예: WALL / ENTRANCE / EXIT / BOOTH / PATH',
    name VARCHAR(100) NOT NULL COMMENT '시설 표시 이름',
    grid_column SMALLINT NOT NULL COMMENT '객체 왼쪽 위의 열 위치. 1부터 시작',
    grid_row SMALLINT NOT NULL COMMENT '객체 왼쪽 위의 행 위치. 1부터 시작',
    width_cells SMALLINT NOT NULL DEFAULT 1 COMMENT '객체가 차지하는 가로 칸 수',
    height_cells SMALLINT NOT NULL DEFAULT 1 COMMENT '객체가 차지하는 세로 칸 수',
    rotation_degrees SMALLINT NOT NULL DEFAULT 0 COMMENT '회전 방향. 0~359도',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '생성 시각',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '수정 시각',
    PRIMARY KEY (object_id),
    KEY idx_object_layout (layout_id),
    CONSTRAINT fk_object_layout FOREIGN KEY (layout_id) REFERENCES seat_layout (layout_id),
    CONSTRAINT chk_object_position CHECK (grid_column >= 1 AND grid_row >= 1),
    CONSTRAINT chk_object_size CHECK (width_cells > 0 AND height_cells > 0),
    CONSTRAINT chk_object_rotation CHECK (rotation_degrees BETWEEN 0 AND 359)
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='벽·출입구·부스·동선 등 예매 대상 이외의 배치 객체';

  CREATE TABLE IF NOT EXISTS reservation (
    reservation_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '예매 ID',
    member_id BIGINT NOT NULL COMMENT '예매한 회원 ID',
    event_id BIGINT NOT NULL COMMENT '예매 대상 단일 행사 ID',
    status VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / CONFIRMED / CANCELLED / EXPIRED',
    total_amount INT NOT NULL COMMENT '예매 총액. 원 단위. 서버에서 산정',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '예매 생성 시각',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '예매 수정 시각',
    PRIMARY KEY (reservation_id),
    UNIQUE KEY uk_reservation_event_pair (reservation_id, event_id),
    KEY idx_reservation_member (member_id, created_at),
    KEY idx_reservation_event (event_id, status),
    CONSTRAINT fk_reservation_member FOREIGN KEY (member_id) REFERENCES member (member_id),
    CONSTRAINT fk_reservation_event FOREIGN KEY (event_id) REFERENCES event (event_id),
    CONSTRAINT chk_reservation_status CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT chk_reservation_amount CHECK (total_amount >= 0)
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='회원별 단일 티켓팅 예매 내역';

  CREATE TABLE IF NOT EXISTS reservation_item (
    reservation_item_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '좌석별 예매 상세 ID',
    reservation_id BIGINT NOT NULL COMMENT '예매 ID',
    event_id BIGINT NOT NULL COMMENT '예매와 좌석의 행사 일치 검증용 행사 ID',
    layout_id BIGINT NOT NULL COMMENT '행사와 좌석의 배치도 일치 검증용 배치도 ID',
    seat_id BIGINT NOT NULL COMMENT '선택한 좌석 ID',
    unit_price INT NOT NULL COMMENT '구매 당시 좌석 가격. 원 단위',
    status VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / CONFIRMED / CANCELLED / EXPIRED',
    active_seat_id BIGINT GENERATED ALWAYS AS (
      CASE WHEN status IN ('PENDING', 'CONFIRMED') THEN seat_id ELSE NULL END
    ) STORED COMMENT '진행 중·확정 예매에만 좌석 ID를 유지하여 중복 예매 방지',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '상세 생성 시각',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '상세 수정 시각',
    PRIMARY KEY (reservation_item_id),
    UNIQUE KEY uk_reservation_seat (reservation_id, seat_id),
    UNIQUE KEY uk_active_reserved_seat (active_seat_id),
    KEY idx_item_event_layout (event_id, layout_id),
    KEY idx_item_layout_seat (layout_id, seat_id),
    CONSTRAINT fk_item_reservation_event FOREIGN KEY (reservation_id, event_id)
      REFERENCES reservation (reservation_id, event_id),
    CONSTRAINT fk_item_event_layout FOREIGN KEY (event_id, layout_id)
      REFERENCES event (event_id, layout_id),
    CONSTRAINT fk_item_layout_seat FOREIGN KEY (layout_id, seat_id)
      REFERENCES layout_seat (layout_id, seat_id),
    CONSTRAINT chk_item_price CHECK (unit_price >= 0),
    CONSTRAINT chk_item_status CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED'))
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='좌석별 예매와 구매 당시 가격. 취소·만료 이력 유지';
END$$
DELIMITER ;

CALL apply_local_single_ticketing_schema();
DROP PROCEDURE apply_local_single_ticketing_schema;
