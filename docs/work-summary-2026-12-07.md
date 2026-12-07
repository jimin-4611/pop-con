# 작업 정리: 점검·수정·블랙박스 테스트, 알림 기능, 관리자 시스템 상태 (2026-12-07)

이 문서는 2026-12-05부터 12-07까지 한 작업, 작업 순서도, 알림 기능의 동작 원리, 관리자 콘솔 '시스템 상태'의 구현을 정리합니다.

- 모든 변경은 `minsu_dev` 브랜치 작업 트리에 있고 **아직 커밋하지 않았습니다**.
- 시스템 화면은 **관리자 콘솔**(`/admin`, `AdminConsole` → '시스템' 메뉴)에 있습니다. 관계자 콘솔(`PartnerConsole`)에는 시스템 메뉴가 없습니다.
- 코드 위치는 현재 작업 트리 기준이고, 줄 번호는 이후 수정으로 바뀔 수 있습니다.

---

## 1. 지금까지 한 작업

| 순서 | 날짜 | 작업 | 결과 |
|---|---|---|---|
| 1 | 12-05 | **전체 코드 점검.** 7개 영역(티켓팅·결제, 입장권·대기열·추첨, 회원·공통, 행사·검색, 펀딩·숙소·추천, 결제 서버, 프론트)을 읽기 전용으로 점검 | [code-audit-2026-12-05.md](audit/code-audit-2026-12-05.md) 작성 |
| 2 | 12-05 | **High 5건 수정.** PAY-12(토스 4xx 처리), PAY-13(결제 거절 통지), WL-1(구매권 만료 경합), ES-6(검색 엔진 전환), FE-3(추첨 결제 화면) | 메인 820건, 결제 서버 60건 테스트 통과 |
| 3 | 12-05 | **Medium·Low 수정.** 영역별 에이전트가 각자 고친 뒤 하나로 모음 | 메인 913건, 결제 서버 80건 통과, 프론트 빌드 통과 |
| 4 | 12-05~06 | **브라우저 확인과 남은 문제 수정.** 로컬 스택에서 화면 흐름 확인 후 수정 에이전트 6개 배치 | 스택에서 버그 2건을 더 찾아 고침 (아래 표) |
| 5 | 12-06 | 총 코드 줄 수 집계 | 117,030줄 (Markdown 제외) |
| 6 | 12-06 | 기본 스택 실행 | `compose.yaml`, http://127.0.0.1:8080, 팀 DB `popcon_test` |
| 7 | 12-07 | **블랙박스 테스트.** 테스터 6개 영역 (BBA 회원·인증, BBB 행사·검색·리뷰, BBC 좌석 예매, BBD 입장권·펀딩·숙소·판매처·추첨·대기열, BBE 관계자·관리자, BBF 브라우저 화면) | 발견 86건 (Medium 약 10건, 나머지 Low) |
| 8 | 12-07 | **수정 1차.** 영역별 에이전트 7개(FX1~FX7)가 각자 워크트리에서 수정 | 충돌 없이 병합, 1030건 통과 |
| 9 | 12-07 | **수정 2차.** 사용자가 결정한 기능 2개(관계자 추가 신청, 승인된 숙소 수정 시 재심사)와 그룹 사이 남은 일 11개 | 병합 후 **1072건, 실패 0** |
| 10 | 12-07 | **스택 재빌드와 재시험.** HTTP 20개 항목, 브라우저 확인 | 모두 통과, 서버 오류·교착 0건 |

**4단계에서 실제 스택을 띄워 찾은 버그 2건**

| 증상 | 원인 | 수정 |
|---|---|---|
| 메인 앱이 뜨지 않음 | `DockerEngineClient`에 생성자가 2개인데 어느 것을 쓸지 지정이 없음 | 쓸 생성자에 `@Autowired` |
| 결제 DLQ 메시지가 영영 처리되지 않음 | 발행 확인(publisher confirms)이 켜진 채널에 `txSelect`를 걸어 "cannot switch from tx to confirm mode" | 캐시를 거치지 않는 원래 연결에서 트랜잭션 전용 채널을 따로 열어 씀 (`PaymentRequestDeadLetterHandler`, `PaymentResultDeadLetterRedriver`) |

**12-07 블랙박스 수정의 주요 항목** (전체 표는 감사 문서 부록에 있습니다)

- **IP 위조 차단.** `X-Forwarded-For` 위조로 로그인 IP 제한과 상품 클릭 중복 제거를 우회할 수 있었습니다. 이제 기본값은 프록시를 믿지 않고, NGINX 구성만 `POPCON_TRUSTED_PROXIES`를 씁니다.
- **빈 좌석 목록 취소.** 빈 목록으로 취소하면 예매 전체가 취소·환불됐습니다. 이제 400을 돌려줍니다.
- **선점 이어서 결제.** 결제 화면을 떠나면 내 선점을 이어서 결제할 수 없었습니다. 내 선점 조회·포기 API와 화면을 추가했습니다.
- **첫 로드 요청 수.** 첫 화면에서 전체 행사 26페이지를 받던 것을 2건으로 줄였습니다.
- **오류 응답 형식.** /api 오류 본문을 `{message}`로 통일하고, 범위 밖 연도로 나던 500을 400으로 바꿨습니다.
- **리뷰·검색.** 리뷰 작성 시점, 신고된 리뷰 재게시, 최근 검색어 교착을 고쳤습니다.
- **수량 정합성.** 객실 재고 상한, 환불 수량 반환, 선점 중 매진 표시를 고쳤습니다.

---

## 2. 작업 순서도

```mermaid
flowchart TD
    A[전체 코드 점검<br/>7개 영역 읽기 전용] --> B[감사 문서 작성<br/>High · Medium · Low 분류]
    B --> C[High 5건 수정<br/>건별 에이전트]
    C --> D[Medium·Low 수정<br/>영역별 에이전트]
    D --> E[테스트 모음 실행<br/>913건 · 결제 80건]
    E --> F[로컬 스택 브라우저 확인]
    F --> G{스택에서 새 버그?}
    G -- 있음 --> H[DockerEngineClient 생성자<br/>DLQ tx/confirm 충돌 수정]
    H --> I[기본 스택 실행 8080 + 팀 DB]
    G -- 없음 --> I
    I --> J[블랙박스 테스터 6개 병렬]
    J --> K[발견 86건 분류<br/>버그 · 정책 결정 · 환경]
    K --> L[사용자 결정 받기<br/>IP 제한 · 관계자 신청 · 숙소 재심사]
    K --> M[수정 1차 FX1~FX7<br/>영역별 워크트리]
    M --> N[통합 워크트리에서 병합<br/>git apply --3way]
    L --> O[수정 2차 R2A · R2B · R2C]
    N --> O
    O --> P[전체 테스트 1072건 · tsc · vite build]
    P --> Q[메인 작업 트리에 적용]
    Q --> R[스택 재빌드]
    R --> S[블랙박스 재시험<br/>HTTP 20개 · 브라우저]
    S --> T[감사 문서 부록 · 보고]
```

**병합 방식**

- 메인 작업 트리에는 커밋하지 않은 큰 변경이 있습니다. 그래서 그 상태를 기준 패치로 만들어 각 워크트리에 먼저 깔고, 에이전트는 그 위에서만 수정했습니다.
- 에이전트의 변경을 통합 워크트리에서 차례로 `git apply --3way`로 합쳤습니다.
- 테스트를 통과한 뒤에 메인 작업 트리에 한 번에 적용했습니다.

---

## 3. 알림 기능 (N): 원리와 작용

### 3-1. 한 줄 요약

- 일이 **DB에 커밋된 뒤에만** 알림 행을 만듭니다(공통 규칙 5-9).
- 실시간 채널(SSE)에는 **안 읽은 수만** 보냅니다. 내용은 화면이 종을 열 때 API로 가져옵니다.
- 서버가 여러 대이면 Redis pub/sub으로 "이 회원의 수가 바뀌었다"를 모든 서버에 알립니다.

### 3-2. 데이터

**`notification` 테이블** (`docker/team-dev/mysql/04-extension-schema.sql:372-384`)

| 컬럼 | 뜻 |
|---|---|
| `member_id` | 받는 회원. 탈퇴하면 함께 삭제 (`ON DELETE CASCADE`) |
| `type` | 알림 유형 (아래 표) |
| `title` / `body` | 100자 / 500자 |
| `link_url` | 누르면 이동할 사이트 안 경로. 예: `/popspot/?tab=my-tickets` |
| `read_at` | **NULL이면 안 읽음.** 읽음 플래그 대신 읽은 시각을 둠 |
| `created_at` | 생성 시각 |

인덱스는 두 개입니다. `(member_id, notification_id)`는 목록 조회용이고, `(member_id, read_at)`은 안 읽은 수(배지) 조회용입니다.

**알림 유형** (`notification/domain/NotificationType.java`)

| 코드 | 언제 |
|---|---|
| `BOOKING_CONFIRMED` / `BOOKING_CANCELLED` | 예매 확정 / 예매·입장권 취소 |
| `TICKET_TRANSFER` | 양도 요청·거절·완료 |
| `WAITLIST_OFFER` | 취소표 구매권 배정·만료 |
| `LOTTERY_RESULT` | 추첨 당첨·낙첨, 당첨 결제 기한 초과 |
| `GROUP_BOOKING` | 그룹 예매 |
| `FUNDING` / `STAY` | 펀딩 / 숙소 |
| `PARTNER_REQUEST` / `EVENT_REVIEW` | 관계자 신청 결과 / 행사 심사 결과 |
| `SYSTEM` | 그 밖의 알림 |

### 3-3. 알림을 만드는 원리: "커밋 후에"

진입점은 `NotificationService.notifyAfterCommit(memberId, type, title, body, linkUrl)`입니다.

1. 지금 트랜잭션이 있으면 `TransactionSynchronizationManager`에 **afterCommit 콜백**만 등록합니다.
   - 원래 일이 롤백되면 콜백이 불리지 않으므로, 알림도 생기지 않습니다.
   - 트랜잭션 밖에서 부르면 바로 저장합니다.
2. 커밋이 끝나면 콜백이 **새 트랜잭션(REQUIRES_NEW)**에서 `INSERT notification`을 실행합니다.
   - 이 저장이 실패해도 원래 일에는 영향이 없고, 로그만 남습니다.
3. 저장 뒤 `NotificationCreatedEvent`를 발행해 실시간 채널로 넘깁니다.
4. 받는 사람이 많은 경우(추첨 결과, 펀딩 후원자 전체)에는 `notifyAllAfterCommit`이 500행씩 묶어 INSERT합니다.
5. **입력 방어**
   - 제목·본문은 길이 상한에서 자릅니다.
   - `link_url`은 `/`로 시작하는 사이트 안 경로만 받습니다. `//`, `/\`, 제어문자는 막습니다(오픈 리다이렉트 방지).

자주 쓰는 문구는 `ActivityNotifier`에 모여 있습니다. 예: `bookingConfirmed`, `bookingCancelled`, `transferRequested`, `partnerApproved`, `ticketingApproved`. 나머지 도메인(입장권, 추첨, 대기열, 펀딩, 숙소, 신고, 그룹 예매)은 `NotificationService`를 직접 부릅니다.

### 3-4. 전달 채널

| 채널 | 구현 | 보내는 것 |
|---|---|---|
| 알림함 API | `NotificationController` `/api/my/notifications` | 목록(공통 페이징)과 `unreadCount`. 그 외 `GET /unread-count`, `POST /{id}/read`, `POST /read-all` |
| 실시간 SSE | `GET /api/my/notifications/stream`, `NotificationStreamService` | `event: unread`, `data: {count, serverTime}`. **수만 보냄** |
| 서버 간 중계 | `NotificationRelay` (cluster 프로필), Redis 채널 `popcon:notification:unread` | 회원 ID만 보냄 |
| 메일 | `mail_outbox` + `MailDispatcher` (Gmail SMTP) | **지금은 회원 인증·비밀번호 재설정·아이디 찾기 메일만.** 알림 메일 경로는 없음 |

**읽음 처리**

- SQL 조건은 `WHERE notification_id=? AND member_id=? AND read_at IS NULL`입니다. 본인 알림만 바뀌고, 같은 요청을 두 번 보내도 결과가 같습니다.
- 읽음 처리 뒤 다시 수를 보내, 같은 회원의 다른 탭 배지도 맞춥니다.

**SSE 연결 관리** (`NotificationStreamService`)

- 회원별로 연결 목록(`Map<memberId, List<SseEmitter>>`)을 **서버 메모리**에 둡니다.
- 연결 한 개의 유효 시간은 10분입니다. 회원당 최대 5개이고, 넘으면 가장 오래된 연결을 닫습니다.
- 연결 직후 현재 안 읽은 수를 한 번 보냅니다.
- 20초마다 `:ping` 하트비트를 보냅니다. 프록시가 연결을 끊지 않게 하려는 것이고, NGINX도 `proxy_buffering off`, `proxy_read_timeout 11m`으로 맞췄습니다.
- **이번에 추가: 로그아웃·세션 무효화 시 종료**
  - 로그아웃(`LogoutSuccessEvent`)이나 세션 무효화(`MemberSessionsRevokedEvent`: 비밀번호 변경, 탈퇴, 정지, 권한 변경)가 나면 그 회원의 연결을 모두 닫습니다.
  - 세션이 살아 있는 다른 기기는 EventSource가 자동으로 다시 붙습니다.

**메일 아웃박스 패턴** (`MailService`, `MailDispatcher`)

1. 업무 트랜잭션 안에서 `mail_outbox`에 PENDING 행을 넣습니다. 롤백되면 메일 행도 사라집니다.
2. 커밋 후 비동기로 바로 보냅니다(`@TransactionalEventListener(AFTER_COMMIT)` + `@Async`).
3. 실패하면 `retry_count`를 올립니다. 60초마다 스케줄러가 분산 락(`mail-retry`)을 잡고, 60초 넘은 PENDING을 다시 보냅니다.
4. 5회를 넘기면 `FAILED`로 바꿉니다.

### 3-5. 화면 (프론트)

- **API 파일:** `frontend/src/api/notifications.ts`
  - `subscribeUnread`가 `EventSource('/api/my/notifications/stream')`를 엽니다.
  - 재연결은 브라우저 기본 동작에 맡깁니다.
- **종 아이콘:** `frontend/src/components/NotificationBell.tsx`
  - **배지:** 처음 1회 조회, SSE, 60초 주기 조회(탭이 보일 때만)를 함께 씁니다. 99를 넘으면 `99+`로 표시합니다.
  - **목록:** 종을 열 때마다 1페이지(10건)를 새로 받고, '더 보기'로 이어 받습니다.
  - **클릭:** 화면에서 먼저 읽음 표시를 하고 `POST read`를 보냅니다(실패해도 이동은 함). 그다음 링크로 이동합니다.
    - `?tab=ticketing&ticketingId=n` 같은 링크는 `App.openLinkedScreen`이 해당 화면을 직접 엽니다.
    - 다른 사이트로 가는 링크는 무시합니다.

### 3-6. 동작 흐름

**예매 확정 알림**

```mermaid
sequenceDiagram
    participant PS as 결제 서버
    participant MQ as RabbitMQ
    participant App as 메인 앱 (예매 확정)
    participant DB as MySQL
    participant NS as NotificationService
    participant R as Redis pub/sub
    participant SSE as NotificationStreamService (각 서버)
    participant FE as 브라우저 (NotificationBell)

    PS->>MQ: 결제 결과 발행
    MQ->>App: PaymentResultListener
    App->>DB: 좌석 BOOKED, 예매 CONFIRMED, 티켓 발급 (트랜잭션)
    App->>NS: bookingConfirmed → afterCommit 콜백 등록
    App->>DB: COMMIT
    NS->>DB: REQUIRES_NEW 트랜잭션에서 INSERT notification
    NS->>SSE: NotificationCreatedEvent
    SSE->>R: PUBLISH popcon:notification:unread (memberId)
    R-->>SSE: 모든 서버가 받음
    SSE->>DB: 그 회원의 연결이 있는 서버만 COUNT(read_at IS NULL)
    SSE-->>FE: event: unread {count}
    FE->>FE: 배지 숫자 변경
    FE->>App: 종 열기 → GET /api/my/notifications
    FE->>App: 항목 클릭 → POST /{id}/read
    App-->>FE: unreadCount (다른 탭에는 SSE로)
    FE->>FE: 링크 화면으로 이동 (내 티켓)
```

**롤백되면:** afterCommit 콜백이 불리지 않으므로 알림 행도, 배지 변화도 생기지 않습니다.

**메일 (회원 인증·계정 찾기)**

```mermaid
flowchart LR
    A[업무 트랜잭션] -->|INSERT PENDING| B[(mail_outbox)]
    A -->|COMMIT| C[MailDispatcher<br/>AFTER_COMMIT + Async]
    C -->|Gmail SMTP| D{성공?}
    D -- 예 --> E[SENT]
    D -- 아니오 --> F[retry_count + 1]
    F --> G[60초마다 재시도<br/>분산 락 mail-retry]
    G --> C
    F -->|5회 초과| H[FAILED]
```

### 3-7. 한계와 남은 일

- **다른 서버의 SSE.** 로그아웃·세션 무효화로 SSE를 닫는 일은 그 요청을 받은 서버에서만 일어납니다. 다른 서버에 붙은 연결은 최대 10분 남습니다(`TODO(확인 필요)`, 서버 간 중계 필요).
- **알림 메일 없음.** 알림을 메일로 보내는 경로가 없습니다. DDL 주석에는 `mail_type`에 알림 유형을 넣을 수 있다고 적혀 있습니다.
- **스케줄러 없음.** 오래된 알림 정리 작업과 "결제 기한 임박", "관람 전" 같은 리마인더 알림이 없습니다.
- **유형 목록 불일치.** `notification.type` DDL 주석에는 8개만 있고 `BOOKING_CANCELLED`, `PARTNER_REQUEST`, `EVENT_REVIEW`가 빠져 있습니다.
- **정책값 미확정.** SSE 유효 시간 10분, 연결 5개, 하트비트 20초, 메일 재시도 5회는 설계서 9장에 없는 값이라 `TODO(확인 필요)`로 남아 있습니다.

---

## 4. 관리자 콘솔 '시스템 상태' 구현

### 4-1. 화면 구성

진입 경로는 관리자 콘솔(`AdminConsole.tsx`)의 '시스템' 묶음입니다. **시스템 상태**(`AdminSystemPanel`)와 **그래프**(`AdminGraphPanel`) 두 화면이 있습니다.

| 영역 | 내용 |
|---|---|
| 지금 상태 카드 | 구성 요소의 UP·SLOW·DOWN·OFF 건수와 비율 도넛. DOWN이 하나라도 있으면 전체 DOWN |
| 구성 요소 목록 | 메인 앱, 결제 서버, Redis, Elasticsearch, MySQL, RabbitMQ, 소셜 로그인, AI API, Gmail SMTP, 토스 PG, 모의 PG (11개). 상태, 응답 ms, 설명. 메인 앱이 여러 대면 서버별 요청/분·쿼리/분 |
| 연결 지도 (SVG) | 간선 13개. 최근 1분 처리량이 있으면 노란 점이 선을 따라 움직임. 끊긴 선은 점선, DOWN 노드는 깜빡임 |
| 연결별 흐름 표 | 1분 처리량. 재지 않는 연결은 '측정 안 함' |
| 장애 영향 | DOWN·SLOW일 때 사용자에게 생기는 일 (화면에 적어 둔 문구) |
| 상태 변화 로그 | 상태가 바뀐 것만 최대 40줄. **브라우저 메모리에만 있음** |
| 서버 제어 (`AdminServerControl`) | spring·payment 컨테이너 켜기, 끄기, 재시작, 추가, 삭제 |
| 그래프 메뉴 | 서버별 3초 간격 시계열: 요청/s, 평균 ms, 5xx/s, 쿼리/s, CPU%, 힙 MB, DB 활성 연결 (최근 1~30분) |

**갱신 방식:** SSE가 아니라 **3초 폴링**입니다. 탭이 가려져 있으면 12초로 늘어납니다. 메인 앱 노드는 서버 값이 아니라 브라우저가 잰 왕복 시간으로 표시합니다.

### 4-2. API

| 메서드 · 경로 | 하는 일 |
|---|---|
| `GET /api/admin/system-status` | 노드·간선·인스턴스 상태 (`SystemStatus{checkedAt, nodes, links, instances}`) |
| `GET /api/admin/system-metrics?minutes=15` | 서버별 시계열 (1~30분) |
| `GET /api/admin/servers` | 제어할 수 있는 컨테이너 목록 (Docker에 연결 안 되면 `available=false`와 사유) |
| `POST /api/admin/servers/{id}/{start\|stop\|restart}` | 202 응답 후 비동기로 처리 |
| `POST /api/admin/services/{spring\|payment}/servers` | 기존 컨테이너를 본뜬 새 컨테이너 생성·시작 (201) |
| `DELETE /api/admin/servers/{id}` | 켜져 있으면 끈 뒤 삭제 (202) |

**권한**

- `/api/admin/**`는 `ROLE_ADMIN`만 쓸 수 있습니다.
- 상태를 바꾸는 요청은 `AdminGuard`가 DB를 다시 조회해 ADMIN이면서 ACTIVE인지 한 번 더 확인합니다.
- 쿠키 방식 CSRF를 씁니다. 프론트가 `X-XSRF-TOKEN` 헤더를 붙입니다.

### 4-3. 상태를 재는 원리

`SystemStatusService`

- **캐시:** 결과를 2초 동안 캐시하고, 같은 서버에서 동시에 확인이 두 번 나가지 않게 막습니다.
- **판정 기준:** 확인은 가상 스레드로 병렬 실행합니다. 3초 안에 못 끝내면 DOWN, 300ms를 넘으면 SLOW입니다. 외부 서비스는 SLOW 기준이 1500ms입니다.
- **외부 서비스 캐시:** 외부 서비스는 30초 캐시를 씁니다. 지난 값을 바로 주고, 백그라운드에서 다시 확인합니다.

| 구성 요소 | 확인 방법 |
|---|---|
| MySQL | `SELECT 1` |
| Redis | `PING`, `INFO stats`의 누적 명령 수 |
| Elasticsearch | `client.ping()`. 빈이 없으면 OFF |
| RabbitMQ | 결과 큐의 대기 건수·소비자 수, `payment_outbox` PENDING 건수 |
| 결제 서버, PG, 토스, 소셜, AI, SMTP | **TCP 연결만** 시도 (인증·HTTP 응답은 보지 않음). SMTP는 `mail_outbox` PENDING 건수도 표시 |

**처리량을 세는 방법**

- **세는 곳**
  - `RequestCountFilter`: 요청 수, 응답 ms 합계, 5xx 수 (상태 화면 자체의 폴링은 제외)
  - `QueryCountInterceptor`: MyBatis 쿼리 수 (JPA는 세지 않음)
- **모으는 곳:** `TrafficCounter`(LongAdder)에 누적하고, 1분 증가량을 계산합니다.
- **여러 대일 때:** 각 서버의 `InstanceReporter`가 3초마다 Redis(`popcon:system:instance:{id}`, 목록 `popcon:system:instances`)에 자기 수치를 씁니다.
  - 어느 서버가 응답하든 전체 서버를 보여 줍니다.
  - 10초 동안 보고가 없으면 DOWN, 10분이 지나면 목록에서 지웁니다.
- **그래프:** `MetricsRecorder`가 3초마다 Redis ZSet에 30분치를 남깁니다. CPU는 `OperatingSystemMXBean`, DB 연결은 Hikari에서 읽습니다.

### 4-4. 서버 제어 원리 (Docker Engine API)

`DockerEngineClient`가 `/var/run/docker.sock` UNIX 소켓에 **HTTP 요청을 직접 씁니다**. 요청 하나는 최대 30초입니다.

| 동작 | Docker API |
|---|---|
| 내 Compose 프로젝트 찾기 | `GET /containers/{자기 hostname}/json` → `com.docker.compose.project` 라벨 |
| 목록 | `GET /containers/json?all=1&filters={label: project=…}` |
| 켜기 / 끄기 / 재시작 | `POST /containers/{id}/start`, `/stop?t=15`, `/restart?t=15` |
| 추가 | 원본 `GET /containers/{src}/json` → `POST /containers/create?name={project}-{service}-{n}` → start |
| 삭제 | 필요하면 stop → `DELETE /containers/{id}?v=1` |

**안전장치**

- **범위 제한**
  - 서비스는 `spring`, `payment` 두 가지만 다룹니다.
  - 컨테이너 ID는 16진수 정규식으로 검사합니다.
  - 같은 Compose 프로젝트 라벨이 붙은 컨테이너만 다룹니다.
- **마지막 1대 보호:** 켜진 마지막 1대는 끌 수 없습니다. 서비스당 1대 이하이거나 켜진 마지막 1대이면 삭제할 수 없습니다.
- **수량과 중복 요청:** 서비스당 최대 6대입니다. 이미 켜짐이나 이미 꺼짐 상태에서 같은 동작을 요청하면 409입니다.
- **화면 확인:** 화면은 끄기, 재시작, 삭제 전에 확인 창을 띄우고, 마지막 1대의 버튼은 비활성화합니다.
- **기록:** 제어 기록은 서버 로그(`[A] 서버 제어 … 관리자 memberId=…`)에만 남습니다.

### 4-5. 환경별 동작

- **결제 관련 노드:** `cluster` 프로필이 아니면 결제 서버·RabbitMQ·PG 노드가 OFF('cluster 프로필 필요')로 표시됩니다. 기본 `compose.yaml`은 `local,cluster`입니다.
- **Docker 소켓:** 소켓은 `compose.scale.yaml`에서만 마운트합니다.
  - 기본 `compose.yaml`이나 IDE 실행에서는 서버 제어 카드가 "Docker에 연결되어 있지 않아요"를 보여 주는 축소 모드입니다.
- **워치독:** `compose.watchdog.yaml`을 더할 때만 켜집니다.
  - 두 개가 서로를 감시하며 10초마다 확인합니다. 180초 동안 계속 비정상이면 그 컨테이너를 한 번 재시작합니다.
  - 콘솔과 코드로 연결되어 있지는 않습니다. 콘솔에서 끈 컨테이너는 다시 켜지 않습니다.

### 4-6. 동작 흐름

**상태 조회 (3초 폴링)**

```mermaid
sequenceDiagram
    participant FE as AdminSystemPanel (3초 폴링)
    participant LB as NGINX (scale 구성일 때)
    participant C as SystemStatusController
    participant S as SystemStatusService (2초 캐시)
    participant X as MySQL · Redis · ES · RabbitMQ
    participant E as 외부 서비스 (TCP, 30초 캐시)
    participant RD as Redis (인스턴스 보고)

    FE->>LB: GET /api/admin/system-status
    LB->>C: 요청 전달 (ROLE_ADMIN 확인)
    C->>S: status()
    alt 2초 캐시 있음
        S-->>C: 캐시 값
    else 캐시 없음
        par 병렬 확인 (각 3초 제한)
            S->>X: SELECT 1 / PING / ping / 큐 정보
            S->>E: TCP 연결 시도
        end
        S->>RD: 모든 서버의 요청·쿼리 수 읽기
        S->>X: 1분간 결제·메일 건수 SQL
    end
    S-->>C: SystemStatus
    C-->>FE: JSON
    FE->>FE: 노드·간선 그림, 바뀐 상태만 로그에 추가

    Note over S,RD: 모든 서버가 3초마다 InstanceReporter·MetricsRecorder로 Redis에 자기 수치를 씀
```

**서버 끄기**

```mermaid
flowchart TD
    A[관리자: 끄기 클릭] --> B{확인 창}
    B -- 취소 --> Z[끝]
    B -- 확인 --> C[POST /api/admin/servers/id/stop<br/>CSRF 헤더]
    C --> D[Security: ROLE_ADMIN]
    D --> E[AdminGuard: DB에서 ADMIN·ACTIVE 재확인]
    E --> F{Docker 소켓 사용 가능?}
    F -- 아니오 --> X[거부 메시지]
    F -- 예 --> G[같은 프로젝트 컨테이너 목록 조회]
    G --> H{허용 서비스? 이미 꺼짐? 켜진 마지막 1대?}
    H -- 걸림 --> X
    H -- 통과 --> I[로그 남기고 202 응답]
    I --> J[가상 스레드: Docker POST /containers/id/stop?t=15]
    J --> K[다음 폴링에서 상태 반영]
```

### 4-7. 한계와 위험

1. **Docker 소켓은 호스트 관리자 권한과 같습니다.** 앱이 뚫리면 호스트 전체가 위험합니다. 소켓 프록시를 두거나 제어 기능을 별도 프로필로 분리하는 일은 아직 하지 않았습니다.
2. **"마지막 1대" 검사에 락이 없습니다.** 조회한 뒤 실행하는 방식이라, 관리자 두 명이 동시에 끄면 둘 다 꺼질 수 있습니다(추정).
3. **재시작은 마지막 1대에도 허용됩니다.** 그동안 잠깐 서비스가 끊깁니다.
4. **제어 결과를 바로 알 수 없습니다.** API가 202로 끝나서, 결과는 서버 로그와 다음 폴링으로만 압니다. DB에 남는 감사 이력도 없습니다.
5. **외부 서비스는 TCP만 봅니다.** 그래서 인증 실패도 UP으로 보입니다.
6. **쿼리 수가 적게 셉니다.** JPA 쿼리는 빠집니다.
7. **상태 변화 로그는 새로고침하면 사라집니다.**

---

## 5. 남은 일 (요약)

- **커밋:** 변경은 모두 커밋 전입니다. 커밋할지 정해야 합니다.
- **결정 대기**
  - 입장권 구매를 티켓북에 넣을지
  - 0원 숙소를 막을지, 무료 확정 경로를 둘지
  - 숙소 재심사에 체크인·체크아웃 시각을 포함할지
  - ENTRY 승인용 version 컬럼과 숙소 승인본 보관(둘 다 DDL 필요)
  - 추첨 회차의 대기열 정책
- **환경**
  - 팀 DB 시계가 앱보다 약 58초 빠릅니다. DB 서버의 NTP를 맞춰야 합니다.
  - 운영 배포에서는 `POPCON_TRUSTED_PROXIES`에 NGINX 주소를 넣어야 합니다.
- **테스트하지 못함:** 여러 계정이 같은 재고를 동시에 사는 경우, 양도 수락·거절, 대기열 순서. 팀 DB에 계정이 부족했습니다.
- **정리할 것**
  - 팀 DB의 테스트 데이터(`[BB테스트]` 행사, `bbtest_*`·`bb*` 계정)
  - `.claude/worktrees/` 아래 작업용 워크트리 11개
