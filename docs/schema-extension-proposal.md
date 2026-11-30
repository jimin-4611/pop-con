# 확장 기능 스키마 반영 제안 (→ 스키마 담당자)

AGENTS.md 0장 5번(스키마는 담당자 한 명이 바꾼다)에 따라 검토를 요청합니다.

- 파일: [docker/team-dev/mysql/04-extension-schema.sql](../docker/team-dev/mysql/04-extension-schema.sql) (새 테이블 43개)
- **공유 원격 DB(.env `MYSQL_*`)에는 반영하지 않았습니다.** 로컬 docker(team-dev, loadtest)에서 볼륨이 비어 있을 때만 01~03 다음에 실행됩니다.
  이미 만든 볼륨에는 적용되지 않으므로, 쓰려면 볼륨을 지우고 다시 띄우거나 이 파일을 직접 실행해야 합니다.
- 기준 문서(`상세 기능설계서 v1.6`, `popcorn_schema.sql`)가 저장소에 없어서, 사용자 승인 아래 AGENTS.md 9장의 테이블 이름에 맞춰 새로 설계했습니다.
  기준 스키마가 오면 컬럼을 맞춰야 합니다. 추측한 부분은 아래 "확인할 것"에 모았습니다.
- 로컬 MySQL 9.7.2 컨테이너(빈 DB)에 01~04를 순서대로 넣어 오류 없이 만들어지는 것, 모든 컬럼에 주석이 있는 것,
  진행 중 1건 제한(UNIQUE)과 AGENTS.md 4장 ② 재고 차감 SQL이 의도대로 도는 것을 확인했습니다.

## 설계 원칙

| 항목 | 내용 |
|---|---|
| 회차 | 지금 팀 스키마는 행사 1건 = `ticketing` 1건 = 배치도 1개. 좌석 기반 기능(대기열·추첨·그룹 예매)은 `event_id`를 회차로 쓴다. `event_schedule`은 회차 일시 정보용으로 먼저 만들었다 |
| 등급 | `seat_grade`가 없어서 등급(가격대)은 좌석 가격 `layout_seat.price` 값으로 표현 (`waitlist_grade.price`, `lottery_entry_grade.price`) |
| 진행 중 1건 | `active_*` 생성 컬럼 + UNIQUE (03 파일의 `ticket_transfer.active_ticket_id`와 같은 방식). 회원·회차당 대기 1건, 응모 1건, 그룹 예매 1개 (공통 규칙 5) |
| 수량 | `total/sold/held/offered` 컬럼은 4장 ② 조건부 UPDATE로만 바꾼다. CHECK로 `합계 <= total`도 한 번 더 막는다 |
| 구매권·당첨 좌석 | 새 좌석 상태를 만들지 않고 `layout_seat`를 받는 회원의 `HOLD`(만료 = 구매권·결제 기한)로 둔다. 기존 `chk_seat_hold`를 그대로 만족한다 |
| 외래 키 | 파일 맨 끝에서 추가. 생성 컬럼의 바탕 컬럼에 걸린 FK는 MySQL 제약 때문에 `RESTRICT` |

## 1. 회원·티켓북·결산 (파트 1, H)

비밀번호 재설정은 `email_verification.purpose = 'RESET'`, 탈퇴는 `member.status = 'WITHDRAWN'`을 그대로 써서 새 테이블이 없습니다.

| 테이블 | 용도 |
|---|---|
| `member_preference` | 회원이 직접 고른 관심 카테고리·장르·지역 (가입·설정, 추천 초기값) |
| `viewing_record` | 티켓북 관람 기록. 입장 처리된 티켓에서 만들거나(`TICKET`) 직접 추가(`MANUAL`). 별점·메모 |
| `yearly_recap` | 연간 결산 집계 결과(JSON) 캐시와 공유 토큰. 회원·연도당 1건 |

## 2. 행사·탐색·검색 (파트 2, P·C·S)

| 테이블 | 용도 |
|---|---|
| `event_schedule` | 행사 회차(시작·종료 시각, 회차 번호). 지정석이면 `ticketing_id` 연결 |
| `entry_ticket_type` | 입장권(ENTRY) 권종·가격·재고 (`total_qty`, `sold_qty`, `held_qty`, `offered_qty`) |
| `entry_hold` | 입장권 선점·구매 (HOLD → CONFIRMED / RELEASED / EXPIRED / CANCELLED). 결제 주문 ID |
| `review` | 행사 리뷰 (회원·행사당 1건, 별점 1~5, 관리자 숨김) |
| `report` | 신고 (행사·리뷰·펀딩·펀딩 글·숙소 리뷰, 회원·대상당 1건) |
| `member_search_history` | 회원 최근 검색어 (같은 검색어는 시각만 갱신) |
| `search_index_retry` | Elasticsearch 색인 실패 재시도 대기열 |

## 3. 티켓팅 (파트 3, T)

| 테이블 | 용도 |
|---|---|
| `group_booking` | 그룹 예매 세션 (방장, 초대 코드, 정원 4명, 8분 제한) |
| `group_booking_member` | 참여자와 고른 좌석 (1인 1석). 회원·회차당 진행 중 세션 1개 |

## 4. 대기열·추첨 (파트 4, W·L)

| 테이블 | 용도 |
|---|---|
| `waitlist` | 매진 회차 취소표 대기 (신청 순서 = `waitlist_id`). 회원·회차당 1건 |
| `waitlist_grade` | 대기 신청 등급(좌석 가격) 조건. 행이 없으면 모든 등급 |
| `waitlist_offer` | 구매권 (좌석 1석당 1행, 30분). 23~08시 발급 여부(`issued_hour`)로 만료 제재 집계 |
| `lottery` | 추첨 판매 설정 (응모 기간, 추첨 시각, 1인 최대 2매). 회차당 1건 |
| `lottery_entry` | 응모 (APPLIED → WON / LOST → PAID / FORFEITED). 회원·회차당 1건 |
| `lottery_entry_grade` | 응모 희망 등급과 순위 |
| `lottery_win_seat` | 당첨자에게 배정한 좌석 (결제 기한 24시간) |

## 5. 알림·추천·취향 월드컵 (파트 4, N·R)

| 테이블 | 용도 |
|---|---|
| `notification` | 회원 알림함. `NotificationService.notifyAfterCommit`이 커밋 후 저장 (공통 규칙 9) |
| `member_taste` | 행동(찜·예매·관람·월드컵) 기반 취향 점수 |
| `taste_tournament` | 취향 월드컵 한 판 (8강·16강, 우승 행사) |
| `taste_tournament_pick` | 경기별 선택 기록 |
| `taste_tournament_entry` | [R-08] 첫 강 후보 행사와 대진 순서 (notify-recommend 영역 추가분, 04 파일 맨 끝) |

## 6. 확장: 펀딩 (파트 1, F)

| 테이블 | 용도 |
|---|---|
| `funding_type` | 펀딩 유형 코드표 (BUS / AD / GOODS / ETC 기본값 포함) |
| `funding` | 펀딩 본문 (목표·모인 금액, 기간, 심사 상태, 낙관적 락 `version`) |
| `funding_reward` | 리워드와 수량 (`sold_qty`는 조건부 UPDATE) |
| `funding_pledge` | 후원 내역. 결제 주문 ID |
| `funding_bus` | 팬 버스 차량·좌석 (`sold_seats`는 조건부 UPDATE) |
| `funding_ad` | 응원 광고 게재 정보 (펀딩당 1건) |
| `funding_post` | 개설자 소식·응원 댓글 |
| `funding_wish` | 펀딩 찜 |

## 7. 확장: 판매처 (파트 2, E)

| 테이블 | 용도 |
|---|---|
| `seller` | 판매처 (SELLER 관계자 1명당 1곳) |
| `product_link` | 상품 외부 링크 (실제 판매는 외부) |
| `product_link_event` | 상품과 행사 연결 (행사 상세에 표시) |
| `product_click_daily` | 상품 링크 일별 클릭 수 |
| `product_wish` | 상품 찜 |

## 8. 확장: 숙소 (파트 4, B)

| 테이블 | 용도 |
|---|---|
| `stay` | 숙소 (STAY 관계자, 위치, 심사 상태) |
| `stay_image` | 숙소 사진 |
| `room_type` | 객실 유형 (인원, 기본가, 객실 수) |
| `room_inventory` | 객실 유형·날짜별 재고와 가격 (날짜 오름차순으로 조건부 UPDATE) |
| `stay_reservation` | 숙소 예약 (PENDING 동안 재고를 잡고, 취소·만료 시 반환) |
| `stay_reservation_item` | 예약 상세 (객실 유형·날짜별) |
| `stay_review` | 숙소 리뷰 (예약당 1건) |

## [결제] 주문 유형 추가 (04 파일 맨 끝 "[결제] 주문 유형 추가" 구역에 넣음)

| 대상 | 변경 | 이유 |
|---|---|---|
| `payment.order_type` (`chk_payment_order_type`) | `FUNDING`, `STAY`, `ENTRY` 추가. `order_id`는 각각 `funding_pledge.pledge_id`, `stay_reservation.stay_reservation_id`, `entry_hold.hold_id` | 펀딩 후원·숙소 예약·입장권도 예매처럼 결제 서버(payment-server)로 PG 테스트 결제를 한다. 결제 서버가 주문 행에서 금액을 다시 계산하고 본인·결제 대기·기한을 확인한 뒤 승인한다 |
| `payment_outbox.event_type` | 주석에 `FUNDING_PAYMENT_RESULT`, `STAY_PAYMENT_RESULT`, `ENTRY_PAYMENT_RESULT` 추가 (CHECK 없음) | `uk_outbox_order_type (order_id, event_type)`이라 주문 종류마다 종류 값이 달라야 같은 ID의 예매·후원 결과가 겹치지 않는다 |
| `payment_refund.reason` (`chk_refund_reason`) | `FUNDING_FAIL`(펀딩 실패·취소, 버스 운행 취소), `ORDER_VOID`(승인됐지만 주문을 확정하지 못한 결제) 추가. 후원·숙소 예약 취소는 기존 `CANCEL` | 결제 서버 환불 처리기(RefundProcessor)가 그대로 PG 취소를 한다. 이 주문들의 환불 행은 `reservation_id`·`transfer_id`를 비운다 |

이미 만든 로컬 볼륨에는 이 구역의 ALTER를 직접 실행해야 한다.

## 기존 테이블 컬럼 추가 (04 파일 맨 끝에 넣음)

| 대상 | 변경 | 이유 |
|---|---|---|
| `seat_layout.editor_draft` | `JSON NULL` 컬럼 추가 ([P-03] 구역의 `ALTER TABLE`) | 등록한 티켓팅 수정 화면에서 좌석 배치 편집기 상태(구역·등급·시설)를 그대로 다시 열기 위해. 판매 좌석의 기준은 계속 `layout_seat`·`layout_object`이고 서버는 이 값을 좌석으로 믿지 않는다. 컬럼 전에 만든 배치도는 NULL이라 수정 화면에서 배치를 새로 만들어야 한다. 이미 만든 로컬 볼륨에는 이 ALTER를 직접 실행해야 한다 |

## [P][T] 회차별 판매 (04 파일 맨 끝 "[P][T] 회차별 판매" 구역에 넣음)

| 대상 | 변경 | 이유 |
|---|---|---|
| `event.parent_event_id` | `BIGINT NULL` 컬럼, `idx_event_parent (parent_event_id, status)`, `fk_event_parent` (→ `event.event_id`, RESTRICT) 추가 | 지정석 행사의 회차마다 숨은 행사·티켓팅·배치도를 하나씩 둔다. 1회차가 대표 행사(NULL)이고 2회차부터 대표 행사 ID를 가진다. 선점·매수 제한·대기열·추첨·그룹 예매·양도·티켓이 지금처럼 `event_id`(= 회차)로 동작한다. NULL이 아닌 행사는 목록·검색·추천·찜에 나오지 않는다 |
| `event_schedule` | `uk_event_schedule_ticketing (ticketing_id)` 추가, 같은 컬럼의 일반 인덱스 `idx_event_schedule_ticketing` 삭제 | 티켓팅 1건은 회차 1개만 판다. `event_schedule.event_id`는 항상 대표 행사, `ticketing_id`는 그 회차의 티켓팅이다 |

TODO(확인 필요): 기능설계서는 회차별 좌석을 `schedule_seat`로 설계했다. 사용자 승인 아래 회차별 숨은 행사로 대신했으니 스키마 담당자가 확인한다. 예전 단일 공연(회차 행 없음)은 백필 없이 그대로 동작한다. 이미 만든 로컬 볼륨에는 이 구역의 ALTER를 직접 실행해야 한다.

## [공통] 성능 인덱스 (04 파일 맨 끝 "[공통] 성능 인덱스" 구역에 넣음)

| 대상 | 변경 | 이유 |
|---|---|---|
| `event` | `CREATE INDEX idx_event_updated ON event (updated_at, event_id)` | 검색 색인 델타 동기화(`SearchEventMapper.findChangedIndexRows`)가 30초마다 `updated_at > ? ORDER BY updated_at, event_id`로 읽는다. 인덱스가 없으면 수집 행사까지 포함한 event 전체를 읽고 정렬한다(EXPLAIN: Table scan + Sort). 인덱스를 두면 범위 스캔만 한다. 이미 만든 로컬 볼륨에는 직접 실행해야 한다 |

## 확인할 것 (TODO)

1. 회차 단위: 대기열·추첨·그룹 예매를 `event_id` 대신 `event_schedule.schedule_id`로 묶을지.
2. 등급: `seat_grade` / `event_seat_grade_map`을 만들면 `*_grade.price`를 등급 ID로 바꿀지.
3. 대기 매수(`waitlist.qty`)와 구매권 수의 관계: 지금은 좌석 1석당 구매권 1행, 대기 1건에 여러 행 가능.
4. 그룹 예매 1인 1석 가정이 설계서와 맞는지.
5. 펀딩 결제 시점(후원 즉시 결제 vs 마감 후 결제)과 유형 목록.
6. 신고 대상 종류와 처리 상태 이름.
