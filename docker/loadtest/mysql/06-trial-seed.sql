-- [T-09][T-10][T-16][T-21] 부하 테스트 환경 전용: 사람이 직접 예매 후 기능을 눌러 보는 체험 행사 2개.
-- 시각은 이 SQL을 실행한 때 기준이다. 다시 만들려면 `down -v` 후 다시 띄우거나 이 파일을 직접 실행한다.
--   A: 3일 뒤 19시 공연 → 취소(시작 24시간 전까지)·양도(3시간 전까지) 체험
--   B: 1시간 뒤 공연 → 취소·양도 마감 지남, 검표(시작 2시간 전 ~ 종료) 체험
SET NAMES utf8mb4;
SET time_zone = '+09:00';
SET SESSION cte_max_recursion_depth = 100;

START TRANSACTION;
SET @organizer_id = (SELECT member_id FROM member WHERE login_id = 'demo_organizer');
SET @venue_id = (SELECT MIN(venue_id) FROM venue);

-- ---------- A ----------
INSERT INTO seat_layout (owner_member_id, name, grid_columns, grid_rows)
VALUES (@organizer_id, '체험 A 배치도 (8열 x 12석)', 12, 9);
SET @layout_a = LAST_INSERT_ID();
INSERT INTO layout_seat (layout_id, name, grid_column, grid_row, price)
WITH RECURSIVE r (n) AS (SELECT 2 UNION ALL SELECT n + 1 FROM r WHERE n < 9),
               c (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c WHERE n < 12)
SELECT @layout_a, CONCAT(CHAR(63 + r.n), '-', c.n), c.n, r.n, CASE WHEN r.n <= 3 THEN 55000 ELSE 33000 END
  FROM r CROSS JOIN c;
INSERT INTO layout_object (layout_id, object_type, name, grid_column, grid_row, width_cells, height_cells)
VALUES (@layout_a, 'STAGE', '무대', 1, 1, 12, 1);
SET @show_a = TIMESTAMP(CURRENT_DATE + INTERVAL 3 DAY, '19:00:00');
INSERT INTO event (title, normalized_title, category, sale_type, source, status, description,
                   start_date, end_date, min_price, max_price, venue_id, owner_member_id, layout_id, max_per_member, approved_at)
VALUES ('팝콘 체험 공연 A (취소·양도)', '팝콘체험공연A취소양도', 'PERFORMANCE', 'SEAT', 'INTERNAL', 'APPROVED',
        '예매 후 기능 체험용. 3일 뒤 19시 공연이라 취소(24시간 전까지)와 양도(3시간 전까지)를 해 볼 수 있어요. 96석, 1인 4매.',
        DATE(@show_a), DATE(@show_a), 33000, 55000, @venue_id, @organizer_id, @layout_a, 4, CURRENT_TIMESTAMP);
INSERT INTO ticketing (event_id, seat_layout_id, booking_opens_at, booking_closes_at, max_per_member, show_starts_at, show_ends_at)
VALUES (LAST_INSERT_ID(), @layout_a, CURRENT_TIMESTAMP - INTERVAL 1 MINUTE, @show_a - INTERVAL 1 DAY, 4,
        @show_a, @show_a + INTERVAL 150 MINUTE);

-- ---------- B ----------
INSERT INTO seat_layout (owner_member_id, name, grid_columns, grid_rows)
VALUES (@organizer_id, '체험 B 배치도 (5열 x 10석)', 10, 6);
SET @layout_b = LAST_INSERT_ID();
INSERT INTO layout_seat (layout_id, name, grid_column, grid_row, price)
WITH RECURSIVE r (n) AS (SELECT 2 UNION ALL SELECT n + 1 FROM r WHERE n < 6),
               c (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c WHERE n < 10)
SELECT @layout_b, CONCAT(CHAR(63 + r.n), '-', c.n), c.n, r.n, 22000
  FROM r CROSS JOIN c;
INSERT INTO layout_object (layout_id, object_type, name, grid_column, grid_row, width_cells, height_cells)
VALUES (@layout_b, 'STAGE', '무대', 1, 1, 10, 1);
SET @show_b = DATE_FORMAT(CURRENT_TIMESTAMP + INTERVAL 1 HOUR, '%Y-%m-%d %H:%i:00');
INSERT INTO event (title, normalized_title, category, sale_type, source, status, description,
                   start_date, end_date, min_price, max_price, venue_id, owner_member_id, layout_id, max_per_member, approved_at)
VALUES ('팝콘 체험 공연 B (검표)', '팝콘체험공연B검표', 'PERFORMANCE', 'SEAT', 'INTERNAL', 'APPROVED',
        '검표 체험용. 곧 시작하는 공연이라 취소·양도는 마감됐고, 관계자(demo_organizer)가 QR 검표를 해 볼 수 있어요. 50석.',
        DATE(@show_b), DATE(@show_b + INTERVAL 3 HOUR), 22000, 22000, @venue_id, @organizer_id, @layout_b, 4, CURRENT_TIMESTAMP);
INSERT INTO ticketing (event_id, seat_layout_id, booking_opens_at, booking_closes_at, max_per_member, show_starts_at, show_ends_at)
VALUES (LAST_INSERT_ID(), @layout_b, CURRENT_TIMESTAMP - INTERVAL 1 MINUTE, @show_b + INTERVAL 30 MINUTE, 4,
        @show_b, @show_b + INTERVAL 3 HOUR);
COMMIT;
