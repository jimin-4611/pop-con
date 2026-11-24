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
}

const base = '/api/admin/ticketing';

export function fetchTicketingReviews(status: ReviewStatus, page: number, signal: AbortSignal) {
  return apiFetch<Page<TicketingReview>>(`${base}?${new URLSearchParams({ status, page: String(page) })}`, { signal });
}

export function approveTicketing(eventId: number) {
  return apiFetch<void>(`${base}/${eventId}/approve`, { method: 'POST' });
}

export function rejectTicketing(eventId: number, reason: string) {
  return apiFetch<void>(`${base}/${eventId}/reject`, { method: 'POST', body: JSON.stringify({ reason }) });
}
