import { apiFetch } from './http';
import type { Page } from './admin';

/** [P] 회차·입장권(ENTRY)·일반예매 등록·내 행사 API */

export interface EventScheduleItem {
  scheduleId: number;
  roundNo: number;
  date: string | null;
  startsAt: string;
  endsAt: string;
  status: 'SCHEDULED' | 'CANCELLED';
  /** 이 회차를 파는 지정석 티켓팅 */
  ticketingId: number | null;
  /** 입장권 정원·남은 수량 (지정석 회차는 null) */
  capacity: number | null;
  remaining: number | null;
  bookable: boolean;
}

export interface EventSchedules {
  /** 행사에 연결된 판매 중·오픈 예정 지정석 티켓팅 */
  ticketingId: number | null;
  schedules: EventScheduleItem[];
}

export function fetchEventSchedules(eventId: number, signal?: AbortSignal): Promise<EventSchedules> {
  return apiFetch<EventSchedules>(`/api/events/${eventId}/schedules`, { signal });
}

/** [C-04] 그날 예매할 수 있는 지정석 티켓팅 */
export interface BookableOnDate {
  eventId: number;
  title: string;
  ticketingId: number;
  scheduleId: number | null;
  startsAt: string | null;
}

export function fetchBookableOn(date: string, signal?: AbortSignal): Promise<BookableOnDate[]> {
  return apiFetch<BookableOnDate[]>(`/api/events/calendar/bookable?date=${encodeURIComponent(date)}`, { signal });
}

export type SaleState = 'ON_SALE' | 'SOLD_OUT' | 'NOT_OPEN' | 'CLOSED' | 'STOPPED';

export interface EntryTicketType {
  ticketTypeId: number;
  scheduleId: number | null;
  roundNo: number | null;
  scheduleStartsAt: string | null;
  scheduleEndsAt: string | null;
  name: string;
  price: number;
  totalQty: number;
  remaining: number;
  maxPerMember: number;
  state: SaleState;
}

export interface EntryTickets {
  serverNow: string;
  /** 테스트 환경 결제 건너뛰기가 켜져 있어 유료 입장권도 바로 확정할 수 있다 */
  paymentReady: boolean;
  types: EntryTicketType[];
}

export interface EntryHold {
  holdId: number;
  eventId: number;
  eventTitle: string;
  typeName: string;
  scheduleStartsAt: string | null;
  qty: number;
  unitPrice: number;
  amount: number;
  status: 'HOLD' | 'CONFIRMED' | 'RELEASED' | 'EXPIRED' | 'CANCELLED';
  /** 서버 시각 기준 선점 만료 (화면 카운트다운 기준) */
  expiresAt: string;
  confirmable: boolean;
}

export function fetchEntryTickets(eventId: number, signal?: AbortSignal): Promise<EntryTickets> {
  return apiFetch<EntryTickets>(`/api/events/${eventId}/entry-tickets`, { signal });
}

export function holdEntryTicket(ticketTypeId: number, qty: number): Promise<EntryHold> {
  return apiFetch<EntryHold>('/api/booking/entry/holds', { method: 'POST', body: JSON.stringify({ ticketTypeId, qty }) });
}

export function confirmEntryHold(holdId: number): Promise<EntryHold> {
  return apiFetch<EntryHold>(`/api/booking/entry/holds/${holdId}/confirm`, { method: 'POST' });
}

export function releaseEntryHold(holdId: number): Promise<void> {
  return apiFetch<void>(`/api/booking/entry/holds/${holdId}`, { method: 'DELETE' });
}

/** [P] 일반예매(인원 예약) 등록 */
export interface EntryRegistrationInput {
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
  price: number;
  slots: { date: string; startsAt: string; endsAt: string; capacity: number }[];
}

export function registerEntryEvent(input: EntryRegistrationInput): Promise<{ eventId: number; scheduleCount: number }> {
  return apiFetch<{ eventId: number; scheduleCount: number }>('/api/partner/entry-events', {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

export type EventStatus = 'DRAFT' | 'PENDING' | 'APPROVED' | 'ENDED' | 'REJECTED' | 'HIDDEN' | 'SUSPENDED';

/** [P] 관계자 "내 행사" */
export interface PartnerEvent {
  eventId: number;
  title: string;
  category: string;
  saleType: 'SEAT' | 'ENTRY' | 'INFO';
  status: EventStatus;
  startDate: string;
  endDate: string;
  posterUrl: string | null;
  rejectReason: string | null;
  createdAt: string;
  approvedAt: string | null;
  ticketingId: number | null;
  scheduleCount: number;
  totalQty: number | null;
  soldQty: number | null;
}

export function fetchPartnerEvents(page: number, signal?: AbortSignal): Promise<Page<PartnerEvent>> {
  return apiFetch<Page<PartnerEvent>>(`/api/partner/events?page=${page}&size=20`, { signal });
}

/** [P] 관리자 일반예매 심사 */
export interface EntryReview {
  eventId: number;
  title: string;
  category: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  organizer: string | null;
  venue: string | null;
  address: string | null;
  description: string | null;
  posterUrl: string | null;
  startDate: string;
  endDate: string;
  bookingOpensAt: string | null;
  bookingClosesAt: string | null;
  minPrice: number | null;
  maxPerMember: number;
  scheduleCount: number;
  totalQty: number | null;
  createdAt: string;
  approvedAt: string | null;
  rejectReason: string | null;
}

export function fetchEntryReviews(status: EntryReview['status'], page: number, signal?: AbortSignal): Promise<Page<EntryReview>> {
  return apiFetch<Page<EntryReview>>(`/api/admin/entry-events?${new URLSearchParams({ status, page: String(page) })}`, { signal });
}

export function approveEntryEvent(eventId: number): Promise<void> {
  return apiFetch<void>(`/api/admin/entry-events/${eventId}/approve`, { method: 'POST' });
}

export function rejectEntryEvent(eventId: number, reason: string): Promise<void> {
  return apiFetch<void>(`/api/admin/entry-events/${eventId}/reject`, { method: 'POST', body: JSON.stringify({ reason }) });
}

/** 서버 LocalDateTime(yyyy-MM-ddTHH:mm:ss) → "12.01 (월) 14:00" */
export function formatScheduleTime(value: string | null | undefined): string {
  if (!value) return '-';
  const [date, time = ''] = value.split('T');
  const [y, m, d] = date.split('-').map(Number);
  const day = ['일', '월', '화', '수', '목', '금', '토'][new Date(Date.UTC(y, m - 1, d)).getUTCDay()];
  return `${String(m).padStart(2, '0')}.${String(d).padStart(2, '0')} (${day}) ${time.slice(0, 5)}`;
}
