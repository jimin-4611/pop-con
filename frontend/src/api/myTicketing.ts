import { apiFetch } from './http';

/** [T-09][T-10][T-16][T-21] 내 예매·티켓·양도·검표 API. 시각은 서버(Asia/Seoul) LocalDateTime 문자열 */

export interface ReservationSeat {
  reservationItemId: number;
  seatName: string;
  unitPrice: number;
  status: 'CONFIRMED' | 'CANCELLED';
  ticketId: number | null;
  ticketStatus: 'ISSUED' | 'TRANSFERRING' | 'USED' | 'VOID' | null;
  receivedByTransfer: boolean;
  transferId: number | null;
  transferStatus: TransferStatus | null;
  transferPartnerNickname: string | null;
  transferExpiresAt: string | null;
  cancellable: boolean;
  transferable: boolean;
}

export interface Refund {
  reason: 'CANCEL' | 'TRANSFER' | 'TRANSFER_VOID';
  amount: number;
  fee: number;
  status: 'REQUESTED' | 'DONE';
  requestedAt: string;
}

export interface ReservationSummary {
  reservationId: number;
  reservationNo: string;
  ticketingId: number;
  eventTitle: string;
  venue: string | null;
  showStartsAt: string;
  status: 'CONFIRMED' | 'CANCELLED';
  totalAmount: number;
  createdAt: string;
  cancelDeadline: string;
  transferDeadline: string;
  seats: ReservationSeat[];
  refunds: Refund[];
}

export interface Page<T> {
  content: T[];
  totalCount: number;
  page: number;
  size: number;
  totalPages: number;
}

export type TransferStatus = 'PENDING' | 'PAYING' | 'COMPLETED' | 'DECLINED' | 'CANCELLED' | 'EXPIRED' | 'FAILED';

export interface TransferView {
  transferId: number;
  ticketId: number;
  status: TransferStatus;
  price: number;
  expiresAt: string;
  senderMemberId: number;
  senderNickname: string;
  recipientMemberId: number;
  recipientNickname: string;
  eventTitle: string;
  seatName: string;
  showStartsAt: string;
  paymentStatus: string | null;
  newTicketId: number | null;
}

export interface TicketQr {
  ticketId: number;
  status: 'ISSUED' | 'TRANSFERRING' | 'USED' | 'VOID';
  eventTitle: string;
  venue: string | null;
  seatName: string;
  showStartsAt: string;
  usedAt: string | null;
  payload: string | null;
  /** 지금 QR이 바뀌는 시각 (epoch ms, 서버 시계) */
  windowEndsAt: number;
  serverNow: number;
}

export interface CheckinSummary {
  ticketingId: number;
  eventTitle: string;
  showStartsAt: string;
  showEndsAt: string;
  opensAt: string;
  open: boolean;
  issued: number;
  used: number;
}

export interface CheckinResult {
  ok: boolean;
  reason: string | null;
  ticketId: number | null;
  seatName: string | null;
  holderNickname: string | null;
  usedAt: string | null;
  issued: number;
  used: number;
}

export function fetchMyReservations(page: number, signal?: AbortSignal) {
  const params = new URLSearchParams({ page: String(page), size: '5' });
  return apiFetch<Page<ReservationSummary>>(`/api/my/reservations?${params}`, { signal });
}

export function cancelReservation(reservationId: number, reservationItemIds: number[]) {
  return apiFetch<{ reservationId: number; reservationStatus: string; refundAmount: number; fee: number }>(
    `/api/my/reservations/${reservationId}/cancel`, { method: 'POST', body: JSON.stringify({ reservationItemIds }) });
}

export function fetchTicketQr(ticketId: number, signal?: AbortSignal) {
  return apiFetch<TicketQr>(`/api/my/tickets/${ticketId}/qr`, { signal });
}

export function createTransfer(ticketId: number, recipientLoginId: string) {
  return apiFetch<TransferView>(`/api/my/tickets/${ticketId}/transfers`, {
    method: 'POST', body: JSON.stringify({ recipientLoginId }),
  });
}

export function fetchIncomingTransfers(signal?: AbortSignal) {
  return apiFetch<TransferView[]>('/api/my/transfers/incoming', { signal });
}

export function fetchTransfer(transferId: number, signal?: AbortSignal) {
  return apiFetch<TransferView>(`/api/my/transfers/${transferId}`, { signal });
}

export function transferAction(transferId: number, action: 'cancel' | 'decline' | 'accept') {
  return apiFetch<TransferView>(`/api/my/transfers/${transferId}/${action}`, { method: 'POST' });
}

export function fetchCheckinSummary(ticketingId: string, signal?: AbortSignal) {
  return apiFetch<CheckinSummary>(`/api/partner/ticketing/${encodeURIComponent(ticketingId)}/checkin`, { signal });
}

export function checkinTicket(ticketingId: string, payload: string) {
  return apiFetch<CheckinResult>(`/api/partner/ticketing/${encodeURIComponent(ticketingId)}/checkin`, {
    method: 'POST', body: JSON.stringify({ payload }),
  });
}

const dateTime = new Intl.DateTimeFormat('ko-KR', {
  month: 'long', day: 'numeric', weekday: 'short', hour: '2-digit', minute: '2-digit',
});

/** 서버 LocalDateTime(한국 시간) 표시 */
export function formatServerTime(value: string | null) {
  return value ? dateTime.format(new Date(value)) : '-';
}

export const won = (value: number) => `${value.toLocaleString('ko-KR')}원`;
