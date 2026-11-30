import { apiFetch } from './http';
import type { HoldResponse } from './ticketingBooking';

/**
 * [W-01][W-03][W-04] 취소표 대기열 API. 대기열(waitlist)은 매진 회차의 취소표를 기다리는 줄이에요 (대기실과 다름).
 * 서버 시각은 Asia/Seoul 기준 LocalDateTime 문자열 (오프셋 없음).
 */

/** 등급(가격)별 상태. soldOut = 선택 가능 0석 그리고 결제 진행 중 0석 (공통 규칙 3) */
export interface WaitlistTier {
  price: number;
  total: number;
  available: number;
  /** 결제 진행 중(선점) 좌석 */
  holding: number;
  /** 대기자·당첨자에게 구매권으로 잡혀 있는 좌석 */
  offered: number;
  soldOut: boolean;
}

export type WaitlistState = 'WAITING' | 'OFFERED' | 'COMPLETED' | 'CANCELLED' | 'EXPIRED' | 'CLOSED';
export type OfferState = 'OFFERED' | 'PURCHASED' | 'DECLINED' | 'EXPIRED' | 'CLOSED';

export interface WaitlistOffer {
  offerId: number;
  seatId: number;
  seatName: string;
  price: number;
  status: OfferState;
  expiresAt: string;
  reservationId: number | null;
}

export interface MyWaitlist {
  waitlistId: number;
  eventId: number;
  ticketingId: number;
  title: string;
  venue: string | null;
  showStartsAt: string;
  roundNo?: number | null;
  qty: number;
  /** 비면 모든 등급 */
  prices: number[];
  status: WaitlistState;
  /** WAITING일 때 내 순번 (1부터) */
  rank: number | null;
  createdAt: string;
  closedAt: string | null;
  offers: WaitlistOffer[];
}

export interface WaitlistStatus {
  ticketingId: number;
  serverNow: string;
  tiers: WaitlistTier[];
  waitingCount: number;
  joinable: boolean;
  blockReason: string | null;
  /** 신청 가능한 최대 매수 (한도 - 보유 매수) */
  maxQty: number;
  mine: MyWaitlist | null;
}

export function fetchWaitlistStatus(ticketingId: string, signal?: AbortSignal) {
  return apiFetch<WaitlistStatus>(`/api/ticketing/${encodeURIComponent(ticketingId)}/waitlist`, { signal });
}

export function joinWaitlist(ticketingId: string, qty: number, prices: number[]) {
  return apiFetch<MyWaitlist>(`/api/ticketing/${encodeURIComponent(ticketingId)}/waitlist`, {
    method: 'POST', body: JSON.stringify({ qty, prices }),
  });
}

export function fetchMyWaitlists(signal?: AbortSignal) {
  return apiFetch<{ serverNow: string; waitlists: MyWaitlist[] }>('/api/my/waitlists', { signal });
}

export function cancelWaitlist(waitlistId: number) {
  return apiFetch<void>(`/api/my/waitlists/${waitlistId}/cancel`, { method: 'POST' });
}

/** 구매권 좌석으로 결제 전 예매를 만든다. 이후 결제는 일반 예매 결제 API 그대로 */
export function purchaseOffer(waitlistId: number) {
  return apiFetch<HoldResponse>(`/api/my/waitlists/${waitlistId}/purchase`, { method: 'POST' });
}

export function declineOffer(waitlistId: number) {
  return apiFetch<void>(`/api/my/waitlists/${waitlistId}/decline`, { method: 'POST' });
}

/** [W][T-21] 대기자가 있는 행사의 티켓을 대기열로 넘긴다 (전액 환불) */
export function transferToWaitlist(ticketId: number) {
  return apiFetch<{ reservationId: number; reservationStatus: string; refundAmount: number; fee: number }>(
    `/api/my/tickets/${ticketId}/waitlist-transfer`, { method: 'POST' });
}
