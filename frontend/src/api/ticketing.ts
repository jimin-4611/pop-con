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
  /** 편집기 상태(JSON 문자열). 기울이거나 휜 구역을 제자리에 그리는 데 쓴다. 예전 배치도는 없다 */
  editorDraft?: string | null;
}

/** [P] 일반예매 페이지의 인원 예약(입장권) 행사. 예매는 행사 상세(eventId)에서 회차를 골라 한다 */
export interface GeneralEntryEvent {
  eventId: number;
  title: string;
  category: string;
  venue: string | null;
  address: string | null;
  imageUrl: string | null;
  minPrice: number | null;
  maxPrice: number | null;
  opensAt: string;
  closesAt: string;
  maxPerMember: number;
  startDate: string;
  endDate: string;
}

/**
 * kind: 'ticketing' = 티켓팅 페이지(대기실 행사), 'general' = 일반예매 페이지(대기실 없는 좌석 행사 + 인원 예약).
 * entries는 일반예매에서만 채워진다.
 */
export function fetchTicketing(signal: AbortSignal, kind: 'ticketing' | 'general' = 'ticketing') {
  return apiFetch<{ serverNow: string; events: TicketingEvent[]; entries: GeneralEntryEvent[] }>(
    kind === 'general' ? '/api/ticketing?kind=general' : '/api/ticketing', { signal });
}

export function fetchTicketingDetail(id: string, signal: AbortSignal) {
  const params = new URLSearchParams({ id });
  return apiFetch<{
    serverNow: string; event: TicketingEvent; layout: TicketingLayout | null; bookingEnabled: boolean;
    /** [T-18][P] false면 일반예매 (대기실 없이 바로 좌석 선택) */
    useWaitingRoom: boolean;
    /** 회차가 없는 예전 티켓팅은 [] */
    rounds: TicketingRound[];
  }>(`/api/ticketing?${params}`, { signal });
}
