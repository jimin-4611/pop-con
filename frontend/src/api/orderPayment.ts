import { apiFetch } from './http';
import type { PaymentCheckout, PgAuthorization } from './payment';

/**
 * [F][B-04][P] 펀딩 후원·숙소 예약·입장권 결제. 좌석 예매와 같은 결제 서버 흐름이다
 * (결제 준비 → 토스 결제창 또는 모의 PG 바로 승인 → 결과 메시지로 확정되면 상태 조회에 나타난다).
 * 금액은 서버가 주문에서 다시 계산한다. 화면은 금액을 보내지 않는다 (토스 인증 결과의 금액만 대조용으로 넘긴다).
 */

export type OrderKind = 'funding' | 'stay' | 'entry';

export type OrderDisplayStatus = 'HOLDING' | 'CONFIRMING' | 'CONFIRMED' | 'FAILED' | 'EXPIRED' | 'CANCELLED';

export const FINAL_ORDER_STATUSES: OrderDisplayStatus[] = ['CONFIRMED', 'FAILED', 'EXPIRED', 'CANCELLED'];

/** 서버 시각은 Asia/Seoul 기준 LocalDateTime 문자열 (오프셋 없음) */
export interface OrderPaymentStatus {
  orderType: OrderKind;
  orderId: number;
  displayStatus: OrderDisplayStatus;
  orderStatus: string;
  paymentStatus: string | null;
  amount: number;
  expiresAt: string | null;
  serverNow: string;
}

/** online: 결제 서버가 있는 환경 / skipAllowed: 결제 건너뛰기(테스트) 허용 */
export interface OrderPaymentMode {
  online: boolean;
  skipAllowed: boolean;
}

let modeRequest: Promise<OrderPaymentMode> | null = null;

/** 환경 설정이라 화면을 다시 열어도 한 번만 묻는다 (실패하면 다음에 다시 묻는다) */
export function fetchOrderPaymentMode(): Promise<OrderPaymentMode> {
  modeRequest ??= apiFetch<OrderPaymentMode>('/api/my/order-payments/mode').catch(error => {
    modeRequest = null;
    throw error;
  });
  return modeRequest;
}

const base = (kind: OrderKind, orderId: number) => `/api/my/order-payments/${kind}/${orderId}`;

export function fetchOrderPayment(kind: OrderKind, orderId: number, signal?: AbortSignal) {
  return apiFetch<OrderPaymentStatus>(base(kind, orderId), { signal });
}

/** 결제창을 열기 전: 결제 서버가 주문을 확인하고 결제창에 넘길 주문 키·금액을 정한다 */
export function checkoutOrder(kind: OrderKind, orderId: number) {
  return apiFetch<PaymentCheckout>(`${base(kind, orderId)}/checkout`, { method: 'POST' });
}

/** 승인 요청. 토스는 결제창 인증 결과(authorization)를 함께 보낸다 */
export function payOrder(kind: OrderKind, orderId: number, authorization?: PgAuthorization) {
  return apiFetch<OrderPaymentStatus>(`${base(kind, orderId)}/pay`, {
    method: 'POST', body: JSON.stringify({ ...authorization }),
  });
}

/** 테스트 환경 전용: 결제창 없이 확정 (서버가 허용할 때만 동작) */
export function skipOrderPayment(kind: OrderKind, orderId: number) {
  return apiFetch<OrderPaymentStatus>(`${base(kind, orderId)}/skip`, { method: 'POST' });
}
