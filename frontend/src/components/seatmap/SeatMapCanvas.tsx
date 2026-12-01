// [T-02] 좌석 배치도 캔버스. 칸 하나 = 좌석 한 자리, 좌석은 초안에서 계산한 값을 그린다.
import { useId, useMemo, useRef, useState, type KeyboardEvent, type PointerEvent, type RefObject } from 'react';
import { formatSeatPrice } from '../ticketingSeat';
import {
  FACILITY_LABELS, facilityLabel, newId, sectionLabel, sectionRect, seatKey, shiftWithinGrid,
  type DerivedSeat, type FacilityType, type Rect, type SeatDerivation, type SeatKey, type SeatMapAction, type SeatMapDraft,
} from './model';
import { facilityColors } from './styles';

export type Tool = 'select' | 'paint' | 'remove' | 'facility' | 'erase';
export type Selection = { kind: 'section' | 'facility'; id: string } | null;

type Cell = { x: number; y: number };
type Drag =
  | { mode: 'move'; kind: 'section' | 'facility'; id: string; start: Cell; dx: number; dy: number }
  | { mode: 'paint' | 'erase'; group: string; last: Cell }
  | { mode: 'remove'; group: string; last: Cell; removed: boolean }
  | { mode: 'draw'; start: Cell; current: Cell }
  | { mode: 'pan'; clientX: number; clientY: number; left: number; top: number };

interface Props {
  draft: SeatMapDraft;
  derivation: SeatDerivation;
  tool: Tool;
  paintGradeId: string;
  facilityType: FacilityType;
  cell: number;
  /** 좌석 번호를 적을지 (칸이 작으면 켜도 적지 않는다) */
  numbers: boolean;
  /** 격자선을 그릴지 */
  grid: boolean;
  selection: Selection;
  scrollRef: RefObject<HTMLDivElement | null>;
  onSelect(selection: Selection): void;
  onAction(action: SeatMapAction, group?: string): void;
  onEndGroup(): void;
}

function lineCells(from: Cell, to: Cell): Cell[] {
  const cells: Cell[] = [];
  let { x, y } = from;
  const dx = Math.abs(to.x - from.x);
  const dy = -Math.abs(to.y - from.y);
  const sx = from.x < to.x ? 1 : -1;
  const sy = from.y < to.y ? 1 : -1;
  let error = dx + dy;
  for (;;) {
    cells.push({ x, y });
    if (x === to.x && y === to.y) return cells;
    const double = 2 * error;
    if (double >= dy) { error += dy; x += sx; }
    if (double <= dx) { error += dx; y += sy; }
  }
}

const rectOf = (a: Cell, b: Cell): Rect => ({
  x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), width: Math.abs(a.x - b.x) + 1, height: Math.abs(a.y - b.y) + 1,
});
const contains = (rect: Rect, { x, y }: Cell) => x >= rect.x && y >= rect.y && x < rect.x + rect.width && y < rect.y + rect.height;

const toolHints: Record<Tool, string> = {
  select: '구역이나 시설을 끌어서 옮겨요. 빈 곳을 끌면 화면이 움직여요.',
  paint: '좌석을 누르거나 끌어서 등급을 칠해요.',
  remove: '좌석을 누르거나 끌어서 빼요. 빠진 좌석을 누르면 되살아나요.',
  facility: '빈 곳을 끌어서 시설을 그려요.',
  erase: '시설을 누르면 지워져요.',
};

export function SeatMapCanvas({
  draft, derivation, tool, paintGradeId, facilityType, cell, numbers, grid, selection, scrollRef, onSelect, onAction, onEndGroup,
}: Props) {
  const gridId = `seat-grid${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`;
  const infoId = useId();
  const svg = useRef<SVGSVGElement>(null);
  const drag = useRef<Drag | null>(null);
  const groups = useRef(0);
  const [preview, setPreview] = useState<{ kind: 'section' | 'facility'; id: string; dx: number; dy: number } | Rect | null>(null);
  const [hover, setHover] = useState<Cell | null>(null);
  const [cursor, setCursor] = useState<Cell | null>(null);
  const [anchor, setAnchor] = useState<Cell | null>(null);

  const width = draft.columns * cell;
  const height = draft.rows * cell;

  const seatsByKey = useMemo(() => {
    const map = new Map<SeatKey, DerivedSeat>();
    for (const seat of derivation.removed) map.set(seat.key, seat);
    for (const seat of derivation.seats) map.set(seat.key, seat);
    return map;
  }, [derivation]);

  const facilityAt = (at: Cell) => [...draft.facilities].reverse().find(facility => contains(facility, at));
  const sectionAt = (at: Cell) => {
    const seat = seatsByKey.get(seatKey(at.x, at.y));
    if (seat) return draft.sections.find(section => section.id === seat.sectionId);
    return undefined;
  };
  function hitTest(at: Cell): Selection {
    const section = sectionAt(at);
    if (section) return { kind: 'section', id: section.id };
    const facility = facilityAt(at);
    if (facility) return { kind: 'facility', id: facility.id };
    const block = [...draft.sections].reverse().find(item => contains(sectionRect(item), at));
    return block ? { kind: 'section', id: block.id } : null;
  }

  function describe(at: Cell | null) {
    if (!at) return toolHints[tool];
    const seat = seatsByKey.get(seatKey(at.x, at.y));
    if (seat) return `${seat.name} · ${formatSeatPrice(seat.price)}${seat.removed ? ' · 빠진 좌석' : ''}`;
    const facility = facilityAt(at);
    if (facility) return `${facilityLabel(facility)} · ${facility.width}×${facility.height}칸`;
    return `빈 칸 (가로 ${at.x}, 세로 ${at.y})`;
  }

  function cellFrom(event: PointerEvent): Cell | null {
    const bounds = svg.current?.getBoundingClientRect();
    if (!bounds) return null;
    const x = Math.floor((event.clientX - bounds.left) / cell) + 1;
    const y = Math.floor((event.clientY - bounds.top) / cell) + 1;
    return {
      x: Math.min(draft.columns, Math.max(1, x)),
      y: Math.min(draft.rows, Math.max(1, y)),
    };
  }

  const nextGroup = () => `canvas-${(groups.current += 1)}`;

  function applyAt(cells: Cell[], current: Drag) {
    const keys = cells.map(at => seatKey(at.x, at.y));
    if (current.mode === 'paint') onAction({ type: 'paintSeats', keys, gradeId: paintGradeId }, current.group);
    if (current.mode === 'remove') onAction({ type: 'setSeatsRemoved', keys, removed: current.removed }, current.group);
    if (current.mode === 'erase') {
      for (const at of cells) {
        const facility = facilityAt(at);
        if (facility) onAction({ type: 'deleteFacility', id: facility.id }, current.group);
      }
    }
  }

  function addFacility(rect: Rect) {
    const id = newId('f', draft.facilities);
    onAction({ type: 'addFacility', facility: { id, type: facilityType, name: FACILITY_LABELS[facilityType], ...rect } });
    onSelect({ kind: 'facility', id });
  }

  function movedOffset(current: Extract<Drag, { mode: 'move' }>, at: Cell) {
    const item = current.kind === 'section'
      ? draft.sections.find(section => section.id === current.id)
      : draft.facilities.find(facility => facility.id === current.id);
    if (!item) return { dx: 0, dy: 0 };
    const rect = current.kind === 'section' ? sectionRect(item as SeatMapDraft['sections'][number]) : item as Rect;
    const spot = shiftWithinGrid(rect, at.x - current.start.x, at.y - current.start.y, draft.columns, draft.rows);
    return { dx: spot.x - rect.x, dy: spot.y - rect.y };
  }

  function pointerDown(event: PointerEvent<SVGSVGElement>) {
    if (event.button !== 0) return;
    const at = cellFrom(event);
    if (!at) return;
    event.currentTarget.setPointerCapture(event.pointerId);
    setCursor(null);
    if (tool === 'select') {
      const hit = hitTest(at);
      onSelect(hit);
      const scroller = scrollRef.current;
      drag.current = hit
        ? { mode: 'move', kind: hit.kind, id: hit.id, start: at, dx: 0, dy: 0 }
        : { mode: 'pan', clientX: event.clientX, clientY: event.clientY, left: scroller?.scrollLeft ?? 0, top: scroller?.scrollTop ?? 0 };
      return;
    }
    if (tool === 'facility') {
      drag.current = { mode: 'draw', start: at, current: at };
      setPreview(rectOf(at, at));
      return;
    }
    const seat = seatsByKey.get(seatKey(at.x, at.y));
    const current: Drag = tool === 'remove'
      ? { mode: 'remove', group: nextGroup(), last: at, removed: !seat?.removed }
      : { mode: tool, group: nextGroup(), last: at };
    drag.current = current;
    applyAt([at], current);
  }

  function pointerMove(event: PointerEvent<SVGSVGElement>) {
    const at = cellFrom(event);
    const current = drag.current;
    if (current?.mode === 'pan') {
      const scroller = scrollRef.current;
      if (scroller) {
        scroller.scrollLeft = current.left - (event.clientX - current.clientX);
        scroller.scrollTop = current.top - (event.clientY - current.clientY);
      }
      return;
    }
    if (!at) return;
    if (!hover || hover.x !== at.x || hover.y !== at.y) setHover(at);
    if (!current) return;
    if (current.mode === 'move') {
      const offset = movedOffset(current, at);
      if (offset.dx !== current.dx || offset.dy !== current.dy) {
        current.dx = offset.dx;
        current.dy = offset.dy;
        setPreview({ kind: current.kind, id: current.id, ...offset });
      }
    } else if (current.mode === 'draw') {
      if (current.current.x !== at.x || current.current.y !== at.y) {
        current.current = at;
        setPreview(rectOf(current.start, at));
      }
    } else if (current.last.x !== at.x || current.last.y !== at.y) {
      applyAt(lineCells(current.last, at).slice(1), current);
      current.last = at;
    }
  }

  function pointerUp() {
    const current = drag.current;
    drag.current = null;
    setPreview(null);
    if (!current) return;
    if (current.mode === 'move' && (current.dx || current.dy)) {
      onAction(current.kind === 'section'
        ? { type: 'moveSection', id: current.id, dx: current.dx, dy: current.dy }
        : { type: 'moveFacility', id: current.id, dx: current.dx, dy: current.dy });
    } else if (current.mode === 'draw') {
      addFacility(rectOf(current.start, current.current));
    } else if (current.mode === 'paint' || current.mode === 'remove' || current.mode === 'erase') {
      onEndGroup();
    }
  }

  function keyDown(event: KeyboardEvent<HTMLDivElement>) {
    const arrows: Record<string, Cell> = { ArrowLeft: { x: -1, y: 0 }, ArrowRight: { x: 1, y: 0 }, ArrowUp: { x: 0, y: -1 }, ArrowDown: { x: 0, y: 1 } };
    const step = arrows[event.key];
    const at = cursor ?? { x: 1, y: 1 };
    if (step) {
      event.preventDefault();
      if (tool === 'select' && selection) {
        const action: SeatMapAction = selection.kind === 'section'
          ? { type: 'moveSection', id: selection.id, dx: step.x, dy: step.y }
          : { type: 'moveFacility', id: selection.id, dx: step.x, dy: step.y };
        onAction(action, `nudge-${selection.id}`);
        return;
      }
      const next = cursor
        ? { x: Math.min(draft.columns, Math.max(1, at.x + step.x)), y: Math.min(draft.rows, Math.max(1, at.y + step.y)) }
        : at;
      setCursor(next);
      const scroller = scrollRef.current;
      if (scroller) {
        const left = (next.x - 1) * cell;
        const top = (next.y - 1) * cell;
        if (left < scroller.scrollLeft || left + cell > scroller.scrollLeft + scroller.clientWidth) scroller.scrollLeft = left - scroller.clientWidth / 2;
        if (top < scroller.scrollTop || top + cell > scroller.scrollTop + scroller.clientHeight) scroller.scrollTop = top - scroller.clientHeight / 2;
      }
      return;
    }
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      if (!cursor) {
        setCursor(at);
        return;
      }
      if (tool === 'select') onSelect(hitTest(at));
      else if (tool === 'facility') {
        if (!anchor) setAnchor(at);
        else {
          addFacility(rectOf(anchor, at));
          setAnchor(null);
        }
      } else {
        const seat = seatsByKey.get(seatKey(at.x, at.y));
        const current: Drag = tool === 'remove'
          ? { mode: 'remove', group: nextGroup(), last: at, removed: !seat?.removed }
          : { mode: tool, group: nextGroup(), last: at };
        applyAt([at], current);
        onEndGroup();
      }
      return;
    }
    if (event.key === 'Escape') {
      if (anchor) setAnchor(null);
      else onSelect(null);
      return;
    }
    if ((event.key === 'Delete' || event.key === 'Backspace') && selection) {
      event.preventDefault();
      onAction(selection.kind === 'section' ? { type: 'deleteSection', id: selection.id } : { type: 'deleteFacility', id: selection.id });
      onSelect(null);
    }
  }

  const gradeColors = useMemo(() => new Map(draft.grades.map(grade => [grade.id, grade.color])), [draft.grades]);
  const moving = preview && 'dx' in preview ? preview : null;
  const offsetFor = (kind: 'section' | 'facility', id: string) =>
    moving && moving.kind === kind && moving.id === id ? `translate(${moving.dx * cell} ${moving.dy * cell})` : undefined;
  const gap = cell >= 8 ? 1 : 0.5;
  const showNumbers = numbers && cell >= 14;
  const radius = cell / 2 - gap;
  const movingKey = moving ? `${moving.kind}:${moving.id}:${moving.dx}:${moving.dy}` : '';

  const seatLayer = useMemo(() => {
    const bySection = new Map<string, DerivedSeat[]>();
    for (const seat of [...derivation.seats, ...derivation.removed]) {
      const list = bySection.get(seat.sectionId) ?? [];
      list.push(seat);
      bySection.set(seat.sectionId, list);
    }
    return draft.sections.map(section => (
      <g key={section.id} transform={offsetFor('section', section.id)}>
        {(bySection.get(section.id) ?? []).map(seat => (seat.removed
          ? <circle key={seat.key} cx={(seat.x - 0.5) * cell} cy={(seat.y - 0.5) * cell} r={radius}
            fill="none" stroke="#d6d3d1" strokeWidth={1} strokeDasharray={cell >= 8 ? '2 2' : undefined} />
          : <g key={seat.key}>
            <circle cx={(seat.x - 0.5) * cell} cy={(seat.y - 0.5) * cell} r={radius} fill={gradeColors.get(seat.gradeId) ?? '#a8a29e'} />
            {showNumbers && <text x={(seat.x - 0.5) * cell} y={(seat.y - 0.5) * cell} dy="0.35em" textAnchor="middle"
              fontSize={Math.min(11, cell * 0.42)} fontWeight={700} fill="#ffffff">{seat.number}</text>}
          </g>))}
      </g>
    ));
  }, [derivation, draft.sections, gradeColors, cell, radius, showNumbers, movingKey]);

  const selectedRect = selection?.kind === 'section'
    ? (() => { const section = draft.sections.find(item => item.id === selection.id); return section && sectionRect(section); })()
    : selection?.kind === 'facility' ? draft.facilities.find(item => item.id === selection.id) : undefined;
  const drawRect = preview && !('dx' in preview) ? preview : null;
  const marker = cursor ?? null;

  return (
    <div className="flex h-full min-h-0 flex-col">
      <p id={infoId} aria-live="polite" className="h-10 shrink-0 truncate border-b border-stone-200 bg-white px-4 text-sm leading-10 text-stone-700">
        {describe(cursor ?? hover)}
        {anchor && ' · 시설 시작점을 정했어요. 끝 칸에서 Enter를 눌러 주세요.'}
      </p>
      <div ref={scrollRef} tabIndex={0} role="application" aria-describedby={infoId}
        aria-label="좌석 배치도. 방향키로 칸을 옮기고 Enter로 적용해요. 선택·이동 도구에서는 방향키로 고른 구역을 옮겨요."
        onKeyDown={keyDown} onBlur={() => setAnchor(null)}
        className="relative flex min-h-0 flex-1 overflow-auto bg-stone-100 px-6 pt-6 pb-28 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-amber-600">
        <svg ref={svg} width={width} height={height} viewBox={`0 0 ${width} ${height}`}
          style={{ touchAction: 'none' }} className={`m-auto block shrink-0 select-none ${tool === 'select' ? 'cursor-grab' : 'cursor-crosshair'}`}
          onPointerDown={pointerDown} onPointerMove={pointerMove} onPointerUp={pointerUp} onPointerCancel={pointerUp}
          onPointerLeave={() => { if (!drag.current) setHover(null); }}>
          <defs>
            <pattern id={gridId} width={cell} height={cell} patternUnits="userSpaceOnUse">
              <path d={`M ${cell} 0 L 0 0 0 ${cell}`} fill="none" stroke="#f0eeec" strokeWidth={0.75} />
            </pattern>
          </defs>
          <rect width={width} height={height} fill="#ffffff" />
          {grid && cell >= 6 && <rect width={width} height={height} fill={`url(#${gridId})`} />}

          {draft.facilities.map(facility => {
            const color = facilityColors[facility.type];
            const label = facilityLabel(facility);
            const fontSize = Math.max(8, Math.min(13, cell * 0.7));
            const fits = facility.width * cell > label.length * fontSize * 0.6 || facility.width * cell >= 28;
            return (
              <g key={facility.id} transform={offsetFor('facility', facility.id)}>
                <rect x={(facility.x - 1) * cell + gap} y={(facility.y - 1) * cell + gap}
                  width={facility.width * cell - gap * 2} height={facility.height * cell - gap * 2}
                  rx={Math.min(6, cell * 0.3)} fill={color.fill} stroke={color.stroke} strokeWidth={1} />
                {fits && facility.height * cell >= fontSize && (
                  <text x={(facility.x - 1 + facility.width / 2) * cell} y={(facility.y - 1 + facility.height / 2) * cell} dy="0.35em"
                    textAnchor="middle" fontSize={fontSize} fontWeight={700} fill={color.text}>
                    {label.length * fontSize * 0.6 > facility.width * cell ? `${label.slice(0, Math.max(1, Math.floor(facility.width * cell / (fontSize * 0.9))))}…` : label}
                  </text>
                )}
              </g>
            );
          })}

          {seatLayer}

          {cell >= 6 && draft.sections.map(section => {
            const rect = sectionRect(section);
            const selected = selection?.kind === 'section' && selection.id === section.id;
            return (
              <g key={section.id} transform={offsetFor('section', section.id)} pointerEvents="none">
                <rect x={(rect.x - 1) * cell - 1} y={(rect.y - 1) * cell - 1} width={rect.width * cell + 2} height={rect.height * cell + 2}
                  fill={selected ? '#2563eb' : 'none'} fillOpacity={0.06} stroke={selected ? '#2563eb' : '#a8a29e'} strokeWidth={selected ? 2 : 0.75}
                  strokeDasharray={selected ? undefined : '3 3'} rx={3} />
                {cell >= 8 && (
                  <text x={(rect.x - 1) * cell} y={(rect.y - 1) * cell - 3} fontSize={Math.min(12, Math.max(9, cell * 0.7))}
                    fontWeight={700} fill={selected ? '#1d4ed8' : '#57534e'}>{sectionLabel(section)}</text>
                )}
              </g>
            );
          })}

          {selectedRect && selection?.kind === 'facility' && (
            <rect transform={offsetFor('facility', selection.id)} pointerEvents="none"
              x={(selectedRect.x - 1) * cell - 1} y={(selectedRect.y - 1) * cell - 1}
              width={selectedRect.width * cell + 2} height={selectedRect.height * cell + 2}
              fill="none" stroke="#2563eb" strokeWidth={2} rx={4} />
          )}
          {drawRect && (
            <rect pointerEvents="none" x={(drawRect.x - 1) * cell} y={(drawRect.y - 1) * cell}
              width={drawRect.width * cell} height={drawRect.height * cell}
              fill={facilityColors[facilityType].fill} fillOpacity={0.5} stroke="#1c1917" strokeDasharray="4 3" />
          )}
          {anchor && marker && (() => {
            const rect = rectOf(anchor, marker);
            return <rect pointerEvents="none" x={(rect.x - 1) * cell} y={(rect.y - 1) * cell} width={rect.width * cell} height={rect.height * cell}
              fill={facilityColors[facilityType].fill} fillOpacity={0.4} stroke="#1c1917" strokeDasharray="4 3" />;
          })()}
          {marker && (
            <rect pointerEvents="none" x={(marker.x - 1) * cell} y={(marker.y - 1) * cell} width={cell} height={cell}
              fill="none" stroke="#d97706" strokeWidth={2} />
          )}
        </svg>
      </div>
    </div>
  );
}
