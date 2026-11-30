import React from 'react';
import { AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig, Easing } from 'remotion';
import QRCode from 'qrcode';
import { C, FONT_HEAD, FONT_CUTE } from './theme';

/** delay 프레임 뒤 0→1로 튀어 오르는 스프링 */
export function usePop(delay = 0, config: { damping?: number; stiffness?: number; mass?: number } = {}) {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  return spring({ frame: frame - delay, fps, config: { damping: 11, stiffness: 170, mass: 0.8, ...config } });
}

/** 0..1 결정적 의사 난수 */
export const rand = (i: number) => {
  const x = Math.sin(i * 127.1 + 311.7) * 43758.5453;
  return x - Math.floor(x);
};

export const Halftone: React.FC<{ color?: string; bg: string; size?: number; opacity?: number; drift?: number }> = ({
  color = 'rgba(28,25,23,.08)', bg, size = 26, opacity = 1, drift = 0.4,
}) => {
  const frame = useCurrentFrame();
  return (
    <AbsoluteFill
      style={{
        backgroundColor: bg,
        backgroundImage: `radial-gradient(${color} 22%, transparent 24%)`,
        backgroundSize: `${size}px ${size}px`,
        backgroundPosition: `${frame * drift}px ${frame * drift}px`,
        opacity,
      }}
    />
  );
};

export const Sunburst: React.FC<{ color: string; rays?: number; speed?: number; opacity?: number; cx?: number; cy?: number }> = ({
  color, rays = 18, speed = 0.25, opacity = 0.35, cx = 960, cy = 540,
}) => {
  const frame = useCurrentFrame();
  const R = 2400;
  const paths = Array.from({ length: rays }, (_, i) => {
    const a0 = (i / rays) * Math.PI * 2;
    const a1 = a0 + Math.PI / rays;
    return `M${cx},${cy} L${cx + Math.cos(a0) * R},${cy + Math.sin(a0) * R} L${cx + Math.cos(a1) * R},${cy + Math.sin(a1) * R} Z`;
  });
  return (
    <AbsoluteFill style={{ opacity }}>
      <svg width="1920" height="1080" style={{ transform: `rotate(${frame * speed}deg)`, transformOrigin: `${cx}px ${cy}px` }}>
        {paths.map((d, i) => <path key={i} d={d} fill={color} />)}
      </svg>
    </AbsoluteFill>
  );
};

/** 두꺼운 외곽선 + 딱딱한 그림자의 스티커 박스. delay에 튀어나온다 */
export const Sticker: React.FC<{
  children?: React.ReactNode; x: number; y: number; w?: number; h?: number; rot?: number; delay?: number;
  bg?: string; radius?: number; border?: number; shadow?: number; style?: React.CSSProperties; wobble?: number;
}> = ({ children, x, y, w, h, rot = 0, delay = 0, bg = C.paper, radius = 26, border = 6, shadow = 12, style, wobble = 0 }) => {
  const frame = useCurrentFrame();
  const p = usePop(delay);
  const wob = wobble ? Math.sin((frame - delay) / 9) * wobble : 0;
  if (frame < delay) return null;
  return (
    <div
      style={{
        position: 'absolute', left: x, top: y, width: w, height: h,
        transform: `translate(-50%,-50%) scale(${p}) rotate(${rot + wob + (1 - p) * -12}deg)`,
        background: bg, border: `${border}px solid ${C.ink}`, borderRadius: radius,
        boxShadow: `${shadow}px ${shadow}px 0 ${C.ink}`, overflow: 'hidden', ...style,
      }}
    >
      {children}
    </div>
  );
};

/** 단어가 하나씩 통통 튀어나오는 키네틱 타이포 */
export const Kinetic: React.FC<{
  text: string; at: number; x?: number; y: number; size?: number; color?: string; stroke?: string; shadow?: string;
  gap?: number; stagger?: number; align?: 'center' | 'left'; font?: string; tilt?: number; highlight?: string[]; hiColor?: string;
}> = ({ text, at, x = 960, y, size = 110, color = C.ink, stroke, shadow: shadowIn, gap = 0.28, stagger = 4, align = 'center', font = FONT_HEAD, tilt = 3, highlight = [], hiColor = C.red }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const words = text.split(' ');
  const shadow = shadowIn ?? (stroke ? C.ink : '#FFFFFF');
  return (
    <div
      style={{
        position: 'absolute', left: align === 'center' ? 0 : x, top: y, width: align === 'center' ? 1920 : undefined,
        display: 'flex', justifyContent: align === 'center' ? 'center' : 'flex-start', gap: size * gap,
        fontFamily: font, fontSize: size, lineHeight: 1.05, whiteSpace: 'nowrap',
      }}
    >
      {words.map((w, i) => {
        const p = spring({ frame: frame - at - i * stagger, fps, config: { damping: 9, stiffness: 190, mass: 0.7 } });
        const hi = highlight.some((h) => w.includes(h));
        return (
          <span
            key={i}
            style={{
              display: 'inline-block', color: hi ? hiColor : color,
              transform: `translateY(${(1 - p) * 60}px) scale(${interpolate(p, [0, 1], [0.3, 1])}) rotate(${(i % 2 ? 1 : -1) * tilt * (1 - p * 0.6)}deg)`,
              opacity: interpolate(p, [0, 0.2], [0, 1], { extrapolateRight: 'clamp' }),
              WebkitTextStroke: stroke ? `${Math.round(size / 18)}px ${stroke}` : undefined,
              paintOrder: 'stroke fill',
              textShadow: shadow ? `${Math.round(size / 16)}px ${Math.round(size / 16)}px 0 ${shadow}` : undefined,
            }}
          >
            {w}
          </span>
        );
      })}
    </div>
  );
};

export const burstPath = (n: number, r1: number, r2: number, cx = 0, cy = 0, seed = 1) => {
  const pts: string[] = [];
  for (let i = 0; i < n * 2; i++) {
    const a = (i / (n * 2)) * Math.PI * 2 - Math.PI / 2;
    const r = i % 2 === 0 ? r2 * (0.85 + rand(i + seed) * 0.3) : r1;
    pts.push(`${cx + Math.cos(a) * r},${cy + Math.sin(a) * r}`);
  }
  return `M${pts.join(' L')} Z`;
};

/** 만화 효과음 말풍선 (팡! 같은) */
export const Burst: React.FC<{ x: number; y: number; size: number; color?: string; text?: string; delay?: number; textSize?: number; rot?: number }> = ({
  x, y, size, color = C.yellow, text, delay = 0, textSize, rot = -8,
}) => {
  const frame = useCurrentFrame();
  const p = usePop(delay, { damping: 7, stiffness: 220 });
  if (frame < delay) return null;
  const jitter = Math.sin(frame * 1.7) * 2;
  return (
    <div style={{ position: 'absolute', left: x, top: y, width: size, height: size, transform: `translate(-50%,-50%) scale(${p}) rotate(${rot + jitter}deg)` }}>
      <svg viewBox="-110 -110 220 220" width={size} height={size} style={{ position: 'absolute', inset: 0, overflow: 'visible' }}>
        <path d={burstPath(14, 62, 104, 8, 8, 3)} fill={C.ink} />
        <path d={burstPath(14, 62, 104, 0, 0, 3)} fill={color} stroke={C.ink} strokeWidth={6} strokeLinejoin="round" />
      </svg>
      {text && (
        <div style={{ position: 'absolute', inset: 0, display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: FONT_HEAD, fontSize: textSize ?? size * 0.3, color: C.ink }}>
          {text}
        </div>
      )}
    </div>
  );
};

/** 팝콘 알갱이: 같은 원을 외곽선 먼저, 채움 나중에 그려 바깥 테두리만 남긴다 */
export const Popcorn: React.FC<{ size: number; color?: string; face?: boolean; style?: React.CSSProperties }> = ({ size, color = '#FFFBEB', face = false, style }) => {
  const blobs: [number, number, number][] = [[50, 34, 20], [30, 48, 19], [70, 48, 19], [40, 66, 18], [62, 66, 18], [50, 52, 18]];
  return (
    <svg viewBox="0 0 100 100" width={size} height={size} style={{ overflow: 'visible', ...style }}>
      {blobs.map(([x, y, r], i) => <circle key={`s${i}`} cx={x} cy={y} r={r} fill="none" stroke={C.ink} strokeWidth={7} />)}
      {blobs.map(([x, y, r], i) => <circle key={`f${i}`} cx={x} cy={y} r={r} fill={color} />)}
      <circle cx={42} cy={40} r={6} fill="#FFE8A3" />
      {face && (
        <g>
          <circle cx={41} cy={52} r={4} fill={C.ink} />
          <circle cx={59} cy={52} r={4} fill={C.ink} />
          <path d="M44 60 Q50 66 56 60" stroke={C.ink} strokeWidth={3.5} fill="none" strokeLinecap="round" />
          <ellipse cx={34} cy={59} rx={5} ry={3} fill={C.rose} opacity={0.6} />
          <ellipse cx={66} cy={59} rx={5} ry={3} fill={C.rose} opacity={0.6} />
        </g>
      )}
    </svg>
  );
};

/** 팝콘 통 마스코트 (앱 로고와 같은 얼굴) */
export const Bucket: React.FC<{ size: number; squash?: number; style?: React.CSSProperties; label?: string }> = ({ size, squash = 0, style, label = '팝콘' }) => (
  <svg viewBox="0 0 200 240" width={size} height={size * 1.2} style={{ overflow: 'visible', transform: `scale(${1 + squash * 0.08}, ${1 - squash * 0.08})`, transformOrigin: '50% 100%', ...style }}>
    <defs>
      <clipPath id="bucketClip"><path d="M30 92 L48 228 Q50 236 58 236 L142 236 Q150 236 152 228 L170 92 Z" /></clipPath>
    </defs>
    {[[100, 52, 34], [62, 70, 28], [138, 70, 28], [80, 40, 24], [122, 40, 24], [44, 88, 20], [156, 88, 20], [100, 78, 30]].map(([x, y, r], i) => (
      <circle key={`s${i}`} cx={x} cy={y} r={r} fill="none" stroke={C.ink} strokeWidth={8} />
    ))}
    {[[100, 52, 34], [62, 70, 28], [138, 70, 28], [80, 40, 24], [122, 40, 24], [44, 88, 20], [156, 88, 20], [100, 78, 30]].map(([x, y, r], i) => (
      <circle key={`f${i}`} cx={x} cy={y} r={r} fill={i % 3 === 0 ? '#FFF3C4' : '#FFFBEB'} />
    ))}
    <g clipPath="url(#bucketClip)">
      <rect x={0} y={80} width={200} height={170} fill="#FFFFFF" />
      {[0, 1, 2, 3, 4].map((i) => <rect key={i} x={22 + i * 36} y={80} width={18} height={170} fill={C.red} transform={`skewX(${(i - 2) * 3})`} />)}
    </g>
    <path d="M30 92 L48 228 Q50 236 58 236 L142 236 Q150 236 152 228 L170 92 Z" fill="none" stroke={C.ink} strokeWidth={8} strokeLinejoin="round" />
    <rect x={22} y={84} width={156} height={22} rx={8} fill={C.yellow} stroke={C.ink} strokeWidth={7} />
    <rect x={56} y={128} width={88} height={58} rx={14} fill={C.paper} stroke={C.ink} strokeWidth={6} />
    <circle cx={84} cy={150} r={6} fill={C.ink} />
    <circle cx={116} cy={150} r={6} fill={C.ink} />
    <path d="M90 164 Q100 174 110 164" stroke={C.ink} strokeWidth={5} fill="none" strokeLinecap="round" />
    <ellipse cx={72} cy={164} rx={7} ry={4} fill={C.rose} opacity={0.6} />
    <ellipse cx={128} cy={164} rx={7} ry={4} fill={C.rose} opacity={0.6} />
    {label && <text x={100} y={214} textAnchor="middle" fontFamily={FONT_HEAD} fontSize={26} fill={C.ink}>{label}</text>}
  </svg>
);

export const Cursor: React.FC<{ x: number; y: number; color?: string; label?: string; scale?: number }> = ({ x, y, color = C.ink, label, scale = 1 }) => (
  <div style={{ position: 'absolute', left: x, top: y, transform: `scale(${scale})`, transformOrigin: '0 0' }}>
    <svg width={44} height={44} viewBox="0 0 24 24"><path d="M4 2l15 9.5-6.6 1.4L16 20l-2.8 1.3-3.5-7.1L4 18.5z" fill={color} stroke="#fff" strokeWidth={1.6} strokeLinejoin="round" /></svg>
    {label && (
      <div style={{ position: 'absolute', left: 34, top: 30, background: color, color: '#fff', fontFamily: FONT_CUTE, fontSize: 22, padding: '2px 12px', borderRadius: 12, border: `3px solid ${C.ink}`, whiteSpace: 'nowrap' }}>{label}</div>
    )}
  </div>
);

export const Phone: React.FC<{ x: number; y: number; w?: number; h?: number; rot?: number; delay?: number; children?: React.ReactNode; screen?: string }> = ({
  x, y, w = 420, h = 840, rot = 0, delay = 0, children, screen = C.paper,
}) => {
  const p = usePop(delay, { damping: 13 });
  return (
    <div style={{ position: 'absolute', left: x, top: y, width: w, height: h, transform: `translate(-50%,-50%) translateY(${(1 - p) * 500}px) rotate(${rot}deg)` }}>
      <div style={{ position: 'absolute', inset: 0, background: C.ink, borderRadius: 64, boxShadow: `16px 16px 0 rgba(28,25,23,.9)` }} />
      <div style={{ position: 'absolute', inset: 14, background: screen, borderRadius: 52, overflow: 'hidden' }}>{children}</div>
      <div style={{ position: 'absolute', left: '50%', top: 26, width: 120, height: 30, marginLeft: -60, background: C.ink, borderRadius: 20 }} />
    </div>
  );
};

export const Qr: React.FC<{ text: string; size: number; color?: string }> = ({ text, size, color = C.ink }) => {
  const qr = React.useMemo(() => QRCode.create(text, { errorCorrectionLevel: 'M' }), [text]);
  const n = qr.modules.size;
  const cells: React.ReactNode[] = [];
  for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) if (qr.modules.get(r, c)) cells.push(<rect key={`${r}-${c}`} x={c} y={r} width={1.02} height={1.02} fill={color} />);
  return <svg viewBox={`-1 -1 ${n + 2} ${n + 2}`} width={size} height={size} shapeRendering="crispEdges"><rect x={-1} y={-1} width={n + 2} height={n + 2} fill="#fff" />{cells}</svg>;
};

/** 원형으로 열리는 장면 전환. children을 at 프레임부터 원이 커지며 드러낸다 */
export const Iris: React.FC<{ children: React.ReactNode; dur?: number; cx?: number; cy?: number }> = ({ children, dur = 14, cx = 50, cy = 50 }) => {
  const frame = useCurrentFrame();
  const r = interpolate(frame, [0, dur], [0, 120], { extrapolateRight: 'clamp', easing: Easing.bezier(0.6, 0, 0.3, 1) });
  return <AbsoluteFill style={{ clipPath: `circle(${r}% at ${cx}% ${cy}%)` }}>{children}</AbsoluteFill>;
};

/** 짧은 화면 흔들림 */
export const useShake = (at: number, len = 10, amp = 14) => {
  const frame = useCurrentFrame();
  const t = frame - at;
  if (t < 0 || t > len) return 'none';
  const k = (1 - t / len) * amp;
  return `translate(${Math.sin(t * 2.7) * k}px, ${Math.cos(t * 3.3) * k}px)`;
};

export const Chip: React.FC<{ children: React.ReactNode; bg?: string; color?: string; size?: number; style?: React.CSSProperties }> = ({ children, bg = C.yellow, color = C.ink, size = 30, style }) => (
  <span style={{ display: 'inline-flex', alignItems: 'center', gap: 8, background: bg, color, fontFamily: FONT_CUTE, fontSize: size, padding: `${size * 0.18}px ${size * 0.55}px`, borderRadius: 999, border: `4px solid ${C.ink}`, whiteSpace: 'nowrap', ...style }}>{children}</span>
);
