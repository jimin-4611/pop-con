import type { TicketingLayout } from '../api/ticketing';

/** [T-06] 자동 배정: 고를 수 있는 좌석 중 같은 가격, 가능하면 한 줄에 붙은 자리, 무대에 가까운 순 */

type Seat = TicketingLayout['seats'][number];

interface Point { x: number; y: number }

/** 무대(STAGE) 칸들의 가운데. 무대가 없으면 배치도 위쪽 가운데로 본다 */
function stageCenter(layout: TicketingLayout): Point {
  const stages = layout.facilities.filter(facility => facility.type === 'STAGE');
  if (stages.length === 0) return { x: (layout.columns + 1) / 2, y: 0 };
  const left = Math.min(...stages.map(stage => stage.x));
  const right = Math.max(...stages.map(stage => stage.x + stage.width - 1));
  const top = Math.min(...stages.map(stage => stage.y));
  const bottom = Math.max(...stages.map(stage => stage.y + stage.height - 1));
  return { x: (left + right) / 2, y: (top + bottom) / 2 };
}

interface Candidate { seats: Seat[]; score: number }

function better(next: Candidate, current: Candidate | null) {
  if (!current) return true;
  if (next.score !== current.score) return next.score < current.score;
  const [a, b] = [next.seats[0], current.seats[0]];
  return a.y !== b.y ? a.y < b.y : a.x < b.x;
}

export function autoPickSeats(layout: TicketingLayout, unavailable: ReadonlySet<number>, count: number): Seat[] {
  if (count < 1) return [];
  const stage = stageCenter(layout);
  const distance = new Map<number, number>();
  for (const seat of layout.seats) distance.set(seat.id, Math.hypot(seat.x - stage.x, seat.y - stage.y));
  const scoreOf = (seats: Seat[]) => seats.reduce((sum, seat) => sum + distance.get(seat.id)!, 0) / seats.length;

  const byPrice = new Map<number, Seat[]>();
  const byRow = new Map<string, Seat[]>();
  for (const seat of layout.seats) {
    if (unavailable.has(seat.id)) continue;
    const key = `${seat.price}:${seat.y}`;
    if (!byPrice.has(seat.price)) byPrice.set(seat.price, []);
    if (!byRow.has(key)) byRow.set(key, []);
    byPrice.get(seat.price)!.push(seat);
    byRow.get(key)!.push(seat);
  }

  let best: Candidate | null = null;
  for (const row of byRow.values()) {
    row.sort((a, b) => a.x - b.x);
    let runStart = 0;
    for (let index = 0; index < row.length; index++) {
      if (index > 0 && row[index].x !== row[index - 1].x + 1) runStart = index;
      if (index - runStart + 1 < count) continue;
      const window = row.slice(index - count + 1, index + 1);
      const candidate = { seats: window, score: scoreOf(window) };
      if (better(candidate, best)) best = candidate;
    }
  }
  if (best) return best.seats;

  // 한 줄에 붙은 자리가 없으면 같은 가격에서 무대에 가까운 좌석을 고른다
  for (const seats of byPrice.values()) {
    if (seats.length < count) continue;
    const nearest = [...seats]
      .sort((a, b) => distance.get(a.id)! - distance.get(b.id)! || a.y - b.y || a.x - b.x)
      .slice(0, count);
    const candidate = { seats: nearest, score: scoreOf(nearest) };
    if (better(candidate, best)) best = candidate;
  }
  return best?.seats ?? [];
}
