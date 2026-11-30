import { chromium } from 'playwright';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { startCapture, APP, BASE } from './lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const RECORD = process.env.ORG_RECORD !== '0';
const TITLE = '팝콘 겨울 콘서트 2026';
const ORGANIZER_ID = 2;
const POSTER = path.join(HERE, 'assets', 'winter-concert-poster.png');

const DOCKER_BIN = path.join(process.env.LOCALAPPDATA ?? '', 'Programs', 'DockerDesktop', 'resources', 'bin');
const env = { ...process.env, PATH: `${DOCKER_BIN}${path.delimiter}${process.env.PATH}` };

function sql(statements) {
  return execFileSync('docker', ['exec', '-i', '-e', 'MYSQL_PWD=popcon-dev-db', 'popcon-team-dev-mysql-1',
    'mysql', '--default-character-set=utf8mb4', '-N', '-upopcon_dev', 'popcon_dev'],
  { input: statements, env, encoding: 'utf8' });
}

// 이전 실행이 등록한 '팝콘 겨울 콘서트 2026'(대표 행사 + 회차 행사)과 딸린 행을 지운다. 시드 데모 행사는 건드리지 않는다
function resetDemoData() {
  const eventTables = ['ticket', 'reservation_item', 'reservation', 'waitlist_offer', 'waitlist', 'lottery',
    'group_booking_member', 'group_booking', 'wishlist', 'review', 'viewing_record', 'search_index_retry',
    'event_tag', 'event_link', 'event_operating_hour', 'event_source_map', 'entry_ticket_type', 'event_schedule', 'ticketing'];
  const out = sql(`
SET FOREIGN_KEY_CHECKS=0;
DROP TEMPORARY TABLE IF EXISTS x_ev;
CREATE TEMPORARY TABLE x_ev AS SELECT event_id, layout_id, venue_id FROM event
 WHERE owner_member_id = ${ORGANIZER_ID} AND title = '${TITLE}' AND event_id <> 1;
${eventTables.map((t) => `DELETE FROM ${t} WHERE event_id IN (SELECT event_id FROM x_ev);`).join('\n')}
DELETE FROM event WHERE event_id IN (SELECT event_id FROM x_ev);
DELETE FROM layout_seat WHERE layout_id IN (SELECT layout_id FROM x_ev);
DELETE FROM layout_object WHERE layout_id IN (SELECT layout_id FROM x_ev);
DELETE FROM seat_layout WHERE layout_id IN (SELECT layout_id FROM x_ev) AND layout_id <> 1;
DELETE FROM venue WHERE venue_id IN (SELECT venue_id FROM x_ev) AND venue_id NOT IN (SELECT venue_id FROM event WHERE venue_id IS NOT NULL);
SELECT COUNT(*) FROM x_ev;
SET FOREIGN_KEY_CHECKS=1;
`);
  console.log(`[reset] removed ${out.trim()} event rows from previous runs`);
}

async function ensurePoster() {
  if (fs.existsSync(POSTER)) return;
  fs.mkdirSync(path.dirname(POSTER), { recursive: true });
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 600, height: 800 } });
  await page.setContent(`<!doctype html><meta charset="utf-8"><body style="margin:0">
<div style="width:600px;height:800px;box-sizing:border-box;padding:56px 48px;font-family:'Malgun Gothic',sans-serif;color:#fff;
  background:radial-gradient(circle at 30% 20%,#3b4cca 0,#1e1b4b 55%,#0b0a1f 100%);position:relative;overflow:hidden">
  ${Array.from({ length: 60 }, (_, i) => `<div style="position:absolute;left:${(i * 97) % 600}px;top:${(i * 53) % 800}px;width:${2 + (i % 4)}px;height:${2 + (i % 4)}px;border-radius:50%;background:#fff;opacity:${0.3 + (i % 5) / 8}"></div>`).join('')}
  <div style="position:relative;font-size:22px;letter-spacing:8px;color:#fde68a;font-weight:700">POP-CON LIVE</div>
  <div style="position:relative;margin-top:180px;font-size:84px;font-weight:900;line-height:1.05">팝콘<br>겨울 콘서트</div>
  <div style="position:relative;font-size:120px;font-weight:900;color:#fbbf24;line-height:1">2026</div>
  <div style="position:relative;margin-top:60px;font-size:26px;font-weight:700">2026.12.24 — 12.25</div>
  <div style="position:relative;margin-top:8px;font-size:22px;color:#c7d2fe">팝콘아트홀 대극장</div>
</div></body>`);
  await page.screenshot({ path: POSTER });
  await browser.close();
}

resetDemoData();
await ensurePoster();

const cap = await startCapture(RECORD ? 'organizer' : 'x-organizer', { record: RECORD });
const { page } = cap;
const shot = async (label) => { if (!RECORD) console.log(await cap.shot(label)); };

try {
cap.mark('skip-login', '');
await cap.goto(APP, 600);
await page.evaluate((id) => localStorage.setItem(`popcon_pref_onboarding_${id}`, 'done'), ORGANIZER_ID);
await page.getByRole('button', { name: '로그인' }).first().click();
await page.getByPlaceholder('아이디').fill('demo_organizer');
await page.getByPlaceholder('비밀번호').fill('PopconDev!2026');
await page.locator('button[type=submit]').last().click();
await page.getByText('테스트 주최사').first().waitFor();
await cap.goto(`${APP}?tab=partner&section=my-events`, 300);
await page.getByText('팝콘 지정석 티켓팅 데모').waitFor();
await cap.moveTo({ x: 900, y: 600 }, 200);
await cap.pause(500);

cap.mark('console', '관계자 센터에서 내 행사를 한눈에');
await cap.moveTo(page.getByText('팝콘 지정석 티켓팅 데모'), 700);
await cap.pause(1000);
await cap.moveTo(page.getByText('공개 중').first(), 500);
await cap.pause(1300);
await shot('console');

cap.mark('reg-start', '예매 방식을 골라 행사 등록 시작');
await cap.click(page.getByRole('navigation', { name: '관계자 메뉴' }).getByRole('button', { name: '행사 등록' }), { after: 400 });
await cap.moveTo(page.getByRole('button', { name: /티켓팅.*좌석 배치/ }), 600);
await cap.pause(500);
await cap.click(page.getByRole('button', { name: /티켓팅.*좌석 배치/ }), { after: 200 });
await page.getByPlaceholder('행사명을 입력하세요').waitFor();
await cap.pause(500);
await shot('reg-start');

cap.mark('reg-title', '행사명과 기본 정보 입력');
await cap.type(page.getByPlaceholder('행사명을 입력하세요'), TITLE, { delay: 90 });
await cap.pause(1200);

cap.mark('skip-fill-basic', '');
await page.getByPlaceholder('행사가 열리는 장소').fill('팝콘아트홀 대극장');
await page.locator('label:has-text("행사 시작일") input').fill('2026-12-24');
await page.locator('label:has-text("행사 종료일") input').fill('2026-12-25');
await page.getByPlaceholder('도로명 주소').fill('서울특별시 마포구 월드컵북로 400');
await page.getByPlaceholder('행사 내용을 입력하세요').fill(
  '한 해를 마무리하는 팝콘의 겨울 콘서트. 크리스마스 이브와 당일 두 회차, 오케스트라와 함께하는 캐럴 무대와 앙코르 스페셜까지 준비했어요.');
await page.locator('input[type=file]').first().setInputFiles(POSTER);
// 앱 버그 우회: 업로드가 넣는 상대 경로(/uploads/...)는 type=url 입력의 브라우저 검사에 걸려 '다음'이 막힌다. 같은 파일의 절대 주소로 바꾼다
const posterInput = page.getByPlaceholder('https://');
await page.waitForFunction(() => document.querySelector('input[placeholder="https://"]')?.value.startsWith('/uploads/'));
await posterInput.fill(BASE + await posterInput.inputValue());
await page.getByRole('img', { name: '행사 포스터 미리보기' }).waitFor({ state: 'visible' });
await page.waitForFunction(() => {
  const img = document.querySelector('img[alt="행사 포스터 미리보기"]');
  return img && img.complete && img.naturalWidth > 0 && !img.classList.contains('invisible');
});
await page.evaluate(() => window.scrollTo({ top: 0 }));
await cap.pause(300);

cap.mark('reg-poster', '포스터를 올리면 바로 미리보기');
await cap.moveTo(page.getByRole('img', { name: '행사 포스터 미리보기' }), 800);
await cap.pause(1800);
await shot('reg-poster');

cap.mark('skip-to-rounds', '');
await page.getByRole('button', { name: '다음' }).click();
await page.getByRole('heading', { name: '티켓 오픈 일정' }).waitFor();
await page.locator('label:has-text("1인당 예약 한도") select').selectOption('4');
await cap.pause(300);

cap.mark('rounds', '티켓 오픈 시각과 공연 회차 설정');
await cap.moveTo(page.locator('label:has-text("티켓 오픈 시각") input'), 700);
await cap.pause(900);
await cap.click(page.getByRole('button', { name: '회차 추가' }), { after: 900 });
await cap.pause(1000);
await shot('rounds');

cap.mark('skip-to-seatmap', '');
await page.getByRole('button', { name: '좌석 배치 만들기' }).scrollIntoViewIfNeeded();
await cap.pause(200);

cap.mark('seatmap-open', '좌석 배치도 편집기');
await cap.click(page.getByRole('button', { name: '좌석 배치 만들기' }), { after: 300 });
await page.getByRole('heading', { name: '좌석 배치 편집' }).waitFor();
await page.getByRole('heading', { name: '좌석 배치 편집' }).evaluate((el) => el.scrollIntoView({ block: 'start' }));
await page.evaluate(() => window.scrollBy(0, -90));
await cap.moveTo(page.getByRole('toolbar', { name: '편집 도구' }), 700);
await cap.pause(1500);
await shot('seatmap-open');

const sectionPanel = page.locator('section[aria-labelledby="seatmap-sections"]');
async function fillSection(name, rows, perRow, grade) {
  await sectionPanel.getByRole('button', { name: '구역 추가' }).click();
  await sectionPanel.getByPlaceholder('A구역').fill(name);
  await sectionPanel.locator('label:has-text("열 수") input').fill(String(rows));
  await sectionPanel.locator('label:has-text("열당 좌석 수") input').fill(String(perRow));
  await sectionPanel.locator('label:has-text("등급") select').selectOption({ label: grade });
}

cap.mark('skip-section-form', '');
await fillSection('VIP구역', 4, 20, 'VIP석');
await sectionPanel.getByRole('button', { name: '구역 만들기' }).scrollIntoViewIfNeeded();
await cap.moveTo(sectionPanel.getByPlaceholder('A구역'), 200);
await cap.pause(200);

cap.mark('seatmap-sections', '구역을 추가하면 좌석이 자동 배치');
await cap.pause(900);
await cap.click(sectionPanel.getByRole('button', { name: '구역 만들기' }), { after: 400 });
await page.locator('section[aria-labelledby="seatmap-summary"]').evaluate((el) => {
  window.scrollTo({ top: el.getBoundingClientRect().top + window.scrollY - 90, behavior: 'smooth' });
});
await cap.pause(900);
const vipLabel = await page.getByText('VIP구역', { exact: true }).first().boundingBox();
await cap.moveTo({ x: vipLabel.x + 130, y: vipLabel.y + 40 }, 600);
await cap.pause(1400);
await shot('seatmap-sections');

cap.mark('skip-second-section', '');
await fillSection('R구역', 6, 24, 'R석');
await sectionPanel.getByRole('button', { name: '구역 만들기' }).click();
await page.locator('section[aria-labelledby="seatmap-summary"]').evaluate((el) => {
  window.scrollTo({ top: el.getBoundingClientRect().top + window.scrollY - 90 });
});
await cap.pause(500);

cap.mark('seatmap-price', '등급별 가격과 예상 매출');
const price = (id) => page.locator(`#seatmap-grade-price-${id}`);
await cap.click(price('g1'), { after: 150 });
await page.keyboard.press('Control+A');
await page.keyboard.type('154000', { delay: 60 });
await cap.click(price('g2'), { after: 150 });
await page.keyboard.press('Control+A');
await page.keyboard.type('132000', { delay: 60 });
await cap.moveTo(page.locator('section[aria-labelledby="seatmap-summary"]').getByText('합계'), 600);
await cap.pause(1400);
await shot('seatmap-price');

cap.mark('seatmap-apply', '배치를 적용해 좌석 확정');
await cap.click(page.getByRole('button', { name: '배치 적용' }), { after: 500 });
await page.getByText('좌석 배치를 적용했어요.').waitFor();
await page.getByRole('button', { name: '좌석 배치 수정' }).evaluate((el) => el.scrollIntoView({ block: 'center' }));
await cap.pause(1500);
await shot('seatmap-apply');

cap.mark('skip-to-confirm', '');
await page.getByRole('button', { name: '다음' }).click();
await page.getByRole('region', { name: '등록 내용 확인' }).waitFor();
await cap.pause(600);

cap.mark('confirm', '최종 확인 후 심사 요청');
await cap.scroll(520, 1000);
await cap.pause(500);
await cap.click(page.getByRole('button', { name: '티켓팅 등록' }), { after: 300 });
await page.getByText(/티켓팅을 등록했어요/).waitFor();
await page.getByText(/티켓팅을 등록했어요/).evaluate((el) => el.scrollIntoView({ block: 'center' }));
await cap.moveTo(page.getByText(/티켓팅을 등록했어요/), 500);
await cap.pause(1400);
await shot('confirm');

cap.mark('pending', '새 행사는 관리자 심사 대기');
await cap.click(page.getByRole('button', { name: '내 행사 보기' }), { after: 200 });
await page.getByText(TITLE).first().waitFor();
await cap.pause(300);
await cap.moveTo(page.getByText(TITLE).first(), 600);
await cap.pause(400);
await cap.moveTo(page.getByText('2026.12.24 ~ 2026.12.25').first(), 400);
await cap.pause(1500);
await shot('pending');

} catch (error) {
  console.log(await cap.shot('error'));
  throw error;
}
await cap.finish();
