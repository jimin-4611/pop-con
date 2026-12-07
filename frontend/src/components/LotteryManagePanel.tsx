import { useCallback, useEffect, useState } from 'react';
import { Gift, Loader2, RefreshCw } from 'lucide-react';
import {
  cancelLottery, fetchManagedTicketings, saveLottery, type LotteryPhase, type LotteryScope, type ManagedTicketing,
} from '../api/lottery';
import type { Page } from '../api/myTicketing';
import { showTimeLabel } from '../api/myTicketing';
import { featureOffMessage, isEndpointMissing } from '../api/http';
import { Pagination } from './Pagination';

/**
 * [L-01] 관계자(자기 행사)·관리자(모든 행사)의 추첨 판매 설정.
 * 응모 시작 &lt; 응모 마감 ≤ 추첨, 당첨 결제 기한(추첨 + 24시간)은 공연 시작 전. 판매·선점된 좌석이 있으면 바꿀 수 없다 (서버가 검사).
 */

const PHASE_LABEL: Record<LotteryPhase, string> = {
  READY: '응모 예정', OPEN: '응모 중', CLOSED: '추첨 대기', DRAWN: '추첨 완료', COMPLETED: '종료', CANCELLED: '취소됨',
};

const errorText = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';

/** 서버 LocalDateTime("2026-12-01T10:00:00") ↔ datetime-local 입력값("2026-12-01T10:00") */
const toInput = (value: string | null) => value ? value.slice(0, 16) : '';
const toServer = (value: string) => value.length === 16 ? `${value}:00` : value;

/** 서버 LocalDateTime(한국 시간)을 다른 관계자 화면처럼 24시간제로 ("12월 10일 (목) 10:00") */
const dateTime24 = new Intl.DateTimeFormat('ko-KR', {
  month: 'long', day: 'numeric', weekday: 'short', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
});
const formatServerTime = (value: string | null) => value ? dateTime24.format(new Date(value)) : '-';

export function LotteryManagePanel({ scope }: { scope: LotteryScope }) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<ManagedTicketing>>();
  const [error, setError] = useState('');
  const [editing, setEditing] = useState<number>();

  const load = useCallback(async (signal?: AbortSignal) => {
    try {
      setData(await fetchManagedTicketings(scope, page, signal));
      setError('');
    } catch (cause) {
      if (!signal?.aborted) setError(isEndpointMissing(cause) ? featureOffMessage('추첨 판매') : errorText(cause));
    }
  }, [scope, page]);

  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal);
    return () => controller.abort();
  }, [load]);

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border-2 border-stone-900 bg-white p-4">
        <div className="min-w-0">
          <h2 className="flex items-center gap-1.5 text-sm font-black text-stone-900"><Gift className="h-4 w-4" /> 추첨 판매 설정</h2>
          <p className="text-xs text-stone-500">
            {scope === 'partner' ? '내 지정석 행사를' : '지정석 행사를'} 선착순 대신 추첨으로 팔 수 있어요. 추첨 행사는 대기실·그룹 예매를 쓰지 않아요.
          </p>
        </div>
        <button type="button" onClick={() => load()}
          className="flex cursor-pointer items-center gap-1.5 rounded-xl border-2 border-stone-900 px-3 py-2 text-xs font-bold hover:bg-stone-50">
          <RefreshCw className="h-3.5 w-3.5" /> 새로고침
        </button>
      </div>

      {error && <p role="alert" className="rounded-2xl border-2 border-rose-300 bg-rose-50 px-4 py-3 text-sm font-bold text-rose-800">{error}</p>}
      {!data && !error && <p role="status" className="px-1 text-sm text-stone-400">불러오는 중…</p>}
      {data && data.content.length === 0 && (
        <p className="rounded-2xl border-2 border-stone-900 bg-white p-6 text-center text-sm text-stone-500">설정할 수 있는 지정석 행사가 없어요.</p>
      )}

      <ul className="space-y-3">
        {data?.content.map(row => (
          <li key={row.ticketingId} className="space-y-3 rounded-2xl border-2 border-stone-900 bg-white p-4">
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div className="min-w-0">
                <p className="break-words text-sm font-black text-stone-900">{row.title}</p>
                <p className="text-xs text-stone-500">
                  공연 {showTimeLabel(row.showStartsAt, row.roundNo)} · 판매 {formatServerTime(row.opensAt)} ~ {formatServerTime(row.closesAt)} · 1인 {row.maxPerMember}매
                </p>
              </div>
              <span className={`shrink-0 rounded-full border px-2.5 py-0.5 text-[11px] font-black ${row.phase && row.phase !== 'CANCELLED' ? 'border-purple-300 bg-purple-100 text-purple-900' : 'border-stone-300 bg-stone-100 text-stone-600'}`}>
                {row.phase ? PHASE_LABEL[row.phase] : '선착순 판매'}
              </span>
            </div>
            {row.lotteryId && row.phase !== 'CANCELLED' && (
              <p className="break-words text-xs text-stone-600">
                응모 {formatServerTime(row.entryOpensAt)} ~ {formatServerTime(row.entryClosesAt)} · 추첨 {formatServerTime(row.drawAt)} · 1인 {row.maxQty}매 · 응모 {row.entryCount}건
              </p>
            )}
            {editing === row.ticketingId ? (
              <LotteryFormRow scope={scope} row={row} onDone={() => { setEditing(undefined); load(); }} />
            ) : (
              <div className="flex flex-wrap gap-2">
                {row.editable && (
                  <button type="button" onClick={() => setEditing(row.ticketingId)}
                    className="cursor-pointer rounded-xl border-2 border-stone-900 bg-amber-400 px-3 py-1.5 text-xs font-black hover:bg-amber-300">
                    {row.lotteryId && row.phase !== 'CANCELLED' ? '추첨 일정 바꾸기' : '추첨 판매로 설정'}
                  </button>
                )}
                {row.lotteryId && row.phase && ['READY', 'OPEN', 'CLOSED'].includes(row.phase) && (
                  <CancelLotteryButton scope={scope} row={row} onDone={() => load()} />
                )}
              </div>
            )}
          </li>
        ))}
      </ul>
      {data && data.totalPages > 1 && (
        <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
      )}
    </div>
  );
}

function LotteryFormRow({ scope, row, onDone }: { scope: LotteryScope; row: ManagedTicketing; onDone: () => void }) {
  const [opensAt, setOpensAt] = useState(toInput(row.entryOpensAt));
  const [closesAt, setClosesAt] = useState(toInput(row.entryClosesAt));
  const [drawAt, setDrawAt] = useState(toInput(row.drawAt));
  const [maxQty, setMaxQty] = useState(row.maxQty ?? Math.min(2, row.maxPerMember));
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');

  async function submit() {
    setBusy(true);
    setMessage('');
    try {
      await saveLottery(scope, row.ticketingId, {
        entryOpensAt: toServer(opensAt), entryClosesAt: toServer(closesAt), drawAt: toServer(drawAt), maxQty,
      });
      onDone();
    } catch (cause) {
      setMessage(errorText(cause));
    } finally {
      setBusy(false);
    }
  }

  const field = 'w-full min-w-0 rounded-lg border border-stone-300 px-2 py-1.5 text-sm';
  return (
    <form className="space-y-3 rounded-xl border border-stone-200 bg-stone-50 p-3"
      onSubmit={e => { e.preventDefault(); submit(); }}>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <label className="space-y-1 text-xs font-semibold text-stone-600">
          <span>응모 시작</span>
          <input type="datetime-local" required value={opensAt} onChange={e => setOpensAt(e.target.value)} className={field} />
        </label>
        <label className="space-y-1 text-xs font-semibold text-stone-600">
          <span>응모 마감</span>
          <input type="datetime-local" required value={closesAt} onChange={e => setClosesAt(e.target.value)} className={field} />
        </label>
        <label className="space-y-1 text-xs font-semibold text-stone-600">
          <span>추첨 시각 (응모 마감 이후)</span>
          <input type="datetime-local" required value={drawAt} onChange={e => setDrawAt(e.target.value)} className={field} />
        </label>
        <label className="space-y-1 text-xs font-semibold text-stone-600">
          <span>1인 응모 매수</span>
          <select value={maxQty} onChange={e => setMaxQty(Number(e.target.value))} className={field}>
            {[1, 2].filter(n => n <= row.maxPerMember).map(n => <option key={n} value={n}>{n}매</option>)}
          </select>
        </label>
      </div>
      <p className="text-xs text-stone-500">시각은 한국 시간이에요. 당첨자는 추첨 뒤 24시간 안에 결제해야 하고, 그 기한이 공연 시작 전에 끝나야 해요.</p>
      {message && <p role="alert" className="text-sm font-bold text-rose-800">{message}</p>}
      <div className="flex flex-wrap gap-2">
        <button type="submit" disabled={busy}
          className="flex cursor-pointer items-center gap-1.5 rounded-xl bg-stone-900 px-4 py-2 text-xs font-black text-white hover:bg-stone-700 disabled:opacity-50">
          {busy && <Loader2 className="h-3.5 w-3.5 animate-spin" />} 저장
        </button>
        <button type="button" onClick={onDone} disabled={busy}
          className="cursor-pointer rounded-xl border border-stone-300 px-4 py-2 text-xs font-bold text-stone-700 hover:bg-white">
          닫기
        </button>
      </div>
    </form>
  );
}

function CancelLotteryButton({ scope, row, onDone }: { scope: LotteryScope; row: ManagedTicketing; onDone: () => void }) {
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  return (
    <>
      <button type="button" disabled={busy}
        onClick={async () => {
          if (!window.confirm(`추첨을 취소할까요?${row.entryCount > 0 ? ` 응모 ${row.entryCount}건도 함께 취소되고 응모자에게 알림이 가요.` : ''}`)) return;
          setBusy(true);
          setMessage('');
          try {
            await cancelLottery(scope, row.ticketingId);
            onDone();
          } catch (cause) {
            setMessage(errorText(cause));
          } finally {
            setBusy(false);
          }
        }}
        className="cursor-pointer rounded-xl border border-rose-300 px-3 py-1.5 text-xs font-bold text-rose-800 hover:bg-rose-50 disabled:opacity-50">
        추첨 취소
      </button>
      {message && <p role="alert" className="w-full text-xs font-bold text-rose-800">{message}</p>}
    </>
  );
}
