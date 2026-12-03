-- [T-06][T-18] 부하 테스트용 공개 테스트 데이터. 02-demo.sql 다음에 실행된다.
-- 회원 lt0001 ~ lt1000 (비밀번호는 데모 계정과 같은 PopconDev!2026), 측정용 500석 행사 + 예열용 500석 행사.
SET NAMES utf8mb4;
SET time_zone = '+09:00';
SET SESSION cte_max_recursion_depth = 2000;

START TRANSACTION;

INSERT INTO member (login_id, password, name, nickname, email, email_verified, role, status)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < COALESCE(@loadtest_user_limit, 1000))
SELECT CONCAT('lt', LPAD(n, 4, '0')),
       '$2a$10$LyFQqvI60JEsF6P63RZRdu2tKrG59LpPqWRRHNW9IekuTEd4msl4e',
       CONCAT('부하테스트', n), CONCAT('부하', LPAD(n, 4, '0')),
       CONCAT('lt', LPAD(n, 4, '0'), '@popcon.invalid'), 1, 'ROLE_USER', 'ACTIVE'
  FROM seq;

SET @organizer_id = COALESCE(@loadtest_organizer_id, (SELECT member_id FROM member WHERE login_id = 'demo_organizer'));
SET @venue_id = (SELECT MIN(venue_id) FROM venue);

INSERT INTO seat_layout (owner_member_id, name, grid_columns, grid_rows)
VALUES (@organizer_id, '부하 테스트홀 배치도 (20열 x 25석)', 25, 21);
SET @layout_id = LAST_INSERT_ID();

-- 1행은 무대. 2~21행에 A~T열, 열마다 25석
INSERT INTO layout_seat (layout_id, name, grid_column, grid_row, price)
WITH RECURSIVE r (n) AS (SELECT 2 UNION ALL SELECT n + 1 FROM r WHERE n < 21),
               c (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c WHERE n < 25)
SELECT @layout_id, CONCAT(CHAR(63 + r.n), '-', c.n), c.n, r.n,
       CASE WHEN r.n <= 6 THEN 50000 ELSE 30000 END
  FROM r CROSS JOIN c;

INSERT INTO layout_object (layout_id, object_type, name, grid_column, grid_row, width_cells, height_cells)
VALUES (@layout_id, 'STAGE', '무대', 1, 1, 25, 1);

SET @opens_at = CURRENT_TIMESTAMP - INTERVAL 1 MINUTE;
SET @closes_at = COALESCE(@loadtest_booking_closes_at, CURRENT_TIMESTAMP + INTERVAL 30 DAY);

INSERT INTO event (
    title, normalized_title, category, sale_type, source, status, description,
    start_date, end_date, min_price, max_price, venue_id, owner_member_id, layout_id, max_per_member, approved_at
)
VALUES (
    '팝콘 부하 테스트 공연', '팝콘부하테스트공연', 'PERFORMANCE', 'SEAT', 'INTERNAL', 'APPROVED',
    '부하 테스트 환경(compose.loadtest.yaml) 전용 행사입니다. 500석, 1인 4매.',
    CURRENT_DATE, DATE(@closes_at), 30000, 50000, @venue_id, @organizer_id, @layout_id, 4, CURRENT_TIMESTAMP
);
SET @event_id = LAST_INSERT_ID();

INSERT INTO ticketing (event_id, seat_layout_id, booking_opens_at, booking_closes_at, max_per_member)
VALUES (@event_id, @layout_id, @opens_at, @closes_at, 4);

-- 예열용 행사: 측정 전에 같은 흐름을 한 번 돌려 JVM을 데운다. 측정 행사의 좌석을 쓰지 않게 따로 둔다
INSERT INTO seat_layout (owner_member_id, name, grid_columns, grid_rows)
VALUES (@organizer_id, '예열용 배치도 (20열 x 25석)', 25, 21);
SET @warmup_layout_id = LAST_INSERT_ID();

INSERT INTO layout_seat (layout_id, name, grid_column, grid_row, price)
WITH RECURSIVE r (n) AS (SELECT 2 UNION ALL SELECT n + 1 FROM r WHERE n < 21),
               c (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c WHERE n < 25)
SELECT @warmup_layout_id, CONCAT(CHAR(63 + r.n), '-', c.n), c.n, r.n, 30000
  FROM r CROSS JOIN c;

INSERT INTO event (
    title, normalized_title, category, sale_type, source, status, description,
    start_date, end_date, min_price, max_price, venue_id, owner_member_id, layout_id, max_per_member, approved_at
)
VALUES (
    '팝콘 부하 테스트 예열용 공연', '팝콘부하테스트예열용공연', 'PERFORMANCE', 'SEAT', 'INTERNAL', 'APPROVED',
    'k6 측정 전 JVM 예열 전용 행사입니다.',
    CURRENT_DATE, DATE(@closes_at), 30000, 30000, @venue_id, @organizer_id, @warmup_layout_id, 4, CURRENT_TIMESTAMP
);

INSERT INTO ticketing (event_id, seat_layout_id, booking_opens_at, booking_closes_at, max_per_member)
VALUES (LAST_INSERT_ID(), @warmup_layout_id, @opens_at, @closes_at, 4);

COMMIT;
