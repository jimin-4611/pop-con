import { useEffect, useRef, useState } from 'react';
import { CreditCard, Loader2 } from 'lucide-react';
import {
  FINAL_ORDER_STATUSES, checkoutOrder, fetchOrderPayment, fetchOrderPaymentMode, payOrder, skipOrderPayment,
  type OrderKind, type OrderPaymentMode, type OrderPaymentStatus,
} from '../api/orderPayment';
import { isPaymentWindowClosed, openTossPayment } from '../api/payment';
import { POLL_REQUEST_TIMEOUT_MS, SETTLE_MAX_ATTEMPTS, settleBackoff, startPolling } from '../utils/poll';

/**
 * [F][B-04][P] 펀딩 후원·숙소 예약·입장권 결제 버튼. 좌석 예매(TicketingBookingFlow)와 같은 흐름이다.
 * 결제 준비 → 토스면 결제창으로 이동(돌아오면 PaymentReturnDialog가 승인), 모의 PG면 바로 승인 →
 * 확정(결제 결과 메시지)될 때까지 주문 상태를 조회한다. 결과가 정해지면 onSettled로 알린다.
 * 결제 기한 카운트다운과 주문 취소 버튼은 부르는 화면이 그린다.
 */

const errorText = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';
const isFinal = (status: OrderPaymentStatus) => FINAL_ORDER_STATUSES.includes(status.displayStatus);
const formatWon = (value: number) => `${value.toLocaleString('ko-KR')}원`;

export function OrderPaymentPanel({ kind, orderId, amount, expired = false, onSettled }: {
  kind: OrderKind;
  orderId: number;
  /** 서버가 계산해 주문에 저장한 금액 (표시용. 결제 금액은 서버가 다시 정한다) */
  amount: number;
  /** 서버 시각 기준 결제 기한이 지났으면 결제를 시작하지 않는다 */
  expired?: boolean;
  /** 확정·실패·만료·취소 중 하나로 정해졌을 때 */
  onSettled: (status: OrderPaymentStatus) => void;
}) {
  const [mode, setMode] = useState<OrderPaymentMode | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [slow, setSlow] = useState(false);
  const [message, setMessage] = useState('');
  const settledRef = useRef(onSettled);
  settledRef.current = onSettled;

  useEffect(() => {
    let alive = true;
    fetchOrderPaymentMode().then(result => { if (alive) setMode(result); })
      .catch(() => { if (alive) setMode({ online: false, skipAllowed: false }); });
    return () => { alive = false; };
  }, []);

  // 결제 후 확정될 때까지 서버 상태를 확인. 점점 간격을 늘리고, 너무 오래 걸리면 멈추고 안내한다
  useEffect(() => {
    if (!confirming) return;
    return startPolling({
      immediate: false,
      delayMs: settleBackoff,
      maxAttempts: SETTLE_MAX_ATTEMPTS,
      timeoutMs: POLL_REQUEST_TIMEOUT_MS,
      onExhausted: () => setSlow(true),
      run: async signal => {
        const status = await fetchOrderPayment(kind, orderId, signal);
        if (!isFinal(status)) return undefined;
        setConfirming(false);
        settledRef.current(status);
        return null;
      },
    });
  }, [confirming, kind, orderId]);

  function follow(status: OrderPaymentStatus) {
    if (isFinal(status)) settledRef.current(status);
    else if (status.displayStatus === 'CONFIRMING') setConfirming(true);
  }

  async function pay(skip = false) {
    setBusy(true);
    setMessage('');
    try {
      if (skip) {
        follow(await skipOrderPayment(kind, orderId));
        return;
      }
      const checkout = await checkoutOrder(kind, orderId);
      if (!checkout.paymentStatus && checkout.provider === 'TOSS') {
        await openTossPayment(checkout, kind, orderId);
        return;
      }
      follow(checkout.paymentStatus ? await fetchOrderPayment(kind, orderId) : await payOrder(kind, orderId));
    } catch (error) {
      setMessage(isPaymentWindowClosed(error) ? '결제를 취소했어요. 남은 시간 안에 다시 결제할 수 있어요.' : errorText(error));
      // 결제 요청이 실패해도 서버에서는 진행됐을 수 있으니 상태를 다시 확인
      fetchOrderPayment(kind, orderId).then(status => { if (status.displayStatus !== 'HOLDING') follow(status); })
        .catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }

  if (confirming) {
    return (
      <div role="status" className="space-y-1.5 rounded-lg border border-stone-200 bg-white p-3 text-xs text-stone-700">
        <p className="flex items-center gap-1.5 font-bold text-stone-900">
          <Loader2 className="h-3.5 w-3.5 animate-spin" /> 결제 확인 중
        </p>
        <p>결제 승인을 처리하고 있어요. 이 화면을 닫아도 결과는 그대로 반영돼요.</p>
        {slow && <p className="font-semibold">승인 결과가 늦어지고 있어요. 잠시 뒤 다시 확인해 주세요.</p>}
      </div>
    );
  }

  const online = mode?.online ?? false;
  return (
    <div className="space-y-1.5">
      {message && <p role="alert" className="text-[11px] font-bold text-rose-700">{message}</p>}
      <button type="button" disabled={busy || expired || !online} onClick={() => void pay()}
        className="flex w-full cursor-pointer items-center justify-center gap-1.5 rounded-lg bg-stone-900 px-3 py-2.5 text-xs font-black text-white hover:bg-stone-700 disabled:cursor-default disabled:opacity-40">
        {busy ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <CreditCard className="h-3.5 w-3.5" />}
        {mode && !online ? '결제 준비 중' : `${formatWon(amount)} 결제하기`}
      </button>
      {online
        ? <p className="text-center text-[11px] text-stone-500">테스트 결제예요. 실제로 돈이 나가지 않아요.</p>
        : mode && <p className="text-center text-[11px] text-stone-500">이 환경에는 결제 서버가 없어 결제할 수 없어요.</p>}
      {mode?.skipAllowed && (
        <div className="text-center">
          <button type="button" disabled={busy || expired} onClick={() => void pay(true)}
            className="cursor-pointer rounded-md border border-dashed border-stone-300 px-2.5 py-1 text-[11px] font-semibold text-stone-500 hover:border-stone-500 hover:text-stone-800 disabled:cursor-default disabled:opacity-50">
            결제 건너뛰기 (테스트)
          </button>
        </div>
      )}
    </div>
  );
}
