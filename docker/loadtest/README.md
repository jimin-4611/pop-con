# 티켓팅·결제 부하 테스트 환경

한 PC에서 Spring 여러 대가 함께 동작하는지 검증하는 환경입니다. 여러 호스트에서의 실제 처리 용량은 배포 환경에서 따로 측정합니다.

## 구성

| 컨테이너 | 역할 |
|---|---|
| `nginx` | 브라우저 요청을 Spring A·B·C로 분산, IP별 요청 빈도 제한 |
| `spring-a` `spring-b` `spring-c` | 같은 이미지. 로그인, 대기실(T-18), 좌석 선점(T-06), 결제 요청(T-07), 예매 확정(T-08) |
| `redis` | 로그인 세션 공유, 대기실 순번·입장 토큰, 회원별 선점 요청 횟수 |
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

## 검증 스크립트

```powershell
node docker/loadtest/scripts/verify-ticketing.mjs
node docker/loadtest/scripts/verify-ticketing.mjs --chaos
```

확인하는 것:

1. 로그인 세션이 Spring 3대 어디서든 유지되는지
2. 대기실 입장이 행사 전체 기준으로 처음 50명, 이후 8초마다 8명인지 (Redis 기록으로 판정)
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
- 예열 약 2분 + 측정 약 5분(대기실이 8초마다 8명씩 입장) 걸립니다.
- 남은 좌석보다 수요가 많으면 매진까지 갑니다. 다 팔리면 `down -v` 후 다시 띄웁니다.
- 임계값: 선점·좌석 조회 p95 1초, 결제 요청 p95 3초, 결제 → 확정 p95 10초, 결제한 사람 100% 확정, 실패율 1% 미만.

## 정적 파일 캐시와 이미지 빌드

- **NGINX 정적 캐시**: `/popspot/assets/`(파일 이름에 해시가 붙은 js·css)는 NGINX에 7일, 브라우저에 1년(`immutable`) 캐시합니다. 해시 없는 이미지·파비콘은 1시간, `index.html`은 NGINX에서만 10초 캐시합니다. 응답 헤더 `X-Cache-Status`로 HIT/MISS를 볼 수 있습니다.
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

## API (cluster 프로필)

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/ticketing/{ticketingId}/seats` | 회차 전체 좌석 상태 |
| POST | `/api/ticketing/{ticketingId}/holds` | 좌석 선점 `{"seatIds":[1,2]}`. 대기실 입장 상태여야 함 |
| POST | `/api/ticketing/reservations/{reservationId}/payment` | 결제 요청. 선점을 결제 제한 시간만큼 1회 연장 |
| GET | `/api/ticketing/reservations/{reservationId}` | 예매 상태. `displayStatus`: HOLDING / CONFIRMING(예매 확정 대기) / CONFIRMED / FAILED / EXPIRED / CANCELLED |

## 아직 없는 것

- 결제·아웃박스 테이블은 [03-payment.sql](mysql/03-payment.sql)에만 있습니다. 팀 기준 스키마 반영은 스키마 담당자 검토가 필요합니다.
- React 예매 화면(`BookingFlowModal`)은 아직 목업이라 위 API를 부르지 않습니다.
- 반환 좌석의 대기열 배정(W-03), 구매권·그룹 예매·양도를 포함한 보유 매수 계산은 해당 기능이 생기면 연결합니다.
- 결제 서버 내부 API 인증은 Docker 내부망 격리에만 의존합니다.
