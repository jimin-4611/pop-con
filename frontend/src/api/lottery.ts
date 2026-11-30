import { apiFetch } from './http';
import type { Page } from './myTicketing';
import type { HoldResponse } from './ticketingBooking';

/** [L-01~L-05] 추첨 판매 API. 서버 시각은 Asia/Seoul 기준 LocalDateTime 문자열 (오프셋 없음) */

export type LotteryPhase = 'READY' | 'OPEN' | 'CLOSED' | 'DRAWN' | 'COMPLETED' | 'CANCELLED';
export type EntryState = 'APPLIED' | 'CANCELLED' | 'WON' | 'LOST' | 'PAID' | 'FORFEITED';

export interface LotteryWinSeat {
  winSeatId: number;
  seatId: number;
  seatName: string;
  price: number;
  status: 'OFFERED' | 'PAID' | 'RETURNED';
  reservationId: number | null;
}

export interface MyLotteryEntry {
  entryId: number;
  lotteryId: number;
  eventId: number;
  ticketingId: number;
  title: string;
  venue: string | null;
  showStartsAt: string;
  roundNo?: number | null;
  qty: number;
  /** 희망 순위 순서 */
  prices: number[];
  status: EntryState;
  drawAt: string;
  payDeadlineAt: string | null;
  createdAt: string;
  seats: LotteryWinSeat[];
}

export interface LotteryInfo {
  ticketingId: number;
  /** false면 추첨 판매가 아니다 */
  lottery: boolean;
  serverNow: string;
  lotteryId: number | null;
  entryOpensAt: string | null;
  entryClosesAt: string | null;
  drawAt: string | null;
  maxQty: number;
  phase: LotteryPhase | null;
  tiers: { price: number; seats: number }[];
  entryCount: number;
  enterable: boolean;
  blockReason: string | null;
  myMaxQty: number;
  mine: MyLotteryEntry | null;
}

export function fetchLotteryInfo(ticketingId: string, signal?: AbortSignal) {
  return apiFetch<LotteryInfo>(`/api/ticketing/${encodeURIComponent(ticketingId)}/lottery`, { signal });
}

export function enterLottery(ticketingId: string, qty: number, prices: number[]) {
  return apiFetch<MyLotteryEntry>(`/api/ticketing/${encodeURIComponent(ticketingId)}/lottery/entries`, {
    method: 'POST', body: JSON.stringify({ qty, prices }),
  });
}

export function fetchMyLotteryEntries(signal?: AbortSignal) {
  return apiFetch<{ serverNow: string; entries: MyLotteryEntry[] }>('/api/my/lottery-entries', { signal });
}

export function cancelLotteryEntry(entryId: number) {
  return apiFetch<void>(`/api/my/lottery-entries/${entryId}/cancel`, { method: 'POST' });
}

/** 당첨 좌석으로 결제 전 예매를 만든다. 이후 결제는 일반 예매 결제 API 그대로 */
export function purchaseLotteryWin(entryId: number) {
  return apiFetch<HoldResponse>(`/api/my/lottery-entries/${entryId}/purchase`, { method: 'POST' });
}

export function forfeitLotteryWin(entryId: number) {
  return apiFetch<void>(`/api/my/lottery-entries/${entryId}/forfeit`, { method: 'POST' });
}

// ---- 관계자(/api/partner)·관리자(/api/admin) 추첨 설정 ----

export type LotteryScope = 'partner' | 'admin';

export interface ManagedTicketing {
  ticketingId: number;
  eventId: number;
  title: string;
  eventStatus: string;
  opensAt: string;
  closesAt: string;
  showStartsAt: string;
  roundNo?: number | null;
  maxPerMember: number;
  lotteryId: number | null;
  entryOpensAt: string | null;
  entryClosesAt: string | null;
  drawAt: string | null;
  maxQty: number | null;
  phase: LotteryPhase | null;
  entryCount: number;
  editable: boolean;
}

export interface LotteryForm {
  entryOpensAt: string;
  entryClosesAt: string;
  drawAt: string;
  maxQty: number;
}

export function fetchManagedTicketings(scope: LotteryScope, page: number, signal?: AbortSignal) {
  const params = new URLSearchParams({ page: String(page), size: '10' });
  return apiFetch<Page<ManagedTicketing>>(`/api/${scope}/lottery/ticketings?${params}`, { signal });
}

export function saveLottery(scope: LotteryScope, ticketingId: number, form: LotteryForm) {
  return apiFetch<ManagedTicketing>(`/api/${scope}/ticketing/${ticketingId}/lottery`, {
    method: 'PUT', body: JSON.stringify(form),
  });
}

export function cancelLottery(scope: LotteryScope, ticketingId: number) {
  return apiFetch<ManagedTicketing>(`/api/${scope}/ticketing/${ticketingId}/lottery/cancel`, { method: 'POST' });
}
