# 티켓팅 스키마 반영 제안 (파트 3 → 스키마 담당자)

예매 후 기능(T-07 결제, T-09 예매 내역, T-10 취소, T-16 QR·검표, T-21 양도)에 필요한 테이블·컬럼입니다.
지금은 **부하 테스트 환경 전용 SQL**에만 있고, 팀 기준 스키마(`docker/team-dev/mysql/01-schema.sql`)에는 넣지 않았습니다.
AGENTS.md 0장 5번(스키마는 담당자 한 명이 바꾼다)에 따라 검토를 요청합니다.

| 파일 | 내용 |
|---|---|
| [docker/loadtest/mysql/03-payment.sql](../docker/loadtest/mysql/03-payment.sql) | `payment`, `payment_outbox` |
| [docker/loadtest/mysql/05-ticketing-after-sale.sql](../docker/loadtest/mysql/05-ticketing-after-sale.sql) | `ticket`, `ticket_transfer`, `payment_refund`, `ticketing`·`payment` 컬럼 추가 |

## 1. `ticketing`에 공연 시각 2개

| 컬럼 | 이유 |
|---|---|
| `show_starts_at DATETIME NULL` | 취소 기한(시작 24시간 전), 양도 마감(3시간 전), 검표 시작(2시간 전) 판단. 지금 `event`에는 날짜(`start_date`)만 있다 |
| `show_ends_at DATETIME NULL` | 검표 종료 시각 |

값이 없으면 코드에서 `start_date` 0시 / `end_date` 다음날 0시로 본다. 설계서의 회차(`event_schedule`)가 생기면 그쪽 시작·종료 시각으로 옮기면 된다.

## 2. `payment` (결제 승인 기록, 주문당 1건)

- `order_type` (`RESERVATION` / `TRANSFER`) + `order_id` 유일. 양도 결제도 같은 테이블에 넣어서 PG 연동·재확인·환불을 한 곳에서 한다.
- `status`: `REQUESTED`(PG 요청 전·중) / `UNKNOWN`(PG 응답 불명) / `APPROVED` / `FAILED`. 결과가 불명확한 동안 좌석을 재판매하지 않는 근거가 된다.

## 3. `payment_outbox` (트랜잭셔널 아웃박스)

결제 결과와 같은 트랜잭션에 "보낼 메시지"를 남기고, 발행기가 RabbitMQ 확인을 받은 뒤 `PUBLISHED`로 바꾼다.

## 4. `ticket` (좌석별 모바일 티켓)

| 컬럼 | 이유 |
|---|---|
| `reservation_item_id` UNIQUE | 좌석별 예매 1건 = 티켓 1장. 같은 확정이 두 번 와도 한 장만 |
| `member_id` | 현재 소유자 (양도하면 새 티켓을 만들고 기존은 `VOID`) |
| `status` | `ISSUED` / `TRANSFERRING`(QR 사용 불가) / `USED` / `VOID` |
| `qr_secret` | 30초 회전 QR의 HMAC 비밀키. 화면에 보내지 않는다 |
| `received_by_transfer` | 양도받은 티켓은 다시 양도 불가 (티켓당 1회) |

설계서 기준 스키마의 `ticket`과 이름이 같으면 컬럼을 맞춰 주세요.

## 5. `ticket_transfer` (정가 지정 양도)

- `active_ticket_id`(생성 컬럼) UNIQUE로 **티켓당 진행 중 양도 1건**을 DB가 보장한다.
- `status`: `PENDING` / `PAYING` / `COMPLETED` / `DECLINED` / `CANCELLED` / `EXPIRED` / `FAILED`
- 성사되면 `new_reservation_id`, `new_ticket_id`를 남긴다 (받은 사람이 나중에 취소할 때 양도 결제를 찾는 데 쓴다).

## 6. `payment_refund` (환불 요청·처리)

예매 취소·양도와 **같은 트랜잭션**에 `REQUESTED`로 넣고, 결제 서버가 건별로 PG 부분 취소 후 `DONE`으로 바꾼다.
실패하면 `attempt_count`를 올리고 다음에 다시 한다 (T-22 "건별 처리, 실패 건은 재시도"와 같은 방식).

## 7. 정해야 할 것

1. 취소 수수료 구간 (설계서 11장 미결정 #3). 지금은 `Policy.CANCEL_FEE_PERCENT_AFTER_BOOKING_DAY = 0`.
2. 좌석 상태 위치: 지금 팀 스키마는 `layout_seat.status`(배치도 단위)다. 설계서의 회차별 `schedule_seat`로 갈지.
3. `reservation_item.status`에 `TRANSFERRED`를 둘지. 지금은 양도된 좌석을 `CANCELLED` + `ticket_transfer.COMPLETED`로 표현한다.
