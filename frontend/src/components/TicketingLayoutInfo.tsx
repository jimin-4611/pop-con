import { useState } from 'react';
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

export function TicketingLayoutInfo({ layout, selectionLimit }: { layout: TicketingLayout | null; selectionLimit?: number }) {
  const [inspectedSeatId, setInspectedSeatId] = useState<number>();
  const [pickedIds, setPickedIds] = useState<number[]>([]);
  const [selectionMessage, setSelectionMessage] = useState('');
  if (!layout || (!layout.seats.length && !layout.facilities.length)) return null;

  const inspected = layout.seats.find(seat => seat.id === inspectedSeatId);
  const selectedSeats = selectionLimit === undefined ? [] : layout.seats.filter(seat => pickedIds.includes(seat.id));
  const selectedTotal = selectedSeats.reduce((total, seat) => total + seat.price, 0);
  const prices = new Map<number, number>();
  for (const seat of layout.seats) prices.set(seat.price, (prices.get(seat.price) ?? 0) + 1);
  const priceGroups = [...prices.entries()].sort(([left], [right]) => left - right);

  function pickSeat(id: number) {
    if (selectionLimit === undefined) {
      setInspectedSeatId(id);
    } else if (pickedIds.includes(id)) {
      setPickedIds(pickedIds.filter(pickedId => pickedId !== id));
      setSelectionMessage('');
    } else if (pickedIds.length >= selectionLimit) {
      setSelectionMessage(`최대 ${selectionLimit}석까지 선택할 수 있어요.`);
    } else {
      setPickedIds([...pickedIds, id]);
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
          {layout.seats.map(seat => (
            <button key={seat.id} type="button" title={`${seat.name} · ${formatSeatPrice(seat.price)}`}
              aria-label={`${seat.name}, ${formatSeatPrice(seat.price)}`}
              aria-pressed={selectionLimit === undefined ? inspectedSeatId === seat.id : pickedIds.includes(seat.id)}
              onClick={() => pickSeat(seat.id)}
              style={{ gridColumn: seat.x, gridRow: seat.y }}
              className={`m-0.5 flex min-w-0 cursor-pointer flex-col justify-center overflow-hidden rounded border px-1 text-[10px] leading-tight hover:brightness-95 aria-pressed:ring-2 aria-pressed:ring-stone-900 ${seatPalette(seat.name)}`}>
              <span className="block w-full truncate font-bold">{seat.name}</span>
              <span className="block w-full truncate tabular-nums">{formatSeatPrice(seat.price)}</span>
            </button>
          ))}
        </div>
      </TicketingMapViewport>
      <div className="flex gap-4 text-xs text-stone-600">
        <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded border border-amber-300 bg-amber-100" />좌석</span>
        <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded border border-stone-300 bg-stone-200" />시설</span>
      </div>
      <div aria-live="polite">
        {inspected && <p className="break-words rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm">
          <strong>{inspected.name}</strong> · {formatSeatPrice(inspected.price)}
        </p>}
        {selectionLimit !== undefined && <div className="space-y-1 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm">
          <p className="font-semibold">선택 {countLabel(selectedSeats.length)} · {formatSeatPrice(selectedTotal)}</p>
          {selectedSeats.length > 0 && <p className="break-words">{selectedSeats.map(seat => seat.name).join(', ')}</p>}
          {selectionMessage && <p className="text-rose-800">{selectionMessage}</p>}
          <p className="text-xs text-stone-600">선택한 좌석은 아직 선점되지 않아요.</p>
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
