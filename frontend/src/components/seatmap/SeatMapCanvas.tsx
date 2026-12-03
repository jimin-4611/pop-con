// [T-02] 좌석 배치도 캔버스. 칸 하나 = 좌석 한 자리, 좌석은 초안에서 계산한 값을 그린다.
import {
  type KeyboardEvent, type PointerEvent, type ReactNode, type RefObject, useEffect, useId, useLayoutEffect, useMemo, useRef, useState,
} from 'react';
import { formatSeatPrice } from '../ticketingSeat';
import {
  FACILITY_LABELS, facilityLabel, facilityOutline, floorOf, isShaped, floorOffset, floorRows, isTilted, newId, sectionLabel, sectionOutline, sectionPlacer, sectionRect,
  seatKey, shiftWithinFloor,
  type DerivedSeat, type FacilityType, type Rect, type SeatDerivation, type SeatKey, type SeatMapAction, type SeatMapDraft,
} from './model';
import { facilityColors } from './styles';

export type Tool = 'select' | 'paint' | 'remove' | 'facility' | 'erase';
export type Selection = { kind: 'section' | 'facility'; id: string } | null;

/** seat: 기울인 구역의 좌석을 화면에 보이는 자리로 찾았을 때 그 좌석 */
type Cell = { x: number; y: number; seat?: DerivedSeat };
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
  /** 편집하는 층 (0부터). 이 층만 고칠 수 있다 */
  floor: number;
  /** 아래층을 비쳐 보일 진하기 (0~1). 0이면 그리지 않는다. 위층은 언제나 그리지 않는다 */
  dim: number;
  /** 안내 줄 오른쪽에 둘 조작부 */
  extra?: ReactNode;
  /** 마우스 휠로 확대(1보다 큰 값)·축소(1보다 작은 값) */
  onZoom(factor: number): void;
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
  draft, derivation, tool, paintGradeId, facilityType, cell, numbers, grid, floor, dim, extra, selection, scrollRef, onSelect, onAction, onEndGroup, onZoom,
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

  // 격자의 세로 칸 = 층 도면 안의 줄 + top. 화면에는 편집하는 층 도면 한 장 크기만 보인다
  const rows = floorRows(draft);
  const top = floorOffset(draft, floor);
  const width = draft.columns * cell;
  const height = rows * cell;

  const seatsByKey = useMemo(() => {
    const map = new Map<SeatKey, DerivedSeat>();
    for (const seat of derivation.removed) map.set(seat.key, seat);
    for (const seat of derivation.seats) map.set(seat.key, seat);
    return map;
  }, [derivation]);

  // 기울인 구역은 차지한 칸과 보이는 자리가 다르다. 좌석은 보이는 자리에서만 잡히고, 차지한 칸은 빈칸처럼 다룬다
  const tiltedIds = useMemo(() => new Set(draft.sections.filter(isTilted).map(section => section.id)), [draft.sections]);
  const tiltedSeats = useMemo(() => {
    const placers = new Map(draft.sections.filter(isTilted).map(section => [section.id, sectionPlacer(section)]));
    return [...derivation.seats, ...derivation.removed].flatMap(seat => {
      const place = placers.get(seat.sectionId);
      return place && floorOf(draft, seat.y) === floor ? [{ seat, ...place(seat.x - 0.5, seat.y - 0.5) }] : [];
    });
  }, [draft, derivation, floor]);
  function seatAt(at: Cell) {
    if (at.seat) return at.seat;
    const seat = seatsByKey.get(seatKey(at.x, at.y));
    return seat && tiltedIds.has(seat.sectionId) ? undefined : seat;
  }

  const facilityAt = (at: Cell) => [...draft.facilities].reverse().find(facility => contains(facility, at));
  const sectionAt = (at: Cell) => {
    const seat = seatAt(at);
    if (seat) return draft.sections.find(section => section.id === seat.sectionId);
    return undefined;
  };
  function hitTest(at: Cell): Selection {
    const section = sectionAt(at);
    if (section) return { kind: 'section', id: section.id };
    const facility = facilityAt(at);
    if (facility) return { kind: 'facility', id: facility.id };
    const block = [...draft.sections].reverse().find(item => !isTilted(item) && contains(sectionRect(item), at));
    return block ? { kind: 'section', id: block.id } : null;
  }

  function describe(at: Cell | null) {
    if (!at) return toolHints[tool];
    const seat = seatAt(at);
    if (seat) return `${seat.name} · ${formatSeatPrice(seat.price)}${seat.removed ? ' · 빠진 좌석' : ''}`;
    const facility = facilityAt(at);
    if (facility) return `${facilityLabel(facility)} · ${facility.width}×${facility.height}칸`;
    return `빈 칸 (가로 ${at.x}, 세로 ${at.y - top})`;
  }

  function cellFrom(event: PointerEvent): Cell | null {
    const bounds = svg.current?.getBoundingClientRect();
    if (!bounds) return null;
    const x = Math.floor((event.clientX - bounds.left) / cell) + 1;
    const y = Math.floor((event.clientY - bounds.top) / cell) + 1;
    // 기울인 좌석 위라면 그 좌석이 실제로 차지한 칸으로 바꿔 돌려준다 (칠하기·빼기·고르기가 그 좌석에 닿게)
    const pointX = (event.clientX - bounds.left) / cell;
    const pointY = top + (event.clientY - bounds.top) / cell;
    let nearest: (typeof tiltedSeats)[number] | undefined;
    let reach = 0.6;
    for (const item of tiltedSeats) {
      const distance = Math.hypot(item.x - pointX, item.y - pointY);
      if (distance < reach) {
        nearest = item;
        reach = distance;
      }
    }
    if (nearest) return { x: nearest.seat.x, y: nearest.seat.y, seat: nearest.seat };
    return {
      x: Math.min(draft.columns, Math.max(1, x)),
      y: top + Math.min(rows, Math.max(1, y)),
    };
  }

  const nextGroup = () => `canvas-${(groups.current += 1)}`;

  function applyAt(cells: Cell[], current: Drag) {
    // 기울인 구역이 차지만 하고 있는 칸(좌석이 보이지 않는 칸)은 건드리지 않는다
    const keys = cells.filter(at => at.seat || !tiltedIds.has(seatsByKey.get(seatKey(at.x, at.y))?.sectionId ?? '')).map(at => seatKey(at.x, at.y));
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
    const spot = shiftWithinFloor(draft, rect, at.x - current.start.x, at.y - current.start.y);
    return { dx: spot.x - rect.x, dy: spot.y - rect.y };
  }

  // ---- 휠 버튼(가운데 버튼)을 누른 채 끌면 어느 도구에서든 화면을 옮긴다 ----
  const panning = useRef<{ clientX: number; clientY: number; left: number; top: number } | null>(null);
  const [isPanning, setIsPanning] = useState(false);
  function panStart(event: PointerEvent<HTMLDivElement>) {
    const scroller = scrollRef.current;
    if (event.button !== 1 || !scroller) return;
    event.preventDefault();
    event.currentTarget.setPointerCapture(event.pointerId);
    panning.current = { clientX: event.clientX, clientY: event.clientY, left: scroller.scrollLeft, top: scroller.scrollTop };
    setIsPanning(true);
  }
  function panMove(event: PointerEvent<HTMLDivElement>) {
    const from = panning.current;
    const scroller = scrollRef.current;
    if (!from || !scroller) return;
    scroller.scrollLeft = from.left - (event.clientX - from.clientX);
    scroller.scrollTop = from.top - (event.clientY - from.clientY);
  }
  function panEnd() {
    if (!panning.current) return;
    panning.current = null;
    setIsPanning(false);
  }

  // ---- 마우스 휠로 확대·축소. 마우스가 가리키던 곳이 그대로 그 자리에 남게 한다 ----
  const zoom = useRef(onZoom);
  useEffect(() => { zoom.current = onZoom; });
  const zoomedAt = useRef<{ clientX: number; clientY: number; fx: number; fy: number } | null>(null);
  useEffect(() => {
    const scroller = scrollRef.current;
    if (!scroller) return;
    // React의 onWheel은 기본 스크롤을 막을 수 없어 직접 건다. Shift+휠은 브라우저의 가로 스크롤로 남긴다
    function wheel(event: WheelEvent) {
      if (event.shiftKey || !event.deltaY) return;
      event.preventDefault();
      const bounds = svg.current?.getBoundingClientRect();
      if (bounds && bounds.width && bounds.height) {
        zoomedAt.current = {
          clientX: event.clientX, clientY: event.clientY,
          fx: (event.clientX - bounds.left) / bounds.width, fy: (event.clientY - bounds.top) / bounds.height,
        };
      }
      zoom.current(event.deltaY < 0 ? 1.1 : 1 / 1.1);
    }
    scroller.addEventListener('wheel', wheel, { passive: false });
    return () => scroller.removeEventListener('wheel', wheel);
  }, [scrollRef]);
  useLayoutEffect(() => {
    const at = zoomedAt.current;
    const scroller = scrollRef.current;
    const bounds = svg.current?.getBoundingClientRect();
    zoomedAt.current = null;
    if (!at || !scroller || !bounds) return;
    scroller.scrollLeft += bounds.left + at.fx * bounds.width - at.clientX;
    scroller.scrollTop += bounds.top + at.fy * bounds.height - at.clientY;
  }, [cell, scrollRef]);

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
    const seat = seatAt(at);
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
      // 기울인 좌석 사이는 칸을 따라 선을 그을 수 없으니 닿은 좌석만 처리한다
      applyAt(at.seat || current.last.seat ? [at] : lineCells(current.last, at).slice(1), current);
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
    // 층을 바꾸면 커서는 새 층의 첫 칸에서 다시 시작한다
    const onFloor = cursor && cursor.y > top && cursor.y <= top + rows ? cursor : null;
    const at = onFloor ?? { x: 1, y: top + 1 };
    if (step) {
      event.preventDefault();
      if (tool === 'select' && selection) {
        const action: SeatMapAction = selection.kind === 'section'
          ? { type: 'moveSection', id: selection.id, dx: step.x, dy: step.y }
          : { type: 'moveFacility', id: selection.id, dx: step.x, dy: step.y };
        onAction(action, `nudge-${selection.id}`);
        return;
      }
      const next = onFloor
        ? { x: Math.min(draft.columns, Math.max(1, at.x + step.x)), y: Math.min(top + rows, Math.max(top + 1, at.y + step.y)) }
        : at;
      setCursor(next);
      const scroller = scrollRef.current;
      if (scroller) {
        const left = (next.x - 1) * cell;
        const down = (next.y - top - 1) * cell;
        if (left < scroller.scrollLeft || left + cell > scroller.scrollLeft + scroller.clientWidth) scroller.scrollLeft = left - scroller.clientWidth / 2;
        if (down < scroller.scrollTop || down + cell > scroller.scrollTop + scroller.clientHeight) scroller.scrollTop = down - scroller.clientHeight / 2;
      }
      return;
    }
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      if (!onFloor) {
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
        const seat = seatAt(at);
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
  const movingKey = moving ? `${moving.kind}:${moving.id}:${moving.dx}:${moving.dy}` : '';

  const seatLayer = useMemo(() => {
    const bySection = new Map<string, DerivedSeat[]>();
    for (const seat of [...derivation.seats, ...derivation.removed]) {
      const list = bySection.get(seat.sectionId) ?? [];
      list.push(seat);
      bySection.set(seat.sectionId, list);
    }
    const side = cell - gap * 2;
    return new Map(draft.sections.map(section => {
      const place = sectionPlacer(section);
      return [section.id, (
        <g key={section.id} transform={offsetFor('section', section.id)}>
          {(bySection.get(section.id) ?? []).map(seat => {
            const at = place(seat.x - 0.5, seat.y - 0.5);
            const centerX = at.x * cell;
            const centerY = at.y * cell;
            const turn = at.angle ? `rotate(${at.angle} ${centerX} ${centerY})` : undefined;
            return seat.removed
              ? <rect key={seat.key} transform={turn} x={centerX - side / 2} y={centerY - side / 2} width={side} height={side}
                rx={cell * 0.2} fill="none" stroke="#d6d3d1" strokeWidth={1} strokeDasharray={cell >= 8 ? '2 2' : undefined} />
              : <g key={seat.key}>
                <rect transform={turn} x={centerX - side / 2} y={centerY - side / 2} width={side} height={side}
                  rx={cell * 0.2} fill={gradeColors.get(seat.gradeId) ?? '#a8a29e'} />
                {showNumbers && <text x={centerX} y={centerY} dy="0.35em" textAnchor="middle"
                  fontSize={Math.min(11, cell * 0.42)} fontWeight={700} fill="#ffffff">{seat.number}</text>}
              </g>;
          })}
        </g>
      )] as const;
    }));
  }, [derivation, draft.sections, gradeColors, cell, gap, showNumbers, movingKey]);

  const selectedRect = selection?.kind === 'section'
    ? (() => { const section = draft.sections.find(item => item.id === selection.id); return section && sectionRect(section); })()
    : selection?.kind === 'facility' ? draft.facilities.find(item => item.id === selection.id) : undefined;
  const selectedFacility = selection?.kind === 'facility' ? draft.facilities.find(item => item.id === selection.id) : undefined;
  const drawRect = preview && !('dx' in preview) ? preview : null;
  const marker = cursor && cursor.y > top && cursor.y <= top + rows ? cursor : null;
  // 편집하는 층을 맨 위에 그린다. 그보다 아래층만 흐리게 깔고(진하기가 0이면 그리지 않는다), 위층은 그리지 않는다
  const drawn = [...Array.from({ length: floor }, (_, index) => index).filter(() => dim > 0), floor];
  const lifted = (index: number) => `translate(0 ${-floorOffset(draft, index) * cell})`;

  return (
    <div className="flex h-full min-h-0 flex-col">
      <div className="flex h-10 shrink-0 items-center gap-3 border-b border-stone-200 bg-white px-4 text-sm text-stone-700">
        <p id={infoId} aria-live="polite" className="min-w-0 flex-1 truncate">
          {describe(marker ?? hover)}
          {anchor && ' · 시설 시작점을 정했어요. 끝 칸에서 Enter를 눌러 주세요.'}
        </p>
        {extra}
      </div>
      <div ref={scrollRef} tabIndex={0} role="application" aria-describedby={infoId}
        aria-label="좌석 배치도. 방향키로 칸을 옮기고 Enter로 적용해요. 선택·이동 도구에서는 방향키로 고른 구역을 옮겨요."
        onKeyDown={keyDown} onBlur={() => setAnchor(null)}
        onPointerDown={panStart} onPointerMove={panMove} onPointerUp={panEnd} onPointerCancel={panEnd}
        onMouseDown={event => { if (event.button === 1) event.preventDefault(); }}
        className={`relative flex min-h-0 flex-1 overflow-auto bg-stone-100 px-6 pt-6 pb-28 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-amber-600 ${isPanning ? 'cursor-grabbing' : ''}`}>
        <svg ref={svg} width={width} height={height} viewBox={`0 0 ${width} ${height}`}
          style={{ touchAction: 'none' }} className={`m-auto block shrink-0 select-none ${isPanning ? 'cursor-grabbing' : tool === 'select' ? 'cursor-grab' : 'cursor-crosshair'}`}
          onPointerDown={pointerDown} onPointerMove={pointerMove} onPointerUp={pointerUp} onPointerCancel={pointerUp}
          onPointerLeave={() => { if (!drag.current) setHover(null); }}>
          <defs>
            <pattern id={gridId} width={cell} height={cell} patternUnits="userSpaceOnUse">
              <path d={`M ${cell} 0 L 0 0 0 ${cell}`} fill="none" stroke="#f0eeec" strokeWidth={0.75} />
            </pattern>
          </defs>
          <rect width={width} height={height} fill="#ffffff" />
          {grid && cell >= 6 && <rect width={width} height={height} fill={`url(#${gridId})`} />}

          {drawn.map(index => (
          <g key={index} transform={lifted(index)} opacity={index === floor ? 1 : dim}>
          {draft.facilities.filter(facility => floorOf(draft, facility.y) === index).map(facility => {
            const color = facilityColors[facility.type];
            const label = facilityLabel(facility);
            const fontSize = Math.max(8, Math.min(13, cell * 0.7));
            const fits = facility.width * cell > label.length * fontSize * 0.6 || facility.width * cell >= 28;
            return (
              <g key={facility.id} transform={offsetFor('facility', facility.id)}>
                {isShaped(facility)
                  ? <polygon points={facilityOutline(facility).map(point => `${point.x * cell},${point.y * cell}`).join(' ')}
                    fill={color.fill} stroke={color.stroke} strokeWidth={1} strokeLinejoin="round" />
                  : <rect x={(facility.x - 1) * cell + gap} y={(facility.y - 1) * cell + gap}
                    width={facility.width * cell - gap * 2} height={facility.height * cell - gap * 2}
                    rx={Math.min(6, cell * 0.3)} fill={color.fill} stroke={color.stroke} strokeWidth={1} />}
                {fits && facility.height * cell >= fontSize && (
                  <text x={(facility.x - 1 + facility.width / 2) * cell} y={(facility.y - 1 + facility.height / 2) * cell} dy="0.35em"
                    textAnchor="middle" fontSize={fontSize} fontWeight={700} fill={color.text}>
                    {label.length * fontSize * 0.6 > facility.width * cell ? `${label.slice(0, Math.max(1, Math.floor(facility.width * cell / (fontSize * 0.9))))}…` : label}
                  </text>
                )}
              </g>
            );
          })}

          {draft.sections.filter(section => floorOf(draft, section.y) === index).map(section => seatLayer.get(section.id))}

          {index === floor && cell >= 6 && draft.sections.filter(section => floorOf(draft, section.y) === index).map(section => {
            const rect = sectionRect(section);
            const selected = selection?.kind === 'section' && selection.id === section.id;
            return (
              <g key={section.id} transform={offsetFor('section', section.id)} pointerEvents="none">
                {isTilted(section) ? (
                  <>
                    {/* 고른 기울인 구역은 실제로 차지한 칸도 옅게 보여 준다 */}
                    {selected && <rect x={(rect.x - 1) * cell} y={(rect.y - 1) * cell} width={rect.width * cell} height={rect.height * cell}
                      fill="none" stroke="#93c5fd" strokeWidth={1} strokeDasharray="2 4" />}
                    <polygon points={sectionOutline(section).map(point => `${point.x * cell},${point.y * cell}`).join(' ')}
                      fill={selected ? '#2563eb' : 'none'} fillOpacity={0.06} stroke={selected ? '#2563eb' : '#a8a29e'} strokeWidth={selected ? 2 : 0.75}
                      strokeDasharray={selected ? undefined : '3 3'} strokeLinejoin="round" />
                  </>
                ) : (
                <rect x={(rect.x - 1) * cell - 1} y={(rect.y - 1) * cell - 1} width={rect.width * cell + 2} height={rect.height * cell + 2}
                  fill={selected ? '#2563eb' : 'none'} fillOpacity={0.06} stroke={selected ? '#2563eb' : '#a8a29e'} strokeWidth={selected ? 2 : 0.75}
                  strokeDasharray={selected ? undefined : '3 3'} rx={3} />
                )}
                {cell >= 8 && (
                  <text x={(isTilted(section) ? sectionOutline(section)[0].x : rect.x - 1) * cell}
                    y={(isTilted(section) ? sectionOutline(section)[0].y : rect.y - 1) * cell - 3} fontSize={Math.min(12, Math.max(9, cell * 0.7))}
                    fontWeight={700} fill={selected ? '#1d4ed8' : '#57534e'}
                    stroke="#ffffff" strokeWidth={3} strokeLinejoin="round" paintOrder="stroke">{sectionLabel(section)}</text>
                )}
              </g>
            );
          })}

          </g>
          ))}

          <g transform={lifted(floor)}>
          {selectedFacility && isShaped(selectedFacility) && (
            <polygon transform={offsetFor('facility', selectedFacility.id)} pointerEvents="none"
              points={facilityOutline(selectedFacility).map(point => `${point.x * cell},${point.y * cell}`).join(' ')}
              fill="none" stroke="#2563eb" strokeWidth={2} strokeLinejoin="round" />
          )}
          {selectedRect && selection?.kind === 'facility' && (
            <rect transform={offsetFor('facility', selection.id)} pointerEvents="none"
              strokeDasharray={selectedFacility && isShaped(selectedFacility) ? '4 3' : undefined}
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
          </g>
        </svg>
      </div>
    </div>
  );
}
