import { useEffect, useState } from 'react';
import { ChevronDown, RefreshCw } from 'lucide-react';
import type { Page } from '../api/admin';
import { ApiError } from '../api/http';
import { approveTicketing, fetchTicketingReviews, rejectTicketing, type ReviewStatus, type TicketingReview } from '../api/ticketingReview';

const statuses: { id: ReviewStatus; label: string }[] = [
  { id: 'PENDING', label: '대기' },
  { id: 'APPROVED', label: '승인' },
  { id: 'REJECTED', label: '반려' },
];

const categories: Record<string, string> = {
  PERFORMANCE: '공연', MOVIE: '영화', EXHIBITION: '전시', POPUP: '팝업스토어', COLLAB_CAFE: '콜라보카페', FESTIVAL: '축제',
};

const button = 'cursor-pointer rounded-md border border-stone-300 px-2.5 py-1.5 text-xs font-semibold hover:bg-stone-100 disabled:cursor-default disabled:opacity-40';
const time = (value: string) => value.replace('T', ' ').slice(0, 16);
const money = (value: number) => `${value.toLocaleString('ko-KR')}원`;
const errorMessage = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';

export function TicketingReviewPanel({ onMessage }: { onMessage: (message: string) => void }) {
  const [status, setStatus] = useState<ReviewStatus>('PENDING');
  const [page, setPage] = useState(1);
  const [reload, setReload] = useState(0);
  const [data, setData] = useState<Page<TicketingReview>>();
  const [loadError, setLoadError] = useState('');
  const [action, setAction] = useState<{ id: number; kind: 'approve' | 'reject' }>();
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    setData(undefined);
    setLoadError('');
    fetchTicketingReviews(status, page, controller.signal).then(result => {
      if (controller.signal.aborted) return;
      if (result.totalPages < page) setPage(result.totalPages);
      else setData(result);
    }).catch(error => {
      if (!controller.signal.aborted) setLoadError(errorMessage(error));
    });
    return () => controller.abort();
  }, [status, page, reload]);

  async function submit(row: TicketingReview, kind: 'approve' | 'reject') {
    if (busy) return;
    setBusy(true);
    onMessage('');
    try {
      if (kind === 'approve') await approveTicketing(row.eventId, row.version);
      else await rejectTicketing(row.eventId, reason.trim());
      onMessage(kind === 'approve' ? '행사를 승인했어요.' : '행사를 반려했어요.');
      setAction(undefined);
      setReload(value => value + 1);
    } catch (error) {
      onMessage(errorMessage(error));
      if (error instanceof ApiError && error.status === 409) {
        setAction(undefined);
        setReload(value => value + 1);
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-label="티켓팅 심사" className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div role="group" aria-label="심사 상태" className="flex gap-1.5">
          {statuses.map(filter => (
            <button key={filter.id} type="button" aria-pressed={status === filter.id} disabled={busy}
              className={`${button} ${status === filter.id ? 'bg-stone-100 text-stone-950' : 'bg-white text-stone-600'}`}
              onClick={() => { setAction(undefined); onMessage(''); setPage(1); setStatus(filter.id); }}>
              {filter.label}
            </button>
          ))}
        </div>
        <button type="button" className={`${button} inline-flex items-center gap-1.5 bg-white`} disabled={busy}
          onClick={() => setReload(value => value + 1)}>
          <RefreshCw size={13} /> 새로고침
        </button>
      </div>

      {loadError ? <p role="alert" className="rounded-lg border border-rose-200 p-3 text-sm text-rose-800">{loadError}</p>
        : !data ? <p role="status" className="p-3 text-sm text-stone-600">불러오는 중…</p>
        : data.content.length === 0 ? <p className="rounded-lg border border-stone-200 bg-white p-4 text-sm text-stone-600">해당 상태의 티켓팅이 없어요.</p>
        : <div className="divide-y divide-stone-200 rounded-lg border border-stone-200 bg-white">
            {data.content.map(row => (
              <details key={row.eventId} className="group">
                <summary className="flex cursor-pointer list-none items-center gap-3 px-3 py-2.5 marker:hidden">
                  <div className="min-w-0 flex-1">
                    <p className="break-words text-sm font-semibold">{row.title}</p>
                    <p className="mt-0.5 break-words text-xs text-stone-600">
                      {categories[row.category] ?? row.category} · {row.venue ?? '장소 미정'} · {row.seatCount}석{row.roundCount > 1 ? ` · ${row.roundCount}회차` : ''}
                    </p>
                  </div>
                  <span className="hidden shrink-0 text-xs text-stone-600 sm:inline">{row.startDate}</span>
                  <ChevronDown size={15} className="shrink-0 text-stone-500 group-open:rotate-180" />
                </summary>
                <div className="space-y-3 border-t border-stone-100 px-3 py-3 text-sm">
                  <div className="flex flex-wrap gap-3">
                    {row.posterUrl && <img src={row.posterUrl} alt="행사 포스터" loading="lazy"
                      referrerPolicy="no-referrer" className="max-h-28 w-20 rounded border border-stone-200 object-contain" />}
                    <dl className="grid min-w-0 flex-1 grid-cols-[auto_1fr] gap-x-3 gap-y-1.5 break-words text-xs">
                      <dt className="text-stone-500">주최사</dt><dd>{row.organizer ?? '—'}</dd>
                      <dt className="text-stone-500">주소</dt><dd>{row.address ?? '—'}</dd>
                      <dt className="text-stone-500">행사 기간</dt><dd>{row.startDate} ~ {row.endDate}</dd>
                      <dt className="text-stone-500">판매 기간</dt><dd>{time(row.bookingOpensAt)} ~ {time(row.bookingClosesAt)}</dd>
                      <dt className="text-stone-500">가격 / 한도</dt>
                      <dd>{row.minPrice == null ? '—' : row.maxPrice != null && row.maxPrice !== row.minPrice
                        ? `${money(row.minPrice)} ~ ${money(row.maxPrice)}` : money(row.minPrice)} · 1인 {row.maxPerMember}매</dd>
                      {row.approvedAt && <><dt className="text-stone-500">승인 시각</dt><dd>{time(row.approvedAt)}</dd></>}
                      {row.rejectReason && <><dt className="text-stone-500">반려 사유</dt><dd className="whitespace-pre-wrap">{row.rejectReason}</dd></>}
                    </dl>
                  </div>
                  {row.description && <p className="max-h-40 overflow-y-auto whitespace-pre-wrap break-words text-xs leading-5 text-stone-700">{row.description}</p>}
                  {row.status === 'PENDING' && (action?.id === row.eventId ? (
                    <form className="space-y-2" onSubmit={event => { event.preventDefault(); void submit(row, action.kind); }}>
                      {action.kind === 'approve' ? <p className="text-xs text-stone-600">이 행사를 승인할까요?</p>
                        : <label className="block text-xs font-semibold">반려 사유
                            <textarea value={reason} onChange={event => setReason(event.target.value)} required maxLength={500} rows={2}
                              className="mt-1 block w-full rounded border border-stone-300 p-2 font-normal" />
                          </label>}
                      <div className="flex gap-1.5">
                        <button type="submit" className={`${button} border-stone-900 bg-stone-900 text-white hover:bg-stone-700`}
                          disabled={busy || (action.kind === 'reject' && !reason.trim())}>{action.kind === 'approve' ? '승인 확정' : '반려 확정'}</button>
                        <button type="button" className={button} onClick={() => setAction(undefined)} disabled={busy}>취소</button>
                      </div>
                    </form>
                  ) : (
                    <div className="flex gap-1.5">
                      <button type="button" className={button} disabled={busy}
                        onClick={() => setAction({ id: row.eventId, kind: 'approve' })}>승인</button>
                      <button type="button" className={button} disabled={busy}
                        onClick={() => { setReason(''); setAction({ id: row.eventId, kind: 'reject' }); }}>반려</button>
                    </div>
                  ))}
                </div>
              </details>
            ))}
          </div>}

      {data && <div className="flex items-center justify-between gap-2 text-xs text-stone-600">
        <span>총 {data.totalCount.toLocaleString()}건</span>
        {data.totalPages > 1 && <div className="flex items-center gap-2">
          <button type="button" className={button} disabled={!data.hasPrev || busy} onClick={() => { setAction(undefined); setPage(page - 1); }}>이전</button>
          <span>{page} / {data.totalPages}</span>
          <button type="button" className={button} disabled={!data.hasNext || busy} onClick={() => { setAction(undefined); setPage(page + 1); }}>다음</button>
        </div>}
      </div>}
    </section>
  );
}
