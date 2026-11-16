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
