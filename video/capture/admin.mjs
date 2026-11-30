import { execFile, execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { startCapture, APP } from './lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const DESKTOP_DOCKER = path.join(process.env.LOCALAPPDATA ?? '', 'Programs', 'DockerDesktop', 'resources', 'bin', 'docker.exe');
const DOCKER = fs.existsSync(DESKTOP_DOCKER) ? DESKTOP_DOCKER : 'docker';
const MYSQL = ['exec', '-i', '-e', 'MYSQL_PWD=popcon-dev-db', 'popcon-team-dev-mysql-1',
  'mysql', '--default-character-set=utf8mb4', '-upopcon_dev', 'popcon_dev'];
const SEED = fs.readFileSync(path.join(HERE, 'admin-seed.sql'), 'utf8');
const UNAPPROVE_SEED_EVENTS = `UPDATE event e JOIN member m ON m.member_id = e.owner_member_id
  SET e.status = 'PENDING', e.approved_at = NULL WHERE m.login_id = 'vid_owner' AND e.sale_type = 'ENTRY';`;

const seed = () => execFileSync(DOCKER, MYSQL, { input: SEED, stdio: ['pipe', 'inherit', 'inherit'] });

// lib.mjs의 커서 이동은 단계마다 mouse.move 왕복 시간이 더해져 요청한 ms의 약 2배가 걸린다
const MOVE = 330;
const CLICK = { moveMs: MOVE, after: 300 };

seed();

const cap = await startCapture('admin');
const p = cap.page;
await cap.context.addInitScript(() => {
  try { localStorage.setItem('popcon_pref_onboarding_1', 'done'); } catch { /* storage off */ }
});
p.on('dialog', (dialog) => void dialog.accept());

const nav = (label) => p.getByRole('navigation', { name: '관리자 메뉴' }).getByRole('button', { name: label });
const toast = (text) => p.getByRole('status').filter({ hasText: text }).waitFor();
// 처리 결과 배너는 4초 뒤 사라지며 아래 패널을 위로 밀어 올린다. 그 전에 패널 안 버튼을 겨누면 다른 행을 누르므로,
// 커서를 패널 쪽으로 옮기는 동안 배너가 사라지기를 기다린다
const settle = (toward) => Promise.all([
  p.getByRole('status').waitFor({ state: 'detached', timeout: 6000 }),
  cap.moveTo(toward, 250),
]);
const openSection = async (label, toward) => {
  await cap.click(nav(label), CLICK);
  await settle(toward);
};

async function scenes() {
  cap.mark('skip-login', '');
  await cap.goto(`${APP}?auth=login`, 500);
  await cap.page.getByPlaceholder('아이디').fill('demo_admin');
  await cap.page.getByPlaceholder('비밀번호').fill('PopconDev!2026');
  await cap.click(p.locator('button[type="submit"]'), { moveMs: 120, after: 1200 });
  await cap.goto(`${APP}?tab=admin`, 400);
  await p.getByText('민준팝업러').first().waitFor();
  // 대화상자 뒤 배경 흐림(backdrop-filter)은 헤드리스 소프트웨어 렌더링에서 입력·프레임을 3배 느리게 만든다.
  // 녹화에서만 흐림을 끄고 어두운 배경은 그대로 둔다
  await p.addStyleTag({ content: '*{backdrop-filter:none!important}' });
  await cap.moveTo({ x: 560, y: 300 }, 120);
  await cap.pause(400);

  cap.mark('dashboard', '관리자 대시보드로 현황 파악');
  await cap.moveTo(p.getByText('전체 회원'), MOVE);
  await cap.pause(300);
  await cap.moveTo(p.getByText('진행 중·예정 행사'), MOVE);
  await cap.pause(400);
  await cap.moveTo(p.getByText('검토를 기다리는 관계자 신청이'), MOVE);
  await cap.pause(500);
  await cap.moveTo(p.getByText('최근 처리 이력'), MOVE);
  await cap.pause(800);

  cap.mark('event-review', '등록된 행사를 검토하고 승인');
  await cap.click(nav('행사 심사'), CLICK);
  const eventRow = p.locator('section[aria-label="일반예매 심사"] li').filter({ hasText: '빛의 정원' });
  await eventRow.waitFor();
  await cap.moveTo(eventRow.getByText('빛의 정원: 미디어아트展'), MOVE);
  await cap.pause(400);
  await cap.moveTo(eventRow.getByText('회차 1개'), MOVE);
  await cap.pause(500);
  await cap.click(eventRow.getByRole('button', { name: '승인', exact: true }), { moveMs: MOVE, after: 100 });
  await toast('일반예매 행사를 승인했어요.');
  await cap.pause(1300);
  // 승인된 시드 행사가 다른 녹화(관람객 화면)의 공개 목록에 오래 남지 않게 바로 심사 대기로 되돌린다
  execFile(DOCKER, MYSQL).stdin.end(UNAPPROVE_SEED_EVENTS);

  cap.mark('member-suspend', '신고 누적 회원 계정 정지');
  await openSection('회원 관리', { x: 1000, y: 420 });
  const spamRow = p.locator('tr').filter({ hasText: 'vid_spam' });
  await spamRow.waitFor();
  await cap.click(spamRow.getByRole('button', { name: '정지', exact: true }), { moveMs: 450, after: 200 });
  const dialog = p.getByRole('dialog');
  await cap.type(dialog.locator('textarea'), '거래 유도 글 반복', { delay: 0, after: 200 });
  await cap.click(dialog.getByRole('button', { name: '정지하기' }), { moveMs: MOVE, after: 100 });
  await toast('티켓양도해요 회원을 정지했습니다.');
  await cap.moveTo(spamRow.getByText('정지', { exact: true }).first(), MOVE);
  await cap.pause(1100);

  cap.mark('member-release', '소명 확인 후 정지 해제');
  await settle({ x: 1040, y: 520 });
  await cap.click(spamRow.getByRole('button', { name: '정지 해제' }), { moveMs: 250, after: 300 });
  await cap.type(dialog.locator('textarea'), '소명 확인 완료', { delay: 0, after: 200 });
  await cap.click(dialog.getByRole('button', { name: '해제하기' }), { moveMs: MOVE, after: 100 });
  await toast('티켓양도해요 회원의 정지를 해제했습니다.');
  await cap.moveTo(spamRow.getByText('정상', { exact: true }), MOVE);
  await cap.pause(1100);

  cap.mark('partner-approve', '관계자 신청을 검토하고 승인');
  await openSection('관계자 신청', { x: 600, y: 420 });
  const requestRow = p.locator('tr').filter({ hasText: '세린 아트스튜디오' });
  await requestRow.waitFor();
  await cap.moveTo(requestRow.getByText('세린 아트스튜디오'), MOVE);
  await cap.pause(300);
  await cap.moveTo(requestRow.getByText('팝업: 겨울 일러스트 굿즈 팝업', { exact: false }), MOVE);
  await cap.pause(600);
  await cap.click(requestRow.getByRole('button', { name: '승인' }), { moveMs: MOVE, after: 100 });
  await toast('세린 아트스튜디오 신청을 승인했습니다.');
  await p.getByText('해당하는 관계자 신청이 없습니다.').waitFor();
  await cap.pause(1300);

  cap.mark('report-hide', '광고성 리뷰 신고를 숨김 처리');
  await openSection('신고 관리', { x: 700, y: 360 });
  const reportRow = p.locator('section[aria-label="신고 관리"] li').filter({ hasText: '물방울양도' }).first();
  await reportRow.waitFor();
  await cap.moveTo(reportRow.getByText('같은 대상 신고 2건'), MOVE);
  await cap.pause(400);
  await cap.moveTo(reportRow.getByText('물방울양도', { exact: false }), MOVE);
  await cap.pause(500);
  await cap.click(reportRow.getByRole('button', { name: '숨기기' }), { moveMs: MOVE, after: 100 });
  await toast('리뷰를 숨겼어요. 신고 2건을 처리했어요.');
  await cap.moveTo(p.getByText('리뷰를 숨겼어요.'), MOVE);
  await cap.pause(1100);

  cap.mark('activity', '모든 조치는 처리 이력으로 기록');
  await openSection('처리 이력', { x: 500, y: 330 });
  await p.getByText('세린 아트스튜디오').first().waitFor();
  await cap.moveTo(p.getByText('관계자 승인').first(), MOVE);
  await cap.pause(500);
  await cap.moveTo(p.getByText('정지 해제').first(), MOVE);
  await cap.pause(1300);
}

try {
  await scenes();
  await cap.finish();
} catch (error) {
  console.log(await cap.shot('fail'));
  throw error;
} finally {
  seed();
  console.log('[reset] admin demo data restored');
}
