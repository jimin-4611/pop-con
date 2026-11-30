-- Local demo data for capture/admin.mjs. Every statement converges to the same state, so it runs before and after each recording.
-- Only rows owned by members whose login_id starts with 'vid_' (and their events, venue, review and reports) are touched.

SET NAMES utf8mb4;

INSERT INTO member (login_id, name, nickname, email, email_verified, role, status, terms_agreed_at, created_at, last_login_at) VALUES
  ('vid_jiwoo',   '박지우', '지우의전시일기', 'vid_jiwoo@example.com',   1, 'ROLE_USER',    'ACTIVE', NOW() - INTERVAL 41 DAY, NOW() - INTERVAL 41 DAY, NOW() - INTERVAL 3 HOUR),
  ('vid_seoyeon', '최서연', '서연씨네',       'vid_seoyeon@example.com', 1, 'ROLE_USER',    'ACTIVE', NOW() - INTERVAL 33 DAY, NOW() - INTERVAL 33 DAY, NOW() - INTERVAL 1 DAY),
  ('vid_minjun',  '정민준', '민준팝업러',     'vid_minjun@example.com',  1, 'ROLE_USER',    'ACTIVE', NOW() - INTERVAL 27 DAY, NOW() - INTERVAL 27 DAY, NOW() - INTERVAL 5 HOUR),
  ('vid_owner',   '서지민', '모먼트 아트랩',  'vid_owner@example.com',   1, 'ROLE_PARTNER', 'ACTIVE', NOW() - INTERVAL 24 DAY, NOW() - INTERVAL 24 DAY, NOW() - INTERVAL 2 HOUR),
  ('vid_market',  '강태오', '태오마켓',       'vid_market@example.com',  1, 'ROLE_PARTNER', 'ACTIVE', NOW() - INTERVAL 19 DAY, NOW() - INTERVAL 19 DAY, NOW() - INTERVAL 2 DAY),
  ('vid_hana',    '윤하나', '하나의무대',     'vid_hana@example.com',    0, 'ROLE_USER',    'ACTIVE', NOW() - INTERVAL 4 DAY,  NOW() - INTERVAL 4 DAY,  NULL),
  ('vid_studio',  '오세린', '스튜디오세린',   'vid_studio@example.com',  1, 'ROLE_USER',    'ACTIVE', NOW() - INTERVAL 2 DAY,  NOW() - INTERVAL 2 DAY,  NOW() - INTERVAL 40 MINUTE),
  ('vid_spam',    '한도윤', '티켓양도해요',   'vid_spam@example.com',    1, 'ROLE_USER',    'ACTIVE', NOW() - INTERVAL 1 DAY,  NOW() - INTERVAL 1 DAY,  NOW() - INTERVAL 25 MINUTE)
ON DUPLICATE KEY UPDATE name = VALUES(name), nickname = VALUES(nickname), email_verified = VALUES(email_verified),
  role = VALUES(role), status = VALUES(status), created_at = VALUES(created_at), last_login_at = VALUES(last_login_at);

SELECT member_id INTO @jiwoo   FROM member WHERE login_id = 'vid_jiwoo';
SELECT member_id INTO @seoyeon FROM member WHERE login_id = 'vid_seoyeon';
SELECT member_id INTO @minjun  FROM member WHERE login_id = 'vid_minjun';
SELECT member_id INTO @owner   FROM member WHERE login_id = 'vid_owner';
SELECT member_id INTO @market  FROM member WHERE login_id = 'vid_market';
SELECT member_id INTO @studio  FROM member WHERE login_id = 'vid_studio';
SELECT member_id INTO @spam    FROM member WHERE login_id = 'vid_spam';
SELECT member_id INTO @admin   FROM member WHERE login_id = 'demo_admin';

DELETE FROM notification WHERE member_id IN (SELECT member_id FROM member WHERE login_id LIKE 'vid\_%');
DELETE FROM member_suspension WHERE member_id IN (SELECT member_id FROM member WHERE login_id LIKE 'vid\_%');
DELETE FROM member_partner_type WHERE member_id IN (SELECT member_id FROM member WHERE login_id LIKE 'vid\_%');
DELETE t FROM partner_request_type t JOIN partner_request r ON r.request_id = t.request_id
 WHERE r.member_id IN (SELECT member_id FROM member WHERE login_id LIKE 'vid\_%');
DELETE FROM partner_request WHERE member_id IN (SELECT member_id FROM member WHERE login_id LIKE 'vid\_%');

INSERT INTO member_suspension (member_id, action, reason, admin_id, created_at) VALUES
  (@minjun, 'SUSPEND', '같은 행사에 홍보성 리뷰를 반복 등록', @admin, NOW() - INTERVAL 9 DAY),
  (@minjun, 'RELEASE', '소명 확인, 해당 리뷰 삭제 후 정지 해제', @admin, NOW() - INTERVAL 8 DAY);

INSERT INTO partner_request (member_id, organization, contact, manager_name, contact_email, introduction, status, reviewed_by, reviewed_at, created_at)
VALUES (@owner, '모먼트 아트랩', '0234561200', '서지민', 'hello@moment-artlab.example', '성수동 미디어아트 전시 공간을 운영합니다.', 'APPROVED', @admin, NOW() - INTERVAL 22 DAY, NOW() - INTERVAL 23 DAY);
SET @owner_req = LAST_INSERT_ID();
INSERT INTO partner_request_type (request_id, partner_type) VALUES (@owner_req, 'ORGANIZER');
INSERT INTO member_partner_type (member_id, partner_type, request_id, approved_at) VALUES (@owner, 'ORGANIZER', @owner_req, NOW() - INTERVAL 22 DAY);

INSERT INTO partner_request (member_id, organization, contact, manager_name, contact_email, introduction, status, reviewed_by, reviewed_at, created_at)
VALUES (@market, '태오마켓', '01045672231', '강태오', 'shop@taeo-market.example', '공연·전시 굿즈 온라인 편집숍입니다.', 'APPROVED', @admin, NOW() - INTERVAL 17 DAY, NOW() - INTERVAL 18 DAY);
SET @market_req = LAST_INSERT_ID();
INSERT INTO partner_request_type (request_id, partner_type) VALUES (@market_req, 'SELLER');
INSERT INTO member_partner_type (member_id, partner_type, request_id, approved_at) VALUES (@market, 'SELLER', @market_req, NOW() - INTERVAL 17 DAY);

INSERT INTO partner_request (member_id, organization, contact, manager_name, contact_email, planned_event_name, expected_daily_visitors, privacy_agreed_at, biz_no, introduction, status, created_at)
VALUES (@studio, '세린 아트스튜디오', '01032187764', '오세린', 'contact@serin-studio.example', '겨울 일러스트 굿즈 팝업', 300, NOW() - INTERVAL 50 MINUTE, '2148812345',
        '홍대에서 일러스트 작가 굿즈 팝업을 기획하고 있어요. 팝콘에서 입장권 판매를 하고 싶습니다.', 'PENDING', NOW() - INTERVAL 50 MINUTE);
INSERT INTO partner_request_type (request_id, partner_type) VALUES (LAST_INSERT_ID(), 'ORGANIZER');

-- 일반예매(입장권) 심사 대기 행사 2건
INSERT INTO venue (name, address, created_by)
SELECT '모먼트 아트랩 성수', '서울 성동구 성수이로 88', @owner FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM venue WHERE name = '모먼트 아트랩 성수' AND created_by = @owner);
SELECT venue_id INTO @venue FROM venue WHERE name = '모먼트 아트랩 성수' AND created_by = @owner LIMIT 1;

INSERT INTO event (title, normalized_title, category, sale_type, source, status, description, start_date, end_date,
                   min_price, max_price, venue_id, owner_member_id, max_per_member, booking_opens_at, booking_closes_at, created_at)
SELECT '레트로 게임 팝업 <1UP 성수>', '레트로게임팝업1up성수', 'POPUP', 'ENTRY', 'INTERNAL', 'PENDING',
       '추억의 오락실 게임을 직접 플레이하는 팝업스토어', '2026-12-19', '2027-01-10', 8000, 8000, @venue, @owner, 4,
       '2026-12-05 10:00:00', '2027-01-10 18:00:00', NOW() - INTERVAL 5 HOUR FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM event WHERE owner_member_id = @owner AND title = '레트로 게임 팝업 <1UP 성수>');
INSERT INTO event (title, normalized_title, category, sale_type, source, status, description, start_date, end_date,
                   min_price, max_price, venue_id, owner_member_id, max_per_member, booking_opens_at, booking_closes_at, created_at)
SELECT '빛의 정원: 미디어아트展', '빛의정원미디어아트展', 'EXHIBITION', 'ENTRY', 'INTERNAL', 'PENDING',
       '빛과 소리로 채운 몰입형 미디어아트 전시', '2026-12-12', '2027-02-28', 15000, 15000, @venue, @owner, 4,
       '2026-12-01 10:00:00', '2027-02-28 18:00:00', NOW() - INTERVAL 2 HOUR FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM event WHERE owner_member_id = @owner AND title = '빛의 정원: 미디어아트展');

UPDATE event SET status = 'PENDING', approved_at = NULL, reject_reason = NULL
 WHERE owner_member_id = @owner AND source = 'INTERNAL' AND sale_type = 'ENTRY';

INSERT INTO event_schedule (event_id, round_no, starts_at, ends_at)
SELECT e.event_id, 1, CONCAT(e.start_date, ' 10:00:00'), CONCAT(e.end_date, ' 20:00:00') FROM event e
 WHERE e.owner_member_id = @owner AND e.sale_type = 'ENTRY'
   AND NOT EXISTS (SELECT 1 FROM event_schedule s WHERE s.event_id = e.event_id);

INSERT INTO entry_ticket_type (event_id, schedule_id, name, price, total_qty, max_per_member, sort_order)
SELECT e.event_id, s.schedule_id, '일반', e.min_price, 300, 4, 0 FROM event e JOIN event_schedule s ON s.event_id = e.event_id
 WHERE e.owner_member_id = @owner AND e.sale_type = 'ENTRY'
   AND NOT EXISTS (SELECT 1 FROM entry_ticket_type t WHERE t.event_id = e.event_id);

-- 신고: 전시 행사(김창열, 물방울의 흔적)에 달린 광고성 리뷰 1건과 그 리뷰 신고 2건, 행사 정보 신고 1건
SET @review_event = 20793;
SET @report_event = 20792;
INSERT INTO review (event_id, member_id, rating, content, status, report_count, created_at)
VALUES (@review_event, @spam, 5, '이 전시 12/20 티켓 정가 양도합니다!! 오픈채팅 "물방울양도" 검색 후 문의 주세요. 다른 날짜도 있어요', 'VISIBLE', 2, NOW() - INTERVAL 70 MINUTE)
ON DUPLICATE KEY UPDATE content = VALUES(content), status = 'VISIBLE', report_count = 2, created_at = VALUES(created_at);
SELECT review_id INTO @review FROM review WHERE member_id = @spam AND event_id = @review_event;

INSERT INTO report (reporter_member_id, target_type, target_id, reason_code, detail, status, created_at) VALUES
  (@jiwoo,   'REVIEW', @review,       'SPAM',       '관람 후기가 아니라 티켓 거래 광고예요.', 'PENDING', NOW() - INTERVAL 55 MINUTE),
  (@seoyeon, 'REVIEW', @review,       'SPAM',       '외부 거래 유도 글이에요.', 'PENDING', NOW() - INTERVAL 30 MINUTE),
  (@minjun,  'EVENT',  @report_event, 'FALSE_INFO', '월요일 휴관인데 운영 시간에 빠져 있어요.', 'PENDING', NOW() - INTERVAL 3 HOUR)
ON DUPLICATE KEY UPDATE detail = VALUES(detail), status = 'PENDING', handled_by = NULL, handled_at = NULL, created_at = VALUES(created_at);
