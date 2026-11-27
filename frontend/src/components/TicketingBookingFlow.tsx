import { useCallback, useEffect, useMemo, useState } from 'react';
import { CheckCircle2, CreditCard, Loader2, XCircle } from 'lucide-react';
import type { TicketingLayout } from '../api/ticketing';
import { ApiError } from '../api/http';
import {
  checkoutPayment, fetchReservationStatus, fetchSeatStatuses, holdSeats, localDeadline, requestPayment, skipPayment,
  type DisplayStatus, type ReservationStatus, type SeatState,
} from '../api/ticketingBooking';
import { isPaymentWindowClosed, openTossPayment } from '../api/payment';
import { formatSeatPrice } from './ticketingSeat';
import { TicketingLayoutInfo } from './TicketingLayoutInfo';

/** [T-06] 좌석 선점 → [T-07] 결제 요청 → [T-08] 예매 확정 대기. 시각 판단은 모두 서버가 준 값 기준 */

const SEAT_REFRESH_MS = 3000;
const STATUS_POLL_MS = 1000;
const finalStatuses: DisplayStatus[] = ['CONFIRMED', 'FAILED', 'EXPIRED', 'CANCELLED'];

type Stage =
  | { kind: 'select' }
  | { kind: 'held'; reservationId: number; seatIds: number[]; totalAmount: number; deadline: number | null; noCancel: boolean; skipAllowed: boolean }
  | { kind: 'confirming'; reservationId: number; seatIds: number[]; totalAmount: number }
  | { kind: 'done'; reservationId: number; seatIds: number[]; totalAmount: number; status: DisplayStatus };

const errorMessage = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';

function requiresReentry(error: unknown) {
  return error instanceof ApiError && error.status === 403 && error.message.includes('대기실');
}

function formatRemaining(ms: number) {
  const seconds = Math.max(0, Math.ceil(ms / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}

export function TicketingBookingFlow({ ticketingId, layout, maxPerMember, onReenter }: {
  ticketingId: string;
  layout: TicketingLayout | null;
  maxPerMember: number;
  /** 입장 시간이 지나 대기실로 다시 가야 할 때 */
  onReenter: () => void;
}) {
  const [stage, setStage] = useState<Stage>({ kind: 'select' });
  const [unavailable, setUnavailable] = useState<ReadonlySet<number>>(new Set());
  const [statuses, setStatuses] = useState<ReadonlyMap<number, SeatState>>(new Map());
  const [agreeNoCancel, setAgreeNoCancel] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [needsReentry, setNeedsReentry] = useState(false);
  const [now, setNow] = useState(Date.now());

  const seatNames = useMemo(() => new Map(layout?.seats.map(seat => [seat.id, seat.name]) ?? []), [layout]);
  const namesOf = (ids: number[]) => ids.map(id => seatNames.get(id) ?? `#${id}`).join(', ');

  const refreshSeats = useCallback(async (signal?: AbortSignal) => {
    const result = await fetchSeatStatuses(ticketingId, signal);
    setUnavailable(new Set(result.filter(seat => seat.status !== 'AVAILABLE').map(seat => seat.seatId)));
    setStatuses(new Map(result.map(seat => [seat.seatId, seat.status])));
  }, [ticketingId]);

  // 좌석 고르는 동안 다른 사람이 가져간 좌석을 주기적으로 반영
  useEffect(() => {
    if (stage.kind !== 'select' || needsReentry) return;
    const controller = new AbortController();
    const load = () => refreshSeats(controller.signal).catch(error => {
      if (controller.signal.aborted || !requiresReentry(error)) return;
      setMessage(errorMessage(error));
      setNeedsReentry(true);
    });
    load();
    const timer = setInterval(load, SEAT_REFRESH_MS);
    return () => { controller.abort(); clearInterval(timer); };
  }, [stage.kind, needsReentry, refreshSeats]);

  // 선점 남은 시간 표시
  useEffect(() => {
    if (stage.kind !== 'held') return;
    const timer = setInterval(() => setNow(Date.now()), 250);
    return () => clearInterval(timer);
  }, [stage.kind]);

  const finish = useCallback((base: { reservationId: number; seatIds: number[]; totalAmount: number }, status: ReservationStatus) => {
    if (finalStatuses.includes(status.displayStatus)) {
      setStage({ kind: 'done', ...base, status: status.displayStatus });
    }
  }, []);

  // 결제 후 확정될 때까지 서버 상태를 확인
  useEffect(() => {
    if (stage.kind !== 'confirming') return;
    const controller = new AbortController();
    const base = { reservationId: stage.reservationId, seatIds: stage.seatIds, totalAmount: stage.totalAmount };
    const timer = setInterval(() => {
      fetchReservationStatus(stage.reservationId, controller.signal).then(status => finish(base, status)).catch(() => undefined);
    }, STATUS_POLL_MS);
    return () => { controller.abort(); clearInterval(timer); };
  }, [stage, finish]);

  // 선점 시간이 끝나면 서버에 상태를 물어 결과 화면으로
  const heldExpired = stage.kind === 'held' && stage.deadline !== null && now >= stage.deadline;
  useEffect(() => {
    if (!heldExpired || stage.kind !== 'held') return;
    const base = { reservationId: stage.reservationId, seatIds: stage.seatIds, totalAmount: stage.totalAmount };
    fetchReservationStatus(stage.reservationId)
      .then(status => status.displayStatus === 'HOLDING'
        ? setStage({ kind: 'done', ...base, status: 'EXPIRED' })
        : finalStatuses.includes(status.displayStatus) ? finish(base, status) : setStage({ kind: 'confirming', ...base }))
      .catch(() => setStage({ kind: 'done', ...base, status: 'EXPIRED' }));
  }, [heldExpired, stage, finish]);

  async function hold(seatIds: number[]) {
    setBusy(true);
    setMessage('');
    try {
      const result = await holdSeats(ticketingId, seatIds);
      setNow(Date.now());
      setAgreeNoCancel(false);
      setStage({
        kind: 'held', reservationId: result.reservationId, seatIds: result.seatIds,
        totalAmount: result.totalAmount, deadline: localDeadline(result.holdExpiresAt, result.serverNow),
        noCancel: Date.parse(result.cancelDeadline) <= Date.parse(result.serverNow),
        skipAllowed: result.paymentSkipAllowed,
      });
    } catch (error) {
      setMessage(errorMessage(error));
      if (requiresReentry(error)) setNeedsReentry(true);
      else refreshSeats().catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }

  async function pay(skip = false) {
    if (stage.kind !== 'held') return;
    const base = { reservationId: stage.reservationId, seatIds: stage.seatIds, totalAmount: stage.totalAmount };
    setBusy(true);
    setMessage('');
    try {
      // [T-07] 테스트 환경 전용: 결제창 없이 확정
      if (skip) {
        const status = await skipPayment(stage.reservationId, agreeNoCancel);
        if (finalStatuses.includes(status.displayStatus)) finish(base, status);
        else setStage({ kind: 'confirming', ...base });
        return;
      }
      // [T-07] 결제 준비(선점 연장) → 토스면 결제창으로 이동(돌아오면 PaymentReturnDialog가 승인), 모의 PG면 바로 승인
      const checkout = await checkoutPayment(stage.reservationId, agreeNoCancel);
      if (!checkout.paymentStatus && checkout.provider === 'TOSS') {
        await openTossPayment(checkout, 'reservation', stage.reservationId, agreeNoCancel);
        return;
      }
      const status = checkout.paymentStatus
        ? await fetchReservationStatus(stage.reservationId)
        : await requestPayment(stage.reservationId, agreeNoCancel);
      if (finalStatuses.includes(status.displayStatus)) finish(base, status);
      else setStage({ kind: 'confirming', ...base });
    } catch (error) {
      setMessage(isPaymentWindowClosed(error) ? '결제를 취소했어요. 남은 시간 안에 다시 결제할 수 있어요.' : errorMessage(error));
      // 결제 요청이 실패해도 서버에서는 진행됐을 수 있으니 상태를 다시 확인
      fetchReservationStatus(stage.reservationId).then(status => {
        if (status.displayStatus === 'CONFIRMING') setStage({ kind: 'confirming', ...base });
        // 결제를 시작하면 선점이 연장되므로 남은 시간을 서버 값으로 다시 맞춘다
        else if (status.displayStatus === 'HOLDING') setStage({ ...stage, deadline: localDeadline(status.holdExpiresAt, status.serverNow) });
        else finish(base, status);
      }).catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }

  function restart() {
    setMessage('');
    setStage({ kind: 'select' });
  }

  if (stage.kind === 'select') {
    return (
      <div className="space-y-3">
      <SeatAvailability layout={layout} statuses={statuses} />
      <TicketingLayoutInfo layout={layout} selectionLimit={maxPerMember} unavailableSeatIds={unavailable}
        selectionAction={seats => (
          <div className="space-y-2 pt-1">
            {message && <p role="alert" className="text-rose-800">{message}</p>}
            {needsReentry ? (
              <button type="button" onClick={onReenter}
                className="w-full cursor-pointer rounded-lg bg-stone-900 px-4 py-2.5 text-sm font-bold text-white hover:bg-stone-700">
                대기실 다시 들어가기
              </button>
            ) : (
              <button type="button" disabled={busy || seats.length === 0} onClick={() => hold(seats.map(seat => seat.id))}
                className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-2.5 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-200 disabled:text-stone-500">
                {busy && <Loader2 size={16} className="animate-spin" />}
                {seats.length === 0 ? '좌석을 골라 주세요' : `${seats.length}석 선점하기`}
              </button>
            )}
          </div>
        )} />
      </div>
    );
  }

  const summary = (
    <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2 text-sm">
      <dt className="text-stone-500">예매 번호</dt><dd className="tabular-nums">{stage.reservationId}</dd>
      <dt className="text-stone-500">좌석</dt><dd className="break-words font-semibold">{namesOf(stage.seatIds)}</dd>
      <dt className="text-stone-500">결제 금액</dt><dd className="font-semibold">{formatSeatPrice(stage.totalAmount)}</dd>
    </dl>
  );

  if (stage.kind === 'held') {
    const remaining = stage.deadline === null ? null : stage.deadline - now;
    return (
      <section aria-labelledby="booking-held-title" className="space-y-4 rounded-xl border border-stone-200 bg-white p-5">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h2 id="booking-held-title" className="text-base font-bold">좌석을 잡아 뒀어요</h2>
          {remaining !== null && <p className={`text-sm font-semibold tabular-nums ${remaining < 60_000 ? 'text-rose-700' : 'text-stone-700'}`}
            aria-live="off">남은 시간 {formatRemaining(remaining)}</p>}
        </div>
        {summary}
        <p className="text-xs text-stone-600">시간 안에 결제하지 않으면 좌석이 반환돼요. 결제를 시작하면 결제 제한 시간만큼 한 번 연장돼요.</p>
        {stage.noCancel && (
          <label className="flex cursor-pointer items-start gap-2 rounded-lg border border-amber-300 bg-amber-50 p-3 text-sm">
            <input type="checkbox" checked={agreeNoCancel} onChange={e => setAgreeNoCancel(e.target.checked)}
              className="mt-0.5 size-4 cursor-pointer accent-stone-900" />
            <span>공연 시작 24시간 전이 지나 <strong>예매 후 취소할 수 없어요.</strong> 양도만 가능하다는 데 동의해요.</span>
          </label>
        )}
        {message && <p role="alert" className="text-sm text-rose-800">{message}</p>}
        <button type="button" disabled={busy || (stage.noCancel && !agreeNoCancel)} onClick={() => pay()}
          className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-3 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-200 disabled:text-stone-500">
          {busy ? <Loader2 size={16} className="animate-spin" /> : <CreditCard size={16} />}
          {formatSeatPrice(stage.totalAmount)} 결제하기
        </button>
        <p className="text-center text-xs text-stone-500">테스트 결제예요. 실제로 돈이 나가지 않아요.</p>
        {stage.skipAllowed && (
          <div className="text-center">
            <button type="button" disabled={busy || (stage.noCancel && !agreeNoCancel)} onClick={() => pay(true)}
              className="cursor-pointer rounded-md border border-dashed border-stone-300 px-2.5 py-1 text-[11px] font-semibold text-stone-500 hover:border-stone-500 hover:text-stone-800 disabled:cursor-default disabled:opacity-50">
              결제 건너뛰기 (테스트)
            </button>
          </div>
        )}
      </section>
    );
  }

  if (stage.kind === 'confirming') {
    return (
      <section role="status" className="space-y-4 rounded-xl border border-stone-200 bg-white p-5">
        <h2 className="flex items-center gap-2 text-base font-bold"><Loader2 size={18} className="animate-spin" /> 예매 확정 대기 중</h2>
        {summary}
        <p className="text-xs text-stone-600">결제 승인을 처리하고 있어요. 이 화면을 닫아도 결과는 그대로 반영돼요.</p>
      </section>
    );
  }

  const confirmed = stage.status === 'CONFIRMED';
  const failText: Record<string, string> = {
    FAILED: '결제가 승인되지 않아 예매가 취소됐어요. 좌석은 반환됐어요.',
    EXPIRED: '선점 시간이 지나 좌석이 반환됐어요.',
    CANCELLED: '예매가 취소됐어요.',
  };
  return (
    <section role="status" className="space-y-4 rounded-xl border border-stone-200 bg-white p-5">
      <h2 className="flex items-center gap-2 text-base font-bold">
        {confirmed ? <CheckCircle2 size={20} className="text-emerald-600" /> : <XCircle size={20} className="text-rose-600" />}
        {confirmed ? '예매가 확정됐어요' : '예매하지 못했어요'}
      </h2>
      {summary}
      {!confirmed && <p className="text-sm text-stone-700">{failText[stage.status]}</p>}
      {confirmed && (
        <a href="?tab=my-tickets"
          className="block w-full rounded-lg bg-stone-900 px-4 py-2.5 text-center text-sm font-bold text-white hover:bg-stone-700">
          내 티켓에서 QR 보기
        </a>
      )}
      <button type="button" onClick={restart}
        className="w-full cursor-pointer rounded-lg border border-stone-300 px-4 py-2.5 text-sm font-semibold hover:bg-stone-50">
        {confirmed ? '좌석 더 예매하기' : '좌석 다시 고르기'}
      </button>
    </section>
  );
}

/** 공통 규칙 3: 가격(등급)별 남은 좌석. 선택 가능 0석이어도 선점 중 좌석이 있으면 매진이 아니라 "결제 진행 중" */
function SeatAvailability({ layout, statuses }: { layout: TicketingLayout | null; statuses: ReadonlyMap<number, SeatState> }) {
  if (!layout || statuses.size === 0) return null;
  const groups = new Map<number, { available: number; holding: number }>();
  for (const seat of layout.seats) {
    const group = groups.get(seat.price) ?? { available: 0, holding: 0 };
    const status = statuses.get(seat.id);
    if (status === 'AVAILABLE') group.available++;
    else if (status === 'HOLD') group.holding++;
    groups.set(seat.price, group);
  }
  return (
    <ul aria-label="가격별 남은 좌석" className="flex flex-wrap gap-2 text-sm">
      {[...groups.entries()].sort(([a], [b]) => b - a).map(([price, group]) => (
        <li key={price} className="rounded-lg border border-stone-200 bg-white px-3 py-1.5">
          <span className="font-semibold">{formatSeatPrice(price)}</span>{' '}
          {group.available > 0 ? <span className="text-emerald-700">남은 {group.available}석</span>
            : group.holding > 0 ? <span className="text-amber-700">결제 진행 중 {group.holding}석</span>
            : <span className="font-bold text-rose-700">매진</span>}
          {group.available > 0 && group.holding > 0 && <span className="text-stone-500"> · 결제 진행 중 {group.holding}석</span>}
        </li>
      ))}
    </ul>
  );
}
