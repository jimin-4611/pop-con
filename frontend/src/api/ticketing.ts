import { apiFetch } from './http';

export interface TicketingEvent {
  id: number;
  title: string;
  category: string;
  venue: string | null;
  address: string | null;
  description: string | null;
  opensAt: string;
  closesAt: string;
  imageUrl: string | null;
  minPrice: number | null;
  maxPrice: number | null;
  maxPerMember: number;
  startDate: string;
  endDate: string;
  ended: boolean;
  /** 연결된 행사(event.event_id). 행사 상세 → 티켓팅 페이지 이동에 쓴다 */
  eventId: number;
}

export interface TicketingLayout {
  columns: number;
  rows: number;
  seats: { id: number; name: string; x: number; y: number; price: number }[];
  facilities: { id: number; type: string; name: string; x: number; y: number; width: number; height: number }[];
}

export function fetchTicketing(signal: AbortSignal) {
  return apiFetch<{ serverNow: string; events: TicketingEvent[] }>('/api/ticketing', { signal });
}

export function fetchTicketingDetail(id: string, signal: AbortSignal) {
  const params = new URLSearchParams({ id });
  return apiFetch<{ serverNow: string; event: TicketingEvent; layout: TicketingLayout | null; bookingEnabled: boolean }>(`/api/ticketing?${params}`, { signal });
}
