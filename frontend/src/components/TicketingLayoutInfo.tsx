import { lazy, memo, Suspense, useMemo, useState, type CSSProperties, type ReactNode } from 'react';
import type { TicketingLayout } from '../api/ticketing';
import { formatSeatPrice } from './ticketingSeat';
import { priceTierClass, seatPalette, tilePalette } from './ticketingMapPalette';
import { TicketingMapViewport } from './TicketingMapViewport';
import { deriveSeats, facilityOutline, isShaped, parseDraft, tiltedSeatPlaces, type SeatDerivation, type SeatMapDraft, type SeatPlace } from './seatmap/model';

// [T-02] 3D 미리보기는 눌렀을 때만 내려받는다
const SeatMap3DPreview = lazy(() => import('./seatmap/SeatMap3DPreview').then(module => ({ default: module.SeatMap3DPreview })));

const roomyCell = { width: 76, height: 44 };
const compactCell = { width: 20, height: 20 };
/** [T-02] 이보다 좌석이 많으면 좌석 번호만 보이는 촘촘한 배치도로 그린다 */
const compactSeatCount = 120;
const countLabel = (count: number) => `${count.toLocaleString('ko-KR')}석`;

const facilityLabels: Record<string, string> = {
  STAGE: '무대', WALL: '가벽', ENTRANCE: '입구', EXIT: '출구',
  PATH: '통로', STAIRS: '계단', PATH_ARROW_R: '→', PATH_ARROW_D: '↓', PATH_ARROW_L: '←', PATH_ARROW_U: '↑',
  QUEUE: '대기선', BOOTH_MERCH: 'MD', BOOTH_PHOTO: '포토존', BOOTH_KIOSK: '발권기',
  CAFE_TABLE: '카페 테이블', BOOTH_GACHA: '가챠', RESTROOM: '화장실', CONSOLE: '콘솔',
};

function seatNumber(name: string) {
  return name.match(/(\d+)번$/)?.[1] ?? name.trim().split(/\s+/).at(-1)?.slice(0, 3) ?? '';
}

type Seat = TicketingLayout['seats'][number];

/** 좌석마다 바뀌지 않는 표시 값. 배치도(layout)가 같으면 다시 계산하지 않는다 (좌석 수천 개를 자주 다시 그리므로) */
interface SeatView {
  seat: Seat;
  price: string;
  number: string;
  tierClass: string;
  paletteClass: string;
  style: CSSProperties;
  /** 기울인 구역의 좌석이면 격자 칸 대신 여기에 그린다 */
  place?: SeatPlace;
}

/** 편집기 상태와 거기서 다시 계산한 좌석. 3D 미리보기와 기울인 구역 그리기에 쓴다 */
interface EditorState { draft: SeatMapDraft; derivation: SeatDerivation }

/**
 * [T-02] 배치도와 함께 저장된 편집기 상태. DB의 좌석 칸은 반듯한 격자뿐이라 층·열 단차·기울기는 여기에만 있다.
 * 편집기 상태가 없거나(예전 배치도) 읽지 못하면 null이고, 그때는 격자대로만 그리고 3D 미리보기는 내놓지 않는다.
 */
function editorState(layout: TicketingLayout): EditorState | null {
  if (!layout.editorDraft) return null;
  try {
    const draft = parseDraft(JSON.parse(layout.editorDraft));
    return draft ? { draft, derivation: deriveSeats(draft) } : null;
  } catch {
    return null;
  }
}

function buildSeatViews(layout: TicketingLayout) {
  const prices = new Map<number, number>();
  for (const seat of layout.seats) prices.set(seat.price, (prices.get(seat.price) ?? 0) + 1);
  const priceGroups = [...prices.entries()].sort(([left], [right]) => left - right);
  const tierOf = new Map(priceGroups.map(([price], index) => [price, priceGroups.length - 1 - index]));
  const editor = editorState(layout);
  // 기울이거나 휜 구역의 좌석이 놓일 자리 (좌석 이름 → 자리)
  const places: Map<string, SeatPlace> = editor ? tiltedSeatPlaces(editor.draft, editor.derivation.seats) : new Map();
  const views: SeatView[] = layout.seats.map(seat => ({
    seat,
    price: formatSeatPrice(seat.price),
    number: seatNumber(seat.name),
    tierClass: priceTierClass(tierOf.get(seat.price) ?? 0),
    paletteClass: seatPalette(seat.name),
    style: { gridColumn: seat.x, gridRow: seat.y },
    place: places.get(seat.name),
  }));
  // 기울이거나 휜 시설의 테두리 (종류·자리 → 칸 단위 점들). DB의 시설은 반듯한 칸뿐이라 편집기 상태에서 찾는다
  const outlines = new Map((editor?.draft.facilities ?? []).filter(isShaped)
    .map(facility => [facilityKey(facility), facilityOutline(facility)] as const));
  return { views, priceGroups, tierOf, outlines, tilted: places.size > 0, editor: editor && editor.derivation.seats.length > 0 ? editor : null };
}

const facilityKey = (facility: { type: string; x: number; y: number; width: number; height: number }) =>
  `${facility.type}|${facility.x}|${facility.y}|${facility.width}|${facility.height}`;

interface Props {
  layout: TicketingLayout | null;
  selectionLimit?: number;
  /** 고를 수 없는 좌석 (판매됨·다른 사람이 선점 중). 회색으로 막는다 */
  unavailableSeatIds?: ReadonlySet<number>;
  /** 선택 요약 아래에 붙일 버튼 등. 없으면 "아직 선점되지 않아요" 안내만 보인다 */
  selectionAction?: (seats: Seat[]) => ReactNode;
  /** 고른 좌석을 부모가 들고 있을 때 (자동 배정 등). 없으면 이 컴포넌트가 들고 있다 */
  pickedSeatIds?: readonly number[];
  onPickedSeatIdsChange?: (ids: number[]) => void;
}

/** 부모가 남은 시간 등으로 자주 다시 그려도, 받은 값이 같으면 좌석 버튼을 다시 만들지 않는다 */
export const TicketingLayoutInfo = memo(function TicketingLayoutInfo({ layout, selectionLimit, unavailableSeatIds, selectionAction, pickedSeatIds, onPickedSeatIdsChange }: Props) {
  const [inspectedSeatId, setInspectedSeatId] = useState<number>();
  const [ownPickedIds, setOwnPickedIds] = useState<number[]>([]);
  const pickedIds = pickedSeatIds ?? ownPickedIds;
  const setPickedIds = onPickedSeatIdsChange ?? setOwnPickedIds;
  const [selectionMessage, setSelectionMessage] = useState('');
  const [mapView, setMapView] = useState<'2d' | '3d'>('2d');
  const computed = useMemo(() => layout ? buildSeatViews(layout) : null, [layout]);
  if (!layout || !computed || (!layout.seats.length && !layout.facilities.length)) return null;

  const { views, priceGroups, tierOf, outlines, tilted, editor } = computed;
  const show3d = mapView === '3d' && editor !== null;
  const inspected = layout.seats.find(seat => seat.id === inspectedSeatId);
  const isUnavailable = (id: number) => unavailableSeatIds?.has(id) ?? false;
  // 고른 뒤 다른 사람이 먼저 가져간 좌석은 선택에서 빠진다
  const picked = new Set(pickedIds);
  const selectedSeats = selectionLimit === undefined ? []
    : layout.seats.filter(seat => picked.has(seat.id) && !isUnavailable(seat.id));
  const selectedIds = new Set(selectedSeats.map(seat => seat.id));
  const selectedTotal = selectedSeats.reduce((total, seat) => total + seat.price, 0);
  // 기울인 구역이 있으면 칸이 정사각형인 촘촘한 배치도로 그린다 (칸이 길쭉하면 각도가 일그러진다)
  const compact = tilted || layout.seats.length > compactSeatCount;
  const { width: cellWidth, height: cellHeight } = compact ? compactCell : roomyCell;

  function pickSeat(id: number) {
    if (selectionLimit === undefined) {
      setInspectedSeatId(id);
    } else if (isUnavailable(id)) {
      return;
    } else if (picked.has(id)) {
      setPickedIds(pickedIds.filter(pickedId => pickedId !== id));
      setSelectionMessage('');
    } else if (selectedSeats.length >= selectionLimit) {
      setSelectionMessage(`최대 ${selectionLimit}석까지 선택할 수 있어요.`);
    } else {
      setPickedIds([...selectedSeats.map(seat => seat.id), id]);
      setSelectionMessage('');
    }
  }

  return (
    <section aria-labelledby="ticketing-layout-title" className="min-w-0 space-y-4 rounded-xl border border-stone-200 bg-white p-5">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 id="ticketing-layout-title" className="text-base font-bold">좌석 및 시설 안내</h2>
        <div className="flex flex-wrap items-center gap-3">
          {editor && (
            <div role="group" aria-label="배치도 보기 방식" className="inline-flex overflow-hidden rounded-lg border border-stone-300 text-sm font-semibold">
              {(['2d', '3d'] as const).map(mode => (
                <button key={mode} type="button" aria-pressed={mapView === mode} onClick={() => setMapView(mode)}
                  className="px-3 py-1.5 text-stone-700 hover:bg-stone-100 aria-pressed:bg-stone-900 aria-pressed:text-white">
                  {mode === '2d' ? (selectionLimit === undefined ? '2D 배치도' : '2D 좌석 선택') : '3D · 좌석 시점'}
                </button>
              ))}
            </div>
          )}
          <p className="text-sm text-stone-600">전체 {countLabel(layout.seats.length)}</p>
        </div>
      </div>

      {show3d && (
        <div className="h-[32rem] max-h-[75vh] overflow-hidden rounded-lg border border-stone-200 bg-stone-100">
          <Suspense fallback={<p className="p-4 text-sm text-stone-600">3D 미리보기를 불러오는 중이에요.</p>}>
            <SeatMap3DPreview draft={editor.draft} derivation={editor.derivation} />
          </Suspense>
        </div>
      )}
      {show3d && selectionLimit !== undefined && (
        <p className="text-xs text-stone-600">3D에서는 자리에서 보이는 모습만 확인해요. 좌석은 ‘2D 좌석 선택’에서 골라 주세요.</p>
      )}
      <div hidden={show3d} className="space-y-4">
      <TicketingMapViewport width={layout.columns * cellWidth} height={layout.rows * cellHeight}>
        <div role="group" aria-label={`가로 ${layout.columns}칸, 세로 ${layout.rows}칸, 좌석 ${countLabel(layout.seats.length)}`}
          className="relative mx-auto grid"
          style={{
            width: layout.columns * cellWidth, height: layout.rows * cellHeight,
            gridTemplateColumns: `repeat(${layout.columns}, ${cellWidth}px)`,
            gridTemplateRows: `repeat(${layout.rows}, ${cellHeight}px)`,
            backgroundImage: 'linear-gradient(to right, #e7e5e4 1px, transparent 1px), linear-gradient(to bottom, #e7e5e4 1px, transparent 1px)',
            backgroundSize: `${cellWidth}px ${cellHeight}px`,
          }}>
          {layout.facilities.map(facility => {
            const outline = outlines.get(facilityKey(facility));
            if (!outline) return null;
            // 테두리를 감싸는 상자를 깔고 그 안을 테두리 모양으로 오려 낸다
            const left = Math.min(...outline.map(point => point.x));
            const top = Math.min(...outline.map(point => point.y));
            const width = Math.max(...outline.map(point => point.x)) - left;
            const height = Math.max(...outline.map(point => point.y)) - top;
            return (
              <span key={facility.id} title={facility.name}
                style={{
                  position: 'absolute', left: left * cellWidth, top: top * cellHeight, width: width * cellWidth, height: height * cellHeight,
                  clipPath: `polygon(${outline.map(point => `${((point.x - left) / width) * 100}% ${((point.y - top) / height) * 100}%`).join(', ')})`,
                }}
                className={`grid min-w-0 place-items-center overflow-hidden font-semibold ${compact ? 'text-[8px] leading-none' : 'text-[10px]'} ${tilePalette(facility.type)
                  ?? 'bg-stone-200 text-stone-700'}`}>
                <span className="max-w-full truncate">{facilityLabels[facility.type] ?? facility.name}</span>
              </span>
            );
          })}
          {layout.facilities.filter(facility => !outlines.has(facilityKey(facility))).map(facility => (
            <span key={facility.id} title={facility.name}
              style={{ gridColumn: `${facility.x} / span ${facility.width}`, gridRow: `${facility.y} / span ${facility.height}` }}
              className={`grid min-w-0 place-items-center overflow-hidden rounded border font-semibold ${compact ? 'm-px text-[8px] leading-none' : 'm-0.5 px-0.5 text-[10px]'} ${tilePalette(facility.type)
                ?? 'border-stone-300 bg-stone-200 text-stone-700'}`}>
              <span className="max-w-full truncate">{facilityLabels[facility.type] ?? facility.name}</span>
            </span>
          ))}
          {views.map(({ seat, price, number, tierClass, paletteClass, style: gridStyle, place }) => {
            const unavailable = isUnavailable(seat.id);
            const style: CSSProperties = place ? {
              position: 'absolute', left: (place.x - 0.5) * cellWidth, top: (place.y - 0.5) * cellHeight,
              width: cellWidth - 2, height: cellHeight - 2, transform: `rotate(${place.angle}deg)`,
            } : gridStyle;
            const priceText = unavailable ? '선택 불가' : price;
            const pressed = selectionLimit === undefined ? inspectedSeatId === seat.id : selectedIds.has(seat.id);
            if (compact) return (
              <button key={seat.id} type="button" disabled={unavailable}
                title={`${seat.name} · ${priceText}`}
                aria-label={`${seat.name}, ${priceText}`}
                aria-pressed={pressed}
                onClick={() => pickSeat(seat.id)}
                style={style}
                className={`m-px grid min-w-0 place-items-center overflow-hidden rounded-sm border text-[8px] font-bold leading-none tabular-nums aria-pressed:border-stone-900 aria-pressed:bg-stone-900 aria-pressed:text-white ${unavailable
                  ? 'cursor-not-allowed border-stone-400 bg-stone-300 text-stone-500' : `cursor-pointer hover:brightness-95 ${tierClass}`}`}>
                {number}
              </button>
            );
            return (
              <button key={seat.id} type="button" disabled={unavailable}
                title={`${seat.name} · ${priceText}`}
                aria-label={`${seat.name}, ${priceText}`}
                aria-pressed={pressed}
                onClick={() => pickSeat(seat.id)}
                style={style}
                className={`m-0.5 flex min-w-0 flex-col justify-center overflow-hidden rounded border px-1 text-[10px] leading-tight aria-pressed:ring-2 aria-pressed:ring-stone-900 ${unavailable
                  ? 'cursor-not-allowed border-stone-400 bg-stone-300 text-stone-500 line-through' : `cursor-pointer hover:brightness-95 ${paletteClass}`}`}>
                <span className="block w-full truncate font-bold">{seat.name}</span>
                <span className="block w-full truncate tabular-nums">{priceText}</span>
              </button>
            );
          })}
        </div>
      </TicketingMapViewport>
      <div className="flex gap-4 text-xs text-stone-600">
        {!compact && <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded border border-amber-300 bg-amber-100" />좌석</span>}
        <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded border border-stone-300 bg-stone-200" />시설</span>
        {unavailableSeatIds && <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded border border-stone-400 bg-stone-300" />선택 불가</span>}
      </div>
      </div>
      <div aria-live="polite">
        {inspected && <p className="break-words rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm">
          <strong>{inspected.name}</strong> · {formatSeatPrice(inspected.price)}
        </p>}
        {selectionLimit !== undefined && <div className="space-y-1 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm">
          <p className="font-semibold">선택 {countLabel(selectedSeats.length)}{selectedSeats.length > 0 && ` · ${formatSeatPrice(selectedTotal)}`}</p>
          {selectedSeats.length > 0 && <p className="break-words">{selectedSeats.map(seat => seat.name).join(', ')}</p>}
          {selectionMessage && <p className="text-rose-800">{selectionMessage}</p>}
          {selectionAction ? selectionAction(selectedSeats)
            : <p className="text-xs text-stone-600">선택한 좌석은 아직 선점되지 않아요.</p>}
        </div>}
      </div>

      {priceGroups.length > 0 && <div>
        <h3 className="mb-2 text-sm font-semibold">가격별 좌석 수</h3>
        <ul className="flex flex-wrap gap-2">
          {priceGroups.map(([price, count]) => (
            <li key={price} className="inline-flex items-center gap-1.5 rounded-md border border-stone-200 px-2.5 py-1 text-sm">
              {compact && <span aria-hidden className={`size-3 rounded-sm border ${priceTierClass(tierOf.get(price) ?? 0)}`} />}
              {formatSeatPrice(price)} <span className="ml-1 text-stone-500">{countLabel(count)}</span>
            </li>
          ))}
        </ul>
      </div>}
    </section>
  );
});
