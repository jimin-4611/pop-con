# AGENTS.md — AI 작업 가이드 (팝콘 POP-CON)

이 파일은 이 저장소에서 코드를 작성하는 **AI 도우미**(Claude, ChatGPT, Copilot, Cursor, Codex 등)를 위한 규칙입니다.
팀원 4명이 각자 AI를 써서 개발하므로, 모든 AI가 같은 규칙으로 코드를 만들어야 합니다. 작업을 시작하기 전에 이 파일 전체를 읽으세요.

프로젝트 소개는 [README.md](README.md)를 보세요.

---

## 0. 가장 중요한 규칙

1. **기준 문서가 우선이다.** 기능 동작은 `상세 기능설계서 v1.6`, 테이블 구조는 `popcorn_schema.sql`이 기준이다. 문서와 다르게 만들어야 하면 먼저 사람에게 묻는다. 추측으로 컬럼·테이블·정책값·URL을 새로 만들지 않는다.
2. **기능 ID를 쓴다.** 모든 기능에는 `M-01`, `T-06`, `W-03` 같은 ID가 있다. 커밋 메시지, 주석, PR 제목에 기능 ID를 적는다.
3. **DB 접근은 MyBatis와 JPA를 함께 쓴다.** 동시성 SQL(4장)과 복잡한 조회는 MyBatis, 단순 등록·수정은 JPA를 쓸 수 있다. JPA로 테이블을 만들거나 바꾸지 않는다 (3장).
4. **요청받은 파트 밖의 파일은 고치지 않는다.** 공통 코드(공통 DTO, 설정, 보안 설정, 스키마)를 바꿔야 하면 바꾸기 전에 사람에게 알리고, 커밋 메시지에 이유를 남긴다.
5. **스키마(DDL)는 직접 바꾸지 않는다.** 컬럼이 필요하면 사람에게 제안만 한다. 스키마 변경은 담당자 한 명이 한다.
6. **재고·좌석을 "조회 → 자바에서 계산 → 저장"하지 않는다.** 반드시 4장의 동시성 SQL 패턴을 쓴다.
7. **모르면 지어내지 않는다.** `// TODO(확인 필요): ...` 주석을 남기거나 사람에게 묻는다.
8. **비밀값을 커밋하지 않는다.** DB 비밀번호, API 키, SMTP 비밀번호는 로컬 설정 파일이나 환경변수에만 둔다.

---

## 1. 기술 스택

| 영역 | 기술 |
|---|---|
| 백엔드 | Java, Spring Boot, Spring Security (폼 로그인 + 세션) |
| 화면 | 서버 렌더링 위주 (템플릿 엔진: `TODO(확인 필요)`) |
| DB | MySQL 8.0 (InnoDB, utf8mb4, `Asia/Seoul`) |
| DB 접근 | **MyBatis + JPA** (Spring Data JPA, Hibernate) |
| 캐시·실시간 | Redis |
| 실시간 통신 | WebSocket (STOMP), SSE |
| 검색 | Elasticsearch + nori |
| 메일 | Gmail SMTP |
| 부하 테스트 | k6 |
| 개발 환경 | Docker Compose (MySQL, Redis, Elasticsearch) |

빌드 도구, Java·Spring Boot 버전, 기본 패키지명은 아직 미정이다. 이미 있는 빌드 파일(`build.gradle`/`pom.xml`)을 따르고, 없으면 사람에게 묻는다.

---

## 2. 폴더 구조와 이름 규칙

```
src/main/java/<기본패키지>/
  <도메인>/controller/   요청 처리. 비즈니스 로직 넣지 않음
  <도메인>/service/      비즈니스 로직. @Transactional은 여기에만
  <도메인>/mapper/       MyBatis Mapper 인터페이스
  <도메인>/repository/   JPA Repository (Spring Data 인터페이스 또는 EntityManager 사용 클래스)
  <도메인>/domain/       테이블과 1:1 대응 객체 (JPA 엔티티 포함)
  <도메인>/dto/          요청/응답 객체
src/main/resources/
  mapper/<도메인>/*.xml  Mapper 인터페이스와 같은 이름
sql/popcorn_schema.sql   DDL 기준 파일
docs/                    설계서
```

- 컬럼은 `snake_case`, 자바 필드는 `camelCase` (`map-underscore-to-camel-case=true`).
- Mapper 인터페이스 1개 = XML 1개, 이름 같게.
- 기본 메서드 이름: `findById`, `findAll`, `insert`, `update`, `deleteById`.
- 목록 페이징은 공통 페이징 DTO(요청: `page`, `size` / 응답: 목록, 전체 건수, 페이지 정보)를 재사용한다. 새로 만들지 않는다.
- 정책값(시간, 매수 등)은 코드에 숫자로 박지 않고 설정값·상수 한곳에 모은다.

---

## 3. MyBatis·JPA·트랜잭션 규칙

**어느 쪽을 쓰나**

| MyBatis | JPA |
|---|---|
| 4장 동시성 패턴 (선점·재고 차감·낙관적 락) | 엔티티 하나 또는 부모·자식 묶음을 등록·수정 (예: 행사·배치도 등록) |
| 여러 테이블 조인, 통계, 목록·검색 조회 | 단건 조회 후 단순 수정 |
| 회차 단위 대량 조회 (좌석 현황 등) | |

- 기존 기능을 다른 기술로 옮기지 않는다. 옮겨야 하면 사람에게 먼저 묻는다.
- TODO(확인 필요): 도메인(파트)별로 어느 쪽을 기본으로 쓸지 팀 결정이 있으면 이 표에 적는다.

**MyBatis**
- 값 바인딩은 **무조건 `#{}`**. `${}`는 SQL Injection 위험 때문에 금지. 정렬 컬럼처럼 꼭 필요하면 허용 목록으로 검증한 값만 넣는다.
- 좌석 선택 화면처럼 많은 행이 필요한 곳은 회차 단위로 한 번에 조회한다 (행마다 쿼리 금지).

**JPA**
- `spring.jpa.hibernate.ddl-auto`는 **`none`으로 둔다.** 테이블은 DDL 파일(`popcorn_schema.sql`, `docker/team-dev/mysql/*.sql`)로만 만든다. JPA가 테이블을 자동으로 만들어 주지 않으므로, 엔티티를 추가하면 DDL 반영을 사람에게 요청한다 (0장 5번).
- 엔티티는 DDL의 테이블·컬럼 이름을 그대로 매핑한다 (`@Table(name = "...")`, 필요하면 `@Column(name = "...")`). 없는 컬럼을 엔티티에 만들지 않는다.
- 재고·좌석 수량을 엔티티로 읽어 자바에서 바꾸고 저장하지 않는다 (변경 감지로 저장되는 것도 포함). 0장 6번 위반이다. 수량·상태 변경은 4장 SQL로 한다.
- 낙관적 락이 필요한 엔티티는 `version` 컬럼에 `@Version`을 붙인다. 4장 ③과 같은 효과다.
- `open-in-view`는 `false`. 화면에 필요한 값은 Service 안에서 다 읽어 DTO로 바꿔 넘긴다 (엔티티를 Controller 응답으로 그대로 내보내지 않는다).
- 연관관계는 기본 `LAZY`. 목록 조회에서 N+1이 생기면 MyBatis 조회로 바꾼다.

**함께 쓸 때 (트랜잭션)**
- `@Transactional`은 **Service 메서드에만** 붙인다. Mapper·Repository·Controller에는 붙이지 않는다.
- MyBatis와 JPA는 같은 DataSource·같은 트랜잭션을 쓴다. 한 Service 메서드 안에서 둘을 섞어도 함께 커밋·롤백된다.
- JPA로 저장·수정한 내용은 바로 DB에 나가지 않는다. 같은 트랜잭션에서 이어서 MyBatis로 그 데이터를 읽으려면 먼저 `entityManager.flush()`를 호출한다.
- 반대로 MyBatis로 바꾼 행을 같은 트랜잭션의 JPA 엔티티가 이미 들고 있으면 옛 값이 보인다. 그 엔티티는 다시 읽거나(`refresh`) 섞어 쓰지 않는다.

**공통**
- 실행 SQL이 콘솔 로그에 보이게 설정한다 (MyBatis 로그, JPA는 `org.hibernate.SQL` 로그).

---

## 4. 동시성 SQL 패턴 (반드시 이 모양으로)

**① 좌석 선점 — 비관적 락**
```sql
SELECT id, status, hold_member_id, hold_expires_at
  FROM schedule_seat
 WHERE id IN (...)
 FOR UPDATE
```

**② 수량 차감 (입장권·펀딩 리워드·버스 좌석·숙소 재고) — 조건부 UPDATE 한 번**
```sql
UPDATE entry_ticket_type
   SET sold_qty = sold_qty + #{qty}
 WHERE id = #{id}
   AND sold_qty + held_qty + offered_qty + #{qty} <= total_qty
```
반환된 행 수가 0이면 재고 부족으로 처리한다.

**③ 동시 수정 방지 (배치도, 행사 정보) — 낙관적 락**
```sql
UPDATE seat_layout
   SET name = #{name}, version = version + 1
 WHERE id = #{id} AND version = #{version}
```
반환된 행 수가 0이면 다른 사람이 먼저 수정한 것. 다시 불러오게 한다.

- 여러 행을 잠글 때는 항상 같은 순서(ID 오름차순, 숙소는 날짜 오름차순)로 잠근다 (교착 상태 방지).
- 스탠딩 빈자리 고르기는 `FOR UPDATE SKIP LOCKED`.
- 동시성 코드는 테스트를 같이 만든다: 동시 요청 100건 중 정확히 재고만큼만 성공해야 한다.

---

## 5. 공통 규칙 (개별 기능 설명보다 우선)

1. **시간 기준**: 모든 시각 판단은 서버 시각(`Asia/Seoul`). 화면 카운트다운은 서버가 준 만료 시각 기준.
2. **좌석 반환**: 좌석이 어떤 이유로든 반환되면(예매 취소, 선점 만료·포기, 구매권 만료·포기, 그룹 예매 실패), 그 회차에 대기자(`WAITING`)가 있으면 반드시 대기열 배정(W-03)을 먼저 거친다. 맞는 대기자가 없는 좌석만 `AVAILABLE`.
3. **매진 판정**: 등급(권종) 단위로 `AVAILABLE` 0석 **그리고** `HOLD` 0석일 때만 매진. 선점 중 좌석이 있으면 "결제 진행 중 n석"으로 표시하고 대기 신청은 받지 않는다.
4. **보유 매수**: 매수 제한은 한 회차에서 (확정 + 선점 + 구매권 + 그룹 예매 선택 + 수락 대기 중 양도)의 합으로 검사한다. 대기·응모 매수는 (한도 − 보유 매수) 이내.
5. **회차당 진행 건수**: 한 회원은 한 회차에 대기 1건, 응모 1건, 그룹 예매 세션 1개만. 대기 중인 회차를 직접 예매하면 대기는 자동 취소.
6. **판매 방식**: 추첨 회차에서는 대기실과 그룹 예매를 쓰지 않는다. 그룹 예매는 선착순 지정석 회차에서만.
7. **판매 종료**: 판매 종료 시각이 되면 신규 선점·대기 신청·구매권 발급 중지. 남은 대기는 `CLOSED`.
8. **기준 데이터는 DB**: Redis는 빠른 판정용. DB 커밋이 끝난 뒤 Redis를 갱신한다. 둘이 다르면 DB가 맞다.
9. **알림은 커밋 후에**: 롤백된 일에 대한 알림이 나가지 않게 한다.

---

## 6. 용어 (섞어 쓰지 말 것)

| 용어 | 코드 | 뜻 |
|---|---|---|
| 선점 | `HOLD` | 결제 전에 좌석을 잠시 잡아 두는 것 |
| 구매권 | `OFFER` | 대기열·추첨으로 특정 좌석을 살 권리를 받은 상태 |
| 대기실 | T-18 | **예매 오픈 때** 접속 순서를 세우는 줄 |
| 대기열 | W | **매진된 회차의 취소표**를 기다리는 줄 |
| 응모 | L | 추첨 회차에 참가 신청하는 것 |
| 반환 | | 좌석이 다시 팔 수 있는 상태로 돌아오는 것 |
| 매진 | | 해당 등급에 선택 가능한 좌석도, 선점 중인 좌석도 없는 상태 |

"대기실"과 "대기열"은 다른 기능이다. 클래스·변수 이름도 구분한다 (예: `waitingRoom` vs `waitlist`).

---

## 7. 권한과 행사 모델

| 역할 | 권한 코드 | 접근 경로 |
|---|---|---|
| 비회원 | – | `/`, `/events/**` |
| 유저 | `ROLE_USER` | `/my/**`, `/booking/**` |
| 관계자 | `ROLE_PARTNER` | `/partner/**` (유형 `ORGANIZER` / `STAY` / `SELLER`, 복수 가능) |
| 관리자 | `ROLE_ADMIN` | `/admin/**` |

- 관계자는 자기 행사만 수정한다. **소유자 검증은 서비스 계층에서** 한다.
- 관계자는 자기 행사에 예매·대기·응모할 수 없다.
- 정지(`SUSPENDED`) 계정: 로그인은 되지만 기존 예매 조회·티켓 표시·취소만 가능.
- 금액·권한·소유자는 항상 서버에서 다시 검증한다. 화면에서 넘어온 가격을 믿지 않는다.

행사 분류 (세 축은 서로 독립):
- 카테고리: `PERFORMANCE` `MOVIE` `EXHIBITION` `POPUP` `COLLAB_CAFE` `FESTIVAL`
- 판매 유형: `SEAT`(지정석) `ENTRY`(입장권) `INFO`(정보만, 외부 링크)
- 출처: `INTERNAL`(승인 필요) `API` `CRAWL` (`API`/`CRAWL`은 기본 `INFO`)
- 상태: `DRAFT` → `PENDING` → `APPROVED` → `ENDED`, 분기 `REJECTED` `HIDDEN` `SUSPENDED`

---

## 8. 정책값

전체 목록은 기능설계서 9장. 자주 쓰는 값:

| 항목 | 값 |
|---|---|
| 좌석 선점 유지 | 5분 |
| 결제 제한 시간 | 3분 (결제 시작 시 선점 1회 연장) |
| 구매권 유효 시간 | 30분 (좌석 배정 후부터) |
| 회차당 1인 최대 매수 | 4매 (행사별 1~4) |
| 선점 요청 제한 | 10초에 5회 |
| 로그인 실패 잠금 | 5회 실패 시 10분 |
| 취소 가능 기한 | 회차 시작 24시간 전 (이후는 양도만) |
| 이메일 인증·재설정 링크 | 30분 |
| 대기실 진입 시작 / 입장 허용 유효 / 이탈 판정 | 오픈 10분 전 / 10분 / 신호 45초 없음 |
| 그룹 예매 정원 / 선점·결제 제한 | 4명 / 8분 |
| QR 갱신 주기 | 30초 |
| 양도 제한 | 티켓당 1회, 회차 시작 3시간 전까지 |
| 추첨 응모 매수 / 당첨 결제 기한 | 1~2매 / 24시간 |
| 구매권 만료 제재 | 30일 내 15회 만료 시 7일 제한 (23~08시 발급분 제외) |
| 추천 대상 기간 / 코스 추천 반경 / 발견 슬롯 | 14일 / 2km / 5개당 1개 |

---

## 9. 데이터베이스

- 기준: `popcorn_schema.sql` (MySQL 8.0, 테이블 86개). 외래 키는 파일 맨 끝에서 추가한다.
- 모든 컬럼에 한글 `COMMENT`가 있다. 컬럼 의미는 DDL 주석을 먼저 확인한다.
- 테이블·컬럼 이름은 DDL에 있는 그대로 쓴다. 없는 이름을 만들지 않는다.

| 영역 | 테이블 |
|---|---|
| 회원 | `member` `member_social` `email_verification` `member_preference` `member_availability` `partner_request` `partner_request_type` `member_partner_type` `member_suspension` |
| 모임·기록 | `gathering` `gathering_candidate` `gathering_member` `gathering_availability` `gathering_vote` `viewing_record` `yearly_recap` |
| 행사 | `region` `genre` `venue` `event` `event_source_map` `event_schedule` `event_operating_hour` `event_link` `event_tag` `event_stat_daily` `wishlist` `review` `report` |
| 수집·검색 | `collect_source` `collect_log` `raw_event` `category_mapping` `merge_candidate` `search_index_retry` `member_search_history` |
| 좌석 | `seat_layout` `layout_section` `layout_seat` `layout_object` `seat_grade` `event_seat_grade_map` `schedule_seat` `entry_ticket_type` `entry_hold` |
| 예매·결제 | `reservation` `reservation_item` `payment` `payment_refund` `payment_reconcile` `ticket` `ticket_transfer` `group_booking` `group_booking_member` |
| 대기열·추첨 | `waitlist` `waitlist_grade` `waitlist_offer` `lottery` `lottery_entry` `lottery_entry_grade` `lottery_win_seat` |
| 추천·알림 | `member_taste` `taste_tournament` `taste_tournament_pick` `notification` `mail_outbox` |
| 확장: 펀딩 | `funding_type` `funding` `funding_reward` `funding_pledge` `funding_bus` `funding_ad` `funding_post` `funding_wish` |
| 확장: 판매처 | `seller` `product_link` `product_link_event` `product_click_daily` `product_wish` |
| 확장: 숙소 | `stay` `stay_image` `room_type` `room_inventory` `stay_reservation` `stay_reservation_item` `stay_review` |

---

## 10. 파트와 기능 ID

| 파트 | 범위 | 접두어 |
|---|---|---|
| 1 | 회원·권한·관리자, 모임, 티켓북·결산, 펀딩(확장) | `M` `A` `G` `H` `F` |
| 2 | 행사 등록, 탐색, 수집, 검색, 판매처(확장) | `P` `C` `D` `S` `E` |
| 3 | 티켓팅 (배치도, 선점, 결제, 예매, 대기실, 그룹 예매, QR, 양도) | `T` |
| 4 | 대기열, 추천, 알림, 추첨, 취향 월드컵, 숙소(확장) | `W` `R` `N` `L` `B` |

기능 상세가 필요하면 사람에게 해당 기능 ID의 설계서 내용을 요청한다.

---

## 11. Git 규칙

- `main`에 직접 커밋·푸시하지 않는다. 브랜치: `feature/<기능ID>-<짧은설명>` (예: `feature/T-06-seat-hold`)
- 커밋 메시지: `[기능ID] 무엇을 했는지` (예: `[W-03] 취소 좌석 대기열 배정 구현`)
- 사람이 요청하지 않으면 커밋·푸시하지 않는다.
- 작업이 끝나면 무엇을 바꿨는지, 무엇을 확인하지 못했는지 사람에게 알린다.

---

## 12. 만들지 않는 것 (범위 밖)

- 실제 결제 (PG **테스트 모드**까지만)
- 정산·세금 처리 (매출 집계까지만)
- 휴대폰 본인인증 (이메일 인증만)
