import { startCapture, APP } from './lib.mjs';
import { resetBuyer } from './viewer-reset.mjs';

resetBuyer();
const cap = await startCapture('viewer-explore');
const p = cap.page;
const main = p.locator('main');

// 이 머신의 headless 렌더링은 mouse.move 한 번이 100~200ms 걸린다. lib 기본(16ms 간격)으로 움직이면 장면이 몇 배로 늘어나서 단계 수를 줄인다.
const MOVE_MS = 130;
const timed = (label, fn) => async (...args) => {
  const t0 = Date.now();
  await fn(...args);
  const took = Date.now() - t0;
  if (took > 1800) console.log(`[slow] ${label} ${took}ms`);
};
const move = timed('move', (target) => cap.moveTo(target, MOVE_MS));
const click = timed('click', (target, opts = {}) => cap.click(target, { moveMs: MOVE_MS, ...opts }));
const scroll = timed('scroll', (dy) => cap.scroll(dy, 100));

const pendingImages = () => [...document.images]
  .filter((i) => {
    const b = i.getBoundingClientRect();
    if (b.width === 0 || b.top >= innerHeight || b.bottom <= 0 || i.complete) return false;
    const x = Math.min(Math.max(b.left + b.width / 2, 0), innerWidth - 1);
    const y = Math.min(Math.max(b.top + b.height / 2, 0), innerHeight - 1);
    const top = document.elementFromPoint(x, y);
    return top === i || i.contains(top) || top?.contains(i);
  })
  .map((i) => i.currentSrc || i.src);

async function settle(ms = 4000) {
  const t0 = Date.now();
  await p.waitForLoadState('networkidle', { timeout: ms }).catch(() => {});
  const ok = await p.waitForFunction(`(${pendingImages.toString()})().length === 0`, null, { timeout: ms }).then(() => true, () => false);
  const took = Date.now() - t0;
  if (!ok || took > 1500) console.log(`[settle] ${took}ms ok=${ok}`, ok ? '' : (await p.evaluate(pendingImages)).slice(0, 3));
}

async function scrollTo(locator, offset = 140) {
  const box = await locator.boundingBox();
  await scroll(box.y - offset);
}

cap.mark('skip-login', '');
await cap.goto(`${APP}?auth=login`, 800);
await p.getByPlaceholder('아이디').fill('demo_buyer');
await p.getByPlaceholder('비밀번호').fill('PopconDev!2026');
await p.locator('button[type="submit"]').click();
const later = p.getByRole('button', { name: '나중에 할게요' });
await later.waitFor({ timeout: 8000 }).then(() => later.click()).catch(() => {});
await cap.goto(APP, 1500);
await settle();
await move({ x: 720, y: 720 });

cap.mark('hero', '홈: 지금 뜨는 행사 캐러셀');
const next = p.getByRole('button', { name: '다음 행사 카드' });
await click(next, { after: 1100 });
await click(next, { after: 1100 });
await settle(1500);
await cap.pause(700);

cap.mark('category', '카테고리 필터: 공연 · 팝업');
const filterBar = main.getByRole('button', { name: '팝업스토어', exact: true }).last();
await scrollTo(filterBar, 90);
await click(main.getByRole('button', { name: '공연', exact: true }).last(), { after: 900 });
await settle(2000);
await cap.pause(600);
await click(filterBar, { after: 900 });
await settle(2000);
await cap.pause(900);

// 검색 화면은 열릴 때 전체 행사 카드를 그리느라 메인 스레드가 수 초 멈춘다. 그 구간은 잘라 낸다.
cap.mark('skip-search-open', '');
await click(p.getByRole('button', { name: '통합 검색' }), { after: 600 });
// 검색창은 열리면서 자동 포커스된다. locator로 클릭하면 스크롤 안정 대기에 수십 초 걸려 좌표로만 옮긴다.
const box = await p.getByLabel('행사 검색어').boundingBox();

cap.mark('search', '통합 검색: 뮤지컬');
await move({ x: box.x + 160, y: box.y + box.height / 2 });
await p.keyboard.type('뮤지컬', { delay: 160 });
const sunny = main.locator('h3').filter({ hasText: '써니텐' }).first();
await sunny.waitFor();
await settle(2500);
await cap.pause(700);
await scroll(430);
await settle(1500);
await cap.pause(1200);

cap.mark('detail', '행사 상세 페이지');
await click(sunny, { after: 900 });
await settle();
await move({ x: 720, y: 300 });
await cap.pause(2400);

cap.mark('wish', '찜 하기 → 찜 목록에 저장');
await click(main.getByRole('button', { name: '찜', exact: true }), { after: 700 });
const heart = await p.getByTitle('관심 행사 찜 목록').boundingBox();
await move({ x: heart.x + heart.width / 2 + 6, y: heart.y + heart.height + 22 });
await cap.pause(2500);

cap.mark('poster', '공식 포스터 펼쳐보기');
await click(main.getByRole('button', { name: /공식 포스터/ }), { after: 600 });
await settle(2000);
await scroll(350);
await cap.pause(2400);

cap.mark('location', '오시는 길: 공연장 위치');
await click(main.getByRole('button', { name: /오시는 길/ }), { after: 500 });
// 휠이 지도 위에서 굴러가면 지도가 축소된다. 커서를 지도 밖으로 빼고 스크롤한다.
await move({ x: 1290, y: 420 });
await scroll(380);
await settle(3000);
await cap.pause(1300);

cap.mark('calendar', '일정 캘린더: 날짜별 오픈·마감');
await click(p.getByRole('button', { name: '일정 캘린더', exact: true }), { after: 800 });
await settle(2500);
const busiest = await main.locator('button[aria-label*="오픈"]').evaluateAll((els) => {
  const score = (el) => Number(/오픈 (\d+)/.exec(el.getAttribute('aria-label'))?.[1] ?? 0);
  return els.reduce((a, b) => (score(b) > score(a) ? b : a)).getAttribute('aria-label');
});
await click(main.getByLabel(busiest, { exact: true }), { after: 900 });
await settle(2000);
await move({ x: 1040, y: 520 });
await cap.pause(1200);

cap.mark('skip-map-load', '');
await click(p.getByRole('button', { name: '지도 탐색', exact: true }), { after: 600 });
await settle(5000);
await cap.pause(800);

cap.mark('map', '지도 탐색: 동네별 행사 찾기');
await move({ x: 520, y: 640 });
await cap.pause(500);
await click(main.getByRole('button', { name: /홍대/ }).first(), { after: 1200 });
await settle(4000);
await move({ x: 1000, y: 470 });
await cap.pause(1300);

cap.mark('skip-home', '');
await click(p.getByTitle('팝콘 홈으로 이동'), { after: 800 });
await settle();
const worldcupBtn = main.getByRole('button', { name: /취향 월드컵/ }).first();
await scrollTo(worldcupBtn, 330);
await settle(2000);
await cap.pause(500);

cap.mark('worldcup', '취향 월드컵: 둘 중 하나 고르기');
await click(worldcupBtn, { after: 900 });
const pick = p.getByRole('button', { name: '이 행사 선택' });
const choose = async (side) => {
  await settle(2000);
  await click(pick.nth(side), { after: 450 });
};
await choose(0);
await choose(1);
await cap.pause(300);

cap.mark('skip-worldcup-rounds', '');
await choose(1);
await choose(0);
await choose(0);

cap.mark('worldcup-result', '결승 → 나의 원픽 행사');
await choose(1);
await choose(0);
await settle(2000);
await move({ x: 720, y: 450 });
await cap.pause(1500);

cap.mark('recommend', '취향을 반영한 맞춤 추천');
await click(p.getByRole('button', { name: '닫기' }), { after: 1000 });
await settle(1500);
await move({ x: 340, y: 600 });
await move({ x: 960, y: 600 });
await cap.pause(1300);

await cap.finish();



