import React from 'react';
import { AbsoluteFill, Audio, Freeze, OffthreadVideo, Sequence, interpolate, staticFile, useCurrentFrame, Easing } from 'remotion';
import { C, FONT_BODY, FONT_CUTE, FONT_HEAD } from '../theme';
import { Bucket, Burst, Chip, Halftone, Iris, Kinetic, Popcorn, Sunburst, rand, usePop } from '../ui';
import plan from './plan.json';

// plan.json은 capture/plan-demo.mjs가 만든다
type Item = Record<string, any>;
export const DEMO_FRAMES = plan.frames;

const ROLE_BG: Record<string, string> = { viewer: '#FFF3C4', organizer: '#D9F7E6', admin: '#DDF0FF' };
const ROLE_NAME: Record<string, string> = { viewer: '관람객', organizer: '주최사', admin: '관리자' };

const VW = 1568, VH = 882, BAR = 50, BORDER = 6;
const FX = (1920 - (VW + BORDER * 2)) / 2, FY = 22;

const Subtitle: React.FC<{ text?: string | null; frames: number }> = ({ text, frames }) => {
  const frame = useCurrentFrame();
  if (!text) return null;
  const o = interpolate(frame, [4, 10, frames - 8, frames - 2], [0, 1, 1, 0], { extrapolateLeft: 'clamp', extrapolateRight: 'clamp' });
  return (
    <div style={{ position: 'absolute', left: 0, right: 0, bottom: 18, display: 'flex', justifyContent: 'center', opacity: o }}>
      <span style={{ background: 'rgba(28,25,23,.92)', color: '#fff', fontFamily: FONT_BODY, fontWeight: 700, fontSize: 36, padding: '10px 30px', borderRadius: 18, letterSpacing: '-0.02em', maxWidth: 1700, textAlign: 'center' }}>{text}</span>
    </div>
  );
};

const SceneView: React.FC<{ it: Item; first: boolean }> = ({ it, first }) => {
  const frame = useCurrentFrame();
  const tag = usePop(2, { damping: 12 });
  const fadeIn = interpolate(frame, [0, 6], [first ? 1 : 0.35, 1], { extrapolateRight: 'clamp' });
  const zoom = interpolate(frame, [0, it.frames], [1, 1.015]);
  const video = (
    <OffthreadVideo src={staticFile(it.clip)} trimBefore={it.trimBefore} trimAfter={it.trimAfter} playbackRate={it.speed} muted style={{ width: VW, height: VH, display: 'block' }} />
  );
  return (
    <AbsoluteFill>
      <Halftone bg={ROLE_BG[it.role]} color="rgba(28,25,23,.07)" drift={0.25} />
      <div style={{ position: 'absolute', left: FX, top: FY, width: VW + BORDER * 2, height: VH + BAR + BORDER * 2, background: C.paper, border: `${BORDER}px solid ${C.ink}`, borderRadius: 24, boxShadow: `14px 14px 0 ${C.ink}`, overflow: 'hidden' }}>
        <div style={{ height: BAR, borderBottom: `${BORDER}px solid ${C.ink}`, background: it.color, display: 'flex', alignItems: 'center', padding: '0 22px', gap: 10, boxSizing: 'border-box' }}>
          {[C.red, C.yellow, C.mint].map((c) => <span key={c} style={{ width: 18, height: 18, borderRadius: 9, background: c, border: `3px solid ${C.ink}` }} />)}
          <span style={{ marginLeft: 'auto', marginRight: 'auto', background: '#fff', border: `3px solid ${C.ink}`, borderRadius: 999, padding: '2px 26px', fontFamily: FONT_BODY, fontWeight: 600, fontSize: 20, color: '#57534E' }}>🍿 팝콘 POP-CON</span>
          <span style={{ width: 80 }} />
        </div>
        <div style={{ width: VW, height: VH, overflow: 'hidden', opacity: fadeIn }}>
          <div style={{ transform: `scale(${zoom})`, transformOrigin: '50% 50%' }}>
            {frame >= it.holdFrom ? <Freeze frame={it.holdFrom - 1}>{video}</Freeze> : video}
          </div>
        </div>
      </div>
      <div style={{ position: 'absolute', left: FX - 22, top: FY + 70, transform: `rotate(-2.5deg) translateX(${(1 - tag) * -80}px)`, opacity: tag, display: 'flex', alignItems: 'center', gap: 12 }}>
        <Chip bg={C.ink} color="#fff" size={28} style={{ fontFamily: FONT_HEAD }}>{ROLE_NAME[it.role]}</Chip>
        <span style={{ background: it.color, border: `5px solid ${C.ink}`, borderRadius: 18, boxShadow: `8px 8px 0 ${C.ink}`, padding: '8px 24px', fontFamily: FONT_HEAD, fontSize: 44, color: C.ink, whiteSpace: 'nowrap' }}>{it.caption}</span>
      </div>
      <Subtitle text={it.line} frames={it.frames} />
    </AbsoluteFill>
  );
};

const TitleView: React.FC<{ it: Item }> = ({ it }) => {
  const frame = useCurrentFrame();
  return (
    <AbsoluteFill style={{ background: C.yellow, overflow: 'hidden' }}>
      <Sunburst color="#fff" opacity={0.3} speed={0.35} />
      {Array.from({ length: 14 }, (_, i) => (
        <div key={i} style={{ position: 'absolute', left: rand(i) * 1920, top: ((frame * (2 + rand(i + 3) * 3) + rand(i + 9) * 1200) % 1300) - 120, transform: `rotate(${frame * 2 + i * 30}deg)` }}><Popcorn size={50 + rand(i + 4) * 60} /></div>
      ))}
      <div style={{ position: 'absolute', left: 960, top: 360, transform: `translate(-50%,-50%) scale(${usePop(4, { damping: 9 })})`, display: 'flex', alignItems: 'center', gap: 36 }}>
        <Bucket size={220} label="" />
        <span style={{ fontFamily: FONT_HEAD, fontSize: 220, color: '#fff', WebkitTextStroke: `14px ${C.ink}`, paintOrder: 'stroke fill', textShadow: `12px 12px 0 ${C.ink}` }}>팝콘</span>
      </div>
      <Kinetic text="서비스 시연" at={16} y={560} size={110} stroke={C.ink} color={C.red} />
      <div style={{ position: 'absolute', top: 740, left: 0, right: 0, display: 'flex', justifyContent: 'center', gap: 22 }}>
        {[['관람객', C.butter], ['주최사', C.mint], ['관리자', C.sky]].map(([t, c], i) => (
          <div key={t} style={{ transform: `scale(${usePop(30 + i * 6)})` }}><Chip bg={c} size={50} style={{ fontFamily: FONT_HEAD, boxShadow: `8px 8px 0 ${C.ink}` }}>{t}</Chip></div>
        ))}
      </div>
      <Subtitle text={it.line} frames={it.frames} />
    </AbsoluteFill>
  );
};

const ChapterView: React.FC<{ it: Item }> = ({ it }) => {
  const num = usePop(2, { damping: 8 });
  return (
    <AbsoluteFill style={{ background: it.color, overflow: 'hidden' }}>
      <Sunburst color="#fff" opacity={0.3} speed={0.5} cx={560} cy={540} />
      <div style={{ position: 'absolute', left: 560, top: 540, transform: `translate(-50%,-50%) scale(${num}) rotate(-6deg)` }}>
        <Burst x={0} y={0} size={620} color="#fff" rot={0} />
        <span style={{ position: 'absolute', left: 0, top: 0, transform: 'translate(-50%,-55%)', fontFamily: FONT_HEAD, fontSize: 260, color: C.ink }}>{String(it.index).padStart(2, '0')}</span>
      </div>
      <Kinetic text={it.title} at={6} x={960} y={330} size={190} align="left" color="#fff" stroke={C.ink} />
      <Kinetic text={it.sub} at={16} x={968} y={580} size={58} align="left" font={FONT_CUTE} stagger={2} tilt={1} />
      <Subtitle text={it.line} frames={it.frames} />
    </AbsoluteFill>
  );
};

const OutroView: React.FC<{ it: Item }> = ({ it }) => {
  const frame = useCurrentFrame();
  return (
    <AbsoluteFill style={{ background: C.red, overflow: 'hidden' }}>
      <Sunburst color={C.yellow} opacity={0.38} speed={0.5} />
      {Array.from({ length: 22 }, (_, i) => (
        <div key={i} style={{ position: 'absolute', left: rand(i + 7) * 1920, top: ((frame * (5 + rand(i) * 6) + rand(i + 50) * 1300) % 1400) - 160, transform: `rotate(${frame * 4 + i * 40}deg)` }}><Popcorn size={60 + rand(i + 2) * 60} /></div>
      ))}
      <Burst x={960} y={420} size={900} color={C.yellow} delay={2} rot={0} />
      <div style={{ position: 'absolute', left: 960, top: 400, transform: `translate(-50%,-50%) scale(${usePop(6, { damping: 8 })})`, display: 'flex', alignItems: 'center', gap: 30 }}>
        <Bucket size={210} label="" />
        <span style={{ fontFamily: FONT_HEAD, fontSize: 200, color: '#fff', WebkitTextStroke: `14px ${C.ink}`, paintOrder: 'stroke fill', textShadow: `12px 12px 0 ${C.ink}` }}>팝콘</span>
      </div>
      <Kinetic text="찾고 · 예매하고 · 놓쳐도 다시" at={20} y={740} size={76} color="#fff" stroke={C.ink} stagger={3} />
      <Subtitle text={it.line} frames={it.frames} />
    </AbsoluteFill>
  );
};

const narrIntervals = plan.items.filter((i: Item) => i.audio).map((i: Item) => [i.from + 6, i.from + 6 + i.frames - 10]);

export const Demo: React.FC = () => (
  <AbsoluteFill style={{ background: C.ink }}>
    {plan.items.map((it: Item, i: number) => {
      const prev = plan.items[i - 1] as Item | undefined;
      const sameRun = it.kind === 'scene' && prev?.kind === 'scene' && prev.role === it.role;
      const body = it.kind === 'scene' ? <SceneView it={it} first={!sameRun} /> : it.kind === 'title' ? <TitleView it={it} /> : it.kind === 'chapter' ? <ChapterView it={it} /> : <OutroView it={it} />;
      return (
        <Sequence key={i} from={it.from} durationInFrames={it.frames + (i + 1 < plan.items.length ? 14 : 0)}>
          {i === 0 || sameRun ? body : <Iris cx={it.kind === 'chapter' ? 30 : 50}>{body}</Iris>}
        </Sequence>
      );
    })}
    {plan.items.map((it: Item, i: number) => it.audio && (
      <Sequence key={`a${i}`} from={it.from + 6} durationInFrames={it.frames} layout="none"><Audio src={staticFile(it.audio)} /></Sequence>
    ))}
    {plan.items.map((it: Item, i: number) => (i > 0 && (it.kind !== 'scene' || (plan.items[i - 1] as Item).kind !== 'scene')) && (
      <Sequence key={`w${i}`} from={Math.max(0, it.from - 3)} durationInFrames={20} layout="none"><Audio src={staticFile('audio/sfx-whoosh.wav')} volume={0.3} /></Sequence>
    ))}
    <Audio src={staticFile('audio/bgm-demo.wav')} volume={(f) => (narrIntervals.some(([a, b]: number[]) => f >= a && f < b) ? 0.12 : 0.3)} />
  </AbsoluteFill>
);

export const easeNone = Easing.linear;
