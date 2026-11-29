import { useEffect, useState } from 'react';
import { RefreshCw } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  AdminStayRow, Page, STAY_STATUS_LABEL, STAY_TYPE_LABEL, StayStatus, adminStayAction, dateTime, errorText,
  fetchAdminStays,
} from '../api/sellerStay';

/** [B-01] 관리자 숙소 심사: 승인·반려, 공개 중인 숙소 숨김 */

const statuses: StayStatus[] = ['PENDING', 'APPROVED', 'REJECTED', 'HIDDEN'];
const button = 'cursor-pointer rounded-md border border-stone-300 px-2.5 py-1.5 text-xs font-semibold hover:bg-stone-100 disabled:cursor-default disabled:opacity-40';

export function AdminStayReviewPanel({ onMessage }: { onMessage: (message: string) => void }) {
  const [status, setStatus] = useState<StayStatus>('PENDING');
  const [page, setPage] = useState(1);
  const [reload, setReload] = useState(0);
  const [data, setData] = useState<Page<AdminStayRow>>();
  const [loadError, setLoadError] = useState('');
  const [action, setAction] = useState<{ id: number; kind: 'reject' | 'hide' }>();
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    setData(undefined);
    setLoadError('');
    fetchAdminStays(status, page, controller.signal).then(result => {
      if (controller.signal.aborted) return;
      if (result.totalPages < page) setPage(result.totalPages);
      else setData(result);
    }).catch(error => { if (!controller.signal.aborted) setLoadError(errorText(error)); });
    return () => controller.abort();
  }, [status, page, reload]);

  async function submit(row: AdminStayRow, kind: 'approve' | 'reject' | 'hide') {
    if (busy) return;
    setBusy(true);
    onMessage('');
    try {
      await adminStayAction(row.stayId, kind, kind === 'approve' ? undefined : reason.trim());
      onMessage(kind === 'approve' ? '숙소를 승인했어요.' : kind === 'reject' ? '숙소를 반려했어요.' : '숙소를 숨겼어요.');
      setAction(undefined);
      setReason('');
      setReload(value => value + 1);
    } catch (error) {
      onMessage(errorText(error));
      if (error instanceof ApiError && error.status === 409) {
        setAction(undefined);
        setReload(value => value + 1);
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-label="숙소 심사" className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div role="group" aria-label="숙소 상태" className="flex flex-wrap gap-1.5">
          {statuses.map(value => (
            <button key={value} type="button" aria-pressed={status === value} disabled={busy}
              className={`${button} ${status === value ? 'bg-stone-100 text-stone-950' : 'bg-white text-stone-600'}`}
              onClick={() => { setAction(undefined); onMessage(''); setPage(1); setStatus(value); }}>
              {STAY_STATUS_LABEL[value]}
            </button>
          ))}
        </div>
        <button type="button" className={`${button} inline-flex items-center gap-1.5 bg-white`} disabled={busy}
          onClick={() => setReload(value => value + 1)}>
          <RefreshCw className="w-3.5 h-3.5" />새로고침
        </button>
      </div>

      {loadError && <p role="alert" className="text-sm font-bold text-rose-700">{loadError}</p>}
      {!data && !loadError && <p role="status" className="text-sm text-stone-400">불러오는 중…</p>}
      {data && data.content.length === 0 && <p className="text-sm text-stone-500 py-4 text-center">해당하는 숙소가 없어요.</p>}

      <ul className="divide-y divide-stone-200">
        {data?.content.map(row => (
          <li key={row.stayId} className="py-3 space-y-2">
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div className="min-w-0 text-sm">
                <div className="font-black text-stone-900 break-words">{row.name}
                  <span className="ml-1.5 text-[11px] font-bold text-stone-500">{STAY_TYPE_LABEL[row.stayType]} · 객실 {row.roomTypeCount}종</span>
                </div>
                <div className="text-xs text-stone-600 break-words">{row.address}</div>
                <div className="text-[11px] text-stone-400">관계자 {row.ownerNickname} · 수정 {dateTime(row.updatedAt)}</div>
                {row.rejectReason && <div className="text-xs font-bold text-rose-700 break-words">사유: {row.rejectReason}</div>}
              </div>
              <div className="flex flex-wrap gap-1.5">
                {row.status === 'PENDING' && (
                  <>
                    <button type="button" className={`${button} bg-emerald-50`} disabled={busy} onClick={() => void submit(row, 'approve')}>승인</button>
                    <button type="button" className={button} disabled={busy} onClick={() => { setReason(''); setAction({ id: row.stayId, kind: 'reject' }); }}>반려</button>
                  </>
                )}
                {row.status === 'APPROVED' && (
                  <button type="button" className={button} disabled={busy} onClick={() => { setReason(''); setAction({ id: row.stayId, kind: 'hide' }); }}>숨기기</button>
                )}
              </div>
            </div>
            {action?.id === row.stayId && (
              <div className="flex flex-col sm:flex-row gap-2">
                <input value={reason} onChange={e => setReason(e.target.value)} maxLength={500}
                  placeholder={action.kind === 'reject' ? '반려 사유 (관계자에게 보여요)' : '숨김 사유 (관계자에게 보여요)'}
                  className="flex-1 rounded-md border border-stone-300 px-2.5 py-1.5 text-sm" />
                <div className="flex gap-1.5">
                  <button type="button" className={button} onClick={() => setAction(undefined)}>닫기</button>
                  <button type="button" className={`${button} bg-rose-50`} disabled={busy || !reason.trim()}
                    onClick={() => void submit(row, action.kind)}>{action.kind === 'reject' ? '반려하기' : '숨기기'}</button>
                </div>
              </div>
            )}
          </li>
        ))}
      </ul>

      {data && data.totalPages > 1 && (
        <div className="flex items-center justify-center gap-2 text-xs">
          <button type="button" className={button} disabled={page <= 1 || busy} onClick={() => setPage(page - 1)}>이전</button>
          <span>{page} / {data.totalPages}</span>
          <button type="button" className={button} disabled={page >= data.totalPages || busy} onClick={() => setPage(page + 1)}>다음</button>
        </div>
      )}
    </section>
  );
}
