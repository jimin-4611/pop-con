import { useState } from 'react';
import { Gift, Loader2, X } from 'lucide-react';
import { enterLottery, type LotteryInfo, type LotteryPhase } from '../api/lottery';
import { formatServerTime } from '../api/myTicketing';
import { formatSeatPrice } from './ticketingSeat';

/**
 * [L-01][L-02] 티켓팅 상세의 추첨 응모. 추첨 회차는 대기실·선착순 예매를 쓰지 않는다 (공통 규칙 6).
 * 희망 등급을 누른 순서가 희망 순위다. 응모 매수는 1~2매 (한도 - 보유 매수 이내).
 */

const PHASE_LABEL: Record<LotteryPhase, string> = {
  READY: '응모 예정',
  OPEN: '응모 중',
  CLOSED: '응모 마감 · 추첨 대기',
  DRAWN: '추첨 발표 · 당첨 결제 중',
  COMPLETED: '추첨 판매 종료',
  CANCELLED: '추첨 취소',
};

const ENTRY_TEXT: Record<string, string> = {
  APPLIED: '응모했어요. 추첨 결과는 알림으로 알려 드려요.',
  WON: '당첨됐어요! 결제 기한 안에 결제해 주세요.',
  LOST: '아쉽게도 당첨되지 않았어요.',
  PAID: '당첨 좌석 결제를 마쳤어요.',
  FORFEITED: '결제 기한이 지나 당첨이 취소됐어요.',
};

export function TicketingLotteryPanel({ ticketingId, info, signedIn, onLogin, onChanged }: {
  ticketingId: string;
  info: LotteryInfo;
  signedIn: boolean;
  onLogin: () => void;
  /** 응모 뒤 안내를 다시 불러온다 */
  onChanged: () => void;
}) {
  const [prices, setPrices] = useState<number[]>([]);
  const [qty, setQty] = useState(1);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const maxQty = Math.max(1, info.myMaxQty || info.maxQty);

  async function enter() {
    setBusy(true);
    setMessage('');
    try {
      await enterLottery(ticketingId, Math.min(qty, maxQty), prices);
      setMessage('응모했어요. 추첨 결과는 알림으로 알려 드려요.');
      setPrices([]);
      onChanged();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : '응모하지 못했어요.');
    } finally {
      setBusy(false);
    }
  }

  const mine = info.mine;
  return (
    <section aria-labelledby="lottery-title" className="space-y-3 rounded-xl border-2 border-purple-700 bg-purple-50 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 id="lottery-title" className="flex items-center gap-1.5 text-base font-black text-stone-900">
          <Gift size={18} /> 추첨 판매
        </h2>
        {info.phase && (
          <span className="rounded-full border border-purple-300 bg-white px-2.5 py-0.5 text-xs font-bold text-purple-900">
            {PHASE_LABEL[info.phase]}
          </span>
        )}
      </div>
      <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5 text-sm">
        <dt className="text-stone-500">응모 기간</dt>
        <dd className="break-words">{formatServerTime(info.entryOpensAt)} ~ {formatServerTime(info.entryClosesAt)}</dd>
        <dt className="text-stone-500">추첨</dt><dd>{formatServerTime(info.drawAt)}</dd>
        <dt className="text-stone-500">응모 매수</dt><dd>1인 최대 {info.maxQty}매 · 당첨 뒤 24시간 안에 결제</dd>
        <dt className="text-stone-500">응모</dt><dd>{info.entryCount.toLocaleString('ko-KR')}건</dd>
      </dl>

      {mine ? (
        <div className="space-y-1 rounded-lg border border-stone-200 bg-white p-3 text-sm">
          <p className="font-bold">{ENTRY_TEXT[mine.status] ?? '응모 내역이 있어요.'}</p>
          <p className="break-words text-stone-600">
            {mine.qty}매 · {mine.prices.map((p, i) => `${i + 1}순위 ${formatSeatPrice(p)}`).join(' · ')}
          </p>
          {mine.seats.length > 0 && <p className="text-stone-600">배정 좌석 {mine.seats.map(s => s.seatName).join(', ')}</p>}
          <a href="?tab=waitlist" className="inline-block pt-1 text-sm font-bold text-stone-900 underline">
            {mine.status === 'WON' ? '당첨 좌석 결제하러 가기' : '내 응모 현황 보기'}
          </a>
        </div>
      ) : info.phase !== 'OPEN' ? (
        <p className="text-sm text-stone-700">{info.blockReason}</p>
      ) : !signedIn ? (
        <button type="button" onClick={onLogin}
          className="w-full cursor-pointer rounded-lg bg-stone-900 px-4 py-2.5 text-sm font-bold text-white hover:bg-stone-700">
          로그인하고 응모하기
        </button>
      ) : (
        <div className="space-y-3">
          <fieldset className="space-y-1.5">
            <legend className="text-xs font-semibold text-stone-600">희망 등급 (누른 순서가 희망 순위예요)</legend>
            <div className="flex flex-wrap gap-2">
              {info.tiers.map(tier => {
                const rank = prices.indexOf(tier.price);
                return (
                  <button key={tier.price} type="button" aria-pressed={rank >= 0}
                    onClick={() => setPrices(rank >= 0 ? prices.filter(p => p !== tier.price) : [...prices, tier.price])}
                    className={`flex cursor-pointer items-center gap-1.5 rounded-lg border px-3 py-1.5 text-sm ${rank >= 0 ? 'border-stone-900 bg-stone-900 text-white' : 'border-stone-300 bg-white text-stone-800 hover:bg-stone-50'}`}>
                    {rank >= 0 && <span className="rounded bg-white px-1 text-[10px] font-black text-stone-900">{rank + 1}순위</span>}
                    {formatSeatPrice(tier.price)} <span className="text-xs opacity-70">{tier.seats}석</span>
                    {rank >= 0 && <X size={12} aria-hidden />}
                  </button>
                );
              })}
            </div>
          </fieldset>
          <label className="flex items-center gap-2 text-sm">
            <span className="text-xs font-semibold text-stone-600">매수</span>
            <select value={Math.min(qty, maxQty)} onChange={e => setQty(Number(e.target.value))}
              className="cursor-pointer rounded-lg border border-stone-300 bg-white px-2 py-1.5 text-sm">
              {Array.from({ length: maxQty }, (_, i) => i + 1).map(n => <option key={n} value={n}>{n}매</option>)}
            </select>
          </label>
          {!info.enterable && info.blockReason && <p className="text-sm text-stone-700">{info.blockReason}</p>}
          <button type="button" disabled={busy || !info.enterable || prices.length === 0} onClick={enter}
            className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-3 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-200 disabled:text-stone-500">
            {busy && <Loader2 size={16} className="animate-spin" />}
            {prices.length === 0 ? '희망 등급을 골라 주세요' : `${Math.min(qty, maxQty)}매 응모하기`}
          </button>
          <p className="text-xs text-stone-500">한 행사에 한 번만 응모할 수 있어요. 응모 기간 안에는 취소하고 다시 응모할 수 있어요.</p>
        </div>
      )}
      {message && <p role="status" className="text-sm text-stone-800">{message}</p>}
    </section>
  );
}
