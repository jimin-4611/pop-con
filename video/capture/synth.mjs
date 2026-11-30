// 레트로 칩튠 BGM과 효과음을 코드로 합성해 WAV로 쓴다.
// node capture/synth.mjs ad          → public/audio/bgm-ad.wav (30초, 끝에 마무리 화음)
// node capture/synth.mjs demo 170    → public/audio/bgm-demo.wav (170초, 잔잔한 버전, 끝에서 페이드)
// node capture/synth.mjs sfx         → public/audio/sfx-*.wav
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const OUT = path.join(ROOT, 'public', 'audio');
const SR = 44100;

const midi = (n) => 440 * 2 ** ((n - 69) / 12);

function mkBuf(seconds) {
  const n = Math.ceil(seconds * SR);
  return [new Float32Array(n), new Float32Array(n)];
}

function writeWav(file, [L, R]) {
  const n = L.length;
  const data = Buffer.alloc(n * 4);
  let peak = 0;
  for (let i = 0; i < n; i++) peak = Math.max(peak, Math.abs(L[i]), Math.abs(R[i]));
  const g = peak > 0.89 ? 0.89 / peak : 1;
  for (let i = 0; i < n; i++) {
    data.writeInt16LE(Math.round(Math.max(-1, Math.min(1, L[i] * g)) * 32767), i * 4);
    data.writeInt16LE(Math.round(Math.max(-1, Math.min(1, R[i] * g)) * 32767), i * 4 + 2);
  }
  const h = Buffer.alloc(44);
  h.write('RIFF', 0); h.writeUInt32LE(36 + data.length, 4); h.write('WAVE', 8);
  h.write('fmt ', 12); h.writeUInt32LE(16, 16); h.writeUInt16LE(1, 20); h.writeUInt16LE(2, 22);
  h.writeUInt32LE(SR, 24); h.writeUInt32LE(SR * 4, 28); h.writeUInt16LE(4, 32); h.writeUInt16LE(16, 34);
  h.write('data', 36); h.writeUInt32LE(data.length, 40);
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, Buffer.concat([h, data]));
  console.log(`${file} ${(n / SR).toFixed(2)}s gain=${g.toFixed(2)}`);
}

// 결정적 노이즈 (매번 같은 결과)
let seed = 7;
const rnd = () => ((seed = (seed * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff) * 2 - 1;

const osc = {
  square: (ph, duty = 0.5) => ((ph % 1) < duty ? 1 : -1),
  tri: (ph) => 1 - 4 * Math.abs((ph % 1) - 0.5),
  saw: (ph) => 2 * (ph % 1) - 1,
};

/** 한 음을 버퍼에 더한다. env: attack/decay/sustain/release(초). pan -1..1 */
function note(buf, t0, dur, freq, { wave = 'square', duty = 0.5, vol = 0.1, a = 0.005, d = 0.08, s = 0.5, r = 0.06, pan = 0, vib = 0, slide = 0 } = {}) {
  const [L, R] = buf;
  const i0 = Math.floor(t0 * SR);
  const len = Math.floor((dur + r) * SR);
  const gl = vol * Math.min(1, 1 - pan), gr = vol * Math.min(1, 1 + pan);
  let ph = 0;
  for (let k = 0; k < len && i0 + k < L.length; k++) {
    const t = k / SR;
    let e;
    if (t < a) e = t / a;
    else if (t < a + d) e = 1 - (1 - s) * ((t - a) / d);
    else if (t < dur) e = s;
    else e = s * Math.max(0, 1 - (t - dur) / r);
    const f = freq * (1 + vib * Math.sin(2 * Math.PI * 5.5 * t)) * (slide ? 2 ** ((slide * Math.min(t, 0.08)) / 0.08 / 12) : 1);
    ph += f / SR;
    const v = (wave === 'square' ? osc.square(ph, duty) : osc[wave](ph)) * e;
    L[i0 + k] += v * gl;
    R[i0 + k] += v * gr;
  }
}

function kick(buf, t0, vol = 0.55) {
  const [L, R] = buf;
  const i0 = Math.floor(t0 * SR);
  let ph = 0;
  for (let k = 0; k < SR * 0.28 && i0 + k < L.length; k++) {
    const t = k / SR;
    const f = 48 + 110 * Math.exp(-t * 28);
    ph += f / SR;
    const v = Math.sin(2 * Math.PI * ph) * Math.exp(-t * 11) * vol;
    L[i0 + k] += v; R[i0 + k] += v;
  }
}

function noiseHit(buf, t0, { dur = 0.12, decay = 30, vol = 0.2, hp = 0.0, tone = 0, toneF = 190, pan = 0 } = {}) {
  const [L, R] = buf;
  const i0 = Math.floor(t0 * SR);
  let prev = 0, ph = 0;
  for (let k = 0; k < SR * dur && i0 + k < L.length; k++) {
    const t = k / SR;
    const n = rnd();
    const x = n - hp * prev; // 간단한 고역 강조
    prev = n;
    ph += toneF / SR;
    const v = (x * (1 - tone) + Math.sin(2 * Math.PI * ph) * tone) * Math.exp(-t * decay) * vol;
    L[i0 + k] += v * (1 - Math.max(0, pan));
    R[i0 + k] += v * (1 + Math.min(0, pan));
  }
}

const CHORDS = [
  { root: 48, tones: [60, 64, 67] }, // C
  { root: 43, tones: [59, 62, 67] }, // G
  { root: 45, tones: [57, 60, 64] }, // Am
  { root: 41, tones: [57, 60, 65] }, // F
];

/** BPM 120 기준 bar 하나(2초)를 깐다. energy 0..1 */
function bar(buf, t, chord, { energy = 1, arp = true, hats = true, fillEnd = false } = {}) {
  const b = 0.5, s16 = 0.125;
  // 베이스: 8분음 통통 튀는 옥타브
  const bassPat = [0, 0, 12, 0, 0, 12, 7, 12];
  bassPat.forEach((iv, i) => note(buf, t + i * 0.25, 0.18, midi(chord.root - 12 + iv), { wave: 'tri', vol: 0.32, d: 0.1, s: 0.6, r: 0.03 }));
  // 드럼
  [0, 1.25, 1.0 * 2 - 0.25].forEach((o, i) => i < 2 || energy > 0.6 ? kick(buf, t + (i === 2 ? 0.75 : o), 0.5 * (0.6 + 0.4 * energy)) : 0);
  kick(buf, t + 1.0, 0.5 * (0.6 + 0.4 * energy));
  [0.5, 1.5].forEach((o) => {
    noiseHit(buf, t + o, { dur: 0.18, decay: 22, vol: 0.16 * (0.5 + 0.5 * energy), hp: 0.3, tone: 0.35, toneF: 200 });
    if (energy > 0.6) noiseHit(buf, t + o + 0.012, { dur: 0.1, decay: 35, vol: 0.08, hp: 0.9, pan: 0.2 }); // 박수 겹
  });
  if (hats) for (let i = 0; i < 8; i++) noiseHit(buf, t + i * 0.25 + (i % 2 ? 0.0 : 0), { dur: 0.05, decay: 90, vol: (i % 2 ? 0.07 : 0.045) * (0.4 + 0.6 * energy), hp: 0.97, pan: -0.3 });
  // 코드 패드 (얇은 펄스, 반박자 스탭)
  [0.25, 0.75, 1.25, 1.75].forEach((o) => chord.tones.forEach((n, j) => note(buf, t + o, 0.12, midi(n), { wave: 'square', duty: 0.25, vol: 0.022 * (0.5 + 0.5 * energy), d: 0.08, s: 0.3, r: 0.04, pan: (j - 1) * 0.5 })));
  // 아르페지오
  if (arp) {
    const seq = [...chord.tones.map((n) => n + 12), chord.tones[1] + 24, ...chord.tones.map((n) => n + 12).reverse(), chord.tones[0] + 24];
    for (let i = 0; i < 16; i++) note(buf, t + i * s16, 0.07, midi(seq[i % seq.length]), { wave: 'square', duty: 0.125, vol: 0.032 * energy, d: 0.05, s: 0.25, r: 0.03, pan: i % 2 ? 0.35 : -0.35 });
  }
  if (fillEnd) for (let i = 0; i < 4; i++) noiseHit(buf, t + 1.5 + i * s16, { dur: 0.1, decay: 25, vol: 0.13, hp: 0.4, tone: 0.4, toneF: 160 + i * 40 });
}

/** 귀에 남는 짧은 훅 (팝콘 튀는 느낌의 위로 뛰는 멜로디) */
function hook(buf, t, vol = 0.07) {
  const mel = [[72, 0], [76, 0.25], [79, 0.5], [84, 0.75], [83, 1.0], [79, 1.25], [81, 1.5], [79, 1.75]];
  mel.forEach(([n, o]) => note(buf, t + o, 0.18, midi(n), { wave: 'square', duty: 0.5, vol, d: 0.1, s: 0.5, r: 0.05, vib: 0.004 }));
}

function popSfx(buf, t, vol = 0.35, pitch = 1) {
  // 팝콘 '퐁': 빠르게 내려가는 사인 + 짧은 노이즈
  const [L, R] = buf;
  const i0 = Math.floor(t * SR);
  let ph = 0;
  for (let k = 0; k < SR * 0.12 && i0 + k < L.length; k++) {
    const tt = k / SR;
    ph += (900 * pitch * Math.exp(-tt * 30) + 220 * pitch) / SR;
    const v = Math.sin(2 * Math.PI * ph) * Math.exp(-tt * 38) * vol;
    L[i0 + k] += v; R[i0 + k] += v;
  }
  noiseHit(buf, t, { dur: 0.03, decay: 120, vol: vol * 0.5, hp: 0.8 });
}

function fadeOut(buf, from, to) {
  for (const ch of buf) for (let i = Math.floor(from * SR); i < ch.length; i++) ch[i] *= Math.max(0, 1 - (i / SR - from) / (to - from));
}

function makeAd() {
  const LEN = 30;
  const buf = mkBuf(LEN);
  // 0~1.5초: 팝콘 튀는 인트로 (드럼 없이 퐁퐁)
  [0.1, 0.32, 0.5, 0.64, 0.76, 0.86, 0.94, 1.0, 1.05, 1.1].forEach((t, i) => popSfx(buf, t, 0.22 + i * 0.012, 0.8 + (i % 4) * 0.15));
  noiseHit(buf, 1.18, { dur: 0.3, decay: 8, vol: 0.12, hp: 0.95 }); // 짧은 라이저
  // 1.5초부터 본곡 (BPM120, bar=2초). 27.5초에 마무리 화음 = 로고가 꽝 박히는 순간
  let t = 1.5;
  for (let i = 0; t < 27.5; i++, t += 2) {
    const chord = CHORDS[i % 4];
    bar(buf, t, chord, { energy: i < 1 ? 0.75 : 1, fillEnd: i % 4 === 3 });
    if (i === 0) hook(buf, t, 0.05);
  }
  // 마무리: C 화음 히트 + 훅 + 링
  const end = 27.5;
  kick(buf, end, 0.6);
  noiseHit(buf, end, { dur: 1.2, decay: 3.5, vol: 0.12, hp: 0.9 }); // 심벌
  [48, 60, 64, 67, 72].forEach((n, j) => note(buf, end, 2.2, midi(n), { wave: j === 0 ? 'tri' : 'square', duty: 0.25, vol: j === 0 ? 0.3 : 0.04, d: 0.4, s: 0.5, r: 1.6, pan: (j - 2) * 0.3, vib: 0.003 }));
  hook(buf, end + 0.02, 0.05);
  popSfx(buf, end + 1.3, 0.3, 1.2);
  fadeOut(buf, 29.0, 30);
  writeWav(path.join(OUT, 'bgm-ad.wav'), buf);
}

function makeDemo(len) {
  const buf = mkBuf(len);
  let t = 0;
  for (let i = 0; t < len; i++, t += 2) {
    const chord = CHORDS[i % 4];
    // 8마디마다 아르페지오를 넣고 빼서 지루하지 않게, 드럼은 가볍게
    const section = Math.floor(i / 8) % 2;
    bar(buf, t, chord, { energy: 0.45, arp: section === 1, hats: true, fillEnd: i % 8 === 7 });
  }
  fadeOut(buf, len - 3, len);
  writeWav(path.join(OUT, 'bgm-demo.wav'), buf);
}

function makeSfx() {
  let b = mkBuf(0.2); popSfx(b, 0.005, 0.5); writeWav(path.join(OUT, 'sfx-pop.wav'), b);
  b = mkBuf(0.6);
  const [L, R] = b; let lp = 0;
  for (let k = 0; k < L.length; k++) { // 휙: 대역이 올라갔다 내려가는 노이즈
    const t = k / SR, e = Math.sin(Math.PI * t / 0.6) ** 2, a = 0.05 + 0.4 * e;
    lp += a * (rnd() - lp); L[k] = R[k] = lp * e * 0.6;
  }
  writeWav(path.join(OUT, 'sfx-whoosh.wav'), b);
  b = mkBuf(1.0);
  note(b, 0.0, 0.12, midi(88), { wave: 'square', duty: 0.25, vol: 0.12, d: 0.1, s: 0.4, r: 0.5 });
  note(b, 0.1, 0.25, midi(93), { wave: 'square', duty: 0.25, vol: 0.12, d: 0.1, s: 0.4, r: 0.6 });
  writeWav(path.join(OUT, 'sfx-ding.wav'), b);
  b = mkBuf(0.15);
  note(b, 0.0, 0.03, midi(96), { wave: 'square', duty: 0.5, vol: 0.06, d: 0.02, s: 0.2, r: 0.03 });
  writeWav(path.join(OUT, 'sfx-tick.wav'), b);
}

/** 부드러운 사인 플럭 (2배음 섞음, 지수 감쇠) */
function pluck(buf, t0, freq, { vol = 0.08, decay = 3.2, len = 1.8, pan = 0 } = {}) {
  const [L, R] = buf;
  const i0 = Math.floor(t0 * SR);
  for (let k = 0; k < len * SR && i0 + k < L.length; k++) {
    const t = k / SR;
    const e = Math.min(1, t / 0.004) * Math.exp(-t * decay);
    const v = (Math.sin(2 * Math.PI * freq * t) + 0.25 * Math.sin(4 * Math.PI * freq * t) + 0.08 * Math.sin(6 * Math.PI * freq * t)) * e * vol;
    L[i0 + k] += v * (1 - Math.max(0, pan));
    R[i0 + k] += v * (1 + Math.min(0, pan));
  }
}

/** 느리게 차오르는 패드: 살짝 어긋난 사인 두 개, 긴 어택·릴리스 */
function pad(buf, t0, dur, freqs, { vol = 0.035, a = 0.9, r = 1.4 } = {}) {
  const [L, R] = buf;
  const i0 = Math.floor(t0 * SR);
  const len = (dur + r) * SR;
  for (let k = 0; k < len && i0 + k < L.length; k++) {
    const t = k / SR;
    const e = (t < a ? t / a : 1) * (t > dur ? Math.max(0, 1 - (t - dur) / r) : 1);
    let l = 0, rr = 0;
    freqs.forEach((f, j) => {
      l += Math.sin(2 * Math.PI * f * 0.998 * t + j);
      rr += Math.sin(2 * Math.PI * f * 1.002 * t + j * 2);
    });
    L[i0 + k] += l * e * vol;
    R[i0 + k] += rr * e * vol;
  }
}

function softKick(buf, t0, vol = 0.32) {
  const [L, R] = buf;
  const i0 = Math.floor(t0 * SR);
  let ph = 0;
  for (let k = 0; k < SR * 0.4 && i0 + k < L.length; k++) {
    const t = k / SR;
    ph += (42 + 60 * Math.exp(-t * 35)) / SR;
    const v = Math.sin(2 * Math.PI * ph) * Math.exp(-t * 7) * vol;
    L[i0 + k] += v; R[i0 + k] += v;
  }
}

// 미니멀 테크 광고용: 패드 + 드문드문한 플럭 + 심장박동 같은 킥, 28초에 로고 히트
function makeSmart() {
  const LEN = 30;
  const buf = mkBuf(LEN);
  const BAR = 2.5; // 96 BPM
  const prog = [
    [53, 57, 60, 64], // Fmaj7
    [55, 59, 62, 67], // G
    [52, 55, 59, 62], // Em7
    [57, 60, 64, 67], // Am7
  ];
  for (let i = 0; i * BAR < 27.5; i++) {
    const t = 0.3 + i * BAR;
    const ch = prog[i % 4];
    pad(buf, t, BAR, ch.map((n) => midi(n)), { vol: 0.022 });
    pad(buf, t, BAR, [midi(ch[0] - 12)], { vol: 0.05 });
    if (t >= 3.4) {
      // 8분음 플럭 아르페지오 (드문드문)
      const seq = [0, 2, 1, 3, 2, 1, 3, 2];
      seq.forEach((s, j) => { if (j % 2 === 0 || i > 3) pluck(buf, t + j * (BAR / 8), midi(ch[s] + 12), { vol: 0.05, pan: j % 2 ? 0.4 : -0.4 }); });
      [0, 1, 2, 3].forEach((b) => softKick(buf, t + b * (BAR / 4), b % 2 ? 0.16 : 0.26));
    }
  }
  // 첫 3.5초: 단어가 하나씩 뜰 때 맑은 틱
  [0.2, 0.8, 1.4, 2.0].forEach((t, i) => pluck(buf, t, midi(76 + [0, 3, 7, 12][i]), { vol: 0.07, decay: 5 }));
  // 로고 직전 스웰, 28초 히트
  const hit = 28.0;
  for (const ch of buf) for (let i = Math.floor((hit - 2.2) * SR); i < hit * SR; i++) ch[i] += (rnd() * 0.035) * ((i / SR - (hit - 2.2)) / 2.2) ** 2;
  softKick(buf, hit, 0.5);
  pad(buf, hit, 1.2, [midi(41), midi(53), midi(60), midi(64), midi(69)], { vol: 0.04, a: 0.02, r: 1.6 });
  [72, 76, 79, 84].forEach((n, i) => pluck(buf, hit + i * 0.07, midi(n), { vol: 0.06, decay: 1.6, len: 2 }));
  fadeOut(buf, 29.2, 30);
  writeWav(path.join(OUT, 'bgm-smart.wav'), buf);
}

const [mode, arg] = process.argv.slice(2);
if (mode === 'smart') makeSmart();
else if (mode === 'ad') makeAd();
else if (mode === 'demo') makeDemo(Number(arg ?? 170));
else if (mode === 'sfx') makeSfx();
else { makeAd(); makeSfx(); }
