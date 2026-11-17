# POP-CON Redis 좌석 선점 실습

같은 좌석을 두 사람이 눌렀을 때 Redis의 조건부 저장과 만료가 어떻게 작동하는지 확인하는 실습입니다. Node.js 24와 프로젝트의 로컬 Redis를 사용합니다.

## 실행

프로젝트 루트에서 실행합니다.

```powershell
docker compose up -d --wait redis
cd labs/redis-ticketing
npm ci
npm start
```

[예매 대기실](http://127.0.0.1:8091/waiting-room)이나 [좌석 선점 실습](http://127.0.0.1:8091)을 엽니다. 실습이 끝나면 Node 서버를 실행한 창에서 `Ctrl+C`를 누릅니다.

## 첫 번째 실습

1. B4 좌석을 선택하고 사용자 A로 선점합니다. `SET` 결과가 `OK`이고 `GET` 결과가 `user-a`인지 확인합니다.
2. 30초 안에 사용자 B로 바꾼 뒤 같은 좌석을 선점합니다. `SET` 결과가 `(nil)`이어도 `GET`은 계속 `user-a`입니다.
3. 타이머가 끝나면 `GET`은 `(nil)`, `TTL`은 `-2`가 됩니다. 사용자 B로 다시 시도하면 `OK`가 반환됩니다.

프로젝트 루트의 다른 창에서 `docker compose exec redis redis-cli`를 실행하면 CLI에서도 현재 좌석을 조회할 수 있습니다.

```text
GET study:ticket:hold:B4
TTL study:ticket:hold:B4
```

`NX`는 키가 없을 때만 저장하고, `EX 30`은 30초 뒤에 키를 만료시킵니다. `server.js`의 `SET` 호출에서 두 옵션을 확인할 수 있습니다. 이 실습에서는 키 만료가 화면의 좌석 반환으로 이어집니다. 팝콘의 실제 T-06 선점은 작업 가이드에 따라 MySQL 트랜잭션에서 확정하고, 커밋 후 Redis를 갱신합니다.

## 대기실 실습

1. [예매 대기실](http://127.0.0.1:8091/waiting-room)에서 사용자 A를 대기 등록하고, 곧바로 사용자 B로 바꿔 등록합니다.
2. B 화면에 `내 앞에 기다리는 사람 1명`이 표시됩니다. A가 입장하면 B 앞의 인원이 0명으로 바뀝니다.
3. 실습에서는 8초 간격으로 한 명씩 입장합니다. B의 차례가 되면 `좌석 선택하러 가기`가 열립니다. 입장 허용 시간은 실습용으로 90초입니다.

로컬 Redis CLI에서 아래 명령으로 같은 상태를 확인할 수 있습니다.

```text
ZRANGE study:ticket:waiting-room:queue 0 -1 WITHSCORES
ZRANK study:ticket:waiting-room:queue user-b
TTL study:ticket:waiting-room:entry:user-b
```

`waiting-room.js`에서 Redis의 `INCR`, `ZADD`, `ZRANK`, `ZPOPMIN`, `SET`이 쓰이는 흐름을 볼 수 있습니다. 대기실 다음에 열리는 좌석 화면은 기존 독립 실습 페이지입니다.

## Spring 대기실 테스트 화면

프로젝트 루트에서 로컬 Redis를 실행한 뒤 Spring을 8081 포트로 시작합니다.

```powershell
docker compose up -d --wait redis
.\gradlew.bat bootRun --args="--spring.profiles.active=local,waiting-room-practice --server.port=8081"
```

[Spring 대기실 테스트](http://localhost:8081/)를 열고 기본 계정 `user`와 Spring 실행 콘솔에 나온 임시 비밀번호로 로그인합니다. 오른쪽 **테스트 행사 등록**에서 행사 이름과 한국 시간으로 오픈 시각을 입력합니다. 등록된 행사는 별도의 대기실을 가지고 목록에서 선택할 수 있습니다. 선택한 행사에 대기 등록하면 오픈 시 최대 50명, 이후 8초 간격으로 최대 8명씩 입장합니다. 입장 토큰을 받으면 화면이 `ADMITTED`로 바뀌고 자동 조회가 멈춥니다. **42번 오픈 예약**으로 기존 실습 회차도 열 수 있습니다. 행사와 예약은 Spring 서버 메모리에 저장됩니다.

## 100명 동시 등록을 화면으로 보기

테스트 전용 Redis와 Spring을 실행합니다. 기존 실습에 사용하는 포트는 6379와 8081이고, 이 테스트는 16379와 8082를 사용합니다.

```powershell
docker run --rm -d --name popcon-visual-load-redis -p 127.0.0.1:16379:6379 redis:7.4-alpine
$env:POPCON_LOAD_TEST_PASSWORD = '로컬-테스트-비밀번호'
.\gradlew.bat bootRun --args="--spring.profiles.active=local,waiting-room-practice,waiting-room-visual-load --server.port=8082 --spring.data.redis.port=16379 --spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
```

다른 PowerShell 창에서 같은 비밀번호를 설정하고 화면 서버를 시작합니다.

```powershell
cd labs/redis-ticketing
npm ci
$env:POPCON_LOAD_TEST_PASSWORD = '로컬-테스트-비밀번호'
npm run load:visual
```

[동시 등록 화면](http://127.0.0.1:8092)에서 **100명 동시 등록**을 누릅니다. 매번 새 실습 회차를 만들고, 테스트 계정 100개가 실제 Spring 등록 API를 동시에 호출합니다. 등록이 끝나면 회차가 열리고, 첫 50명 입장 후 8초 간격으로 최대 8명씩 입장합니다. `p95`는 성공한 등록 요청의 응답 시간 중 95%가 들어가는 시간입니다. 화면과 Spring을 종료한 뒤 `docker stop popcon-visual-load-redis`로 테스트 Redis도 종료할 수 있습니다.
