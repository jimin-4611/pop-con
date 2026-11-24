import type { SandboxTile } from './CustomGridSandboxStudio';

const defaultNames: Record<string, string> = {
  seat_vip: 'VIP', seat_r: 'R', seat_s: 'S', seat_std: '일반석', seat_wheelchair: '휠체어석',
};

export function isTicketingSeat(tile: SandboxTile) {
  return tile.type !== 'empty' && (tile.type.startsWith('seat_') || tile.isSeat === true);
}

export function ticketingSeatName(tile: SandboxTile) {
  const name = tile.seatName?.trim();
  if (name) return name;

  const prefix = (tile.isCustom ? tile.label?.trim() : defaultNames[tile.type]) || '좌석';
  return `${prefix.slice(0, 32)} (${tile.x + 1},${tile.y + 1})`;
}

export const formatSeatPrice = (price: number) => price === 0 ? '무료' : `${price.toLocaleString('ko-KR')}원`;
