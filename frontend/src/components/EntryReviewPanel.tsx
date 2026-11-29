import { useEffect, useState } from 'react';
import { RefreshCw } from 'lucide-react';
import type { Page } from '../api/admin';
import { ApiError } from '../api/http';
import { EntryReview, approveEntryEvent, fetchEntryReviews, rejectEntryEvent } from '../api/entryTickets';

/**
 * [P] 관리자 일반예매(입장권) 행사 심사. 지정석 티켓팅 심사(TicketingReviewPanel) 아래에 붙는다.
 */

const statuses: { id: EntryReview['status']; label: string }[] = [
  { id: 'PENDING', label: '대기' },
  { id: 'APPROVED', label: '승인' },
  { id: 'REJECTED', label: '반려' },
];

const categories: Record<string, string> = {
  PERFORMANCE: '공연', MOVIE: '영화', EXHIBITION: '전시', POPUP: '팝업스토어', COLLAB_CAFE: '콜라보카페', FESTIVAL: '축제',
};

const button = 'cursor-pointer rounded-md border border-stone-300 px-2.5 py-1.5 text-xs font-semibold hover:bg-stone-100 disabled:cursor-default disabled:opacity-40';
const time = (value: string | null) => (value ? value.replace('T', ' ').slice(0, 16) : '-');

export function EntryReviewPanel({ onMessage }: { onMessage: (message: string) => void }) {
  const [status, setStatus] = useState<EntryReview['status']>('PENDING');
  const [page, setPage] = useState(1);
  const [reload, setReload] = useState(0);
  const [data, setData] = useState<Page<EntryReview>>();
  const [loadError, setLoadError] = useState('');
  const [rejecting, setRejecting] = useState<number | null>(null);
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    setData(undefined);
    setLoadError('');
    fetchEntryReviews(status, page, controller.signal)
      .then((result) => {
        if (controller.signal.aborted) return;
        if (result.totalPages < page) setPage(result.totalPages);
        else setData(result);
      })
      .catch((error) => {
        if (!controller.signal.aborted) setLoadError(error instanceof Error ? error.message : '불러오지 못했어요.');
      });
    return () => controller.abort();
  }, [status, page, reload]);

  async function submit(row: EntryReview, kind: 'approve' | 'reject') {
    if (busy) return;
    setBusy(true);
    onMessage('');
    try {
      if (kind === 'approve') await approveEntryEvent(row.eventId);
      else await rejectEntryEvent(row.eventId, reason.trim());
      onMessage(kind === 'approve' ? '일반예매 행사를 승인했어요.' : '일반예매 행사를 반려했어요.');
      setRejecting(null);
      setReason('');
      setReload((n) => n + 1);
    } catch (error) {
      onMessage(error instanceof Error ? error.message : '처리하지 못했어요.');
      if (error instanceof ApiError && error.status === 409) setReload((n) => n + 1);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-label="일반예매 심사" className="space-y-3 pt-4 mt-4 border-t-2 border-stone-200">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-sm font-black text-stone-900">일반예매(입장권) 심사</h3>
        <div className="flex gap-1.5">
          <div role="group" aria-label="심사 상태" className="flex gap-1.5">
            {statuses.map((filter) => (
              <button key={filter.id} type="button" aria-pressed={status === filter.id} disabled={busy}
                className={`${button} ${status === filter.id ? 'bg-stone-100 text-stone-950' : 'bg-white text-stone-600'}`}
                onClick={() => { setRejecting(null); setPage(1); setStatus(filter.id); }}>
                {filter.label}
              </button>
            ))}
          </div>
          <button type="button" aria-label="일반예매 심사 새로고침" className={`${button} bg-white`} disabled={busy}
            onClick={() => setReload((n) => n + 1)}>
            <RefreshCw className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>

      {loadError && <p role="alert" className="text-sm font-bold text-rose-700">{loadError}</p>}
      {!data && !loadError && <p className="text-sm text-stone-400 py-4 text-center">불러오는 중…</p>}
      {data && data.content.length === 0 && <p className="text-sm text-stone-400 py-4 text-center">해당하는 일반예매 행사가 없어요.</p>}

      <ul className="divide-y divide-stone-200">
        {data?.content.map((row) => (
          <li key={row.eventId} className="py-3 space-y-1.5">
            <div className="text-[11px] text-stone-500">{categories[row.category] ?? row.category} · {row.organizer ?? '-'} · 등록 {time(row.createdAt)}</div>
            <div className="text-sm font-black text-stone-900 break-words">{row.title}</div>
            <div className="text-xs text-stone-600 break-words">
              {row.venue} · {row.address}<br />
              행사 {row.startDate} ~ {row.endDate} · 접수 {time(row.bookingOpensAt)} ~ {time(row.bookingClosesAt)}<br />
              회차 {row.scheduleCount}개 · 총 {row.totalQty ?? 0}매 · {row.minPrice ? `${row.minPrice.toLocaleString('ko-KR')}원` : '무료'} · 1인 {row.maxPerMember}매
            </div>
            {row.rejectReason && <p className="text-xs text-rose-800 break-words">반려 사유: {row.rejectReason}</p>}
            {row.status === 'PENDING' && (
              rejecting === row.eventId ? (
                <form className="flex flex-col sm:flex-row gap-1.5" onSubmit={(e) => { e.preventDefault(); void submit(row, 'reject'); }}>
                  <input required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="반려 사유"
                    className="min-w-0 flex-1 rounded-md border border-stone-300 px-2.5 py-1.5 text-xs" />
                  <div className="flex gap-1.5">
                    <button type="button" className={`${button} bg-white`} onClick={() => setRejecting(null)}>취소</button>
                    <button type="submit" disabled={busy || !reason.trim()} className={`${button} bg-rose-50 text-rose-900`}>반려</button>
                  </div>
                </form>
              ) : (
                <div className="flex gap-1.5">
                  <button type="button" className={`${button} bg-white`} disabled={busy} onClick={() => { setReason(''); setRejecting(row.eventId); }}>반려</button>
                  <button type="button" className={`${button} bg-emerald-50 text-emerald-900`} disabled={busy} onClick={() => void submit(row, 'approve')}>승인</button>
                </div>
              )
            )}
          </li>
        ))}
      </ul>

      {data && data.totalPages > 1 && (
        <div className="flex items-center justify-end gap-2 text-xs font-bold text-stone-600">
          <button type="button" className={button} disabled={!data.hasPrev} onClick={() => setPage(data.page - 1)}>이전</button>
          <span className="font-mono">{data.page} / {data.totalPages}</span>
          <button type="button" className={button} disabled={!data.hasNext} onClick={() => setPage(data.page + 1)}>다음</button>
        </div>
      )}
    </section>
  );
}
