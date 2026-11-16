import { readFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { createClient } from 'redis';
import { createWaitingRoom } from './waiting-room.js';

const host = '127.0.0.1';
const port = 8091;
const holdSeconds = 30;
const rows = ['A', 'B', 'C', 'D', 'E', 'F'];
const seats = rows.flatMap(row => Array.from({ length: 8 }, (_, index) => `${row}${index + 1}`));
const assets = new Map([
  ['/', ['index.html', 'text/html']],
  ['/waiting-room', ['waiting-room.html', 'text/html']],
  ['/styles.css', ['styles.css', 'text/css']],
  ['/app.js', ['app.js', 'text/javascript']],
  ['/waiting-room.js', ['waiting-room.js', 'text/javascript']],
]);

const redis = createClient({ url: `redis://${host}:6379`, socket: { reconnectStrategy: false } });
redis.on('error', error => console.error('Redis:', error.message));
const waitingRoom = createWaitingRoom(redis);

function holdKey(seat) {
  return `study:ticket:hold:${seat}`;
}

function sendJson(response, status, data) {
  response.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
  response.end(JSON.stringify(data));
}

async function listSeats() {
  const holders = await redis.mGet(seats.map(holdKey));
  return Promise.all(seats.map(async (seat, index) => {
    if (holders[index] === null) return { seat, holder: null, ttl: -2 };
    const ttl = await redis.ttl(holdKey(seat));
    return { seat, holder: ttl === -2 ? null : holders[index], ttl };
  }));
}

async function inspectSeat(seat) {
  const key = holdKey(seat);
  const [holder, ttl] = await Promise.all([redis.get(key), redis.ttl(key)]);
  return { key, holder: ttl === -2 ? null : holder, ttl };
}

async function route(request, response) {
  const path = request.url;
  if (request.method === 'GET' && assets.has(path)) {
    const [file, contentType] = assets.get(path);
    const content = await readFile(new URL(`./public/${file}`, import.meta.url));
    response.writeHead(200, { 'Content-Type': `${contentType}; charset=utf-8` });
    response.end(content);
    return;
  }

  if (request.method === 'GET' && path === '/api/seats') {
    sendJson(response, 200, { holdSeconds, rows, seats: await listSeats() });
    return;
  }

  const waitingActor = path?.match(/^\/api\/waiting-room\/(user-a|user-b)$/)?.[1];
  if (waitingActor && request.method === 'GET') {
    sendJson(response, 200, await waitingRoom.status(waitingActor));
    return;
  }
  if (waitingActor && request.method === 'POST' && request.headers['content-type'] === 'application/json') {
    sendJson(response, 200, await waitingRoom.join(waitingActor));
    return;
  }

  const seat = path?.match(/^\/api\/seats\/([A-F][1-8])$/)?.[1];
  if (seat && request.method === 'GET') {
    sendJson(response, 200, await inspectSeat(seat));
    return;
  }

  const hold = path?.match(/^\/api\/seats\/([A-F][1-8])\/hold\/(user-a|user-b)$/);
  if (hold && request.method === 'POST' && request.headers['content-type'] === 'application/json') {
    const [, holdSeat, actor] = hold;
    const result = await redis.sendCommand(['SET', holdKey(holdSeat), actor, 'NX', 'EX', String(holdSeconds)]);
    sendJson(response, result === 'OK' ? 201 : 409, { result });
    return;
  }

  sendJson(response, 404, { error: '요청한 페이지를 찾을 수 없습니다.' });
}

try {
  await redis.connect();
  await waitingRoom.resume();
} catch {
  console.error('로컬 Redis에 연결할 수 없습니다. 저장소 루트에서 docker compose up -d redis를 실행하세요.');
  process.exit(1);
}

const server = createServer((request, response) => {
  if (request.headers.host !== `${host}:${port}` && request.headers.host !== `localhost:${port}`) {
    sendJson(response, 400, { error: '로컬 주소로 접속해 주세요.' });
    return;
  }
  route(request, response).catch(error => {
    console.error(error.message);
    sendJson(response, 503, { error: 'Redis에 연결하지 못했습니다. 컨테이너 상태를 확인해 주세요.' });
  });
});

server.listen(port, host, () => console.log(`Redis 티켓팅 실습  http://${host}:${port}`));
