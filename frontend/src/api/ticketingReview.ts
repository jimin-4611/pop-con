import type { Page } from './admin';
import { apiFetch } from './http';

export type ReviewStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export interface TicketingReview {
  eventId: number;
  title: string;
  category: string;
  status: ReviewStatus;
  organizer: string | null;
  venue: string | null;
  address: string | null;
  description: string | null;
  posterUrl: string | null;
  startDate: string;
  endDate: string;
  bookingOpensAt: string;
  bookingClosesAt: string;
  minPrice: number | null;
  maxPrice: number | null;
  maxPerMember: number;
  seatCount: number;
  createdAt: string;
  approvedAt: string | null;
  rejectReason: string | null;
  /** [P][T] 회차 수. 회차 없이 등록한 예전 공연은 0. 승인·반려는 모든 회차에 같이 적용된다 */
  roundCount: number;
  /** [P] 대표 배치도 version. 승인할 때 그대로 보내고, 관계자가 그새 고쳤으면 409를 받아 목록을 다시 불러온다 */
  version: number;
}

const base = '/api/admin/ticketing';

export function fetchTicketingReviews(status: ReviewStatus, page: number, signal: AbortSignal) {
  return apiFetch<Page<TicketingReview>>(`${base}?${new URLSearchParams({ status, page: String(page) })}`, { signal });
}

export function approveTicketing(eventId: number, version: number) {
  return apiFetch<void>(`${base}/${eventId}/approve`, { method: 'POST', body: JSON.stringify({ version }) });
}

export function rejectTicketing(eventId: number, reason: string) {
  return apiFetch<void>(`${base}/${eventId}/reject`, { method: 'POST', body: JSON.stringify({ reason }) });
}
