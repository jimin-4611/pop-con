import React from 'react';
import { AbsoluteFill, Audio, Img, Sequence, interpolate, staticFile, useCurrentFrame, Easing } from 'remotion';
import { C, FONT_BODY, FONT_CUTE, FONT_HEAD } from '../theme';
import { Bucket, Burst, Chip, Cursor, Halftone, Iris, Kinetic, Phone, Popcorn, Qr, Sticker, Sunburst, rand, usePop, useShake } from '../ui';

// 내레이션 줄별 시작 프레임과 길이 (edge-tts로 만든 mp3 실제 길이 기준, 30fps)
export const AD_LINES = [
  { id: 'l1', from: 45, dur: 127 },
  { id: 'l2', from: 172, dur: 115 },
  { id: 'l3', from: 290, dur: 99 },
  { id: 'l4', from: 392, dur: 122 },
  { id: 'l5', from: 518, dur: 107 },
  { id: 'l6', from: 628, dur: 104 },
  { id: 'l7', from: 756, dur: 111 }, // '팝콘!'이 2.3초 지점이라 로고가 박히는 SLAM에 맞춘다
];
const SLAM = 825;
const END_FROM = 735; // 27.5초: BGM 마무리 화음 = 로고가 박히는 순간
export const AD_FRAMES = 900;

const P = (id: string) => staticFile(`posters/${id}`);
const POSTERS = ['p1131.webp', 'p18131.webp', 'p18757.webp', 'p17383.webp', 'p12661.webp', 'p17510.webp', 'p1043.webp', 'p17767.webp', 'p483.png', 'p21224.webp', 'p18345.webp', 'p17700.webp'];

const narrating = (f: number) => AD_LINES.some((l) => f >= l.from && f < l.from + l.dur);

const Sfx: React.FC<{ at: number; src: string; volume?: number }> = ({ at, src, volume = 0.6 }) => (
  <Sequence from={at} durationInFrames={45} layout="none"><Audio src={staticFile(`audio/${src}`)} volume={volume} /></Sequence>
);

/* ───────── S0 인트로: 팝콘이 튀고 '팡!' ───────── */
const POP_FRAMES = [3, 10, 15, 19, 23, 26, 28, 30, 32, 33];
const Intro: React.FC = () => {
  const frame = useCurrentFrame();
  return (
    <AbsoluteFill style={{ background: C.red, overflow: 'hidden', transform: useShake(35, 10, 18) }}>
      <Sunburst color={C.yellow} opacity={0.32} speed={0.6} />
      {POP_FRAMES.map((f, i) => {
        const t = frame - f;
        if (t < 0) return null;
        const tx = 960 + (rand(i) - 0.5) * 1500;
        const ty = 260 + rand(i + 9) * 520;
        const k = Math.min(1, t / 9);
        const e = Easing.out(Easing.back(2))(k);
        const x = 960 + (tx - 960) * e;
        const y = 1180 + (ty - 1180) * e - Math.sin(k * Math.PI) * 120;
        return <div key={i} style={{ position: 'absolute', left: x, top: y, transform: `translate(-50%,-50%) rotate(${t * 9 * (i % 2 ? 1 : -1)}deg) scale(${0.6 + rand(i + 3) * 0.9})` }}><Popcorn size={170} face={i % 3 === 0} /></div>;
      })}
      <Burst x={960} y={520} size={680} color={C.yellow} text="팡!" delay={34} textSize={230} />
    </AbsoluteFill>
  );
};

/* ───────── S1 공연은 여기, 전시는 저기, 팝업은 또 어디? ───────── */
const AppCard: React.FC<{ x: number; y: number; rot: number; delay: number; head: string; title: string; poster: string; label: string; labelBg: string }> = ({ x, y, rot, delay, head, title, poster, label, labelBg }) => (
  <>
    <Sticker x={x} y={y} w={380} h={470} rot={rot} delay={delay} wobble={1.2}>
      <div style={{ height: 58, background: head, borderBottom: `6px solid ${C.ink}`, display: 'flex', alignItems: 'center', gap: 10, padding: '0 18px' }}>
        {[C.red, C.yellow, C.mint].map((c) => <span key={c} style={{ width: 18, height: 18, borderRadius: 9, background: c, border: `3px solid ${C.ink}` }} />)}
        <span style={{ fontFamily: FONT_CUTE, fontSize: 26, marginLeft: 8, color: C.ink }}>{title}</span>
      </div>
      <Img src={P(poster)} style={{ width: '100%', height: 300, objectFit: 'cover', borderBottom: `5px solid ${C.ink}` }} />
      <div style={{ padding: 18, display: 'grid', gap: 12 }}>
        <div style={{ height: 16, width: '80%', background: C.gray, borderRadius: 8 }} />
        <div style={{ height: 16, width: '55%', background: C.gray, borderRadius: 8 }} />
      </div>
    </Sticker>
    <Sticker x={x + 10} y={y + 280} rot={-rot * 1.4} delay={delay + 6} bg={labelBg} radius={20} border={6} shadow={9} style={{ padding: '10px 26px' }}>
      <span style={{ fontFamily: FONT_HEAD, fontSize: 64, color: C.ink, whiteSpace: 'nowrap' }}>{label}</span>
    </Sticker>
  </>
);

const Scattered: React.FC = () => {
  const frame = useCurrentFrame();
  return (
    <AbsoluteFill style={{ overflow: 'hidden' }}>
      <Halftone bg={C.cream} />
      {/* 시간이 갈수록 탭·알림이 쌓이며 정신없어진다 */}
      {Array.from({ length: 14 }, (_, i) => {
        const d = 70 + i * 3;
        return (
          <Sticker key={i} x={140 + rand(i + 40) * 1640} y={120 + rand(i + 70) * 840} rot={(rand(i) - 0.5) * 30} delay={d} bg={[C.butter, C.pink, '#CDEFFF', '#D8F8E8'][i % 4]} radius={14} border={4} shadow={6} style={{ padding: '6px 16px' }}>
            <span style={{ fontFamily: FONT_CUTE, fontSize: 26, whiteSpace: 'nowrap' }}>{['새 탭', '예매처 B', '오픈 알림?', '#팝업스토어', '지도 검색', '단톡방 공유', '앱 설치', '로그인 필요'][i % 8]}</span>
          </Sticker>
        );
      })}
      <AppCard x={400} y={420} rot={-7} delay={4} head={C.sky} title="공연 예매 앱" poster="p1131.webp" label="공연은 여기" labelBg={C.yellow} />
      <AppCard x={960} y={360} rot={4} delay={40} head={C.mint} title="전시 사이트" poster="p18131.webp" label="전시는 저기" labelBg={C.sky} />
      <AppCard x={1520} y={430} rot={-4} delay={76} head={C.pink} title="팝업 SNS 계정" poster="p18757.webp" label="팝업은 또 어디?" labelBg={C.pink} />
      {[0, 1, 2].map((i) => {
        const d = 96 + i * 5;
        const p = frame >= d ? Math.min(1, (frame - d) / 6) : 0;
        return p > 0 ? (
          <div key={i} style={{ position: 'absolute', left: [210, 1180, 1760][i], top: [130, 110, 160][i], fontFamily: FONT_HEAD, fontSize: 170, color: C.red, WebkitTextStroke: `8px ${C.ink}`, paintOrder: 'stroke fill', transform: `scale(${p}) rotate(${Math.sin((frame + i * 20) / 5) * 12}deg)` }}>?</div>
        ) : null;
      })}
    </AbsoluteFill>
  );
};

/* ───────── S2 흩어진 문화생활, 이제 팝콘 하나로 ───────── */
const CATS = [
  { t: '공연', c: C.yellow }, { t: '영화', c: C.sky }, { t: '전시', c: C.mint },
  { t: '팝업', c: C.pink }, { t: '콜라보카페', c: C.orange }, { t: '축제', c: C.purple },
];
const Gather: React.FC = () => {
  const frame = useCurrentFrame();
  const bucketIn = usePop(0, { damping: 9 });
  const squash = frame > 34 && frame < 46 ? Math.sin(((frame - 34) / 12) * Math.PI) : 0;
  return (
    <AbsoluteFill style={{ overflow: 'hidden', background: C.yellow }}>
      <Sunburst color="#FFFFFF" opacity={0.28} speed={0.4} cy={700} />
      {/* 흩어진 포스터들이 통 안으로 빨려 들어간다 */}
      {POSTERS.slice(0, 8).map((p, i) => {
        const sx = rand(i + 5) > 0.5 ? 1500 + rand(i) * 500 : -100 + rand(i) * 450;
        const sy = 100 + rand(i + 21) * 700;
        const k = interpolate(frame, [4 + i * 2, 30 + i * 2], [0, 1], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: Easing.in(Easing.cubic) });
        if (k >= 1) return null;
        return (
          <div key={p} style={{ position: 'absolute', left: sx + (960 - sx) * k, top: sy + (700 - sy) * k, transform: `translate(-50%,-50%) rotate(${(rand(i) - 0.5) * 40 + k * 260}deg) scale(${1 - k * 0.85})`, border: `5px solid ${C.ink}`, borderRadius: 14, overflow: 'hidden', boxShadow: `8px 8px 0 ${C.ink}` }}>
            <Img src={P(p)} style={{ width: 170, height: 230, objectFit: 'cover', display: 'block' }} />
          </div>
        );
      })}
      {/* 통에서 카테고리 스티커가 튀어나온다 */}
      {CATS.map((c, i) => {
        const d = 48 + i * 7;
        const ang = Math.PI * (1.0 + (i / (CATS.length - 1)) * 1.0);
        const p = usePop(d, { damping: 10 });
        if (frame < d) return null;
        const x = 960 + Math.cos(ang) * 680 * p;
        const y = 830 + Math.sin(ang) * 400 * p;
        return (
          <div key={c.t} style={{ position: 'absolute', left: x, top: y, transform: `translate(-50%,-50%) scale(${0.4 + 0.6 * p}) rotate(${(i % 2 ? 6 : -6) + Math.sin((frame + i * 9) / 8) * 3}deg)` }}>
            <Chip bg={c.c} size={60} style={{ boxShadow: `8px 8px 0 ${C.ink}`, fontFamily: FONT_HEAD }}>{c.t}</Chip>
          </div>
        );
      })}
      <div style={{ position: 'absolute', left: 960, top: 1010, transform: `translate(-50%,-100%) scale(${bucketIn})` }}>
        <Bucket size={330} squash={squash} />
      </div>
      <Kinetic text="흩어진 문화생활," at={2} y={70} size={92} color={C.ink} shadow="#fff" />
      <Kinetic text="이제 팝콘 하나로!" at={40} y={190} size={124} color="#fff" stroke={C.ink} highlight={['팝콘']} hiColor={C.red} />
    </AbsoluteFill>
  );
};

/* ───────── S3 내 시간에 맞는 행사만 골라서 추천 ───────── */
const Recommend: React.FC = () => {
  const frame = useCurrentFrame();
  const okDays = [{ d: 5, at: 18 }, { d: 6, at: 24 }, { d: 12, at: 30 }, { d: 19, at: 36 }];
  const recs = [
    { p: 'p17383.webp', t: 'Special GIG', why: '12/5(토) 19:00 회차', c: C.yellow },
    { p: 'p17510.webp', t: '콜라보 카페', why: '성수 · 2km 코스 추천', c: C.mint },
    { p: 'p12661.webp', t: '겨울 축제', why: '찜한 장르와 비슷해요', c: C.pink },
  ];
  return (
    <AbsoluteFill style={{ overflow: 'hidden' }}>
      <Halftone bg="#EAF7FF" color="rgba(58,134,255,.12)" />
      <Kinetic text="내 시간에 맞는 행사만" at={2} y={60} size={92} />
      <Kinetic text="쏙쏙 골라 추천!" at={34} y={170} size={92} color={C.blue} stroke={C.ink} shadow={C.ink} />
      <Sticker x={560} y={660} w={760} h={560} rot={-2} delay={6}>
        <div style={{ height: 76, background: C.blue, borderBottom: `6px solid ${C.ink}`, display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: FONT_HEAD, fontSize: 42, color: '#fff' }}>2026년 12월 · 내가 되는 날</div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(7, 1fr)', gap: 8, padding: 18, fontFamily: FONT_CUTE }}>
          {['일', '월', '화', '수', '목', '금', '토'].map((d, i) => <div key={d} style={{ textAlign: 'center', fontSize: 26, color: i === 0 ? C.red : i === 6 ? C.blue : C.ink }}>{d}</div>)}
          {Array.from({ length: 35 }, (_, i) => {
            const day = i - 1;
            const ok = okDays.find((o) => o.d === day);
            const on = ok && frame >= ok.at;
            const p = ok ? Math.min(1, Math.max(0, (frame - ok.at) / 6)) : 0;
            return (
              <div key={i} style={{ height: 70, borderRadius: 14, border: `3px solid ${on ? C.ink : '#E7E5E4'}`, background: on ? C.yellow : '#fff', display: 'flex', alignItems: 'flex-start', justifyContent: 'flex-start', padding: '4px 10px', fontSize: 26, position: 'relative', color: day < 1 || day > 31 ? '#ccc' : C.ink }}>
                {day >= 1 && day <= 31 ? day : ''}
                {on && <span style={{ position: 'absolute', right: 6, bottom: 0, fontSize: 26, transform: `scale(${p}) rotate(-12deg)`, color: C.red, fontFamily: FONT_HEAD }}>OK</span>}
              </div>
            );
          })}
        </div>
      </Sticker>
      {recs.map((r, i) => {
        const d = 40 + i * 12;
        const p = usePop(d, { damping: 12 });
        if (frame < d) return null;
        return (
          <div key={r.t} style={{ position: 'absolute', left: 1080 + (1 - p) * 700, top: 330 + i * 230, width: 700, height: 200, background: C.paper, border: `6px solid ${C.ink}`, borderRadius: 24, boxShadow: `10px 10px 0 ${C.ink}`, display: 'flex', overflow: 'hidden', transform: `rotate(${(i - 1) * 1.5}deg)` }}>
            <Img src={P(r.p)} style={{ width: 150, height: '100%', objectFit: 'cover', borderRight: `5px solid ${C.ink}` }} />
            <div style={{ padding: '22px 26px', display: 'flex', flexDirection: 'column', gap: 16 }}>
              <span style={{ fontFamily: FONT_HEAD, fontSize: 44 }}>{r.t}</span>
              <Chip bg={r.c} size={30}>추천 이유 · {r.why}</Chip>
            </div>
          </div>
        );
      })}
    </AbsoluteFill>
  );
};

/* ───────── S4 공정한 대기실, 좌석은 실시간으로 ───────── */
const ROWS = 7, COLS = 14;
const seatColor = (r: number) => (r < 2 ? C.purple : r < 4 ? C.sky : C.mint);
const Booking: React.FC = () => {
  const frame = useCurrentFrame();
  const ahead = Math.max(0, Math.round(interpolate(frame, [6, 48], [1203, 0], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: Easing.inOut(Easing.cubic) })));
  const toSeats = interpolate(frame, [56, 70], [0, 1], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: Easing.inOut(Easing.cubic) });
  const mine = [[3, 6, 86], [3, 7, 94]];
  const others = [
    { path: [[1500, 900], [1100, 450], [743, 563]], color: C.rose, label: '관객 A', seat: [1, 3] },
    { path: [[300, 950], [800, 900], [1239, 811]], color: C.purple, label: '관객 B', seat: [5, 11] },
  ];
  return (
    <AbsoluteFill style={{ overflow: 'hidden' }}>
      <Halftone bg="#DDF3FF" color="rgba(28,25,23,.07)" />
      <Kinetic text="공정한 대기실," at={3} y={48} size={92} />
      <Kinetic text="좌석은 실시간으로!" at={58} y={156} size={92} color={C.red} stroke={C.ink} />
      {/* 대기실 티켓 */}
      {toSeats < 1 && <div style={{ position: 'absolute', left: 960 - toSeats * 1500, top: 620, transform: 'translate(-50%,-50%)', opacity: 1 - toSeats * 0.3 }}>
        <Sticker x={0} y={0} w={980} h={420} delay={2} bg={C.paper} style={{ display: 'flex' }}>
          <div style={{ flex: 1, padding: '40px 50px', display: 'flex', flexDirection: 'column', gap: 18 }}>
            <Chip bg={C.yellow} size={30}>예매 오픈 대기실</Chip>
            <div style={{ fontFamily: FONT_HEAD, fontSize: 64 }}>내 앞 대기 <span style={{ color: C.red, fontVariantNumeric: 'tabular-nums' }}>{ahead.toLocaleString()}</span>명</div>
            <div style={{ height: 46, borderRadius: 23, border: `5px solid ${C.ink}`, overflow: 'hidden', background: '#fff' }}>
              <div style={{ height: '100%', width: `${(1 - ahead / 1203) * 100}%`, background: `repeating-linear-gradient(-45deg, ${C.yellow} 0 18px, ${C.orange} 18px 36px)`, backgroundPosition: `${frame * 2}px 0` }} />
            </div>
            <div style={{ fontFamily: FONT_CUTE, fontSize: 30, color: '#57534E' }}>접속 순서대로 공정하게 입장해요</div>
          </div>
          <div style={{ width: 230, borderLeft: `6px dashed ${C.ink}`, background: C.butter, display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
            <Popcorn size={150} face style={{ transform: `translateY(${Math.sin(frame / 4) * 8}px)` }} />
          </div>
        </Sticker>
        {ahead === 0 && <Burst x={420} y={-160} size={300} color={C.mint} text="입장!" delay={48} textSize={80} rot={10} />}
      </div>}
      {/* 좌석 배치도 */}
      {toSeats > 0 && (
        <div style={{ position: 'absolute', left: 960 + (1 - toSeats) * 1500, top: 650, transform: 'translate(-50%,-50%)' }}>
          <div style={{ width: 1080, height: 600, background: C.paper, border: `6px solid ${C.ink}`, borderRadius: 30, boxShadow: `12px 12px 0 ${C.ink}`, position: 'relative' }}>
            <div style={{ margin: '26px auto 0', width: 620, height: 54, background: C.ink, color: C.yellow, borderRadius: '0 0 60px 60px', display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: FONT_HEAD, fontSize: 30, letterSpacing: 8 }}>STAGE</div>
            <div style={{ position: 'absolute', left: 106, top: 120, display: 'grid', gridTemplateColumns: `repeat(${COLS}, 50px)`, gap: 12 }}>
              {Array.from({ length: ROWS * COLS }, (_, i) => {
                const r = Math.floor(i / COLS), c = i % COLS;
                const pre = rand(i + 300) < 0.18;
                const live = rand(i + 600) < 0.12 ? 74 + Math.floor(rand(i + 900) * 50) : Infinity;
                const other = others.find((o) => o.seat[0] === r && o.seat[1] === c);
                const takenAt = pre ? -1 : other ? 100 : live;
                const sel = mine.find(([mr, mc]) => mr === r && mc === c);
                const isMine = sel && frame >= sel[2];
                const taken = !isMine && frame >= takenAt;
                const pulse = isMine ? 1 + Math.sin((frame - sel![2]) / 3) * 0.08 : taken && frame - takenAt < 6 ? 1.25 - (frame - takenAt) / 24 : 1;
                return (
                  <div key={i} style={{ width: 50, height: 50, borderRadius: 14, border: `4px solid ${C.ink}`, background: isMine ? C.yellow : taken ? '#A8A29E' : seatColor(r), transform: `scale(${pulse})`, display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: FONT_HEAD, fontSize: 28, color: C.ink, boxShadow: isMine ? `0 0 0 6px ${C.red}` : 'none' }}>
                    {isMine ? '✓' : taken ? '·' : ''}
                  </div>
                );
              })}
            </div>
          </div>
          {frame >= 98 && (
            <div style={{ position: 'absolute', right: -40, top: -50, transform: `rotate(6deg) scale(${Math.min(1, (frame - 98) / 6)})` }}>
              <Chip bg={C.red} color="#fff" size={44} style={{ fontFamily: FONT_HEAD, boxShadow: `8px 8px 0 ${C.ink}` }}>선점 0{Math.floor((299 - Math.floor((frame - 98) / 30)) / 60)}:{String((299 - Math.floor((frame - 98) / 30)) % 60).padStart(2, '0')}</Chip>
            </div>
          )}
        </div>
      )}
      {toSeats >= 1 && others.map((o) => {
        const k = interpolate(frame, [70, 100], [0, 1], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: Easing.inOut(Easing.quad) });
        const seg = k < 0.5 ? 0 : 1, kk = k < 0.5 ? k * 2 : (k - 0.5) * 2;
        const a = o.path[seg], b = o.path[seg + 1];
        return <Cursor key={o.label} x={a[0] + (b[0] - a[0]) * kk} y={a[1] + (b[1] - a[1]) * kk} color={o.color} label={o.label} />;
      })}
      {toSeats >= 1 && (() => {
        const o = { extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: Easing.inOut(Easing.cubic) } as const;
        return <Cursor x={interpolate(frame, [70, 86, 94], [1500, 929, 991], o)} y={interpolate(frame, [70, 86, 94], [1000, 687, 687], o)} color={C.ink} label="나" scale={1.2} />;
      })()}
    </AbsoluteFill>
  );
};

/* ───────── S5 놓친 표는 취소표 대기열이 먼저 찾아드려요 ───────── */
const Waitlist: React.FC = () => {
  const frame = useCurrentFrame();
  const stamp = usePop(8, { damping: 8, stiffness: 260 });
  const drop = usePop(50, { damping: 12 });
  const queueShift = interpolate(frame, [30, 46], [0, 1], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: Easing.inOut(Easing.cubic) });
  return (
    <AbsoluteFill style={{ overflow: 'hidden' }}>
      <Halftone bg="#FFE3EC" color="rgba(244,63,94,.12)" />
      <Kinetic text="놓친 표도" at={2} y={60} size={92} />
      <Kinetic text="취소표가 먼저 찾아와요" at={24} y={168} size={92} color={C.rose} stroke={C.ink} />
      <Sticker x={430} y={640} w={360} h={500} rot={-5} delay={0}>
        <Img src={P('p1043.webp')} style={{ width: '100%', height: '100%', objectFit: 'cover', filter: `grayscale(${stamp})` }} />
      </Sticker>
      <div style={{ position: 'absolute', left: 430, top: 640, transform: `translate(-50%,-50%) rotate(-18deg) scale(${frame >= 8 ? 2.2 - stamp * 1.2 : 0})`, opacity: frame >= 8 ? 1 : 0, border: `10px solid ${C.red}`, color: C.red, fontFamily: FONT_HEAD, fontSize: 120, padding: '0 34px', borderRadius: 20, background: 'rgba(255,255,255,.85)' }}>매진</div>
      {/* 대기열: 앞사람이 빠지고 내가 1번이 된다 */}
      <div style={{ position: 'absolute', left: 760, top: 880, display: 'flex', gap: 24, alignItems: 'flex-end' }}>
        {[0, 1, 2, 3, 4].map((i) => {
          const me = i === 1;
          const x = (i - queueShift) * 0;
          const leaving = i === 0;
          return (
            <div key={i} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 10, transform: `translateX(${leaving ? -queueShift * 260 : -queueShift * 0}px) translateY(${Math.abs(Math.sin((frame + i * 6) / 4)) * -10}px)`, opacity: leaving ? 1 - queueShift : 1, marginLeft: i === 1 ? -queueShift * 154 : 0 }}>
              <Chip bg={me ? C.yellow : '#fff'} size={28}>{me ? `대기 ${queueShift > 0.5 ? 1 : 2}번 · 나` : `대기 ${i + 1 - (queueShift > 0.5 && i > 0 ? 1 : 0)}번`}</Chip>
              <Popcorn size={me ? 150 : 118} face color={me ? C.butter : '#FFFBEB'} />
              <span style={{ display: 'none' }}>{x}</span>
            </div>
          );
        })}
      </div>
      {/* 알림 */}
      {frame >= 50 && (
        <div style={{ position: 'absolute', left: 1330, top: 500 - (1 - drop) * 700, transform: `translate(-50%,-50%) rotate(${3 - drop * 3}deg)`, width: 780, background: C.paper, border: `6px solid ${C.ink}`, borderRadius: 32, boxShadow: `14px 14px 0 ${C.ink}`, padding: '30px 36px', display: 'flex', gap: 26, alignItems: 'center' }}>
          <div style={{ width: 120, height: 120, borderRadius: 30, background: C.yellow, border: `5px solid ${C.ink}`, display: 'flex', alignItems: 'center', justifyContent: 'center', flexShrink: 0 }}><Popcorn size={90} face /></div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
            <span style={{ fontFamily: FONT_BODY, fontWeight: 700, fontSize: 26, color: '#78716C' }}>팝콘 · 방금</span>
            <span style={{ fontFamily: FONT_HEAD, fontSize: 48 }}>취소표가 나왔어요!</span>
            <span style={{ fontFamily: FONT_BODY, fontWeight: 700, fontSize: 30, color: C.ink }}>R석 1매 배정 · 30분 안에 결제하세요</span>
          </div>
        </div>
      )}
    </AbsoluteFill>
  );
};

/* ───────── S6 캡처로는 못 들어가는 회전 QR 티켓 ───────── */
const QrTicket: React.FC = () => {
  const frame = useCurrentFrame();
  const slot = Math.floor(frame / 22);
  const flip = (frame % 22) < 5 ? Math.cos(((frame % 22) / 5) * Math.PI) : 1;
  const snap = frame >= 50;
  const snapP = usePop(54, { damping: 10 });
  const xStamp = usePop(70, { damping: 7, stiffness: 260 });
  return (
    <AbsoluteFill style={{ overflow: 'hidden' }}>
      <Halftone bg="#DFFBEA" color="rgba(28,25,23,.08)" />
      <Sunburst color="#fff" opacity={0.3} speed={0.3} cx={1250} cy={600} />
      <Kinetic text="캡처로는 못 들어가는" at={2} x={90} y={250} size={82} align="left" />
      <Kinetic text="회전 QR 티켓" at={26} x={90} y={360} size={130} align="left" color={C.mint} stroke={C.ink} />
      <Phone x={1250} y={590} w={440} h={880} delay={0}>
        <div style={{ padding: '70px 30px 0', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 16 }}>
          <span style={{ fontFamily: FONT_HEAD, fontSize: 36 }}>모바일 티켓</span>
          <div style={{ display: 'flex', gap: 14, alignItems: 'center', width: '100%' }}>
            <Img src={P('p1131.webp')} style={{ width: 84, height: 110, objectFit: 'cover', borderRadius: 10, border: `3px solid ${C.ink}` }} />
            <div style={{ fontFamily: FONT_BODY, fontWeight: 700, fontSize: 24, lineHeight: 1.35 }}>뮤지컬 공연<br /><span style={{ color: C.rose }}>R석 7열 12번</span></div>
          </div>
          <div style={{ marginTop: 10, padding: 14, borderRadius: 24, border: `5px solid ${C.ink}`, background: '#fff', transform: `scaleX(${Math.max(0.05, Math.abs(flip))})` }}>
            <Qr text={`POPCON-T${slot}-${(slot * 7919) % 100000}`} size={300} />
          </div>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12, fontFamily: FONT_CUTE, fontSize: 30 }}>
            <svg width={44} height={44} viewBox="0 0 44 44"><circle cx={22} cy={22} r={18} fill="none" stroke="#E7E5E4" strokeWidth={7} /><circle cx={22} cy={22} r={18} fill="none" stroke={C.mint} strokeWidth={7} strokeDasharray={`${(1 - (frame % 22) / 22) * 113} 113`} transform="rotate(-90 22 22)" /></svg>
            30초마다 새 코드로 바뀌어요
          </div>
        </div>
      </Phone>
      {snap && <AbsoluteFill style={{ background: '#fff', opacity: interpolate(frame, [50, 56], [0.9, 0], { extrapolateRight: 'clamp' }) }} />}
      {snap && (
        <div style={{ position: 'absolute', left: 520 + (1 - snapP) * 700, top: 760, transform: `translate(-50%,-50%) rotate(${-8 * snapP}deg) scale(${0.5 + snapP * 0.5})` }}>
          <div style={{ width: 300, height: 300, padding: 14, background: '#fff', border: `6px solid ${C.ink}`, borderRadius: 24, boxShadow: `10px 10px 0 ${C.ink}`, filter: 'grayscale(1) contrast(.9)' }}>
            <Qr text="POPCON-T2-15838" size={262} />
          </div>
          <Chip bg="#fff" size={28} style={{ position: 'absolute', left: 30, top: -30 }}>📸 캡처 이미지</Chip>
          {frame >= 70 && <div style={{ position: 'absolute', inset: -20, display: 'flex', alignItems: 'center', justifyContent: 'center', transform: `scale(${2 - xStamp})`, opacity: xStamp, fontFamily: FONT_HEAD, fontSize: 280, color: C.red, WebkitTextStroke: `10px ${C.ink}`, paintOrder: 'stroke fill' }}>✕</div>}
        </div>
      )}
    </AbsoluteFill>
  );
};

/* ───────── S7 엔드카드 ───────── */
const EndCard: React.FC = () => {
  const frame = useCurrentFrame();
  const slamLocal = SLAM - END_FROM;
  const slam = usePop(slamLocal, { damping: 8, stiffness: 240 });
  const bounce = Math.abs(Math.sin(frame / 7)) * 24;
  return (
    <AbsoluteFill style={{ overflow: 'hidden', background: C.red, transform: useShake(slamLocal, 12, 22) }}>
      <Sunburst color={C.yellow} opacity={0.38} speed={0.5} cy={500} />
      {Array.from({ length: 26 }, (_, i) => {
        const y = ((frame * (5 + rand(i) * 6) + rand(i + 50) * 1300) % 1400) - 160;
        return <div key={i} style={{ position: 'absolute', left: rand(i + 7) * 1920, top: y, transform: `rotate(${frame * 4 + i * 40}deg)`, opacity: 0.95 }}><Popcorn size={60 + rand(i + 2) * 70} /></div>;
      })}
      {frame < slamLocal + 4 && (
        <>
          <Kinetic text="흩어진 문화를" at={22} y={250} size={140} color="#fff" stroke={C.ink} />
          <Kinetic text="한 번에." at={44} y={430} size={170} color={C.yellow} stroke={C.ink} />
          <div style={{ position: 'absolute', left: 960, top: 1060, transform: `translate(-50%,-100%) translateY(${-bounce}px)` }}><Bucket size={240} /></div>
        </>
      )}
      {frame >= slamLocal && (
        <AbsoluteFill style={{ alignItems: 'center', justifyContent: 'center' }}>
          <Burst x={960} y={470} size={980} color={C.yellow} delay={slamLocal} rot={0} />
          <div style={{ position: 'absolute', left: 960, top: 450, transform: `translate(-50%,-50%) scale(${interpolate(slam, [0, 1], [3, 1])})`, opacity: interpolate(slam, [0, 0.3], [0, 1], { extrapolateRight: 'clamp' }), display: 'flex', alignItems: 'center', gap: 40 }}>
            <Bucket size={250} label="" />
            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-start' }}>
              <span style={{ fontFamily: FONT_HEAD, fontSize: 250, lineHeight: 0.95, color: '#fff', WebkitTextStroke: `16px ${C.ink}`, paintOrder: 'stroke fill', textShadow: `14px 14px 0 ${C.ink}` }}>팝콘</span>
              <Chip bg={C.pink} size={50} style={{ fontFamily: FONT_HEAD, marginTop: 10, boxShadow: `8px 8px 0 ${C.ink}` }}>POP-CON</Chip>
            </div>
          </div>
          <div style={{ position: 'absolute', top: 830, opacity: interpolate(frame, [slamLocal + 10, slamLocal + 18], [0, 1], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp' }), transform: `translateY(${interpolate(frame, [slamLocal + 10, slamLocal + 20], [40, 0], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp' })}px)`, display: 'flex', gap: 16 }}>
            {CATS.map((c) => <Chip key={c.t} bg={c.c} size={36} style={{ boxShadow: `6px 6px 0 ${C.ink}` }}>{c.t}</Chip>)}
          </div>
          <div style={{ position: 'absolute', top: 940, fontFamily: FONT_CUTE, fontSize: 40, color: '#fff', background: C.ink, padding: '8px 30px', borderRadius: 999, opacity: interpolate(frame, [slamLocal + 16, slamLocal + 24], [0, 1], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp' }) }}>찾고 · 예매하고 · 놓쳐도 다시 · POP &amp; CONNECT</div>
        </AbsoluteFill>
      )}
    </AbsoluteFill>
  );
};

const SCENES: { from: number; to: number; C: React.FC; cx?: number; cy?: number }[] = [
  { from: 0, to: 45, C: Intro },
  { from: 45, to: 172, C: Scattered },
  { from: 172, to: 290, C: Gather, cy: 85 },
  { from: 290, to: 392, C: Recommend, cx: 20 },
  { from: 392, to: 518, C: Booking, cx: 80 },
  { from: 518, to: 628, C: Waitlist },
  { from: 628, to: 735, C: QrTicket, cx: 65 },
  { from: END_FROM, to: AD_FRAMES, C: EndCard },
];

export const Ad: React.FC = () => (
  <AbsoluteFill style={{ background: C.ink }}>
    {SCENES.map((s, i) => (
      <Sequence key={i} from={s.from} durationInFrames={s.to - s.from + 16}>
        {i === 0 ? <s.C /> : <Iris cx={s.cx} cy={s.cy}><s.C /></Iris>}
      </Sequence>
    ))}
    <Audio src={staticFile('audio/bgm-ad.wav')} volume={(f) => (narrating(f) ? 0.3 : 0.6)} />
    {AD_LINES.map((l) => (
      <Sequence key={l.id} from={l.from} durationInFrames={l.dur + 10} layout="none"><Audio src={staticFile(`audio/ad/${l.id}.mp3`)} volume={1} /></Sequence>
    ))}
    {SCENES.slice(1).map((s) => <Sfx key={s.from} at={s.from - 3} src="sfx-whoosh.wav" volume={0.35} />)}
    {[0, 1, 2, 3, 4, 5].map((i) => <Sfx key={`c${i}`} at={172 + 48 + i * 7} src="sfx-pop.wav" volume={0.35} />)}
    {[18, 24, 30, 36].map((f) => <Sfx key={`ok${f}`} at={290 + f} src="sfx-tick.wav" volume={0.5} />)}
    <Sfx at={392 + 48} src="sfx-ding.wav" volume={0.4} />
    {[86, 94].map((f) => <Sfx key={`s${f}`} at={392 + f} src="sfx-pop.wav" volume={0.45} />)}
    <Sfx at={518 + 50} src="sfx-ding.wav" volume={0.55} />
    <Sfx at={628 + 50} src="sfx-pop.wav" volume={0.5} />
  </AbsoluteFill>
);
