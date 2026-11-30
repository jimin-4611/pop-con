import { ANONYMOUS, loadTossPayments } from '@tosspayments/tosspayments-sdk';
import { paymentFailText } from '../utils/paymentFail';

/**
 * [T-07][T-21] 결제창. 결제 서버가 정한 PG(provider)에 따라
 * MOCK이면 결제창 없이 바로 승인을 요청하고, TOSS면 토스 결제창(테스트 모드)을 연 뒤 이 페이지로 돌아온다.
 */

export interface PaymentCheckout {
  provider: 'MOCK' | 'TOSS';
  clientKey: string | null;
  orderKey: string;
  amount: number;
  orderName: string;
  /** 이미 결제가 시작된 주문이면 그 상태. 결제창을 다시 열지 않는다 */
  paymentStatus: string | null;
}

/** 토스 결제창 인증 결과. 서버가 이 값으로 승인한다 */
export interface PgAuthorization {
  paymentKey: string;
  orderKey: string;
  amount: number;
}

/** reservation: 좌석 예매 / transfer: 양도 / funding·stay·entry: 펀딩 후원·숙소 예약·입장권 ([F][B-04][P]) */
export type PaymentKind = 'reservation' | 'transfer' | 'funding' | 'stay' | 'entry';

const PAYMENT_KINDS: readonly PaymentKind[] = ['reservation', 'transfer', 'funding', 'stay', 'entry'];

function isPaymentKind(value: string | null): value is PaymentKind {
  return PAYMENT_KINDS.some(kind => kind === value);
}

export type PaymentReturn =
  | { result: 'success'; kind: PaymentKind; id: number; agreeNoCancel: boolean; authorization: PgAuthorization }
  | { result: 'fail'; kind: PaymentKind; id: number; message: string };

const RETURN_PARAMS = ['payment', 'kind', 'id', 'agree', 'paymentType', 'paymentKey', 'orderId', 'amount', 'code', 'message'];

/** 토스 결제창을 연다. 인증이 끝나면 successUrl로, 실패하면 failUrl로 이 페이지가 바뀐다 */
export async function openTossPayment(checkout: PaymentCheckout, kind: PaymentKind, id: number, agreeNoCancel = false) {
  if (!checkout.clientKey) throw new Error('결제창을 열 수 없어요. (클라이언트 키 없음)');
  const returnUrl = (result: 'success' | 'fail') => {
    const url = new URL(window.location.href);
    RETURN_PARAMS.forEach(name => url.searchParams.delete(name));
    url.searchParams.set('payment', result);
    url.searchParams.set('kind', kind);
    url.searchParams.set('id', String(id));
    if (agreeNoCancel) url.searchParams.set('agree', '1');
    return url.toString();
  };
  const toss = await loadTossPayments(checkout.clientKey);
  const request = {
    amount: { currency: 'KRW', value: checkout.amount },
    orderId: checkout.orderKey,
    orderName: checkout.orderName,
    successUrl: returnUrl('success'),
    failUrl: returnUrl('fail'),
  };
  // 결제위젯 키(test_gck_)는 위젯 결제창, API 개별 연동 키(test_ck_)는 카드 결제창
  if (checkout.clientKey.startsWith('test_gck_')) {
    await toss.widgets({ customerKey: ANONYMOUS }).requestPaymentWindow(request);
  } else {
    await toss.payment({ customerKey: ANONYMOUS }).requestPayment({ method: 'CARD', ...request });
  }
}

/** 결제창에서 돌아온 경우 그 결과. 결제창을 사용자가 닫은 경우처럼 SDK가 던진 오류는 호출한 쪽이 처리한다 */
export function readPaymentReturn(search = window.location.search): PaymentReturn | null {
  const params = new URLSearchParams(search);
  const result = params.get('payment');
  const kind = params.get('kind');
  const id = Number(params.get('id'));
  if ((result !== 'success' && result !== 'fail') || !isPaymentKind(kind) || !Number.isInteger(id) || id <= 0) {
    return null;
  }
  if (result === 'fail') {
    return { result, kind, id, message: paymentFailText(params.get('code')) };
  }
  const paymentKey = params.get('paymentKey');
  const orderKey = params.get('orderId');
  const amount = Number(params.get('amount'));
  if (!paymentKey || !orderKey || !Number.isInteger(amount)) {
    return { result: 'fail', kind, id, message: '결제 결과를 확인하지 못했어요.' };
  }
  return { result, kind, id, agreeNoCancel: params.get('agree') === '1', authorization: { paymentKey, orderKey, amount } };
}

/** 결제 결과 파라미터를 주소에서 지운다 (새로고침해도 같은 승인을 다시 보내지 않게) */
export function clearPaymentReturn() {
  const url = new URL(window.location.href);
  RETURN_PARAMS.forEach(name => url.searchParams.delete(name));
  window.history.replaceState(window.history.state, '', url.toString());
}

/** 사용자가 결제창을 닫았을 때 SDK가 던지는 오류인지 */
export function isPaymentWindowClosed(error: unknown) {
  const code = typeof error === 'object' && error && 'code' in error ? String((error as { code: unknown }).code) : '';
  return code === 'USER_CANCEL' || code === 'PAY_PROCESS_CANCELED';
}
