import React from 'react';
import { AbsoluteFill, Audio, Easing, OffthreadVideo, Sequence, interpolate, staticFile, useCurrentFrame } from 'remotion';
import { FONT_BODY } from '../theme';
import { Qr } from '../ui';

export const SMART_FRAMES = 900;

const S = {
  bg: '#F5F5F7',
  white: '#FFFFFF',
  black: '#0B0B0C',
  ink: '#1D1D1F',
  gray: '#86868B',
  line: '#D2D2D7',
  accent: '#F43F5E',
  butter: '#FFD43B',
};

const OUT = Easing.bezier(0.16, 1, 0.3, 1);
const INOUT = Easing.bezier(0.65, 0, 0.35, 1);
const k = (frame: number, a: number, b: number, ease = OUT) => interpolate(frame, [a, b], [0, 1], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: ease });
const mix = (a: number, b: number, t: number) => a + (b - a) * t;

// 내레이션: 줄별 시작 프레임 (SunHi -4%, 실제 발화 구간을 재서 장면에 맞춤)
const LINES = [
  { id: 'n2', at: 105 },
  { id: 'n3', at: 225 },
  { id: 'n4', at: 345 },
  { id: 'n5', at: 480 },
  { id: 'n6', at: 610 },
  { id: 'n7', at: 760 }, // '팝콘'이 2.71초 → 841프레임, 로고가 840에 뜬다
];
const LOGO_AT = 840;

/** 마스크 안에서 단어가 아래→위로 올라오며 흐림이 걷힌다 */
const Reveal: React.FC<{ text: string; at: number; size: number; color?: string; weight?: number; align?: 'left' | 'center'; stagger?: number; style?: React.CSSProperties; out?: number }> = ({
  text, at, size, color = S.ink, weight = 800, align = 'left', stagger = 3, style, out,
}) => {
  const frame = useCurrentFrame();
  const fadeOut = out ? 1 - k(frame, out, out + 12, INOUT) : 1;
  return (
    <div style={{ fontFamily: FONT_BODY, fontWeight: weight, fontSize: size, lineHeight: 1.12, letterSpacing: '-0.045em', color, textAlign: align, opacity: fadeOut, ...style }}>
      {text.split('\n').map((line, li) => (
        <div key={li} style={{ display: 'flex', justifyContent: align === 'center' ? 'center' : 'flex-start', gap: size * 0.26, overflow: 'hidden', paddingBottom: size * 0.08 }}>
          {line.split(' ').map((w, wi) => {
            const t = k(frame, at + (li * 4 + wi) * stagger, at + (li * 4 + wi) * stagger + 22);
            return (
              <span key={wi} style={{ display: 'inline-block', transform: `translateY(${(1 - t) * 105}%)`, filter: `blur(${(1 - t) * 10}px)`, opacity: t }}>{w}</span>
            );
          })}
        </div>
      ))}
    </div>
  );
};

const Label: React.FC<{ text: string; at: number; color?: string }> = ({ text, at, color = S.accent }) => {
  const frame = useCurrentFrame();
  const t = k(frame, at, at + 18);
  return <div style={{ fontFamily: FONT_BODY, fontWeight: 700, fontSize: 30, letterSpacing: '-0.01em', color, opacity: t, transform: `translateY(${(1 - t) * 16}px)`, marginBottom: 18 }}>{text}</div>;
};

/** 녹화 화면 한 토막. focus: [시작 배율, 끝 배율], 원점(%)으로 천천히 밀어 들어간다 */
const Footage: React.FC<{ clip: string; from: number; frames: number; rate?: number; zoom?: [number, number]; origin?: string }> = ({ clip, from, frames, rate = 1, zoom = [1, 1.06], origin = '50% 50%' }) => {
  const frame = useCurrentFrame();
  const z = mix(zoom[0], zoom[1], k(frame, 0, frames, INOUT));
  return (
    <AbsoluteFill style={{ overflow: 'hidden', background: '#fff' }}>
      <div style={{ width: '100%', height: '100%', transform: `scale(${z})`, transformOrigin: origin }}>
        <OffthreadVideo src={staticFile(`clips/${clip}.mp4`)} trimBefore={Math.round(from * 30)} playbackRate={rate} muted style={{ width: '100%', height: '100%', objectFit: 'cover', display: 'block' }} />
      </div>
    </AbsoluteFill>
  );
};

/** 노트북 목업. 화면 16:9 */
const Laptop: React.FC<{ children: React.ReactNode; w?: number; dark?: boolean }> = ({ children, w = 1180, dark = false }) => {
  const h = (w * 9) / 16;
  return (
    <div style={{ position: 'relative', width: w + 36, transformStyle: 'preserve-3d' }}>
      <div style={{ width: w + 36, height: h + 36, background: '#111113', borderRadius: 28, padding: 18, boxSizing: 'border-box', boxShadow: dark ? '0 0 0 2px #2A2A2E' : '0 0 0 2px #C9C9CE' }}>
        <div style={{ position: 'relative', width: w, height: h, borderRadius: 10, overflow: 'hidden', background: '#fff' }}>{children}</div>
      </div>
      <div style={{ position: 'absolute', left: -70, right: -70, top: h + 30, height: 26, borderRadius: '0 0 26px 26px', background: dark ? 'linear-gradient(#5B5B60, #2C2C30)' : 'linear-gradient(#E3E3E8, #A9A9B0)' }}>
        <div style={{ margin: '0 auto', width: 180, height: 10, borderRadius: '0 0 10px 10px', background: dark ? '#222225' : '#C4C4CA' }} />
      </div>
      <div style={{ position: 'absolute', left: '8%', right: '8%', top: h + 64, height: 40, borderRadius: '50%', background: 'rgba(0,0,0,.28)', filter: 'blur(28px)' }} />
    </div>
  );
};

const Device3D: React.FC<{ children: React.ReactNode; x: number; y: number; rx: number; ry: number; s?: number }> = ({ children, x, y, rx, ry, s = 1 }) => (
  <div style={{ position: 'absolute', left: x, top: y, perspective: 2600, transform: 'translate(-50%,-50%)' }}>
    <div style={{ transform: `rotateX(${rx}deg) rotateY(${ry}deg) scale(${s})`, transformStyle: 'preserve-3d' }}>{children}</div>
  </div>
);

/** 앱 로고 (frontend PopcornLogo와 같은 그림) */
const LogoMark: React.FC<{ size: number }> = ({ size }) => (
  <svg viewBox="0 0 64 64" width={size} height={size}>
    <rect width="64" height="64" rx="20" fill="#fef9c3" />
    <path d="M18 35L22 55C22.2 56 23.1 56.8 24.2 56.8H39.8C40.9 56.8 41.8 56 42 55L46 35H18Z" fill="#ffe4e6" stroke="#fb7185" strokeWidth="2.5" strokeLinejoin="round" />
    <path d="M26 36L27.5 55.5" stroke="#fb7185" strokeWidth="2" strokeLinecap="round" />
    <path d="M38 36L36.5 55.5" stroke="#fb7185" strokeWidth="2" strokeLinecap="round" />
    <path d="M32 15C28 15 25 18 25 22C25 22.8 25.2 23.6 25.5 24.3C23.5 25.3 22 27.4 22 30C22 33.9 25.1 37 29 37H35C38.9 37 42 33.9 42 30C42 27.4 40.5 25.3 38.5 24.3C38.8 23.6 39 22.8 39 22C39 18 36 15 32 15Z" fill="#fef08a" stroke="#b45309" strokeWidth="2.5" strokeLinejoin="round" />
    <circle cx="21" cy="26" r="4.5" fill="#fde68a" stroke="#b45309" strokeWidth="2" />
    <circle cx="43" cy="26" r="4.5" fill="#fde68a" stroke="#b45309" strokeWidth="2" />
    <circle cx="28.5" cy="26" r="1.8" fill="#1c1917" />
    <circle cx="35.5" cy="26" r="1.8" fill="#1c1917" />
    <path d="M30 29.5C31 31 33 31 34 29.5" stroke="#1c1917" strokeWidth="1.8" strokeLinecap="round" />
    <ellipse cx="26" cy="28.5" rx="2.5" ry="1.5" fill="#f43f5e" opacity="0.6" />
    <ellipse cx="38" cy="28.5" rx="2.5" ry="1.5" fill="#f43f5e" opacity="0.6" />
    <path d="M48 11L49 13.5L51.5 14.5L49 15.5L48 18L47 15.5L44.5 14.5L47 13.5L48 11Z" fill="#fb7185" />
  </svg>
);

/* ───── S1 0~105: 공연. 전시. 팝업. 축제. ───── */
const Words: React.FC = () => {
  const frame = useCurrentFrame();
  const words = ['공연.', '전시.', '팝업.', '축제.'];
  return (
    <AbsoluteFill style={{ background: S.black, alignItems: 'center', justifyContent: 'center' }}>
      <div style={{ display: 'flex', gap: 56 }}>
        {words.map((w, i) => {
          const at = 6 + i * 18;
          const t = k(frame, at, at + 20);
          const dim = i < 3 ? 1 - 0.55 * k(frame, at + 18, at + 34) : 1;
          return <span key={w} style={{ fontFamily: FONT_BODY, fontWeight: 800, fontSize: 150, letterSpacing: '-0.05em', color: '#fff', opacity: t * dim, transform: `translateY(${(1 - t) * 40}px)`, filter: `blur(${(1 - t) * 12}px)` }}>{w}</span>;
        })}
      </div>
      <div style={{ position: 'absolute', bottom: 170, fontFamily: FONT_BODY, fontWeight: 600, fontSize: 34, color: S.gray, opacity: k(frame, 70, 90) }}>매번 다른 앱, 다른 사이트에서.</div>
    </AbsoluteFill>
  );
};

/* ───── S2 105~225: 흩어진 문화생활을, 이제 한 곳에서. ───── */
const OnePlace: React.FC = () => {
  const frame = useCurrentFrame();
  const rise = k(frame, 0, 50);
  return (
    <AbsoluteFill style={{ background: S.bg }}>
      <div style={{ position: 'absolute', top: 92, left: 0, right: 0 }}>
        <Reveal text="흩어진 문화생활을," at={4} size={64} color={S.gray} align="center" weight={700} />
        <Reveal text="이제 한 곳에서." at={24} size={96} align="center" />
      </div>
      <Device3D x={960} y={mix(1150, 700, rise)} rx={mix(38, 10, rise)} ry={0} s={mix(0.82, 0.86, k(frame, 0, 120, INOUT))}>
        <Laptop><Footage clip="viewer-explore" from={7.0} frames={120} zoom={[1, 1.04]} /></Laptop>
      </Device3D>
    </AbsoluteFill>
  );
};

/* ───── S3 225~345: 내 일정과 취향에 꼭 맞는 행사만 ───── */
const ForYou: React.FC = () => {
  const frame = useCurrentFrame();
  const m = k(frame, 0, 40, INOUT);
  const swap = k(frame, 58, 70, INOUT);
  return (
    <AbsoluteFill style={{ background: S.bg }}>
      <Device3D x={mix(960, 760, m)} y={mix(700, 560, m)} rx={mix(10, 4, m)} ry={mix(0, 16, m)} s={mix(0.86, 0.9, m)}>
        <Laptop>
          <Footage clip="viewer-explore" from={68.2} frames={70} zoom={[1.05, 1.22]} origin="50% 55%" />
          <AbsoluteFill style={{ opacity: swap }}><Footage clip="viewer-explore" from={85.3} frames={62} zoom={[1.0, 1.08]} origin="40% 75%" /></AbsoluteFill>
        </Laptop>
      </Device3D>
      <div style={{ position: 'absolute', left: 1330, top: 330, width: 540 }}>
        <Label text="맞춤 추천" at={16} />
        <Reveal text={'내 일정과 취향에\n꼭 맞는 행사만.'} at={20} size={66} />
        <div style={{ marginTop: 30, fontFamily: FONT_BODY, fontWeight: 500, fontSize: 30, lineHeight: 1.5, color: S.gray, opacity: k(frame, 44, 64) }}>
          취향 월드컵으로 고르고,<br />시간 되는 날 회차가 있는 행사만.
        </div>
      </div>
    </AbsoluteFill>
  );
};

/* ───── S4 345~480: 공정한 대기실. 실시간 좌석. (다크) ───── */
const Booking: React.FC = () => {
  const frame = useCurrentFrame();
  const m = k(frame, 0, 36);
  const swap = k(frame, 56, 66, INOUT);
  return (
    <AbsoluteFill style={{ background: S.black }}>
      <AbsoluteFill style={{ background: 'radial-gradient(1100px 700px at 62% 55%, rgba(244,63,94,.18), transparent 70%)' }} />
      <div style={{ position: 'absolute', left: 120, top: 330, width: 560 }}>
        <Label text="티켓팅" at={8} color={S.butter} />
        <Reveal text={'공정한 대기실.\n실시간 좌석.'} at={12} size={74} color="#fff" />
        <div style={{ marginTop: 30, fontFamily: FONT_BODY, fontWeight: 500, fontSize: 30, lineHeight: 1.5, color: '#A1A1A6', opacity: k(frame, 40, 60) }}>
          접속한 순서대로 입장하고,<br />남이 고르는 자리도 바로 보여요.
        </div>
      </div>
      <Device3D x={mix(1460, 1200, m)} y={560} rx={4} ry={mix(-28, -16, m)} s={0.88}>
        <Laptop dark>
          <Footage clip="viewer-ticketing" from={67.3} frames={66} zoom={[1.15, 1.6]} origin="52% 48%" />
          <AbsoluteFill style={{ opacity: swap }}><Footage clip="viewer-ticketing" from={77.2} frames={80} rate={1.35} zoom={[1.35, 1.5]} origin="48% 45%" /></AbsoluteFill>
        </Laptop>
      </Device3D>
    </AbsoluteFill>
  );
};

/* ───── S5 480~610: 30초마다 새로워지는 QR ───── */
const Ticket: React.FC = () => {
  const frame = useCurrentFrame();
  const m = k(frame, 0, 40);
  const slot = Math.floor((frame + 10) / 34);
  const flip = k(frame % 34, 0, 8, INOUT);
  const progress = 1 - ((frame + 10) % 34) / 34;
  return (
    <AbsoluteFill style={{ background: S.bg }}>
      <div style={{ position: 'absolute', left: 160, top: 320, width: 720 }}>
        <Label text="모바일 티켓" at={8} />
        <Reveal text={'30초마다\n새로워지는 QR.'} at={12} size={84} />
        <div style={{ marginTop: 30, fontFamily: FONT_BODY, fontWeight: 500, fontSize: 30, color: S.gray, opacity: k(frame, 40, 60) }}>캡처한 화면으로는 입장할 수 없어요.</div>
      </div>
      <Device3D x={1360} y={mix(760, 540, m)} rx={mix(20, 6, m)} ry={mix(-34, -14, k(frame, 0, 130, INOUT))} s={1}>
        <div style={{ width: 410, height: 840, borderRadius: 66, background: '#111113', padding: 14, boxSizing: 'border-box', boxShadow: '0 0 0 2px #C9C9CE, 40px 60px 80px rgba(0,0,0,.18)' }}>
          <div style={{ width: '100%', height: '100%', borderRadius: 54, background: '#fff', overflow: 'hidden', position: 'relative', fontFamily: FONT_BODY }}>
            <div style={{ position: 'absolute', top: 14, left: '50%', marginLeft: -62, width: 124, height: 34, borderRadius: 20, background: '#111113' }} />
            <div style={{ padding: '86px 34px 0' }}>
              <div style={{ fontWeight: 600, fontSize: 20, color: S.gray }}>모바일 티켓</div>
              <div style={{ fontWeight: 800, fontSize: 30, letterSpacing: '-0.03em', color: S.ink, marginTop: 6 }}>팝콘 지정석 티켓팅 데모</div>
              <div style={{ fontWeight: 500, fontSize: 20, color: S.gray, marginTop: 6 }}>팝콘 테스트홀 · VIP-2</div>
              <div style={{ marginTop: 34, padding: 18, borderRadius: 28, background: S.bg, display: 'flex', justifyContent: 'center' }}>
                <div style={{ opacity: 0.35 + 0.65 * flip, filter: `blur(${(1 - flip) * 6}px)` }}><Qr text={`POPCON-VIP2-${slot * 7919}`} size={290} /></div>
              </div>
              <div style={{ marginTop: 26, height: 6, borderRadius: 3, background: S.line, overflow: 'hidden' }}><div style={{ width: `${progress * 100}%`, height: '100%', background: S.ink }} /></div>
              <div style={{ marginTop: 14, fontWeight: 600, fontSize: 20, color: S.gray, textAlign: 'center' }}>곧 새 코드로 바뀌어요</div>
              <div style={{ marginTop: 34, borderTop: `1px solid ${S.line}`, paddingTop: 22, display: 'grid', gridTemplateColumns: '1fr 1fr', rowGap: 16, fontSize: 20 }}>
                {[['일시', '11.30 (월) 23:00'], ['좌석', 'VIP-2'], ['예매번호', 'PC261130-008'], ['상태', '사용 가능']].map(([a, b]) => (
                  <div key={a}><div style={{ color: S.gray, fontWeight: 500 }}>{a}</div><div style={{ color: b === '사용 가능' ? '#16A34A' : S.ink, fontWeight: 700, marginTop: 2 }}>{b}</div></div>
                ))}
              </div>
            </div>
          </div>
        </div>
      </Device3D>
    </AbsoluteFill>
  );
};

/* ───── S6 610~735: 놓쳐도, 다시. ───── */
const Again: React.FC = () => {
  const frame = useCurrentFrame();
  const drop = k(frame, 26, 56);
  const plate = (y: number, o: number, s: number, key: string) => (
    <div key={key} style={{ position: 'absolute', left: 960, top: y, transform: `translate(-50%,0) scale(${s})`, opacity: o, width: 860, height: 150, borderRadius: 34, background: 'rgba(255,255,255,.7)', boxShadow: '0 10px 30px rgba(0,0,0,.05)' }} />
  );
  const banner = (y: number, o: number, s: number, key: string, main = false) => (
    <div key={key} style={{ position: 'absolute', left: 960, top: y, transform: `translate(-50%,0) scale(${s})`, opacity: o, width: 860, padding: '26px 30px', borderRadius: 34, background: 'rgba(255,255,255,.78)', backdropFilter: 'blur(30px)', boxShadow: main ? '0 30px 80px rgba(0,0,0,.12), 0 0 0 1px rgba(0,0,0,.04)' : '0 10px 30px rgba(0,0,0,.05)', display: 'flex', gap: 24, alignItems: 'center', fontFamily: FONT_BODY }}>
      <LogoMark size={86} />
      <div style={{ flex: 1 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 600, fontSize: 22, color: S.gray }}><span>팝콘</span><span>지금</span></div>
        <div style={{ fontWeight: 800, fontSize: 34, letterSpacing: '-0.03em', color: S.ink, marginTop: 4 }}>취소표가 나왔어요</div>
        <div style={{ fontWeight: 500, fontSize: 26, color: '#515154', marginTop: 4 }}>대기 1번 · VIP석 1매가 배정됐어요. 30분 안에 결제하세요.</div>
      </div>
    </div>
  );
  return (
    <AbsoluteFill style={{ background: S.bg }}>
      <AbsoluteFill style={{ background: 'radial-gradient(900px 520px at 50% 62%, rgba(255,212,59,.28), transparent 70%)' }} />
      <div style={{ position: 'absolute', top: 150, left: 0, right: 0 }}>
        <Reveal text="놓쳐도, 다시." at={4} size={112} align="center" />
        <div style={{ textAlign: 'center', marginTop: 22, fontFamily: FONT_BODY, fontWeight: 500, fontSize: 32, color: S.gray, opacity: k(frame, 20, 40) }}>매진된 회차의 취소표는 대기 순번대로 먼저.</div>
      </div>
      {plate(mix(560, 624, drop), 0.5 * drop, 0.9, 'b3')}
      {plate(mix(540, 592, drop), drop * 0.8, 0.95, 'b2')}
      {banner(mix(380, 560, drop), drop, 1, 'b1', true)}
    </AbsoluteFill>
  );
};

/* ───── S7 735~900: 로고 ───── */
const Logo: React.FC = () => {
  const frame = useCurrentFrame();
  const local = LOGO_AT - 735;
  const up = k(frame, local - 16, local + 6, INOUT);
  const logo = k(frame, local, local + 30);
  return (
    <AbsoluteFill style={{ background: S.white, alignItems: 'center', justifyContent: 'center' }}>
      <div style={{ position: 'absolute', top: mix(480, 300, up), left: 0, right: 0, opacity: 1 - up * 0.35, transform: `scale(${1 - up * 0.35})` }}>
        <Reveal text="흩어진 문화를, 한 곳에." at={30} size={76} align="center" color={S.ink} />
      </div>
      <div style={{ position: 'absolute', top: 470, display: 'flex', alignItems: 'center', gap: 34, opacity: logo, transform: `scale(${mix(0.92, 1, logo)})`, filter: `blur(${(1 - logo) * 14}px)` }}>
        <LogoMark size={170} />
        <div>
          <div style={{ fontFamily: FONT_BODY, fontWeight: 800, fontSize: 168, letterSpacing: '-0.06em', color: S.ink, lineHeight: 1 }}>팝콘</div>
          <div style={{ fontFamily: FONT_BODY, fontWeight: 700, fontSize: 30, letterSpacing: '0.32em', color: S.gray, marginTop: 10 }}>POP-CON</div>
        </div>
      </div>
      <div style={{ position: 'absolute', bottom: 120, fontFamily: FONT_BODY, fontWeight: 600, fontSize: 28, color: S.gray, opacity: k(frame, local + 24, local + 44) }}>
        공연 · 영화 · 전시 · 팝업 · 콜라보카페 · 축제
      </div>
    </AbsoluteFill>
  );
};

const SCENES: { from: number; to: number; C: React.FC }[] = [
  { from: 0, to: 105, C: Words },
  { from: 105, to: 225, C: OnePlace },
  { from: 225, to: 345, C: ForYou },
  { from: 345, to: 480, C: Booking },
  { from: 480, to: 610, C: Ticket },
  { from: 610, to: 735, C: Again },
  { from: 735, to: SMART_FRAMES, C: Logo },
];
const XF = 10; // 장면 사이 교차 페이드 프레임

const Fade: React.FC<{ children: React.ReactNode; first: boolean }> = ({ children, first }) => {
  const frame = useCurrentFrame();
  return <AbsoluteFill style={{ opacity: first ? 1 : k(frame, 0, XF, INOUT) }}>{children}</AbsoluteFill>;
};

export const Smart: React.FC = () => (
  <AbsoluteFill style={{ background: S.black }}>
    {SCENES.map((s, i) => (
      <Sequence key={i} from={s.from} durationInFrames={s.to - s.from + XF}>
        <Fade first={i === 0}><s.C /></Fade>
      </Sequence>
    ))}
    <Audio src={staticFile('audio/bgm-smart.wav')} volume={(f) => (LINES.some((l) => f >= l.at && f < l.at + 120) ? 0.55 : 0.8)} />
    {LINES.map((l) => (
      <Sequence key={l.id} from={l.at} durationInFrames={150} layout="none"><Audio src={staticFile(`audio/smart/${l.id}-SunHi.mp3`)} /></Sequence>
    ))}
  </AbsoluteFill>
);
