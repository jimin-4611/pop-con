// [T-06][T-07][T-08][T-18] 예매 오픈 순간 부하 시나리오 (k6)
// 회원 한 명 = VU 한 개. 모두 거의 동시에 로그인 → 대기실 → 좌석 선점 → 결제 → 확정 대기까지 간다.
// 실행은 run-ticketing-open.ps1 사용을 권장 (대기실 초기화, NGINX 제한 상향을 같이 해 준다).
//
// 환경변수
//   BASE_URL        기본 http://127.0.0.1:8090 (NGINX)
//   TICKETING_ID    기본 2 (팝콘 부하 테스트 공연)
//   USERS           동시 사용자 수, 기본 300
//   USER_OFFSET     회원 번호 시작점. 기본 300 → lt0301부터. 실행마다 바꿔야 1인 4매 제한에 안 걸린다
//   SEATS_PER_USER  1인 선택 매수, 기본 2 (1~4)
//   LOGIN_SPREAD_SECONDS 오픈 전에 로그인을 퍼뜨리는 시간, 기본 30초.
//                   로그인은 BCrypt 때문에 CPU를 많이 쓴다. 10초에 300명이면 이 PC의 CPU가 포화된다.
//                   0이면 300명이 같은 순간에 새 연결을 열어 Windows Docker Desktop 포트 포워딩이
//                   일부를 거부한다 (NGINX에 도달하지 않음). 실제 사용자도 오픈 전에 미리 로그인한다
//   ARRIVAL_SECONDS 오픈 순간 도착을 퍼뜨리는 시간, 기본 3초
//   SEAT_PICK       random(기본): 남은 좌석에서 무작위 / hot: 인기 좌석 쏠림
//   HOT_RATIO       hot 모드에서 인기 좌석을 노리는 사용자 비율, 기본 0.8
//   HOT_POOL        hot 모드에서 노리는 범위: 남은 좌석 중 가장 좋은 N석, 기본 20
//   MAX_HOLD_ATTEMPTS 선점 재시도 횟수, 기본 8. 회원 제한(10초 5회)에 걸리면 기다렸다 다시 시도한다
import http from 'k6/http';
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { Counter, Rate, Trend } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://127.0.0.1:8090';
const TICKETING_ID = __ENV.TICKETING_ID || '2';
const USERS = Number(__ENV.USERS || 300);
const USER_OFFSET = Number(__ENV.USER_OFFSET || 300);
const SEATS_PER_USER = Number(__ENV.SEATS_PER_USER || 2);
const LOGIN_SPREAD_SECONDS = Number(__ENV.LOGIN_SPREAD_SECONDS ?? 30);
const ARRIVAL_SECONDS = Number(__ENV.ARRIVAL_SECONDS || 3);
const PASSWORD = 'PopconDev!2026'; // 공개 테스트 계정 (04-loadtest-seed.sql)
const SEAT_PICK = __ENV.SEAT_PICK || 'random';
const HOT_RATIO = Number(__ENV.HOT_RATIO ?? 0.8);
const HOT_POOL = Number(__ENV.HOT_POOL || 20);
const MAX_HOLD_ATTEMPTS = Number(__ENV.MAX_HOLD_ATTEMPTS || 8);
const WAIT_LIMIT_MS = 15 * 60 * 1000;
const CONFIRM_LIMIT_MS = 60 * 1000;

const waitingRoomSeconds = new Trend('waiting_room_seconds');
const bookingEndToEndSeconds = new Trend('booking_end_to_end_seconds');
const bookingParticipants = new Counter('booking_participants');
const waitingRoomAdmitted = new Counter('waiting_room_admitted');
const holdToConfirmSeconds = new Trend('payment_to_confirm_seconds');
const holdSuccess = new Counter('hold_success');
const holdConflict = new Counter('hold_conflict');
const holdSuggestionUsed = new Counter('hold_suggestion_used');
const soldOut = new Counter('sold_out_users');
const holdGaveUp = new Counter('hold_gave_up');
const holdRateLimited = new Counter('hold_rate_limited');
const holdAttempts = new Trend('hold_attempts_per_user');
const bookingConfirmed = new Counter('booking_confirmed');
const bookingNotConfirmed = new Counter('booking_not_confirmed');
const confirmRate = new Rate('booking_confirm_rate');

export const options = {
  scenarios: {
    ticket_open: {
      executor: 'per-vu-iterations',
      vus: USERS,
      iterations: 1,
      maxDuration: '25m',
    },
  },
  thresholds: {
    // 좌석 경쟁에서 지는 409는 정상 응답으로 본다 (아래 setResponseCallback)
    http_req_failed: ['rate<0.01'],
    'http_req_duration{api:login}': ['p(95)<3000'],
    'http_req_duration{api:hold}': ['p(95)<1000'],
    'http_req_duration{api:seats}': ['p(95)<1000'],
    'http_req_duration{api:waiting-status}': ['p(95)<500'],
    'http_req_duration{api:payment}': ['p(95)<3000'],
    // 결제 클릭 → 예매 확정까지 (PG 승인 + 아웃박스 + RabbitMQ + 확정)
    payment_to_confirm_seconds: ['p(95)<10'],
    // 결제까지 간 사람은 전부 확정돼야 한다
    booking_confirm_rate: ['rate==1'],
    checks: ['rate>0.99'],
  },
};

// 409(좌석 경쟁에서 짐)와 429(회원 선점 제한)는 서버가 의도대로 거절한 것이라 오류로 세지 않는다.
// 둘 다 hold_conflict / hold_rate_limited로 따로 센다
http.setResponseCallback(http.expectedStatuses({ min: 200, max: 299 }, 409, 429));

/** 좌석 선호 순위: 앞줄일수록, 가운데일수록 좋다. 배치도를 한 번만 읽어 모든 VU가 같이 쓴다 */
export function setup() {
  if (SEAT_PICK !== 'hot') return { rank: {} };
  const res = http.get(`${BASE}/api/ticketing?id=${TICKETING_ID}`, { tags: { api: 'layout' } });
  const layout = res.json('layout');
  if (!layout) throw new Error(`배치도를 읽지 못했습니다 (status ${res.status})`);
  const center = (layout.columns + 1) / 2;
  const rank = {};
  layout.seats
    .map((s) => ({ id: s.id, score: s.y * 100 + Math.abs(s.x - center) }))
    .sort((a, b) => a.score - b.score)
    .forEach((s, i) => { rank[s.id] = i; });
  return { rank };
}

function pickSeats(available, rank) {
  const count = Math.min(SEATS_PER_USER, available.length);
  if (SEAT_PICK === 'hot' && Math.random() < HOT_RATIO) {
    // 남은 좌석 중 가장 좋은 HOT_POOL석 안에서, 붙어 있는(선호 순위가 연속인) 자리를 노린다
    const best = available.slice().sort((a, b) => rank[a] - rank[b]);
    const start = Math.floor(Math.random() * Math.max(1, Math.min(HOT_POOL, best.length) - count + 1));
    return best.slice(start, start + count);
  }
  return shuffle(available).slice(0, count);
}

function headers(withCsrf) {
  const h = { Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest' };
  if (withCsrf) {
    const token = http.cookieJar().cookiesForURL(BASE)['XSRF-TOKEN'];
    h['Content-Type'] = 'application/json';
    h['X-XSRF-TOKEN'] = token ? token[0] : '';
  }
  return h;
}

function get(path, api) {
  return http.get(BASE + path, { headers: headers(false), tags: { api } });
}

function post(path, body, api) {
  return http.post(BASE + path, body ? JSON.stringify(body) : null, { headers: headers(true), tags: { api } });
}

function shuffle(items) {
  const a = items.slice();
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [a[i], a[j]] = [a[j], a[i]];
  }
  return a;
}

export default function (data) {
  bookingParticipants.add(1);
  const loginId = `lt${String(USER_OFFSET + exec.vu.idInTest).padStart(4, '0')}`;

  // 1. 오픈 전 로그인 (세션은 Redis에 저장되어 Spring A·B·C 어디로 가도 유지)
  const openAt = exec.scenario.startTime + (LOGIN_SPREAD_SECONDS + 2) * 1000;
  sleep(Math.random() * LOGIN_SPREAD_SECONDS);
  get('/api/auth/csrf', 'csrf');
  const login = post('/api/auth/login', { loginId, password: PASSWORD }, 'login');
  if (!check(login, { 'login 200': (r) => r.status === 200 })) return;

  // 모두 같은 오픈 시각을 기다렸다가, 몇 초 안에 몰려서 예매하기를 누른다
  const untilOpen = openAt - Date.now();
  if (untilOpen > 0) sleep(untilOpen / 1000);
  sleep(Math.random() * ARRIVAL_SECONDS);

  // 2. 대기실: 서버가 알려준 간격(pollAfterSeconds)대로 다시 조회
  const waitStart = Date.now();
  let res = post(`/api/ticketing/${TICKETING_ID}/waiting-room/join`, null, 'waiting-join');
  if (!check(res, { 'waiting join 200': (r) => r.status === 200 })) return;
  let state = res.json('state');
  while (state === 'WAITING' && Date.now() - waitStart < WAIT_LIMIT_MS) {
    sleep(res.json('pollAfterSeconds') || 5);
    res = get(`/api/ticketing/${TICKETING_ID}/waiting-room/status`, 'waiting-status');
    state = res.status === 200 ? res.json('state') : 'ERROR';
  }
  if (!check(state, { 'admitted from waiting room': (s) => s === 'ADMITTED' })) return;
  waitingRoomAdmitted.add(1);
  waitingRoomSeconds.add((Date.now() - waitStart) / 1000);

  // 3. 좌석 선점: 좌석을 고르고(random/hot), 다른 사람이 먼저 잡으면(409) 남은 좌석을 다시 보고 고른다
  let hold = null;
  let attempts = 0;
  // 409 응답이 권한 대체 좌석. 화면처럼 있으면 전체 좌석을 다시 받지 않고 그 좌석으로 다시 누른다
  let suggested = null;
  while (attempts < MAX_HOLD_ATTEMPTS && !hold) {
    let pick = suggested;
    if (!pick) {
      const seats = get(`/api/ticketing/${TICKETING_ID}/seats`, 'seats');
      if (seats.status !== 200) break;
      const available = seats.json().filter((s) => s.status === 'AVAILABLE').map((s) => s.seatId);
      if (available.length === 0) {
        soldOut.add(1);
        holdAttempts.add(attempts);
        return;
      }
      pick = pickSeats(available, data.rank);
    }
    suggested = null;
    attempts++;
    const r = post(`/api/ticketing/${TICKETING_ID}/holds`, { seatIds: pick }, 'hold');
    if (r.status === 200) {
      hold = r.json();
      holdSuccess.add(1);
    } else if (r.status === 409) {
      holdConflict.add(1);
      const next = r.json('suggestedSeatIds');
      if (Array.isArray(next) && next.length === pick.length) {
        suggested = next;
        holdSuggestionUsed.add(1);
      }
      sleep(0.3 + Math.random() * 0.7); // 사람이 다른 자리를 다시 고르는 시간
    } else if (r.status === 429) {
      // 회원 선점 제한(10초 5회)에 걸림 → 제한 창이 지나길 기다린다 (재시도 횟수에는 안 셈)
      holdRateLimited.add(1);
      attempts--;
      sleep(4 + Math.random() * 2);
    } else {
      check(r, { 'hold 200/409/429': () => false });
      break;
    }
  }
  holdAttempts.add(attempts);
  if (!hold) {
    holdGaveUp.add(1); // 좌석은 남았지만 재시도를 다 써서 포기한 사용자
    return;
  }

  // 4. 결제 → 확정 대기 화면처럼 예매 상태를 조회
  sleep(1 + Math.random() * 2); // 결제 수단 고르는 시간
  const payStart = Date.now();
  const pay = post(`/api/ticketing/reservations/${hold.reservationId}/payment`, { agreeNoCancel: true }, 'payment');
  if (!check(pay, { 'payment 200': (r) => r.status === 200 })) {
    confirmRate.add(false);
    bookingNotConfirmed.add(1);
    return;
  }
  let display = pay.json('displayStatus');
  while (display === 'CONFIRMING' && Date.now() - payStart < CONFIRM_LIMIT_MS) {
    sleep(1);
    const s = get(`/api/ticketing/reservations/${hold.reservationId}`, 'reservation-status');
    if (s.status === 200) display = s.json('displayStatus');
  }
  const confirmed = display === 'CONFIRMED';
  confirmRate.add(confirmed);
  if (confirmed) {
    bookingConfirmed.add(1);
    bookingEndToEndSeconds.add((Date.now() - waitStart) / 1000);
    holdToConfirmSeconds.add((Date.now() - payStart) / 1000);
  } else {
    bookingNotConfirmed.add(1);
  }
  check(display, { 'booking confirmed': (d) => d === 'CONFIRMED' });
}

export function teardown() {
  // 한 번 더 5초 간격의 remote write가 돌아가도록 마지막 완료 지표가 전송될 시간을 둔다.
  if (__ENV.K6_PROMETHEUS_RW_SERVER_URL) sleep(6);
}
