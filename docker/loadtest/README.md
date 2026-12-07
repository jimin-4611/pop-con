# 티켓팅·결제 부하 테스트 환경

한 PC에서 Spring 여러 대가 함께 동작하는지 검증하는 환경입니다. 여러 호스트에서의 실제 처리 용량은 배포 환경에서 따로 측정합니다.

## 구성

| 컨테이너 | 역할 |
|---|---|
| `nginx` | 브라우저 요청을 Spring A·B·C로 분산, IP별 요청 빈도 제한 |
| `spring-a` `spring-b` `spring-c` | 같은 이미지. 로그인, 대기실(T-18), 좌석 선점(T-06), 결제 요청(T-07), 예매 확정(T-08) |
| `redis` | 로그인 세션 공유, 대기실 순번·입장 만료 시각, 회원별 선점 요청 횟수 |
| `mysql` | 좌석·예매 데이터, 결제 승인 기록, 아웃박스 |
| `payment` | PG 테스트 승인 요청, 승인 결과 저장, 아웃박스 발행·재시도, 결과 불명확 건 재확인 |
| `rabbitmq` | 승인 결과를 지속성 큐에 보관하고 Spring에 전달 |
| `mock-pg` | 외부 PG 대역. 지연·거절·응답 유실을 흉내 냄 (기준 8개 외 추가) |

Spring은 `local,cluster` 프로필로 뜹니다. `cluster` 프로필에서만 Redis 세션과 예매·결제 흐름이 켜지므로, 기존 `compose.yaml`·`compose.team-dev.yaml` 실행에는 영향이 없습니다.

## 실행

```powershell
docker compose -f compose.loadtest.yaml up -d --build --wait
```

| 주소 | 용도 |
|---|---|
| http://localhost:8090 | NGINX (서비스 입구) |
| http://localhost:15672 | RabbitMQ 관리 화면 (`popcon` / `popcon-rabbit`) |
| `127.0.0.1:3309` | MySQL (`popcon_dev` / `popcon-dev-db`) |
| http://localhost:8092/mock-pg/admin/settings | 모의 PG 장애 설정 |

테스트 계정은 `lt0001` ~ `lt1000`과 데모 계정이고, 비밀번호는 모두 `PopconDev!2026`입니다. 행사 **팝콘 부하 테스트 공연**(500석, 1인 4매)이 들어 있습니다. 모두 이 로컬 스택에서만 쓰는 공개 테스트 값입니다.

종료는 `docker compose -f compose.loadtest.yaml down`, 데이터까지 지우려면 뒤에 `-v`를 붙입니다. 초기 SQL은 빈 DB 볼륨을 처음 만들 때만 실행됩니다.

## 토스페이먼츠 테스트 결제 (T-07)

기본은 모의 PG입니다. 실제 결제창으로 확인하려면 [토스 개발자센터](https://developers.tosspayments.com)에 가입하고 **API 개별 연동 키**의 테스트 키(`test_ck_...`, `test_sk_...`)를 프로젝트 루트 `.env`에 넣습니다. 값은 커밋하지 않습니다.

```
POPCON_PG_PROVIDER=toss
TOSS_CLIENT_KEY=test_ck_...
TOSS_SECRET_KEY=test_sk_...
```

결제 서버만 다시 띄우면 됩니다.

```powershell
docker compose -f compose.loadtest.yaml up -d --wait payment
```

흐름은 결제 준비(선점 연장, 주문 키·금액 발급) → 토스 결제창(카드 인증) → 이 사이트로 돌아와 승인 요청 → 결제 서버가 금액·주문 키를 다시 확인하고 토스 승인 API 호출 → RabbitMQ로 예매 확정입니다. 테스트 키라 실제로 돈이 나가지 않습니다. 예매 취소·양도 환불은 같은 결제를 토스 부분 취소 API로 돌려줍니다. 시크릿 키가 `test_sk_`로 시작하지 않으면 결제 서버가 뜨지 않습니다.

## 기존 MySQL에서 결제용 로컬 DB 사용

기존 `pop_con`의 `mysql-local` 컨테이너에 로컬 데이터 사본 `popcon_local_booking`을 준비합니다. 복제 DB에 [결제·티켓·환불 SQL](../team-dev/mysql/03-ticketing-after-sale.sql)을 적용하고, 기존 로컬 앱 계정에 복제 DB의 조회·등록·수정·삭제 권한을 줍니다. 스키마 준비는 Compose 실행과 별도로 수행합니다.

아래 명령은 `popcorn_main_y` 작업 폴더에서 실행합니다. `--env-file`은 기존 로컬 MySQL의 계정 설정을 읽습니다.

```powershell
docker compose --env-file ../pop_con/.env -f compose.loadtest.yaml -f compose.local-db.yaml up -d --build --wait nginx
```

접속 주소는 `http://127.0.0.1:8081`입니다. 예매 Spring과 결제 서버는 `mysql-local:3306/popcon_local_booking`을 사용합니다. 좌석 선점부터 결제 승인·예매 확정까지 모의 PG와 전용 RabbitMQ에서 확인할 수 있습니다.

## 검증 스크립트

검증 스크립트와 k6는 **모의 PG**로 돌립니다. 결제 키 없이 결제를 요청하고, PG 거절·응답 유실을 모의 PG로 흉내 내기 때문입니다. `.env`에 `POPCON_PG_PROVIDER=toss`가 있으면 결제 서버가 토스 모드로 떠서 결제 요청이 400으로 막히므로, 먼저 결제 서버를 모의 PG로 다시 띄웁니다. k6 실행 도우미(`run-ticketing-open.ps1`)는 이 단계를 자동으로 합니다.

```powershell
$env:POPCON_PG_PROVIDER='mock'; docker compose -f compose.loadtest.yaml up -d --wait payment
```

```powershell
node docker/loadtest/scripts/verify-ticketing.mjs
node docker/loadtest/scripts/verify-ticketing.mjs --chaos
```

확인하는 것:

1. 로그인 세션이 Spring 3대 어디서든 유지되는지
2. 대기실 입장이 행사 전체 기준으로 처음 50명, 이후 1초마다 입장 속도만큼인지 (Redis 기록으로 판정)
3. 같은 좌석에 100명이 동시에 선점하면 정확히 1명만 성공하는지
4. 좌석 10개를 99명이 2매씩 경쟁해도 겹치는 좌석이 없는지
5. 결제 버튼 5번 동시 클릭에도 결제 기록·메시지가 1건인지, 예매가 확정되는지
6. 선점이 만료되면 좌석이 반환되는지
7. PG가 거절하면 예매가 취소되고 좌석이 반환되는지
8. PG가 승인하고 응답을 잃어버려도, 결제 서버가 PG에 다시 물어 확정하는지
9. (`--chaos`) RabbitMQ가 꺼진 동안 아웃박스에 남고, Spring이 전부 꺼진 동안 큐에 남고, 복구되면 확정되는지
10. 최종 데이터 정합성 (BOOKED 좌석 수 = 확정 좌석 수, 승인 결제 수 = 확정 예매 수, 발행 대기 0, DLQ 0)

실행할 때마다 다른 회원 100명을 씁니다 (1인 4매 제한 때문에 10회까지). 더 돌리려면 `down -v`로 초기화합니다.

## k6 예매 오픈 시나리오

[k6/ticketing-open.js](k6/ticketing-open.js)는 회원 한 명당 VU 하나로 진행합니다. 오픈 전 30초 동안 나눠서 로그인하고, 같은 오픈 시각에 몰려서 대기실 → 좌석 선점(409면 다시 고름) → 결제 → 확정 대기까지 갑니다. 실행 도우미가 NGINX 제한 상향, 대기실 초기화, **JVM 예열**, 끝난 뒤 DB 요약(판매 좌석, 결제, 중복 판매 0건)까지 해 줍니다.

```powershell
.\docker\loadtest\k6\run-ticketing-open.ps1 -Users 300 -UserOffset 0
```

- 예열: 측정 전에 예열용 행사(별도 500석)에서 lt0851~lt1000 150명이 같은 흐름을 한 번 돕니다. 운영 서버는 늘 데워져 있으므로, 기동 직후 느린 구간을 측정에서 뺍니다. `-SkipWarmup`으로 끌 수 있습니다.
- 회원이 1인 4매 제한에 걸리지 않게 실행마다 `-UserOffset`을 바꿉니다. 예열을 쓰면 측정은 lt0001~lt0850 안에서 합니다.
- 로그인은 BCrypt라 CPU를 많이 씁니다. `-LoginSpreadSeconds`를 줄이면 이 PC에서는 CPU가 포화되어 로그인 응답이 크게 늘어납니다.
- 예열 약 2분 + 측정 약 1~2분 걸립니다 (대기실 입장 속도는 아래 자동 조절을 따름).
- 남은 좌석보다 수요가 많으면 매진까지 갑니다. 다 팔리면 `down -v` 후 다시 띄웁니다.
- 임계값: 선점·좌석 조회 p95 1초, 결제 요청 p95 3초, 결제 → 확정 p95 10초, 결제한 사람 100% 확정, 실패율 1% 미만.

## Spring 서버별 지표 (Grafana)

Grafana 대시보드 맨 아래 **Spring 서버별 (A · B · C)** 줄에서 서버마다 CPU, 초당 요청 수, 예매 API 응답 시간 p95, DB 커넥션 풀(사용 중·대기), 요청 처리 스레드, 힙 메모리, GC 시간, 수집 상태를 봅니다.

- Spring이 `cluster` 프로필에서만 Actuator 지표 주소(`/actuator/prometheus`)를 **Docker 내부 전용 포트 9080**에 엽니다. NGINX·호스트로는 열리지 않고, 다른 프로필은 꺼져 있습니다 (`application.yaml`의 `management.server.port: -1`).
- Prometheus가 5초마다 `spring-a/b/c:9080`에서 가져갑니다 ([monitoring/prometheus.yml](monitoring/prometheus.yml)).
- 이 지표에는 k6 실행 이름(`testid`)이 붙지 않으므로, 측정 시각으로 시간 범위를 맞춰서 봅니다.
- Spring 1대 측정(`-SpringCount 1`)에서는 B·C가 "수집 안 됨(0)"으로 보이는 것이 정상입니다.

## 대기실 입장 속도 자동 조절 (T-18)

오픈 직후 회차마다 50명을 바로 들여보내고, 그다음부터는 1초마다 **입장 속도(전체 회차 합, 명/초)** 만큼 들여보냅니다. 입장 속도는 서버 부하로 자동으로 정합니다.

1. Spring마다 1초마다 자기 부하를 Redis에 보고합니다 (`popcon:server-load:*`). 보고 항목은 최근 5초간 예매 API(`/api/ticketing/**`, 대기실 조회 제외) 응답 시간 p95, 처리 중인 요청 수, DB 커넥션을 기다리는 스레드 수, CPU 사용률입니다.
2. 2초마다 Spring 한 대(Redis 잠금으로 고름)가 모든 보고를 모아 속도를 바꿉니다.
   - 한 대라도 p95 800ms 이상, 커넥션 대기 5개 이상, CPU 90% 이상이면 과부하로 보고 **절반**으로 줄입니다.
   - 모든 서버가 p95 400ms 이하, 커넥션 대기 0, CPU 75% 미만이고 줄 선 사람이 있으면 **4명/초**씩 올립니다.
   - 그 사이면 그대로 둡니다. 범위는 1~60명/초, 시작값은 4명/초입니다.
   - 줄 선 사람이 60초 동안 없으면 시작값으로 돌아가 다음 오픈 몰림에 대비합니다.
3. 판매 중이고 줄 선 사람이 있는 회차끼리 속도를 나눠 씁니다. 오픈 전 대기실의 줄은 속도 조절에 넣지 않습니다. 회차가 속도보다 많으면 회차마다 1명씩 들여보내는 간격을 늘려 전체 속도를 넘지 않게 합니다. 대기 화면의 예상 시간도 지금 속도로 계산합니다.

값은 모두 `Policy.java`의 `[T-18]` 항목에 있습니다. 지금 속도와 서버별 부하는 관리자 API `GET /api/admin/waiting-room/admission`에서 봅니다. 속도가 바뀔 때마다 Spring 로그에 `[T-18] 대기실 입장 속도 a → b명/초 (이유)`가 남습니다.

### 고정 속도로 Spring 대수·DB 풀 비교

비교 테스트는 기존 로컬 DB와 분리된 Compose 프로젝트에서 실행합니다. 최초 초기화 때 같은 배치도와 가격의 500석 행사 A·B·C가 생깁니다. 각 행사를 한 번씩 쓰면 매번 최초 좌석 재고를 비교할 수 있습니다. 아래 명령은 첫 50명 이후 초당 10명으로 고정한 단일 회차 실험입니다.

```powershell
# 저장소 루트에서 실행. 첫 명령에서만 이미지를 다시 빌드합니다.
.\docker\loadtest\k6\run-ticketing-open.ps1 -ProjectName popcon-rate-check -Build -ComparisonRound A -SpringServers 1 -FixedAdmissionRate 10 -HikariPoolSize 10 -WarmupUsers 50 -WarmupOffset 850
.\docker\loadtest\k6\run-ticketing-open.ps1 -ProjectName popcon-rate-check -ComparisonRound B -SpringServers 3 -FixedAdmissionRate 10 -HikariPoolSize 10 -WarmupUsers 50 -WarmupOffset 900
.\docker\loadtest\k6\run-ticketing-open.ps1 -ProjectName popcon-rate-check -ComparisonRound C -SpringServers 1 -FixedAdmissionRate 10 -HikariPoolSize 15 -WarmupUsers 50 -WarmupOffset 950
```

각 실행의 사용자 수, 좌석 선택 방식, 로그인 분산 시간과 매수는 같게 둡니다. 화면 연결만 점검할 때는 `-Users 65 -SeatsPerUser 1 -SkipWarmup`을 추가할 수 있습니다. `-FixedAdmissionRate 0`은 기존 자동 조절이며, 고정 모드에서도 DB 대기와 응답 지연을 수집합니다. k6는 Compose 컨테이너로 실행됩니다.

Grafana의 **팝콘 티켓팅 부하 테스트 → Spring 대수 · 커넥션 풀 비교**에서 `measure-s1-p10-fixed10-…`, `measure-s3-p10-fixed10-…`, `measure-s1-p15-fixed10-…` 실행을 선택합니다. 완료율·전체 시간과 선점 p95를 함께 보고, 입장 허가 시점과 서버별 커넥션 대기를 대조합니다. 이전 실행이 보이지 않으면 대시보드 시간 범위를 넓힙니다.

외부 테스트 DB에 연결할 때는 해당 PowerShell에 `POPCON_LT_DB_HOST`, `POPCON_LT_DB_PORT`, `POPCON_LT_DB_NAME`, `POPCON_LT_DB_USER`, `POPCON_LT_DB_PASSWORD`를 설정하고 `-ExternalTestDatabase`를 추가합니다. 이 모드에서는 Compose의 MySQL이 뜨지 않습니다. 대상은 현재 스키마와 테스트 계정·행사가 갖춰진 테스트 DB여야 하며 테스트가 예매 기록을 남깁니다. 실행기는 모의 PG를 사용합니다.

## 정적 파일 캐시와 이미지 빌드

- **NGINX 정적 캐시**: Spring과 동일한 Vite 빌드의 `/popspot/assets/` 파일을 NGINX 이미지에 포함합니다. NGINX가 직접 응답하고 브라우저는 해시 파일을 1년(`immutable`) 캐시합니다. `X-Popcon-Static: nginx`로 직접 응답을 확인할 수 있습니다. 해시 없는 이미지·파비콘의 기존 1시간 프록시 캐시는 유지하고, `index.html`은 최신 빌드의 파일명을 받도록 Spring으로 전달합니다.
- **압축은 한 번만**: Spring(`cluster` 프로필)이 gzip으로 압축하고 NGINX는 압축본을 캐시해 그대로 내보냅니다. gzip을 못 받는 클라이언트에는 NGINX가 풀어서 줍니다.
- **캐시 유지**: 캐시 폴더가 `nginx-cache` 볼륨이라 NGINX 컨테이너를 다시 만들어도 남습니다.
- **이미지는 한 번만 빌드**: `spring-a`가 빌드한 이미지를 B·C가 같이 쓰고, `payment`가 빌드한 이미지를 `mock-pg`가 같이 씁니다.
- **레이어 분리**: jar를 라이브러리(약 94MB)와 우리 코드(약 5MB) 층으로 나눠, 코드만 고치면 5MB 층만 다시 만들어집니다.
- 비교 측정: `k6 run docker/loadtest/k6/static-assets.js` (첫 화면 3,000번, Spring까지 간 요청 수와 받은 바이트를 셈)

## NGINX 요청 제한과 k6

기본값은 IP당 API 30r/s(버스트 60), 좌석 선점 10r/s(버스트 20)입니다. k6나 검증 스크립트처럼 한 IP에서 많은 사용자를 흉내 내면 이 제한에 걸리므로, 부하 테스트 때는 올려서 띄웁니다.

```powershell
$env:NGINX_API_RATE='3000r/s'; $env:NGINX_API_BURST='6000'; $env:NGINX_HOLD_RATE='3000r/s'; $env:NGINX_HOLD_BURST='6000'
docker compose -f compose.loadtest.yaml up -d nginx
```

회원 단위 선점 제한(10초 5회)은 Spring이 Redis로 따로 걸기 때문에 NGINX 설정과 관계없이 유지됩니다. 응답의 `X-Upstream` 헤더로 어느 Spring이 처리했는지 볼 수 있습니다.

## 용량 설정값

10,000명 테스트에서 드러난 한계를 반영한 값입니다. 바꾼 뒤에는 해당 컨테이너를 다시 만들어야 적용됩니다 (`docker compose -f compose.loadtest.yaml up -d`).

| 항목 | 값 | 위치 |
|---|---|---|
| NGINX 동시 접속 | `worker_connections 16384`, `worker_rlimit_nofile 65536` | [nginx/nginx.conf](nginx/nginx.conf) (템플릿 아님) |
| Spring 제외 규칙 | `max_fails=3 fail_timeout=5s` (연결이 3번 실패한 서버를 5초만 제외), 연결 대기 2초, 연결 오류 시 다른 서버로 1회 재시도 | [nginx/templates/default.conf.template](nginx/templates/default.conf.template) |
| Spring 메모리 | `mem_limit: 1280m`, 힙은 그 60% (`-XX:MaxRAMPercentage=60`) | `compose.loadtest.yaml` |
| DB 커넥션 풀 | `POPCON_DB_POOL_SIZE` (기본 30). Spring 3대 × 30 + 결제 서버 최대 20 = 110 < MySQL `--max-connections=300` | `compose.loadtest.yaml` |
| MySQL | `--innodb-buffer-pool-size=1G`, `mem_limit: 2g` | `compose.loadtest.yaml` |
| Redis | `maxmemory 512mb`, `noeviction`, `tcp-backlog 1024` | [`docker/redis/redis.conf`](../redis/redis.conf) |

POST·PATCH(선점·결제)는 요청이 Spring에 전달된 뒤에는 NGINX가 다시 보내지 않습니다 (연결조차 못 한 경우에만 재시도). `X-Upstream` 헤더는 로컬 확인용이므로 실제 배포에서는 뺍니다.

## 예매 후 기능 (T-09, T-10, T-16, T-21)

| 기능 | 화면 | 동작 |
|---|---|---|
| 예매 내역 (T-09) | 상단 **내 티켓** | 예매 번호, 좌석별 상태, 환불 진행 상황 |
| 취소 (T-10) | 내 티켓 → 좌석 선택 → 취소 | 공연 24시간 전까지, 좌석 단위. 환불 요청을 남기고 결제 서버가 모의 PG에 부분 취소 (실패 시 재시도) |
| 모바일 티켓 (T-16) | 내 티켓 → 티켓 QR | 30초마다 바뀌는 QR. 캡처는 다음 구간에 무효 |
| 검표 (T-16) | 티켓팅 상세 → 검표 화면 (관계자) | 행사 소유 관계자만, 공연 2시간 전 ~ 종료. 카메라(브라우저 지원 시) 또는 코드 붙여 넣기 |
| 양도 (T-21) | 내 티켓 → 양도 → 받는 분 아이디 | 받는 분이 수락·결제하면 소유자 변경, 새 티켓, 양도인 전액 환불. 공연 3시간 전까지, 티켓당 1회 |

체험 행사(`06-trial-seed.sql`): **팝콘 체험 공연 A**(3일 뒤 19시, 취소·양도 체험), **팝콘 체험 공연 B**(SQL 실행 1시간 뒤 시작, 검표 체험. 관계자 `demo_organizer`).
양도받는 쪽은 이메일 인증된 회원이어야 해서 `lt0001`~`lt1000`, `demo_buyer`를 쓴다.

스키마는 team-dev와 같은 `docker/team-dev/mysql/01~03`을 쓴다. 스키마가 바뀌었으면 볼륨을 지우고 다시 띄운다 (`down -v` 후 `up`, 빈 볼륨이면 자동 실행).
체험 행사만 다시 만들려면 `06-trial-seed.sql`을 직접 넣는다.

```powershell
Get-Content docker/loadtest/mysql/06-trial-seed.sql -Encoding UTF8 | docker compose -f compose.loadtest.yaml exec -T mysql mysql --default-character-set=utf8mb4 -upopcon_dev -ppopcon-dev-db popcon_dev
```

동시성 테스트 (같은 좌석 동시 선점 100건 → 1건 성공, 실제 MySQL 잠금 확인):

```powershell
$env:POPCON_DB_INTEGRATION='true'; $env:MYSQL_HOST='127.0.0.1'; $env:MYSQL_PORT='3309'; $env:MYSQL_DATABASE='popcon_dev'; $env:MYSQL_USER='popcon_dev'; $env:MYSQL_PASSWORD='popcon-dev-db'
.\gradlew test --tests '*SeatHoldConcurrency*'
```

## API (cluster 프로필)

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/ticketing/{ticketingId}/seats` | 회차 전체 좌석 상태 |
| POST | `/api/ticketing/{ticketingId}/holds` | 좌석 선점 `{"seatIds":[1,2]}`. 대기실 입장 상태여야 함 |
| POST | `/api/ticketing/reservations/{reservationId}/payment` | 결제 요청. 선점을 결제 제한 시간만큼 1회 연장 |
| GET | `/api/ticketing/reservations/{reservationId}` | 예매 상태. `displayStatus`: HOLDING / CONFIRMING(예매 확정 대기) / CONFIRMED / FAILED / EXPIRED / CANCELLED |
| GET | `/api/my/reservations?page=&size=` | 내 예매 내역 (공통 페이징) |
| POST | `/api/my/reservations/{reservationId}/cancel` | 취소 `{"reservationItemIds":[...]}` (비우면 전체) |
| GET | `/api/my/tickets/{ticketId}/qr` | 회전 QR 내용과 다음 갱신 시각 |
| POST | `/api/my/tickets/{ticketId}/transfers` | 양도 등록 `{"recipientLoginId":"..."}` |
| GET | `/api/my/transfers/incoming` | 받은 양도 요청 |
| GET | `/api/my/transfers/{transferId}` | 양도 상태 |
| POST | `/api/my/transfers/{transferId}/accept` · `decline` · `cancel` | 수락(=결제) · 거절 · 양도인 철회 |
| GET·POST | `/api/partner/ticketing/{ticketingId}/checkin` | 검표 현황 · 검표 `{"payload":"PC1...."}` |

## 아직 없는 것

- 결제·아웃박스·티켓 테이블은 [03-ticketing-after-sale.sql](../team-dev/mysql/03-ticketing-after-sale.sql)에 있습니다 (team-dev와 공용). 기준 스키마 반영은 스키마 담당자 검토가 필요합니다.
- React 예매 화면(`BookingFlowModal`)은 아직 목업이라 위 API를 부르지 않습니다.
- 결제·아웃박스·티켓·양도·환불 테이블의 팀 스키마 반영 제안: [docs/ticketing-schema-proposal.md](../../docs/ticketing-schema-proposal.md)
- 취소표 대기열(W)·추첨(L) 코드는 `cluster` 프로필에서 켜져 있지만, 부하 테스트 시나리오에는 넣지 않았습니다. 대기자·응모자가 없으면 좌석 반환 때 조회만 하고 `SeatReturnService`가 AVAILABLE로 돌립니다.
- 취소 수수료 구간은 설계서 미결정 사항이라 예매 다음 날부터 0%로 두었습니다 (`Policy.CANCEL_FEE_PERCENT_AFTER_BOOKING_DAY`).
- 결제 서버 내부 API는 공유 비밀 헤더(`POPCON_INTERNAL_TOKEN`)로 막습니다. 이 환경의 값은 공개 테스트 값입니다.
