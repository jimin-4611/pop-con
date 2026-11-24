import { apiFetch } from './http';
import type { SandboxLayout } from '../components/CustomGridSandboxStudio';
import { isTicketingSeat, ticketingSeatName } from '../components/ticketingSeat';

export function ticketingLayout(layout: SandboxLayout) {
  const seats = [];
  const facilities = [];
  const seatNames = new Set<string>();
  for (const tile of layout.tiles) {
    if (tile.type === 'empty' || tile.isOrigin === false) continue;
    const x = tile.x + 1;
    const y = tile.y + 1;
    const width = tile.width ?? 1;
    const height = tile.height ?? 1;
    if (isTicketingSeat(tile)) {
      if (width !== 1 || height !== 1 || (tile.capacity ?? 1) !== 1) {
        throw new Error('지정석은 한 칸에 한 자리씩 배치해 주세요.');
      }
      const name = ticketingSeatName(tile);
      const price = tile.price ?? 0;
      if (name.length > 50) throw new Error('좌석명은 50자까지 입력해 주세요.');
      const key = name.toUpperCase();
      if (seatNames.has(key)) throw new Error(`좌석명 ‘${name}’이 중복됐어요.`);
      seatNames.add(key);
      if (!Number.isInteger(price) || price < 0 || price > 2_147_483_647) {
        throw new Error(`‘${name}’의 가격을 0원 이상의 올바른 정수로 입력해 주세요.`);
      }
      seats.push({ name, x, y, price });
    } else {
      facilities.push({ name: tile.label?.trim().slice(0, 100) || tile.type, type: tile.type.toUpperCase(),
        x, y, width, height });
    }
  }
  if (!seats.length) throw new Error('예매 가능한 좌석을 한 자리 이상 배치해 주세요.');
  return { columns: layout.columns, rows: layout.rows, seats, facilities };
}

export function registerTicketing(input: ReturnType<typeof ticketingLayout> & {
  title: string;
  category: string;
  description: string;
  posterUrl: string;
  venue: string;
  address: string;
  startDate: string;
  endDate: string;
  bookingOpensAt: string;
  bookingClosesAt: string;
  maxPerMember: number;
}) {
  return apiFetch<{ eventId: number; ticketingId: number }>('/api/partner/ticketing', {
    method: 'POST',
    body: JSON.stringify(input),
  });
}
