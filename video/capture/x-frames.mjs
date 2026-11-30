import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve(import.meta.dirname, '..');
const FFMPEG = path.join(ROOT, 'node_modules', '@remotion', 'compositor-win32-x64-msvc', 'ffmpeg.exe');
const name = process.argv[2] ?? 'viewer-explore';
const meta = JSON.parse(fs.readFileSync(path.join(ROOT, 'public', 'clips', `${name}.json`), 'utf8'));
const out = path.join(ROOT, 'capture', 'out', `${name}-frames`);
fs.rmSync(out, { recursive: true, force: true });
fs.mkdirSync(out, { recursive: true });
const mp4 = path.join(ROOT, 'public', 'clips', `${name}.mp4`);

meta.marks.forEach((m, i) => {
  const end = i + 1 < meta.marks.length ? meta.marks[i + 1].at : meta.duration;
  const dur = end - m.at;
  console.log(`${m.id}\t${m.at.toFixed(2)}\t${dur.toFixed(2)}\t${m.caption}`);
  if (m.id.startsWith('skip-')) return;
  for (const [tag, t] of [['a', m.at + 1.5], ['z', end - 0.15]]) {
    execFileSync(FFMPEG, ['-y', '-loglevel', 'error', '-ss', t.toFixed(2), '-i', mp4, '-frames:v', '1', '-vf', 'scale=960:-1',
      path.join(out, `${String(i).padStart(2, '0')}-${m.id}-${tag}.png`)]);
  }
});
console.log('duration', meta.duration);
