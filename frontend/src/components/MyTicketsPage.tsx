import { useCallback, useEffect, useRef, useState } from 'react';
import { Gift, Loader2, LogIn, QrCode, Send, Ticket, TicketCheck, Undo2 } from 'lucide-react';
import {
  acceptTransfer, cancelReservation, checkoutTransfer, createTransfer, fetchIncomingTransfers, fetchMyReservations,
  fetchTransfer, formatServerTime, showTimeLabel, transferAction, won, type Page, type ReservationSeat, type ReservationSummary,
  type TransferView,
} from '../api/myTicketing';
import { isPaymentWindowClosed, openTossPayment } from '../api/payment';
import { cancelEntryPurchase, fetchMyEntryPurchases, formatScheduleTime, type EntryHold } from '../api/entryTickets';
import { Pagination } from './Pagination';
import { TicketQrModal } from './TicketQrModal';
import { fetchWaitlistStatus, transferToWaitlist } from '../api/waitlist';
import { FEATURES } from '../featureFlags';
import { POLL_REQUEST_TIMEOUT_MS, startPolling } from '../utils/poll';
import type { OrderPaymentStatus } from '../api/orderPayment';
import { OrderPaymentPanel } from './OrderPaymentPanel';
import { secondsLeft } from '../utils/serverTime';

/** [T-09] 예매 내역, [T-10] 취소, [T-16] 모바일 티켓, [T-21] 양도 보내기·받기, [P] 입장권 구매 내역·취소 */

const errorText = (e: unknown) => e instanceof Error ? e.message : '요청을 처리하지 못했어요.';
/** 환불·양도 결제 진행 중 다시 읽는 간격과 최대 횟수 (약 5분, 그 뒤엔 새로고침으로 확인) */
const BUSY_REFRESH_MS = 3000;
const BUSY_REFRESH_LIMIT = 100;
const refundReason = { CANCEL: '취소 환불', TRANSFER: '양도 성사 환불', TRANSFER_VOID: '양도 결제 환불' } as const;

function seatState(seat: ReservationSeat) {
  if (seat.transferStatus === 'COMPLETED') return { text: `양도 완료 → ${seat.transferPartnerNickname ?? ''}`, tone: 'bg-stone-100 text-stone-600' };
  if (seat.status === 'CANCELLED') return { text: '취소됨', tone: 'bg-stone-100 text-stone-600' };
  switch (seat.ticketStatus) {
    case 'TRANSFERRING': return {
      text: `${seat.transferPartnerNickname ?? ''}님께 양도 중${seat.transferStatus === 'PAYING' ? ' (결제 중)' : ''}`,
      tone: 'bg-amber-100 text-amber-900',
    };
    case 'USED': return { text: '입장 완료', tone: 'bg-sky-100 text-sky-900' };
    case 'VOID': return { text: '무효', tone: 'bg-stone-100 text-stone-600' };
    default: return { text: seat.receivedByTransfer ? '사용 가능 (양도받음)' : '사용 가능', tone: 'bg-emerald-100 text-emerald-900' };
  }
}

/** [T-09] 로그인하지 않았을 때: 안내와 함께 로그인 창을 여는 버튼 */
export function MyTicketsLoginPrompt({ onLogin }: { onLogin: () => void }) {
  return (
    <div className="space-y-3 rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">
      <p>로그인하면 예매한 티켓을 볼 수 있어요.</p>
      <button type="button" onClick={onLogin}
        className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg bg-stone-900 px-4 py-2 text-sm font-bold text-white hover:bg-stone-700">
        <LogIn size={15} /> 로그인하기
      </button>
    </div>
  );
}

/** 예매 상태 배지. 확정이 아니면 좌석이 어떻게 끝났는지(취소·양도)로 나눈다 */
function reservationBadge(reservation: ReservationSummary) {
  if (reservation.status === 'CONFIRMED') return { text: '예매 확정', tone: 'bg-emerald-100 text-emerald-900' };
  const transferred = reservation.seats.filter(seat => seat.transferStatus === 'COMPLETED').length;
  const cancelled = reservation.seats.length - transferred;
  const text = transferred === 0 ? '취소 완료' : cancelled === 0 ? '양도 완료' : '취소·양도 완료';
  return { text, tone: 'bg-stone-100 text-stone-600' };
}

/** 취소·양도 기한 안내. 지난 기한은 지났다고 적는다 (서버가 판단한 값) */
function deadlineText(reservation: ReservationSummary) {
  if (reservation.status !== 'CONFIRMED') return '';
  if (reservation.cancelClosed && reservation.transferClosed) return '취소·양도 기한이 지났어요.';
  const cancel = reservation.cancelClosed ? '취소 기한 지남' : `취소 기한 ${formatServerTime(reservation.cancelDeadline)}`;
  const transfer = reservation.transferClosed ? '양도 기한 지남' : `양도 기한 ${formatServerTime(reservation.transferDeadline)}`;
  return `${cancel} · ${transfer}`;
}

/** 지금 취소하면 돌려받는 금액 (서버 CancelFeePolicy와 같은 계산: 수수료는 원 미만 버림) */
function refundIfCancelled(amount: number, feePercent: number) {
  return amount - Math.floor(amount * feePercent / 100);
}

export function MyTicketsPage() {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<ReservationSummary> | null>(null);
  const [incoming, setIncoming] = useState<TransferView[]>([]);
  const [entries, setEntries] = useState<EntryHold[] | null>(null);
  const [entriesReceivedAt, setEntriesReceivedAt] = useState(0);
  const [transferNotice, setTransferNotice] = useState('');
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const [qrTicketId, setQrTicketId] = useState<number>();
  const refresh = useCallback(() => setReload(value => value + 1), []);

  const load = useCallback((signal: AbortSignal) =>
    // 입장권 구매 목록은 좌석 예매와 따로 읽어, 한쪽이 실패해도 다른 쪽은 보여 준다
    Promise.all([
      Promise.all([fetchMyReservations(page, signal), fetchIncomingTransfers(signal)])
        .then(([reservations, transfers]) => { setData(reservations); setIncoming(transfers); }),
      fetchMyEntryPurchases(signal).then(result => { setEntries(result); setEntriesReceivedAt(Date.now()); }),
    ]).then(() => setError('')), [page]);

  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal).catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [load, reload]);

  // 환불·양도 결제가 진행 중이면 몇 초마다 다시 읽는다. 받은 양도의 결제 확인도 여기서 한 번에 한다
  // (앞 요청이 끝난 뒤 다음 요청, 숨긴 탭은 쉼, 오래 걸리면 멈춤)
  const busy = data?.content.some(r => r.refunds.some(f => f.status === 'REQUESTED')
    || r.seats.some(s => s.transferStatus === 'PAYING')) || incoming.some(t => t.status === 'PAYING')
    || entries?.some(e => e.refundStatus === 'REQUESTED');
  useEffect(() => {
    if (!busy) return;
    return startPolling({
      immediate: false,
      delayMs: BUSY_REFRESH_MS,
      maxAttempts: BUSY_REFRESH_LIMIT,
      timeoutMs: POLL_REQUEST_TIMEOUT_MS,
      run: signal => load(signal),
    });
  }, [busy, load]);

  // [T-21] 받은 양도는 수락 대기·결제 중일 때만 목록에 있어서, 끝나면 카드가 사라진다. 결과 안내는 여기서 보관한다
  const watchedTransfers = useRef<ReadonlySet<number>>(new Set());
  useEffect(() => {
    const previous = watchedTransfers.current;
    watchedTransfers.current = new Set(incoming.map(transfer => transfer.transferId));
    const finished = [...previous].filter(id => !watchedTransfers.current.has(id));
    if (finished.length === 0) return;
    Promise.all(finished.map(id => fetchTransfer(id)))
      .then(results => setTransferNotice(results.map(transferResultText).join(' ')))
      .catch(() => setTransferNotice('양도 결과를 확인하지 못했어요. 예매 내역을 확인해 주세요.'));
  }, [incoming]);

  return (
    <article className="space-y-6 pb-10">
      <div>
        <h1 className="text-2xl font-black">내 티켓</h1>
        <p className="mt-1 text-sm text-stone-600">예매 내역, 모바일 티켓(QR), 취소와 양도를 여기서 해요.</p>
      </div>
      {error && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{error}</p>}

      {transferNotice && (
        <div role="status" className="flex items-start justify-between gap-3 rounded-lg border border-amber-300 bg-amber-50 p-3 text-sm">
          <p>{transferNotice}</p>
          <button type="button" onClick={() => setTransferNotice('')} className="shrink-0 cursor-pointer text-xs font-semibold text-stone-500 underline">닫기</button>
        </div>
      )}
      {incoming.length > 0 && (
        <section aria-labelledby="incoming-title" className="space-y-3">
          <h2 id="incoming-title" className="flex items-center gap-2 text-base font-bold"><Gift size={18} /> 받은 양도 요청</h2>
          {incoming.map(transfer => <IncomingTransfer key={transfer.transferId} transfer={transfer} onDone={refresh} />)}
        </section>
      )}

      <section aria-labelledby="reservations-title" className="space-y-3">
        <h2 id="reservations-title" className="flex items-center gap-2 text-base font-bold"><Ticket size={18} /> 예매 내역</h2>
        {!data ? <p role="status" className="text-sm text-stone-600">불러오는 중…</p>
          : data.content.length === 0 ? <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">예매한 티켓이 없어요.</p>
          : data.content.map(reservation => (
            <ReservationCard key={reservation.reservationId} reservation={reservation} onChanged={refresh} onShowQr={setQrTicketId} />
          ))}
        {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
      </section>

      <section id="entry-purchases" aria-labelledby="entry-purchases-title" className="space-y-3">
        <h2 id="entry-purchases-title" className="flex items-center gap-2 text-base font-bold"><TicketCheck size={18} /> 입장권</h2>
        {!entries ? <p role="status" className="text-sm text-stone-600">불러오는 중…</p>
          : entries.length === 0 ? <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">구매한 입장권이 없어요.</p>
          : entries.map(purchase => <EntryPurchaseCard key={purchase.holdId} purchase={purchase} receivedAt={entriesReceivedAt} onChanged={refresh} />)}
      </section>

      {qrTicketId !== undefined && <TicketQrModal ticketId={qrTicketId} onClose={() => { setQrTicketId(undefined); refresh(); }} />}
    </article>
  );
}

function ReservationCard({ reservation, onChanged, onShowQr }: {
  reservation: ReservationSummary; onChanged: () => void; onShowQr: (ticketId: number) => void;
}) {
  const [picked, setPicked] = useState<number[]>([]);
  const [transferSeat, setTransferSeat] = useState<number>();
  const [recipient, setRecipient] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const cancellable = reservation.seats.filter(seat => seat.cancellable);
  const pickedSeats = cancellable.filter(seat => picked.includes(seat.reservationItemId));
  const badge = reservationBadge(reservation);
  // [W][T-21] 대기열 양도 버튼은 취소표 대기 기능이 켜져 있고 지금 대기자가 있을 때만 보여 준다 (없으면 서버가 409)
  const [waitlistWaiting, setWaitlistWaiting] = useState(false);
  useEffect(() => {
    setWaitlistWaiting(false);
    if (!FEATURES.waitlist || transferSeat === undefined) return;
    const controller = new AbortController();
    fetchWaitlistStatus(String(reservation.ticketingId), controller.signal)
      .then(status => { if (!controller.signal.aborted) setWaitlistWaiting(status.waitingCount > 0); })
      .catch(() => undefined);
    return () => controller.abort();
  }, [transferSeat, reservation.ticketingId]);

  async function run(action: () => Promise<string>) {
    setBusy(true);
    setMessage('');
    try {
      setMessage(await action());
      setPicked([]);
      setTransferSeat(undefined);
      setRecipient('');
      onChanged();
    } catch (e) {
      setMessage(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  function cancel() {
    const total = pickedSeats.reduce((sum, seat) => sum + seat.unitPrice, 0);
    const refund = refundIfCancelled(total, reservation.cancelFeePercent);
    const refundText = refund === total ? `결제 금액 ${won(total)}이 전액 환불돼요.`
      : `결제 금액 ${won(total)} 중 수수료 ${won(total - refund)}을 뺀 ${won(refund)}이 환불돼요.`;
    if (!window.confirm(`${pickedSeats.map(s => s.seatName).join(', ')} 좌석을 취소할까요?\n${refundText} 취소는 되돌릴 수 없어요.`)) return;
    run(async () => {
      const result = await cancelReservation(reservation.reservationId, pickedSeats.map(s => s.reservationItemId));
      return `취소했어요. 환불 ${won(result.refundAmount)}${result.fee ? ` (수수료 ${won(result.fee)})` : ''} 처리 중이에요.`;
    });
  }

  return (
    <div className="space-y-3 rounded-xl border border-stone-200 bg-white p-4 sm:p-5">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0">
          <p className="text-xs font-semibold text-stone-500">예매 번호 {reservation.reservationNo}</p>
          <h3 className="break-words text-base font-bold">{reservation.eventTitle}</h3>
          <p className="text-sm text-stone-600">{showTimeLabel(reservation.showStartsAt, reservation.roundNo)} · {reservation.venue ?? '장소 미정'}</p>
        </div>
        <span className={`rounded-full px-2.5 py-1 text-xs font-bold ${badge.tone}`}>{badge.text}</span>
      </div>

      <ul className="divide-y divide-stone-100 rounded-lg border border-stone-100">
        {reservation.seats.map(seat => {
          const state = seatState(seat);
          return (
            <li key={seat.reservationItemId} className="space-y-2 p-3">
              <div className="flex flex-wrap items-center gap-2">
                {seat.cancellable && (
                  <input type="checkbox" aria-label={`${seat.seatName} 취소 선택`} checked={picked.includes(seat.reservationItemId)}
                    onChange={e => setPicked(e.target.checked ? [...picked, seat.reservationItemId] : picked.filter(id => id !== seat.reservationItemId))}
                    className="size-4 cursor-pointer accent-stone-900" />
                )}
                <span className="font-bold">{seat.seatName}</span>
                <span className="text-sm text-stone-600">{won(seat.unitPrice)}</span>
                <span className={`rounded-full px-2 py-0.5 text-xs font-semibold ${state.tone}`}>{state.text}</span>
                <span className="ml-auto flex flex-wrap gap-1.5">
                  {seat.ticketId && (seat.ticketStatus === 'ISSUED' || seat.ticketStatus === 'USED') && (
                    <button type="button" onClick={() => onShowQr(seat.ticketId!)}
                      className="inline-flex cursor-pointer items-center gap-1 rounded-lg bg-stone-900 px-2.5 py-1.5 text-xs font-bold text-white hover:bg-stone-700">
                      <QrCode size={14} /> 티켓 QR
                    </button>
                  )}
                  {seat.transferable && (
                    <button type="button" onClick={() => setTransferSeat(transferSeat === seat.ticketId! ? undefined : seat.ticketId!)}
                      className="inline-flex cursor-pointer items-center gap-1 rounded-lg border border-stone-300 px-2.5 py-1.5 text-xs font-semibold hover:bg-stone-50">
                      <Send size={14} /> 양도
                    </button>
                  )}
                  {seat.transferStatus === 'PENDING' && seat.transferId && (
                    <button type="button" disabled={busy} onClick={() => run(async () => {
                      await transferAction(seat.transferId!, 'cancel');
                      return '양도를 철회했어요.';
                    })} className="inline-flex cursor-pointer items-center gap-1 rounded-lg border border-stone-300 px-2.5 py-1.5 text-xs font-semibold hover:bg-stone-50 disabled:opacity-50">
                      <Undo2 size={14} /> 양도 철회
                    </button>
                  )}
                </span>
              </div>
              {seat.transferStatus === 'PENDING' && seat.transferExpiresAt && (
                <p className="text-xs text-stone-500">받는 분이 {formatServerTime(seat.transferExpiresAt)}까지 수락·결제하면 성사돼요.</p>
              )}
              {transferSeat !== undefined && transferSeat === seat.ticketId && (
                <form className="flex flex-wrap gap-2" onSubmit={e => {
                  e.preventDefault();
                  run(async () => {
                    const transfer = await createTransfer(transferSeat, recipient);
                    return `${transfer.recipientNickname}님께 양도를 보냈어요. 받는 분이 수락하고 결제하면 ${won(transfer.price)}이 환불돼요.`;
                  });
                }}>
                  <label className="sr-only" htmlFor={`recipient-${seat.reservationItemId}`}>받는 분 아이디</label>
                  <input id={`recipient-${seat.reservationItemId}`} value={recipient} onChange={e => setRecipient(e.target.value)}
                    placeholder="받는 분 아이디" required autoComplete="off"
                    className="min-w-0 flex-1 rounded-lg border border-stone-300 px-3 py-1.5 text-sm" />
                  <button type="submit" disabled={busy || !recipient.trim()}
                    className="cursor-pointer rounded-lg bg-stone-900 px-3 py-1.5 text-sm font-bold text-white disabled:opacity-50">
                    {won(seat.unitPrice)}에 양도
                  </button>
                  <p className="w-full text-xs text-stone-500">양도가는 구매가 그대로예요. 양도받은 티켓은 다시 양도할 수 없어요.</p>
                  {/* [W][T-21] 취소표 대기자가 있는 행사는 지정 양도 대신 대기열로 넘긴다 */}
                  {waitlistWaiting && <button type="button" disabled={busy} onClick={() => {
                    if (!window.confirm(`${seat.seatName} 티켓을 취소표 대기자에게 넘길까요?
${won(seat.unitPrice)}이 전액 환불되고 티켓은 무효가 돼요. 되돌릴 수 없어요.`)) return;
                    run(async () => {
                      const result = await transferToWaitlist(transferSeat);
                      return `대기열로 양도했어요. ${won(result.refundAmount)} 환불 처리 중이에요.`;
                    });
                  }} className="cursor-pointer rounded-lg border border-amber-400 bg-amber-50 px-3 py-1.5 text-xs font-semibold text-amber-900 hover:bg-amber-100 disabled:opacity-50">
                    취소표 대기자에게 양도
                  </button>}
                </form>
              )}
            </li>
          );
        })}
      </ul>

      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-stone-600">
        <span>{deadlineText(reservation)}</span>
        {cancellable.length > 0 && (
          <button type="button" disabled={busy || pickedSeats.length === 0} onClick={cancel}
            className="cursor-pointer rounded-lg border border-rose-300 px-3 py-1.5 text-sm font-semibold text-rose-800 hover:bg-rose-50 disabled:cursor-default disabled:opacity-50">
            {busy ? <Loader2 size={14} className="inline animate-spin" /> : null} 선택한 {pickedSeats.length}석 취소
          </button>
        )}
      </div>

      {reservation.refunds.length > 0 && (
        <ul className="space-y-1 rounded-lg bg-stone-50 p-3 text-xs">
          {reservation.refunds.map((refund, index) => (
            <li key={index} className="flex flex-wrap justify-between gap-2">
              <span>{refundReason[refund.reason]} {won(refund.amount)}{refund.fee ? ` (수수료 ${won(refund.fee)})` : ''}</span>
              <span className={refund.status === 'DONE' ? 'text-emerald-700' : 'text-amber-700'}>
                {refund.status === 'DONE' ? '환불 완료' : '환불 처리 중'}
              </span>
            </li>
          ))}
        </ul>
      )}
      {message && <p role="status" className="text-sm text-stone-800">{message}</p>}
    </div>
  );
}

const ENTRY_STATUS: Record<EntryHold['status'], { text: string; tone: string }> = {
  HOLD: { text: '결제 대기', tone: 'bg-amber-100 text-amber-900' },
  CONFIRMED: { text: '구매 확정', tone: 'bg-emerald-100 text-emerald-900' },
  CANCELLED: { text: '취소됨', tone: 'bg-stone-100 text-stone-600' },
  RELEASED: { text: '취소됨', tone: 'bg-stone-100 text-stone-600' },
  EXPIRED: { text: '시간 초과', tone: 'bg-stone-100 text-stone-600' },
};

/** 입장권 결제 결과(OrderPaymentStatus.displayStatus)별 안내 */
const ENTRY_PAYMENT_TEXT: Record<string, string> = {
  CONFIRMED: '결제했어요. 구매가 확정됐어요.',
  FAILED: '결제가 승인되지 않아 입장권이 반환됐어요.',
  EXPIRED: '결제 시간이 지나 입장권이 반환됐어요.',
  CANCELLED: '입장권 선점이 취소됐어요. 결제한 금액은 자동으로 환불돼요.',
};

/** 받은 양도가 목록에서 빠졌을 때의 안내 */
function transferResultText(transfer: TransferView) {
  if (transfer.status === 'COMPLETED') return `${transfer.seatName} 좌석을 양도받았어요. 예매 내역에서 티켓을 확인하세요.`;
  if (transfer.status === 'DECLINED') return `${transfer.seatName} 좌석 양도를 거절했어요.`;
  return `${transfer.seatName} 좌석 양도가 성사되지 않았어요.`;
}

/**
 * [P] 입장권 구매 한 건. 확정 구매는 입장 24시간 전까지 통째로 취소하고, 결제 금액은 전액 환불된다.
 * 결제 대기(HOLD) 중인 유료 구매는 결제창을 닫았어도 여기서 다시 결제한다. receivedAt: 목록을 받은 때의 Date.now()
 */
function EntryPurchaseCard({ purchase, receivedAt, onChanged }: { purchase: EntryHold; receivedAt: number; onChanged: () => void }) {
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const status = ENTRY_STATUS[purchase.status];
  const payable = purchase.status === 'HOLD' && purchase.amount > 0;

  async function cancel() {
    const refund = purchase.refundAmount > 0
      ? `결제 금액 ${won(purchase.refundAmount)}이 전액 환불돼요.`
      : '결제한 금액이 없어 환불은 없어요.';
    if (!window.confirm(`${purchase.eventTitle} · ${purchase.typeName} ${purchase.qty}매를 취소할까요?\n${refund} 취소는 되돌릴 수 없어요.`)) return;
    setBusy(true);
    setMessage('');
    try {
      const result = await cancelEntryPurchase(purchase.holdId);
      setMessage(result.refundAmount > 0 ? `취소했어요. ${won(result.refundAmount)} 환불 처리 중이에요.` : '취소했어요.');
      onChanged();
    } catch (e) {
      setMessage(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-2 rounded-xl border border-stone-200 bg-white p-4 sm:p-5">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0">
          <h3 className="break-words text-base font-bold">{purchase.eventTitle}</h3>
          <p className="text-sm text-stone-600">
            {purchase.scheduleStartsAt ? formatScheduleTime(purchase.scheduleStartsAt) : '운영 기간 중 입장'} · {purchase.typeName} {purchase.qty}매 · {won(purchase.amount)}
          </p>
        </div>
        <span className={`rounded-full px-2.5 py-1 text-xs font-bold ${status.tone}`}>{status.text}</span>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-stone-600">
        <span>
          {purchase.status === 'HOLD' ? `${formatServerTime(purchase.expiresAt)}까지 결제하면 확정돼요.`
            : purchase.cancelDeadline ? `취소 기한 ${formatServerTime(purchase.cancelDeadline)}` : ''}
          {purchase.refundStatus && (
            <span className={purchase.refundStatus === 'DONE' ? 'text-emerald-700' : 'text-amber-700'}>
              {' '}· 환불 {won(purchase.refundAmount)} {purchase.refundStatus === 'DONE' ? '완료' : '처리 중'}
            </span>
          )}
        </span>
        {purchase.cancellable && (
          <button type="button" disabled={busy} onClick={cancel}
            className="cursor-pointer rounded-lg border border-rose-300 px-3 py-1.5 text-sm font-semibold text-rose-800 hover:bg-rose-50 disabled:cursor-default disabled:opacity-50">
            {busy ? <Loader2 size={14} className="inline animate-spin" /> : null} 구매 취소
          </button>
        )}
      </div>
      {payable && (
        <div className="sm:max-w-xs">
          <OrderPaymentPanel kind="entry" orderId={purchase.holdId} amount={purchase.amount}
            expired={secondsLeft(purchase.expiresAt, purchase.serverNow, receivedAt) === 0}
            onSettled={(result: OrderPaymentStatus) => { setMessage(ENTRY_PAYMENT_TEXT[result.displayStatus] ?? ''); onChanged(); }} />
        </div>
      )}
      {message && <p role="status" className="text-sm text-stone-800">{message}</p>}
    </div>
  );
}

/** 받은 양도: 수락 = 정가 결제. 결제가 끝나면(양도 성사) 내 예매 내역에 새 티켓이 생긴다 */
function IncomingTransfer({ transfer, onDone }: { transfer: TransferView; onDone: () => void }) {
  const [state, setState] = useState(transfer);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const paying = state.status === 'PAYING';

  // 결제 중 상태 확인은 부모(MyTicketsPage)가 목록을 다시 읽으며 한다. 끝나면 목록에서 빠지고 결과는 부모가 안내한다
  useEffect(() => setState(transfer), [transfer]);

  async function act(action: 'accept' | 'decline') {
    if (action === 'accept' && !window.confirm(`${state.seatName} 좌석을 ${won(state.price)}에 결제하고 양도받을까요? (테스트 결제)`)) return;
    setBusy(true);
    setMessage('');
    try {
      if (action === 'decline') {
        setState(await transferAction(state.transferId, 'decline'));
        onDone();
        return;
      }
      // [T-21] 결제 준비 → 토스면 결제창(이 페이지로 돌아와 PaymentReturnDialog가 승인), 모의 PG면 바로 승인
      const checkout = await checkoutTransfer(state.transferId);
      if (checkout.paymentStatus) setState(await fetchTransfer(state.transferId));
      else if (checkout.provider === 'TOSS') {
        await openTossPayment(checkout, 'transfer', state.transferId);
        return;
      } else setState(await acceptTransfer(state.transferId));
      // 결제 중이 되면 부모 목록이 다시 읽으며 성사를 확인한다
      onDone();
    } catch (e) {
      // 결제창을 닫았으면 화면은 수락 전으로 둔다 (서버의 결제 없는 수락 상태는 다시 수락하면 이어지고, 시간이 지나면 되돌아간다)
      if (isPaymentWindowClosed(e)) setMessage('결제를 취소했어요. 기한 안에 다시 수락할 수 있어요.');
      else {
        setMessage(errorText(e));
        fetchTransfer(state.transferId).then(setState).catch(() => undefined);
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-2 rounded-xl border border-amber-300 bg-amber-50 p-4">
      <p className="text-sm"><strong>{state.senderNickname}</strong>님이 티켓을 양도하려고 해요.</p>
      <p className="break-words font-bold">{state.eventTitle} · {state.seatName}</p>
      <p className="text-sm text-stone-700">{showTimeLabel(state.showStartsAt, state.roundNo)} · 양도가 {won(state.price)} · {formatServerTime(state.expiresAt)}까지 수락</p>
      {paying ? (
        <p role="status" className="flex items-center gap-2 text-sm font-semibold"><Loader2 size={16} className="animate-spin" /> 결제 승인과 양도 처리 중…</p>
      ) : state.status === 'PENDING' && (
        <div className="flex gap-2">
          <button type="button" disabled={busy} onClick={() => act('accept')}
            className="cursor-pointer rounded-lg bg-stone-900 px-3 py-2 text-sm font-bold text-white disabled:opacity-50">{won(state.price)} 결제하고 받기</button>
          <button type="button" disabled={busy} onClick={() => act('decline')}
            className="cursor-pointer rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm font-semibold disabled:opacity-50">거절</button>
        </div>
      )}
      {message && <p role="status" className="text-sm">{message}</p>}
    </div>
  );
}
