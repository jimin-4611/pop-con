import { useEffect, useState } from 'react';
import { ChevronLeft, ChevronRight, EyeOff, RefreshCw } from 'lucide-react';
import type { Page } from '../api/admin';
import { ApiError } from '../api/http';
import { AdminReport, REPORT_REASONS, dismissReport, fetchAdminReports, hideReportedTarget } from '../api/reviews';

/**
 * [C] 관리자 신고 관리: 행사·리뷰 신고 목록과 처리.
 * "숨기기" = 대상(리뷰·행사)을 숨기고 같은 대상 신고를 모두 처리, "문제 없음" = 이 신고만 닫기.
 */

const statuses: { id: AdminReport['status']; label: string }[] = [
  { id: 'PENDING', label: '처리 대기' },
  { id: 'ACCEPTED', label: '숨김 처리' },
  { id: 'REJECTED', label: '문제 없음' },
];

const reasonLabel = (code: string) => REPORT_REASONS.find((r) => r.id === code)?.label ?? code;
const button = 'cursor-pointer rounded-md border border-stone-300 px-2.5 py-1.5 text-xs font-semibold hover:bg-stone-100 disabled:cursor-default disabled:opacity-40';
const time = (value: string | null) => (value ? value.replace('T', ' ').slice(0, 16) : '-');

export function AdminReportPanel({ onMessage }: { onMessage: (message: string) => void }) {
  const [status, setStatus] = useState<AdminReport['status']>('PENDING');
  const [page, setPage] = useState(1);
  const [reload, setReload] = useState(0);
  const [data, setData] = useState<Page<AdminReport>>();
  const [loadError, setLoadError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    setData(undefined);
    setLoadError('');
    fetchAdminReports(status, page, controller.signal)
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

  async function act(row: AdminReport, kind: 'hide' | 'dismiss') {
    if (busy) return;
    if (kind === 'hide' && !window.confirm(row.targetType === 'EVENT'
      ? '이 행사를 숨길까요? 행사 목록과 검색에서 사라져요.' : '이 리뷰를 숨길까요?')) return;
    setBusy(true);
    onMessage('');
    try {
      if (kind === 'hide') {
        const result = await hideReportedTarget(row.reportId);
        onMessage(`${row.targetType === 'EVENT' ? '행사' : '리뷰'}를 숨겼어요. 신고 ${result.closedReports}건을 처리했어요.`);
      } else {
        await dismissReport(row.reportId);
        onMessage('문제 없음으로 처리했어요.');
      }
      setReload((n) => n + 1);
    } catch (error) {
      onMessage(error instanceof Error ? error.message : '처리하지 못했어요.');
      if (error instanceof ApiError && error.status === 409) setReload((n) => n + 1);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-label="신고 관리" className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div role="group" aria-label="처리 상태" className="flex gap-1.5">
          {statuses.map((filter) => (
            <button key={filter.id} type="button" aria-pressed={status === filter.id} disabled={busy}
              className={`${button} ${status === filter.id ? 'bg-stone-100 text-stone-950' : 'bg-white text-stone-600'}`}
              onClick={() => { setPage(1); setStatus(filter.id); }}>
              {filter.label}
            </button>
          ))}
        </div>
        <button type="button" className={`${button} inline-flex items-center gap-1.5 bg-white`} disabled={busy}
          onClick={() => setReload((n) => n + 1)}>
          <RefreshCw className="w-3.5 h-3.5" /> 새로고침
        </button>
      </div>

      {loadError && <p role="alert" className="text-sm font-bold text-rose-700">{loadError}</p>}
      {!data && !loadError && <p className="text-sm text-stone-400 py-6 text-center">불러오는 중…</p>}
      {data && data.content.length === 0 && <p className="text-sm text-stone-400 py-6 text-center">신고가 없어요.</p>}

      <ul className="divide-y divide-stone-200">
        {data?.content.map((row) => (
          <li key={row.reportId} className="py-3 space-y-1.5">
            <div className="flex flex-wrap items-center gap-1.5 text-[11px]">
              <span className={`px-2 py-0.5 rounded-full border font-black ${row.targetType === 'EVENT' ? 'bg-sky-50 text-sky-900 border-sky-300' : 'bg-purple-50 text-purple-900 border-purple-300'}`}>
                {row.targetType === 'EVENT' ? '행사' : '리뷰'}
              </span>
              <span className="px-2 py-0.5 rounded-full bg-rose-50 text-rose-900 border border-rose-200 font-bold">{reasonLabel(row.reasonCode)}</span>
              {row.pendingCount > 1 && <span className="font-bold text-rose-700">같은 대상 신고 {row.pendingCount}건</span>}
              {row.targetStatus && row.targetStatus !== 'VISIBLE' && row.targetStatus !== 'APPROVED' && (
                <span className="text-stone-500">현재 상태: {row.targetStatus}</span>
              )}
            </div>
            <div className="text-sm text-stone-900 break-words">
              {row.targetType === 'REVIEW' && row.eventTitle && (
                <span className="block text-[11px] text-stone-500">행사: {row.eventTitle}</span>
              )}
              <span className="font-bold whitespace-pre-line line-clamp-3">{row.targetText ?? '(삭제된 대상)'}</span>
              {row.targetAuthorNickname && <span className="block text-[11px] text-stone-500">작성: {row.targetAuthorNickname}</span>}
            </div>
            {row.detail && <p className="text-xs text-stone-600 break-words">신고 내용: {row.detail}</p>}
            <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-stone-500">
              <span className="font-mono">신고 {row.reporterNickname} · {time(row.createdAt)}{row.handledAt && ` · 처리 ${row.handledByNickname ?? '-'} ${time(row.handledAt)}`}</span>
              <div className="flex items-center gap-1.5">
                {row.targetEventId && (
                  <a href={`${import.meta.env.BASE_URL}index.html?event=${row.targetEventId}`} target="_blank" rel="noopener noreferrer" className={`${button} bg-white`}>
                    행사 보기
                  </a>
                )}
                {row.status === 'PENDING' && (
                  <>
                    <button type="button" className={`${button} bg-white`} disabled={busy} onClick={() => void act(row, 'dismiss')}>
                      문제 없음
                    </button>
                    <button type="button" disabled={busy} onClick={() => void act(row, 'hide')}
                      className="cursor-pointer inline-flex items-center gap-1 rounded-md bg-rose-700 px-2.5 py-1.5 text-xs font-black text-white hover:bg-rose-800 disabled:opacity-40">
                      <EyeOff className="w-3.5 h-3.5" /> 숨기기
                    </button>
                  </>
                )}
              </div>
            </div>
          </li>
        ))}
      </ul>

      {data && data.totalPages > 1 && (
        <div className="flex items-center justify-between pt-3 border-t-2 border-stone-200 text-xs font-bold text-stone-600">
          <span>총 {data.totalCount.toLocaleString()}건</span>
          <div className="flex items-center gap-2">
            <button type="button" disabled={!data.hasPrev} onClick={() => setPage(data.page - 1)} aria-label="이전 페이지"
              className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 hover:bg-stone-100 cursor-pointer disabled:cursor-default">
              <ChevronLeft className="w-3.5 h-3.5" />
            </button>
            <span className="font-mono">{data.page} / {data.totalPages}</span>
            <button type="button" disabled={!data.hasNext} onClick={() => setPage(data.page + 1)} aria-label="다음 페이지"
              className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 hover:bg-stone-100 cursor-pointer disabled:cursor-default">
              <ChevronRight className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>
      )}
    </section>
  );
}
