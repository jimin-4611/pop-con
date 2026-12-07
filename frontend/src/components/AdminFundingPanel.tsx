import { useEffect, useState } from 'react';
import { ChevronDown, RefreshCw } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  approveFunding, fetchAdminFunding, fetchAdminFundings, fundingDate, fundingPeriod, fundingTime, rejectFunding, won,
  type AdminFundingRow, type FundingEditView, type Page,
} from '../api/funding';
import { Pagination } from './Pagination';

/** [F] 관리자 콘솔 > 펀딩 심사. 승인하면 모집 시작 시각부터 공개 후원을 받는다 */

const statuses = [
  { id: 'PENDING', label: '대기' },
  { id: 'OPEN', label: '승인(공개)' },
  { id: 'REJECTED', label: '반려' },
  { id: 'SUCCEEDED', label: '성공' },
  { id: 'FAILED', label: '미달' },
  { id: 'CANCELLED', label: '취소' },
] as const;

const button = 'cursor-pointer rounded-md border border-stone-300 px-2.5 py-1.5 text-xs font-semibold hover:bg-stone-100 disabled:cursor-default disabled:opacity-40';
const errorText = (e: unknown) => (e instanceof Error ? e.message : '요청을 처리하지 못했어요.');

export function AdminFundingPanel({ onMessage }: { onMessage: (message: string) => void }) {
  const [status, setStatus] = useState<string>('PENDING');
  const [page, setPage] = useState(1);
  const [reload, setReload] = useState(0);
  const [data, setData] = useState<Page<AdminFundingRow>>();
  const [loadError, setLoadError] = useState('');
  const [openId, setOpenId] = useState<number>();
  const [detail, setDetail] = useState<FundingEditView>();
  const [rejectFor, setRejectFor] = useState<number>();
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    setData(undefined);
    setLoadError('');
    fetchAdminFundings(status, page, controller.signal).then(result => {
      if (controller.signal.aborted) return;
      if (result.totalPages < page) setPage(result.totalPages);
      else setData(result);
    }).catch(e => { if (!controller.signal.aborted) setLoadError(errorText(e)); });
    return () => controller.abort();
  }, [status, page, reload]);

  useEffect(() => {
    if (openId === undefined) return;
    const controller = new AbortController();
    setDetail(undefined);
    fetchAdminFunding(openId, controller.signal).then(setDetail).catch(e => {
      if (!controller.signal.aborted) onMessage(errorText(e));
    });
    return () => controller.abort();
  }, [openId, onMessage]);

  async function act(row: AdminFundingRow, kind: 'approve' | 'reject') {
    if (busy) return;
    setBusy(true);
    onMessage('');
    try {
      if (kind === 'approve') await approveFunding(row.fundingId);
      else await rejectFunding(row.fundingId, reason.trim());
      onMessage(kind === 'approve' ? `'${row.title}' 펀딩을 승인했어요.` : `'${row.title}' 펀딩을 반려했어요.`);
      setRejectFor(undefined);
      setReason('');
      setReload(value => value + 1);
    } catch (e) {
      onMessage(errorText(e));
      if (e instanceof ApiError && e.status === 409) setReload(value => value + 1);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-label="펀딩 심사" className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div role="group" aria-label="심사 상태" className="flex flex-wrap gap-1.5">
          {statuses.map(filter => (
            <button key={filter.id} type="button" aria-pressed={status === filter.id} disabled={busy}
              className={`${button} ${status === filter.id ? 'bg-stone-100 text-stone-950' : 'bg-white text-stone-600'}`}
              onClick={() => { setOpenId(undefined); setRejectFor(undefined); setPage(1); setStatus(filter.id); }}>
              {filter.label}
            </button>
          ))}
        </div>
        <button type="button" className={`${button} inline-flex items-center gap-1.5 bg-white`} disabled={busy}
          onClick={() => setReload(value => value + 1)}>
          <RefreshCw className="w-3.5 h-3.5" /> 새로고침
        </button>
      </div>

      {loadError && <p role="alert" className="text-sm text-rose-700">{loadError}</p>}
      {!data ? <p role="status" className="text-sm text-stone-500 py-4">불러오는 중…</p>
        : data.content.length === 0 ? <p className="py-6 text-center text-sm text-stone-400">해당 상태의 펀딩이 없어요.</p>
        : (
          <ul className="divide-y divide-stone-200">
            {data.content.map(row => (
              <li key={row.fundingId} className="py-3 space-y-2">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div className="min-w-0">
                    <div className="text-[11px] font-bold text-stone-500">{row.typeName} · {row.creatorNickname}{row.eventTitle && ` · ${row.eventTitle}`}</div>
                    <div className="text-sm font-black break-words">{row.title}</div>
                    <div className="text-xs text-stone-600">
                      목표 {won(row.goalAmount)} · {fundingPeriod(row.startsAt, row.endsAt)} · 리워드 {row.rewardCount}개{row.busCount > 0 && ` · 버스 ${row.busCount}대`}
                    </div>
                    {row.rejectReason && <p className="text-xs text-rose-700 break-words">반려 사유: {row.rejectReason}</p>}
                  </div>
                  <div className="flex flex-wrap gap-1.5">
                    <button type="button" className={`${button} inline-flex items-center gap-1`} aria-expanded={openId === row.fundingId}
                      onClick={() => setOpenId(openId === row.fundingId ? undefined : row.fundingId)}>
                      내용 <ChevronDown className={`w-3.5 h-3.5 transition-transform ${openId === row.fundingId ? 'rotate-180' : ''}`} />
                    </button>
                    {row.status === 'PENDING' && (
                      <>
                        <button type="button" className={`${button} bg-emerald-50 border-emerald-300`} disabled={busy} onClick={() => void act(row, 'approve')}>승인</button>
                        <button type="button" className={button} disabled={busy} onClick={() => { setRejectFor(row.fundingId); setReason(''); }}>반려</button>
                      </>
                    )}
                  </div>
                </div>
                {rejectFor === row.fundingId && (
                  <div className="flex flex-col sm:flex-row gap-2">
                    <input value={reason} onChange={e => setReason(e.target.value)} maxLength={500} placeholder="반려 사유 (관계자에게 보여요)"
                      className="flex-1 rounded-md border border-stone-300 px-2.5 py-1.5 text-sm" />
                    <button type="button" className={button} disabled={busy || !reason.trim()} onClick={() => void act(row, 'reject')}>반려하기</button>
                  </div>
                )}
                {openId === row.fundingId && (
                  !detail ? <p className="text-xs text-stone-500">불러오는 중…</p> : (
                    <div className="rounded-lg bg-stone-50 border border-stone-200 p-3 space-y-2 text-xs">
                      {detail.summary && <p className="font-bold break-words">{detail.summary}</p>}
                      {detail.description && <p className="whitespace-pre-wrap break-words text-stone-700 max-h-48 overflow-y-auto">{detail.description}</p>}
                      {detail.imageUrl && <p className="break-all">이미지: {detail.imageUrl}</p>}
                      <ul className="space-y-0.5">
                        {detail.rewards.map(r => <li key={r.rewardId}>· {r.name} {won(r.price)} × {r.totalQty}개 (1인 {r.maxPerMember}개)</li>)}
                      </ul>
                      {detail.buses.length > 0 && (
                        <ul className="space-y-0.5">
                          {detail.buses.map(b => <li key={b.busId}>· {b.routeName} · {b.departurePlace} {fundingTime(b.departureAt)} · {b.totalSeats}석 (최소 {b.minPassengers}명)</li>)}
                        </ul>
                      )}
                      {detail.ad && <p>광고: {detail.ad.adPlace} · {fundingDate(detail.ad.adStartsOn)} ~ {fundingDate(detail.ad.adEndsOn)}</p>}
                    </div>
                  )
                )}
              </li>
            ))}
          </ul>
        )}
      {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
    </section>
  );
}
