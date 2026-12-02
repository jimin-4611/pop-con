-- [공통] 이미지 업로드 파일을 서버 디스크 대신 DB에 둔다. 같은 DB를 쓰는 어느 서버에서도 같은 이미지가 보인다.
-- team-dev(compose.team-dev.yaml)와 loadtest(compose.loadtest.yaml)가 01~06 다음에 이 파일을 같이 쓴다.
-- 이미 만든 DB(서버 DB, 기존 볼륨)에는 아래 CREATE TABLE을 한 번 직접 실행한다.
-- 공개 주소(/uploads/images/yyyy/MM/uuid.확장자)는 그대로이고, file_key가 그 주소의 yyyy/MM/uuid.확장자 부분이다.
-- TODO(확인 필요): 스키마 담당자 검토 후 기준 스키마(popcorn_schema.sql)와 맞출 것.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

CREATE TABLE IF NOT EXISTS uploaded_image (
  image_id     BIGINT       NOT NULL AUTO_INCREMENT COMMENT '이미지 ID',
  file_key     VARCHAR(64)  NOT NULL COMMENT '공개 주소의 yyyy/MM/uuid.확장자 부분 (서버가 만든 이름)',
  content_type VARCHAR(20)  NOT NULL COMMENT '형식: image/jpeg, image/png, image/webp (파일 앞부분으로 판정)',
  byte_size    INT          NOT NULL COMMENT '파일 크기(바이트), 최대 5MB',
  data         MEDIUMBLOB   NOT NULL COMMENT '이미지 파일 내용',
  uploaded_by  BIGINT       NULL     COMMENT '올린 회원 ID (디스크에서 옮겨 온 이미지는 NULL)',
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '올린 시각',
  PRIMARY KEY (image_id),
  UNIQUE KEY uk_uploaded_image_file_key (file_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='업로드한 이미지 (포스터·대표 이미지·로고·상품·숙소 사진)';
