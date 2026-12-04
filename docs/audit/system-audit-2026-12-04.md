# 시스템별 최적화·보안 점검 보고서 (2026-12-04)

## 범위와 방법

- 대상: 메인 Spring 앱, 결제 서버·모의 PG·RabbitMQ, MySQL·Redis·Elasticsearch, 프론트엔드, 인프라(compose·nginx·Dockerfile), AI 어시스턴트.
- 방법: 5개 영역을 나눠 코드 경로를 끝까지 따라가며 확인했습니다. 실행 중인 로컬 스택에는 읽기 전용 확인만 했습니다 (GET 요청, `docker inspect`, `redis-cli CONFIG GET`, ES `_cat`).
- 공유 DB(`popcon_test`)에는 쓰기를 하지 않았습니다. 그래서 MySQL `EXPLAIN`과 동시 요청 재현은 하지 못했습니다.
- 상태 표기
  - **확인**: 코드 경로를 끝까지 따라갔거나 실제로 재현했습니다.
  - **유력**: 코드 근거는 강하지만 재현하지 않았습니다.
  - **확인 필요**: 설계 의도를 사람이 판단해야 합니다.
- 표시 ✔: 보고서를 쓰기 전에 직접 코드나 실행 환경을 다시 열어 확인한 항목입니다.

## 먼저 처리할 것 (우선순위)

| 순위 | 항목 | 시스템 | 왜 급한가 |
|---|---|---|---|
| 1 | INF-1 Docker 소켓이 마운트된 앱이 인터넷에 열려 있음 ✔ | 인프라 | 앱 취약점 하나가 호스트 장악으로 이어집니다. 지금 trycloudflare 터널로 공개되어 있습니다 |
| 2 | INF-2 결제 건너뛰기·이메일 인증 끄기가 켜진 채 외부 공개 ✔ | 인프라 | 주소를 아는 누구나 인증 없이 가입하고, 공유 DB에 결제 없는 확정 예매를 만들 수 있습니다 |
| 3 | PAY-1 DLQ로 간 결제 결과를 아무도 처리하지 않음 | 결제 | 돈은 승인됐는데 예매는 영구히 PENDING이고 좌석도 묶입니다 |
| 4 | PAY-2 환불 처리기 앞쪽 실패 20건이 뒤 환불을 영구히 막음 ✔ | 결제 | 영구히 실패하는 환불 20건이 쌓이면 이후 환불이 전부 멈춥니다 |
| 5 | TKT-1 입장권 1인 매수 제한을 동시 요청으로 우회 ✔ | 티켓팅 | 한도 4매인데 최대 20매까지 선점할 수 있습니다 |
| 6 | ES-1 깊은 페이지 요청 1건으로 30초간 전체 검색이 MySQL로 넘어감 ✔ | 검색 | 비로그인 요청으로 공유 MySQL에 전체 스캔 부하를 걸 수 있습니다 (실제 재현) |
| 7 | RDS-1 인증 없는 Redis에 JDK 직렬화 세션 저장 ✔ | Redis | Redis에 닿으면 관리자 세션을 위조할 수 있습니다 |
| 8 | DB-1 공유 DB에 root 계정, 인증서 검증 없이 접속 | MySQL | 앱이나 결제 서버가 뚫리면 DB 서버 전체가 넘어갑니다 |

## 조치 현황 (High, 커밋 전)

| 항목 | 상태 | 바꾼 곳 | 검증 |
|---|---|---|---|
| ES-1 | 수정 | 깊은 페이지(offset + size > 10000)는 엔진을 부르지 않고 빈 페이지와 전체 건수로 답합니다. 엔진의 400 거부는 그 요청만 MySQL로 처리하고 쿨다운을 걸지 않습니다. `EventSearchService`, `EventSearchEngine`, `ElasticsearchEventSearchEngine` | 단위 테스트 2건 추가 |
| TKT-1 | 수정 | `EntryTicketService.hold()`를 READ COMMITTED로 돌립니다 (펀딩과 같은 방식) | 빈 로컬 MySQL에서 같은 회원이 2매씩 동시에 5번 선점. 수정 전 5건 성공(10매), 수정 후 2건(4매). `EntryTicketDbConcurrencyIntegrationTest`에 추가 |
| PAY-2 | 수정 | 실패한 환불은 `requested_at + 2초 × (2^실패 횟수 − 1)`이 지나야 다시 집고, 12번 실패하면 멈추고 오류 로그를 남깁니다. 스키마는 바꾸지 않았습니다. `RefundProcessor`, `RefundMapper` | 빈 로컬 MySQL에서 선택 SQL 확인, 단위 테스트 |
| PAY-3 | 수정 | PG 거래 ID가 없는 결제(결제 건너뛰기)의 환불은 PG를 부르지 않고 끝냅니다 | 단위 테스트 1건 추가 |
| PAY-1 | 수정 | `PaymentResultDeadLetterRedriver`가 1분마다 DLQ 메시지를 결과 큐로 다시 보냅니다. 발행과 DLQ ACK는 AMQP 트랜잭션 하나로 커밋하고, 5번 넘게 실패한 메시지는 오류 로그를 남깁니다 | 단위 테스트 6건. 실제 RabbitMQ로는 돌려 보지 않았습니다 |
| INF-1 | 일부 (다른 세션) | scale 구성 LB가 기본 127.0.0.1로만 열립니다 (`POPCON_SCALE_BIND_ADDRESS`). Docker 소켓 마운트는 그대로입니다 | 실행 중인 스택은 다시 띄우기 전까지 예전 설정입니다 |
| RDS-1 | 일부 수정 | Redis 세션을 JDK 직렬화 대신 JSON으로 저장합니다 (`ClusterSessionConfig`, `SessionJsonModule`). Spring Security 허용 목록과 등록한 클래스만 다시 만들어, Redis에 쓴 값으로 역직렬화 코드 실행을 일으킬 수 없습니다. 키 공간을 `popcon:session:json`으로 바꿔 배포하면 모두 한 번 다시 로그인합니다. Redis에 쓸 수 있으면 관리자 세션 JSON을 써 넣는 위조는 여전히 됩니다. 이것은 `requirepass`로만 막을 수 있는데, 다른 세션이 팀원 로컬 설정 호환 때문에 두지 않았습니다 | 왕복 테스트 6건으로 확인했지만 요청에 따라 테스트 파일은 지웠습니다 (저장소에 회귀 테스트 없음). Docker가 꺼져 있어 실제 Redis 로그인은 확인하지 못했습니다 |
| DB-1 | 보류 | DB 계정 생성은 DB 관리자 작업입니다 (코드 아님) | |

---

## 1. 인프라 (compose · nginx · Docker)

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| INF-1 | High | `compose.scale.yaml`이 앱 컨테이너에 `/var/run/docker.sock`을 쓰기 가능으로 붙이고 root 그룹(`group_add: "0"`)을 줍니다. 실행 중인 `popcon-spring-1`에서 `id` 결과는 `groups=10001,0(root)`이고, `APP_BASE_URL`은 trycloudflare 터널 주소입니다 | `compose.scale.yaml:19-22`, `systemstatus/service/ServerControlService.java:107-142` | 확인 ✔ | 외부에 공개할 때는 scale 구성을 쓰지 않습니다. 서버 제어 기능이 필요하면 docker-socket-proxy(start/stop/create만 허용)를 거치고, 제어 빈은 별도 `@Profile`에서만 뜨게 합니다 |
| INF-2 | Medium (외부 공개 시 High) | 실행 중인 앱이 `POPCON_PAYMENT_ALLOW_SKIP=true`, `EMAIL_VERIFICATION_ENABLED=false`이고, LB는 `0.0.0.0:8080`입니다. `compose.team-dev.yaml:26`은 skip 기본값이 `true`입니다 | `.env`, `compose.team-dev.yaml:26` | 확인 ✔ | 외부에 공유하는 실행에서는 두 값을 기본값(false/true)으로 돌립니다. skip은 관리자나 테스트 계정으로 제한합니다. 운영 프로필에서 skip=true면 기동을 거부합니다 |
| INF-3 | Medium | scale용 nginx에 요청 빈도 제한(`limit_req`)이 없습니다. `X-Upstream: 172.18.0.8:8080`, `Server: nginx/1.29.8`로 내부 IP와 버전이 노출됩니다 | `docker/scale/nginx/default.conf:36` | 확인 ✔ | loadtest 템플릿의 `limit_req_zone`을 옮기고, `server_tokens off;`를 넣고, X-Upstream은 부하 테스트에서만 켭니다 |
| INF-4 | Low | 앞의 nginx가 `X-Forwarded-For`에 클라이언트 값을 이어 붙이고, 앱은 `forward-headers-strategy: native`입니다. LAN에서 직접 들어오면 위조한 IP가 신뢰될 수 있습니다 (비회원 AI 일일 한도 우회) | `docker/scale/nginx/default.conf:28`, `application-cluster.yaml:24` | 유력 | `proxy_set_header X-Forwarded-For $remote_addr;`로 덮어씁니다. Cloudflare 뒤에서는 `CF-Connecting-IP`와 `set_real_ip_from`을 씁니다 |
| INF-5 | Low | 기본 compose의 Spring에 힙·메모리 상한이 없습니다. 컨테이너 안 MaxHeap은 약 4GB이고, spring 3대면 약 12GB까지 늘 수 있습니다 | `compose.yaml:31` | 확인 | `-XX:MaxRAMPercentage=75`와 `mem_limit`을 둡니다 |
| INF-6 | Low | 헬스체크가 TCP 포트만 봅니다. DB·Redis가 끊겨도 healthy로 남습니다 | `compose.yaml:76,153,170` | 확인 | 내부 포트의 actuator readiness로 검사합니다 |
| INF-7 | Low | 베이스 이미지를 다이제스트로 고정하지 않았습니다 | `Dockerfile`, `payment-server/Dockerfile`, `compose.yaml` | 확인 | `@sha256:`로 고정하고 Renovate나 Dependabot으로 갱신합니다 |
| INF-8 | Low | `.gitignore`가 루트 `.env` 한 파일만 막습니다. 현재 커밋된 비밀값은 없습니다 | `.gitignore:2` | 확인 | `.env*`와 `!.env.example`로 바꿉니다 |
| INF-9 | Info | 로컬 고정 자격증명이 있습니다: RabbitMQ `popcon/popcon-rabbit`, 내부 토큰 기본값, Grafana 익명 Admin. 모두 127.0.0.1에 바인딩되거나 호스트 포트를 열지 않았습니다 | `compose.yaml`, `compose.loadtest.yaml` | 확인 | 운영에서는 비밀값 저장소를 쓰고, `:?`로 필수값으로 만듭니다 |

## 2. 메인 앱: 인증·권한

URL 규칙, IDOR, 관계자 소유자 확인, CSRF, 업로드, 오픈 리다이렉트, mass assignment에서는 **Critical·High 문제가 나오지 않았습니다**. ID를 받는 엔드포인트는 모두 소유자를 확인합니다.

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| AUTH-1 | Medium | 비밀번호를 재설정·변경하거나 탈퇴해도 다른 기기 세션이 살아 있습니다. 인터셉터는 `SUSPENDED`만 확인하고 `WITHDRAWN`은 확인하지 않습니다 | `member/service/AccountRecoveryService.java:186`, `member/security/SuspendedMemberInterceptor.java:65` | 확인 | `FindByIndexNameSessionRepository`로 그 회원의 세션을 모두 지웁니다. `WITHDRAWN`도 401로 처리합니다 |
| AUTH-2 | Low | 관계자 검표 API가 행사 일치와 HMAC을 검증하기 전에 티켓 정보를 읽습니다. 그래서 다른 행사의 티켓도 닉네임·좌석·입장 시각을 응답에 담아 거절합니다 | `ticketing/service/TicketCheckService.java:71-72` | 확인 ✔ | 행사가 다르면 `reject(event, null, ...)`로 응답합니다. `findChecked`는 HMAC 검증 뒤로 옮깁니다 |
| AUTH-3 | Low | 로그인 잠금을 동시 요청으로 넘을 수 있습니다. 내 정보의 현재 비밀번호 확인은 실패 횟수를 세지 않습니다 | `MemberMapper.xml:80-92`, `MyInfoService.java:203` | 유력 | 아이디 기준 Redis 카운터로 인증 전에 막고, 현재 비밀번호 확인 실패도 같은 카운터에 넣습니다 |
| AUTH-4 | Low | 아이디·이메일 중복 확인 API에 횟수 제한이 없어 계정 열거가 가능합니다 | `AuthApiController.java:377-385` | 확인 | IP별 Redis 횟수 제한을 둡니다 |
| AUTH-5 | Low | 비인증 GET이 조회수와 상품 클릭 통계를 올립니다. 반복 호출로 순위를 조작할 수 있습니다 | `event/service/EventService.java:80`, `seller/service/ProductService.java:42-43` | 확인 | 회원이나 IP 기준으로 Redis `SETNX`로 중복을 거른 뒤 집계합니다 (PERF-A2와 같이) |
| AUTH-6 | Low | 정지된 관계자도 펀딩 상세와 후원자 목록을 조회할 수 있습니다 | `funding/service/FundingPartnerService.java:68,163` | 확인 | 관계자 조회 API에도 ACTIVE 확인을 넣습니다 |
| AUTH-7 | Low | 세션 쿠키에 Secure가 없고, CSP와 HSTS가 없습니다 | `application.yaml`, `SecurityConfig` | 확인 | HTTPS 환경에서는 Secure 쿠키를 쓰고, 기본 CSP와 HSTS를 추가합니다 |
| AUTH-8 | Info | 재설정·인증 토큰을 DB에 원문으로 저장합니다 | `EmailVerificationMapper.xml:5-14` | 확인 | SHA-256 해시로 저장하고 해시로 조회합니다 |
| AUTH-9 | 확인 필요 | `/my/**`·`/booking/**`는 AGENTS.md상 ROLE_USER인데, 코드는 `authenticated()`만 요구합니다 | `SecurityConfig.java:106` | 확인 필요 | 의도한 것인지 팀이 정합니다 |

## 3. 메인 앱: 티켓팅·주문 (동시성·정합성)

좌석 선점(FOR UPDATE, ID 오름차순), 수량 차감(조건부 UPDATE), 서버 금액 계산, 알림은 커밋 후 발송, 좌석 반환의 W-03 경유 모두 규칙대로였습니다.

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| TKT-1 | High | 입장권 선점에서 회원 행을 잠그기 전에 일반 SELECT(`findSaleTarget`)가 먼저 실행됩니다. REPEATABLE READ에서는 이때 스냅샷이 정해지므로, 잠금 뒤의 `sumOwnedQty`가 다른 요청이 방금 커밋한 선점을 보지 못합니다. 같은 회원이 동시에 요청하면 한도를 넘습니다 | `entry/service/EntryTicketService.java:139,158,166` | 확인 ✔ | `lockMemberEmailVerified`를 첫 SQL로 옮기거나, `sumOwnedQty`를 `FOR SHARE`로 바꾸거나, 이 메서드를 READ COMMITTED로 돌립니다 (펀딩이 이 방식). 같은 회원의 동시 요청 테스트를 추가합니다 |
| TKT-2 | Medium | 같은 스냅샷 문제가 그룹 예매(join/create/selectSeats), 양도(create/prepareAccept), 대기 신청, 응모에도 있습니다. 팀이 `countJoined`에는 `FOR UPDATE`를 붙였지만 보유 매수 계산은 그대로입니다 | `GroupBookingWriter.java:99-115`, `TicketTransferService.java:85`, `WaitlistService.java:89-103`, `LotteryService.java:92-110` | 확인 | 쓰기 트랜잭션에서 `lockMember`를 첫 SQL로 둡니다. `SeatHoldWriter.hold`가 올바른 예입니다 |
| TKT-3 | Medium | 대기열 쪽 보유 매수(`MemberHoldingCounter`)에는 그룹 예매 자리가 빠져 있어, 공통 규칙 4의 합계와 다릅니다 | `waitlist/service/MemberHoldingCounter.java:28-31` | 확인 | `HoldingCountService.ownedSeats` 하나로 통일합니다 |
| TKT-4 | Medium | 결제 시작 때의 1회 연장 표시를 DB 커밋 전에, 좌석 잠금을 쥔 채로 Redis에 씁니다. 롤백되면 표시만 남아 연장이 안 됩니다 (공통 규칙 8 위반) | `ReservationStateService.java:83-85` | 유력 | 연장 여부를 DB 조건으로 판정하거나, Redis 쓰기를 `afterCommit`으로 옮깁니다 |
| TKT-5 | Medium | 추첨 실행이 회차의 AVAILABLE 좌석을 전부 잠근 채 당첨자마다 쿼리 3개를 실행합니다 | `lottery/service/LotteryDrawService.java:141-162` | 유력 | 당첨 좌석 INSERT, HOLD UPDATE, `markWon`을 각각 한 번에 묶어 실행합니다 |
| TKT-6 | Low | 새로 선점하면 같은 회원이 막 결제를 시작한 이전 예매가 취소되고, 승인 뒤 전액 환불될 수 있습니다 | `SeatHoldWriter.java:161,203-214` | 유력 | `isPaymentInProgress`를 `FOR SHARE`로 바꿉니다 |
| TKT-7 | Low | 그룹 예매 좌석 선택이 대기실을 쓰지 않는 회차에서 항상 403입니다 | `groupbooking/service/GroupBookingService.java:147` | 확인 | `SeatHoldService.requireAdmission`과 같은 분기를 함께 씁니다 |
| TKT-8 | 확인 필요 | 대기열 양도로 취소 기한(24시간 전) 뒤에도 전액 환불받을 수 있습니다. 코드에 `TODO(확인 필요)`가 있습니다 | `waitlist/service/WaitlistTransferService.java:69-90` | 확인 필요 | 설계서를 확인한 뒤, 구매권이 실제로 결제됐을 때 환불하게 바꿉니다 |

## 4. 결제 서버 · 모의 PG · RabbitMQ

내부 토큰의 상수 시간 비교, 금액 재계산, 이중 승인 방지, 아웃박스 `SKIP LOCKED`와 publisher confirm, 컨슈머 중복 처리는 잘 되어 있습니다.

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| PAY-1 | High | 확정 처리가 3번 실패하면 결과 메시지가 DLQ로 가는데, DLQ를 소비하는 코드도 대사 작업도 없습니다. 만료 스케줄러는 결제 APPROVED 예매를 건너뛰므로, 돈은 빠지고 예매는 PENDING, 좌석은 HOLD로 영구히 남습니다 | `ticketing/config/PaymentMessagingConfig.java:33,44`, `application-cluster.yaml:10-20` | 확인 | 대사 스케줄러를 둡니다 (APPROVED + 주문 PENDING + N분 경과 → 재확정 또는 `ORDER_VOID` 환불). DLQ 깊이는 시스템 상태 패널과 알림에 연결하고, 관리자 재투입 기능을 둡니다 |
| PAY-2 | High | 환불 처리기가 매번 `afterId = 0`부터 최대 20건만 봅니다. 실패하면 시도 횟수만 올리고 REQUESTED로 남깁니다. 영구히 실패하는 건이 20건이면 그 뒤 환불은 영원히 처리되지 않고, 그 20건은 2초마다 PG를 호출합니다 | `payment-server/.../RefundProcessor.java:43-70`, `RefundMapper.xml:17-20,31` | 확인 ✔ | `next_attempt_at` 지수 백오프를 두고, 최대 시도 뒤에는 관리자 확인 상태로 뺍니다 (상태값 추가는 스키마 담당자에게 제안) |
| PAY-3 | High (현재 구성) | 결제 건너뛰기는 `pg_tid = NULL`인 APPROVED 결제를 만듭니다. 지금 구성은 `POPCON_PG_PROVIDER=toss`라서, 이 예매를 취소하면 토스 취소가 실패하고 PAY-2의 무한 재시도로 이어집니다 | `PaymentService.java:60-72`, `TossPgClient.java:119-120` | 유력 | skip은 provider가 mock일 때만 허용하거나, 건너뛴 결제는 환불할 때 PG를 부르지 않고 DONE으로 처리합니다 |
| PAY-4 | Medium | 결과 재확인이 예외로 끝나면 `updated_at`이 그대로라, 같은 50건이 계속 맨 앞에 잡힙니다. 최대 보류 시간도 없습니다 | `PaymentService.java:99-121` | 유력 | 실패할 때도 시각을 갱신하고, 시도 횟수와 경과 시간에 상한을 둡니다 |
| PAY-5 | Medium (운영) | compose가 내부 토큰 기본값 `local-internal-token`을 넣고, 실행 중인 컨테이너도 그 값입니다. 필터는 빈 값만 거부합니다 | `compose.yaml:10`, `InternalTokenFilter.java:30-33` | 확인 | compose에서 `:?`로 필수값으로 만들고, 필터는 기본값과 짧은 값을 거부합니다 |
| PAY-6 | Low | 결과 재확인에 잠금이 없어 결제 서버 2대가 같은 행을 각자 PG에 조회합니다 | `PaymentService.java:28-29,102` | 유력 | `SKIP LOCKED`나 lease 컬럼을 쓰고, 재확인 간격을 30초 이상으로 늘립니다 |
| PAY-7 | Low | 큐로 라우팅되지 못해 반송된 메시지도 PUBLISHED로 표시됩니다 | `OutboxPublisher.java:39-40,60-63` | 유력 | 반송된 메시지를 PENDING으로 되돌립니다 |
| PAY-8 | Low | 결과 리스너가 모르는 주문 type을 예매로 처리하고, 금액과 회원을 주문과 비교하지 않습니다 | `ticketing/messaging/PaymentResultListener.java:37-40`, `ReservationStateService.java:132-143` | 확인 | 모르는 type은 예외로 DLQ에 보내고, 금액과 회원이 다르면 확정하지 않습니다 |
| PAY-9 | Low | 결제 서버의 401·403 응답("내부 호출 인증 실패")이 브라우저까지 그대로 전달됩니다 | `PaymentServerClient.java:38-45` | 확인 | 503 "결제 서버 연결 오류"로 바꾸고, 원래 내용은 로그에만 남깁니다 |
| PAY-10 | Low | 환불 PG 호출(최대 약 26초) 동안 DB 트랜잭션과 행 잠금을 쥐고 있습니다. 환불 누적액이 결제액 이하인지도 검사하지 않습니다 | `RefundProcessor.java:56-70`, `RefundMapper.xml:8-20` | 확인 | PG 호출을 트랜잭션 밖으로 빼고, 남은 금액을 검사합니다 |
| PAY-11 | Low | `payment_outbox`의 PUBLISHED 행을 지우지 않아 계속 쌓입니다 | `OutboxMapper.xml` | 확인 | 30일 지난 행을 묶어서 삭제하는 작업을 둡니다 |

## 5. MySQL (MyBatis · JPA · 커넥션)

MyBatis XML 47개에 `${}`는 0건입니다. 사용자 입력 LIKE는 모두 `SqlLike.escape`를 쓰고, JPA는 `ddl-auto: none`, `open-in-view: false`입니다.

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| DB-1 | High | 메인 앱과 결제 서버 모두 공유 DB에 `root`로 접속합니다. `sslMode=REQUIRED`는 암호화만 하고 서버 인증서를 검증하지 않습니다 | `.env.example:1-4`, `application-local.yaml:5`, `application-payment.yaml:12-14` | 확인 | 스키마별 최소 권한 계정(DDL 없음)을 쓰고, `VERIFY_IDENTITY`로 바꾸고, DB 포트는 IP 허용 목록이나 VPN 뒤에 둡니다 |
| DB-2 | Medium | Hikari 풀이 기본값(서버당 10개, 연결 대기 30초)이고, 쿼리·소켓 타임아웃이 없습니다 | `application*.yaml` (설정 없음), 실행 지표 `hikaricp_connections_max 10` | 확인 | k6 결과로 풀 크기를 정하고, `connection-timeout: 3s`, `default-statement-timeout`, JDBC `socketTimeout`을 둡니다 |
| DB-3 | Medium | 선점 만료 조회가 인덱스를 못 탈 가능성이 큽니다 (`reservation`에 status 선두 인덱스 없음, `reservation_item` 조인에 layout_id 없음). 모든 노드가 같은 100건을 받아 노드를 늘려도 처리량이 그대로입니다 | `TicketingBookingMapper.xml:207-221`, `HoldExpiryScheduler.java:18,28` | 유력 | 조인에 `ri.layout_id = s.layout_id`를 추가하거나, `reservation(status, reservation_id)` 인덱스를 스키마 담당자에게 제안합니다 |
| DB-4 | Medium | 공개 캘린더 조회에 LIMIT이 없고, 행마다 상관 서브쿼리가 2개입니다 | `EventMapper.xml:17-24,122-132` | 유력 | 날짜별 개수만 먼저 주고 목록은 페이징하거나, 예매 기간을 GROUP BY 파생 테이블로 조인합니다 |
| DB-5 | Medium | 티켓팅 목록이 마감된 행사까지 서브쿼리 3개를 계산한 뒤 거릅니다 (LIMIT 없음) | `TicketingListingMapper.xml:11-42` | 유력 | 마감 조건을 안쪽 파생 테이블로 내립니다 |
| DB-6 | Low | OFFSET 상한이 큽니다 (`MAX_PAGE 10000` × `size 60` = OFFSET 약 60만) | `common/dto/PageRequest.java:16` | 확인 | 공개 목록은 offset ≤ 10,000으로 줄이거나 키셋 페이징을 씁니다 |
| DB-7 | Low | 정지 확인 인터셉터가 모든 쓰기 요청마다 `member`를 조회하고, 행사 상세 GET마다 `view_count`를 UPDATE합니다 | `SuspendedMemberInterceptor.java:65`, `EventService.java:80` | 확인 | 회원 상태는 짧은 TTL로 캐시하고, 조회수는 Redis INCR로 모아 주기적으로 반영합니다 |
| DB-8 | Low | 내 대기열 목록이 행마다 COUNT 쿼리를 실행합니다 (최대 50건, 인덱스 있음) | `WaitlistService.java:153` | 확인 | `ROW_NUMBER()`로 한 번에 구합니다 |
| DB-9 | Low | 업로드 이미지를 매번 DB BLOB에서 읽고, nginx가 캐시하지 않습니다 | `upload/repository/DbImageStorage.java:157-161` | 확인 | `/uploads/images/`에 nginx `proxy_cache`를 둡니다 |
| DB-10 | Low | 입장권·숙소·펀딩·대기열·당첨 만료 스케줄러가 모든 노드에서 같은 행을 차례로 기다립니다 | `EntryTicketService.java:330` 등 5곳 | 확인 | `SKIP LOCKED`를 쓰거나, Redis 리더 한 대만 실행합니다 |

## 6. Redis

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| RDS-1 | High | Redis가 `protected-mode no`이고 비밀번호가 없습니다. 위험 명령도 막혀 있지 않습니다. 세션은 JDK 직렬화(`0xACED`)로 저장됩니다. Redis에 닿는 프로세스는 ROLE_ADMIN 세션을 써 넣을 수 있고, 역직렬화 가젯이 있으면 코드 실행까지 이어집니다 | `docker/redis/redis.conf`, `ticketing/config/ClusterSessionConfig.java:13` | 확인 ✔ | `requirepass`(또는 ACL)를 두고 `protected-mode yes`로 바꾸고, CONFIG 등 위험 명령을 막습니다. 세션은 JSON 직렬화(`GenericJackson2JsonRedisSerializer`와 `SecurityJackson2Modules`)로 바꿉니다 |
| RDS-2 | Medium | Redis 명령·연결 타임아웃이 없어 Lettuce 기본값 60초가 적용됩니다. 트랜잭션 안, 행 잠금 중에 Redis를 호출하는 곳이 있습니다 | `application*.yaml` (설정 없음), `EntryTicketService.java:130-132` | 유력 | `spring.data.redis.timeout: 500ms`, `connect-timeout: 1s`를 설정하고, 횟수 제한 INCR은 트랜잭션 밖으로 뺍니다 |
| RDS-3 | Low | INCR과 EXPIRE를 따로 호출합니다. 그 사이에 끊기면 TTL 없는 키가 남습니다 (4곳) | `BookingGuardRepository.java:22-25` 등 | 확인 | Lua 스크립트 한 번(INCR + PEXPIRE)으로 묶습니다 |
| RDS-4 | Low | `maxmemory 0`(상한 없음)입니다 | `docker/redis/redis.conf` | 확인 | `maxmemory`를 두고 `noeviction`은 유지하며, 메모리 경보를 붙입니다 |
| RDS-5 | Info | 쓰지 않는 `waiting-room-join.lua`가 있고, 실습 키에 TTL이 없습니다 | `docker/redis/waiting-room-join.lua` | 확인 | 쓰지 않는 스크립트를 지웁니다 |

## 7. Elasticsearch (검색)

`multi_match`만 써서 query_string 주입 경로는 없습니다. 매핑은 `dynamic: strict`이고, 결과 카드는 DB에서 다시 읽습니다.

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| ES-1 | High | `page=200&size=60` 요청은 ES의 `max_result_window`(10000)를 넘어 오류가 납니다. 코드는 오류 종류와 상관없이 30초 쿨다운을 걸어, 그동안 **모든 사용자의 검색**이 MySQL `LIKE '%kw%'`로 넘어갑니다. 실제로 재현했습니다 (`engine: ELASTICSEARCH` → `MYSQL`) | `search/service/EventSearchService.java:72-76`, `ElasticsearchEventSearchEngine.java:131-132` | 확인 ✔ | ES 호출 전에 `offset + size <= 10000`을 검사합니다. 4xx 오류에는 쿨다운을 걸지 않습니다 |
| ES-2 | Medium | xpack security가 꺼져 있습니다. 포트는 127.0.0.1에만 열려 있습니다 | `compose.yaml:100` | 확인 | 공유·운영 환경에서는 security를 켜고 앱 전용 계정을 씁니다 |
| ES-3 | Medium | ES 클라이언트 소켓 타임아웃(기본 30초)과 검색 `timeout`이 설정되지 않았습니다 | `ElasticsearchEventSearchEngine.java:129-153` | 유력 | `socket-timeout: 2s`를 설정하고, 검색 요청에 `.timeout("1s")`를 붙입니다 |
| ES-4 | Low | 서버 여러 대가 각자 전체 색인과 정리를 해서, 늦게 쓴 서버가 문서를 지울 수 있습니다. `docs.deleted 9588`이 반복 덮어쓰기의 흔적입니다 | `EventIndexScheduler.java:36-45`, `EventIndexService.java:92-110` | 유력 | 색인 작업은 Redis 리더 잠금으로 한 대만 실행하거나, `version_type=external`을 씁니다 |
| ES-5 | Low | ES 대체 경로인 MySQL 검색이 앞뒤 `%` LIKE와 COUNT로 전체를 두 번 스캔합니다 | `EventMapper.xml:67-73,107-111` | 유력 | ES-1을 먼저 막고, 대체 경로는 1페이지만 허용합니다 |

## 8. 프론트엔드

`dangerouslySetInnerHTML`·`innerHTML`은 0건이고, `npm audit --omit=dev`도 0건입니다. 외부 링크는 http/https만 받고 `noopener`를 씁니다. 번들은 지연 로드로 나뉘어 있습니다.

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| FE-1 | Medium | 지도 페이지가 unpkg에서 Leaflet을 SRI 없이 불러옵니다. 같은 출처라서 CDN이 변조되면 세션으로 API를 호출할 수 있고, CSP도 없습니다 | `frontend/public/explore-map.html:7-8`, `venue-map.html:8` | 확인 | leaflet을 npm으로 번들에 넣거나, `integrity`와 `crossorigin`을 붙입니다 |
| FE-2 | Low | 1MB 안팎의 데모 JPG 3장이 `no-store`라 매번 다시 내려옵니다 (최대 2.7MB) | `frontend/public/images/*.jpg` | 확인 | WebP로 바꿔 100KB 이하로 줄이고, src/assets로 옮겨 해시 캐시를 받게 합니다 |

## 9. AI 어시스턴트

출력은 enum, 600자 제한, 링크 허용 목록, 검색 조건 재검증으로 묶여 있습니다. 실패하면 키워드 검색으로 떨어지고, Redis 장애 때는 유료 API를 부르지 않습니다.

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| AI-1 | Medium | 회원은 분당 10회만 제한되고, 하루 한도와 전체 예산 상한이 없습니다 (1인 하루 최대 14,400회). INF-2 때문에 계정도 무제한으로 만들 수 있습니다 | `AssistantService.java:169-192`, `Policy.java:53-54` | 확인 | 회원별 일일 한도와 Redis 전체 일일 상한을 두고, Anthropic 콘솔에 월 지출 한도를 설정합니다 |
| AI-2 | Low | `max_tokens 4000`은 답 길이(400자)에 비해 큽니다. 기본 모델은 Opus입니다 (실행 환경은 sonnet으로 덮어씀) | `AssistantModel.java:38,46` | 확인 | max_tokens를 1000 안팎으로 줄이고, 기본 모델을 낮춥니다 |
| AI-3 | Low | 30초 타임아웃에 재시도 1회라, 요청 스레드가 60초 넘게 묶일 수 있습니다 | `AssistantModel.java:37,49` | 확인 | 10~15초에 재시도 0회로 바꿉니다 |
| AI-4 | Low | 클라이언트가 보낸 "이전 어시스턴트 답"을 그대로 프롬프트에 넣습니다. 출력이 묶여 있어 영향은 본인 응답에 그칩니다 | `AssistantService.java:127-135` | 확인 | (선택) 서버가 저장했거나 서명한 답만 받습니다 |

## 10. 로깅

| ID | 심각도 | 내용 | 위치 | 상태 | 고칠 방법 |
|---|---|---|---|---|---|
| LOG-1 | Low | 메일 설정이 비어 있으면 인증·재설정 링크 전문과 이메일을 로그에 남깁니다 (개발용 의도) | `MailDispatcher.java:89-91` | 확인 | local 프로필에서만 허용하고, 다른 프로필에서는 기동을 실패시킵니다 |
| LOG-2 | Low | local 프로필 기본이 MyBatis StdOutImpl이라, IDE·bootRun에서 토큰과 비밀번호 해시가 콘솔에 찍힙니다 (compose에서는 꺼져 있음). JPA `org.hibernate.SQL` 로그 설정이 없어 AGENTS.md 3장과도 어긋납니다 | `application-local.yaml:25` | 확인 | 기본을 NoLogging으로 두고, 볼 때만 켭니다 |

---

## 확인하지 못한 것

- MySQL `EXPLAIN`(DB-3~5, ES-5)과 공유 DB의 격리 수준, `max_connections`. TKT-1·2는 MySQL 기본값인 REPEATABLE READ를 전제로 판단했습니다.
- 동시 요청 재현(TKT-1·2·6), Redis 세션 위조(RDS-1), XFF 위조(INF-4). 공유 DB에 쓰기가 필요해서 하지 않았습니다.
- 터널 주소와 DB 포트에 외부에서 실제로 접속되는지.
- 토스 실제 응답 코드(PAY-3·4)와 현재 DLQ에 쌓인 메시지 수.
- ES-1 재현 때문에 로컬 앱의 검색이 30초 동안 MySQL 경로로 동작했습니다. 공유 DB에는 읽기 쿼리만 나갔습니다.
