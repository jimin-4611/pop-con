import { useEffect, useState } from 'react';
import { HandCoins, Loader2, RefreshCw, Users } from 'lucide-react';
import {
  dDay, fetchFundingTypes, fetchFundings, fundingPercent, PHASE_LABEL, won,
  type FundingCard, type FundingListState, type FundingSort, type FundingType, type Page,
} from '../api/funding';
import { Pagination } from './Pagination';
import { FundingDetailPage } from './FundingDetailPage';

/**
 * [F] 펀딩 탭. 목록과 상세를 한 화면에서 바꾼다. 상세는 URL ?tab=funding&fundingId= 로 새로고침해도 유지된다.
 */

const STATES: { id: FundingListState; label: string }[] = [
  { id: 'ALL', label: '전체' },
  { id: 'ONGOING', label: '모집 중' },
  { id: 'UPCOMING', label: '오픈 예정' },
  { id: 'CLOSED', label: '마감' },
];

const SORTS: { id: FundingSort; label: string }[] = [
  { id: 'ENDING', label: '마감 임박순' },
  { id: 'POPULAR', label: '후원 많은 순' },
  { id: 'LATEST', label: '최신순' },
];

function readFundingId(): number | null {
  const value = new URLSearchParams(window.location.search).get('fundingId');
  const id = value ? Number(value) : NaN;
  return Number.isInteger(id) && id > 0 ? id : null;
}

function pushFundingUrl(fundingId: number | null) {
  const url = new URL(window.location.href);
  url.search = '';
  url.searchParams.set('tab', 'funding');
  if (fundingId !== null) url.searchParams.set('fundingId', String(fundingId));
  window.history.pushState(null, '', url);
}

export function FundingView({ signedIn, onLogin }: { signedIn: boolean; onLogin: () => void }) {
  const [fundingId, setFundingId] = useState<number | null>(readFundingId);

  useEffect(() => {
    const sync = () => setFundingId(readFundingId());
    window.addEventListener('popstate', sync);
    return () => window.removeEventListener('popstate', sync);
  }, []);

  const open = (id: number | null) => {
    pushFundingUrl(id);
    setFundingId(id);
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  if (fundingId !== null) {
    return <FundingDetailPage key={fundingId} fundingId={fundingId} signedIn={signedIn} onLogin={onLogin} onBack={() => open(null)} />;
  }
  return <FundingList onOpen={open} />;
}

function FundingList({ onOpen }: { onOpen: (id: number) => void }) {
  const [types, setTypes] = useState<FundingType[]>([]);
  const [state, setState] = useState<FundingListState>('ALL');
  const [typeCode, setTypeCode] = useState('');
  const [sort, setSort] = useState<FundingSort>('ENDING');
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<FundingCard> | null>(null);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    fetchFundingTypes(controller.signal).then(setTypes).catch(() => undefined);
    return () => controller.abort();
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    setData(null);
    setError('');
    fetchFundings({ state, sort, typeCode: typeCode || undefined, page, size: 12 }, controller.signal)
      .then(result => { if (!controller.signal.aborted) setData(result); })
      .catch(e => { if (!controller.signal.aborted) setError(e instanceof Error ? e.message : '펀딩을 불러오지 못했어요.'); });
    return () => controller.abort();
  }, [state, sort, typeCode, page, reload]);

  const now = Date.now();
  const pill = (active: boolean) => `px-3 py-1.5 rounded-xl text-xs font-black whitespace-nowrap cursor-pointer border transition-colors ${
    active ? 'bg-stone-900 text-white border-stone-900' : 'bg-white text-stone-700 border-stone-300 hover:border-stone-900'}`;

  return (
    <section className="space-y-5">
      <div className="bg-stone-900 text-white rounded-3xl border-2 border-stone-900 px-5 sm:px-7 py-5 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3 min-w-0">
          <div className="w-10 h-10 rounded-2xl bg-amber-400 text-stone-900 flex items-center justify-center flex-shrink-0">
            <HandCoins className="w-5 h-5" />
          </div>
          <div className="min-w-0">
            <h1 className="text-lg sm:text-xl font-black tracking-tight">팬 펀딩</h1>
            <p className="text-xs text-stone-300">팬 버스 · 응원 광고 · 굿즈 제작, 함께 모으면 현실이 돼요</p>
          </div>
        </div>
        <button type="button" onClick={() => setReload(value => value + 1)}
          className="flex items-center gap-1.5 px-3 py-2 rounded-xl bg-stone-800 hover:bg-stone-700 border border-stone-700 text-xs font-bold cursor-pointer">
          <RefreshCw className="w-3.5 h-3.5 text-amber-400" /> 새로고침
        </button>
      </div>

      <div className="space-y-2.5">
        <div role="group" aria-label="진행 상태" className="flex gap-1.5 overflow-x-auto pb-1">
          {STATES.map(item => (
            <button key={item.id} type="button" aria-pressed={state === item.id} className={pill(state === item.id)}
              onClick={() => { setPage(1); setState(item.id); }}>
              {item.label}
            </button>
          ))}
        </div>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div role="group" aria-label="펀딩 유형" className="flex gap-1.5 overflow-x-auto pb-1 min-w-0">
            <button type="button" aria-pressed={typeCode === ''} className={pill(typeCode === '')}
              onClick={() => { setPage(1); setTypeCode(''); }}>모든 유형</button>
            {types.map(type => (
              <button key={type.typeCode} type="button" aria-pressed={typeCode === type.typeCode}
                className={pill(typeCode === type.typeCode)} title={type.description ?? undefined}
                onClick={() => { setPage(1); setTypeCode(type.typeCode); }}>
                {type.name}
              </button>
            ))}
          </div>
          <select value={sort} onChange={e => { setPage(1); setSort(e.target.value as FundingSort); }} aria-label="정렬"
            className="px-2.5 py-1.5 rounded-xl border border-stone-300 bg-white text-xs font-black cursor-pointer focus:outline-none focus:border-stone-900">
            {SORTS.map(item => <option key={item.id} value={item.id}>{item.label}</option>)}
          </select>
        </div>
      </div>

      {error ? (
        <div className="p-8 text-center rounded-2xl bg-white border-2 border-rose-300 space-y-3">
          <p className="text-sm font-bold text-rose-700">{error}</p>
          <button type="button" onClick={() => setReload(value => value + 1)} className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black cursor-pointer">
            다시 불러오기
          </button>
        </div>
      ) : !data ? (
        <div className="p-16 flex justify-center text-stone-400"><Loader2 className="w-6 h-6 animate-spin" /></div>
      ) : data.content.length === 0 ? (
        <div className="p-12 text-center rounded-2xl bg-white border-2 border-stone-900 text-stone-500">
          <p className="text-base font-semibold">조건에 맞는 펀딩이 없어요.</p>
          <p className="text-xs mt-1">다른 상태나 유형을 골라 보세요.</p>
        </div>
      ) : (
        <div className="grid grid-cols-1 min-[420px]:grid-cols-2 lg:grid-cols-3 gap-3 sm:gap-5">
          {data.content.map(card => <FundingCardView key={card.fundingId} card={card} now={now} onOpen={() => onOpen(card.fundingId)} />)}
        </div>
      )}
      {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
    </section>
  );
}

export function FundingCardView({ card, now, onOpen }: { card: FundingCard; now: number; onOpen: () => void }) {
  const percent = fundingPercent(card.pledgedAmount, card.goalAmount);
  const phase = PHASE_LABEL[card.phase] ?? PHASE_LABEL.ONGOING;
  return (
    <button type="button" onClick={onOpen}
      className="group text-left bg-white border-2 border-stone-900 rounded-2xl overflow-hidden flex flex-col cursor-pointer hover:-translate-y-0.5 transition-transform">
      <div className="relative aspect-[4/3] bg-gradient-to-br from-amber-200 via-amber-100 to-rose-100 overflow-hidden">
        {card.imageUrl
          ? <img src={card.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" className="w-full h-full object-cover" />
          : <div className="w-full h-full flex items-center justify-center"><HandCoins className="w-10 h-10 text-amber-700/60" /></div>}
        <span className={`absolute top-2 left-2 px-2 py-0.5 rounded-full border text-[11px] font-black ${phase.tone}`}>{phase.label}</span>
        {card.phase === 'ONGOING' && (
          <span className="absolute top-2 right-2 px-2 py-0.5 rounded-full bg-stone-900 text-white text-[11px] font-black font-mono">{dDay(card.endsAt, now)}</span>
        )}
      </div>
      <div className="p-3 sm:p-4 flex-1 flex flex-col gap-1.5">
        <div className="text-[11px] font-bold text-stone-500 truncate">
          {card.typeName}{card.eventTitle && <> · {card.eventTitle}</>}
        </div>
        <h3 className="text-sm sm:text-base font-black text-stone-900 leading-snug line-clamp-2 break-words">{card.title}</h3>
        {card.summary && <p className="text-xs text-stone-600 line-clamp-2 break-words">{card.summary}</p>}
        <div className="mt-auto pt-2 space-y-1.5">
          <div className="h-2 rounded-full bg-stone-100 overflow-hidden" role="progressbar" aria-valuenow={percent} aria-valuemin={0} aria-valuemax={100}
            aria-label="목표 달성률">
            <div className="h-full bg-amber-400" style={{ width: `${Math.min(percent, 100)}%` }} />
          </div>
          <div className="flex items-baseline justify-between gap-2 text-xs">
            <span className="font-black text-amber-700 font-mono">{percent}%</span>
            <span className="font-bold text-stone-800 truncate">{won(card.pledgedAmount)}</span>
          </div>
          <div className="flex items-center gap-1 text-[11px] text-stone-500">
            <Users className="w-3 h-3" /> 후원 {card.backerCount.toLocaleString('ko-KR')}건 · 목표 {won(card.goalAmount)}
          </div>
        </div>
      </div>
    </button>
  );
}
