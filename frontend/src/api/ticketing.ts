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
  /** 이 회차의 행사(event.event_id). 판매 API의 기준 */
  eventId: number;
  /** [P][T] 대표 행사(1회차). 행사 상세로 갈 때는 이 ID를 쓴다 */
  headEventId: number;
  roundCount: number;
  /** 회차가 없는 예전 티켓팅은 null */
  roundNo: number | null;
  showStartsAt: string | null;
}

/** [P][T] 같은 행사의 회차. 시각은 오프셋이 붙은 ISO 문자열 */
export interface TicketingRound {
  ticketingId: number;
  roundNo: number;
  startsAt: string;
  endsAt: string;
  opensAt: string;
  closesAt: string;
  /** 판매 중이거나 오픈 예정 (지금 < closesAt) */
  open: boolean;
  available: number;
  /** 결제 진행 중(선점) 좌석 */
  holding: number;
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
  return apiFetch<{
    serverNow: string; event: TicketingEvent; layout: TicketingLayout | null; bookingEnabled: boolean;
    /** 회차가 없는 예전 티켓팅은 [] */
    rounds: TicketingRound[];
  }>(`/api/ticketing?${params}`, { signal });
}
