import { ApiError, apiFetch } from './http';
import type { TicketingPayload } from '../components/seatmap/model';

/** 서버에 저장된 배치 그대로 (예전 배치도는 편집기에 없는 시설 종류도 있을 수 있다) */
export interface LayoutPayload {
  columns: number;
  rows: number;
  seats: TicketingPayload['seats'];
  facilities: { name: string; type: string; x: number; y: number; width: number; height: number }[];
}

export interface TicketingInput extends LayoutPayload {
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
  /** [P-03] 편집기 상태 JSON. 수정 화면에서 그대로 다시 연다. 서버는 좌석으로 쓰지 않는다 */
  editorDraft: string | null;
  /** [P][T] 공연 회차 (1~30개). 서버가 날짜·시작 순으로 1회차부터 번호를 매긴다 */
  rounds: TicketingRoundInput[];
  /** [P][C-10] 행사 공지 (없으면 null) */
  notice: string | null;
  /** [P][C-05] 소개 태그 */
  tags: string[];
  /** [T-18][P] true = 티켓팅(대기실), false = 일반예매(대기실 없이 바로 좌석 선택) */
  useWaitingRoom: boolean;
}

/** 날짜 'YYYY-MM-DD', 시각 'HH:mm' (같은 날 시작 < 종료) */
export interface TicketingRoundInput {
  date: string;
  startsAt: string;
  endsAt: string;
  /** [P] 이 회차 출연진 (없으면 null) */
  cast?: string | null;
}

/** 회차 수 상한 (서버 Policy.SEAT_MAX_ROUNDS) */
export const SEAT_MAX_ROUNDS = 30;

export function registerTicketing(input: TicketingInput) {
  return apiFetch<{ eventId: number; ticketingId: number; roundCount: number }>('/api/partner/ticketing', {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

/** [P-03] 등록한 티켓팅 수정 화면 */
export interface TicketingEditView {
  ticketingId: number;
  eventId: number;
  status: string;
  rejectReason: string | null;
  title: string;
  category: string;
  description: string | null;
  posterUrl: string | null;
  venue: string | null;
  address: string | null;
  startDate: string;
  endDate: string;
  bookingOpensAt: string;
  bookingClosesAt: string;
  maxPerMember: number;
  version: number;
  editorDraft: string | null;
  layout: LayoutPayload & { seatCount: number };
  /** [P][T] 회차가 없는 예전 티켓팅은 []. 시각은 'HH:mm' 또는 'HH:mm:ss' */
  rounds: (TicketingRoundInput & { roundNo: number; ticketingId: number })[];
  editable: boolean;
  blockedReason: string | null;
  notice: string | null;
  tags: string[];
  /** [T-18][P] false면 일반예매로 등록한 좌석 행사 */
  useWaitingRoom: boolean;
}

export function fetchTicketingForEdit(ticketingId: number, signal?: AbortSignal) {
  return apiFetch<TicketingEditView>(`/api/partner/ticketing/${ticketingId}`, { signal });
}

export function updateTicketing(ticketingId: number, version: number, ticketing: TicketingInput) {
  return apiFetch<{ eventId: number; ticketingId: number; version: number; status: string }>(
    `/api/partner/ticketing/${ticketingId}`,
    { method: 'PUT', body: JSON.stringify({ version, ticketing }) },
  );
}

/** 다른 곳에서 먼저 저장해 다시 불러와야 하는 거절인지 (서버 code) */
export function isVersionConflict(error: unknown) {
  return error instanceof ApiError && error.status === 409
    && typeof error.body === 'object' && error.body !== null
    && (error.body as { code?: unknown }).code === 'VERSION_CONFLICT';
}
