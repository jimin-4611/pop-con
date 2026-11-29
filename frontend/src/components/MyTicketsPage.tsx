import { useCallback, useEffect, useState } from 'react';
import { Gift, Loader2, QrCode, Send, Ticket, Undo2 } from 'lucide-react';
import {
  acceptTransfer, cancelReservation, checkoutTransfer, createTransfer, fetchIncomingTransfers, fetchMyReservations,
  fetchTransfer, formatServerTime, transferAction, won, type Page, type ReservationSeat, type ReservationSummary,
  type TransferView,
} from '../api/myTicketing';
import { isPaymentWindowClosed, openTossPayment } from '../api/payment';
import { Pagination } from './Pagination';
import { TicketQrModal } from './TicketQrModal';
import { transferToWaitlist } from '../api/waitlist';

/** [T-09] 예매 내역, [T-10] 취소, [T-16] 모바일 티켓, [T-21] 양도 보내기·받기 */

const errorText = (e: unknown) => e instanceof Error ? e.message : '요청을 처리하지 못했어요.';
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

export function MyTicketsPage() {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<ReservationSummary> | null>(null);
  const [incoming, setIncoming] = useState<TransferView[]>([]);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const [qrTicketId, setQrTicketId] = useState<number>();
  const refresh = useCallback(() => setReload(value => value + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    Promise.all([fetchMyReservations(page, controller.signal), fetchIncomingTransfers(controller.signal)])
      .then(([reservations, transfers]) => { setData(reservations); setIncoming(transfers); setError(''); })
      .catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [page, reload]);

  // 환불·양도 결제가 진행 중이면 몇 초마다 다시 읽는다
  const busy = data?.content.some(r => r.refunds.some(f => f.status === 'REQUESTED')
    || r.seats.some(s => s.transferStatus === 'PAYING')) || incoming.some(t => t.status === 'PAYING');
  useEffect(() => {
    if (!busy) return;
    const timer = setInterval(refresh, 3000);
    return () => clearInterval(timer);
  }, [busy, refresh]);

  return (
    <article className="space-y-6 pb-10">
      <div>
        <h1 className="text-2xl font-black">내 티켓</h1>
        <p className="mt-1 text-sm text-stone-600">예매 내역, 모바일 티켓(QR), 취소와 양도를 여기서 해요.</p>
      </div>
      {error && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{error}</p>}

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
    if (!window.confirm(`${pickedSeats.map(s => s.seatName).join(', ')} 좌석을 취소할까요?\n결제 금액 ${won(total)} 중 수수료를 뺀 금액이 환불돼요. 취소는 되돌릴 수 없어요.`)) return;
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
          <p className="text-sm text-stone-600">{formatServerTime(reservation.showStartsAt)} · {reservation.venue ?? '장소 미정'}</p>
        </div>
        <span className={`rounded-full px-2.5 py-1 text-xs font-bold ${reservation.status === 'CONFIRMED' ? 'bg-emerald-100 text-emerald-900' : 'bg-stone-100 text-stone-600'}`}>
          {reservation.status === 'CONFIRMED' ? '예매 확정' : '취소·양도 완료'}
        </span>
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
                  <button type="button" disabled={busy} onClick={() => {
                    if (!window.confirm(`${seat.seatName} 티켓을 취소표 대기자에게 넘길까요?
${won(seat.unitPrice)}이 전액 환불되고 티켓은 무효가 돼요. 되돌릴 수 없어요.`)) return;
                    run(async () => {
                      const result = await transferToWaitlist(transferSeat);
                      return `대기열로 양도했어요. ${won(result.refundAmount)} 환불 처리 중이에요.`;
                    });
                  }} className="cursor-pointer rounded-lg border border-amber-400 bg-amber-50 px-3 py-1.5 text-xs font-semibold text-amber-900 hover:bg-amber-100 disabled:opacity-50">
                    대기열로 양도 (대기자가 있는 행사)
                  </button>
                </form>
              )}
            </li>
          );
        })}
      </ul>

      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-stone-600">
        <span>취소 기한 {formatServerTime(reservation.cancelDeadline)} · 양도 기한 {formatServerTime(reservation.transferDeadline)}</span>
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

/** 받은 양도: 수락 = 정가 결제. 결제가 끝나면(양도 성사) 내 예매 내역에 새 티켓이 생긴다 */
function IncomingTransfer({ transfer, onDone }: { transfer: TransferView; onDone: () => void }) {
  const [state, setState] = useState(transfer);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const paying = state.status === 'PAYING';

  useEffect(() => setState(transfer), [transfer]);

  // 결제 중이면 성사될 때까지 상태를 확인
  useEffect(() => {
    if (!paying) return;
    const timer = setInterval(async () => {
      try {
        const latest = await fetchTransfer(state.transferId);
        setState(latest);
        if (latest.status !== 'PAYING') {
          setMessage(latest.status === 'COMPLETED' ? '양도받았어요. 예매 내역에서 티켓을 확인하세요.' : '양도가 성사되지 않았어요.');
          onDone();
        }
      } catch {
        // 다음 주기에 다시 확인
      }
    }, 1000);
    return () => clearInterval(timer);
  }, [paying, state.transferId, onDone]);

  async function act(action: 'accept' | 'decline') {
    if (action === 'accept' && !window.confirm(`${state.seatName} 좌석을 ${won(state.price)}에 결제하고 양도받을까요? (테스트 결제)`)) return;
    setBusy(true);
    setMessage('');
    try {
      if (action === 'decline') {
        setState(await transferAction(state.transferId, 'decline'));
        setMessage('양도를 거절했어요.');
        onDone();
        return;
      }
      // [T-21] 결제 준비 → 토스면 결제창(이 페이지로 돌아와 PaymentReturnDialog가 승인), 모의 PG면 바로 승인
      const checkout = await checkoutTransfer(state.transferId);
      if (checkout.paymentStatus) setState(await fetchTransfer(state.transferId));
      else if (checkout.provider === 'TOSS') await openTossPayment(checkout, 'transfer', state.transferId);
      else setState(await acceptTransfer(state.transferId));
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
      <p className="text-sm text-stone-700">{formatServerTime(state.showStartsAt)} · 양도가 {won(state.price)} · {formatServerTime(state.expiresAt)}까지 수락</p>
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
