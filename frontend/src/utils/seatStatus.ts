import type { SeatState, SeatStatus } from '../api/ticketingBooking';

/**
 * [T-06] 좌석 현황 주기 조회 결과를 화면 상태로. 바뀐 게 없으면 이전 객체를 그대로 돌려줘
 * 좌석 수천 개짜리 배치도를 3초마다 다시 그리지 않게 한다.
 */

export function nextUnavailable(previous: ReadonlySet<number>, result: readonly SeatStatus[]): ReadonlySet<number> {
  const next = new Set<number>();
  for (const seat of result) if (seat.status !== 'AVAILABLE') next.add(seat.seatId);
  if (next.size !== previous.size) return next;
  for (const id of next) if (!previous.has(id)) return next;
  return previous;
}

export function nextStatuses(previous: ReadonlyMap<number, SeatState>, result: readonly SeatStatus[]): ReadonlyMap<number, SeatState> {
  const next = new Map<number, SeatState>();
  for (const seat of result) next.set(seat.seatId, seat.status);
  if (next.size !== previous.size) return next;
  for (const [id, status] of next) if (previous.get(id) !== status) return next;
  return previous;
}
