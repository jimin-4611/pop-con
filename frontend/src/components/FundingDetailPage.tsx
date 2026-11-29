import { useCallback, useEffect, useState } from 'react';
import { ArrowLeft, Bus, CalendarDays, HandCoins, Heart, Loader2, Megaphone, MessageCircle, Minus, Plus, Trash2 } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  cancelPledge, createPledge, dDay, deleteFundingPost, fetchFunding, fetchFundingPaymentMode, fetchFundingPosts,
  fundingDate, fundingPercent, fundingTime, parseServerTime, PHASE_LABEL, postFundingComment, setFundingWish,
  testPayPledge, won, type FundingDetail, type FundingPost, type Page, type PledgeView,
} from '../api/funding';
import { Pagination } from './Pagination';

/** [F] 펀딩 상세: 소개·리워드 선택·후원(선점 → 테스트 결제)·소식·응원 댓글·찜 */

const errorText = (e: unknown) => (e instanceof Error ? e.message : '요청을 처리하지 못했어요.');

interface Props {
  fundingId: number;
  signedIn: boolean;
  onLogin: () => void;
  onBack: () => void;
}

export function FundingDetailPage({ fundingId, signedIn, onLogin, onBack }: Props) {
  const [detail, setDetail] = useState<FundingDetail | null>(null);
  const [loadError, setLoadError] = useState('');
  const [reload, setReload] = useState(0);
  // 서버 시각 기준 카운트다운 (공통 규칙 1)
  const [clockOffset, setClockOffset] = useState(0);
  const [now, setNow] = useState(Date.now);
  const [rewardId, setRewardId] = useState<number | null>(null);
  const [busId, setBusId] = useState<number | null>(null);
  const [qty, setQty] = useState(1);
  const [pledge, setPledge] = useState<PledgeView | null>(null);
  const [testPayment, setTestPayment] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [tab, setTab] = useState<'story' | 'NOTICE' | 'COMMENT'>('story');

  const refresh = useCallback(() => setReload(value => value + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    setLoadError('');
    fetchFunding(fundingId, controller.signal).then(result => {
      if (controller.signal.aborted) return;
      setDetail(result);
      setClockOffset(parseServerTime(result.serverNow) - Date.now());
      setRewardId(previous => previous ?? result.rewards.find(r => r.soldQty < r.totalQty)?.rewardId ?? null);
    }).catch(e => { if (!controller.signal.aborted) setLoadError(errorText(e)); });
    return () => controller.abort();
  }, [fundingId, reload]);

  useEffect(() => {
    if (!signedIn) return;
    const controller = new AbortController();
    fetchFundingPaymentMode(controller.signal).then(mode => setTestPayment(mode.testPayment)).catch(() => undefined);
    return () => controller.abort();
  }, [signedIn]);

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const serverNow = now + clockOffset;

  if (loadError) {
    return (
      <section className="space-y-4">
        <BackButton onBack={onBack} />
        <div className="p-8 text-center rounded-2xl bg-white border-2 border-rose-300 space-y-3">
          <p className="text-sm font-bold text-rose-700">{loadError}</p>
          <button type="button" onClick={refresh} className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black cursor-pointer">다시 불러오기</button>
        </div>
      </section>
    );
  }
  if (!detail) {
    return <div className="p-16 flex justify-center text-stone-400"><Loader2 className="w-6 h-6 animate-spin" /></div>;
  }

  const { funding, rewards, buses, ad } = detail;
  const percent = fundingPercent(funding.pledgedAmount, funding.goalAmount);
  const phase = PHASE_LABEL[funding.phase] ?? PHASE_LABEL.ONGOING;
  const isBus = funding.typeCode === 'BUS';
  const ongoing = funding.phase === 'ONGOING' && parseServerTime(funding.endsAt) > serverNow;
  const reward = rewards.find(r => r.rewardId === rewardId) ?? null;
  const bus = buses.find(b => b.busId === busId) ?? null;
  const rewardLeft = reward ? reward.totalQty - reward.soldQty : 0;
  const busLeft = bus ? bus.totalSeats - bus.soldSeats : Infinity;
  const maxQty = reward ? Math.max(0, Math.min(reward.maxPerMember, rewardLeft, busLeft)) : 0;
  const pickedQty = Math.min(qty, Math.max(maxQty, 1));
  const canPledge = ongoing && !detail.mine && reward !== null && maxQty > 0 && (!isBus || (bus !== null && bus.status === 'OPEN'));

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setMessage('');
    try {
      await action();
    } catch (e) {
      setMessage(errorText(e));
      if (e instanceof ApiError && e.status === 401) onLogin();
    } finally {
      setBusy(false);
    }
  }

  const startPledge = () => {
    if (!signedIn) { onLogin(); return; }
    if (!reward) return;
    void run(async () => {
      setPledge(await createPledge(fundingId, reward.rewardId, isBus ? busId : null, pickedQty));
      refresh();
    });
  };

  const pay = (target: PledgeView) => run(async () => {
    const result = await testPayPledge(target.pledgeId);
    setPledge(result);
    setMessage('후원이 완료됐어요. 내 펀딩 후원에서 확인할 수 있어요.');
    refresh();
  });

  const release = (target: PledgeView) => run(async () => {
    await cancelPledge(target.pledgeId);
    setPledge(null);
    setMessage('결제 대기 중이던 후원을 취소했어요.');
    refresh();
  });

  const toggleWish = () => {
    if (!signedIn) { onLogin(); return; }
    void run(async () => {
      await setFundingWish(fundingId, !detail.wished);
      refresh();
    });
  };

  return (
    <article className="space-y-5 pb-10">
      <BackButton onBack={onBack} />

      <div className="grid grid-cols-1 lg:grid-cols-[1.1fr_1fr] gap-5">
        <div className="relative aspect-[4/3] rounded-3xl border-2 border-stone-900 overflow-hidden bg-gradient-to-br from-amber-200 via-amber-100 to-rose-100">
          {funding.imageUrl
            ? <img src={funding.imageUrl} alt="" referrerPolicy="no-referrer" className="w-full h-full object-cover" />
            : <div className="w-full h-full flex items-center justify-center"><HandCoins className="w-16 h-16 text-amber-700/50" /></div>}
          <span className={`absolute top-3 left-3 px-2.5 py-1 rounded-full border text-xs font-black ${phase.tone}`}>{phase.label}</span>
        </div>

        <div className="space-y-4 min-w-0">
          <div className="space-y-1.5">
            <p className="text-xs font-bold text-stone-500 break-words">
              {funding.typeName} · 개설 {funding.creatorNickname}{funding.eventTitle && <> · 연결 행사 {funding.eventTitle}</>}
            </p>
            <h1 className="text-xl sm:text-2xl font-black text-stone-900 leading-snug break-words">{funding.title}</h1>
            {funding.summary && <p className="text-sm text-stone-600 break-words">{funding.summary}</p>}
          </div>

          <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 space-y-3">
            <div className="flex items-end justify-between gap-2">
              <div>
                <div className="text-2xl font-black font-mono text-amber-700">{percent}%</div>
                <div className="text-sm font-black text-stone-900">{won(funding.pledgedAmount)} <span className="text-xs font-bold text-stone-500">/ 목표 {won(funding.goalAmount)}</span></div>
              </div>
              {funding.phase === 'ONGOING' && <span className="px-2.5 py-1 rounded-full bg-stone-900 text-white text-xs font-black font-mono">{dDay(funding.endsAt, serverNow)}</span>}
            </div>
            <div className="h-2.5 rounded-full bg-stone-100 overflow-hidden" role="progressbar" aria-valuenow={percent} aria-valuemin={0} aria-valuemax={100} aria-label="목표 달성률">
              <div className="h-full bg-amber-400" style={{ width: `${Math.min(percent, 100)}%` }} />
            </div>
            <dl className="grid grid-cols-2 gap-x-3 gap-y-1 text-xs">
              <dt className="text-stone-500">모집 기간</dt>
              <dd className="font-bold text-stone-800 text-right">{fundingDate(funding.startsAt)} ~ {fundingDate(funding.endsAt)}</dd>
              <dt className="text-stone-500">마감</dt>
              <dd className="font-bold text-stone-800 text-right">{fundingTime(funding.endsAt)}</dd>
              <dt className="text-stone-500">후원</dt>
              <dd className="font-bold text-stone-800 text-right">{funding.backerCount.toLocaleString('ko-KR')}건</dd>
            </dl>
            <p className="text-[11px] text-stone-500">마감 때 목표 금액을 채우면 펀딩 성공, 못 채우면 후원금은 모두 환불돼요.</p>
            <button type="button" onClick={toggleWish} disabled={busy} aria-pressed={detail.wished}
              className={`w-full flex items-center justify-center gap-1.5 py-2 rounded-xl border-2 text-xs font-black cursor-pointer disabled:opacity-50 ${
                detail.wished ? 'border-rose-400 bg-rose-50 text-rose-700' : 'border-stone-300 bg-white text-stone-700 hover:border-stone-900'}`}>
              <Heart className={`w-4 h-4 ${detail.wished ? 'fill-rose-500 text-rose-500' : ''}`} />
              {detail.wished ? '찜한 펀딩' : '찜하기'} · {funding.wishCount.toLocaleString('ko-KR')}
            </button>
          </div>
        </div>
      </div>

      {ad && (
        <section className="bg-white border-2 border-stone-900 rounded-2xl p-4 space-y-1 text-sm">
          <h2 className="flex items-center gap-1.5 font-black"><Megaphone className="w-4 h-4" /> 광고 게재 정보</h2>
          <p className="text-stone-700 break-words">{ad.adPlace} · {fundingDate(ad.adStartsOn)} ~ {fundingDate(ad.adEndsOn)}</p>
          {ad.designUrl && <a href={ad.designUrl} target="_blank" rel="noopener noreferrer" className="text-xs font-bold underline">시안 보기</a>}
        </section>
      )}

      <section className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-4" aria-labelledby="reward-title">
        <h2 id="reward-title" className="text-base font-black">리워드 선택</h2>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
          {rewards.map(item => {
            const left = item.totalQty - item.soldQty;
            const selected = item.rewardId === rewardId;
            return (
              <button key={item.rewardId} type="button" disabled={left <= 0} aria-pressed={selected}
                onClick={() => { setRewardId(item.rewardId); setQty(1); }}
                className={`text-left p-3 rounded-xl border-2 cursor-pointer disabled:cursor-default disabled:opacity-50 ${
                  selected ? 'border-stone-900 bg-amber-50' : 'border-stone-200 bg-white hover:border-stone-500'}`}>
                <div className="flex items-start justify-between gap-2">
                  <span className="font-black text-sm break-words min-w-0">{item.name}</span>
                  <span className="font-black text-sm font-mono flex-shrink-0">{won(item.price)}</span>
                </div>
                {item.description && <p className="mt-1 text-xs text-stone-600 whitespace-pre-wrap break-words">{item.description}</p>}
                <p className="mt-1.5 text-[11px] font-bold text-stone-500">
                  {left > 0 ? `남은 수량 ${left.toLocaleString('ko-KR')}개` : '모두 소진'} · 1인 최대 {item.maxPerMember}개
                </p>
              </button>
            );
          })}
        </div>

        {isBus && (
          <div className="space-y-2">
            <h3 className="flex items-center gap-1.5 text-sm font-black"><Bus className="w-4 h-4" /> 탑승할 버스</h3>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              {buses.map(item => {
                const left = item.totalSeats - item.soldSeats;
                const usable = item.status === 'OPEN' && left > 0;
                return (
                  <button key={item.busId} type="button" disabled={!usable} aria-pressed={item.busId === busId}
                    onClick={() => { setBusId(item.busId); setQty(1); }}
                    className={`text-left p-3 rounded-xl border-2 cursor-pointer disabled:cursor-default disabled:opacity-50 ${
                      item.busId === busId ? 'border-stone-900 bg-sky-50' : 'border-stone-200 bg-white hover:border-stone-500'}`}>
                    <div className="font-black text-sm break-words">{item.routeName}</div>
                    <p className="text-xs text-stone-600 break-words">{item.departurePlace} · {fundingTime(item.departureAt)} 출발</p>
                    {item.returnAt && <p className="text-xs text-stone-600">복귀 {fundingTime(item.returnAt)}</p>}
                    <p className="mt-1 text-[11px] font-bold text-stone-500">
                      {item.status === 'CONFIRMED' ? '운행 확정' : item.status === 'CANCELLED' ? '운행 취소'
                        : `남은 좌석 ${left}석`} · 최소 {item.minPassengers}명이면 운행
                    </p>
                  </button>
                );
              })}
            </div>
          </div>
        )}

        <div className="flex flex-wrap items-center justify-between gap-3 pt-2 border-t border-stone-200">
          <div className="flex items-center gap-2">
            <span className="text-xs font-bold text-stone-600">{isBus ? '좌석 수' : '수량'}</span>
            <div className="flex items-center rounded-xl border-2 border-stone-900 overflow-hidden">
              <button type="button" aria-label="수량 줄이기" disabled={pickedQty <= 1} onClick={() => setQty(pickedQty - 1)}
                className="p-2 cursor-pointer disabled:opacity-30"><Minus className="w-3.5 h-3.5" /></button>
              <span className="w-8 text-center font-black font-mono" aria-live="polite">{pickedQty}</span>
              <button type="button" aria-label="수량 늘리기" disabled={pickedQty >= maxQty} onClick={() => setQty(pickedQty + 1)}
                className="p-2 cursor-pointer disabled:opacity-30"><Plus className="w-3.5 h-3.5" /></button>
            </div>
          </div>
          <div className="text-right">
            <div className="text-[11px] text-stone-500">후원 금액</div>
            <div className="text-lg font-black font-mono">{won((reward?.price ?? 0) * pickedQty)}</div>
          </div>
        </div>

        {pledge && pledge.status === 'PENDING' ? (
          <PledgeHold pledge={pledge} serverNow={serverNow} testPayment={testPayment} busy={busy} onPay={pay} onRelease={release} />
        ) : (
          <button type="button" onClick={startPledge} disabled={busy || (signedIn && !canPledge)}
            className="w-full py-3 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-sm font-black text-stone-950 cursor-pointer disabled:opacity-40 disabled:cursor-default">
            {!signedIn ? '로그인하고 후원하기'
              : detail.mine ? '내가 연 펀딩이에요'
              : !ongoing ? (funding.phase === 'UPCOMING' ? `${fundingTime(funding.startsAt)} 오픈` : '모집이 끝났어요')
              : isBus && !bus ? '탑승할 버스를 골라 주세요'
              : maxQty === 0 ? '남은 수량이 없어요'
              : '후원하기'}
          </button>
        )}
        {message && <p role="status" className="text-sm font-bold text-stone-800">{message}</p>}
      </section>

      <section className="space-y-3">
        <nav aria-label="펀딩 내용" className="flex gap-1.5 overflow-x-auto bg-white border-2 border-stone-900 rounded-2xl p-1.5">
          {([['story', '프로젝트 소개', HandCoins], ['NOTICE', '소식', Megaphone], ['COMMENT', '응원 댓글', MessageCircle]] as const).map(([id, label, Icon]) => (
            <button key={id} type="button" aria-current={tab === id ? 'page' : undefined} onClick={() => setTab(id)}
              className={`flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs sm:text-sm font-black whitespace-nowrap cursor-pointer ${
                tab === id ? 'bg-stone-900 text-white' : 'text-stone-700 hover:bg-stone-100'}`}>
              <Icon className="w-4 h-4" /> {label}
            </button>
          ))}
        </nav>
        {tab === 'story' ? (
          <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-2">
            {detail.description
              ? <p className="text-sm text-stone-800 whitespace-pre-wrap break-words leading-relaxed">{detail.description}</p>
              : <p className="text-sm text-stone-400">등록된 소개가 없어요.</p>}
            <p className="flex items-center gap-1 text-[11px] text-stone-500 pt-2 border-t border-stone-100">
              <CalendarDays className="w-3 h-3" /> {fundingTime(funding.startsAt)} ~ {fundingTime(funding.endsAt)}
            </p>
          </div>
        ) : (
          <FundingPosts key={tab} fundingId={fundingId} type={tab} signedIn={signedIn} onLogin={onLogin} />
        )}
      </section>
    </article>
  );
}

function BackButton({ onBack }: { onBack: () => void }) {
  return (
    <button type="button" onClick={onBack} className="flex items-center gap-1 text-sm font-bold text-stone-700 hover:text-stone-950 cursor-pointer">
      <ArrowLeft className="w-4 h-4" /> 펀딩 목록
    </button>
  );
}

/** 선점한 후원: 서버가 준 만료 시각까지 카운트다운하고 결제(테스트) 또는 취소 */
export function PledgeHold({ pledge, serverNow, testPayment, busy, onPay, onRelease }: {
  pledge: PledgeView; serverNow: number; testPayment: boolean; busy: boolean;
  onPay: (pledge: PledgeView) => void; onRelease: (pledge: PledgeView) => void;
}) {
  const left = pledge.holdExpiresAt ? Math.max(0, parseServerTime(pledge.holdExpiresAt) - serverNow) : 0;
  const minutes = Math.floor(left / 60_000);
  const seconds = Math.floor((left % 60_000) / 1000);
  const expired = left <= 0;
  return (
    <div className="rounded-xl border-2 border-amber-400 bg-amber-50 p-3 space-y-2.5">
      <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
        <span className="font-black text-amber-950 break-words min-w-0">
          {pledge.rewardName}{pledge.busRouteName && ` · ${pledge.busRouteName}`} × {pledge.qty} · {won(pledge.amount)}
        </span>
        <span className="font-mono font-black text-amber-900" aria-live="polite">
          {expired ? '결제 시간이 지났어요' : `${minutes}:${String(seconds).padStart(2, '0')} 남음`}
        </span>
      </div>
      <p className="text-[11px] text-amber-900">시간 안에 결제하지 않으면 잡아 둔 수량이 다른 팬에게 돌아가요.</p>
      {/* TODO(확인 필요): 결제 서버에 FUNDING 주문 유형이 생기면 토스 결제창으로 바꾼다 */}
      <div className="flex gap-2">
        <button type="button" disabled={busy || expired || !testPayment} onClick={() => onPay(pledge)}
          className="flex-1 py-2.5 rounded-xl bg-stone-900 text-white text-xs font-black cursor-pointer disabled:opacity-40 disabled:cursor-default">
          {testPayment ? '테스트 결제로 후원 완료' : '결제 준비 중'}
        </button>
        <button type="button" disabled={busy} onClick={() => onRelease(pledge)}
          className="px-3 py-2.5 rounded-xl border-2 border-stone-300 bg-white text-xs font-black cursor-pointer disabled:opacity-40">
          취소
        </button>
      </div>
    </div>
  );
}

function FundingPosts({ fundingId, type, signedIn, onLogin }: {
  fundingId: number; type: 'NOTICE' | 'COMMENT'; signedIn: boolean; onLogin: () => void;
}) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<FundingPost> | null>(null);
  const [error, setError] = useState('');
  const [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    fetchFundingPosts(fundingId, type, page, controller.signal)
      .then(result => { setData(result); setError(''); })
      .catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [fundingId, type, page, reload]);

  async function submit() {
    if (!signedIn) { onLogin(); return; }
    if (!draft.trim() || busy) return;
    setBusy(true);
    try {
      await postFundingComment(fundingId, draft);
      setDraft('');
      setPage(1);
      setReload(value => value + 1);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  async function remove(postId: number) {
    if (!window.confirm('이 댓글을 지울까요?')) return;
    try {
      await deleteFundingPost(postId);
      setReload(value => value + 1);
    } catch (e) {
      setError(errorText(e));
    }
  }

  return (
    <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3">
      {type === 'COMMENT' && (
        <div className="space-y-2">
          <textarea value={draft} onChange={e => setDraft(e.target.value)} maxLength={2000} rows={3}
            placeholder={signedIn ? '응원 한마디를 남겨 주세요.' : '로그인하면 응원 댓글을 남길 수 있어요.'}
            className="w-full rounded-xl border border-stone-300 p-3 text-sm focus:outline-none focus:border-stone-900" />
          <div className="flex justify-end">
            <button type="button" onClick={() => void submit()} disabled={busy || (signedIn && !draft.trim())}
              className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black cursor-pointer disabled:opacity-40">
              {signedIn ? '댓글 남기기' : '로그인'}
            </button>
          </div>
        </div>
      )}
      {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
      {!data ? <p role="status" className="text-sm text-stone-500">불러오는 중…</p>
        : data.content.length === 0 ? (
          <p className="py-6 text-center text-sm text-stone-400">{type === 'NOTICE' ? '아직 올라온 소식이 없어요.' : '첫 응원 댓글을 남겨 보세요.'}</p>
        ) : (
          <ul className="divide-y divide-stone-100">
            {data.content.map(post => (
              <li key={post.postId} className="py-3 space-y-1">
                <div className="flex items-center justify-between gap-2 text-xs">
                  <span className="font-black text-stone-900">{post.authorNickname}</span>
                  <span className="flex items-center gap-2 text-stone-400 font-mono">
                    {fundingTime(post.createdAt)}
                    {post.mine && type === 'COMMENT' && (
                      <button type="button" onClick={() => void remove(post.postId)} aria-label="댓글 지우기" className="text-stone-400 hover:text-rose-600 cursor-pointer">
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    )}
                  </span>
                </div>
                <p className="text-sm text-stone-800 whitespace-pre-wrap break-words">{post.content}</p>
              </li>
            ))}
          </ul>
        )}
      {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
    </div>
  );
}
