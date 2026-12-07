import { apiFetch } from './http';
import type { PaymentCheckout, PgAuthorization } from './payment';

/** [T-06][T-07][T-08] 좌석 선점 → 결제 요청 → 예매 확정 대기 API */

export type SeatState = 'AVAILABLE' | 'HOLD' | 'BOOKED';

export interface SeatStatus {
  seatId: number;
  status: SeatState;
}

/** 서버 시각은 Asia/Seoul 기준 LocalDateTime 문자열 (오프셋 없음) */
export interface HoldResponse {
  reservationId: number;
  totalAmount: number;
  holdExpiresAt: string;
  serverNow: string;
  seatIds: number[];
  /** 이 시각이 지나면 취소할 수 없다 (공연 시작 24시간 전). 지났으면 결제 전에 동의를 받는다 */
  cancelDeadline: string;
  /** 테스트 환경에서만 true. 결제 건너뛰기 버튼을 보여 준다 */
  paymentSkipAllowed: boolean;
}

export type DisplayStatus = 'HOLDING' | 'CONFIRMING' | 'CONFIRMED' | 'FAILED' | 'EXPIRED' | 'CANCELLED';

export interface ReservationStatus {
  reservationId: number;
  displayStatus: DisplayStatus;
  reservationStatus: string;
  paymentStatus: string | null;
  totalAmount: number;
  holdExpiresAt: string | null;
  serverNow: string;
  /** 결제 서버가 결제를 시작하지 못하고 거절한 사유. 이때 상태는 HOLDING이고 선점 시간 안에 다시 결제할 수 있다 */
  paymentError?: string | null;
}

/** [T-06][T-07] 이 회차의 내 선점(결제 전·결제 중). 예매 화면에 다시 들어왔을 때 이어서 결제하거나 포기한다 */
export interface MyHold extends HoldResponse {
  /** HOLDING: 결제 전 / CONFIRMING: 결제 처리 중 */
  displayStatus: DisplayStatus;
  paymentError: string | null;
}

/** 내 선점이 없으면 undefined (204) */
export function fetchMyHold(ticketingId: string, signal?: AbortSignal) {
  return apiFetch<MyHold | undefined>(`/api/ticketing/${encodeURIComponent(ticketingId)}/holds/mine`, { signal });
}

/** [T-06] 선점 포기. 좌석은 취소표 대기자 배정을 먼저 거쳐 반환된다 */
export function releaseHold(reservationId: number) {
  return apiFetch<ReservationStatus>(`/api/ticketing/reservations/${reservationId}/release`, { method: 'POST' });
}

export function fetchSeatStatuses(ticketingId: string, signal?: AbortSignal) {
  return apiFetch<SeatStatus[]>(`/api/ticketing/${encodeURIComponent(ticketingId)}/seats`, { signal });
}

export function holdSeats(ticketingId: string, seatIds: number[]) {
  return apiFetch<HoldResponse>(`/api/ticketing/${encodeURIComponent(ticketingId)}/holds`, {
    method: 'POST', body: JSON.stringify({ seatIds }),
  });
}

/** 결제창을 열기 전: 선점을 결제 제한 시간만큼 연장하고 결제창에 넘길 주문 키·금액을 받는다 */
export function checkoutPayment(reservationId: number, agreeNoCancel: boolean) {
  return apiFetch<PaymentCheckout>(`/api/ticketing/reservations/${reservationId}/payment/checkout`, {
    method: 'POST', body: JSON.stringify({ agreeNoCancel }),
  });
}

/** 승인 요청. 토스는 결제창 인증 결과(authorization)를 함께 보낸다 */
export function requestPayment(reservationId: number, agreeNoCancel: boolean, authorization?: PgAuthorization) {
  return apiFetch<ReservationStatus>(`/api/ticketing/reservations/${reservationId}/payment`, {
    method: 'POST', body: JSON.stringify({ agreeNoCancel, ...authorization }),
  });
}

/** [T-07] 테스트 환경 전용: 결제창 없이 예매 확정 (서버가 허용할 때만 동작) */
export function skipPayment(reservationId: number, agreeNoCancel: boolean) {
  return apiFetch<ReservationStatus>(`/api/ticketing/reservations/${reservationId}/payment/skip`, {
    method: 'POST', body: JSON.stringify({ agreeNoCancel }),
  });
}

export function fetchReservationStatus(reservationId: number, signal?: AbortSignal) {
  return apiFetch<ReservationStatus>(`/api/ticketing/reservations/${reservationId}`, { signal });
}

/** 서버가 준 만료 시각까지 남은 시간을 이 브라우저 시계 기준 마감 시각으로 바꾼다 (PC 시계가 틀려도 영향 없음) */
export function localDeadline(expiresAt: string | null, serverNow: string) {
  if (!expiresAt) return null;
  return Date.now() + (Date.parse(expiresAt) - Date.parse(serverNow));
}
