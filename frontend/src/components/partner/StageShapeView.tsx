import type { StageShape } from './eventDraft';

/**
 * 무대 모양 그리기 (SVG). 배치도 캔버스와 모양 고르기 아이콘이 같이 쓴다.
 * x, y, w, h는 픽셀. 모양은 상자 안을 채우고, 객석 쪽은 아래(+y)로 본다.
 */

interface StageShapeViewProps {
  shape: StageShape;
  x: number;
  y: number;
  w: number;
  h: number;
  fill: string;
  fillOpacity?: number;
  stroke?: string;
  strokeWidth?: number;
  strokeDasharray?: string;
}

/** 글자를 놓을 자리 (상자 높이 대비). 튀어나온 모양은 넓은 쪽 가운데에 쓴다 */
export const STAGE_LABEL_Y: Record<StageShape, number> = {
  proscenium: 0.5,
  thrust: 0.27,
  runway: 0.16,
  semicircle: 0.36,
  arena: 0.5,
  screen: 0.42,
  none: 0.5,
};

export function StageShapeView({ shape, x, y, w, h, ...style }: StageShapeViewProps) {
  const r = Math.min(6, w / 6, h / 3);
  switch (shape) {
    case 'thrust':
      return (
        <path {...style} d={`M ${x} ${y} H ${x + w} V ${y + h * 0.5} H ${x + w * 0.67} V ${y + h} H ${x + w * 0.33} V ${y + h * 0.5} H ${x} Z`} />
      );
    case 'runway':
      return (
        <path {...style} d={`M ${x} ${y} H ${x + w} V ${y + h * 0.32} H ${x + w * 0.58} V ${y + h} H ${x + w * 0.42} V ${y + h * 0.32} H ${x} Z`} />
      );
    case 'semicircle':
      return <path {...style} d={`M ${x} ${y} H ${x + w} A ${w / 2} ${h} 0 0 1 ${x} ${y} Z`} />;
    case 'arena':
      return <ellipse {...style} cx={x + w / 2} cy={y + h / 2} rx={w / 2} ry={h / 2} />;
    case 'screen':
      return (
        <path {...style}
          d={`M ${x} ${y + h * 0.1} Q ${x + w / 2} ${y + h * 0.55} ${x + w} ${y + h * 0.1} L ${x + w} ${y + h * 0.42} Q ${x + w / 2} ${y + h * 0.9} ${x} ${y + h * 0.42} Z`} />
      );
    case 'none':
      return <rect {...style} x={x} y={y} width={w} height={h} rx={r} fill="transparent" />;
    default:
      return <rect {...style} x={x} y={y} width={w} height={h} rx={r} />;
  }
}

/** 모양 고르기 버튼에 쓰는 작은 그림 */
export function StageShapeIcon({ shape }: { shape: StageShape }) {
  return (
    <svg viewBox="0 0 40 26" width={40} height={26} aria-hidden="true">
      {shape === 'none' ? (
        <rect x={4} y={4} width={32} height={18} rx={3} fill="none" stroke="#a8a29e" strokeWidth={1.5} strokeDasharray="3 2" />
      ) : (
        <StageShapeView shape={shape} x={4} y={3} w={32} h={20} fill="currentColor" />
      )}
    </svg>
  );
}
