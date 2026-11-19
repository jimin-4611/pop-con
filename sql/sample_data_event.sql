-- =====================================================================
-- 화면 확인용 샘플 데이터 (popcorn_schema_member_collect.txt 15개 테이블 기준)
-- 목업(POP-CON_원클릭실행_전체패키지)에 나온 행사 이름을 그대로 썼다.
-- 날짜는 2026-11 ~ 2027-04 기준. 공용 DB에는 넣기 전에 팀에 먼저 알린다.
--   mysql -u <user> -p <db> < sql/sample_data_event.sql
-- =====================================================================
SET NAMES utf8mb4;
SET time_zone = '+09:00';

-- 지역 (행정구역 코드)
INSERT IGNORE INTO region (region_code, parent_code, name, level, aliases) VALUES
('11',    NULL, '서울',     1, '서울시,서울특별시'),
('11110', '11', '종로구',   2, NULL),
('11170', '11', '용산구',   2, '이태원,한남'),
('11200', '11', '성동구',   2, '성수,서울숲'),
('11440', '11', '마포구',   2, '홍대,연남'),
('11560', '11', '영등포구', 2, '여의도,더현대'),
('11710', '11', '송파구',   2, '잠실');

-- 장르
INSERT IGNORE INTO genre (genre_id, category, name, sort_order) VALUES
(1, 'PERFORMANCE', '뮤지컬', 1),
(2, 'MOVIE',       'IMAX',   1),
(3, 'EXHIBITION',  '미디어아트', 1),
(4, 'POPUP',       '캐릭터', 1),
(5, 'POPUP',       '패션',   2),
(6, 'COLLAB_CAFE', '애니메이션', 1),
(7, 'FESTIVAL',    '빛 축제', 1);

-- 장소
INSERT IGNORE INTO venue (venue_id, name, address, sido_code, sigungu_code, lat, lng) VALUES
(1, '디큐브 링크아트센터 대극장', '서울 구로구 경인로 662',            '11', NULL,    37.5088000, 126.8890000),
(2, '샤롯데씨어터',               '서울 송파구 올림픽로 240',          '11', '11710', 37.5108000, 127.0985000),
(3, '그라운드시소 성수',          '서울 성동구 아차산로17길 49',       '11', '11200', 37.5445000, 127.0585000),
(4, '성수 에스팩토리 D동',        '서울 성동구 연무장15길 11',         '11', '11200', 37.5432000, 127.0560000),
(5, '성수연방 1F 센트럴홀',       '서울 성동구 성수이로14길 14',       '11', '11200', 37.5420000, 127.0555000),
(6, '하우스 도산',                '서울 강남구 압구정로46길 50',       '11', NULL,    37.5240000, 127.0370000),
(7, '용산 아이파크몰 IMAX',       '서울 용산구 한강대로23길 55',       '11', '11170', 37.5296000, 126.9650000),
(8, '성수 카페거리 아뜰리에',     '서울 성동구 서울숲2길 32',          '11', '11200', 37.5470000, 127.0420000),
(9, '더현대 서울 5F',             '서울 영등포구 여의대로 108',        '11', '11560', 37.5259000, 126.9284000),
(10,'연남 플레이그라운드',        '서울 마포구 동교로 262',            '11', '11440', 37.5620000, 126.9250000);

-- 행사 (status=APPROVED 만 화면에 보인다)
INSERT IGNORE INTO event (event_id, title, normalized_title, category, genre_id, sale_type, source, status,
    description, poster_url, poster_source, age_rating, running_minutes, start_date, end_date,
    min_price, max_price, price_text, venue_id, organizer_name, view_count, approved_at) VALUES
(1, '뮤지컬 데스노트 2027 스페셜 월드투어', '뮤지컬데스노트2027스페셜월드투어', 'PERFORMANCE', 1, 'SEAT', 'INTERNAL', 'APPROVED',
    '정의의 이름을 건 천재들의 치열한 두뇌 게임.\n전석 지정석으로 진행됩니다.', NULL, 'NONE', '만 8세 이상', 170,
    '2027-01-10', '2027-04-15', 90000, 180000, NULL, 1, '홍광호 · 김준수 · 고은성', 1520, NOW()),
(2, '뮤지컬 지킬앤하이드 20주년', '뮤지컬지킬앤하이드20주년', 'PERFORMANCE', 1, 'SEAT', 'INTERNAL', 'APPROVED',
    '20주년을 맞은 지킬앤하이드 기념 공연.', NULL, 'NONE', '만 13세 이상', 170,
    '2026-12-01', '2027-03-15', 70000, 170000, NULL, 2, '오디컴퍼니', 980, NOW()),
(3, '모네 인사이즈 360° 미디어아트', '모네인사이즈360미디어아트', 'EXHIBITION', 3, 'ENTRY', 'INTERNAL', 'APPROVED',
    '클로드 모네의 빛과 색채를 대형 곡면 스크린과 몰입형 사운드로 만나는 전시.', '/images/sample/monet_exhibit.jpg', 'UPLOAD', '전체관람가', 60,
    '2026-11-01', '2027-02-28', 15000, 20000, NULL, 3, '그라운드시소', 870, NOW()),
(4, '잔망루피 윈터 팝업스토어', '잔망루피윈터팝업스토어', 'POPUP', 4, 'INFO', 'INTERNAL', 'APPROVED',
    '올겨울 한정 윈터 에디션 굿즈와 실물 크기 잔망루피 포토존.', '/images/sample/loopy_winter.jpg', 'UPLOAD', NULL, NULL,
    '2026-11-14', '2026-12-31', 0, 0, NULL, 4, '잔망루피 공식', 2310, NOW()),
(5, '산리오 윈터 홀리데이 마켓', '산리오윈터홀리데이마켓', 'POPUP', 4, 'INFO', 'INTERNAL', 'APPROVED',
    '헬로키티 50주년 기념 윈터 에디션 및 한정판 스노우볼.', NULL, 'NONE', NULL, NULL,
    '2026-11-26', '2026-12-25', 0, 0, NULL, 5, '산리오코리아', 640, NOW()),
(6, '젠틀몬스터 퓨처 쇼룸 팝업', '젠틀몬스터퓨처쇼룸팝업', 'POPUP', 5, 'INFO', 'INTERNAL', 'APPROVED',
    NULL, NULL, 'NONE', NULL, NULL,
    '2026-11-14', '2026-12-14', 0, 0, NULL, 6, '젠틀몬스터', 410, NOW()),
(7, '인터스텔라 IMAX 재개봉', '인터스텔라IMAX재개봉', 'MOVIE', 2, 'INFO', 'API', 'APPROVED',
    NULL, NULL, 'NONE', '12세 관람가', 169,
    '2026-11-20', '2026-12-20', NULL, NULL, '1인 18,000원 (IMAX)', 7, '워너브러더스', 1210, NOW()),
(8, '고양이 기사단 테마 카페', '고양이기사단테마카페', 'COLLAB_CAFE', 6, 'INFO', 'INTERNAL', 'APPROVED',
    NULL, '/images/sample/ghibli_exhibit.jpg', 'UPLOAD', NULL, NULL,
    '2026-11-15', '2026-12-15', 8000, 15000, NULL, 8, NULL, 330, NOW()),
(9, '2026 성수 라이트 페스티벌', '2026성수라이트페스티벌', 'FESTIVAL', 7, 'INFO', 'INTERNAL', 'APPROVED',
    '성수 연무장길 일대를 밝히는 겨울 빛 축제.', NULL, 'NONE', NULL, NULL,
    '2026-12-10', '2026-12-25', 0, 0, NULL, 8, '성동구청', 520, NOW()),
(10,'더현대 크리스마스 빌리지', '더현대크리스마스빌리지', 'POPUP', 4, 'INFO', 'CRAWL', 'APPROVED',
    NULL, NULL, 'NONE', NULL, NULL,
    '2026-11-10', '2026-12-31', 0, 0, NULL, 9, '더현대 서울', 760, NOW()),
(11,'연남 빈티지 플리마켓', '연남빈티지플리마켓', 'FESTIVAL', NULL, 'INFO', 'CRAWL', 'APPROVED',
    NULL, NULL, 'NONE', NULL, NULL,
    '2026-11-21', '2026-11-23', 0, 0, NULL, 10, NULL, 120, NOW()),
(12,'(승인 대기) 화면에 안 보여야 하는 행사', '승인대기화면에안보여야하는행사', 'POPUP', NULL, 'INFO', 'INTERNAL', 'PENDING',
    NULL, NULL, 'NONE', NULL, NULL,
    '2026-11-20', '2026-12-20', 0, 0, NULL, 4, NULL, 0, NULL);

-- 운영 시간 (1=월 … 7=일 로 가정. TODO(확인 필요))
INSERT IGNORE INTO event_operating_hour (operating_hour_id, event_id, day_of_week, open_time, close_time) VALUES
(1, 3, 1, '10:00', '20:00'), (2, 3, 2, '10:00', '20:00'), (3, 3, 3, '10:00', '20:00'), (4, 3, 4, '10:00', '20:00'),
(5, 3, 5, '10:00', '21:00'), (6, 3, 6, '10:00', '21:00'), (7, 3, 7, '10:00', '20:00'),
(8, 4, 1, '11:00', '20:00'), (9, 4, 2, '11:00', '20:00'), (10, 4, 3, '11:00', '20:00'), (11, 4, 4, '11:00', '20:00'),
(12, 4, 5, '11:00', '21:00'), (13, 4, 6, '10:30', '21:00'), (14, 4, 7, '10:30', '20:00');

-- 외부 예매처 링크
INSERT IGNORE INTO event_link (link_id, event_id, provider, url, sort_order) VALUES
(1, 7, 'CGV',       'https://www.cgv.co.kr/', 1),
(2, 7, '메가박스',  'https://www.megabox.co.kr/', 2),
(3, 2, '인터파크 티켓', 'https://tickets.interpark.com/', 1),
(4, 4, '네이버 예약', 'https://booking.naver.com/', 1);

-- 태그
INSERT IGNORE INTO event_tag (event_id, tag) VALUES
(3, '혼자'), (3, '데이트'), (3, '실내'),
(4, '아이와'), (4, '포토존'), (4, '굿즈'),
(5, '굿즈'), (5, '아이와'),
(9, '야경'), (9, '무료');
