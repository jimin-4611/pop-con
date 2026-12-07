import { useCallback, useEffect, useState } from 'react';
import { CheckCircle2, CreditCard, Loader2, XCircle } from 'lucide-react';
import {
  checkoutPayment, fetchReservationStatus, localDeadline, requestPayment, skipPayment,
  type DisplayStatus, type HoldResponse, type ReservationStatus,
} from '../api/ticketingBooking';
import { isPaymentWindowClosed, openTossPayment } from '../api/payment';
import { formatSeatPrice } from './ticketingSeat';
import { POLL_REQUEST_TIMEOUT_MS, SETTLE_MAX_ATTEMPTS, settleBackoff, startPolling } from '../utils/poll';

/**
 * [W-04][L-04] 구매권·당첨 좌석 결제. 서버가 만든 결제 전 예매(HoldResponse)를 일반 예매와 같은 결제 흐름(T-07)으로 결제한다.
 * 토스 결제창에서 돌아오면 PaymentReturnDialog가 승인을 마무리한다. 남은 시간은 서버가 준 만료 시각 기준.
 */

const finalStatuses: DisplayStatus[] = ['CONFIRMED', 'FAILED', 'EXPIRED', 'CANCELLED'];

type Stage = 'held' | 'confirming' | DisplayStatus;

const errorMessage = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';

function formatRemaining(ms: number) {
  const seconds = Math.max(0, Math.ceil(ms / 1000));
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  const rest = String(seconds % 60).padStart(2, '0');
  return hours > 0 ? `${hours}:${String(minutes).padStart(2, '0')}:${rest}` : `${minutes}:${rest}`;
}

export function OfferPaymentPanel({ hold, title, seatLabel, onFinished }: {
  hold: HoldResponse;
  title: string;
  /** 좌석 이름 목록 (예: "A1, A2") */
  seatLabel: string;
  /** 결제가 끝났거나(성공·실패) 닫을 때. 목록을 다시 불러온다 */
  onFinished: () => void;
}) {
  const [stage, setStage] = useState<Stage>('held');
  const [deadline, setDeadline] = useState(() => localDeadline(hold.holdExpiresAt, hold.serverNow));
  const [now, setNow] = useState(Date.now());
  const [agreeNoCancel, setAgreeNoCancel] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [slow, setSlow] = useState(false);
  const noCancel = Date.parse(hold.cancelDeadline) <= Date.parse(hold.serverNow);

  const apply = useCallback((status: ReservationStatus) => {
    if (finalStatuses.includes(status.displayStatus)) setStage(status.displayStatus);
    else if (status.displayStatus === 'CONFIRMING') setStage('confirming');
    else setDeadline(localDeadline(status.holdExpiresAt, status.serverNow));
  }, []);

  useEffect(() => {
    if (stage !== 'held') return;
    const timer = setInterval(() => setNow(Date.now()), 500);
    return () => clearInterval(timer);
  }, [stage]);

  // 확정될 때까지 간격을 늘려 가며 확인하고, 너무 오래 걸리면 멈추고 내 티켓에서 확인하게 한다
  useEffect(() => {
    if (stage !== 'confirming') return;
    setSlow(false);
    return startPolling({
      immediate: false,
      delayMs: settleBackoff,
      maxAttempts: SETTLE_MAX_ATTEMPTS,
      timeoutMs: POLL_REQUEST_TIMEOUT_MS,
      onExhausted: () => setSlow(true),
      run: signal => fetchReservationStatus(hold.reservationId, signal).then(status => {
        // 결제 서버가 거절하면 예매·선점은 그대로라 결제 화면으로 돌아가 사유를 보여 주고 다시 결제하게 한다
        if (status.displayStatus === 'HOLDING' && status.paymentError) {
          setMessage(status.paymentError);
          setNow(Date.now());
          setDeadline(localDeadline(status.holdExpiresAt, status.serverNow));
          setStage('held');
          return null;
        }
        apply(status);
      }),
    });
  }, [stage, hold.reservationId, apply]);

  async function pay(skip = false) {
    setBusy(true);
    setMessage('');
    try {
      if (skip) {
        apply(await skipPayment(hold.reservationId, agreeNoCancel));
        return;
      }
      const checkout = await checkoutPayment(hold.reservationId, agreeNoCancel);
      if (!checkout.paymentStatus && checkout.provider === 'TOSS') {
        await openTossPayment(checkout, 'reservation', hold.reservationId, agreeNoCancel);
        return;
      }
      const status = checkout.paymentStatus
        ? await fetchReservationStatus(hold.reservationId)
        : await requestPayment(hold.reservationId, agreeNoCancel);
      // 거절 사유는 결제 요청 응답이 아니라 확정 대기에서 한 주기 뒤 조회부터 본다: 다시 결제할 때 응답에 이전 거절이 남아 있을 수 있다
      if (status.displayStatus === 'HOLDING' && status.paymentError) setStage('confirming');
      else apply(status);
    } catch (error) {
      setMessage(isPaymentWindowClosed(error) ? '결제를 취소했어요. 남은 시간 안에 다시 결제할 수 있어요.' : errorMessage(error));
      fetchReservationStatus(hold.reservationId).then(apply).catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }

  const remaining = deadline === null ? null : deadline - now;
  const summary = (
    <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5 text-sm">
      <dt className="text-stone-500">행사</dt><dd className="break-words font-semibold">{title}</dd>
      <dt className="text-stone-500">좌석</dt><dd className="break-words">{seatLabel}</dd>
      <dt className="text-stone-500">결제 금액</dt><dd className="font-semibold">{formatSeatPrice(hold.totalAmount)}</dd>
    </dl>
  );

  if (stage === 'held') {
    return (
      <section aria-label="구매권 결제" className="space-y-3 rounded-xl border-2 border-stone-900 bg-white p-4">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h3 className="text-sm font-black">결제하기</h3>
          {remaining !== null && (
            <p className={`text-sm font-semibold tabular-nums ${remaining < 60_000 ? 'text-rose-700' : 'text-stone-700'}`}>
              남은 시간 {formatRemaining(remaining)}
            </p>
          )}
        </div>
        {summary}
        {noCancel && (
          <label className="flex cursor-pointer items-start gap-2 rounded-lg border border-amber-300 bg-amber-50 p-3 text-sm">
            <input type="checkbox" checked={agreeNoCancel} onChange={e => setAgreeNoCancel(e.target.checked)}
              className="mt-0.5 size-4 cursor-pointer accent-stone-900" />
            <span>공연 시작 24시간 전이 지나 <strong>예매 후 취소할 수 없어요.</strong> 양도만 가능하다는 데 동의해요.</span>
          </label>
        )}
        {message && <p role="alert" className="text-sm text-rose-800">{message}</p>}
        <button type="button" disabled={busy || (noCancel && !agreeNoCancel) || (remaining !== null && remaining <= 0)}
          onClick={() => pay()}
          className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-3 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-200 disabled:text-stone-500">
          {busy ? <Loader2 size={16} className="animate-spin" /> : <CreditCard size={16} />}
          {formatSeatPrice(hold.totalAmount)} 결제하기
        </button>
        <p className="text-center text-xs text-stone-500">테스트 결제예요. 실제로 돈이 나가지 않아요.</p>
        {hold.paymentSkipAllowed && (
          <div className="text-center">
            <button type="button" disabled={busy || (noCancel && !agreeNoCancel)} onClick={() => pay(true)}
              className="cursor-pointer rounded-md border border-dashed border-stone-300 px-2.5 py-1 text-[11px] font-semibold text-stone-500 hover:border-stone-500 hover:text-stone-800 disabled:cursor-default disabled:opacity-50">
              결제 건너뛰기 (테스트)
            </button>
          </div>
        )}
        <button type="button" onClick={onFinished}
          className="w-full cursor-pointer rounded-lg border border-stone-300 px-4 py-2 text-xs font-semibold text-stone-600 hover:bg-stone-50">
          나중에 결제하기 (남은 시간 안에 다시 열 수 있어요)
        </button>
      </section>
    );
  }

  if (stage === 'confirming' || stage === 'HOLDING' || stage === 'CONFIRMING') {
    return (
      <section role="status" className="space-y-3 rounded-xl border border-stone-200 bg-white p-4">
        <h3 className="flex items-center gap-2 text-sm font-bold"><Loader2 size={16} className="animate-spin" /> 예매 확정 대기 중</h3>
        {summary}
        <p className="text-xs text-stone-600">결제 승인을 처리하고 있어요. 이 화면을 닫아도 결과는 그대로 반영돼요.</p>
        {slow && <p className="text-sm text-stone-700">승인 결과가 늦어지고 있어요. 잠시 뒤 <a href="?tab=my-tickets" className="font-semibold underline">내 티켓</a>에서 확인해 주세요.</p>}
      </section>
    );
  }

  const confirmed = stage === 'CONFIRMED';
  const failText: Partial<Record<DisplayStatus, string>> = {
    FAILED: '결제가 승인되지 않았어요. 구매권 시간이 남아 있으면 다시 결제할 수 있어요.',
    EXPIRED: '구매 시간이 지나 좌석이 반환됐어요.',
    CANCELLED: '예매가 취소됐어요.',
  };
  return (
    <section role="status" className="space-y-3 rounded-xl border border-stone-200 bg-white p-4">
      <h3 className="flex items-center gap-2 text-sm font-bold">
        {confirmed ? <CheckCircle2 size={18} className="text-emerald-600" /> : <XCircle size={18} className="text-rose-600" />}
        {confirmed ? '예매가 확정됐어요' : '예매하지 못했어요'}
      </h3>
      {summary}
      {!confirmed && <p className="text-sm text-stone-700">{failText[stage]}</p>}
      {confirmed && (
        <a href="?tab=my-tickets"
          className="block w-full rounded-lg bg-stone-900 px-4 py-2.5 text-center text-sm font-bold text-white hover:bg-stone-700">
          내 티켓에서 QR 보기
        </a>
      )}
      <button type="button" onClick={onFinished}
        className="w-full cursor-pointer rounded-lg border border-stone-300 px-4 py-2 text-sm font-semibold hover:bg-stone-50">
        닫기
      </button>
    </section>
  );
}
