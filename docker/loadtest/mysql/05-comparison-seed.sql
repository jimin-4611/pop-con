-- [T-18] 분산·풀 크기 비교용. 측정 행사와 같은 500석을 각 회차에 독립적으로 만든다.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

START TRANSACTION;

CREATE TEMPORARY TABLE loadtest_comparison_rounds (label CHAR(1) PRIMARY KEY);
INSERT INTO loadtest_comparison_rounds (label) VALUES ('A'), ('B'), ('C');

SET @comparison_source = (SELECT event_id FROM event WHERE title = '팝콘 부하 테스트 공연');
SET @comparison_layout = (SELECT layout_id FROM event WHERE event_id = @comparison_source);

INSERT INTO seat_layout (owner_member_id, name, grid_columns, grid_rows)
SELECT src.owner_member_id, CONCAT('부하 비교 ', rounds.label), src.grid_columns, src.grid_rows
  FROM seat_layout src CROSS JOIN loadtest_comparison_rounds rounds
 WHERE src.layout_id = @comparison_layout;

INSERT INTO layout_seat (layout_id, name, grid_column, grid_row, price)
SELECT dst.layout_id, src.name, src.grid_column, src.grid_row, src.price
  FROM layout_seat src CROSS JOIN loadtest_comparison_rounds rounds
  JOIN seat_layout dst ON dst.name = CONCAT('부하 비교 ', rounds.label)
 WHERE src.layout_id = @comparison_layout;

INSERT INTO layout_object (layout_id, object_type, name, grid_column, grid_row, width_cells, height_cells)
SELECT dst.layout_id, src.object_type, src.name, src.grid_column, src.grid_row, src.width_cells, src.height_cells
  FROM layout_object src CROSS JOIN loadtest_comparison_rounds rounds
  JOIN seat_layout dst ON dst.name = CONCAT('부하 비교 ', rounds.label)
 WHERE src.layout_id = @comparison_layout;

INSERT INTO event (title, normalized_title, category, sale_type, source, status, description,
    start_date, end_date, min_price, max_price, venue_id, owner_member_id, layout_id, max_per_member, approved_at)
SELECT CONCAT('팝콘 부하 비교 ', rounds.label), CONCAT('팝콘부하비교', LOWER(rounds.label)),
       src.category, src.sale_type, src.source, src.status, src.description, src.start_date, src.end_date,
       src.min_price, src.max_price, src.venue_id, src.owner_member_id, dst.layout_id, src.max_per_member, src.approved_at
  FROM event src CROSS JOIN loadtest_comparison_rounds rounds
  JOIN seat_layout dst ON dst.name = CONCAT('부하 비교 ', rounds.label)
 WHERE src.event_id = @comparison_source;

INSERT INTO ticketing (event_id, seat_layout_id, booking_opens_at, booking_closes_at, max_per_member)
SELECT dst.event_id, dst.layout_id, src.booking_opens_at, src.booking_closes_at, src.max_per_member
  FROM ticketing src CROSS JOIN loadtest_comparison_rounds rounds
  JOIN event dst ON dst.title = CONCAT('팝콘 부하 비교 ', rounds.label)
 WHERE src.event_id = @comparison_source;

DROP TEMPORARY TABLE loadtest_comparison_rounds;
COMMIT;
