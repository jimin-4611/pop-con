#!/usr/bin/env node
// [T-06][T-07][T-08][T-18] 부하 테스트 환경 전체 흐름·동시성 검증.
// 사용: node docker/loadtest/scripts/verify-ticketing.mjs [--chaos]
//   --chaos  RabbitMQ 중단 → Spring 전부 중단 → 복구 순서로 메시지가 유실되지 않는지까지 확인 (약 1분 추가)
// 전제: docker compose -f compose.loadtest.yaml up -d --build --wait 로 띄운 상태.
//       한 IP에서 100명분 요청을 보내므로 NGINX_API_RATE를 올려 띄우는 걸 권장 (README 참고). 429는 재시도한다.
import { execFileSync } from 'node:child_process';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
const COMPOSE = ['compose', '-f', resolve(ROOT, 'compose.loadtest.yaml')];
const BASE = process.env.POPCON_LB_URL ?? 'http://127.0.0.1:8090';
const MOCK_PG = process.env.POPCON_MOCK_PG_URL ?? 'http://127.0.0.1:8092';
// 시드 공연은 오늘 시작이라 취소 기한(24시간 전)이 지났다 → 결제 전에 취소 불가 동의가 필요하다 (T-10)
const PAY_BODY = { agreeNoCancel: true };
const PASSWORD = 'PopconDev!2026'; // 공개 테스트 계정 비밀번호 (04-loadtest-seed.sql)
const USERS = 100;
const CHAOS = process.argv.includes('--chaos');

const results = [];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const log = (...args) => console.log(new Date().toISOString().slice(11, 19), ...args);

function check(name, ok, detail = '') {
  results.push({ name, ok });
  console.log(`${ok ? '  PASS' : '  FAIL'}  ${name}${detail ? ` — ${detail}` : ''}`);
  return ok;
}

// ---------- 컨테이너 헬퍼 ----------
function docker(args, input) {
  return execFileSync('docker', [...COMPOSE, ...args], { input, encoding: 'utf8', stdio: ['pipe', 'pipe', 'pipe'] }).trim();
}
function sql(query) {
  const out = docker(['exec', '-T', 'mysql', 'sh', '-c',
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE" -N -B'], query);
  return out ? out.split('\n').map((line) => line.split('\t')) : [];
}
const sqlValue = (query) => sql(query)[0]?.[0];
const redis = (...args) => docker(['exec', '-T', 'redis', 'redis-cli', ...args]);
// rabbitmqctl CLI는 기동이 느려(10초+) 관리 HTTP API로 큐 길이를 본다. 관리 API 통계는 몇 초 늦게 갱신된다
const RABBIT_API = process.env.POPCON_RABBIT_API ?? 'http://127.0.0.1:15672/api';
async function queueDepth(queue) {
  const res = await fetch(`${RABBIT_API}/queues/%2F/${encodeURIComponent(queue)}`, {
    headers: { Authorization: 'Basic ' + Buffer.from('popcon:popcon-rabbit').toString('base64') },
  });
  if (!res.ok) return NaN;
  const body = await res.json();
  return (body.messages_ready ?? 0) + (body.messages_unacknowledged ?? 0);
}
async function waitFor(name, fn, timeoutMs, intervalMs = 1000) {
  const end = Date.now() + timeoutMs;
  let last;
  while (Date.now() < end) {
    try { last = await fn(); if (last) return last; } catch (e) { last = e.message; }
    await sleep(intervalMs);
  }
  log(`시간 초과: ${name} (마지막 값: ${JSON.stringify(last)})`);
  return null;
}
async function pool(items, size, fn) {
  const out = new Array(items.length);
  let next = 0;
  await Promise.all(Array.from({ length: Math.min(size, items.length) }, async () => {
    while (next < items.length) { const i = next++; out[i] = await fn(items[i], i); }
  }));
  return out;
}

// ---------- HTTP 클라이언트 (회원 1명 = 쿠키 1벌) ----------
let rateLimited = 0;
class Member {
  constructor(loginId) { this.loginId = loginId; this.cookies = new Map(); }
  cookieHeader() { return [...this.cookies].map(([k, v]) => `${k}=${v}`).join('; '); }
  async req(method, path, body, { retry429 = true } = {}) {
    for (let attempt = 0; ; attempt++) {
      const headers = { Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest' };
      if (this.cookies.size) headers.Cookie = this.cookieHeader();
      if (method !== 'GET') {
        headers['X-XSRF-TOKEN'] = this.cookies.get('XSRF-TOKEN') ?? '';
        headers['Content-Type'] = 'application/json';
      }
      const res = await fetch(BASE + path, { method, headers, body: body ? JSON.stringify(body) : undefined });
      for (const c of res.headers.getSetCookie()) {
        const [pair] = c.split(';');
        const i = pair.indexOf('=');
        const k = pair.slice(0, i).trim(); const v = pair.slice(i + 1).trim();
        if (v) this.cookies.set(k, v); else this.cookies.delete(k);
      }
      const text = await res.text();
      let json; try { json = text ? JSON.parse(text) : null; } catch { json = text; }
      // NGINX IP 제한(429, 본문 HTML)만 재시도한다. Spring의 회원 단위 429(JSON)는 결과 그대로 돌려준다
      if (res.status === 429 && retry429 && typeof json !== 'object' && attempt < 50) {
        rateLimited++; await sleep(200 + Math.random() * 300); continue;
      }
      return { status: res.status, body: json, upstream: res.headers.get('x-upstream') };
    }
  }
  async login() {
    await this.req('GET', '/api/auth/csrf');
    const r = await this.req('POST', '/api/auth/login', { loginId: this.loginId, password: PASSWORD });
    if (r.status !== 200) throw new Error(`${this.loginId} 로그인 실패 ${r.status} ${JSON.stringify(r.body)}`);
    this.memberId = r.body.memberId;
  }
}

async function main() {
  log(`대상: ${BASE}`);
  const ticketingId = Number(sqlValue(
    "SELECT t.ticketing_id FROM ticketing t JOIN event e ON e.event_id = t.event_id WHERE e.title = '팝콘 부하 테스트 공연'"));
  const layoutId = Number(sqlValue(`SELECT seat_layout_id FROM ticketing WHERE ticketing_id = ${ticketingId}`));
  if (!ticketingId) throw new Error('부하 테스트 행사가 없음 (04-loadtest-seed.sql 확인)');

  // 회원은 1인 4매 제한이 있어 실행마다 다른 100명을 쓴다 (lt0001 ~ lt1000, 10회분)
  const run = Number(redis('INCR', 'popcon:loadtest:verify-run'));
  const offset = ((run - 1) % 10) * USERS;
  const members = Array.from({ length: USERS }, (_, i) => new Member(`lt${String(offset + i + 1).padStart(4, '0')}`));
  log(`실행 #${run}, 회원 ${members[0].loginId} ~ ${members.at(-1).loginId}, ticketingId=${ticketingId}`);

  // 대기실 상태 초기화 (이번 실행의 입장 순서를 처음부터 측정)
  const room = `popcon:ticketing:{${ticketingId}}:waiting-room:`;
  redis('DEL', `${room}queue`, `${room}heartbeat`, `${room}admitted`, `${room}state`);

  // ---------- 1. 로그인 + 세션 공유 ----------
  console.log('\n[1] 로그인과 세션 공유 (NGINX → Spring A·B·C)');
  await pool(members, 20, (m) => m.login());
  check('100명 로그인', members.every((m) => m.memberId));
  const me = await pool(Array.from({ length: 12 }), 4, () => members[0].req('GET', '/api/auth/me'));
  const upstreams = new Set(me.map((r) => r.upstream));
  check('로그인 세션이 모든 Spring에서 유지됨', me.every((r) => r.status === 200) && upstreams.size === 3,
    `응답한 Spring ${upstreams.size}대: ${[...upstreams].join(', ')}`);

  // ---------- 2. 대기실 ----------
  console.log('\n[2] 대기실: 처음 50명, 이후 1초마다 서버 부하로 정한 인원 (Spring 3대 합산)');
  await pool(members, 25, (m) => m.req('POST', `/api/ticketing/${ticketingId}/waiting-room/join`));
  const admittedAll = await waitFor('100명 입장', async () => {
    const states = await pool(members, 25, (m) => m.req('GET', `/api/ticketing/${ticketingId}/waiting-room/status`));
    const n = states.filter((r) => r.body?.state === 'ADMITTED').length;
    process.stdout.write(`\r      입장 ${n}/${USERS}   `);
    return n === USERS;
  }, 120_000, 2000);
  process.stdout.write('\n');
  check('100명 모두 입장', !!admittedAll);
  const scores = redis('ZRANGE', `${room}admitted`, '0', '-1', 'WITHSCORES').split('\n');
  const admittedAt = [];
  for (let i = 1; i < scores.length; i += 2) admittedAt.push(Number(scores[i]) - 600_000);
  // 첫 50명은 참가하는 순간 바로 들어와 시각이 흩어진다. 시각순 51번째부터가 입장 속도를 따르는 배치다
  admittedAt.sort((a, b) => a - b);
  const later = [...admittedAt.slice(50).reduce((m, t) => m.set(t, (m.get(t) ?? 0) + 1), new Map())].sort((a, b) => a[0] - b[0]);
  const gaps = later.slice(1).map(([t], i) => t - later[i][0]);
  const initialAdmitted = Number(redis('HGET', `${room}state`, 'initialAdmitted'));
  const rate = Number(redis('HGET', 'popcon:ticketing:waiting-room:admission-rate', 'rate'));
  const RATE_MAX = 60; // Policy.ADMISSION_RATE_MAX (배치 간격 1초라 배치당 최대 인원과 같다)
  check('첫 입장 50명', initialAdmitted === 50, `${initialAdmitted}명`);
  check('입장 속도가 정해져 있음 (1~60명/초)', rate >= 1 && rate <= RATE_MAX, `${rate}명/초`);
  check(`이후 한 번에 ${RATE_MAX}명 이하`, later.every(([, n]) => n <= RATE_MAX), later.map(([, n]) => n).join(','));
  check('이후 입장 간격 1초 이상', gaps.every((g) => g >= 950), gaps.map((g) => (g / 1000).toFixed(1)).join('s,') + 's');

  // ---------- 3. 같은 좌석 동시 100건 ----------
  console.log('\n[3] 같은 좌석에 100명 동시 선점');
  const seats = (await members[0].req('GET', `/api/ticketing/${ticketingId}/seats`)).body;
  const available = seats.filter((s) => s.status === 'AVAILABLE').map((s) => s.seatId);
  if (available.length < 11) throw new Error('빈 좌석 부족 — 볼륨을 지우고 다시 띄우세요');
  const target = available[0];
  const holds = await Promise.all(members.map((m) => m.req('POST', `/api/ticketing/${ticketingId}/holds`, { seatIds: [target] })));
  const okHolds = holds.filter((r) => r.status === 200);
  const statusCount = holds.reduce((m, r) => ({ ...m, [r.status]: (m[r.status] ?? 0) + 1 }), {});
  check('정확히 1명만 성공', okHolds.length === 1, JSON.stringify(statusCount));
  const holdRows = sql(`SELECT status, hold_member_id FROM layout_seat WHERE seat_id = ${target}`);
  const active = sqlValue(`SELECT COUNT(*) FROM reservation_item WHERE active_seat_id = ${target}`);
  const winnerIndex = holds.findIndex((r) => r.status === 200);
  const winner = members[winnerIndex];
  check('DB에도 선점 1건', holdRows[0][0] === 'HOLD' && Number(holdRows[0][1]) === winner?.memberId && active === '1');

  // ---------- 4. 좌석 10개를 2매씩 경쟁 ----------
  console.log('\n[4] 좌석 10개를 99명이 2매씩 무작위로 동시 선점');
  const pool10 = available.slice(1, 11);
  const others = members.filter((_, i) => i !== winnerIndex);
  const picks = others.map(() => [...pool10].sort(() => Math.random() - 0.5).slice(0, 2));
  const multi = await Promise.all(others.map((m, i) => m.req('POST', `/api/ticketing/${ticketingId}/holds`, { seatIds: picks[i] })));
  const won = multi.map((r, i) => (r.status === 200 ? { member: others[i], body: r.body } : null)).filter(Boolean);
  const wonSeats = won.flatMap((w) => w.body.seatIds);
  check('겹치는 좌석 없음', new Set(wonSeats).size === wonSeats.length, `성공 ${won.length}명, ${wonSeats.length}석`);
  const dbHeld = Number(sqlValue(`SELECT COUNT(*) FROM layout_seat WHERE status = 'HOLD' AND seat_id IN (${pool10})`));
  check('DB 선점 수 = 성공한 좌석 수', dbHeld === wonSeats.length, `${dbHeld}석`);

  // ---------- 5. 결제 → RabbitMQ → 확정 (+ 결제 버튼 연타) ----------
  console.log('\n[5] 결제 버튼 5번 동시 클릭 → 승인 → 메시지 → 예매 확정');
  const order = okHolds[0].body.reservationId;
  const pays = await Promise.all(Array.from({ length: 5 }, () => winner.req('POST', `/api/ticketing/reservations/${order}/payment`, PAY_BODY)));
  check('결제 요청 응답', pays.every((r) => r.status === 200), pays.map((r) => r.body?.displayStatus ?? r.status).join(','));
  const confirmed = await waitFor('예매 확정', async () =>
    // 기동 직후 첫 PG 호출은 JVM 예열 때문에 5초를 넘겨 재확인 경로(약 20초)로 확정될 수 있다
    (await winner.req('GET', `/api/ticketing/reservations/${order}`)).body?.displayStatus === 'CONFIRMED', 45_000, 500);
  check('예매 확정', !!confirmed);
  check('결제 기록·발행 기록 각 1건 (중복 승인 없음)',
    sqlValue(`SELECT COUNT(*) FROM payment WHERE order_type = 'RESERVATION' AND order_id = ${order}`) === '1'
    && sqlValue(`SELECT COUNT(*) FROM payment_outbox WHERE event_type = 'PAYMENT_RESULT' AND order_id = ${order}`) === '1');
  check('좌석 BOOKED', sqlValue(`SELECT status FROM layout_seat WHERE seat_id = ${target}`) === 'BOOKED');

  const spare = [...won];
  const takeWinner = () => spare.shift();

  // ---------- 6. 선점 만료 → 반환 ----------
  console.log('\n[6] 선점 만료 → 스케줄러가 좌석 반환');
  const exp = takeWinner();
  if (exp) {
    sql(`UPDATE layout_seat SET hold_expires_at = NOW() - INTERVAL 1 SECOND WHERE seat_id IN (${exp.body.seatIds})`);
    const released = await waitFor('만료 반환', async () =>
      sqlValue(`SELECT status FROM reservation WHERE reservation_id = ${exp.body.reservationId}`) === 'EXPIRED', 20_000);
    check('만료된 선점 반환', !!released && sqlValue(
      `SELECT COUNT(*) FROM layout_seat WHERE status = 'AVAILABLE' AND seat_id IN (${exp.body.seatIds})`) === String(exp.body.seatIds.length));
  }

  // ---------- 7. PG 거절 → 좌석 반환 ----------
  console.log('\n[7] PG 거절 → 실패 메시지 → 좌석 반환');
  const dec = takeWinner();
  if (dec) {
    await fetch(`${MOCK_PG}/mock-pg/admin/settings`, { method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ latencyMs: 100, declineRate: 1, dropResponseRate: 0 }) });
    await dec.member.req('POST', `/api/ticketing/reservations/${dec.body.reservationId}/payment`, PAY_BODY);
    const failed = await waitFor('거절 반영', async () =>
      sqlValue(`SELECT status FROM reservation WHERE reservation_id = ${dec.body.reservationId}`) === 'CANCELLED', 20_000, 500);
    check('거절 시 예매 취소·좌석 반환', !!failed);
  }

  // ---------- 8. PG 응답 유실 → 재확인으로 확정 ----------
  console.log('\n[8] PG가 승인하고 응답을 잃어버림 → 결제 서버가 PG에 다시 물어 확정 (약 30초)');
  const drop = takeWinner();
  if (drop) {
    await fetch(`${MOCK_PG}/mock-pg/admin/settings`, { method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ latencyMs: 100, declineRate: 0, dropResponseRate: 1 }) });
    const r = await drop.member.req('POST', `/api/ticketing/reservations/${drop.body.reservationId}/payment`, PAY_BODY);
    await fetch(`${MOCK_PG}/mock-pg/admin/settings`, { method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ latencyMs: 150, declineRate: 0, dropResponseRate: 0 }) });
    check('응답 유실 동안 "확정 대기" 표시', r.body?.displayStatus === 'CONFIRMING', `${r.body?.paymentStatus}`);
    const ok = await waitFor('재확인 확정', async () =>
      (await drop.member.req('GET', `/api/ticketing/reservations/${drop.body.reservationId}`)).body?.displayStatus === 'CONFIRMED', 45_000);
    check('재확인으로 예매 확정', !!ok);
  }

  // ---------- 9. 장애: RabbitMQ 중단 → Spring 전부 중단 → 복구 ----------
  if (CHAOS) {
    console.log('\n[9] RabbitMQ 중단 → 결제 → Spring 3대 중단 → RabbitMQ 복구 → Spring 1대 복구');
    const ch = takeWinner();
    if (ch) {
      const id = ch.body.reservationId;
      docker(['stop', 'rabbitmq']);
      log('RabbitMQ 중단');
      await ch.member.req('POST', `/api/ticketing/reservations/${id}/payment`, PAY_BODY);
      const pending = await waitFor('아웃박스 재시도', async () =>
        Number(sqlValue(`SELECT attempt_count FROM payment_outbox WHERE event_type = 'PAYMENT_RESULT' AND order_id = ${id} AND status = 'PENDING'`)) > 0, 20_000);
      check('RabbitMQ가 꺼져 있으면 아웃박스에 대기로 남음', !!pending);
      docker(['stop', 'spring-a', 'spring-b', 'spring-c']);
      log('Spring 3대 중단');
      docker(['start', 'rabbitmq']);
      log('RabbitMQ 복구');
      const queued = await waitFor('큐 적재', async () => (await queueDepth('popcon.ticketing.payment-result')) === 1, 60_000, 2000);
      check('복구 후 아웃박스 발행 → 소비자 없이 큐에 보관',
        !!queued && sqlValue(`SELECT status FROM payment_outbox WHERE event_type = 'PAYMENT_RESULT' AND order_id = ${id}`) === 'PUBLISHED');
      docker(['start', 'spring-a']);
      log('Spring A 복구');
      const done = await waitFor('Spring 복구 후 확정', async () =>
        sqlValue(`SELECT status FROM reservation WHERE reservation_id = ${id}`) === 'CONFIRMED', 120_000, 2000);
      check('Spring 1대 복구 후 큐의 메시지로 예매 확정', !!done);
      docker(['start', 'spring-b', 'spring-c']);
      log('Spring B·C 복구 요청');
    }
  }

  // ---------- 10. 최종 불변식 ----------
  console.log('\n[10] 최종 데이터 정합성');
  const ev = Number(sqlValue(`SELECT event_id FROM ticketing WHERE ticketing_id = ${ticketingId}`));
  await waitFor('발행 대기 0', async () => sqlValue(`SELECT COUNT(*) FROM payment_outbox WHERE status = 'PENDING'`) === '0', 30_000);
  check('BOOKED 좌석 수 = 확정 예매 좌석 수',
    sqlValue(`SELECT COUNT(*) FROM layout_seat WHERE layout_id = ${layoutId} AND status = 'BOOKED'`)
    === sqlValue(`SELECT COUNT(*) FROM reservation_item WHERE event_id = ${ev} AND status = 'CONFIRMED'`));
  check('승인 결제 수 = 확정 예매 수',
    sqlValue(`SELECT COUNT(*) FROM payment p JOIN reservation r ON p.order_type = 'RESERVATION' AND r.reservation_id = p.order_id WHERE r.event_id = ${ev} AND p.status = 'APPROVED'`)
    === sqlValue(`SELECT COUNT(*) FROM reservation WHERE event_id = ${ev} AND status = 'CONFIRMED'`));
  check('발행 대기 아웃박스 0건', sqlValue(`SELECT COUNT(*) FROM payment_outbox WHERE status = 'PENDING'`) === '0');
  check('DLQ 0건', (await queueDepth('popcon.ticketing.payment-result.dlq')) === 0);

  const failed = results.filter((r) => !r.ok);
  console.log(`\n결과: ${results.length - failed.length}/${results.length} 통과, NGINX 429 재시도 ${rateLimited}회`);
  process.exit(failed.length ? 1 : 0);
}

main().catch((e) => { console.error(e); process.exit(2); });
