import { useCallback, useEffect, useState } from 'react';
import { Clock, Loader2 } from 'lucide-react';
import { fetchWaitlistStatus, joinWaitlist, type WaitlistStatus } from '../api/waitlist';
import { formatSeatPrice } from './ticketingSeat';

/**
 * [W-01] 티켓팅 상세의 취소표 대기 신청. 공통 규칙 3: 등급별로 선택 가능 좌석도, 결제 진행 중 좌석도 없을 때만 매진이고
 * 매진된 등급에만 신청할 수 있다. 결제 진행 중 좌석이 있으면 "결제 진행 중 n석"으로 보여 준다.
 */
export function TicketingWaitlistPanel({ ticketingId, signedIn, onLogin }: {
  ticketingId: string;
  signedIn: boolean;
  onLogin: () => void;
}) {
  const [status, setStatus] = useState<WaitlistStatus>();
  const [prices, setPrices] = useState<number[]>([]);
  const [qty, setQty] = useState(1);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');

  const load = useCallback((signal?: AbortSignal) => fetchWaitlistStatus(ticketingId, signal).then(result => {
    setStatus(result);
    const soldOut = result.tiers.filter(t => t.soldOut).map(t => t.price);
    setPrices(current => current.filter(p => soldOut.includes(p)));
    setQty(current => Math.min(Math.max(1, current), Math.max(1, result.maxQty)));
  }), [ticketingId]);

  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal).catch(() => undefined);
    return () => controller.abort();
  }, [load, signedIn]);

  if (!status) return null;
  const soldOutTiers = status.tiers.filter(t => t.soldOut);
  // 매진 등급이 없고 내 대기도 없으면 이 영역을 보이지 않는다 (바로 예매하면 된다)
  if (soldOutTiers.length === 0 && !status.mine) return null;

  async function join() {
    setBusy(true);
    setMessage('');
    try {
      await joinWaitlist(ticketingId, qty, prices);
      setMessage('대기 신청했어요. 취소표가 나오면 알림으로 알려 드려요.');
      await load();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : '대기 신청하지 못했어요.');
      load().catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }

  const mine = status.mine;
  return (
    <section aria-labelledby="waitlist-title" className="space-y-4 rounded-xl border-2 border-amber-400 bg-amber-50 p-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 id="waitlist-title" className="flex items-center gap-1.5 text-base font-black text-stone-900">
          <Clock size={18} /> 취소표 대기
        </h2>
        <span className="text-xs text-stone-600">지금 {status.waitingCount}명 대기 중</span>
      </div>

      <ul aria-label="등급별 좌석 상태" className="flex flex-wrap gap-2 text-sm">
        {status.tiers.map(tier => (
          <li key={tier.price} className="rounded-lg border border-stone-200 bg-white px-3 py-1.5">
            <span className="font-semibold">{formatSeatPrice(tier.price)}</span>{' '}
            {tier.available > 0 ? <span className="text-emerald-700">남은 {tier.available}석</span>
              : tier.holding > 0 ? <span className="text-amber-700">결제 진행 중 {tier.holding}석</span>
              : <span className="font-bold text-rose-700">매진</span>}
          </li>
        ))}
      </ul>

      {mine ? (
        <div className="space-y-1 rounded-lg border border-stone-200 bg-white p-3 text-sm">
          <p className="font-bold">
            {mine.status === 'OFFERED' ? '구매권이 도착했어요!' : mine.rank ? `대기 ${mine.rank}번째예요.` : '대기 신청했어요.'}
          </p>
          <p className="text-stone-600">
            {mine.qty}매 · {mine.prices.length === 0 ? '모든 등급' : mine.prices.map(formatSeatPrice).join(' · ')}
          </p>
          <a href="?tab=waitlist" className="inline-block pt-1 text-sm font-bold text-stone-900 underline">
            {mine.status === 'OFFERED' ? '구매권으로 결제하러 가기' : '내 대기 현황 보기'}
          </a>
        </div>
      ) : !signedIn ? (
        <button type="button" onClick={onLogin}
          className="w-full cursor-pointer rounded-lg bg-stone-900 px-4 py-2.5 text-sm font-bold text-white hover:bg-stone-700">
          로그인하고 대기 신청하기
        </button>
      ) : (
        <div className="space-y-3">
          <fieldset className="space-y-1.5">
            <legend className="text-xs font-semibold text-stone-600">받을 등급 (매진된 등급만 고를 수 있어요)</legend>
            <div className="flex flex-wrap gap-2">
              {soldOutTiers.map(tier => (
                <label key={tier.price}
                  className="flex cursor-pointer items-center gap-1.5 rounded-lg border border-stone-300 bg-white px-3 py-1.5 text-sm">
                  <input type="checkbox" checked={prices.includes(tier.price)}
                    onChange={e => setPrices(e.target.checked ? [...prices, tier.price] : prices.filter(p => p !== tier.price))}
                    className="size-4 cursor-pointer accent-stone-900" />
                  {formatSeatPrice(tier.price)}
                </label>
              ))}
            </div>
          </fieldset>
          <label className="flex flex-wrap items-center gap-2 text-sm">
            <span className="text-xs font-semibold text-stone-600">매수</span>
            <select value={qty} onChange={e => setQty(Number(e.target.value))} disabled={status.maxQty < 1}
              className="cursor-pointer rounded-lg border border-stone-300 bg-white px-2 py-1.5 text-sm">
              {Array.from({ length: Math.max(1, status.maxQty) }, (_, i) => i + 1).map(n => <option key={n} value={n}>{n}매</option>)}
            </select>
            <span className="text-xs text-stone-500">원하는 매수를 한 번에 채울 수 있을 때 구매권을 드려요.</span>
          </label>
          {!status.joinable && status.blockReason && <p className="text-sm text-stone-700">{status.blockReason}</p>}
          <button type="button" disabled={busy || !status.joinable || prices.length === 0} onClick={join}
            className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-2.5 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-200 disabled:text-stone-500">
            {busy && <Loader2 size={16} className="animate-spin" />}
            {prices.length === 0 ? '등급을 골라 주세요' : `${qty}매 취소표 대기 신청`}
          </button>
          <p className="text-xs text-stone-500">구매권은 30분 동안만 쓸 수 있어요. 30일 동안 15번 놓치면 7일간 대기 신청이 제한돼요.</p>
        </div>
      )}
      {message && <p role="status" className="text-sm text-stone-800">{message}</p>}
    </section>
  );
}
