# 전체 코드 점검 보고서 (2026-12-05)

## 범위와 방법

- 대상: 메인 앱 `src/main/java/com/popcon/**`와 매퍼 XML, `payment-server/**`, `frontend/src/**`.
- 7개 영역으로 나눠 각각 읽기 전용으로 점검했습니다. 파일 수정, 서버 실행, DB 접근은 하지 않았습니다.
- 영역: 티켓팅·주문결제 / 입장권·대기열·추첨·그룹 예매 / 회원·인증·공통·업로드·시스템 상태·메일·알림 / 행사·검색·리뷰·판매처 / 펀딩·숙소·추천·티켓북·실습·AI / 결제 서버 / 프론트엔드.
- [system-audit-2026-12-04.md](system-audit-2026-12-04.md)에 이미 있는 항목은 다시 적지 않았습니다. 새 ID는 그 문서의 번호를 이어 씁니다.
- 확신도
  - **확인 ✔**: 보고서를 쓴 사람이 코드를 직접 다시 열어 확인했습니다.
  - **확인**: 점검자가 호출 경로를 끝까지 따라갔습니다.
  - **유력**: 경로는 맞지만 타이밍이나 외부 동작(토스, RabbitMQ)에 기대고 있습니다.
- 동시성 문제는 재현하지 않았습니다. `npx tsc --noEmit`은 오류 없이 끝났습니다.

## 먼저 처리할 것

| 순서 | ID | 이유 |
|---|---|---|
| 1 | PAY-12 | 토스에서 돈이 빠졌는데 예매는 실패로 닫히고 좌석이 반환될 수 있습니다 |
| 2 | PAY-13 | 결제 요청이 거절되면 아무 표시 없이 사라지고, 같은 예매로 다시 결제할 수 없습니다 |
| 3 | FE-3 | 추첨 당첨자가 결제할 화면이 꺼져 있어, 24시간 뒤 당첨이 모두 몰수됩니다 |
| 4 | WL-1 | 구매권 만료와 구매가 겹치면 예매가 영구히 PENDING으로 남아 그 좌석을 다시 팔 수 없습니다 |
| 5 | ES-6 | 서버를 여러 대 띄우면 락을 못 잡은 서버의 검색이 계속 MySQL `LIKE`로 갑니다 |
| 6 | AUTH-10, LOT-1 | 정지 회원이 취소·포기를 못 하고, 추첨 회차의 남은 좌석은 팔 방법이 없습니다 |
| 7 | PAY-14, PAY-15 | 어제 고친 환불 백오프(PAY-2)가 오래된 환불에는 동작하지 않습니다 |

## 조치 현황 (High, 커밋 전)

High 5건을 한 건씩 따로 고친 뒤 한 체크아웃에 모았습니다. 모은 상태에서 메인 앱 테스트 820건(건너뜀 54, Docker가 필요한 통합 테스트)과 결제 서버 60건이 모두 통과했습니다. 실제 MySQL·RabbitMQ·Elasticsearch·토스, 브라우저로는 확인하지 않았습니다.

| ID | 상태 | 무엇을 바꿨나 | 검증 | 남은 것 |
|---|---|---|---|---|
| PAY-12 | 수정 | 토스 승인이 4xx면 조회로 정합니다. 승인 → 승인, ABORTED·EXPIRED·결제 없음·조회 400/401/403/404 → 거절이고, 처리 중(IN_PROGRESS)이거나 조회가 429 등으로 실패하면 결과 불명확으로 남겨 재확인이 다시 묻습니다. 재확인 대기를 15초에서 40초로 늘렸습니다(승인 최대 26초). 실패로 닫은 결제에 승인이 늦게 오면 ERROR 로그를 남기고 `ORDER_VOID` 전액 환불 행을 넣습니다. `TossPgClient`, `PaymentService`, `PaymentWriter`, `PaymentMapper`, `RefundMapper` | 단위 테스트 13건 추가 | 결과 불명확 건 재확인 상한(PAY-4) 없음. 새 SQL 3개는 실제 DB에서 돌려 보지 않음. `chk_refund_reason`에 `ORDER_VOID`가 있어야 함(`04-extension-schema.sql`) |
| PAY-13 | 수정 | 결제 서버가 4xx로 거절했거나 재시도를 다 써 요청 DLQ로 간 요청을 결과 큐에 `REJECTED`로 알립니다. 메인 앱은 예매·선점을 그대로 두고 요청 행 payload에 사유를 남기며, 상태 조회는 CONFIRMING 대신 HOLDING과 `paymentError`를 돌려줍니다. 다시 결제하면 거절된 요청 행만 새 본문으로 PENDING으로 되돌립니다. 요청마다 `requestId`를 붙여 늦게 온 이전 거절이 새 요청에 붙지 않습니다. `PaymentRequestListener`, `PaymentRejectionPublisher`(신규), `PaymentRequestDeadLetterHandler`(신규), `PaymentResultListener`, `PaymentRequestService`, `PaymentRequestOutboxMapper`. 화면(`TicketingBookingFlow`, `OfferPaymentPanel`, `PaymentReturnDialog`)은 거절 사유를 띄우고 결제 전 화면으로 돌아갑니다. 다시 결제한 직후의 이전 사유는 무시하고 한 주기(1초) 뒤 조회부터 봅니다 | 단위·SQL 문자열 테스트 31건 추가. `tsc`, `npm run build` 통과 | 배포는 메인 앱 먼저 (예전 메인 앱은 REJECTED를 FAILED로 처리해 예매를 취소함). 거절 표시는 전용 컬럼이 없어 payload JSON에 둠 → `payment_outbox.reject_reason` 컬럼 또는 `REJECTED` 상태 추가를 스키마 담당자에게 제안. 토스 결제창에서 돌아온 일반 예매는 사유만 보여 주고 이어서 결제할 화면이 없음(원래 한계). 그룹 예매는 사유를 보여 주지 못함 |
| WL-1 | 수정 | 구매권·당첨 좌석을 끝낼 때(`end()`), 잠근 행에 처음 읽을 때 없던 예매가 붙어 있으면 끝내지도 반환하지도 않고 물러납니다. 그 예매를 지금 잠그면 잠금 순서(예매 → 좌석)가 뒤집히므로, 다음 정리 때 예매부터 다시 봅니다. `WaitlistOfferService`, `LotteryWinService` | 단위 테스트 11건 추가. 수정 전 코드로 돌리면 경합 재현 테스트 4건이 실패함을 확인 | 실제 MySQL 동시 실행은 안 함. WL-2(구매 잠금 순서)는 그대로 |
| ES-6 | 수정 | 전체 색인이 끝나면 색인 매핑 `_meta.fullSyncedAt`에 완료 표시를 남기고, 색인을 직접 하지 않은 서버도 이 표시(30초마다 확인)가 있으면 엔진으로 검색합니다. 처음 락을 잡은 서버는 전체 색인부터 합니다. `EventIndexService`, `EventIndexScheduler`, `EventSearchService`, `EventSearchEngine`, `ElasticsearchEventSearchEngine` | 단위 테스트 13건 추가. ES 통합 테스트 1건 추가(실제 ES가 없어 건너뜀) | 여러 서버 + 실제 ES로는 확인 안 함. ES-7(락 TTL)은 그대로 |
| FE-3 | 수정 | 취소표 대기 플래그가 꺼져 있어도 `?tab=waitlist` 화면에서 추첨 응모·당첨 결제·당첨 포기·응모 취소를 보여 줍니다. 대기 부분은 "준비 중"으로 남습니다. 사용자 메뉴에 "내 추첨 응모"를 추가했습니다. `WaitlistView`, `App`, `Navbar`, `featureFlags` | `tsc --noEmit`, `npm run build` 통과. 브라우저 확인 (아래) | 추첨 데이터가 있는 화면은 못 봄 |

브라우저 확인 (로컬 부하 테스트 스택, 모의 PG, 로컬 DB `popcon_dev`):
- FE-3: 사용자 메뉴의 "내 추첨 응모"로 들어가 추첨 화면이 열리고 `/api/my/lottery-entries`가 200, 콘솔 오류 없음. 로컬 DB에 추첨 데이터가 없어 빈 목록 상태만 봤습니다.
- PAY-13: 결제 요청 금액을 일부러 바꿔 보내자 결제 서버가 409로 거절했고, 화면이 "결제 정보가 주문과 맞지 않아요. 다시 결제해 주세요."를 띄우며 선점 화면(남은 시간 표시)으로 돌아갔습니다. 같은 예매로 다시 결제하자 예매가 확정됐습니다.

## 조치 현황 (Medium·Low, 커밋 전)

남은 항목을 영역별로 나눠 따로 고친 뒤 한 체크아웃에 모았습니다. 모은 상태에서 메인 앱 913건(건너뜀 57, Docker가 필요한 통합 테스트), 결제 서버 80건이 모두 통과했고 `tsc`, `npm run build`도 통과했습니다. 새로 쓴 SQL 가운데 찜 INSERT, 회차 조회(ONLY_FULL_GROUP_BY), 관계자 신청 승인·탈퇴 정리, 결제 재확인·환불 재시도 SQL은 로컬 MySQL에서 실행해 문법과 반환 행 수를 확인했습니다(쓰기는 롤백). 실제 동시 실행으로 교착이 사라졌는지는 확인하지 않았습니다.

| 영역 | ID | 무엇을 바꿨나 | 남은 것 |
|---|---|---|---|
| 결제 | PAY-14 | 실패한 환불은 60초마다 최대 5건만 다시 부릅니다. 처음 시도하는 환불은 그대로 2초 주기 | 마지막 시도 시각 컬럼이 생기면 실행당 제한을 없앨 수 있음 (스키마 제안) |
| 결제 | PAY-15 | 재시도를 다 쓴 환불 건수와 ID를 10분마다 ERROR 로그로 남깁니다 | 배포 전부터 쌓인 건의 `attempt_count` 초기화는 사람이 승인 후 처리 |
| 결제 | PAY-16 | 메인 앱 결제 요청 발행이 실패하면 1초부터 30초까지 늘려 기다리고, 실패 중에는 10건만 시험 발행합니다. 20번 실패한 요청은 ERROR 로그 후 발행 대상에서 뺍니다 | 브로커 확인 대기(최대 5초) 동안 행 잠금을 쥐는 것은 그대로 (발행 중 상태 값 필요) |
| 결제 | PAY-17 | 두 서비스의 outbox 잠금을 READ COMMITTED로 바꿔 간격 잠금을 없앴습니다 | `payment_outbox (status, event_type, outbox_id)` 인덱스 제안 |
| 결제 | PAY-18 | 결과 DLQ 재투입마다 `x-popcon-redrive-count` 헤더를 올려 경보 횟수를 셉니다 | |
| 결제 | PAY-4 | 결과 불명확 결제 재확인이 같은 50건만 붙잡지 않게 돌아가며 묻고, 요청 후 30분이 지나면 마지막으로 한 번 묻고 ERROR 로그를 남깁니다 | 30분은 `TODO(확인 필요)` |
| 예매 | WL-2 | 구매권·당첨 좌석 구매가 예매를 좌석보다 먼저 잠급니다. 먼저 읽은 뒤 생긴 예매는 `NOWAIT`로 잠그고, 잠겨 있으면 409 | |
| 예매 | TKT-9 | 대기실이 오픈 10분 전부터 줄을 받습니다(입장은 오픈 시각부터). 화면도 그때부터 "대기실 입장" 버튼을 엽니다. `Policy.WAITING_ROOM_ENTRY_BEFORE_MINUTES` | |
| 예매 | TKT-10 | 양도를 다시 수락하면 수락 시각을 새로 적고, 만료 처리는 오래된 수락만 되돌립니다 | |
| 예매 | GRP-1 | 추첨 회차에서는 그룹 좌석 배정을 막고, 진행 중인 그룹이 있으면 추첨으로 바꾸지 못합니다 | |
| 예매 | GRP-2 | 좌석 배정 때 멤버마다 예매 가능 상태를 다시 확인합니다 | |
| 예매 | LOT-2 | 행사가 APPROVED가 아니면 추첨하지 않습니다 | 종료된 행사의 추첨을 어떻게 끝낼지 정책 결정 필요 (15초마다 다시 시도하며 로그가 남음) |
| 예매 | WL-3 | 대기 신청 등급 목록의 null을 400으로 거절합니다 | |
| 회원 | AUTH-10·13 | 정지 회원에게 `/api/auth/**` 전체 대신 허용할 쓰기 요청을 하나씩 적었습니다. 입장권 구매 취소, 대기 취소·구매권 포기, 응모 취소·당첨 포기를 열고 소셜 추가 정보 입력은 막습니다 | 양도 철회·거절, 펀딩 취소, 숙소 취소를 열지 결정 필요. 가입 요청은 열어 둠 |
| 회원 | AUTH-11·12 | 소셜 추가 정보 입력과 이메일 변경 때 쓰지 않은 이전 인증·재설정 토큰을 만료시킵니다 | |
| 회원 | AUTH-14 | 정지·탈퇴 회원의 관계자 신청은 승인되지 않고, 탈퇴하면 대기 중인 신청을 반려합니다 | |
| 회원 | AUTH-15 | 비밀번호를 UTF-8 72바이트까지로 제한하고 따로 안내합니다 | |
| 메일 | MAIL-1 | 메일 재발송을 `SchedulerLock`으로 서버 한 대만 돌립니다 | SMTP가 아주 느리면 이론상 겹칠 수 있음 |
| 시스템 | SYS-1·2·3 | 소셜 로그인 상태를 실제 등록 정보로 읽고, Docker 소켓 요청을 30초로 제한하고, 서비스의 마지막 컨테이너 삭제를 막습니다 | |
| 행사 | ES-7 | 전체 색인이 단계마다 락을 늘리고(소유자일 때만, Lua), 늘리지 못하면 멈춘 뒤 다음 차례에 처음부터 다시 합니다. `SchedulerLock.tryRunRenewing` 추가 | |
| 행사 | EVT-1 | 숨김 행사의 리뷰·관련 상품을 404로 막습니다 | |
| 행사 | EVT-2 | 대소문자·결합 문자만 다른 태그를 하나로 합치고, 남는 중복은 400 | |
| 행사 | EVT-3 | 인원 예약 회차는 오픈 전이면 예매할 수 없고, 회차 목록이 "오픈 예정"으로 보입니다. 응답에 `bookingOpensAt` 추가 | 지정석 회차는 티켓팅 화면이 오픈을 다루므로 그대로. 화면을 열어 둔 사이 오픈되면 새로고침해야 버튼이 열림 |
| 행사 | EVT-4 | 새로 찜했을 때만 찜 수를 올리고 내릴 때 0 밑으로 가지 않습니다 | 회원 탈퇴로 지워진 찜은 찜 수에 반영 안 됨 |
| 판매처 | SEL-1 | 상품 수정 때 새로 연결하는 행사만 공개 여부를 봅니다 | |
| 펀딩 | FUND-1 | 후원 선점에 선점 빈도 제한과 회원당 결제 대기 2건 상한을 둡니다. `Policy.FUNDING_MAX_PENDING_PER_MEMBER` | 2건은 `TODO(확인 필요)` |
| 펀딩 | FUND-2 | 만료도 펀딩 행부터 잠그고, 선점은 펀딩을 `FOR SHARE`로 먼저 잡아 정산과 순서가 엇갈리지 않게 했습니다 | |
| 티켓북 | TB-1 | 기록 저장을 `INSERT ... ON DUPLICATE KEY UPDATE` 한 문장으로 바꿔 동시 저장 500을 없앴습니다 | |
| 숙소 | STAY-1 | 예약을 READ COMMITTED로 돌려 차감 시점의 가격을 읽습니다 | |
| 추천 | REC-1 | 취향 월드컵 시작·선택이 회원 행부터 잠가 진행 중인 판이 하나만 남습니다 | |
| 실습 | LAB-1 | 실습 대기실 참가를 Lua 한 번으로 처리하고, 쓰이지 않던 `/make` 엔드포인트를 지웠습니다 | 실습 Redis 키 이름이 바뀌어 남아 있던 실습 데이터는 이어지지 않음 |
| 화면 | FE-4 | 판매가 마감돼도 진행 중인 결제 화면을 유지하고 새 선점은 막습니다 | 새로고침하면 이어서 결제할 화면이 없음 (내 티켓에 HOLDING 예매 표시는 백엔드 변경 필요) |
| 화면 | FE-5 | 알림 링크의 쿼리 전체(`ticketingId`, `fundingId` 등)로 화면을 엽니다 | |
| 화면 | FE-6 | 입장권·펀딩 카운트다운을 서버 시각(`serverNow`) 기준으로 셉니다. 두 응답에 `serverNow` 추가 | |
| 화면 | FE-7·8 | 소셜 연결 결과를 App이 읽어 넘기고, 주소로 온 문구는 서버가 실제로 보내는 것만 보여 줍니다 | |
| 화면 | FE-9·10 | 내 티켓에서 결제 대기 입장권을 결제할 수 있고, 받은 양도의 결과를 목록이 안내합니다 | 무료 입장권 HOLD는 확정 버튼 없음 |
| 화면 | FE-11·12·13 | QR 갱신이 늦게 온 응답을 버리고, 행사 목록 중복을 거르고, 관리자 회원 목록의 이전 요청을 취소합니다 | |

정책 결정이 필요해 고치지 않은 것: LOT-1(추첨 뒤 남은 좌석 처리), STAY-2(숙소 관계자 연락처 공개 범위).

로컬 스택(서버 3대 + 결제 서버 + RabbitMQ + 모의 PG)을 다시 빌드해 돌려 보며 단위 테스트가 놓친 문제 두 가지를 찾아 고쳤습니다.
- `DockerEngineClient`에 생성자가 둘이 되어 Spring이 고르지 못해 메인 앱이 뜨지 않았습니다. 바깥 생성자에 `@Autowired`를 붙였습니다 (SYS-2).
- 결제 요청 DLQ 처리(PAY-13, 결제 서버)와 결제 결과 DLQ 재투입(메인 앱, 기존 코드)이 발행 확인을 켠 연결 팩토리에서 트랜잭션 채널을 받아 매번 "cannot switch from tx to confirm mode"로 실패했습니다. DLQ에 쌓인 메시지가 처리되지 않던 문제입니다. 두 곳 모두 캐시를 거치지 않는 원래 연결에서 채널을 열게 바꿨고, 로컬 RabbitMQ에 시험 메시지를 넣어 요청 DLQ → 거절 결과 → 메인 앱 반영, 결과 DLQ → 결과 큐 → 메인 앱 반영을 각각 확인했습니다.

다시 빌드한 스택에서 브라우저로 대기실 입장(재시작 직후 복구 대기 약 1분 뒤 입장), 좌석 선택, 모의 결제, 예매 확정, 내 티켓 화면을 확인했고 네 컨테이너 로그에 ERROR가 없었습니다.

## 1. 결제 (메인 앱 ↔ 결제 서버)

| ID | 심각도 | 내용 | 위치 | 확신도 | 고칠 방법 |
|---|---|---|---|---|---|
| PAY-12 | High | 토스 승인이 4xx를 받은 뒤 조회 결과가 `IN_PROGRESS`이면 AUTHORIZED로 바뀌는데, 89행은 APPROVED·PROCESSING만 통과시켜 DECLINED로 닫습니다. 조회가 4xx(예: 429)로 거절돼도 DECLINED입니다. 재확인 대기 15초가 승인 최대 소요 시간(약 26초)보다 짧아, 진행 중인 승인과 재확인이 겹쳐 이 경로로 들어갈 수 있습니다. 먼저 FAILED가 커밋되면 나중의 APPROVED는 `completePayment` 0행으로 버려지고 환불도 로그도 없습니다 | `payment-server/.../pg/TossPgClient.java:83-95,149`, `PaymentService.java:29,105-129`, `PaymentWriter.java:155` | 코드 확인 ✔, 토스 동작은 유력 | 조회가 `IN_PROGRESS`이거나 조회가 실패하면 PROCESSING(결과 불명)으로 둡니다. ABORTED·EXPIRED일 때만 DECLINED로 닫습니다. FAILED 결제에 APPROVED가 오면 `ORDER_VOID` 환불과 오류 로그를 남깁니다. 재확인 대기를 30초 이상으로 늘립니다 |
| PAY-13 | High | 결제 서버가 4xx(금액·키 불일치, 선점 만료, paymentKey 64자 초과 등)로 거절한 요청은 로그만 남기고 ACK로 버립니다. 4xx가 아닌 오류로 3번 실패한 요청은 요청 DLQ로 가는데, 이 큐를 읽는 코드가 없습니다. 메인 앱은 `INSERT IGNORE`라 다시 요청해도 0행으로 무시되고, 화면은 선점 만료까지 "CONFIRMING"을 보여 주다가 EXPIRED가 됩니다. 두 점검자가 따로 찾았습니다 | `payment-server/.../messaging/PaymentRequestListener.java:39-45`, `PaymentRequestOutboxMapper.xml:5-8`, `ticketing/service/PaymentRequestService.java:66-109` | 확인 ✔ | 4xx는 FAILED 결과 메시지로 메인 앱에 알립니다. 요청 DLQ에도 재투입이나 실패 처리를 둡니다. 다시 요청하면 아웃박스 행을 PENDING으로 되돌립니다. 금액·키 같은 정적 검증은 큐에 넣기 전에 합니다 |
| PAY-14 | Medium | (PAY-2 수정에서 생김) 환불 백오프를 마지막 실패 시각이 아니라 `requested_at`부터 계산합니다. 오래된 환불은 모든 대기 시점이 이미 지나서 2초마다 다시 시도되고, PG가 1분만 불안정해도 12번을 다 써서 영구히 REQUESTED로 남습니다. 주석의 "약 2시간 16분"도 틀렸고 실제로는 약 68분입니다 | `payment-server/.../mapper/RefundMapper.xml:21`, `RefundProcessor.java:35` | 확인 ✔ | 마지막 실패 시각 컬럼을 스키마 담당자에게 제안합니다. 그 전까지는 한 번 실행할 때 실패 건 재시도 수를 제한합니다 |
| PAY-15 | Medium | (PAY-2·3 수정에서 생김) 배포 전부터 2초마다 실패하던 환불은 `attempt_count`가 이미 12를 넘어 다시는 선택되지 않습니다. PAY-3 수정(PG 거래 ID 없음 → PG 없이 완료)도 이렇게 쌓여 있던 행에는 닿지 않습니다. 오류 로그는 12번째 실패 순간에만 찍혀서 이 행들은 로그 없이 묻힙니다 | `RefundMapper.xml:20`, `RefundProcessor.java:67-84` | 코드 확인, 행 존재는 유력 | 배포할 때 REQUESTED 행의 `attempt_count` 초기화를 담당자 승인 후 합니다. 시도 횟수를 다 쓴 건 수를 주기적으로 세어 오류 로그와 관리자 화면에 올립니다 |
| PAY-16 | Low | 메인 앱 결제 요청 발행기가 실패한 행을 백오프·상한 없이 300ms마다 다시 잡고, 행 잠금을 쥔 채 브로커 확인을 최대 5초 기다립니다. RabbitMQ 장애 중에 같은 주문의 상태 조회와 재요청이 잠금에 걸립니다 | `ticketing/messaging/PaymentRequestOutboxPublisher.java:108-134` | 유력 | 시도 횟수와 다음 시도 시각으로 백오프하고, 발행은 커밋 뒤에 합니다 |
| PAY-17 | Low | 두 서비스가 `payment_outbox` 한 테이블을 `event_type`으로 나눠 쓰는데, 인덱스 `(status, outbox_id)`에 `event_type`이 없습니다. 그래서 `FOR UPDATE SKIP LOCKED`가 상대 서비스의 행과 간격까지 잠그고, 그 잠금을 발행 확인 동안 쥡니다 | `payment-server/.../OutboxMapper.xml:10-18`, `PaymentRequestOutboxMapper.xml:17-25` | 유력 | `(status, event_type, outbox_id)` 인덱스를 스키마 담당자에게 제안하거나, 발행 트랜잭션을 READ COMMITTED로 돌립니다 |
| PAY-18 | Low | (PAY-1 수정 관련) DLQ 재투입 경보가 브로커의 `x-death` count에 기대는데, 클라이언트가 다시 발행한 메시지에서 이 값이 누적되지 않을 수 있습니다. 그러면 무한 재투입 중에도 경보가 찍히지 않습니다 | `ticketing/messaging/PaymentResultDeadLetterRedriver.java:62-68,77-87` | 유력 (RabbitMQ 4.x 동작 미확인) | 재투입할 때 자체 헤더(`x-popcon-redrive-count`)를 올리고 그 값으로 경보합니다 |

보안: 내부 토큰은 `MessageDigest.isEqual`로 비교하고, 카드·키 값을 로그에 남기는 곳이 없습니다.

## 2. 티켓팅 · 입장권 · 대기열 · 추첨 · 그룹 예매

| ID | 심각도 | 내용 | 위치 | 확신도 | 고칠 방법 |
|---|---|---|---|---|---|
| WL-1 | High | 구매권 만료(`expire`)는 결제 중인 예매가 있는지를 잠그지 않은 SELECT로 보고, `end()`에서 구매권을 잠근 뒤에는 `reservation_id`를 다시 확인하지 않습니다. 만료 직전에 누른 구매가 그 사이 커밋되면, 구매권은 EXPIRED가 되고 좌석은 다음 대기자나 AVAILABLE로 넘어가는데 구매자의 예매는 PENDING으로 남습니다. 선점 만료 조회는 `hold_member_id`가 같은 좌석만 보므로 이 예매를 영원히 정리하지 않고, 남은 항목이 `uk_active_reserved_seat`를 차지해 그 좌석은 누구도 다시 잡을 수 없습니다. 당첨 좌석 기한 초과와 구매권 포기도 같은 구조입니다 | `waitlist/service/WaitlistOfferService.java:121-127,187-203`, `lottery/service/LotteryWinService.java:348-398` | 코드 확인 ✔, 타이밍은 유력 | `end()`에서 잠근 구매권으로 `pendingReservation`을 다시 확인하고, PENDING 예매가 있으면 중단합니다 |
| LOT-1 | Medium | 추첨 회차는 추첨 상태가 CANCELLED가 아니면 직접 선점을 항상 막고, 대기 신청은 AVAILABLE 좌석이 있으면 "바로 예매해 주세요"로 거절합니다. 그래서 응모가 좌석보다 적거나 당첨 포기 뒤 맞는 대기자가 없어 AVAILABLE이 된 좌석은 팔 방법이 없습니다 | `lottery/service/LotterySaleHook.java:148-152`, `waitlist/service/WaitlistRules.java:33` | 확인 | 추첨이 끝난 회차의 직접 선점을 허용할지 설계서로 정한 뒤 한쪽을 엽니다 |
| TKT-9 | Medium | 대기실이 오픈 시각 전에는 전부 NOT_OPEN으로 거절합니다. 정책은 "오픈 10분 전 진입 시작"이라, 지금은 모두 정각에 몰려 네트워크 지연 순으로 줄이 섭니다 | `ticketing/service/TicketingWaitingRoomService.java:69` | 확인 (의도한 단순화일 수 있음) | 진입 시작 상수를 `Policy`에 두고 opensAt−10분부터 줄 서기를 받습니다. 입장 허용은 opensAt부터 합니다 |
| WL-2 | Low | 구매권·당첨 좌석 구매는 좌석 → 구매권 → 예매 순서로 잠그는데, 결제 준비와 선점 만료는 예매 → 좌석 순서입니다. 같은 예매에 동시에 들어오면 교착이 납니다 | `WaitlistOfferService.java:75-77`, `LotteryWinService.java:311-313` | 확인 | 예매 행을 먼저 잠급니다 |
| TKT-10 | Low | 양도 수락이 이미 PAYING인 양도에 다시 들어올 때 `accepted_at`을 갱신하지 않고, 만료 UPDATE는 `staleBefore`를 다시 확인하지 않습니다. 다시 연 결제창이 409로 실패할 수 있습니다 | `ticketing/service/TicketTransferService.java:159,203-207`, `TicketTransferMapper.xml:234-244` | 유력 | 수락할 때마다 `accepted_at`을 갱신하고, 만료 UPDATE의 WHERE에 시각 조건을 다시 넣습니다 |
| GRP-1 | Low | 그룹 좌석 선택이 추첨 회차인지 다시 보지 않고, 추첨 설정 저장도 진행 중인 그룹을 보지 않습니다. 지금은 TKT-7(대기실 403) 때문에 우연히 막혀 있고, TKT-7을 고치면 드러납니다 | `groupbooking/service/GroupBookingWriter.java:175-233`, `lottery/service/LotteryManageService.java:72-76` | 유력 | `selectSeats`에서 추첨 여부를 확인하고, OPEN·PAYING 그룹이 있으면 추첨 설정을 거부합니다 |
| GRP-2 | Low | 그룹 좌석을 배정할 때 멤버의 계정 상태를 다시 보지 않습니다. 참여 뒤 정지된 멤버는 결제가 막혀 그룹 전체가 8분 동안 좌석을 묶은 뒤 실패합니다 | `GroupBookingWriter.java:198-205` | 유력 | 멤버마다 `requireBookable`을 확인합니다 |
| LOT-2 | Low | 추첨 실행이 행사 상태를 보지 않아, 정지·숨김 행사도 당첨 좌석을 잡고 알림을 보냅니다 | `lottery/service/LotteryDrawService.java:494-538` | 유력 | 추첨 전에 APPROVED인지 확인합니다 |
| WL-3 | Low | 대기 신청 등급 목록에 null이 있으면 정렬에서 NPE가 나 500이 됩니다 | `waitlist/service/WaitlistService.java:202-203` | 확인 | 정렬 전에 null을 거르고 400으로 답합니다 |

문제없다고 확인한 것: 소유자 검증은 서비스 계층에서 하고, 가격은 서버가 다시 계산합니다. AVAILABLE로 바뀌는 경로는 모두 `SeatReturnService`(W-03)를 거치고, 알림은 커밋 뒤에 나갑니다. 좌석 잠금 순서는 ID 오름차순이고, 매퍼 XML에 `${}`는 없습니다.

## 3. 회원 · 인증 · 시스템 상태 · 메일

| ID | 심각도 | 내용 | 위치 | 확신도 | 고칠 방법 |
|---|---|---|---|---|---|
| AUTH-10 | Medium | 정지 회원 허용 목록이 `/api/auth/**`와 예매 취소 하나뿐입니다. 입장권 구매 취소, 대기 취소·구매권 포기, 응모 취소·당첨 포기가 403입니다. 구매권이 그대로 만료되면 제재 횟수가 쌓이고, 당첨 좌석은 24시간 묶입니다 (AGENTS.md 7장 위반) | `member/security/SuspendedMemberInterceptor.java:37-39` | 확인 ✔ | 위 취소·포기 경로를 허용 목록에 넣습니다. 공통 보안 코드라 담당자 확인이 필요합니다 |
| AUTH-11 | Medium | 소셜 가입의 추가 정보 입력에서 이메일을 바꿔도 이전 주소로 보낸 SIGNUP 토큰을 만료시키지 않습니다. `verifySignup`은 토큰이 어느 주소로 갔는지 보지 않습니다. 내 주소 A로 받은 토큰으로 남의 주소 B를 "인증됨"으로 만들 수 있어, B의 주인이 가입할 수 없게 됩니다 | `member/service/SocialLoginService.java:148-173`, `EmailVerificationService.java:179-205` | 확인 ✔ | `completeProfile`에서 `expireUnused(memberId, SIGNUP)`를 먼저 부릅니다 (`issueEmailChangeVerification`이 이미 그렇게 합니다) |
| AUTH-12 | Low | 이메일을 바꿔도 이전 주소로 보낸 비밀번호 재설정 링크가 30분 동안 유효합니다 | `member/service/MyInfoService.java:98-127`, `AccountRecoveryService.java:168-192` | 확인 | `changeEmail`에서 RESET 토큰도 만료시킵니다 |
| AUTH-13 | Low | 허용 목록의 `/api/auth/**`에 `/api/auth/social/profile`이 들어 있어, 정지된 소셜 회원이 이름·이메일·휴대폰을 바꿀 수 있습니다 | `SuspendedMemberInterceptor.java`, `SocialLoginService.java:142-175` | 확인 | 허용 목록을 로그인·로그아웃·인증 경로로 좁히거나 ACTIVE만 받습니다 |
| AUTH-14 | Low | 관계자 신청 승인이 신청자 상태를 보지 않아, 탈퇴·정지 회원도 ROLE_PARTNER가 됩니다 | `member/service/PartnerRequestService.java:97-113` | 확인 | ACTIVE가 아니면 409로 답하고, 탈퇴할 때 PENDING 신청을 정리합니다 |
| AUTH-15 | Low | 비밀번호 규칙은 64자까지 받는데 BCrypt는 72바이트를 넘으면 예외를 던집니다. 한글이 많은 비밀번호로 가입·변경·재설정하면 500입니다 | `member/service/PasswordRule.java:10,17` | 확인 | UTF-8 72바이트 이하 검사를 규칙에 넣습니다 |
| MAIL-1 | Low | 메일 재시도가 모든 노드에서 잠금 없이 같은 행을 집어, 인증·재설정 메일이 중복 발송될 수 있습니다 | `mail/service/MailDispatcher.java:65-100` | 유력 | `SchedulerLock.tryRun("mail-retry", …)`으로 감싸거나 선점 UPDATE를 둡니다 |
| SYS-1 | Low | 시스템 상태의 "소셜 로그인"이 항상 OFF입니다. `ClientRegistrationRepository`가 빈으로 등록되지 않았기 때문입니다 | `systemstatus/service/SystemStatusService.java:237-243`, `SecurityConfig.java:151` | 확인 | `SocialLoginRegistrations`를 주입받아 확인합니다 |
| SYS-2 | Low | Docker 소켓 읽기에 타임아웃이 없어, 데몬이 멈추면 서버 목록 조회 스레드가 영구히 묶입니다 | `systemstatus/service/DockerEngineClient.java:391-404` | 유력 | 읽기 타임아웃이나 `Future.get(timeout)`으로 상한을 둡니다 |
| SYS-3 | Low | "마지막 한 대" 보호가 켜진 서버에만 적용돼, 꺼진 마지막 서버는 삭제되고 콘솔에서 다시 만들 수 없습니다 | `systemstatus/service/ServerControlService.java:226,271-272` | 확인 | 같은 서비스의 컨테이너가 1대 이하이면 삭제를 거부합니다 |

Redis 세션 JSON(RDS-1 수정): 세션에 들어가는 값은 모두 허용 목록이나 믹스인에 포함됩니다. 빠진 클래스는 찾지 못했습니다. `DefaultSavedRequest`와 `OAuth2AuthorizedClient`의 왕복 테스트는 저장소에 없습니다.

## 4. 행사 · 검색 · 리뷰 · 판매처

| ID | 심각도 | 내용 | 위치 | 확신도 | 고칠 방법 |
|---|---|---|---|---|---|
| ES-6 | High | 검색 엔진 사용 여부(`ready`)는 서버 메모리 값이고, 전체 색인을 직접 한 서버에서만 true가 됩니다. 전체 색인은 Redis 락(25초, 주기 30초, 풀지 않음)을 잡은 서버만 합니다. 락을 못 잡는 서버의 검색은 계속 MySQL `LIKE '%kw%'`로 가서, spring 3대 구성에서 검색 결과와 하이라이트가 서버마다 달라집니다. Redis가 죽으면 어떤 서버도 색인하지 않습니다 | `search/service/EventIndexScheduler.java:48-51`, `EventIndexService.java:82-84,109`, `common/lock/SchedulerLock.java:60-69` | 확인 ✔ (리더가 락을 계속 차지하는 부분은 유력) | 검색 가능 여부를 "인덱스가 있고 엔진이 응답하는지"로 판단하거나, 전체 색인 완료 여부를 Redis·ES에 공유합니다 |
| ES-7 | Medium | (ES-4 수정이 불완전) 락 TTL 25초를 작업 중에 연장하지 않습니다. 전체 색인이 25초를 넘기면 다른 서버가 겹쳐 색인하고, 늦게 쓴 옛 stamp 문서를 `deleteNotSyncedSince`가 지워 다음 전체 색인(6시간)까지 검색에서 빠집니다 | `EventIndexScheduler.java:48`, `EventIndexService.java:92-109` | 유력 | 작업 중 TTL을 연장하고, 끝나면 소유자를 확인한 뒤 지웁니다. `version_type=external`을 씁니다 |
| EVT-1 | Low | 리뷰 목록과 관련 상품 목록이 행사 공개 여부를 보지 않아, 숨김·반려 행사의 리뷰와 상품을 비회원도 봅니다 | `review/service/ReviewService.java:64-72`, `seller/service/ProductService.java:34` | 확인 | 행사가 공개 상태가 아니면 404로 답합니다 |
| EVT-2 | Low | 태그 중복은 `toLowerCase`로만 거르는데 PK 정렬 규칙은 악센트와 전각·반각도 같다고 봅니다. `["cafe","café"]`면 DuplicateKey로 행사 등록·수정 전체가 500입니다 | `event/service/EventExtrasWriter.java:51` | 확인 | NFKC 정규화 뒤 중복을 거르거나 400으로 바꿉니다 |
| EVT-3 | Low | 회차 표의 "예매 가능"이 마감만 보고 오픈 시각은 보지 않아, 오픈 전에도 버튼이 켜지고 누르면 오류가 납니다 | `event/service/EventScheduleService.java:83-85` | 확인 | 오픈 시각 조건을 함께 봅니다 |
| SEL-1 | Low | 연결한 행사가 숨겨지면 판매처 상품 수정(숨기기 포함)이 모두 400으로 막힙니다 | `seller/service/SellerService.java:144-158` | 확인 | 이미 연결된 ID는 검증에서 뺍니다 |
| EVT-4 | Low | 찜 추가·삭제가 `event.wish_count`를 갱신하지 않아 항상 0(또는 시드 값)입니다. 지금 화면은 이 값을 쓰지 않습니다 | `event/service/WishlistService.java:30-42` | 확인 | 행이 실제로 바뀌었을 때만 조건부로 ±1 합니다 |

관계자 행사 등록·승인·낙관적 락 코드는 `ticketing`·`entry`의 등록 서비스에 있어 이 영역에서는 보지 않았습니다. 티켓팅 점검에서 소유자 검증은 정상으로 확인했습니다.

## 5. 펀딩 · 숙소 · 추천 · 티켓북 · 실습

| ID | 심각도 | 내용 | 위치 | 확신도 | 고칠 방법 |
|---|---|---|---|---|---|
| FUND-1 | Medium | 후원 선점에 요청 빈도 제한도, 회원당 결제 대기 건수 상한도 없습니다. 계정 몇 개로 팬버스 좌석을 10분마다 다시 잡아 계속 묶어 둘 수 있습니다. 숙소는 결제 대기를 2건으로 막고, 입장권은 빈도를 제한합니다 | `funding/service/FundingPledgeService.java:83-127` | 유력 | Redis 선점 빈도 제한과 회원당 PENDING 상한을 둡니다 |
| TB-1 | Low | 메모 저장의 DuplicateKey 복구 코드가 REPEATABLE READ 스냅샷 때문에 항상 null을 받아, 두 번 연속 저장하면 500입니다 | `ticketbook/service/TicketbookService.java:99-106` | 확인 ✔ | `INSERT ... ON DUPLICATE KEY UPDATE` 한 문장으로 바꿉니다 |
| STAY-1 | Low | 숙소 예약의 가격 조회가 재고 차감 뒤에 옛 스냅샷을 읽습니다. 관계자가 가격을 바꾸는 중이면 옛 가격으로 계산되고, 그 사이 날짜 행이 생기면 500입니다. "차감하며 잠근 행이라 바뀌지 않는다"는 주석이 틀렸습니다 | `stay/service/StayBookingService.java:111` | 유력 | 가격 조회를 `FOR SHARE`로 바꾸거나 READ COMMITTED로 돌립니다 |
| STAY-2 | Low | 관계자 예약 목록이 만료·미결제 취소 예약의 이름과 연락처까지 돌려줍니다 | `StayMapper.xml:159-167` | 유력 (설계 의도 확인 필요) | 확정·결제 후 취소 건만 연락처를 내보냅니다 |
| FUND-2 | Low | 후원 만료(후원 → 리워드 → 버스)와 정산(펀딩 → 버스 → 후원)의 잠금 순서가 엇갈려 일시적인 교착이 납니다 | `FundingPledgeService.java:261-266`, `FundingSettlementService.java:59-61` | 유력 | 만료도 펀딩 행을 먼저 잠급니다 |
| REC-1 | Low | 취향 월드컵 시작에 회원 잠금이 없어, 동시에 두 번 시작하면 진행 중인 판이 2개 생기고 점수가 두 번 더해질 수 있습니다 | `recommend/service/TasteTournamentService.java:84-99` | 유력 | 회원 행을 먼저 잠급니다 |
| LAB-1 | Low | (실습 프로필 전용) 대기실 실습의 입장 허용 확인과 줄 넣기가 원자적이지 않고, 철자가 틀린 미완성 엔드포인트 `/study/watiting-room/{roomid}/make`가 남아 있습니다 | `lab/waitingroom/service/WaitingRoomLessonService.java:460-502`, `WaitingRoomPracticeController.java:166-171` | 유력 | Lua로 원자화한 저장소를 쓰고, 미완성 엔드포인트는 지웁니다 |

문제없다고 확인한 것: 리워드·버스 좌석·숙소 재고는 모두 조건부 UPDATE 한 번으로 바꾸고, 숙소 재고는 날짜 오름차순입니다. 재고 반환은 한 번만 되고, 중복 승인 메시지가 와도 두 번 환불되지 않습니다. AI 어시스턴트에는 데이터를 읽는 도구가 없습니다.

## 6. 프론트엔드

| ID | 심각도 | 내용 | 위치 | 확신도 | 고칠 방법 |
|---|---|---|---|---|---|
| FE-3 | High | 추첨 당첨 좌석 결제, 당첨 포기, 응모 취소 화면이 `WaitlistView`에만 있는데, 이 화면은 `FEATURES.waitlist=false`라 "준비 중"만 뜹니다. 추첨 응모는 켜져 있습니다. 당첨자는 결제할 곳이 없어 24시간 뒤 몰수됩니다 | `featureFlags.ts:9`, `App.tsx:1109,1156`, `TicketingLotteryPanel.tsx:86` | 확인 ✔ | 추첨 부분을 플래그와 상관없이 그리거나 별도 탭으로 뺍니다 |
| FE-4 | Medium | 판매 마감 시각이 되면 예매 흐름이 언마운트됩니다. 서버는 마감 뒤에도 기존 선점의 결제를 받는데, 내 티켓은 CONFIRMED·CANCELLED만 보여 줘 결제를 이어 갈 곳이 없습니다 | `TicketingDetailPage.tsx:189-195,239` | 확인 | 진행 중인 선점이 있으면 흐름을 유지하고, 새 선점만 막습니다 |
| FE-5 | Medium | 알림 링크에서 `tab`만 꺼내 넘기고 나머지 쿼리를 지웁니다. 펀딩 알림은 상세 대신 목록, 추첨 취소 알림은 티켓팅 목록으로 갑니다 | `NotificationBell.tsx:129-135`, `App.tsx:497-503` | 확인 | 같은 출처 링크는 쿼리 전체를 해석해 전용 이동 함수로 보냅니다 |
| FE-6 | Medium | 입장권 선점 카운트다운이 서버의 `LocalDateTime`을 브라우저 시간대로 해석하고 브라우저 시계와 비교합니다(공통 규칙 1 위반). 시계가 빠르거나 시간대가 앞선 PC에서는 선점 직후 결제 버튼이 꺼집니다. 후원 결제 대기 표시도 같습니다 | `EventSchedulePanel.tsx:391-399`, `MyFundingPledgesPage.tsx:82-83` | 확인 | 응답에 `serverNow`를 넣고 `StayBookingModal`처럼 계산합니다 |
| FE-7 | Low | 소셜 계정 연결 결과 쿼리를 지연 로드 청크가 읽기 전에 App이 주소를 덮어써서, 연결 결과 안내가 뜨지 않습니다 | `MyInfoPage.tsx:30-45`, `App.tsx:306-361` | 확인 | App 첫 effect에서 읽어 prop으로 넘깁니다 |
| FE-8 | Low | 주소의 `?socialError=` 문구를 그대로 로그인 창 오류로 보여 줘, 가짜 안내 링크를 만들 수 있습니다 | `App.tsx:204,221-224`, `AuthModal.tsx:170` | 확인 | 오류 코드만 받고 정해 둔 문구로 바꿉니다 (`paymentFail.ts`와 같은 방식) |
| FE-9 | Low | 입장권 구매가 HOLD일 때 내 티켓 카드에 결제 버튼이 없어, 결제창을 닫으면 만료까지 기다려야 합니다 | `MyTicketsPage.tsx:306-311` | 확인 | `OrderPaymentPanel kind="entry"`를 붙입니다 |
| FE-10 | Low | 받은 양도가 완료·실패로 바뀌면 카드가 목록에서 빠지면서 결과 안내도 사라집니다 | `MyTicketsPage.tsx:331-347` | 확인 | 결과 메시지를 부모가 보관합니다 |
| FE-11 | Low | QR 모달에서 요청 중에 탭이 다시 보이면 조회 사슬이 둘로 늘어나, 탭 전환을 반복할수록 요청이 배로 늡니다 | `TicketQrModal.tsx:21-40` | 확인 | 진행 중 플래그나 세대 번호로 이전 사슬을 무시합니다 |
| FE-12 | Low | 인기순 목록을 offset 페이지 4개로 동시에 받아 id 중복을 거르지 않아, 같은 행사가 두 번 나오거나 빠질 수 있습니다 | `api/events.ts:73-80` | 유력 | `event_id`로 중복을 거릅니다 |
| FE-13 | Low | 관리자 회원·관계자 신청 목록 조회에 취소가 없어, 필터를 빨리 바꾸면 이전 응답이 그려집니다 | `AdminMemberPanel.tsx:151-190` | 확인 | effect에서 AbortController를 씁니다 |

문제없다고 확인한 것: 프론트가 부르는 `/api/...` 경로는 백엔드 매핑과 모두 맞습니다. CSRF 헤더는 상태를 바꾸는 요청과 업로드에 붙습니다. `dangerouslySetInnerHTML`·`innerHTML`은 쓰지 않습니다.

## 보지 못한 곳

- `ticketing/seatmap/ai/*`, `SeatMapChatService.java` 120행 이후.
- 프론트엔드
  - 관계자 배치도 편집기 `components/seatmap/*`.
  - 플래그로 꺼진 `TicketingGroupBooking.tsx`, `GatheringsView.tsx`.
  - 쓰이는 곳이 없는 위젯.
  - 큰 화면(`AuthModal`, `EventRegistrationPage`, `AdminConsole` 등)은 effect와 제출 경로만 봤습니다.
- `payment-server` 테스트 일부는 이름만 봤습니다.

---

## 부록: 블랙박스 테스트와 수정 (2026-12-07, 커밋 전)

- **대상:** 기본 스택(`compose.yaml`, http://127.0.0.1:8080, 팀 DB `popcon_test`).
- **테스터 6개 영역:**
  - BBA 회원·인증
  - BBB 행사·검색·리뷰
  - BBC 좌석 예매
  - BBD 입장권·펀딩·숙소·판매처·추첨·대기열
  - BBE 관계자·관리자
  - BBF 브라우저 화면
- **테스트 데이터:** 모두 `[BB테스트]` 접두어를 붙인 행사, 그리고 `bbtest_*`, `lt00xx`, `bb*` 계정입니다.

### 고친 것

| 영역 | 항목 |
|---|---|
| 공통 | X-Forwarded-For 위조로 IP 판정 우회(BBD-1). 기본값은 프록시를 믿지 않고, NGINX 구성만 `POPCON_TRUSTED_PROXIES` 사용. /api 오류 본문 `{message}` 통일(BBA-7, BBE-8, BBB-10, BBF-21). 공통 페이징 일관성(BBB-8) |
| 회원 | 잠금 안내(BBA-2), 입력 문구(BBA-3·4·8), 생년월일 하한(BBA-5), 형식 검사(BBA-6, BBF-8), 로그아웃 시 SSE 종료(BBA-9), 가입·내 정보 폼(BBF-9·25), 탈퇴 회원 표시(BBF-27) |
| 회원·신규 | 기존 회원의 관계자 신청·재신청·유형 추가(BBE-4, 사용자 결정), 관리자 목록 필터 400(BBE-12) |
| 행사·검색 | 부호 붙은 연도 500(BBB-1), 리뷰 작성 시점(BBB-2), 신고 리뷰 재게시(BBB-3), 최근 검색어 교착(BBB-6), 정지 회원(BBB-7), 파라미터 검증(BBB-9), 응답 값·문구(BBB-12), 회차별 판매 종료(BBE-13) |
| 등록·심사 | 가격 상한(BBE-1), 연도·날짜 범위(BBE-2, BBE-7, BBD-4), 승인 version 확인(BBE-3, 지정석), 빈 추첨 취소(BBE-5), SEAT 수량(BBE-10), 주소로 지역 코드 채우기(BBB-11), 관계자 화면(BBF-26) |
| 좌석 예매 | 빈 목록 전체 취소(BBC-4), 회차·대기실 상태 코드와 문구(BBC-1·2, BBE-9), 양도 입력(BBC-3), 선점 실패 문구(BBC-5), QR 서명 먼저 확인(BBC-6), 환불 상태(BBC-8), 결제 사전 검증(BBC-10), 취소 알림(BBF-19), 선점 조회·포기와 이어서 결제(BBC-9, BBF-4), 잔여석 갱신(BBF-5), 배치도·내 티켓 표시(BBF-16·17·18·29) |
| 입장권·펀딩·숙소 | 객실 재고 상한(BBD-2), 선점 중 매진 표시(BBD-3), 지역 코드 일치(BBD-7), 후원 수량 문구(BBD-8), 환불 수량 반환(BBD-9), 추첨 뒤 안내(BBD-10 일부), 확정 구매 DELETE(BBD-12), 화면 갱신·날짜 형식(BBF-6·13·14·23), 승인된 숙소 수정 시 재심사(BBD-6, 사용자 결정) |
| 프론트 | 첫 로드 때 전체 행사 26페이지 조회 제거(BBF-1), 리모콘 겹침(BBF-10), 예매 기간 연도(BBF-11), 도우미 수수료 안내(BBF-15), INFO·ENTRY 상세 섹션(BBF-22), 내 숙소 메뉴(BBF-23), 접근성(BBF-28), 카테고리 중복 읽기(BBF-12) |

### 고치지 않은 것과 결정이 필요한 것

- **환경**
  - 기본 스택은 8080을 직접 열기 때문에 모든 접속자가 Docker 게이트웨이 IP 하나로 보입니다. IP별 로그인 실패 제한은 정책대로 유지했습니다(BBA-1, 사용자 결정). 운영 배포에서는 NGINX 주소를 `POPCON_TRUSTED_PROXIES`에 넣어야 합니다.
  - 팀 DB 시계가 앱보다 약 58초 빠릅니다(BBE-11 외). DB 서버 시계(NTP)를 맞춰야 합니다.
  - DB 기본값 시각과 Java 시각을 섞어 비교하는 곳은 아래와 같습니다. 고치지 않았습니다.
    - 결제 재확인 `PaymentMapper.xml:115`
    - 인증·재설정 메일 재발송 대기 `EmailVerificationMapper`, `MemberMapper.xml:229`
    - 메일 재시도
- **결정 대기 (사용자가 답하지 않음)**
  - 입장권 구매를 티켓북에 넣을지(BBB-4)
  - 0원 숙소를 막을지, 또는 무료 확정 경로를 둘지(BBD-5)
- **결정 필요**
  - 숙소 재심사 대상에 체크인·체크아웃 시각을 넣을지, 심사 중 옛 승인본을 공개할지(DDL 필요)
  - ENTRY 승인 version 컬럼(DDL)
  - 이미 등록된 장소의 지역 코드 소급
  - 추첨 회차의 대기열 정책(BBD-10)
  - 관리자 계정의 관계자 신청 차단과, 가진 유형이 섞인 신청을 409로 거절한 것
- **기능 공백**
  - 관리자 행사 숨김·정지(BBE-6)
  - ENTRY 행사 수정 API(BBE-14)
  - 지도 탐색용 위치 검색 API (지도 탭은 처음 열 때 아직 전체 목록을 받습니다)
  - 여러 서버(cluster)에서 로그아웃할 때 다른 서버의 SSE 종료
- **데이터:** 지역 목록 중복(BBF-24), 이미 틀어진 펀딩 2·5의 판매 수량
- **테스트하지 못함:** 배정한 `lt0101` 이후 계정이 팀 DB에 없었습니다. 그래서 여러 계정이 같은 좌석·재고를 동시에 사는 경우, 양도 수락·거절, 대기열 순서는 블랙박스로 확인하지 못했습니다(단위·SQL 테스트만 있음).

### 검증

- **메인 테스트:** 1072건, 실패 0, 건너뜀 59
- **프론트:** `tsc`, `vite build` 통과
- **스택 재기동 뒤 HTTP 재시험:** 20개 항목 통과
  - 확인한 항목: 오류 본문, 연도 400, 페이징, 빈 취소 목록 400, 없는 회차 404, 대기실 미입장 문구, 환불 상태 REFUNDED, 확정 입장권 DELETE 409, 관리자 필터 400, 관계자 신청 현황, 월드컵 크기 400, XFF 위조 클릭 미집계
  - 동시 검색 저장 15건: 교착 0건이고 정확히 10건 유지
- **브라우저:** 홈 첫 로드의 `/api/events` 요청이 26건에서 2건으로 줄었습니다.
