-- Public fixtures for the isolated Compose development database.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

START TRANSACTION;

INSERT INTO member (login_id, password, name, nickname, email, email_verified, role, status)
VALUES
    ('demo_admin', '$2a$10$LyFQqvI60JEsF6P63RZRdu2tKrG59LpPqWRRHNW9IekuTEd4msl4e', '테스트 관리자', '테스트 관리자', 'admin@popcon.invalid', 1, 'ROLE_ADMIN', 'ACTIVE'),
    ('demo_organizer', '$2a$10$LyFQqvI60JEsF6P63RZRdu2tKrG59LpPqWRRHNW9IekuTEd4msl4e', '테스트 주최사', '테스트 주최사', 'organizer@popcon.invalid', 1, 'ROLE_PARTNER', 'ACTIVE'),
    ('demo_buyer', '$2a$10$LyFQqvI60JEsF6P63RZRdu2tKrG59LpPqWRRHNW9IekuTEd4msl4e', '테스트 관람객', '테스트 관람객', 'buyer@popcon.invalid', 1, 'ROLE_USER', 'ACTIVE');

SET @organizer_id = (SELECT member_id FROM member WHERE login_id = 'demo_organizer');
INSERT INTO member_partner_type (member_id, partner_type) VALUES (@organizer_id, 'ORGANIZER');

INSERT INTO region (region_code, name, level) VALUES ('11', '서울', 1);
INSERT INTO region (region_code, parent_code, name, level) VALUES ('11200', '11', '성동구', 2);

INSERT INTO venue (name, address, sido_code, sigungu_code, lat, lng, created_by)
VALUES ('팝콘 테스트홀', '서울 성동구 개발용 예시 장소', '11', '11200', 37.5445000, 127.0557000, @organizer_id);
SET @venue_id = LAST_INSERT_ID();

INSERT INTO seat_layout (owner_member_id, name, grid_columns, grid_rows)
VALUES (@organizer_id, '팝콘 테스트홀 배치도', 8, 6);
SET @layout_id = LAST_INSERT_ID();

INSERT INTO layout_seat (layout_id, name, grid_column, grid_row, price)
VALUES
    (@layout_id, 'VIP-1', 2, 3, 50000), (@layout_id, 'VIP-2', 3, 3, 50000),
    (@layout_id, 'VIP-3', 4, 3, 50000), (@layout_id, 'VIP-4', 5, 3, 50000),
    (@layout_id, 'R-1', 2, 4, 30000), (@layout_id, 'R-2', 3, 4, 30000),
    (@layout_id, 'R-3', 4, 4, 30000), (@layout_id, 'R-4', 5, 4, 30000);

INSERT INTO layout_object (layout_id, object_type, name, grid_column, grid_row, width_cells, height_cells)
VALUES (@layout_id, 'STAGE', '무대', 2, 1, 4, 1), (@layout_id, 'ENTRANCE', '입구', 1, 6, 1, 1);

SET @opens_at = CURRENT_TIMESTAMP - INTERVAL 1 MINUTE;
SET @closes_at = CURRENT_TIMESTAMP + INTERVAL 30 DAY;

INSERT INTO event (
    title, normalized_title, category, sale_type, source, status, description,
    start_date, end_date, min_price, max_price, venue_id, owner_member_id, layout_id, max_per_member, approved_at
)
VALUES (
    '팝콘 지정석 티켓팅 데모', '팝콘지정석티켓팅데모', 'PERFORMANCE', 'SEAT', 'INTERNAL', 'APPROVED',
    '팀원 로컬 개발용 행사입니다. 예매하기를 눌러 Redis 대기실과 좌석 선택을 확인할 수 있습니다.',
    CURRENT_DATE, DATE(@closes_at), 30000, 50000, @venue_id, @organizer_id, @layout_id, 2, CURRENT_TIMESTAMP
);
SET @event_id = LAST_INSERT_ID();

INSERT INTO ticketing (event_id, seat_layout_id, booking_opens_at, booking_closes_at, max_per_member)
VALUES (@event_id, @layout_id, @opens_at, @closes_at, 2);

COMMIT;
