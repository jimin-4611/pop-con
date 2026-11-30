// 녹화 클립의 장면 표시(mark) + 내레이션 대본(demo-script.json)으로 시연 영상 편집표를 만든다.
// 내레이션 mp3는 edge-tts로 만들고(문장이 바뀐 것만 다시), 실제 길이를 재서 장면 길이·재생 속도를 정한다.
// node capture/plan-demo.mjs → src/demo/plan.json
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const FPS = 30;
const VOICE = 'ko-KR-SunHiNeural';
const RATE = '+8%';
const PAD = 0.45; // 내레이션 뒤 여유 (초)
const MIN_SCENE = 3.4;
const MAX_SPEED = 1.8;

const bin = path.join(ROOT, 'node_modules', '@remotion', 'compositor-win32-x64-msvc');
const ffprobe = path.join(bin, 'ffprobe.exe');
const tts = path.join(ROOT, '.venv', 'Scripts', 'edge-tts.exe');

const script = JSON.parse(fs.readFileSync(path.join(ROOT, 'capture', 'demo-script.json'), 'utf8'));
const audioDir = path.join(ROOT, 'public', 'audio', 'demo');
fs.mkdirSync(audioDir, { recursive: true });

const probe = (f) => Number(execFileSync(ffprobe, ['-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', f]).toString().trim());

function speak(key, text) {
  const h = crypto.createHash('sha1').update(`${VOICE}|${RATE}|${text}`).digest('hex').slice(0, 8);
  const file = `${key.replace(/[^\w-]+/g, '_')}-${h}.mp3`;
  const abs = path.join(audioDir, file);
  if (!fs.existsSync(abs)) {
    execFileSync(tts, ['--voice', VOICE, `--rate=${RATE}`, '--text', text, '--write-media', abs], { stdio: 'ignore' });
  }
  return { audio: `audio/demo/${file}`, narr: probe(abs) };
}

const f = (s) => Math.round(s * FPS);
const items = [];
const missing = [];

const card = (kind, data, line, minSec) => {
  const v = line ? speak(`${kind}-${data.key ?? kind}`, line) : { audio: null, narr: 0 };
  items.push({ kind, ...data, line, audio: v.audio, frames: f(Math.max(minSec, v.narr + PAD + 0.3)) });
};

card('title', { key: 'title' }, script.intro, 4.5);

for (const sec of script.sections) {
  card('chapter', { key: sec.role, role: sec.role, title: sec.title, sub: sec.sub, color: sec.color, index: script.sections.indexOf(sec) + 1 }, sec.line, 3.2);
  for (const clip of sec.clips) {
    const metaFile = path.join(ROOT, 'public', 'clips', `${clip}.json`);
    if (!fs.existsSync(metaFile)) { missing.push(`${clip}.json 없음`); continue; }
    const meta = JSON.parse(fs.readFileSync(metaFile, 'utf8'));
    meta.marks.forEach((m, i) => {
      if (m.id.startsWith('skip-')) return;
      const key = `${clip}/${m.id}`;
      if (script.drop?.includes(key)) return;
      const start = m.at;
      const end = i + 1 < meta.marks.length ? meta.marks[i + 1].at : meta.duration;
      const cut = script.trim?.[key] ?? {};
      const s0 = start + (cut.head ?? 0);
      const s1 = end - (cut.tail ?? 0.15);
      const seg = Math.max(0.5, s1 - s0);
      const line = script.lines[key];
      if (!line) missing.push(`대본 없음: ${key}`);
      const v = line ? speak(key.replace('/', '__'), line) : { audio: null, narr: 0 };
      const want = Math.max(MIN_SCENE, v.narr + PAD);
      const speed = Math.min(MAX_SPEED, Math.max(1, seg / want));
      const shown = seg / speed;
      items.push({
        kind: 'scene', key, role: sec.role, color: sec.color, clip: `clips/${clip}.mp4`,
        caption: script.captions?.[key] ?? m.caption, line, audio: v.audio,
        trimBefore: f(s0), trimAfter: f(s1), speed: +speed.toFixed(3),
        frames: f(Math.max(shown, want)), holdFrom: f(shown),
      });
    });
  }
}
card('outro', { key: 'outro' }, script.outro, 5.5);

let at = 0;
for (const it of items) { it.from = at; at += it.frames; }
const plan = { fps: FPS, frames: at, items };
fs.mkdirSync(path.join(ROOT, 'src', 'demo'), { recursive: true });
fs.writeFileSync(path.join(ROOT, 'src', 'demo', 'plan.json'), JSON.stringify(plan, null, 2));

console.log(`total ${(at / FPS).toFixed(1)}s, ${items.length} items`);
for (const it of items) {
  console.log(`${(it.from / FPS).toFixed(1).padStart(6)}s ${String((it.frames / FPS).toFixed(1)).padStart(5)}s ${it.kind.padEnd(7)} ${it.key ?? ''} ${it.speed ? `x${it.speed}` : ''}`);
}
if (missing.length) console.log('\n!! ' + missing.join('\n!! '));
