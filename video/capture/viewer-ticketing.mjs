// [T-18][T-06][T-07][T-08][T-16][T-21][T-20] 관람객 예매 장면 녹화.
// 좌석 예매·결제·티켓은 cluster 프로필에서만 켜지므로 team-dev(8080)가 아니라 compose.loadtest.yaml을
// 별도 프로젝트(popcon-video, 모의 PG)로 8093에 띄워 녹화한다. 그 스택의 DB·Redis만 초기화한다.
import { execFileSync } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const PORT = 8093;
process.env.POPCON_URL = `http://localhost:${PORT}`;
const { startCapture, APP } = await import('./lib.mjs');

const REPO = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const RECORD = process.env.RECORD !== '0';
const PROJECT = 'popcon-video';
const TICKETING_ID = 1;
const BUYER_ID = 3;
const CROWD = 70;
const RECIPIENT = 'lt1000';
const PASSWORD = 'PopconDev!2026';
const DOCKER = path.join(process.env.LOCALAPPDATA ?? '', 'Programs', 'DockerDesktop', 'resources', 'bin', 'docker.exe');

const docker = (args, input) => execFileSync(DOCKER, args, { cwd: REPO, input, encoding: 'utf8', stdio: ['pipe', 'pipe', 'inherit'] });

function ensureStack() {
  Object.assign(process.env, {
    POPCON_LB_PORT: String(PORT), POPCON_LT_MYSQL_PORT: '3311', POPCON_RABBIT_UI_PORT: '15673', POPCON_MOCK_PG_PORT: '8094',
    POPCON_PG_PROVIDER: 'mock', NGINX_API_RATE: '2000r/s', NGINX_API_BURST: '2000',
  });
  docker(['compose', '-p', PROJECT, '-f', 'compose.loadtest.yaml', 'up', '-d', '--no-build', '--wait', 'nginx', 'payment', 'mock-pg']);
}

const RESET_SQL = `
SET @e = (SELECT event_id FROM ticketing WHERE ticketing_id = ${TICKETING_ID});
DELETE FROM review WHERE ticket_id IN (SELECT ticket_id FROM ticket WHERE event_id = @e);
DELETE FROM viewing_record WHERE event_id = @e;
DELETE FROM payment_refund WHERE reservation_id IN (SELECT reservation_id FROM reservation WHERE event_id = @e);
DELETE FROM payment WHERE order_type = 'TRANSFER' AND order_id IN
  (SELECT transfer_id FROM ticket_transfer WHERE ticket_id IN (SELECT ticket_id FROM ticket WHERE event_id = @e));
DELETE FROM ticket_transfer WHERE ticket_id IN (SELECT ticket_id FROM ticket WHERE event_id = @e);
DELETE FROM ticket WHERE event_id = @e;
DELETE FROM group_booking_member WHERE event_id = @e;
DELETE FROM group_booking WHERE event_id = @e;
DELETE FROM waitlist_offer WHERE reservation_id IN (SELECT reservation_id FROM reservation WHERE event_id = @e);
DELETE FROM payment_outbox WHERE order_id IN (SELECT reservation_id FROM reservation WHERE event_id = @e);
DELETE FROM payment WHERE order_type = 'RESERVATION' AND order_id IN (SELECT reservation_id FROM reservation WHERE event_id = @e);
DELETE FROM reservation_item WHERE event_id = @e;
DELETE FROM reservation WHERE event_id = @e;
DELETE FROM notification WHERE member_id = ${BUYER_ID};
UPDATE layout_seat SET status = 'AVAILABLE', hold_member_id = NULL, hold_expires_at = NULL
 WHERE layout_id = (SELECT seat_layout_id FROM ticketing WHERE ticketing_id = ${TICKETING_ID});
UPDATE ticketing SET show_starts_at = DATE_FORMAT(NOW() + INTERVAL 20 HOUR, '%Y-%m-%d %H:00:00'),
                     show_ends_at = DATE_FORMAT(NOW() + INTERVAL 22 HOUR, '%Y-%m-%d %H:00:00')
 WHERE ticketing_id = ${TICKETING_ID};
UPDATE ticketing SET booking_closes_at = LEAST(booking_closes_at, NOW() - INTERVAL 1 MINUTE)
 WHERE ticketing_id <> ${TICKETING_ID};
UPDATE member SET nickname = '팝콘친구' WHERE login_id = '${RECIPIENT}';
`;

function resetData() {
  docker(['exec', '-i', '-e', 'MYSQL_PWD=popcon-dev-db', `${PROJECT}-mysql-1`, 'mysql', '-upopcon_dev', 'popcon_dev', '--default-character-set=utf8mb4'], RESET_SQL);
  docker(['exec', `${PROJECT}-redis-1`, 'sh', '-c',
    `redis-cli --scan --pattern 'popcon:ticketing:{${TICKETING_ID}}:*' | xargs -r redis-cli del >/dev/null; redis-cli --scan --pattern 'popcon:ticketing:payment-extended:*' | xargs -r redis-cli del >/dev/null; redis-cli del popcon:ticketing:waiting-room:active >/dev/null`]);
}

/** 대기실에 먼저 줄 선 다른 관람객들 (부하 테스트용 공개 테스트 계정 lt0001~) */
async function crowdSession(loginId) {
  const jar = new Map();
  const call = async (method, url, body) => {
    const headers = { Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest', Cookie: [...jar].map(([k, v]) => `${k}=${v}`).join('; ') };
    if (method === 'POST') Object.assign(headers, { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': jar.get('XSRF-TOKEN') ?? '' });
    const res = await fetch(process.env.POPCON_URL + url, { method, headers, body: body ? JSON.stringify(body) : undefined });
    for (const cookie of res.headers.getSetCookie()) {
      const [pair] = cookie.split(';');
      const at = pair.indexOf('=');
      jar.set(pair.slice(0, at), pair.slice(at + 1));
    }
    await res.arrayBuffer();
    return res.status;
  };
  await call('GET', '/api/auth/csrf');
  const status = await call('POST', '/api/auth/login', { loginId, password: PASSWORD });
  if (status !== 200) throw new Error(`crowd login ${loginId}: ${status}`);
  return () => call('POST', `/api/ticketing/${TICKETING_ID}/waiting-room/join`);
}

ensureStack();
resetData();
const crowd = await Promise.all(Array.from({ length: CROWD }, (_, i) => crowdSession(`lt${String(i + 1).padStart(4, '0')}`)));

const cap = await startCapture(RECORD ? 'viewer-ticketing' : 'x-viewer-ticketing', { record: RECORD });
const p = cap.page;
const shot = async (label) => { if (!RECORD) console.log(await cap.shot(label)); };
/** 글자를 가리지 않게 요소 아래쪽 가까이에 커서를 둔다 */
const near = async (locator, dx = 0, dy = 26) => {
  await locator.scrollIntoViewIfNeeded();
  const box = await locator.boundingBox();
  return { x: box.x + box.width / 2 + dx, y: box.y + box.height / 2 + dy };
};
/** 좌석 배치도는 휠을 확대·축소로 쓰므로 배치도 밖(오른쪽 여백)에서 스크롤한다 */
const scrollOutside = async (dy) => {
  await cap.moveTo({ x: 1320, y: 430 }, 450);
  await cap.scroll(dy);
};
await cap.context.addInitScript((id) => { try { localStorage.setItem(`popcon_pref_onboarding_${id}`, 'done'); } catch {} }, BUYER_ID);

cap.mark('skip-login', '');
await cap.goto(APP, 800);
await cap.click(p.getByRole('button', { name: '로그인' }).first());
await cap.type(p.getByPlaceholder('아이디'), 'demo_buyer', { delay: 30 });
await cap.type(p.getByPlaceholder('비밀번호'), PASSWORD, { delay: 30 });
await cap.click(p.locator('button[type=submit]').last(), { after: 1500 });
await p.getByRole('button', { name: /테스트 관람객/ }).waitFor();

await cap.goto(`${APP}?tab=ticketing`, 300);
const card = p.locator('article', { hasText: '팝콘 지정석 티켓팅 데모' });
await card.waitFor();
await cap.pause(500);

cap.mark('ticketing-list', '티켓팅 탭에서 진행 중인 공연 찾기');
await cap.scroll(260, 700);
await cap.moveTo(await near(card.getByRole('heading'), 0, 34));
await cap.pause(1200);
await shot('01-list');

cap.mark('event-detail', '공연 상세: 가격·예매 한도 확인');
await cap.click(card.getByRole('button', { name: /티켓팅 보기/ }), { after: 300 });
const bookButton = p.getByRole('button', { name: '예매하기' });
await bookButton.waitFor();
await cap.moveTo(await near(p.getByText('예매 한도'), 200, 0), 700);
await cap.pause(1600);
await shot('02-detail');

// 그룹 예매는 보유 매수(1인 2매) 안에서만 열 수 있어서, 혼자 예매하기 전에 보여 주고 해산한다
cap.mark('group-booking', '친구와 함께 예매: 그룹 방 만들기');
await cap.click(p.getByRole('button', { name: /친구와 함께 예매/ }), { after: 0 });
const createGroup = p.getByRole('button', { name: /그룹 만들기/ });
await createGroup.waitFor();
await cap.pause(1300);
await shot('03-group-start');
await cap.click(createGroup, { after: 0 });
const inviteCode = p.getByRole('button', { name: /링크 복사/ });
await inviteCode.waitFor();
await cap.pause(300);
await cap.moveTo(await near(inviteCode, 0, -40), 700);
await cap.pause(1800);
await shot('04-group-room');

cap.mark('skip-group-exit', '');
p.once('dialog', (d) => d.accept());
await cap.click(p.getByRole('button', { name: '그룹 해산하기' }), { after: 600 });
await cap.click(p.getByRole('button', { name: '티켓팅 상세', exact: true }), { after: 300 });
await bookButton.waitFor();
await p.evaluate(() => window.scrollTo({ top: 0 }));
await cap.pause(500);

await Promise.all(crowd.map((join) => join()));

cap.mark('waiting-room', '예매하기 → 예매 대기실 순번 대기');
await cap.click(bookButton, { after: 0 });
const dialog = p.getByRole('dialog', { name: '예매 대기실' });
await dialog.getByText('내 앞 인원').waitFor();
await cap.pause(1200);
await shot('03-waiting');
await cap.moveTo(dialog.getByRole('progressbar'), 900);
await p.getByRole('heading', { name: '좌석 지정' }).waitFor({ timeout: 30000 });

cap.mark('seat-map', '실시간 좌석 배치도에서 2석 선택');
await cap.pause(600);
await scrollOutside(590);
await cap.click(p.getByRole('button', { name: /^VIP-2,/ }), { after: 350 });
await cap.click(p.getByRole('button', { name: /^VIP-3,/ }), { after: 350 });
const payButton = p.getByRole('button', { name: /^2석 · 100,000원 결제하기$/ });
await cap.moveTo(payButton);
await cap.pause(1200);
await shot('04-picked');

cap.mark('seat-hold', '좌석 선점, 남은 시간 카운트다운');
await cap.click(payButton, { after: 0 });
const held = p.getByRole('heading', { name: '좌석을 잡아 뒀어요' });
await held.waitFor();
await cap.pause(300);
await p.evaluate(() => window.scrollTo({ top: 0, behavior: 'smooth' }));
await cap.moveTo(await near(p.getByText(/^남은 시간/), -20, 30), 700);
await cap.pause(2200);
await shot('05-held');

cap.mark('payment', '취소 불가 동의 후 테스트 결제');
await cap.click(p.getByRole('checkbox'), { after: 500 });
await cap.click(p.getByRole('button', { name: '100,000원 결제하기' }), { after: 0 });
await p.getByRole('heading', { name: '예매가 확정됐어요' }).waitFor({ timeout: 30000 });
await cap.moveTo(p.getByRole('heading', { name: '예매가 확정됐어요' }), 600);
await cap.pause(1500);
await shot('06-confirmed');

cap.mark('my-tickets', '내 티켓: 예매 확정, 좌석별 QR·양도');
await cap.click(p.getByRole('link', { name: '내 티켓에서 QR 보기' }), { after: 0 });
const qrButtons = p.getByRole('button', { name: '티켓 QR' });
await qrButtons.first().waitFor();
await cap.pause(500);
await cap.moveTo(await near(p.getByText('예매 확정', { exact: true }), 0, 34), 700);
await cap.pause(1300);
await shot('07-my-tickets');

cap.mark('qr-ticket', '30초마다 바뀌는 회전 QR 모바일 티켓');
await cap.click(qrButtons.first(), { after: 0 });
const qrDialog = p.getByRole('dialog');
await qrDialog.getByRole('img', { name: /입장 QR/ }).waitFor();
await cap.moveTo(await near(qrDialog.getByText(/초 뒤 QR이 바뀌어요/), 0, 40), 700);
await cap.pause(3500);
await shot('08-qr');

cap.mark('transfer', '아이디로 티켓 양도 보내기');
await cap.click(qrDialog.getByRole('button', { name: '닫기' }), { after: 300 });
await cap.click(p.getByRole('button', { name: '양도', exact: true }).last(), { after: 400 });
await cap.type(p.getByPlaceholder('받는 분 아이디'), RECIPIENT, { delay: 80, after: 200 });
await cap.click(p.getByRole('button', { name: /에 양도$/ }), { after: 0 });
await p.getByText(/님께 양도를 보냈어요/).waitFor();
await cap.moveTo(await near(p.getByText(/님께 양도 중/), 0, 36), 600);
await cap.pause(1600);
await shot('09-transfer');

cap.mark('ticketbook', '티켓북: 관람 예정 티켓 스탬프');
await cap.click(p.getByRole('button', { name: /테스트 관람객/ }), { after: 400 });
await cap.click(p.getByRole('button', { name: /모바일 티켓북/ }), { after: 0 });
await p.getByRole('heading', { name: '나의 티켓북' }).waitFor();
await cap.pause(900);
await cap.moveTo(await near(p.getByText(/관람 예정/).last(), 0, 110), 700);
await cap.pause(1800);
await shot('10-ticketbook');

await cap.finish();
