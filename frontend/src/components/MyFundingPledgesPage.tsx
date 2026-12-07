import { useCallback, useEffect, useState } from 'react';
import { HandCoins, Heart } from 'lucide-react';
import {
  cancelPledge, fetchMyFundingWishes, fetchMyPledges, fundingTime,
  PHASE_LABEL, PLEDGE_LABEL, won, type FundingCard, type Page, type PledgeView,
} from '../api/funding';
import type { OrderPaymentStatus } from '../api/orderPayment';
import { OrderPaymentPanel } from './OrderPaymentPanel';
import { Pagination } from './Pagination';
import { FundingCardView } from './FundingView';
import { secondsLeft } from '../utils/serverTime';

/** [F] 마이 페이지: 내 펀딩 후원 내역(결제·취소)과 찜한 펀딩 */

const errorText = (e: unknown) => (e instanceof Error ? e.message : '요청을 처리하지 못했어요.');

export function MyFundingPledgesPage({ onOpenFunding }: { onOpenFunding: (fundingId: number) => void }) {
  const [tab, setTab] = useState<'pledges' | 'wishes'>('pledges');
  return (
    <article className="space-y-5 pb-10">
      <div>
        <h1 className="text-2xl font-black">내 펀딩</h1>
        <p className="mt-1 text-sm text-stone-600">후원한 펀딩의 결제·취소 상태와 찜한 펀딩을 여기서 봐요.</p>
      </div>
      <nav aria-label="내 펀딩 메뉴" className="flex gap-1.5 bg-white border-2 border-stone-900 rounded-2xl p-1.5 w-fit max-w-full overflow-x-auto">
        {([['pledges', '후원 내역', HandCoins], ['wishes', '찜한 펀딩', Heart]] as const).map(([id, label, Icon]) => (
          <button key={id} type="button" aria-current={tab === id ? 'page' : undefined} onClick={() => setTab(id)}
            className={`flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs sm:text-sm font-black whitespace-nowrap cursor-pointer ${
              tab === id ? 'bg-stone-900 text-white' : 'text-stone-700 hover:bg-stone-100'}`}>
            <Icon className="w-4 h-4" /> {label}
          </button>
        ))}
      </nav>
      {tab === 'pledges' ? <PledgeList onOpenFunding={onOpenFunding} /> : <FundingWishList onOpenFunding={onOpenFunding} />}
    </article>
  );
}

function PledgeList({ onOpenFunding }: { onOpenFunding: (fundingId: number) => void }) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<PledgeView> | null>(null);
  const [receivedAt, setReceivedAt] = useState(0);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const refresh = useCallback(() => setReload(value => value + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    fetchMyPledges(page, controller.signal)
      .then(result => { setData(result); setReceivedAt(Date.now()); setError(''); })
      .catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [page, reload]);

  if (error) return <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{error}</p>;
  if (!data) return <p role="status" className="text-sm text-stone-600">불러오는 중…</p>;
  if (data.content.length === 0) {
    return <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">아직 후원한 펀딩이 없어요.</p>;
  }
  return (
    <section className="space-y-3">
      {data.content.map(pledge => (
        <PledgeRow key={pledge.pledgeId} pledge={pledge} receivedAt={receivedAt} onChanged={refresh} onOpenFunding={onOpenFunding} />
      ))}
      <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
    </section>
  );
}

const PAYMENT_RESULT_TEXT: Record<string, string> = {
  CONFIRMED: '후원이 완료됐어요.',
  FAILED: '결제가 승인되지 않아 후원이 취소됐어요.',
  EXPIRED: '결제 시간이 지나 후원이 취소됐어요.',
  CANCELLED: '후원이 취소됐어요. 결제한 금액은 자동으로 환불돼요.',
};

function PledgeRow({ pledge, receivedAt, onChanged, onOpenFunding }: {
  /** receivedAt: 이 목록을 받은 때의 Date.now() (pledge.serverNow와 함께 서버 시각을 센다) */
  pledge: PledgeView; receivedAt: number; onChanged: () => void; onOpenFunding: (fundingId: number) => void;
}) {
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const status = PLEDGE_LABEL[pledge.status] ?? PLEDGE_LABEL.PENDING;
  const phase = PHASE_LABEL[pledge.fundingPhase] ?? PHASE_LABEL.ONGOING;
  const holdOpen = pledge.status === 'PENDING' && pledge.holdExpiresAt !== null
    && secondsLeft(pledge.holdExpiresAt, pledge.serverNow, receivedAt) > 0;
  const cancellable = (pledge.status === 'PLEDGED' && pledge.fundingPhase === 'ONGOING') || holdOpen;

  async function run(action: () => Promise<string>) {
    setBusy(true);
    setMessage('');
    try {
      setMessage(await action());
      onChanged();
    } catch (e) {
      setMessage(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  const cancel = () => {
    const text = pledge.status === 'PLEDGED'
      ? `후원을 취소할까요?\n후원금 ${won(pledge.amount)}은 환불돼요. 취소는 되돌릴 수 없어요.`
      : '결제 대기 중인 후원을 취소할까요?';
    if (!window.confirm(text)) return;
    void run(async () => {
      await cancelPledge(pledge.pledgeId);
      return '후원을 취소했어요.';
    });
  };

  return (
    <div className="rounded-xl border border-stone-200 bg-white p-4 sm:p-5 space-y-3">
      <div className="flex items-start gap-3">
        <button type="button" onClick={() => onOpenFunding(pledge.fundingId)}
          className="w-16 h-16 flex-shrink-0 flex items-center justify-center rounded-xl overflow-hidden border border-stone-200 bg-amber-100 cursor-pointer" aria-label={`${pledge.fundingTitle} 펀딩 보기`}>
          {pledge.imageUrl
            ? <img src={pledge.imageUrl} alt="" referrerPolicy="no-referrer" className="w-full h-full object-cover" />
            : <HandCoins className="w-6 h-6 text-amber-700/60" />}
        </button>
        <div className="min-w-0 flex-1 space-y-1">
          <div className="flex flex-wrap items-center gap-1.5">
            <span className={`rounded-full px-2 py-0.5 text-[11px] font-bold ${status.tone}`}>{status.label}</span>
            <span className={`rounded-full border px-2 py-0.5 text-[11px] font-bold ${phase.tone}`}>{phase.label}</span>
          </div>
          <button type="button" onClick={() => onOpenFunding(pledge.fundingId)} className="block text-left text-base font-bold break-words hover:underline cursor-pointer">
            {pledge.fundingTitle}
          </button>
          <p className="text-sm text-stone-600 break-words">
            {pledge.rewardName}{pledge.busRouteName && ` · ${pledge.busRouteName}`} × {pledge.qty} · <b className="text-stone-900">{won(pledge.amount)}</b>
          </p>
          <p className="text-xs text-stone-500">
            {pledge.status === 'PENDING' && pledge.holdExpiresAt ? `${fundingTime(pledge.holdExpiresAt)}까지 결제`
              : pledge.pledgedAt ? `후원 ${fundingTime(pledge.pledgedAt)}` : `신청 ${fundingTime(pledge.createdAt)}`}
            {pledge.cancelledAt && ` · ${pledge.status === 'REFUNDED' ? '환불' : '종료'} ${fundingTime(pledge.cancelledAt)}`}
            {' · '}마감 {fundingTime(pledge.fundingEndsAt)}
          </p>
        </div>
      </div>
      {holdOpen && (
        <div className="sm:ml-auto sm:max-w-xs">
          <OrderPaymentPanel kind="funding" orderId={pledge.pledgeId} amount={pledge.amount}
            onSettled={(result: OrderPaymentStatus) => { setMessage(PAYMENT_RESULT_TEXT[result.displayStatus] ?? ''); onChanged(); }} />
        </div>
      )}
      {cancellable && (
        <div className="flex flex-wrap gap-2 justify-end">
          {cancellable && (
            <button type="button" disabled={busy} onClick={cancel}
              className="px-3 py-2 rounded-lg border border-stone-300 text-xs font-bold cursor-pointer hover:bg-stone-100 disabled:opacity-40">
              후원 취소
            </button>
          )}
        </div>
      )}
      {message && <p role="status" className="text-sm text-stone-700">{message}</p>}
    </div>
  );
}

export function FundingWishList({ onOpenFunding }: { onOpenFunding: (fundingId: number) => void }) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<FundingCard> | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    fetchMyFundingWishes(page, controller.signal)
      .then(result => { setData(result); setError(''); })
      .catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [page]);

  if (error) return <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{error}</p>;
  if (!data) return <p role="status" className="text-sm text-stone-600">불러오는 중…</p>;
  if (data.content.length === 0) {
    return <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">찜한 펀딩이 없어요.</p>;
  }
  const now = Date.now();
  return (
    <section className="space-y-4">
      <div className="grid grid-cols-1 min-[420px]:grid-cols-2 lg:grid-cols-3 gap-3 sm:gap-5">
        {data.content.map(card => <FundingCardView key={card.fundingId} card={card} now={now} onOpen={() => onOpenFunding(card.fundingId)} />)}
      </div>
      <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
    </section>
  );
}
