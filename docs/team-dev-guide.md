# 팀 개발 가이드 (원래 README)

> 흩어진 문화 컨텐츠를 한곳에 모으고, 내 일정에 맞는 것을 찾아 → 바로 예매하고 → 놓쳤으면 공정하게 다시 기회를 주는 통합 플랫폼

공연·영화·전시·팝업스토어·콜라보카페·축제를 한 서비스에서 찾고, 예매하고, 기록하는 문화 컨텐츠 플랫폼입니다. 4인 팀 프로젝트입니다.

> 🤖 AI로 개발할 때는 [AGENTS.md](AGENTS.md)를 먼저 읽게 하세요.

---

## 왜 팝콘인가

| 차별화 | 내용 |
|---|---|
| **통합** | 공공 API와 크롤링으로 외부 행사를 모으고, 자체 등록 행사와 함께 탐색 |
| **맞춤** | 내가 시간 되는 때에 실제 회차가 있는 행사만 추천하고, 추천 이유를 표시 |
| **재기회** | 취소표가 생기면 대기 순번대로 즉시 배정 |
| **공정** | 1인 매수 제한, 요청 빈도 제한, 취소표는 대기자에게 먼저 |
| **개방** | 주최자가 직접 등록하고 승인받는 구조, 소규모 행사도 노출 |
| **연결** | 관람 전후까지: 함께 가는 버스, 응원 광고 펀딩, 관련 상품, 근처 숙소 |

---

## 주요 기능

### 도전 과제 9가지

| # | 기능 | 사용자 경험 | 기술 포인트 |
|---|---|---|---|
| 1 | 예매 오픈 대기실 | "내 앞 1,203명, 약 2분" | Redis 대기열, 입장 토큰, 부하 테스트 |
| 2 | 실시간 좌석 배치도 | 남이 잡는 좌석이 바로 보임 | WebSocket, Redis 원자적 선점 |
| 3 | 친구와 같이 고르기 | 한 배치도에서 함께 고르고 각자 결제 | 여러 결제의 일괄 확정·보상 처리 |
| 4 | 추첨제 예매 | 클릭 속도 대신 운 | 검증 가능한 추첨 (해시 사전 공개) |
| 5 | 회전 QR 티켓 · 정가 양도 | 캡처로는 입장 불가, 안전한 양도 | 시간 기반 일회용 코드, 소유권 이전 |
| 6 | 똑똑한 검색 | ㅁㅈㅋ → 뮤지컬, 문장으로 검색 | Elasticsearch, 초성·오타·자동완성 |
| 7 | 취향 월드컵 | 포스터 토너먼트로 취향 찾기 | 가중치 학습, 임베딩 유사도 추천 |
| 8 | 언제 볼래 | 친구들과 되는 날 찾기 | 여러 사람 일정 교집합, 비회원 참여 |
| 9 | 티켓북 · 연말 결산 | "올해 본 공연 12편" 카드 | 집계 배치, 공유 이미지 |

### 카테고리

공연 · 영화 · 전시 · 팝업스토어 · 콜라보카페 · 축제 (모든 카테고리를 대등하게 노출)

---

## 기술 스택

| 영역 | 기술 |
|---|---|
| 백엔드 | Java, Spring Boot, Spring Security |
| DB | MySQL 8.0, MyBatis + JPA |
| 캐시·실시간 | Redis, WebSocket (STOMP), SSE |
| 검색 | Elasticsearch + nori |
| 메일 | Gmail SMTP |
| 테스트·환경 | k6 (부하 테스트), Docker Compose |

DB 접근은 MyBatis와 JPA를 함께 씁니다. 좌석·재고의 동시성 제어와 복잡한 조회는 정확한 SQL로 다루기 위해 MyBatis로, 엔티티 단위의 단순 등록·수정은 JPA로 처리합니다. 테이블은 JPA가 자동으로 만들지 않고(`ddl-auto: none`) DDL 파일을 기준으로 합니다. 나눠 쓰는 규칙은 [AGENTS.md](AGENTS.md) 3장에 있습니다.

MyBatis를 처음 고른 이유는 `팝콘_DB기술선택_MyBatis.docx`에 정리되어 있습니다.

---

## 팀 구성

| 파트 | 담당 범위 |
|---|---|
| 파트 1 | 회원·권한·관리자, 언제 볼래(모임), 티켓북·연말 결산, 펀딩 |
| 파트 2 | 행사 등록, 탐색·지도·캘린더, 외부 행사 수집, 검색, 판매처 중개 |
| 파트 3 | 티켓팅: 좌석 배치도, 예매·결제, 대기실, 실시간 좌석, 그룹 예매, QR 티켓, 양도 |
| 파트 4 | 취소표 대기열, 추천, 알림, 추첨 예매, 취향 월드컵, 주변 숙소 |

---

## 설계 문서

| 문서 | 내용 |
|---|---|
| 상세 기능설계서 v1.6 | 기능 목록, 상세 동작, 공통 규칙, 정책값 |
| DB 설계서 v1.1 / `popcorn_schema.sql` | ERD, 테이블 정의 (86개 테이블) |
| DB 기술 선택: MyBatis | MyBatis 선택 근거 (이후 JPA 병행으로 변경, 규칙은 AGENTS.md 3장) |
| 화면 설계서 v1.0 / 화면 목업 v1.6 | 화면 구성, 목업 |

> 설계 문서는 `docs/`, 스키마는 `sql/`로 옮길 예정입니다.

---

## 시작하기

### 팀원용 로컬 실행

이 브랜치로 전환한 뒤 Docker Desktop을 실행하고, 저장소 루트에서 다음 명령을 실행합니다.

```powershell
docker compose -f compose.team-dev.yaml up -d --build --wait
```

Spring Boot와 React, MySQL, Redis, Elasticsearch가 함께 실행됩니다. 처음 실행하면 개발용 DB `popcon_dev`에 테이블과 지정석 티켓팅 데모가 자동으로 생성됩니다. 별도의 `.env`나 팀 DB 접속 정보 없이 [티켓팅 화면](http://localhost:8080/popspot/index.html?tab=ticketing)을 열 수 있습니다.

| 개발용 계정 | 아이디 |
|---|---|
| 관람객 | `demo_buyer` |
| 행사 주최사 | `demo_organizer` |
| 관리자 | `demo_admin` |

세 계정의 비밀번호는 `PopconDev!2026`입니다. 관람객으로 로그인하면 데모에서 대기실과 좌석 선택을 확인할 수 있습니다. MySQL GUI는 `127.0.0.1:3308`, DB와 사용자 `popcon_dev`, 비밀번호 `popcon-dev-db`로 접속합니다. 모두 이 로컬 개발 스택에서만 쓰는 공개 테스트 값입니다.

개인용 Compose가 이미 8080 포트를 쓰고 있다면, 실행 전에 `$env:POPCON_DEV_PORT = '8081'`로 바꿉니다. MySQL 호스트 포트도 필요하면 `POPCON_DEV_MYSQL_PORT`로 바꿀 수 있습니다.

종료는 `docker compose -f compose.team-dev.yaml down`을 사용합니다. 로컬 볼륨에 데이터가 남으며, 초기 SQL은 **빈 DB 볼륨을 처음 만들 때**만 실행됩니다. 개발용 초기 스키마와 샘플은 [team-dev/mysql](docker/team-dev/mysql)에 있습니다.

### 기존 팀 DB 또는 개인 복제본으로 실행

개인 로컬 DB 복사본을 구성한 환경에서는 Git에서 제외된 `compose.override.yaml`이 자동 적용됩니다. 이 경우 `.env`는 `127.0.0.1:3307/popcon_local`을 가리키며, Compose의 Spring은 `mysql-local:3306/popcon_local`로 접속합니다. 기존 팀 접속 설정과 복사 SQL은 Git에서 제외된 `.local-db/`에 보관합니다. 로컬 데이터는 `mysql-local-data` 볼륨에 유지됩니다.

Docker Desktop을 실행합니다. 팀 DB를 사용하는 새 환경에서는 저장소 루트의 `.env.example`을 `.env`로 복사하고 팀에서 받은 `MYSQL_HOST`·`MYSQL_PORT`·`MYSQL_USER`·`MYSQL_PASSWORD`를 입력합니다. 개인 로컬 복사본을 구성한 환경은 기존 `.env`와 `compose.override.yaml`로 실행합니다.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
notepad .env
docker compose up --build --wait
docker compose ps
```

위 명령으로 Spring Boot, Redis, Elasticsearch가 실행됩니다. 개인 로컬 복사본 환경에서는 MySQL도 함께 실행되고 Spring은 `popcon_local`에 접속합니다. 팀 DB 환경에서는 `.env`의 접속 설정을 사용합니다. 브라우저에서 [로그인 화면](http://localhost:8080/login)을 열 수 있습니다. 앱 소스를 수정한 뒤에는 `docker compose up --build --wait`로 앱 이미지를 다시 빌드합니다.

Windows 사용자별 설치에서 `docker` 명령을 찾을 수 없다면 Docker CLI 디렉터리를 현재 PowerShell의 `PATH`에 추가한 뒤 위 명령을 다시 실행합니다.

```powershell
$env:Path = "$env:LOCALAPPDATA\Programs\DockerDesktop\resources\bin;$env:Path"
```

팀 공유 MySQL은 TLS로 연결하며 접속 정보는 팀 내부에서만 공유합니다. Redis는 `127.0.0.1:6379`, Elasticsearch는 `http://127.0.0.1:9200`에서 접속할 수 있습니다. Elasticsearch는 로컬 개발용 단일 노드로 실행되며 `analysis-nori` 플러그인이 포함됩니다.

Redis 서버 옵션은 [`docker/redis/redis.conf`](docker/redis/redis.conf)에서 수정합니다. 저장한 뒤 `docker compose restart redis`를 실행하면 새 설정을 읽습니다.

IDE에서 디버깅하거나 호스트에서 직접 앱을 실행하려면 JDK 21을 사용합니다. Compose의 `spring` 서비스를 중지하고 Redis와 Elasticsearch를 실행한 뒤 Gradle로 앱을 시작합니다. `local` 프로필은 저장소 루트의 `.env`에서 팀 MySQL 접속 설정을 읽습니다.

```powershell
docker compose stop spring
docker compose up --wait redis elasticsearch
.\gradlew.bat bootRun --args="--spring.profiles.active=local"
```

개발 서비스를 종료하려면 `docker compose down`을 실행합니다. Elasticsearch 데이터는 Docker 볼륨에 유지됩니다.

---

## 협업 방식

- `main`에 직접 푸시하지 않고 `feature/<기능ID>-<설명>` 브랜치에서 작업 후 PR로 합칩니다.
- 커밋 메시지: `[기능ID] 무엇을 했는지` (예: `[T-06] 좌석 선점 구현`)
- 코딩 규칙과 AI 사용 규칙은 [AGENTS.md](AGENTS.md)를 따릅니다.

---

## 범위 밖

실제 결제(PG 테스트 모드까지), 정산·세금 처리, 휴대폰 본인인증은 이번 프로젝트 범위에 포함하지 않습니다.

## React 화면과 Spring API

| 위치 | 역할 |
|---|---|
| `frontend/src/components/` | React 화면과 공통 컴포넌트 |
| `frontend/src/api/` | React에서 호출하는 Spring API |
| `frontend/public/` | 포스터·지도 등 정적 리소스 |
| `src/main/java/com/popcon/lab/waitingroom/` | Spring 대기실의 `controller`, `dto`, `service`, `repository` |
| `src/main/resources/frontend/waiting-room-practice/` | 기존 실습 행사 등록 화면 |

### Docker로 실행

```powershell
$env:SPRING_PROFILES_ACTIVE = 'local,waiting-room-practice'
docker compose up --build --wait
```

[POP-CON 홈](http://localhost:8080/)은 비회원도 열 수 있습니다. **예매 대기실 → 실습 로그인 및 행사 등록**에서 Spring에 로그인하고 회차를 만듭니다. 홈으로 돌아와 회차 목록을 새로고침하고 참여하면 실제 Redis 순번과 입장 허용 여부를 확인할 수 있습니다. Spring 로그인 계정은 프로젝트의 로컬 Spring Security 설정을 따릅니다.

Docker는 Vite로 브라우저용 번들을 만든 뒤 Spring JAR에 담습니다. 프론트와 API는 8080에서 함께 제공됩니다. Compose의 기본 프로필은 `local`이며, 위 환경변수로 대기실 실습을 켭니다.

### 프론트와 백엔드를 따로 개발

JDK 21과 Node.js 24를 사용합니다. 프로젝트 루트에서 Spring을 실행합니다.

```powershell
docker compose up --wait redis elasticsearch
.\gradlew.bat bootRun --args="--spring.profiles.active=local,waiting-room-practice --server.port=8083"
```

별도 터미널에서 Vite를 실행합니다.

```powershell
$env:POPCON_SPRING_URL = 'http://127.0.0.1:8083'
npm --prefix frontend ci
npm --prefix frontend run dev
```

[React 개발 화면](http://127.0.0.1:5173/popspot/)에서 작업하면 Vite가 대기실과 Spring 로그인 요청을 백엔드로 전달합니다. 행사 탐색, 회원가입, 좌석 선택, 결제, 관리자 화면은 원본의 샘플 데이터와 데모 동작을 사용합니다. 실제 Spring 세션과 Redis를 사용하는 흐름은 **예매 대기실 실습**입니다.
