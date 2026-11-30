import { chromium } from 'playwright';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
export const BASE = process.env.POPCON_URL ?? 'http://localhost:8080';
export const APP = `${BASE}/popspot/index.html`;

const FFMPEG = path.join(ROOT, 'node_modules', '@remotion', `compositor-${process.platform}-${process.arch}${process.platform === 'win32' ? '-msvc' : ''}`, process.platform === 'win32' ? 'ffmpeg.exe' : 'ffmpeg');

const CSS_W = 1440;
const CSS_H = 810;
const SCALE = 1920 / CSS_W;

const CURSOR_SCRIPT = `
(() => {
  if (window.top !== window) return;
  const install = () => {
    if (document.getElementById('__cap_cursor')) return;
    const c = document.createElement('div');
    c.id = '__cap_cursor';
    c.style.cssText = 'position:fixed;left:0;top:0;width:26px;height:26px;z-index:2147483647;pointer-events:none;transform:translate(-100px,-100px);will-change:transform;';
    c.innerHTML = '<svg width="26" height="26" viewBox="0 0 24 24"><path d="M4 2l15 9.5-6.6 1.4L16 20l-2.8 1.3-3.5-7.1L4 18.5z" fill="#1c1917" stroke="#fff" stroke-width="1.6" stroke-linejoin="round"/></svg>';
    const r = document.createElement('div');
    r.id = '__cap_ripple';
    r.style.cssText = 'position:fixed;left:0;top:0;width:44px;height:44px;margin:-22px 0 0 -22px;border-radius:50%;border:4px solid #f43f5e;background:rgba(253,224,71,.45);z-index:2147483646;pointer-events:none;opacity:0;';
    document.documentElement.appendChild(r);
    document.documentElement.appendChild(c);
    const pos = (window.__capPos ||= { x: -100, y: -100 });
    c.style.transform = 'translate(' + pos.x + 'px,' + pos.y + 'px)';
    window.addEventListener('mousemove', (e) => {
      pos.x = e.clientX; pos.y = e.clientY;
      c.style.transform = 'translate(' + e.clientX + 'px,' + e.clientY + 'px)';
    }, true);
    window.addEventListener('mousedown', (e) => {
      r.style.transition = 'none';
      r.style.transform = 'translate(' + e.clientX + 'px,' + e.clientY + 'px) scale(.3)';
      r.style.opacity = '1';
      requestAnimationFrame(() => {
        r.style.transition = 'transform .45s ease-out, opacity .45s ease-out';
        r.style.transform = 'translate(' + e.clientX + 'px,' + e.clientY + 'px) scale(1.5)';
        r.style.opacity = '0';
      });
    }, true);
  };
  if (document.documentElement) install();
  document.addEventListener('DOMContentLoaded', install);
})();
`;

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const ease = (t) => (t < 0.5 ? 2 * t * t : 1 - (-2 * t + 2) ** 2 / 2);

/**
 * 화면 녹화 세션을 연다. name이 결과 파일 이름이 된다 (public/clips/<name>.mp4, <name>.json).
 * record:false로 열면 녹화 없이 같은 헬퍼로 화면만 탐색한다 (shot()으로 스크린샷 확인).
 */
export async function startCapture(name, { record = true } = {}) {
  const frameDir = path.join(ROOT, 'capture', 'out', name);
  fs.rmSync(frameDir, { recursive: true, force: true });
  fs.mkdirSync(frameDir, { recursive: true });

  const browser = await chromium.launch({
    headless: true,
    // 창 자체의 배율을 올려야 screencast가 1920x1080 실제 픽셀로 나온다 (deviceScaleFactor 에뮬레이션은 CSS 크기로 줄어든다)
    args: [`--force-device-scale-factor=${SCALE}`, `--window-size=${CSS_W},${CSS_H}`, '--hide-scrollbars'],
  });
  const context = await browser.newContext({
    viewport: null,
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
  });
  await context.addInitScript(CURSOR_SCRIPT);
  const page = await context.newPage();
  page.setDefaultTimeout(15000);

  const frames = [];
  const marks = [];
  let cdp = null;
  let mouse = { x: CSS_W / 2, y: CSS_H / 2 };

  if (record) {
    cdp = await context.newCDPSession(page);
    cdp.on('Page.screencastFrame', ({ data, metadata, sessionId }) => {
      const file = `f${String(frames.length).padStart(6, '0')}.jpg`;
      frames.push({ file, t: metadata.timestamp });
      fs.writeFileSync(path.join(frameDir, file), Buffer.from(data, 'base64'));
      cdp.send('Page.screencastFrameAck', { sessionId }).catch(() => {});
    });
    await cdp.send('Page.startScreencast', { format: 'jpeg', quality: 92, maxWidth: 1920, maxHeight: 1080, everyNthFrame: 1 });
  }

  const now = () => Date.now() / 1000;

  const api = {
    page,
    context,
    pause: sleep,

    /** 자막·편집 기준점. 이 시점부터 다음 mark까지가 한 장면이다. */
    mark(id, caption = '') {
      marks.push({ id, caption, t: now() });
      console.log(`[mark] ${id} ${caption}`);
    },

    async goto(url, wait = 1200) {
      await page.goto(url, { waitUntil: 'domcontentloaded' });
      await page.waitForLoadState('networkidle').catch(() => {});
      await sleep(wait);
    },

    /** 커서를 사람처럼 부드럽게 옮긴다. target은 locator 또는 {x,y}. */
    async moveTo(target, ms = 650) {
      let to = target;
      if (typeof target.boundingBox === 'function') {
        await target.scrollIntoViewIfNeeded().catch(() => {});
        const box = await target.boundingBox();
        if (!box) throw new Error('moveTo: 화면에 보이지 않는 요소');
        to = { x: box.x + box.width / 2, y: box.y + box.height / 2 };
      }
      const from = { ...mouse };
      const steps = Math.max(8, Math.round(ms / 16));
      for (let i = 1; i <= steps; i++) {
        const k = ease(i / steps);
        await page.mouse.move(from.x + (to.x - from.x) * k, from.y + (to.y - from.y) * k);
        await sleep(ms / steps);
      }
      mouse = to;
    },

    async click(target, { after = 700, moveMs = 650 } = {}) {
      await api.moveTo(target, moveMs);
      await sleep(180);
      await page.mouse.down();
      await sleep(70);
      await page.mouse.up();
      await sleep(after);
    },

    async type(target, text, { delay = 75, after = 400 } = {}) {
      await api.click(target, { after: 200 });
      await page.keyboard.type(text, { delay });
      await sleep(after);
    },

    async scroll(dy, ms = 900) {
      const steps = Math.max(6, Math.round(ms / 16));
      for (let i = 0; i < steps; i++) {
        await page.mouse.wheel(0, dy / steps);
        await sleep(ms / steps);
      }
      await sleep(250);
    },

    /** 탐색용 스크린샷 (capture/out/<name>/shot-<label>.png). */
    async shot(label) {
      const file = path.join(frameDir, `shot-${label}.png`);
      await page.screenshot({ path: file, scale: 'css' });
      return file;
    },

    async finish() {
      await sleep(600);
      const end = now();
      if (cdp) await cdp.send('Page.stopScreencast').catch(() => {});
      await browser.close();
      if (!record) return null;
      if (frames.length < 2) throw new Error('녹화된 프레임이 없다');

      const t0 = frames[0].t;
      const list = ["ffconcat version 1.0"];
      frames.forEach((f, i) => {
        const next = i + 1 < frames.length ? frames[i + 1].t : end;
        list.push(`file '${f.file}'`, `duration ${Math.max(0.001, next - f.t).toFixed(4)}`);
      });
      list.push(`file '${frames.at(-1).file}'`);
      fs.writeFileSync(path.join(frameDir, 'list.txt'), list.join('\n'));

      const clipDir = path.join(ROOT, 'public', 'clips');
      fs.mkdirSync(clipDir, { recursive: true });
      const mp4 = path.join(clipDir, `${name}.mp4`);
      execFileSync(
        FFMPEG,
        ['-y', '-loglevel', 'error', '-f', 'concat', '-safe', '0', '-i', 'list.txt',
          '-fps_mode', 'cfr', '-r', '30', '-pix_fmt', 'yuv420p', '-color_range', 'tv',
          '-c:v', 'libx264', '-preset', 'medium', '-crf', '16', '-g', '15', '-movflags', '+faststart', mp4],
        { cwd: frameDir, stdio: ['ignore', 'ignore', 'inherit'] },
      );
      const meta = {
        name,
        duration: +(end - t0).toFixed(3),
        marks: marks.map((m) => ({ id: m.id, caption: m.caption, at: +Math.max(0, m.t - t0).toFixed(3) })),
      };
      fs.writeFileSync(path.join(clipDir, `${name}.json`), JSON.stringify(meta, null, 2));
      console.log(`[done] ${mp4} ${meta.duration}s, ${frames.length} frames, ${marks.length} marks`);
      return meta;
    },
  };
  return api;
}
