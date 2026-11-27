import { useEffect, useRef, useState } from 'react';
import { CheckCircle2, Loader2, XCircle } from 'lucide-react';
import { clearPaymentReturn, readPaymentReturn, type PaymentReturn } from '../api/payment';
import { fetchReservationStatus, requestPayment } from '../api/ticketingBooking';
import { acceptTransfer, fetchTransfer } from '../api/myTicketing';

/**
 * [T-07][T-08][T-21] 토스 결제창에서 돌아온 뒤. 인증 결과로 승인을 요청하고, 예매 확정(양도 성사)까지 상태를 확인한다.
 * 승인은 서버가 금액·주문 키를 다시 검증하고, 같은 주문은 한 번만 승인한다 (새로고침·중복 요청 안전).
 */

const POLL_MS = 1000;
const POLL_LIMIT = 60;

type View =
  | { kind: 'working'; text: string }
  | { kind: 'done'; ok: boolean; title: string; text: string };

const errorText = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';
const sleep = (ms: number) => new Promise(resolve => setTimeout(resolve, ms));

/** 예매: 확정 대기가 끝날 때까지 */
async function settleReservation(id: number, agreeNoCancel: boolean, authorization: Extract<PaymentReturn, { result: 'success' }>['authorization']): Promise<View> {
  let status = await requestPayment(id, agreeNoCancel, authorization);
  for (let i = 0; i < POLL_LIMIT && (status.displayStatus === 'CONFIRMING' || status.displayStatus === 'HOLDING'); i++) {
    await sleep(POLL_MS);
    status = await fetchReservationStatus(id);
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

  useEffect(() => {
    if (!payment || started.current) return;
    started.current = true;
    clearPaymentReturn();
    if (payment.result === 'fail') {
      setView({
        kind: 'done', ok: false, title: '결제가 완료되지 않았어요',
        text: `${payment.message} ${payment.kind === 'reservation' ? '선점 시간 안에 다시 결제하지 않으면 좌석은 자동으로 반환돼요.' : '기한 안에 다시 수락할 수 있어요.'}`,
      });
      return;
    }
    const settle = payment.kind === 'reservation'
      ? settleReservation(payment.id, payment.agreeNoCancel, payment.authorization)
      : settleTransfer(payment.id, payment.authorization);
    settle.then(setView).catch(error => setView({ kind: 'done', ok: false, title: '결제를 처리하지 못했어요', text: errorText(error) }));
  }, [payment]);

  if (!view) return null;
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
              <a href="?tab=my-tickets"
                className="flex-1 rounded-lg bg-stone-900 px-4 py-2.5 text-center text-sm font-bold text-white hover:bg-stone-700">
                내 티켓 보기
              </a>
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
