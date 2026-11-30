-- [T-18][P] 팀 개발 DB용: 지정석 판매를 티켓팅(대기실)과 일반예매(대기실 없음)로 나눈다.
-- team-dev(compose.team-dev.yaml)와 loadtest(compose.loadtest.yaml)가 01~05 다음에 이 파일을 같이 쓴다.
-- 이미 만든 DB(서버 DB, 기존 볼륨)에는 아래 ALTER를 한 번 직접 실행한다. 기존 티켓팅은 모두 1(대기실 사용)이 된다.
-- TODO(확인 필요): 스키마 담당자 검토 후 기준 스키마(popcorn_schema.sql)와 맞출 것.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

ALTER TABLE ticketing
  ADD COLUMN use_waiting_room TINYINT(1) NOT NULL DEFAULT 1
      COMMENT '1 = 티켓팅(예매 오픈 때 대기실 사용) / 0 = 일반예매(대기실 없이 바로 좌석 선택)';
