-- [P][C-05][C-10] 팀 개발 DB용: 행사 공지와 회차별 출연진.
-- team-dev(compose.team-dev.yaml)와 loadtest(compose.loadtest.yaml)가 01~04 다음에 이 파일을 같이 쓴다.
-- 이미 만든 DB(서버 DB, 기존 볼륨)에는 아래 ALTER를 한 번 직접 실행한다.
-- TODO(확인 필요): 스키마 담당자 검토 후 기준 스키마(popcorn_schema.sql)와 맞출 것.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

-- 행사 상세 "관람 및 입장 필수 유의사항 [C-10]" 칸에 보여 줄 주최 측 공지
ALTER TABLE event
  ADD COLUMN notice TEXT NULL COMMENT '[P][C-10] 주최 측 행사 공지 (관람·입장 유의사항). 관계자가 등록 화면에서 입력';

-- 회차마다 다른 출연진(캐스팅). 행사 상세 회차 표에 보인다
ALTER TABLE event_schedule
  ADD COLUMN cast_info VARCHAR(500) NULL COMMENT '[P] 이 회차 출연진 (예: 홍길동, 김철수). 없으면 NULL';
