import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { CheckCircle2, CreditCard, Loader2, Minus, Plus, Sparkles, XCircle } from 'lucide-react';
import type { TicketingLayout } from '../api/ticketing';
import { ApiError } from '../api/http';
import {
  checkoutPayment, fetchReservationStatus, fetchSeatStatuses, holdSeats, localDeadline, requestPayment, skipPayment,
  type DisplayStatus, type ReservationStatus, type SeatState,
} from '../api/ticketingBooking';
import { isPaymentWindowClosed, openTossPayment } from '../api/payment';
import { formatSeatPrice } from './ticketingSeat';
import { autoPickSeats } from './seatAutoPick';
import { TicketingLayoutInfo } from './TicketingLayoutInfo';
import { POLL_REQUEST_TIMEOUT_MS, SETTLE_MAX_ATTEMPTS, settleBackoff, startPolling } from '../utils/poll';
import { nextStatuses, nextUnavailable } from '../utils/seatStatus';

/**
 * [T-06] 좌석 선점 → [T-07] 결제 요청 → [T-08] 예매 확정 대기. 시각 판단은 모두 서버가 준 값 기준.
 * 결제 버튼 한 번으로 선점한 뒤 바로 결제를 시작한다. 버튼에 적힌 좌석 수·금액이 결제 동의이고,
 * 취소 불가 동의가 필요하거나 결제창을 열지 못하면 "좌석을 잡아 뒀어요" 화면에서 이어 간다.
 */

const SEAT_REFRESH_MS = 3000;
const finalStatuses: DisplayStatus[] = ['CONFIRMED', 'FAILED', 'EXPIRED', 'CANCELLED'];

type Seat = TicketingLayout['seats'][number];
type HeldStage = { kind: 'held'; reservationId: number; seatIds: number[]; totalAmount: number; deadline: number | null; noCancel: boolean; skipAllowed: boolean };
type Stage =
  | { kind: 'select' }
  | HeldStage
  | { kind: 'confirming'; reservationId: number; seatIds: number[]; totalAmount: number; slow?: boolean }
  | { kind: 'done'; reservationId: number; seatIds: number[]; totalAmount: number; status: DisplayStatus };

const errorMessage = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';

/** [T-06] 선점 409: 서버가 알려 준 잡힌 좌석과 대체 좌석 */
function seatTaken(error: unknown): { message: string; takenSeatIds: number[]; suggestedSeatIds: number[] } | null {
  if (!(error instanceof ApiError) || error.status !== 409) return null;
  const body = error.body as { takenSeatIds?: unknown; suggestedSeatIds?: unknown } | undefined;
  const ids = (value: unknown) => Array.isArray(value) ? value.filter((id): id is number => typeof id === 'number') : null;
  const taken = ids(body?.takenSeatIds);
  if (!taken) return null;
  return { message: error.message, takenSeatIds: taken, suggestedSeatIds: ids(body?.suggestedSeatIds) ?? [] };
}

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
  const [busy, setBusy] = useState<'hold' | 'pay' | null>(null);
  const [pickedIds, setPickedIds] = useState<number[]>([]);
  const [quantity, setQuantity] = useState(1);
  const [message, setMessage] = useState('');
  const [needsReentry, setNeedsReentry] = useState(false);
  const [now, setNow] = useState(Date.now());

  const seatNames = useMemo(() => new Map(layout?.seats.map(seat => [seat.id, seat.name]) ?? []), [layout]);
  const namesOf = (ids: number[]) => ids.map(id => seatNames.get(id) ?? `#${id}`).join(', ');

  const refreshSeats = useCallback(async (signal?: AbortSignal) => {
    const result = await fetchSeatStatuses(ticketingId, signal);
    setUnavailable(previous => nextUnavailable(previous, result));
    setStatuses(previous => nextStatuses(previous, result));
  }, [ticketingId]);

  // 좌석 고르는 동안 다른 사람이 가져간 좌석을 주기적으로 반영 (앞 요청이 끝난 뒤 다음 요청, 숨긴 탭은 쉼)
  useEffect(() => {
    if (stage.kind !== 'select' || needsReentry) return;
    return startPolling({
      delayMs: SEAT_REFRESH_MS,
      timeoutMs: POLL_REQUEST_TIMEOUT_MS,
      run: signal => refreshSeats(signal).catch(error => {
        if (signal.aborted || !requiresReentry(error)) return;
        setMessage(errorMessage(error));
        setNeedsReentry(true);
        return null;
      }),
    });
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

  // 결제 후 확정될 때까지 서버 상태를 확인. 점점 간격을 늘리고, 너무 오래 걸리면 멈추고 내 티켓에서 확인하게 한다
  const confirmingId = stage.kind === 'confirming' && !stage.slow ? stage.reservationId : null;
  useEffect(() => {
    if (stage.kind !== 'confirming' || confirmingId === null) return;
    const base = { reservationId: stage.reservationId, seatIds: stage.seatIds, totalAmount: stage.totalAmount };
    return startPolling({
      immediate: false,
      delayMs: settleBackoff,
      maxAttempts: SETTLE_MAX_ATTEMPTS,
      timeoutMs: POLL_REQUEST_TIMEOUT_MS,
      onExhausted: () => setStage({ kind: 'confirming', ...base, slow: true }),
      run: async signal => {
        const status = await fetchReservationStatus(confirmingId, signal);
        finish(base, status);
        return finalStatuses.includes(status.displayStatus) ? null : undefined;
      },
    });
    // stage 전체가 아니라 확정 대기 중인 예매 번호가 바뀔 때만 다시 시작한다
  }, [confirmingId, finish]);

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

  async function holdAndPay(seats: Seat[]) {
    const shownTotal = seats.reduce((total, seat) => total + seat.price, 0);
    setBusy('hold');
    setMessage('');
    let held: HeldStage;
    try {
      const result = await holdSeats(ticketingId, seats.map(seat => seat.id));
      held = {
        kind: 'held', reservationId: result.reservationId, seatIds: result.seatIds,
        totalAmount: result.totalAmount, deadline: localDeadline(result.holdExpiresAt, result.serverNow),
        noCancel: Date.parse(result.cancelDeadline) <= Date.parse(result.serverNow),
        skipAllowed: result.paymentSkipAllowed,
      };
      setNow(Date.now());
      setAgreeNoCancel(false);
      setPickedIds([]);
      setStage(held);
    } catch (error) {
      const taken = seatTaken(error);
      if (taken) {
        // 잡힌 좌석만 바로 막고, 서버가 권한 가까운 같은 가격 좌석으로 선택을 바꾼다 (전체 좌석을 다시 받지 않음)
        setUnavailable(previous => new Set([...previous, ...taken.takenSeatIds]));
        setStatuses(previous => {
          const next = new Map(previous);
          taken.takenSeatIds.forEach(id => { if (next.get(id) !== 'BOOKED') next.set(id, 'HOLD'); });
          return next;
        });
        const suggested = taken.suggestedSeatIds.filter(id => seatNames.has(id));
        if (suggested.length === seats.length) {
          setPickedIds(suggested);
          setMessage(`${taken.message} 가까운 같은 가격 좌석(${namesOf(suggested)})으로 바꿨어요. 다시 누르면 예매돼요.`);
        } else {
          setPickedIds([]);
          setMessage(`${taken.message} 다른 좌석을 골라 주세요.`);
        }
        setBusy(null);
        return;
      }
      // 선택은 그대로 두고 이유만 보여 준다 (다른 사람이 가져간 좌석은 새로 받은 좌석 상태로 빠진다)
      setMessage(errorMessage(error));
      if (requiresReentry(error)) setNeedsReentry(true);
      else refreshSeats().catch(() => undefined);
      setBusy(null);
      return;
    }
    // 서버 금액이 버튼에 보인 금액과 다르거나 취소 불가 동의가 필요하면 잡아 둔 화면에서 다시 확인받는다
    if (held.totalAmount !== shownTotal) {
      setMessage('결제 금액이 바뀌었어요. 금액을 확인하고 결제해 주세요.');
      setBusy(null);
      return;
    }
    if (held.noCancel) {
      setBusy(null);
      return;
    }
    await pay(held);
  }

  async function pay(held: HeldStage, skip = false) {
    const base = { reservationId: held.reservationId, seatIds: held.seatIds, totalAmount: held.totalAmount };
    setBusy('pay');
    setMessage('');
    try {
      // [T-07] 테스트 환경 전용: 결제창 없이 확정
      if (skip) {
        const status = await skipPayment(held.reservationId, agreeNoCancel);
        if (finalStatuses.includes(status.displayStatus)) finish(base, status);
        else setStage({ kind: 'confirming', ...base });
        return;
      }
      // [T-07] 결제 준비(선점 연장) → 토스면 결제창으로 이동(돌아오면 PaymentReturnDialog가 승인), 모의 PG면 바로 승인
      const checkout = await checkoutPayment(held.reservationId, agreeNoCancel);
      if (!checkout.paymentStatus && checkout.provider === 'TOSS') {
        await openTossPayment(checkout, 'reservation', held.reservationId, agreeNoCancel);
        return;
      }
      const status = checkout.paymentStatus
        ? await fetchReservationStatus(held.reservationId)
        : await requestPayment(held.reservationId, agreeNoCancel);
      if (finalStatuses.includes(status.displayStatus)) finish(base, status);
      else setStage({ kind: 'confirming', ...base });
    } catch (error) {
      setMessage(isPaymentWindowClosed(error) ? '결제를 취소했어요. 남은 시간 안에 다시 결제할 수 있어요.' : errorMessage(error));
      // 결제 요청이 실패해도 서버에서는 진행됐을 수 있으니 상태를 다시 확인
      fetchReservationStatus(held.reservationId).then(status => {
        if (status.displayStatus === 'CONFIRMING') setStage({ kind: 'confirming', ...base });
        // 결제를 시작하면 선점이 연장되므로 남은 시간을 서버 값으로 다시 맞춘다
        else if (status.displayStatus === 'HOLDING') setStage({ ...held, deadline: localDeadline(status.holdExpiresAt, status.serverNow) });
        else finish(base, status);
      }).catch(() => undefined);
    } finally {
      setBusy(null);
    }
  }

  function autoPick() {
    const seats = layout ? autoPickSeats(layout, unavailable, quantity) : [];
    if (seats.length === 0) {
      setMessage(`같은 가격으로 ${quantity}석을 고를 수 있는 자리가 없어요. 매수를 줄이거나 직접 골라 주세요.`);
      return;
    }
    setMessage('');
    setPickedIds(seats.map(seat => seat.id));
  }

  function restart() {
    setMessage('');
    setStage({ kind: 'select' });
  }

  // 좌석 배치도는 memo라서, 이 함수가 그대로면 남은 시간 등으로 다시 그려도 좌석 버튼을 다시 만들지 않는다
  const holdAndPayRef = useRef(holdAndPay);
  holdAndPayRef.current = holdAndPay;
  const selectionAction = useCallback((seats: Seat[]) => {
    const total = seats.reduce((sum, seat) => sum + seat.price, 0);
    return (
      <div className="space-y-2 pt-1">
        {message && <p role="alert" className="text-rose-800">{message}</p>}
        {needsReentry ? (
          <button type="button" onClick={onReenter}
            className="w-full cursor-pointer rounded-lg bg-stone-900 px-4 py-2.5 text-sm font-bold text-white hover:bg-stone-700">
            대기실 다시 들어가기
          </button>
        ) : (
          <button type="button" disabled={busy !== null || seats.length === 0} onClick={() => void holdAndPayRef.current(seats)}
            className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-3 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-200 disabled:text-stone-500">
            {busy ? <Loader2 size={16} className="animate-spin" /> : seats.length > 0 && <CreditCard size={16} />}
            {busy === 'hold' ? '좌석 잡는 중…' : busy === 'pay' ? '결제 여는 중…'
              : seats.length === 0 ? '좌석을 골라 주세요'
              : `${seats.length}석 · ${formatSeatPrice(total)} ${total === 0 ? '예매하기' : '결제하기'}`}
          </button>
        )}
        {!needsReentry && seats.length > 0 && <p className="text-center text-xs text-stone-500">누르면 좌석을 잡고 바로 결제로 넘어가요. 테스트 결제라 실제로 돈이 나가지 않아요.</p>}
      </div>
    );
  }, [message, needsReentry, onReenter, busy]);

  if (stage.kind === 'select') {
    return (
      <div className="space-y-3">
      <SeatAvailability layout={layout} statuses={statuses} />
      <div role="group" aria-label="매수와 자동 배정" className="flex flex-wrap items-center gap-2 rounded-xl border border-stone-200 bg-white p-3">
        <span id="booking-quantity-label" className="text-sm font-semibold">매수</span>
        <div className="flex items-center gap-1" role="group" aria-labelledby="booking-quantity-label">
          <button type="button" aria-label="한 장 빼기" disabled={quantity <= 1} onClick={() => setQuantity(value => value - 1)}
            className="grid size-9 cursor-pointer place-items-center rounded-lg border border-stone-300 disabled:cursor-default disabled:opacity-30">
            <Minus size={15} />
          </button>
          <output aria-live="polite" className="w-8 text-center font-mono text-base font-black tabular-nums">{quantity}</output>
          <button type="button" aria-label="한 장 더하기" disabled={quantity >= maxPerMember} onClick={() => setQuantity(value => value + 1)}
            className="grid size-9 cursor-pointer place-items-center rounded-lg border border-stone-300 disabled:cursor-default disabled:opacity-30">
            <Plus size={15} />
          </button>
        </div>
        <button type="button" onClick={autoPick} disabled={busy !== null || needsReentry}
          className="ml-auto flex cursor-pointer items-center gap-1.5 rounded-lg border-2 border-stone-900 bg-amber-300 px-3 py-2 text-sm font-black hover:bg-amber-200 disabled:cursor-default disabled:opacity-40">
          <Sparkles size={15} /> {quantity}석 자동 배정
        </button>
        <p className="w-full text-xs text-stone-500">무대에 가까운 같은 가격 좌석을 붙여서 골라 드려요. 배치도에서 눌러 바꿀 수 있어요. (1인 최대 {maxPerMember}매)</p>
      </div>
      <TicketingLayoutInfo layout={layout} selectionLimit={maxPerMember} unavailableSeatIds={unavailable}
        selectionAction={selectionAction} pickedSeatIds={pickedIds} onPickedSeatIdsChange={setPickedIds} />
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
        <button type="button" disabled={busy !== null || (stage.noCancel && !agreeNoCancel)} onClick={() => void pay(stage)}
          className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-3 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-200 disabled:text-stone-500">
          {busy ? <Loader2 size={16} className="animate-spin" /> : <CreditCard size={16} />}
          {formatSeatPrice(stage.totalAmount)} 결제하기
        </button>
        <p className="text-center text-xs text-stone-500">테스트 결제예요. 실제로 돈이 나가지 않아요.</p>
        {stage.skipAllowed && (
          <div className="text-center">
            <button type="button" disabled={busy !== null || (stage.noCancel && !agreeNoCancel)} onClick={() => void pay(stage, true)}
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
        {stage.slow && <p className="text-sm text-stone-700">승인 결과가 늦어지고 있어요. 잠시 뒤 <a href="?tab=my-tickets" className="font-semibold underline">내 티켓</a>에서 확인해 주세요.</p>}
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
