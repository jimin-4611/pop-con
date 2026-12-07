import { useEffect, useRef, useState } from 'react';
import { CheckCircle2, Loader2, XCircle } from 'lucide-react';
import { clearPaymentReturn, readPaymentReturn, type PaymentKind, type PaymentReturn } from '../api/payment';
import { fetchReservationStatus, requestPayment } from '../api/ticketingBooking';
import { acceptTransfer, fetchTransfer } from '../api/myTicketing';
import { FINAL_ORDER_STATUSES, fetchOrderPayment, payOrder, type OrderKind } from '../api/orderPayment';
import { useBlockBackground, useEscapeToClose } from '../utils/modalBackground';

/**
 * [T-07][T-08][T-21][F][B-04][P] 토스 결제창에서 돌아온 뒤. 인증 결과로 승인을 요청하고,
 * 예매 확정(양도 성사, 후원·숙소 예약·입장권 확정)까지 상태를 확인한다.
 * 승인은 서버가 금액·주문 키를 다시 검증하고, 같은 주문은 한 번만 승인한다 (새로고침·중복 요청 안전).
 */

const POLL_MS = 1000;
const POLL_LIMIT = 60;

type View =
  | { kind: 'working'; text: string }
  | { kind: 'done'; ok: boolean; title: string; text: string };

/** 결제가 끝난 뒤 확인하러 갈 곳 */
const RESULT_LINKS: Record<PaymentKind, { href: string; label: string } | null> = {
  reservation: { href: '?tab=my-tickets', label: '내 티켓 보기' },
  transfer: { href: '?tab=my-tickets', label: '내 티켓 보기' },
  funding: { href: '?tab=my-fundings', label: '내 후원 보기' },
  stay: { href: '?tab=my-stays', label: '내 숙소 예약 보기' },
  entry: { href: '?tab=my-tickets', label: '내 입장권 보기' },
};

/** 주어 (받침에 맞춘 조사 포함) */
const ORDER_SUBJECTS: Record<OrderKind, string> = { funding: '후원이', stay: '숙소 예약이', entry: '입장권 예매가' };

const RESERVATION_RETRY_TEXT = '선점 시간 안에 다시 결제하지 않으면 좌석은 자동으로 반환돼요.';

const errorText = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';
const sleep = (ms: number) => new Promise(resolve => setTimeout(resolve, ms));

/** [F][B-04][P] 후원·숙소 예약·입장권: 결제 결과 메시지로 확정될 때까지 */
async function settleOrder(kind: OrderKind, id: number, authorization: Extract<PaymentReturn, { result: 'success' }>['authorization']): Promise<View> {
  let status = await payOrder(kind, id, authorization);
  for (let i = 0; i < POLL_LIMIT && !FINAL_ORDER_STATUSES.includes(status.displayStatus); i++) {
    await sleep(POLL_MS);
    status = await fetchOrderPayment(kind, id);
  }
  const subject = ORDER_SUBJECTS[kind];
  switch (status.displayStatus) {
    case 'CONFIRMED': return { kind: 'done', ok: true, title: `${subject} 확정됐어요`, text: '' };
    case 'FAILED': return { kind: 'done', ok: false, title: '결제가 승인되지 않았어요', text: `${subject} 취소되고 잡아 둔 수량은 반환됐어요. 돈은 나가지 않았어요.` };
    case 'EXPIRED': return { kind: 'done', ok: false, title: '결제 시간이 지났어요', text: '잡아 둔 수량이 반환됐어요. 다시 주문해 주세요.' };
    case 'CANCELLED': return { kind: 'done', ok: false, title: `${subject} 취소됐어요`, text: '결제한 금액은 자동으로 환불돼요.' };
    default: return { kind: 'done', ok: false, title: '결제 결과를 확인하는 중이에요', text: '승인 결과가 늦어지고 있어요. 잠시 뒤 다시 확인해 주세요.' };
  }
}

/** 예매: 확정 대기가 끝날 때까지 */
async function settleReservation(id: number, agreeNoCancel: boolean, authorization: Extract<PaymentReturn, { result: 'success' }>['authorization']): Promise<View> {
  let status = await requestPayment(id, agreeNoCancel, authorization);
  for (let i = 0; i < POLL_LIMIT && (status.displayStatus === 'CONFIRMING' || status.displayStatus === 'HOLDING'); i++) {
    await sleep(POLL_MS);
    status = await fetchReservationStatus(id);
    // 결제 서버가 결제를 시작하지 못하고 거절함 → 예매·선점은 그대로라 결제 취소와 같은 안내로 끝낸다.
    // 승인 요청 응답은 보지 않는다: 다시 결제할 때 응답에 이전 거절 사유가 남아 있을 수 있다
    if (status.displayStatus === 'HOLDING' && status.paymentError) {
      return { kind: 'done', ok: false, title: '결제가 완료되지 않았어요', text: `${status.paymentError} ${RESERVATION_RETRY_TEXT}` };
    }
  }
  switch (status.displayStatus) {
    case 'CONFIRMED': return { kind: 'done', ok: true, title: '예매가 확정됐어요', text: `예매 번호 ${id}. 내 티켓에서 QR을 볼 수 있어요.` };
    case 'FAILED': return { kind: 'done', ok: false, title: '결제가 승인되지 않았어요', text: '예매가 취소되고 좌석은 반환됐어요. 돈은 나가지 않았어요.' };
    case 'EXPIRED': return { kind: 'done', ok: false, title: '선점 시간이 지났어요', text: '좌석이 반환됐어요. 좌석을 다시 골라 주세요.' };
    case 'CANCELLED': return { kind: 'done', ok: false, title: '예매가 취소됐어요', text: '' };
    default: return { kind: 'done', ok: false, title: '결제 결과를 확인하는 중이에요', text: '승인 결과가 늦어지고 있어요. 잠시 뒤 내 티켓에서 확인해 주세요.' };
  }
}

/** 양도: 성사될 때까지 */
async function settleTransfer(id: number, authorization: Extract<PaymentReturn, { result: 'success' }>['authorization']): Promise<View> {
  let transfer = await acceptTransfer(id, authorization);
  for (let i = 0; i < POLL_LIMIT && transfer.status === 'PAYING'; i++) {
    await sleep(POLL_MS);
    transfer = await fetchTransfer(id);
  }
  if (transfer.status === 'COMPLETED') return { kind: 'done', ok: true, title: '양도받았어요', text: '내 티켓에서 새 티켓을 확인하세요.' };
  if (transfer.status === 'PAYING') return { kind: 'done', ok: false, title: '결제 결과를 확인하는 중이에요', text: '잠시 뒤 내 티켓에서 확인해 주세요.' };
  return { kind: 'done', ok: false, title: '양도가 성사되지 않았어요', text: '결제한 금액은 자동으로 환불돼요.' };
}

export function PaymentReturnDialog() {
  // 첫 렌더에서 읽는다 (App의 주소 동기화가 쿼리를 바꾸기 전에)
  const [payment] = useState(() => readPaymentReturn());
  const [view, setView] = useState<View | null>(() => payment && { kind: 'working', text: '결제 승인을 요청하고 있어요.' });
  const started = useRef(false);
  // App 바깥 줄에 그려지는 창: 떠 있는 동안 뒤쪽 화면을 막는다. 결과가 나온 뒤에만 Esc로 닫는다 (닫기 버튼과 같게)
  useBlockBackground(view !== null);
  useEscapeToClose(view?.kind === 'done', () => setView(null));

  useEffect(() => {
    if (!payment || started.current) return;
    started.current = true;
    clearPaymentReturn();
    if (payment.result === 'fail') {
      const retry = payment.kind === 'reservation' ? RESERVATION_RETRY_TEXT
        : payment.kind === 'transfer' ? '기한 안에 다시 수락할 수 있어요.'
        : '결제 시간 안에 다시 결제하지 않으면 잡아 둔 수량은 자동으로 반환돼요.';
      setView({ kind: 'done', ok: false, title: '결제가 완료되지 않았어요', text: `${payment.message} ${retry}` });
      return;
    }
    const settle = payment.kind === 'reservation'
      ? settleReservation(payment.id, payment.agreeNoCancel, payment.authorization)
      : payment.kind === 'transfer'
        ? settleTransfer(payment.id, payment.authorization)
        : settleOrder(payment.kind, payment.id, payment.authorization);
    settle.then(setView).catch(error => setView({ kind: 'done', ok: false, title: '결제를 처리하지 못했어요', text: errorText(error) }));
  }, [payment]);

  if (!view) return null;
  const link = payment ? RESULT_LINKS[payment.kind] : null;
  return (
    <div className="fixed inset-0 z-[100] flex items-center justify-center bg-stone-900/50 p-4">
      <section role="dialog" aria-modal="true" aria-labelledby="payment-return-title"
        className="w-full max-w-sm space-y-4 rounded-2xl bg-white p-6 text-stone-900 shadow-xl">
        {view.kind === 'working' ? (
          <h2 id="payment-return-title" role="status" className="flex items-center gap-2 text-base font-bold">
            <Loader2 size={18} className="animate-spin" /> {view.text}
          </h2>
        ) : (
          <>
            <h2 id="payment-return-title" className="flex items-center gap-2 text-base font-bold">
              {view.ok ? <CheckCircle2 size={20} className="text-emerald-600" /> : <XCircle size={20} className="text-rose-600" />}
              {view.title}
            </h2>
            {view.text && <p className="text-sm text-stone-700">{view.text}</p>}
            <div className="flex gap-2">
              {link && (
                <a href={link.href}
                  className="flex-1 rounded-lg bg-stone-900 px-4 py-2.5 text-center text-sm font-bold text-white hover:bg-stone-700">
                  {link.label}
                </a>
              )}
              <button type="button" onClick={() => setView(null)}
                className="flex-1 cursor-pointer rounded-lg border border-stone-300 px-4 py-2.5 text-sm font-semibold hover:bg-stone-50">
                닫기
              </button>
            </div>
          </>
        )}
        <p className="text-center text-xs text-stone-500">테스트 결제예요. 실제로 돈이 나가지 않아요.</p>
      </section>
    </div>
  );
}
