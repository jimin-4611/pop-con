import { useRef, useState, type ChangeEvent, type KeyboardEvent, type PointerEvent } from 'react';
import {
  Accessibility, Copy, Eraser, FlipVertical2, ImagePlus, Loader2, Maximize2, Minus, MousePointer2, Move, Plus, RotateCcw,
  RotateCw, Sparkles, Square, Tag, Theater, Trash2, Undo2, ZoomIn, ZoomOut,
} from 'lucide-react';
import { ApiError } from '../../api/http';
import { analyzeSeatMap } from '../../api/partner';
import {
  CANVAS, CELL_METERS, GRADE_COLORS, GradeDraft, ImageBox, LIMITS, MAX_CURVE, MAX_ROW_SEATS, MAX_STANDING_CAPACITY, MAX_TABLE_SEATS,
  SEAT_KINDS, SECTION_EXTRAS, STAGE_LABEL_MAX, STAGE_SHAPES, SeatKind, SeatPoint, SectionDraft, SectionKind, StageDraft,
  StageShape, TABLE_PITCH, formatMeters, metersToCells, rowSeatCount, seatCount, seatKindCount, seatPoints, sectionSize, uid,
} from './eventDraft';
import { PHOTO_ACCEPT, fitBox, layoutFromAnalysis, loadPhoto, photoSize } from './seatMapPhoto';
import { STAGE_LABEL_Y, StageShapeIcon, StageShapeView } from './StageShapeView';

/**
 * 좌석 배치도 편집기. 캔버스에 구역을 직접 그리고(드래그), 옮기고, 모서리로 크기를 바꾼다.
 * 좌표는 칸 단위로 저장한다 (구역·무대는 격자에 붙고, 밑그림 사진은 0.1칸 단위).
 * 상태는 부모가 갖고, 여기서는 되돌리기 기록만 갖는다.
 *
 * 구역 종류: 지정석(직선·곡선·부채꼴), 스탠딩(정원만 판매), 테이블석.
 * 좌석 종류: 일반석, 휠체어석, 시야제한석 ('좌석 종류' 도구로 한 자리씩 지정).
 * 무대 모양: 일반·돌출·런웨이·반원·원형·스크린·없음.
 * 배치도 사진을 밑그림으로 깔고 옮기거나 크기를 바꿀 수 있고, 사진을 Claude로 읽어 구역을 한 번에 만들 수 있다.
 */

const { cols: W, rows: H, cell: CELL } = CANVAS;
const VIEW_W = W * CELL;
const VIEW_H = H * CELL;
const SEAT = CELL - 4;
const ROTATE_STEP = 15;
const HISTORY_LIMIT = 50;
const ZOOMS = [1, 1.5, 2, 3];
const CURVE_STEP = 5;
/** 곡률 손잡이를 한 칸 끌 때 바뀌는 각도 */
const CURVE_PER_CELL = 6;
/** 스탠딩 정원을 면적으로 어림할 때 한 칸에 서는 사람 수 */
const STANDING_PER_CELL = 2;
const MAX_TABLES_PER_LINE = 20;
/** 사진은 격자에 붙이지 않고 0.1칸 단위로 움직인다 (밑그림을 정밀하게 맞추도록) */
const PHOTO_SNAP = 10;
const PHOTO_MIN = 4;
const PHOTO_SCALE_STEP = 1.1;
/** 크기 조절 손잡이: 보이는 크기와, 놓치지 않도록 더 넓게 잡히는 범위 (SVG 단위) */
const HANDLE = 12;
const HANDLE_HIT = 26;

type Tool = 'select' | 'draw' | 'erase' | 'mark' | 'photo';
type SeatShape = 'straight' | 'curve' | 'fan';
type DrawKind = SeatShape | 'standing' | 'standing-round' | 'table';
type Brush = SeatKind | 'normal';
type Selection = string | 'stage' | null;

/** 지정석 블록의 모양. 곡률은 그린 뒤에 손잡이나 패널에서 바꿀 수 있다 */
const SEAT_SHAPES: Record<SeatShape, { label: string; curve: number; fan: boolean }> = {
  straight: { label: '직선', curve: 0, fan: false },
  curve: { label: '곡선', curve: 40, fan: false },
  fan: { label: '부채꼴', curve: 40, fan: true },
};

const DRAW_KINDS: Record<DrawKind, string> = {
  straight: '좌석 · 직선',
  curve: '좌석 · 곡선',
  fan: '좌석 · 부채꼴',
  standing: '스탠딩 · 사각',
  'standing-round': '스탠딩 · 원형',
  table: '테이블석',
};

const SECTION_KIND_LABEL: Record<SectionKind, string> = { seats: '지정석', standing: '스탠딩', table: '테이블석' };

/** 편집기가 바꾸는 값 전체. 되돌리기 기록도 이 묶음으로 남긴다 */
export interface SeatLayout {
  sections: SectionDraft[];
  stage: StageDraft;
  grades: GradeDraft[];
  seatMapImage: string | null;
  seatMapImageBox: ImageBox | null;
  seatMapImageOpacity: number;
}

type Gesture =
  | { kind: 'move'; id: string; dx: number; dy: number }
  | { kind: 'resize'; id: string; start: SectionDraft; startLocal: { x: number; y: number } }
  | { kind: 'curve'; id: string; startY: number; startCurve: number }
  | { kind: 'stage-move'; dx: number; dy: number }
  | { kind: 'stage-resize'; start: StageDraft; startLocal: { x: number; y: number } }
  | { kind: 'photo-move'; dx: number; dy: number }
  | { kind: 'photo-resize'; start: ImageBox; startX: number }
  | { kind: 'draw'; x0: number; y0: number };

interface SeatMapEditorProps extends SeatLayout {
  onChange: (layout: Partial<SeatLayout>) => void;
}

const TOOLS: { id: Exclude<Tool, 'photo'>; label: string; key: string; icon: typeof Square; hint: string }[] = [
  { id: 'select', label: '선택·이동', key: 'V', icon: MousePointer2, hint: '구역·무대를 끌어 옮깁니다. 주황 모서리로 크기를, 좌석 블록 아래 파란 손잡이로 곡률을 바꿉니다.' },
  { id: 'draw', label: '구역 그리기', key: 'R', icon: Square, hint: '빈 곳을 끌어서 구역을 그립니다. 오른쪽 \'그릴 형식\'에서 좌석·스탠딩·테이블을 고릅니다.' },
  { id: 'erase', label: '좌석 빼기', key: 'E', icon: Eraser, hint: '좌석을 누르면 빠집니다(통로·기둥 자리). 다시 누르면 되살아납니다.' },
  { id: 'mark', label: '좌석 종류', key: 'M', icon: Tag, hint: '좌석을 눌러 휠체어석·시야제한석으로 정합니다. 같은 종류로 다시 누르면 일반석으로 돌아갑니다.' },
];
const PHOTO_HINT = '사진을 끌어 옮기고, 오른쪽 아래 모서리를 끌어 크기를 바꿉니다(비율 유지). 화살표 키로 조금씩 옮깁니다.';

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}

/**
 * 숫자 입력. 입력하는 동안에는 칸을 비우거나 자리를 바꿔 칠 수 있게 글자를 따로 들고 있다가,
 * 숫자가 되면 바로 반영한다 (범위는 onCommit 쪽에서 맞춘다). 칸을 벗어나면 실제 값으로 다시 보여 준다.
 */
function NumberField({ label, value, onCommit, className, decimal = false }: {
  label: string; value: number; onCommit: (n: number) => void; className: string; decimal?: boolean;
}) {
  const [text, setText] = useState<string | null>(null);
  return (
    <label className="block space-y-1">
      <span className="font-bold text-stone-600">{label}</span>
      <input
        className={className}
        inputMode={decimal ? 'decimal' : 'numeric'}
        value={text ?? String(value)}
        onFocus={(e) => {
          setText(String(value));
          e.target.select();
        }}
        onChange={(e) => {
          const digits = decimal ? e.target.value.replace(/[^0-9.]/g, '').replace(/(\..*)\./g, '$1') : e.target.value.replace(/[^0-9]/g, '');
          setText(digits);
          const n = decimal ? parseFloat(digits) : parseInt(digits, 10);
          if (!Number.isNaN(n)) onCommit(n);
        }}
        onBlur={() => setText(null)}
        onKeyDown={(e) => {
          if (e.key === 'Enter') e.currentTarget.blur();
        }}
      />
    </label>
  );
}

const DIM_COLOR = '#0369a1';

/**
 * 캐드식 치수선. 상자(칸 단위) 위쪽에 가로 길이, 오른쪽에 세로 길이를 m로 적는다.
 * 회전된 구역 안에 그리면 구역과 같이 돈다.
 */
function DimensionLines({ x0, y0, x1, y1 }: { x0: number; y0: number; x1: number; y1: number }) {
  const left = x0 * CELL;
  const right = x1 * CELL;
  const top = y0 * CELL;
  const bottom = y1 * CELL;
  // 캔버스 위쪽 끝에 붙은 상자는 가로 치수를 아래쪽에 그린다 (잘리지 않게)
  const above = top >= 26;
  const edge = above ? top : bottom;
  const ty = above ? top - 20 : bottom + 20;
  const out = above ? -3 : 3;
  const rx = right + 16;
  const tick = 4;
  const label = { fontSize: 9, fontWeight: 800, fill: DIM_COLOR, stroke: '#ffffff', strokeWidth: 3, paintOrder: 'stroke' as const };
  return (
    <g pointerEvents="none">
      <line x1={left} y1={edge + out} x2={left} y2={ty + out} stroke={DIM_COLOR} strokeWidth={0.8} />
      <line x1={right} y1={edge + out} x2={right} y2={ty + out} stroke={DIM_COLOR} strokeWidth={0.8} />
      <line x1={left} y1={ty} x2={right} y2={ty} stroke={DIM_COLOR} strokeWidth={1} />
      <line x1={left - tick} y1={ty + tick} x2={left + tick} y2={ty - tick} stroke={DIM_COLOR} strokeWidth={1.2} />
      <line x1={right - tick} y1={ty + tick} x2={right + tick} y2={ty - tick} stroke={DIM_COLOR} strokeWidth={1.2} />
      <text x={(left + right) / 2} y={above ? ty - 4 : ty + 11} textAnchor="middle" {...label}>{formatMeters(x1 - x0)}</text>

      <line x1={right + 3} y1={top} x2={rx + 3} y2={top} stroke={DIM_COLOR} strokeWidth={0.8} />
      <line x1={right + 3} y1={bottom} x2={rx + 3} y2={bottom} stroke={DIM_COLOR} strokeWidth={0.8} />
      <line x1={rx} y1={top} x2={rx} y2={bottom} stroke={DIM_COLOR} strokeWidth={1} />
      <line x1={rx - tick} y1={top + tick} x2={rx + tick} y2={top - tick} stroke={DIM_COLOR} strokeWidth={1.2} />
      <line x1={rx - tick} y1={bottom + tick} x2={rx + tick} y2={bottom - tick} stroke={DIM_COLOR} strokeWidth={1.2} />
      <text x={rx + 4} y={(top + bottom) / 2} textAnchor="middle" transform={`rotate(90 ${rx + 4} ${(top + bottom) / 2})`} {...label}>
        {formatMeters(y1 - y0)}
      </text>
    </g>
  );
}

/** 크기 조절 손잡이. 보이는 네모보다 넓은 투명 영역도 같이 잡힌다 */
function ResizeHandle({ x, y, color, onPointerDown }: {
  x: number; y: number; color: string; onPointerDown: (e: PointerEvent<SVGRectElement>) => void;
}) {
  return (
    <g style={{ cursor: 'nwse-resize' }}>
      <rect x={x - HANDLE_HIT / 2} y={y - HANDLE_HIT / 2} width={HANDLE_HIT} height={HANDLE_HIT} fill="transparent" onPointerDown={onPointerDown} />
      <rect x={x - HANDLE / 2} y={y - HANDLE / 2} width={HANDLE} height={HANDLE} rx={2} fill={color} stroke="#1c1917" strokeWidth={1.5}
        onPointerDown={onPointerDown} />
    </g>
  );
}

function toInt(value: string): number {
  const n = parseInt(value.replace(/[^0-9]/g, ''), 10);
  return Number.isNaN(n) ? 1 : n;
}

function snapPhoto(value: number): number {
  return Math.round(value * PHOTO_SNAP) / PHOTO_SNAP;
}

/** (cx, cy) 기준으로 회전된 점을 회전 전 좌표로 되돌린다 */
function unrotate(p: { x: number; y: number }, cx: number, cy: number, degrees: number): { x: number; y: number } {
  const rad = (-degrees * Math.PI) / 180;
  return {
    x: (p.x - cx) * Math.cos(rad) - (p.y - cy) * Math.sin(rad) + cx,
    y: (p.x - cx) * Math.sin(rad) + (p.y - cy) * Math.cos(rad) + cy,
  };
}

function sectionCenter(section: SectionDraft): { x: number; y: number } {
  const size = sectionSize(section);
  return { x: section.x + size.w / 2, y: section.y + size.h / 2 };
}

/** 회전된 구역 위의 점을 회전 전(구역 기준) 좌표로 되돌린다 */
function toLocal(p: { x: number; y: number }, section: SectionDraft): { x: number; y: number } {
  const c = sectionCenter(section);
  return unrotate(p, c.x, c.y, section.rotation);
}

function toStageLocal(p: { x: number; y: number }, stage: StageDraft): { x: number; y: number } {
  return unrotate(p, stage.x + stage.w / 2, stage.y + stage.h / 2, stage.rotation);
}

/** 구역이 차지하는 범위 (칸). 선택 테두리와 손잡이 위치에 쓴다 */
function boundsOf(section: SectionDraft, points: SeatPoint[]): { minX: number; minY: number; maxX: number; maxY: number } {
  const size = sectionSize(section);
  if (section.kind !== 'seats' || points.length === 0) {
    return { minX: section.x, minY: section.y, maxX: section.x + Math.max(size.w, 1), maxY: section.y + Math.max(size.h, 1) };
  }
  let minX = Infinity;
  let minY = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  for (const pt of points) {
    minX = Math.min(minX, pt.x - 0.5);
    minY = Math.min(minY, pt.y - 0.5);
    maxX = Math.max(maxX, pt.x + 0.5);
    maxY = Math.max(maxY, pt.y + 0.5);
  }
  return { minX, minY, maxX, maxY };
}

/** 누른 위치에서 가장 가까운 좌석 (좌석 사이 틈을 눌러도 잡히도록) */
function nearestSeat(section: SectionDraft, local: { x: number; y: number }): SeatPoint | null {
  let nearest: SeatPoint | null = null;
  let best = section.kind === 'table' ? 0.6 : 0.8;
  for (const pt of seatPoints(section)) {
    const distance = Math.hypot(pt.x - local.x, pt.y - local.y);
    if (distance < best) {
      nearest = pt;
      best = distance;
    }
  }
  return nearest;
}

function standingAuto(section: { rows: number; seatsPerRow: number; areaShape: 'rect' | 'ellipse' }): number {
  const area = section.rows * section.seatsPerRow * (section.areaShape === 'ellipse' ? Math.PI / 4 : 1);
  return clamp(Math.round(area * STANDING_PER_CELL), 1, MAX_STANDING_CAPACITY);
}

export function SeatMapEditor(props: SeatMapEditorProps) {
  const { grades, sections, stage, seatMapImage, seatMapImageBox, seatMapImageOpacity, onChange } = props;
  const [tool, setTool] = useState<Tool>('select');
  const [selected, setSelected] = useState<Selection>(null);
  const [drawGradeId, setDrawGradeId] = useState<string>('');
  const [drawKind, setDrawKind] = useState<DrawKind>('straight');
  const [brush, setBrush] = useState<Brush>('wheelchair');
  const [drawRect, setDrawRect] = useState<{ x: number; y: number; w: number; h: number } | null>(null);
  const [cursor, setCursor] = useState<{ x: number; y: number } | null>(null);
  const [zoom, setZoom] = useState(1);
  const [undoCount, setUndoCount] = useState(0);
  const [photoHidden, setPhotoHidden] = useState(false);
  const [analyzing, setAnalyzing] = useState(false);
  const [photoMessage, setPhotoMessage] = useState<{ tone: 'info' | 'error'; text: string } | null>(null);

  const svgRef = useRef<SVGSVGElement>(null);
  const wrapRef = useRef<HTMLDivElement>(null);
  const fileRef = useRef<HTMLInputElement>(null);
  const gesture = useRef<Gesture | null>(null);
  const history = useRef<SeatLayout[]>([]);

  const gradeColor = (gradeId: string): string => {
    const index = grades.findIndex((g) => g.id === gradeId);
    return index < 0 ? '#a8a29e' : GRADE_COLORS[index % GRADE_COLORS.length];
  };
  const activeGradeId = grades.some((g) => g.id === drawGradeId) ? drawGradeId : grades[0]?.id ?? '';
  const selectedSection = sections.find((s) => s.id === selected) ?? null;
  const imageBox = seatMapImageBox ?? { x: 0, y: 0, w: W, h: H };
  const photoMode = tool === 'photo';
  const photoVisible = !!seatMapImage && !photoHidden;

  const totals = sections.reduce(
    (acc, s) => {
      if (s.kind === 'standing') acc.standing += seatCount(s);
      else acc.seats += seatCount(s);
      acc.wheelchair += seatKindCount(s, 'wheelchair');
      acc.limited += seatKindCount(s, 'limited');
      return acc;
    },
    { seats: 0, standing: 0, wheelchair: 0, limited: 0 },
  );

  // ----- 상태 바꾸기 -----

  /** 바꾸기 직전 상태를 되돌리기 기록에 남긴다 */
  const remember = () => {
    const snapshot: SeatLayout = { sections, stage, grades, seatMapImage, seatMapImageBox, seatMapImageOpacity };
    history.current = [...history.current.slice(-(HISTORY_LIMIT - 1)), snapshot];
    setUndoCount(history.current.length);
  };

  const undo = () => {
    const previous = history.current.pop();
    if (!previous) return;
    setUndoCount(history.current.length);
    onChange(previous);
    if (selected !== 'stage' && !previous.sections.some((s) => s.id === selected)) setSelected(null);
  };

  const updateSection = (id: string, patch: Partial<SectionDraft>) =>
    onChange({ sections: sections.map((s) => (s.id === id ? { ...s, ...patch } : s)) });

  /** 되돌리기 기록을 남기고 바꾼다 (패널 입력, 단축키 같은 한 번짜리 변경) */
  const editSection = (id: string, patch: Partial<SectionDraft>) => {
    remember();
    updateSection(id, patch);
  };

  const editStage = (patch: Partial<StageDraft>) => {
    remember();
    onChange({ stage: { ...stage, ...patch } });
  };

  const removeSelected = () => {
    if (!selectedSection) return;
    remember();
    onChange({ sections: sections.filter((s) => s.id !== selectedSection.id) });
    setSelected(null);
  };

  const duplicateSelected = () => {
    if (!selectedSection) return;
    remember();
    const size = sectionSize(selectedSection);
    const copy: SectionDraft = {
      ...selectedSection,
      id: uid(),
      name: `${selectedSection.name} 복사`,
      x: clamp(selectedSection.x + 2, 0, Math.max(0, W - size.w)),
      y: clamp(selectedSection.y + 2, 0, Math.max(0, H - size.h)),
      removed: [...selectedSection.removed],
      rowSeats: { ...selectedSection.rowSeats },
      seatKinds: { ...selectedSection.seatKinds },
    };
    onChange({ sections: [...sections, copy] });
    setSelected(copy.id);
  };

  /** 지정석 모양 바꾸기. 직선으로 바꾸면 곡률을 기억해 두었다가 다시 휠 때 그 값으로 돌아간다 */
  const changeSeatShape = (section: SectionDraft, shape: SeatShape) => {
    if (shape === 'straight') {
      editSection(section.id, { curve: 0, savedCurve: section.curve !== 0 ? section.curve : section.savedCurve });
      return;
    }
    const curve = section.curve !== 0 ? section.curve : section.savedCurve || SEAT_SHAPES[shape].curve;
    editSection(section.id, { curve, fan: SEAT_SHAPES[shape].fan });
  };

  /** 구역 종류 바꾸기. 차지하는 크기가 크게 달라지지 않게 숫자를 맞춘다. 좌석 번호가 바뀌므로 뺀 좌석·좌석 종류는 비운다 */
  const changeKind = (section: SectionDraft, kind: SectionKind) => {
    if (section.kind === kind) return;
    const size = sectionSize(section);
    const reset = { kind, removed: [], seatKinds: {}, rowSeats: {}, curve: 0, fan: false };
    if (kind === 'standing') {
      const next = { rows: Math.max(2, Math.round(size.h)), seatsPerRow: Math.max(2, Math.round(size.w)), areaShape: section.areaShape };
      editSection(section.id, { ...reset, ...next, capacity: section.capacity || standingAuto(next) });
    } else if (kind === 'table') {
      editSection(section.id, {
        ...reset,
        rows: clamp(Math.round(size.h / TABLE_PITCH), 1, MAX_TABLES_PER_LINE),
        seatsPerRow: clamp(Math.round(size.w / TABLE_PITCH), 1, MAX_TABLES_PER_LINE),
      });
    } else {
      editSection(section.id, {
        ...reset,
        rows: clamp(Math.round(size.h), 1, LIMITS.rows),
        seatsPerRow: clamp(Math.round(size.w), 1, LIMITS.seatsPerRow),
      });
    }
  };

  const setRowSeats = (section: SectionDraft, row: number, value: string) => {
    const next = { ...section.rowSeats };
    if (value.trim() === '') delete next[String(row)];
    else next[String(row)] = clamp(toInt(value), 1, MAX_ROW_SEATS);
    editSection(section.id, { rowSeats: next });
  };

  /** 무대 모양을 바꿀 때 글자를 손대지 않았으면(이전 모양의 기본 글자) 새 모양의 기본 글자로 바꾼다 */
  const changeStageShape = (shape: StageShape) => {
    const keepLabel = stage.label !== STAGE_SHAPES[stage.shape].defaultLabel;
    editStage({ shape, label: keepLabel ? stage.label : STAGE_SHAPES[shape].defaultLabel });
  };

  /** 사진을 가운데 기준으로 키우거나 줄인다 */
  const scalePhoto = (factor: number) => {
    const w = Math.max(PHOTO_MIN, imageBox.w * factor);
    const h = (imageBox.h / imageBox.w) * w;
    remember();
    onChange({
      seatMapImageBox: {
        x: snapPhoto(imageBox.x + imageBox.w / 2 - w / 2),
        y: snapPhoto(imageBox.y + imageBox.h / 2 - h / 2),
        w: snapPhoto(w),
        h: snapPhoto(h),
      },
    });
  };

  const fitPhoto = async () => {
    if (!seatMapImage) return;
    try {
      const size = await photoSize(seatMapImage);
      remember();
      onChange({ seatMapImageBox: fitBox(size.width, size.height) });
    } catch (error) {
      setPhotoMessage({ tone: 'error', text: error instanceof Error ? error.message : '사진을 맞추지 못했어요.' });
    }
  };

  const togglePhotoTool = () => {
    setPhotoHidden(false);
    setSelected(null);
    setTool(photoMode ? 'select' : 'photo');
  };

  // ----- 포인터 -----

  /** 화면 좌표 → 캔버스 칸 좌표 (소수) */
  const toWorld = (e: PointerEvent): { x: number; y: number } => {
    const rect = svgRef.current!.getBoundingClientRect();
    return { x: ((e.clientX - rect.left) / rect.width) * W, y: ((e.clientY - rect.top) / rect.height) * H };
  };

  /** 포인터를 캔버스에 붙잡아 둔다. 이미 끝난 포인터(터치 취소 등)면 브라우저가 거부하므로 무시한다 */
  const capturePointer = (pointerId: number) => {
    try {
      svgRef.current?.setPointerCapture(pointerId);
    } catch {
      // 붙잡지 못해도 캔버스 안에서는 그대로 움직인다
    }
  };

  const begin = (e: PointerEvent, next: Gesture) => {
    e.stopPropagation();
    remember();
    gesture.current = next;
    capturePointer(e.pointerId);
    wrapRef.current?.focus({ preventScroll: true });
  };

  const onSectionDown = (e: PointerEvent, section: SectionDraft) => {
    if (tool === 'draw' || photoMode) return;
    if (tool === 'erase' || tool === 'mark') {
      if (section.kind === 'standing') return;
      const seat = nearestSeat(section, toLocal(toWorld(e), section));
      if (!seat) return;
      e.stopPropagation();
      const key = `${seat.r}-${seat.c}`;
      setSelected(section.id);
      if (tool === 'erase') {
        editSection(section.id, {
          removed: section.removed.includes(key) ? section.removed.filter((k) => k !== key) : [...section.removed, key],
        });
      } else {
        const next = { ...section.seatKinds };
        if (brush === 'normal' || next[key] === brush) delete next[key];
        else next[key] = brush;
        editSection(section.id, { seatKinds: next });
      }
      return;
    }
    const p = toWorld(e);
    setSelected(section.id);
    begin(e, { kind: 'move', id: section.id, dx: p.x - section.x, dy: p.y - section.y });
  };

  const onCanvasDown = (e: PointerEvent) => {
    wrapRef.current?.focus({ preventScroll: true });
    if (tool !== 'draw') {
      if (!photoMode) setSelected(null);
      return;
    }
    const p = toWorld(e);
    const x0 = clamp(Math.floor(p.x), 0, W - 1);
    const y0 = clamp(Math.floor(p.y), 0, H - 1);
    gesture.current = { kind: 'draw', x0, y0 };
    setDrawRect({ x: x0, y: y0, w: 1, h: 1 });
    capturePointer(e.pointerId);
  };

  const onMove = (e: PointerEvent) => {
    const p = toWorld(e);
    setCursor({ x: clamp(Math.floor(p.x), 0, W - 1), y: clamp(Math.floor(p.y), 0, H - 1) });
    const g = gesture.current;
    if (!g) return;

    if (g.kind === 'move') {
      const section = sections.find((s) => s.id === g.id);
      if (!section) return;
      const size = sectionSize(section);
      const x = clamp(Math.round(p.x - g.dx), 0, Math.max(0, W - size.w));
      const y = clamp(Math.round(p.y - g.dy), 0, Math.max(0, H - size.h));
      if (x !== section.x || y !== section.y) updateSection(section.id, { x, y });
    } else if (g.kind === 'resize') {
      // 시작할 때의 구역을 기준으로 포인터가 움직인 만큼만 늘리고 줄인다 (회전·곡선 구역에서도 손잡이를 따라간다)
      const section = sections.find((s) => s.id === g.id);
      if (!section) return;
      const local = toLocal(p, g.start);
      const dx = local.x - g.startLocal.x;
      const dy = local.y - g.startLocal.y;
      let next: { seatsPerRow: number; rows: number };
      if (g.start.kind === 'table') {
        next = {
          seatsPerRow: clamp(g.start.seatsPerRow + Math.round(dx / TABLE_PITCH), 1, MAX_TABLES_PER_LINE),
          rows: clamp(g.start.rows + Math.round(dy / TABLE_PITCH), 1, MAX_TABLES_PER_LINE),
        };
      } else if (g.start.kind === 'standing') {
        next = { seatsPerRow: clamp(g.start.seatsPerRow + Math.round(dx), 2, W), rows: clamp(g.start.rows + Math.round(dy), 2, H) };
      } else {
        next = {
          seatsPerRow: clamp(g.start.seatsPerRow + Math.round(dx), 1, LIMITS.seatsPerRow),
          rows: clamp(g.start.rows + Math.round(dy), 1, LIMITS.rows),
        };
      }
      if (next.seatsPerRow !== section.seatsPerRow || next.rows !== section.rows) updateSection(section.id, next);
    } else if (g.kind === 'curve') {
      const section = sections.find((s) => s.id === g.id);
      if (!section) return;
      const raw = g.startCurve + (p.y - g.startY) * CURVE_PER_CELL;
      const curve = clamp(Math.round(raw / CURVE_STEP) * CURVE_STEP, -MAX_CURVE, MAX_CURVE);
      if (curve !== section.curve) updateSection(section.id, { curve });
    } else if (g.kind === 'stage-move') {
      const x = clamp(Math.round(p.x - g.dx), 0, Math.max(0, W - stage.w));
      const y = clamp(Math.round(p.y - g.dy), 0, Math.max(0, H - stage.h));
      if (x !== stage.x || y !== stage.y) onChange({ stage: { ...stage, x, y } });
    } else if (g.kind === 'stage-resize') {
      const local = toStageLocal(p, g.start);
      const w = clamp(g.start.w + Math.round(local.x - g.startLocal.x), 2, W);
      const h = clamp(g.start.h + Math.round(local.y - g.startLocal.y), 1, H);
      if (w !== stage.w || h !== stage.h) onChange({ stage: { ...stage, w, h } });
    } else if (g.kind === 'photo-move') {
      onChange({ seatMapImageBox: { ...imageBox, x: snapPhoto(p.x - g.dx), y: snapPhoto(p.y - g.dy) } });
    } else if (g.kind === 'photo-resize') {
      // 손잡이를 잡은 곳에서 움직인 만큼만 바꾼다 (사진이 커서 손잡이를 캔버스 안쪽에 둔 경우에도 튀지 않게)
      const w = clamp(g.start.w + (p.x - g.startX), PHOTO_MIN, W * 4);
      onChange({ seatMapImageBox: { ...g.start, w: snapPhoto(w), h: snapPhoto((g.start.h / g.start.w) * w) } });
    } else {
      const x1 = clamp(Math.floor(p.x), 0, W - 1);
      const y1 = clamp(Math.floor(p.y), 0, H - 1);
      const seats = drawKind in SEAT_SHAPES;
      setDrawRect({
        x: Math.min(g.x0, x1),
        y: Math.min(g.y0, y1),
        w: Math.min(Math.abs(x1 - g.x0) + 1, seats ? LIMITS.seatsPerRow : W),
        h: Math.min(Math.abs(y1 - g.y0) + 1, seats ? LIMITS.rows : H),
      });
    }
  };

  const onUp = (e: PointerEvent) => {
    const g = gesture.current;
    gesture.current = null;
    if (svgRef.current?.hasPointerCapture(e.pointerId)) svgRef.current.releasePointerCapture(e.pointerId);
    if (g?.kind !== 'draw') return;
    const rect = drawRect;
    setDrawRect(null);
    // 한 칸짜리는 실수로 누른 것으로 보고 만들지 않는다
    if (!rect || rect.w * rect.h < 2) return;
    remember();
    const base: SectionDraft = {
      ...SECTION_EXTRAS,
      id: uid(),
      name: `구역 ${sections.length + 1}`,
      rows: rect.h,
      seatsPerRow: rect.w,
      gradeId: activeGradeId,
      x: rect.x,
      y: rect.y,
      rotation: 0,
      removed: [],
      curve: 0,
      fan: false,
      rowSeats: {},
      savedCurve: 0,
    };
    let section: SectionDraft;
    if (drawKind === 'standing' || drawKind === 'standing-round') {
      const areaShape = drawKind === 'standing-round' ? 'ellipse' : 'rect';
      const sized = { ...base, kind: 'standing' as const, name: `스탠딩 ${sections.length + 1}`, areaShape } satisfies SectionDraft;
      section = { ...sized, rows: Math.max(2, rect.h), seatsPerRow: Math.max(2, rect.w), capacity: standingAuto(sized) };
    } else if (drawKind === 'table') {
      section = {
        ...base,
        kind: 'table',
        name: `테이블 ${sections.length + 1}`,
        rows: clamp(Math.round(rect.h / TABLE_PITCH), 1, MAX_TABLES_PER_LINE),
        seatsPerRow: clamp(Math.round(rect.w / TABLE_PITCH), 1, MAX_TABLES_PER_LINE),
      };
    } else {
      section = { ...base, curve: SEAT_SHAPES[drawKind].curve, fan: SEAT_SHAPES[drawKind].fan };
    }
    onChange({ sections: [...sections, section] });
    setSelected(section.id);
    setTool('select');
  };

  const onKeyDown = (e: KeyboardEvent) => {
    if ((e.target as HTMLElement).closest('input, select, textarea')) return;
    const key = e.key.toLowerCase();
    if ((e.ctrlKey || e.metaKey) && key === 'z') {
      e.preventDefault();
      undo();
      return;
    }
    if ((e.ctrlKey || e.metaKey) && key === 'd') {
      e.preventDefault();
      duplicateSelected();
      return;
    }
    if (e.ctrlKey || e.metaKey || e.altKey) return;
    if (key === 'v') setTool('select');
    else if (key === 'r') setTool('draw');
    else if (key === 'e') setTool('erase');
    else if (key === 'm') setTool('mark');
    else if (key === 'p' && seatMapImage) togglePhotoTool();
    else if (key === 'escape') {
      setSelected(null);
      setTool('select');
    } else if (key.startsWith('arrow') && photoMode) {
      e.preventDefault();
      const step = 0.5;
      remember();
      onChange({
        seatMapImageBox: {
          ...imageBox,
          x: snapPhoto(imageBox.x + (key === 'arrowleft' ? -step : key === 'arrowright' ? step : 0)),
          y: snapPhoto(imageBox.y + (key === 'arrowup' ? -step : key === 'arrowdown' ? step : 0)),
        },
      });
    } else if ((key === 'delete' || key === 'backspace') && selectedSection) {
      e.preventDefault();
      removeSelected();
    } else if (key.startsWith('arrow') && (selectedSection || selected === 'stage')) {
      e.preventDefault();
      const dx = key === 'arrowleft' ? -1 : key === 'arrowright' ? 1 : 0;
      const dy = key === 'arrowup' ? -1 : key === 'arrowdown' ? 1 : 0;
      if (selectedSection) {
        const size = sectionSize(selectedSection);
        editSection(selectedSection.id, {
          x: clamp(selectedSection.x + dx, 0, Math.max(0, W - size.w)),
          y: clamp(selectedSection.y + dy, 0, Math.max(0, H - size.h)),
        });
      } else {
        editStage({ x: clamp(stage.x + dx, 0, Math.max(0, W - stage.w)), y: clamp(stage.y + dy, 0, Math.max(0, H - stage.h)) });
      }
    }
  };

  // ----- 배치도 사진 -----

  const onPhotoFile = async (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    try {
      const photo = await loadPhoto(file);
      remember();
      onChange({ seatMapImage: photo.dataUrl, seatMapImageBox: fitBox(photo.width, photo.height) });
      setPhotoHidden(false);
      setPhotoMessage({ tone: 'info', text: '사진을 깔았어요. \'사진 위치·크기\'로 맞추고 따라 그리거나, \'AI로 좌석 만들기\'를 눌러 보세요.' });
    } catch (error) {
      setPhotoMessage({ tone: 'error', text: error instanceof Error ? error.message : '사진을 넣지 못했어요.' });
    }
  };

  const removePhoto = () => {
    remember();
    onChange({ seatMapImage: null, seatMapImageBox: null });
    setPhotoMessage(null);
    if (photoMode) setTool('select');
  };

  const generateFromPhoto = async () => {
    if (!seatMapImage || analyzing) return;
    if (sections.length > 0 && !confirm(`지금 있는 구역 ${sections.length}개를 사진에서 읽은 구역으로 바꿀까요? 되돌리기로 돌아올 수 있어요.`)) return;
    setAnalyzing(true);
    setPhotoMessage(null);
    if (photoMode) setTool('select');
    try {
      const [meta, base64] = seatMapImage.split(',', 2);
      const mediaType = meta.slice(5, meta.indexOf(';'));
      const [size, analysis] = await Promise.all([photoSize(seatMapImage), analyzeSeatMap(base64, mediaType)]);
      if (analysis.sections.length === 0) {
        setPhotoMessage({ tone: 'error', text: analysis.note || '사진에서 좌석 구역을 찾지 못했어요.' });
        return;
      }
      const layout = layoutFromAnalysis(analysis, size, grades, stage);
      remember();
      onChange({ sections: layout.sections, grades: layout.grades, stage: layout.stage, seatMapImageBox: layout.box });
      setSelected(null);
      setTool('select');
      const added = layout.addedGrades.length > 0 ? ` 새 등급 ${layout.addedGrades.join(', ')}을(를) 만들었으니 가격을 넣어 주세요.` : '';
      setPhotoMessage({
        tone: 'info',
        text: `구역 ${layout.sections.length}개를 만들었어요.${added} ${analysis.note} 사진과 겹쳐 보며 위치와 좌석 수를 확인해 주세요.`.trim(),
      });
    } catch (error) {
      setPhotoMessage({ tone: 'error', text: error instanceof ApiError || error instanceof Error ? error.message : '사진을 읽지 못했어요.' });
    } finally {
      setAnalyzing(false);
    }
  };

  // ----- 그리기 -----

  const toolHint = photoMode ? PHOTO_HINT : TOOLS.find((t) => t.id === tool)!.hint;
  const fieldClass = 'w-full px-2 py-1.5 border-2 border-stone-300 rounded-lg text-xs bg-white focus:outline-hidden focus:border-stone-900';
  const barButton = 'flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg text-xs font-black cursor-pointer disabled:opacity-40 disabled:cursor-default';
  const panelButton = 'flex items-center justify-center gap-1 py-1.5 rounded-lg border-2 border-stone-300 hover:border-stone-900 cursor-pointer disabled:opacity-40 disabled:cursor-default';
  const stageFontSize = Math.max(7, Math.min(12, stage.h * CELL * 0.4, (stage.w * CELL) / Math.max(stage.label.length, 4)));
  const stageCx = (stage.x + stage.w / 2) * CELL;
  const stageCy = (stage.y + stage.h / 2) * CELL;

  const rotateButtons = (value: number, apply: (rotation: number) => void) => (
    <div className="space-y-1">
      <span className="font-bold text-stone-600">회전 {value}°</span>
      <div className="flex gap-1.5">
        <button type="button" aria-label={`왼쪽으로 ${ROTATE_STEP}도 회전`} onClick={() => apply((value - ROTATE_STEP + 360) % 360)}
          className={`flex-1 ${panelButton}`}>
          <RotateCcw className="w-3.5 h-3.5" />
        </button>
        <button type="button" aria-label={`오른쪽으로 ${ROTATE_STEP}도 회전`} onClick={() => apply((value + ROTATE_STEP) % 360)}
          className={`flex-1 ${panelButton}`}>
          <RotateCw className="w-3.5 h-3.5" />
        </button>
        <button type="button" disabled={value === 0} onClick={() => apply(0)} className={`px-2 font-bold ${panelButton}`}>0°</button>
      </div>
    </div>
  );

  const numberField = (label: string, value: number, apply: (n: number) => void) => (
    <NumberField key={label} label={label} value={value} onCommit={apply} className={`${fieldClass} text-right`} />
  );

  /** 길이를 m로 받는다. 저장은 칸 단위라 50cm 격자에 맞춰 반올림된다 */
  const meterField = (label: string, cells: number, apply: (cells: number) => void) => (
    <NumberField key={label} label={label} value={Number((cells * CELL_METERS).toFixed(1))} decimal
      onCommit={(meters) => apply(metersToCells(meters))} className={`${fieldClass} text-right`} />
  );

  return (
    <div className="border-2 border-stone-900 rounded-2xl overflow-hidden bg-white">
      <div className="flex flex-wrap items-center gap-1.5 px-2.5 py-2 bg-stone-900 text-white">
        {TOOLS.map(({ id, label, key, icon: Icon }) => (
          <button key={id} type="button" aria-pressed={tool === id} onClick={() => setTool(id)} title={`${label} (${key})`}
            className={`${barButton} ${tool === id ? 'bg-amber-400 text-stone-950' : 'bg-stone-800 hover:bg-stone-700'}`}>
            <Icon className="w-3.5 h-3.5" />
            {label}
            <kbd className="hidden sm:inline text-[10px] font-mono opacity-70">{key}</kbd>
          </button>
        ))}
        {tool === 'mark' ? (
          <label className="flex items-center gap-1.5 ml-1 text-[11px] font-bold text-stone-300">
            지정할 종류
            <select value={brush} onChange={(e) => setBrush(e.target.value as Brush)}
              className="px-1.5 py-1 rounded-lg bg-stone-800 border border-stone-600 text-xs text-white">
              {(Object.keys(SEAT_KINDS) as SeatKind[]).map((k) => <option key={k} value={k}>{SEAT_KINDS[k].label}</option>)}
              <option value="normal">일반석으로 되돌리기</option>
            </select>
          </label>
        ) : (
          <>
            <label className="flex items-center gap-1.5 ml-1 text-[11px] font-bold text-stone-300">
              그릴 형식
              <select value={drawKind} onChange={(e) => { setDrawKind(e.target.value as DrawKind); setTool('draw'); }}
                className="px-1.5 py-1 rounded-lg bg-stone-800 border border-stone-600 text-xs text-white">
                {(Object.keys(DRAW_KINDS) as DrawKind[]).map((k) => <option key={k} value={k}>{DRAW_KINDS[k]}</option>)}
              </select>
            </label>
            <label className="flex items-center gap-1.5 text-[11px] font-bold text-stone-300">
              등급
              <select value={activeGradeId} onChange={(e) => setDrawGradeId(e.target.value)}
                className="px-1.5 py-1 rounded-lg bg-stone-800 border border-stone-600 text-xs text-white">
                {grades.map((g) => <option key={g.id} value={g.id}>{g.name || '이름 없음'}</option>)}
              </select>
            </label>
          </>
        )}
        <div className="flex items-center gap-1 ml-auto">
          <button type="button" onClick={undo} disabled={undoCount === 0} title="되돌리기 (Ctrl+Z)"
            className={`${barButton} bg-stone-800 hover:bg-stone-700 font-bold`}>
            <Undo2 className="w-3.5 h-3.5" />
            되돌리기
          </button>
          <button type="button" aria-label="축소" disabled={zoom === ZOOMS[0]} onClick={() => setZoom(ZOOMS[ZOOMS.indexOf(zoom) - 1])}
            className="p-1.5 rounded-lg bg-stone-800 hover:bg-stone-700 disabled:opacity-40 cursor-pointer disabled:cursor-default">
            <ZoomOut className="w-3.5 h-3.5" />
          </button>
          <span className="w-10 text-center text-[11px] font-mono">{Math.round(zoom * 100)}%</span>
          <button type="button" aria-label="확대" disabled={zoom === ZOOMS[ZOOMS.length - 1]} onClick={() => setZoom(ZOOMS[ZOOMS.indexOf(zoom) + 1])}
            className="p-1.5 rounded-lg bg-stone-800 hover:bg-stone-700 disabled:opacity-40 cursor-pointer disabled:cursor-default">
            <ZoomIn className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2 px-2.5 py-2 bg-stone-100 border-b-2 border-stone-900 text-xs">
        <input ref={fileRef} type="file" accept={PHOTO_ACCEPT} className="hidden" onChange={(e) => void onPhotoFile(e)} />
        {!seatMapImage ? (
          <>
            <button type="button" onClick={() => fileRef.current?.click()}
              className={`${barButton} bg-white border-2 border-stone-900 hover:bg-stone-50`}>
              <ImagePlus className="w-3.5 h-3.5" />
              배치도 사진 넣기
            </button>
            <span className="text-stone-600">좌석 배치도 사진을 깔고 따라 그리거나, AI로 좌석을 한 번에 만들 수 있어요.</span>
          </>
        ) : (
          <>
            <button type="button" onClick={() => void generateFromPhoto()} disabled={analyzing}
              className={`${barButton} bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-stone-950`}>
              {analyzing ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Sparkles className="w-3.5 h-3.5" />}
              {analyzing ? '사진을 읽는 중… (최대 1~2분)' : 'AI로 좌석 만들기'}
            </button>
            <button type="button" aria-pressed={photoMode} onClick={togglePhotoTool} disabled={analyzing} title="사진 위치·크기 조정 (P)"
              className={`${barButton} border-2 border-stone-900 ${photoMode ? 'bg-stone-900 text-white' : 'bg-white hover:bg-stone-50'}`}>
              <Move className="w-3.5 h-3.5" />
              {photoMode ? '조정 끝내기' : '사진 위치·크기'}
            </button>
            <div className="flex items-center gap-0.5">
              <button type="button" aria-label="사진 작게" onClick={() => scalePhoto(1 / PHOTO_SCALE_STEP)} disabled={analyzing}
                className="p-1.5 rounded-lg bg-white border-2 border-stone-300 hover:border-stone-900 cursor-pointer disabled:opacity-40">
                <Minus className="w-3.5 h-3.5" />
              </button>
              <button type="button" aria-label="사진 크게" onClick={() => scalePhoto(PHOTO_SCALE_STEP)} disabled={analyzing}
                className="p-1.5 rounded-lg bg-white border-2 border-stone-300 hover:border-stone-900 cursor-pointer disabled:opacity-40">
                <Plus className="w-3.5 h-3.5" />
              </button>
              <button type="button" title="사진을 캔버스에 꽉 맞추기" onClick={() => void fitPhoto()} disabled={analyzing}
                className={`${barButton} bg-white border-2 border-stone-300 hover:border-stone-900`}>
                <Maximize2 className="w-3.5 h-3.5" />
                맞춤
              </button>
            </div>
            <label className="flex items-center gap-1.5 font-bold text-stone-700">
              투명도
              <input type="range" min={10} max={100} step={5} value={Math.round(seatMapImageOpacity * 100)}
                onChange={(e) => onChange({ seatMapImageOpacity: Number(e.target.value) / 100 })} className="w-20 accent-stone-900" />
            </label>
            <button type="button" onClick={() => { setPhotoHidden((v) => !v); if (photoMode) setTool('select'); }}
              className={`${barButton} bg-white border-2 border-stone-300 hover:border-stone-900`}>
              {photoHidden ? '사진 보이기' : '사진 숨기기'}
            </button>
            <button type="button" onClick={() => fileRef.current?.click()} disabled={analyzing}
              className={`${barButton} bg-white border-2 border-stone-300 hover:border-stone-900`}>
              사진 바꾸기
            </button>
            <button type="button" onClick={removePhoto} disabled={analyzing}
              className={`${barButton} bg-white border-2 border-stone-300 hover:border-rose-700 hover:text-rose-700`}>
              사진 빼기
            </button>
          </>
        )}
        {photoMessage && (
          <p role={photoMessage.tone === 'error' ? 'alert' : 'status'}
            className={`basis-full font-bold ${photoMessage.tone === 'error' ? 'text-rose-700' : 'text-stone-700'}`}>
            {photoMessage.text}
          </p>
        )}
      </div>

      <div className="flex flex-col lg:flex-row">
        <div
          ref={wrapRef}
          tabIndex={0}
          role="application"
          aria-label="좌석 배치도 캔버스. V 선택, R 구역 그리기, E 좌석 빼기, M 좌석 종류, P 사진 조정, 화살표로 이동, Delete로 삭제"
          onKeyDown={onKeyDown}
          className="flex-1 min-w-0 max-h-[560px] overflow-auto bg-stone-100 focus:outline-hidden focus-visible:ring-2 focus-visible:ring-amber-400"
        >
          <svg
            ref={svgRef}
            viewBox={`0 0 ${VIEW_W} ${VIEW_H}`}
            style={{
              width: `${zoom * 100}%`,
              touchAction: 'none',
              cursor: tool === 'draw' ? 'crosshair' : tool === 'erase' || tool === 'mark' ? 'cell' : 'default',
            }}
            className="block select-none"
            onPointerDown={onCanvasDown}
            onPointerMove={onMove}
            onPointerUp={onUp}
            onPointerLeave={() => setCursor(null)}
          >
            <defs>
              <pattern id="seat-grid" width={CELL} height={CELL} patternUnits="userSpaceOnUse">
                <path d={`M ${CELL} 0 L 0 0 0 ${CELL}`} fill="none" stroke="#d6d3d1" strokeWidth="0.5" />
              </pattern>
              <pattern id="seat-grid-major" width={CELL * 6} height={CELL * 6} patternUnits="userSpaceOnUse">
                <path d={`M ${CELL * 6} 0 L 0 0 0 ${CELL * 6}`} fill="none" stroke="#a8a29e" strokeWidth="0.8" />
              </pattern>
              <pattern id="standing-hatch" width={8} height={8} patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
                <line x1={0} y1={0} x2={0} y2={8} stroke="#ffffff" strokeWidth={3} strokeOpacity={0.45} />
              </pattern>
            </defs>
            <rect width={VIEW_W} height={VIEW_H} fill="#fafaf9" />
            {photoVisible && (
              <image href={seatMapImage!} x={imageBox.x * CELL} y={imageBox.y * CELL} width={imageBox.w * CELL} height={imageBox.h * CELL}
                preserveAspectRatio="none" opacity={seatMapImageOpacity} pointerEvents="none" />
            )}
            <rect width={VIEW_W} height={VIEW_H} fill="url(#seat-grid)" opacity={photoVisible ? 0.5 : 1} pointerEvents="none" />
            <rect width={VIEW_W} height={VIEW_H} fill="url(#seat-grid-major)" opacity={photoVisible ? 0.5 : 1} pointerEvents="none" />

            <g
              transform={stage.rotation ? `rotate(${stage.rotation} ${stageCx} ${stageCy})` : undefined}
              style={{ cursor: tool === 'select' ? 'move' : undefined, pointerEvents: photoMode ? 'none' : undefined }}
              onPointerDown={(e) => {
                if (tool !== 'select') return;
                const p = toWorld(e);
                setSelected('stage');
                begin(e, { kind: 'stage-move', dx: p.x - stage.x, dy: p.y - stage.y });
              }}
            >
              {stage.shape === 'none' ? (
                selected === 'stage' && (
                  <rect x={stage.x * CELL} y={stage.y * CELL} width={stage.w * CELL} height={stage.h * CELL} rx={6}
                    fill="rgba(245, 158, 11, 0.08)" stroke="#f59e0b" strokeWidth={1.5} strokeDasharray="5 3" />
                )
              ) : (
                <>
                  <StageShapeView shape={stage.shape} x={stage.x * CELL} y={stage.y * CELL} w={stage.w * CELL} h={stage.h * CELL}
                    fill={stage.shape === 'screen' ? '#57534e' : '#1c1917'} fillOpacity={photoVisible ? 0.8 : 1}
                    stroke={selected === 'stage' ? '#f59e0b' : 'none'} strokeWidth={2} />
                  {stage.label && (
                    <text x={stageCx} y={(stage.y + stage.h * STAGE_LABEL_Y[stage.shape]) * CELL} textAnchor="middle" dominantBaseline="central"
                      fontSize={stageFontSize} fontWeight={900} fill="#fff" letterSpacing={2} pointerEvents="none">
                      {stage.label}
                    </text>
                  )}
                </>
              )}
              {selected === 'stage' && stage.shape !== 'none' && (
                <DimensionLines x0={stage.x} y0={stage.y} x1={stage.x + stage.w} y1={stage.y + stage.h} />
              )}
              {selected === 'stage' && tool === 'select' && (
                <ResizeHandle x={(stage.x + stage.w) * CELL} y={(stage.y + stage.h) * CELL} color="#f59e0b"
                  onPointerDown={(e) => begin(e, { kind: 'stage-resize', start: stage, startLocal: toStageLocal(toWorld(e), stage) })} />
              )}
            </g>

            {sections.map((section) => {
              const isSelected = section.id === selected;
              const points = seatPoints(section);
              const box = boundsOf(section, points);
              const color = gradeColor(section.gradeId);
              const showRemoved = isSelected || tool === 'erase';
              const removed = new Set(section.removed);
              const center = sectionCenter(section);
              const centerX = ((box.minX + box.maxX) / 2) * CELL;
              const centerY = ((box.minY + box.maxY) / 2) * CELL;
              const standing = section.kind === 'standing';
              return (
                <g
                  key={section.id}
                  transform={`rotate(${section.rotation} ${center.x * CELL} ${center.y * CELL})`}
                  onPointerDown={(e) => onSectionDown(e, section)}
                  style={{ cursor: tool === 'select' ? 'move' : undefined, pointerEvents: photoMode ? 'none' : undefined }}
                >
                  <rect x={box.minX * CELL - 2} y={box.minY * CELL - 2}
                    width={(box.maxX - box.minX) * CELL + 4} height={(box.maxY - box.minY) * CELL + 4} rx={4}
                    fill={isSelected ? 'rgba(245, 158, 11, 0.12)' : 'transparent'}
                    stroke={isSelected ? '#f59e0b' : 'none'} strokeWidth={1.5} strokeDasharray="5 3" />

                  {standing ? (
                    <>
                      {section.areaShape === 'ellipse' ? (
                        <>
                          <ellipse cx={centerX} cy={centerY} rx={((box.maxX - box.minX) * CELL) / 2} ry={((box.maxY - box.minY) * CELL) / 2}
                            fill={color} fillOpacity={0.35} stroke={color} strokeWidth={2} />
                          <ellipse cx={centerX} cy={centerY} rx={((box.maxX - box.minX) * CELL) / 2} ry={((box.maxY - box.minY) * CELL) / 2}
                            fill="url(#standing-hatch)" />
                        </>
                      ) : (
                        <>
                          <rect x={box.minX * CELL} y={box.minY * CELL} width={(box.maxX - box.minX) * CELL} height={(box.maxY - box.minY) * CELL}
                            rx={6} fill={color} fillOpacity={0.35} stroke={color} strokeWidth={2} />
                          <rect x={box.minX * CELL} y={box.minY * CELL} width={(box.maxX - box.minX) * CELL} height={(box.maxY - box.minY) * CELL}
                            rx={6} fill="url(#standing-hatch)" />
                        </>
                      )}
                      <text x={centerX} y={centerY - 7} textAnchor="middle" fontSize={11} fontWeight={900} fill="#1c1917" pointerEvents="none">
                        {section.name || '스탠딩'}
                      </text>
                      <text x={centerX} y={centerY + 8} textAnchor="middle" fontSize={10} fontWeight={800} fill="#44403c" pointerEvents="none">
                        스탠딩 {seatCount(section).toLocaleString()}명
                      </text>
                    </>
                  ) : (
                    <>
                      <text x={centerX} y={box.minY * CELL - 6} textAnchor="middle" fontSize={10} fontWeight={800} fill="#44403c" pointerEvents="none">
                        {section.name || '이름 없는 구역'} · {seatCount(section)}석
                      </text>
                      {section.kind === 'table' && Array.from({ length: section.rows * section.seatsPerRow }, (_, i) => {
                        const tx = (section.x + (i % section.seatsPerRow) * TABLE_PITCH + TABLE_PITCH / 2) * CELL;
                        const ty = (section.y + Math.floor(i / section.seatsPerRow) * TABLE_PITCH + TABLE_PITCH / 2) * CELL;
                        return <circle key={`table-${i}`} cx={tx} cy={ty} r={CELL * 0.62} fill="#e7e5e4" stroke="#78716c" strokeWidth={1} />;
                      })}
                      {points.map((pt) => {
                        const key = `${pt.r}-${pt.c}`;
                        const gone = removed.has(key);
                        if (gone && !showRemoved) return null;
                        const cx = pt.x * CELL;
                        const cy = pt.y * CELL;
                        const special = gone ? undefined : section.seatKinds[key];
                        const size = section.kind === 'table' ? SEAT - 3 : SEAT;
                        return (
                          <g key={key} transform={pt.angle === 0 ? undefined : `rotate(${pt.angle} ${cx} ${cy})`}>
                            <rect x={cx - size / 2} y={cy - size / 2} width={size} height={size}
                              rx={special === 'wheelchair' ? size / 2 : 2}
                              fill={gone ? 'transparent' : color} fillOpacity={special === 'limited' ? 0.45 : 1}
                              stroke={gone ? '#a8a29e' : special ? '#1c1917' : 'none'} strokeWidth={special ? 1.2 : 0.8}
                              strokeDasharray={gone ? '2 2' : undefined} />
                            {special === 'wheelchair' && <circle cx={cx} cy={cy} r={1.8} fill="#ffffff" pointerEvents="none" />}
                            {special === 'limited' && (
                              <line x1={cx - size / 2 + 1} y1={cy + size / 2 - 1} x2={cx + size / 2 - 1} y2={cy - size / 2 + 1}
                                stroke="#1c1917" strokeWidth={1.2} pointerEvents="none" />
                            )}
                          </g>
                        );
                      })}
                      {isSelected && section.kind === 'seats' && points.filter((pt) => pt.c === 0).map((pt) => (
                        <text key={`row-${pt.r}`} x={(pt.x - 0.75) * CELL} y={pt.y * CELL} textAnchor="end" dominantBaseline="central"
                          fontSize={7} fill="#78716c" pointerEvents="none">
                          {pt.r + 1}
                        </text>
                      ))}
                    </>
                  )}

                  {isSelected && <DimensionLines x0={box.minX} y0={box.minY} x1={box.maxX} y1={box.maxY} />}
                  {isSelected && tool === 'select' && (
                    <>
                      <ResizeHandle x={box.maxX * CELL + 2} y={box.maxY * CELL + 2} color="#f59e0b"
                        onPointerDown={(e) => begin(e, { kind: 'resize', id: section.id, start: section, startLocal: toLocal(toWorld(e), section) })} />
                      {section.kind === 'seats' && (
                        <circle cx={centerX} cy={box.maxY * CELL + 13} r={6} fill="#38bdf8" stroke="#1c1917"
                          style={{ cursor: 'ns-resize' }}
                          onPointerDown={(e) => begin(e, { kind: 'curve', id: section.id, startY: toWorld(e).y, startCurve: section.curve })}>
                          <title>위아래로 끌어 곡률 바꾸기 (위로 끌면 반대로 휨)</title>
                        </circle>
                      )}
                    </>
                  )}
                </g>
              );
            })}

            {photoMode && photoVisible && (
              <g>
                <rect x={imageBox.x * CELL} y={imageBox.y * CELL} width={imageBox.w * CELL} height={imageBox.h * CELL}
                  fill="rgba(56, 189, 248, 0.06)" stroke="#0284c7" strokeWidth={2} strokeDasharray="8 4" style={{ cursor: 'move' }}
                  onPointerDown={(e) => {
                    const p = toWorld(e);
                    begin(e, { kind: 'photo-move', dx: p.x - imageBox.x, dy: p.y - imageBox.y });
                  }} />
                {/* 사진이 캔버스보다 커도 손잡이는 캔버스 안에 보이게 둔다. 크기는 포인터 위치로 계산하므로 그대로 맞는다 */}
                <ResizeHandle color="#38bdf8"
                  x={clamp((imageBox.x + imageBox.w) * CELL, HANDLE_HIT / 2, VIEW_W - HANDLE_HIT / 2)}
                  y={clamp((imageBox.y + imageBox.h) * CELL, HANDLE_HIT / 2, VIEW_H - HANDLE_HIT / 2)}
                  onPointerDown={(e) => begin(e, { kind: 'photo-resize', start: imageBox, startX: toWorld(e).x })} />
              </g>
            )}

            {drawRect && (
              <g pointerEvents="none">
                <rect x={drawRect.x * CELL} y={drawRect.y * CELL} width={drawRect.w * CELL} height={drawRect.h * CELL}
                  rx={drawKind === 'standing-round' ? Math.min(drawRect.w, drawRect.h) * CELL / 2 : 0}
                  fill={gradeColor(activeGradeId)} fillOpacity={0.25} stroke={gradeColor(activeGradeId)} strokeWidth={1.5} strokeDasharray="4 3" />
                <text x={(drawRect.x + drawRect.w / 2) * CELL} y={drawRect.y * CELL - 5} textAnchor="middle" fontSize={10} fontWeight={800} fill="#1c1917">
                  {drawKind === 'table'
                    ? `테이블 ${Math.max(1, Math.round(drawRect.h / TABLE_PITCH))} × ${Math.max(1, Math.round(drawRect.w / TABLE_PITCH))}`
                    : drawKind.startsWith('standing')
                      ? `스탠딩 약 ${standingAuto({ rows: drawRect.h, seatsPerRow: drawRect.w, areaShape: drawKind === 'standing-round' ? 'ellipse' : 'rect' })}명`
                      : `${drawRect.h}열 × ${drawRect.w}석`}
                  {` · ${formatMeters(drawRect.w)} × ${formatMeters(drawRect.h)}`}
                </text>
              </g>
            )}
          </svg>
        </div>

        <aside className="lg:w-64 flex-shrink-0 border-t-2 lg:border-t-0 lg:border-l-2 border-stone-900 p-3 space-y-3 text-xs lg:max-h-[560px] lg:overflow-y-auto">
          {selectedSection ? (
            <>
              <div className="font-black text-stone-900 text-sm">선택한 구역</div>
              <div className="space-y-1">
                <span className="font-bold text-stone-600">형식</span>
                <div className="flex gap-1.5">
                  {(Object.keys(SECTION_KIND_LABEL) as SectionKind[]).map((kind) => (
                    <button key={kind} type="button" aria-pressed={selectedSection.kind === kind} onClick={() => changeKind(selectedSection, kind)}
                      className={`flex-1 py-1.5 rounded-lg border-2 font-black cursor-pointer ${
                        selectedSection.kind === kind ? 'bg-stone-900 text-white border-stone-900' : 'border-stone-300 hover:border-stone-900'
                      }`}>
                      {SECTION_KIND_LABEL[kind]}
                    </button>
                  ))}
                </div>
              </div>
              <label className="block space-y-1">
                <span className="font-bold text-stone-600">구역 이름</span>
                <input className={fieldClass} value={selectedSection.name}
                  onChange={(e) => editSection(selectedSection.id, { name: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span className="font-bold text-stone-600">등급</span>
                <select className={fieldClass} value={selectedSection.gradeId}
                  onChange={(e) => editSection(selectedSection.id, { gradeId: e.target.value })}>
                  {!grades.some((g) => g.id === selectedSection.gradeId) && <option value={selectedSection.gradeId}>등급 선택</option>}
                  {grades.map((g) => <option key={g.id} value={g.id}>{g.name || '이름 없음'}</option>)}
                </select>
              </label>

              {selectedSection.kind === 'seats' && (
                <>
                  <div className="grid grid-cols-2 gap-2">
                    {numberField('열 수', selectedSection.rows, (n) => editSection(selectedSection.id, { rows: clamp(n, 1, LIMITS.rows) }))}
                    {numberField('기준 열 좌석', selectedSection.seatsPerRow,
                      (n) => editSection(selectedSection.id, { seatsPerRow: clamp(n, 1, LIMITS.seatsPerRow) }))}
                  </div>
                  {rotateButtons(selectedSection.rotation, (rotation) => editSection(selectedSection.id, { rotation }))}
                  <div className="space-y-1.5">
                    <span className="font-bold text-stone-600">모양</span>
                    <div className="flex gap-1.5">
                      {(Object.keys(SEAT_SHAPES) as SeatShape[]).map((key) => {
                        const curved = selectedSection.curve !== 0;
                        const active = key === 'straight' ? !curved : key === 'fan' ? curved && selectedSection.fan : curved && !selectedSection.fan;
                        return (
                          <button key={key} type="button" aria-pressed={active} onClick={() => changeSeatShape(selectedSection, key)}
                            className={`flex-1 py-1.5 rounded-lg border-2 font-black cursor-pointer ${
                              active ? 'bg-stone-900 text-white border-stone-900' : 'border-stone-300 hover:border-stone-900'
                            }`}>
                            {SEAT_SHAPES[key].label}
                          </button>
                        );
                      })}
                    </div>
                    <label className="block space-y-1">
                      <span className="font-bold text-stone-600">
                        곡률 {selectedSection.curve}°{selectedSection.curve < 0 && ' (반대 방향)'}
                      </span>
                      <input type="range" min={-MAX_CURVE} max={MAX_CURVE} step={CURVE_STEP} value={selectedSection.curve}
                        onChange={(e) => editSection(selectedSection.id, { curve: Number(e.target.value) })}
                        className="w-full accent-stone-900" />
                    </label>
                    <button type="button" disabled={selectedSection.curve === 0}
                      onClick={() => editSection(selectedSection.id, { curve: -selectedSection.curve })} className={`w-full font-bold ${panelButton}`}>
                      <FlipVertical2 className="w-3.5 h-3.5" />
                      휘는 방향 뒤집기
                    </button>
                  </div>
                  <details className="rounded-lg border border-stone-200 open:pb-2">
                    <summary className="px-2 py-1.5 font-bold text-stone-700 cursor-pointer">
                      열별 좌석 수
                      {Object.keys(selectedSection.rowSeats).length > 0 && ` · ${Object.keys(selectedSection.rowSeats).length}개 열 직접 지정`}
                    </summary>
                    <p className="px-2 pb-1 text-stone-500">비워 두면 모양에 따라 자동으로 정해집니다.</p>
                    <ul className="px-2 space-y-1">
                      {Array.from({ length: selectedSection.rows }, (_, r) => (
                        <li key={r} className="flex items-center gap-2">
                          <span className="w-8 font-mono text-stone-500">{r + 1}열</span>
                          <input className={`${fieldClass} text-right`} inputMode="numeric" aria-label={`${r + 1}열 좌석 수`}
                            value={selectedSection.rowSeats[String(r)] ?? ''}
                            placeholder={String(rowSeatCount({ ...selectedSection, rowSeats: {} }, r))}
                            onChange={(e) => setRowSeats(selectedSection, r, e.target.value)} />
                        </li>
                      ))}
                    </ul>
                    {Object.keys(selectedSection.rowSeats).length > 0 && (
                      <button type="button" onClick={() => editSection(selectedSection.id, { rowSeats: {} })}
                        className="px-2 pt-1.5 font-bold text-stone-600 hover:text-stone-900 underline cursor-pointer">
                        모두 자동으로 되돌리기
                      </button>
                    )}
                  </details>
                </>
              )}

              {selectedSection.kind === 'standing' && (
                <>
                  <div className="space-y-1">
                    <span className="font-bold text-stone-600">모양</span>
                    <div className="flex gap-1.5">
                      {([['rect', '사각'], ['ellipse', '원형']] as const).map(([shape, label]) => (
                        <button key={shape} type="button" aria-pressed={selectedSection.areaShape === shape}
                          onClick={() => editSection(selectedSection.id, { areaShape: shape })}
                          className={`flex-1 py-1.5 rounded-lg border-2 font-black cursor-pointer ${
                            selectedSection.areaShape === shape ? 'bg-stone-900 text-white border-stone-900' : 'border-stone-300 hover:border-stone-900'
                          }`}>
                          {label}
                        </button>
                      ))}
                    </div>
                  </div>
                  <div className="grid grid-cols-2 gap-2">
                    {meterField('가로 (m)', selectedSection.seatsPerRow, (n) => editSection(selectedSection.id, { seatsPerRow: clamp(n, 2, W) }))}
                    {meterField('세로 (m)', selectedSection.rows, (n) => editSection(selectedSection.id, { rows: clamp(n, 2, H) }))}
                  </div>
                  {numberField('정원 (명)', selectedSection.capacity,
                    (n) => editSection(selectedSection.id, { capacity: clamp(n, 1, MAX_STANDING_CAPACITY) }))}
                  <button type="button" onClick={() => editSection(selectedSection.id, { capacity: standingAuto(selectedSection) })}
                    className="font-bold text-stone-600 hover:text-stone-900 underline cursor-pointer">
                    면적으로 다시 어림하기 (약 {standingAuto(selectedSection).toLocaleString()}명)
                  </button>
                  <p className="text-stone-500">스탠딩은 좌석 없이 정원만큼 판매합니다. 정원은 안전 기준에 맞게 직접 확인해 주세요.</p>
                  {rotateButtons(selectedSection.rotation, (rotation) => editSection(selectedSection.id, { rotation }))}
                </>
              )}

              {selectedSection.kind === 'table' && (
                <>
                  <div className="grid grid-cols-2 gap-2">
                    {numberField('테이블 줄', selectedSection.rows, (n) => editSection(selectedSection.id, { rows: clamp(n, 1, MAX_TABLES_PER_LINE) }))}
                    {numberField('줄당 테이블', selectedSection.seatsPerRow,
                      (n) => editSection(selectedSection.id, { seatsPerRow: clamp(n, 1, MAX_TABLES_PER_LINE) }))}
                  </div>
                  {numberField('테이블당 좌석', selectedSection.tableSeats,
                    (n) => editSection(selectedSection.id, { tableSeats: clamp(n, 1, MAX_TABLE_SEATS), removed: [], seatKinds: {} }))}
                  {rotateButtons(selectedSection.rotation, (rotation) => editSection(selectedSection.id, { rotation }))}
                </>
              )}

              {(() => {
                const box = boundsOf(selectedSection, seatPoints(selectedSection));
                const w = box.maxX - box.minX;
                const h = box.maxY - box.minY;
                const area = w * h * CELL_METERS * CELL_METERS * (selectedSection.kind === 'standing' && selectedSection.areaShape === 'ellipse' ? Math.PI / 4 : 1);
                return (
                  <div className="px-2 py-1.5 rounded-lg bg-sky-50 border border-sky-200 text-sky-900 font-bold">
                    크기 가로 {formatMeters(w)} × 세로 {formatMeters(h)}
                    {selectedSection.kind === 'standing' && ` · 면적 ${area.toFixed(1)}㎡`}
                  </div>
                );
              })()}
              <div className="font-mono text-stone-600">
                위치 ({selectedSection.x}, {selectedSection.y}) · {seatCount(selectedSection).toLocaleString()}
                {selectedSection.kind === 'standing' ? '명' : '석'}
              </div>
              {selectedSection.kind !== 'standing' && (
                <div className="text-stone-600">
                  {(Object.keys(SEAT_KINDS) as SeatKind[]).map((k) => `${SEAT_KINDS[k].label} ${seatKindCount(selectedSection, k)}`).join(' · ')}
                </div>
              )}
              {selectedSection.removed.length > 0 && (
                <button type="button" onClick={() => editSection(selectedSection.id, { removed: [] })}
                  className="font-bold text-stone-600 hover:text-stone-900 underline cursor-pointer">
                  빼 놓은 좌석 {selectedSection.removed.length}개 되살리기
                </button>
              )}
              <div className="flex gap-1.5 pt-1">
                <button type="button" onClick={duplicateSelected}
                  className="flex-1 flex items-center justify-center gap-1 py-1.5 rounded-lg border-2 border-stone-900 font-black hover:bg-stone-100 cursor-pointer">
                  <Copy className="w-3.5 h-3.5" />
                  복제
                </button>
                <button type="button" onClick={removeSelected}
                  className="flex-1 flex items-center justify-center gap-1 py-1.5 rounded-lg border-2 border-rose-700 text-rose-700 font-black hover:bg-rose-50 cursor-pointer">
                  <Trash2 className="w-3.5 h-3.5" />
                  삭제
                </button>
              </div>
            </>
          ) : selected === 'stage' ? (
            <>
              <div className="font-black text-stone-900 text-sm">무대</div>
              <div className="grid grid-cols-2 gap-1.5">
                {(Object.keys(STAGE_SHAPES) as StageShape[]).map((shape) => (
                  <button key={shape} type="button" aria-pressed={stage.shape === shape} onClick={() => changeStageShape(shape)}
                    title={STAGE_SHAPES[shape].desc}
                    className={`flex flex-col items-center gap-0.5 py-1.5 rounded-lg border-2 font-bold cursor-pointer ${
                      stage.shape === shape ? 'bg-stone-900 text-white border-stone-900' : 'border-stone-300 text-stone-800 hover:border-stone-900'
                    }`}>
                    <StageShapeIcon shape={shape} />
                    {STAGE_SHAPES[shape].label}
                  </button>
                ))}
              </div>
              <p className="text-stone-500">{STAGE_SHAPES[stage.shape].desc}</p>
              <label className="block space-y-1">
                <span className="font-bold text-stone-600">무대 글자</span>
                <input className={fieldClass} value={stage.label} maxLength={STAGE_LABEL_MAX} placeholder="STAGE"
                  onChange={(e) => editStage({ label: e.target.value })} />
              </label>
              <div className="grid grid-cols-2 gap-2">
                {meterField('가로 (m)', stage.w, (n) => editStage({ w: clamp(n, 2, W) }))}
                {meterField('세로 (m)', stage.h, (n) => editStage({ h: clamp(n, 1, H) }))}
              </div>
              {rotateButtons(stage.rotation, (rotation) => editStage({ rotation }))}
              <div className="font-mono text-stone-600">위치 ({stage.x}, {stage.y})</div>
            </>
          ) : (
            <>
              <button type="button" onClick={() => { setSelected('stage'); setTool('select'); }}
                className="w-full flex items-center justify-center gap-1.5 py-2 rounded-lg border-2 border-stone-900 font-black hover:bg-stone-100 cursor-pointer">
                <Theater className="w-4 h-4" />
                무대 설정 · {STAGE_SHAPES[stage.shape].label}
              </button>
              <p className="text-stone-500">
                축척: 한 칸 = {CELL_METERS * 100}cm · 캔버스 {formatMeters(W)} × {formatMeters(H)}. 구역이나 무대를 고르면 가로·세로 길이가 표시됩니다.
              </p>
              <div className="font-black text-stone-900 text-sm">구역 목록</div>
              {sections.length === 0 && <p className="text-stone-500">아직 구역이 없어요. '구역 그리기'로 캔버스에 끌어서 만들거나, 배치도 사진을 넣어 보세요.</p>}
              <ul className="space-y-1">
                {sections.map((section) => (
                  <li key={section.id}>
                    <button type="button" onClick={() => { setSelected(section.id); setTool('select'); }}
                      className="w-full flex items-center gap-2 px-2 py-1.5 rounded-lg hover:bg-stone-100 text-left cursor-pointer">
                      <span className="w-2.5 h-2.5 rounded-[2px] flex-shrink-0" style={{ background: gradeColor(section.gradeId) }} />
                      <span className="flex-1 min-w-0 truncate font-bold text-stone-800">{section.name || '이름 없는 구역'}</span>
                      <span className="text-[10px] text-stone-500">{SECTION_KIND_LABEL[section.kind]}</span>
                      <span className="font-mono text-stone-500">{seatCount(section)}</span>
                    </button>
                  </li>
                ))}
              </ul>
              <div className="pt-2 border-t border-stone-200 space-y-1.5 text-stone-600">
                <div className="flex items-center gap-1.5">
                  <span className="w-2.5 h-2.5 rounded-full bg-stone-700 ring-2 ring-stone-900 ring-inset flex items-center justify-center">
                    <span className="w-1 h-1 rounded-full bg-white" />
                  </span>
                  <Accessibility className="w-3.5 h-3.5" />
                  {SEAT_KINDS.wheelchair.label} {totals.wheelchair}
                </div>
                <div className="flex items-center gap-1.5">
                  <span className="w-2.5 h-2.5 rounded-[2px] bg-stone-400 border border-stone-900" />
                  {SEAT_KINDS.limited.label} {totals.limited}
                </div>
              </div>
            </>
          )}
        </aside>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 px-3 py-1.5 bg-stone-900 text-stone-300 text-[11px]">
        <span className="min-w-0">{toolHint}</span>
        <span className="font-mono flex-shrink-0">
          {cursor ? `X ${formatMeters(cursor.x)}  Y ${formatMeters(cursor.y)}` : 'X -  Y -'} · 1칸 {CELL_METERS * 100}cm · 구역 {sections.length} · 좌석 {totals.seats.toLocaleString()}
          {totals.standing > 0 && ` · 스탠딩 ${totals.standing.toLocaleString()}명`}
        </span>
      </div>
    </div>
  );
}
