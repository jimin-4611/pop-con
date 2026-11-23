import { useState, type ReactNode } from 'react';
import type { TicketingLayout } from '../api/ticketing';
import { formatSeatPrice } from './ticketingSeat';
import { seatPalette, tilePalette } from './ticketingMapPalette';
import { TicketingMapViewport } from './TicketingMapViewport';

const cellWidth = 76;
const cellHeight = 44;
const countLabel = (count: number) => `${count.toLocaleString('ko-KR')}석`;

const facilityLabels: Record<string, string> = {
  STAGE: '무대', WALL: '가벽', ENTRANCE: '입구', EXIT: '출구',
  PATH: '통로', PATH_ARROW_R: '→', PATH_ARROW_D: '↓', PATH_ARROW_L: '←', PATH_ARROW_U: '↑',
  QUEUE: '대기선', BOOTH_MERCH: 'MD', BOOTH_PHOTO: '포토존', BOOTH_KIOSK: '발권기',
  CAFE_TABLE: '카페 테이블', BOOTH_GACHA: '가챠', RESTROOM: '화장실',
};

type Seat = TicketingLayout['seats'][number];

interface Props {
  layout: TicketingLayout | null;
  selectionLimit?: number;
  /** 고를 수 없는 좌석 (판매됨·다른 사람이 선점 중). 회색으로 막는다 */
  unavailableSeatIds?: ReadonlySet<number>;
  /** 선택 요약 아래에 붙일 버튼 등. 없으면 "아직 선점되지 않아요" 안내만 보인다 */
  selectionAction?: (seats: Seat[]) => ReactNode;
}

export function TicketingLayoutInfo({ layout, selectionLimit, unavailableSeatIds, selectionAction }: Props) {
  const [inspectedSeatId, setInspectedSeatId] = useState<number>();
  const [pickedIds, setPickedIds] = useState<number[]>([]);
  const [selectionMessage, setSelectionMessage] = useState('');
  if (!layout || (!layout.seats.length && !layout.facilities.length)) return null;

  const inspected = layout.seats.find(seat => seat.id === inspectedSeatId);
  const isUnavailable = (id: number) => unavailableSeatIds?.has(id) ?? false;
  // 고른 뒤 다른 사람이 먼저 가져간 좌석은 선택에서 빠진다
  const selectedSeats = selectionLimit === undefined ? []
    : layout.seats.filter(seat => pickedIds.includes(seat.id) && !isUnavailable(seat.id));
  const selectedTotal = selectedSeats.reduce((total, seat) => total + seat.price, 0);
  const prices = new Map<number, number>();
  for (const seat of layout.seats) prices.set(seat.price, (prices.get(seat.price) ?? 0) + 1);
  const priceGroups = [...prices.entries()].sort(([left], [right]) => left - right);

  function pickSeat(id: number) {
    if (selectionLimit === undefined) {
      setInspectedSeatId(id);
    } else if (isUnavailable(id)) {
      return;
    } else if (pickedIds.includes(id)) {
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
        <p className="text-sm text-stone-600">전체 {countLabel(layout.seats.length)}</p>
      </div>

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
          {layout.facilities.map(facility => (
            <span key={facility.id} title={facility.name}
              style={{ gridColumn: `${facility.x} / span ${facility.width}`, gridRow: `${facility.y} / span ${facility.height}` }}
              className={`m-0.5 grid min-w-0 place-items-center overflow-hidden rounded border px-0.5 text-[10px] font-semibold ${tilePalette(facility.type)
                ?? 'border-stone-300 bg-stone-200 text-stone-700'}`}>
              <span className="max-w-full truncate">{facilityLabels[facility.type] ?? facility.name}</span>
            </span>
          ))}
          {layout.seats.map(seat => {
            const unavailable = isUnavailable(seat.id);
            return (
              <button key={seat.id} type="button" disabled={unavailable}
                title={`${seat.name} · ${unavailable ? '선택 불가' : formatSeatPrice(seat.price)}`}
                aria-label={`${seat.name}, ${unavailable ? '선택 불가' : formatSeatPrice(seat.price)}`}
                aria-pressed={selectionLimit === undefined ? inspectedSeatId === seat.id : selectedSeats.some(picked => picked.id === seat.id)}
                onClick={() => pickSeat(seat.id)}
                style={{ gridColumn: seat.x, gridRow: seat.y }}
                className={`m-0.5 flex min-w-0 flex-col justify-center overflow-hidden rounded border px-1 text-[10px] leading-tight aria-pressed:ring-2 aria-pressed:ring-stone-900 ${unavailable
                  ? 'cursor-not-allowed border-stone-400 bg-stone-300 text-stone-500 line-through' : `cursor-pointer hover:brightness-95 ${seatPalette(seat.name)}`}`}>
                <span className="block w-full truncate font-bold">{seat.name}</span>
                <span className="block w-full truncate tabular-nums">{unavailable ? '선택 불가' : formatSeatPrice(seat.price)}</span>
              </button>
            );
          })}
        </div>
      </TicketingMapViewport>
      <div className="flex gap-4 text-xs text-stone-600">
        <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded border border-amber-300 bg-amber-100" />좌석</span>
        <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded border border-stone-300 bg-stone-200" />시설</span>
        {unavailableSeatIds && <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded border border-stone-400 bg-stone-300" />선택 불가</span>}
      </div>
      <div aria-live="polite">
        {inspected && <p className="break-words rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm">
          <strong>{inspected.name}</strong> · {formatSeatPrice(inspected.price)}
        </p>}
        {selectionLimit !== undefined && <div className="space-y-1 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm">
          <p className="font-semibold">선택 {countLabel(selectedSeats.length)} · {formatSeatPrice(selectedTotal)}</p>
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
            <li key={price} className="rounded-md border border-stone-200 px-2.5 py-1 text-sm">
              {formatSeatPrice(price)} <span className="ml-1 text-stone-500">{countLabel(count)}</span>
            </li>
          ))}
        </ul>
      </div>}
    </section>
  );
}
