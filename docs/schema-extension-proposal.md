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

## 기존 테이블 변경 제안 (이 파일에는 넣지 않음)

| 대상 | 제안 | 이유 |
|---|---|---|
| `payment.order_type` (`chk_payment_order_type`) | `ENTRY`, `FUNDING`, `STAY` 추가 | 입장권·펀딩·숙소도 PG 테스트 결제를 쓰려면 필요. 결제 서버(payment-server)도 함께 고쳐야 해서 담당자 결정 필요 |
| `payment_refund.reason` | 펀딩 실패·숙소 취소 사유 추가 | 같은 이유 |

## 확인할 것 (TODO)

1. 회차 단위: 대기열·추첨·그룹 예매를 `event_id` 대신 `event_schedule.schedule_id`로 묶을지.
2. 등급: `seat_grade` / `event_seat_grade_map`을 만들면 `*_grade.price`를 등급 ID로 바꿀지.
3. 대기 매수(`waitlist.qty`)와 구매권 수의 관계: 지금은 좌석 1석당 구매권 1행, 대기 1건에 여러 행 가능.
4. 그룹 예매 1인 1석 가정이 설계서와 맞는지.
5. 펀딩 결제 시점(후원 즉시 결제 vs 마감 후 결제)과 유형 목록.
6. 신고 대상 종류와 처리 상태 이름.
