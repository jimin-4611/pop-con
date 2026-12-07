import { useEffect, useState } from 'react';
import { CalendarDays, ChevronLeft, ChevronRight, ExternalLink, Eye, Pencil, Plus, RefreshCw } from 'lucide-react';
import type { Page } from '../api/admin';
import { EventStatus, PartnerEvent, fetchPartnerEvents } from '../api/entryTickets';

/**
 * [P] 관계자 센터 "내 행사": 내가 등록한 행사와 심사 상태 (/api/partner/events).
 * 승인된 행사는 상세 화면으로, 반려된 행사는 사유를 보여 주고 다시 등록하게 한다.
 * [P-03] 지정석 티켓팅은 수정 화면을 연다 (판매 흔적이 있으면 수정 화면이 막힌 이유를 보여 준다).
 * TODO(확인 필요): 일반예매(ENTRY) 행사 수정 화면은 아직 없다.
 */

/** [P-03] 서버 TicketingRegistrationService.EDITABLE_STATUSES와 같은 목록 */
const EDITABLE: ReadonlySet<EventStatus> = new Set<EventStatus>(['PENDING', 'REJECTED', 'APPROVED']);

const STATUS: Record<EventStatus, { label: string; style: string }> = {
  DRAFT: { label: '임시 저장', style: 'bg-stone-100 text-stone-700 border-stone-300' },
  PENDING: { label: '심사 대기', style: 'bg-amber-100 text-amber-900 border-amber-400' },
  APPROVED: { label: '공개 중', style: 'bg-emerald-100 text-emerald-900 border-emerald-400' },
  ENDED: { label: '종료', style: 'bg-stone-100 text-stone-600 border-stone-300' },
  REJECTED: { label: '반려', style: 'bg-rose-100 text-rose-900 border-rose-300' },
  HIDDEN: { label: '숨김', style: 'bg-stone-200 text-stone-700 border-stone-400' },
  SUSPENDED: { label: '판매 중지', style: 'bg-rose-100 text-rose-900 border-rose-300' },
};

const SALE_TYPE: Record<string, string> = { SEAT: '티켓팅 (지정석)', ENTRY: '일반예매 (입장권)', INFO: '정보 안내' };
const CATEGORY: Record<string, string> = {
  PERFORMANCE: '공연', MOVIE: '영화', EXHIBITION: '전시', POPUP: '팝업스토어', COLLAB_CAFE: '콜라보카페', FESTIVAL: '축제',
};

export function PartnerEventsPanel({ onOpenRegistration, onOpenEvent, onEditTicketing }: {
  onOpenRegistration: () => void;
  onEditTicketing?: (ticketingId: number) => void;
  /** 공개 중인 행사 상세 열기. 화면 목록에 없으면 false */
  onOpenEvent?: (eventId: number) => boolean;
}) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<PartnerEvent> | null>(null);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const [notice, setNotice] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    setError('');
    fetchPartnerEvents(page, controller.signal)
      .then((result) => {
        if (result.totalPages < page) setPage(result.totalPages);
        else setData(result);
      })
      .catch((e: unknown) => {
        if (!controller.signal.aborted) setError(e instanceof Error ? e.message : '내 행사를 불러오지 못했어요.');
      });
    return () => controller.abort();
  }, [page, reload]);

  return (
    <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2 pb-2 border-b-2 border-stone-900">
        <h2 className="text-sm font-black text-stone-900 flex items-center gap-1.5">
          <CalendarDays className="w-4 h-4" />
          내 행사
          {data && <span className="font-mono font-normal text-stone-500 text-xs">{data.totalCount}건</span>}
        </h2>
        <div className="flex items-center gap-1.5">
          <button type="button" onClick={() => setReload((n) => n + 1)} aria-label="내 행사 새로고침"
            className="p-1.5 rounded-lg border border-stone-300 hover:bg-stone-100 cursor-pointer">
            <RefreshCw className="w-3.5 h-3.5" />
          </button>
          <button type="button" onClick={onOpenRegistration}
            className="flex items-center gap-1 px-3 py-1.5 rounded-lg bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-xs font-black cursor-pointer">
            <Plus className="w-3.5 h-3.5" /> 새 행사 등록
          </button>
        </div>
      </div>

      {error && <p role="alert" className="text-sm font-bold text-rose-700">{error}</p>}
      {notice && <p role="status" className="text-xs font-bold text-stone-600">{notice}</p>}
      {data === null && !error && <p className="text-sm text-stone-400 py-4 text-center">불러오는 중…</p>}
      {data && data.content.length === 0 && (
        <p className="text-sm text-stone-500 py-6 text-center">아직 등록한 행사가 없어요. 첫 행사를 등록해 보세요.</p>
      )}

      <ul className="divide-y divide-stone-200">
        {data?.content.map((ev) => {
          const status = STATUS[ev.status] ?? { label: ev.status, style: 'bg-stone-100 text-stone-700 border-stone-300' };
          const editId = ev.saleType === 'SEAT' && ev.ticketingId !== null && EDITABLE.has(ev.status) ? ev.ticketingId : null;
          return (
            <li key={ev.eventId} className="py-3 flex gap-3">
              <div className="w-14 h-14 sm:w-16 sm:h-16 rounded-xl overflow-hidden bg-stone-100 border border-stone-200 flex-shrink-0">
                {ev.posterUrl ? <img src={ev.posterUrl} alt="" loading="lazy" className="w-full h-full object-cover" /> : null}
              </div>
              <div className="min-w-0 flex-1 space-y-1">
                <div className="flex flex-wrap items-center gap-1.5">
                  <span className={`px-2 py-0.5 rounded-full border text-[11px] font-black ${status.style}`}>{status.label}</span>
                  <span className="text-[11px] text-stone-500">{SALE_TYPE[ev.saleType] ?? ev.saleType} · {CATEGORY[ev.category] ?? ev.category}</span>
                </div>
                <div className="text-sm font-black text-stone-900 break-words">{ev.title}</div>
                <div className="text-[11px] text-stone-500 font-mono">
                  {ev.startDate.replaceAll('-', '.')} ~ {ev.endDate.replaceAll('-', '.')}
                  {(ev.saleType === 'ENTRY' || ev.saleType === 'SEAT') && ev.totalQty !== null && (
                    <span className="font-sans"> · 회차 {ev.scheduleCount}개 · 판매 {ev.soldQty ?? 0}/{ev.totalQty}{ev.saleType === 'SEAT' ? '석' : '매'}</span>
                  )}
                </div>
                {ev.status === 'REJECTED' && ev.rejectReason && (
                  <p className="text-xs text-rose-800 break-words">반려 사유: {ev.rejectReason}</p>
                )}
                <div className="flex flex-wrap gap-1.5 pt-0.5">
                  {ev.status === 'APPROVED' && onOpenEvent && (
                    <button type="button"
                      onClick={() => { if (!onOpenEvent(ev.eventId)) setNotice('공개 목록에서 행사를 찾지 못했어요. 잠시 후 다시 시도해 주세요.'); }}
                      className="flex items-center gap-1 px-2.5 py-1 rounded-md border border-stone-300 text-[11px] font-bold hover:bg-stone-100 cursor-pointer">
                      <ExternalLink className="w-3 h-3" /> 상세 보기
                    </button>
                  )}
                  {editId !== null && onEditTicketing && (ev.editable === false ? (
                    // [P-03] 판매 흔적이 있어 고칠 수 없으면 같은 화면을 읽기 전용으로 연다
                    <button type="button" onClick={() => onEditTicketing(editId)} aria-label={`${ev.title} 보기`}
                      className="flex items-center gap-1 px-2.5 py-1 rounded-md border border-stone-300 text-[11px] font-bold hover:bg-stone-100 cursor-pointer">
                      <Eye className="w-3 h-3" /> 보기
                    </button>
                  ) : (
                    <button type="button" onClick={() => onEditTicketing(editId)} aria-label={`${ev.title} 수정`}
                      className="flex items-center gap-1 px-2.5 py-1 rounded-md border-2 border-stone-900 bg-amber-300 hover:bg-amber-200 text-[11px] font-black cursor-pointer">
                      <Pencil className="w-3 h-3" /> 수정
                    </button>
                  ))}
                  {ev.status === 'REJECTED' && editId === null && (
                    <button type="button" onClick={onOpenRegistration}
                      className="px-2.5 py-1 rounded-md border border-stone-300 text-[11px] font-bold hover:bg-stone-100 cursor-pointer">
                      다시 등록하기
                    </button>
                  )}
                </div>
              </div>
            </li>
          );
        })}
      </ul>

      {data && data.totalPages > 1 && (
        <div className="flex items-center justify-end gap-2 text-xs font-bold text-stone-600">
          <button type="button" disabled={!data.hasPrev} onClick={() => setPage(data.page - 1)} aria-label="이전 페이지"
            className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 cursor-pointer">
            <ChevronLeft className="w-3.5 h-3.5" />
          </button>
          <span className="font-mono">{data.page} / {data.totalPages}</span>
          <button type="button" disabled={!data.hasNext} onClick={() => setPage(data.page + 1)} aria-label="다음 페이지"
            className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 cursor-pointer">
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>
      )}
    </div>
  );
}
