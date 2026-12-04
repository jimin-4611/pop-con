import { useEffect, useRef, useState } from 'react';
import { Clock3, LoaderCircle, Ticket, Users, X } from 'lucide-react';
import {
  fetchTicketingWaitingStatus, joinTicketingWaitingRoom, type TicketingWaitingStatus,
} from '../api/ticketingWaitingRoom';
import { ApiError } from '../api/http';
import { startPolling } from '../utils/poll';
import { backgroundPollEnv } from '../utils/backgroundTimer';

const WAITING_REQUEST_TIMEOUT_MS = 8_000;
const WAITING_RETRY_MS = 5_000;
const WAITING_MAX_RETRY_MS = 20_000;

const terminalMessage = {
  IDLE: '대기 정보가 만료됐어요. 다시 입장해 주세요.',
  NOT_OPEN: '아직 예매가 시작되지 않았어요.',
  CLOSED: '판매가 종료됐거나 예매할 수 없는 티켓팅이에요.',
};

function formatEstimate(seconds: number) {
  const minutes = Math.floor(seconds / 60);
  const remaining = seconds % 60;
  return minutes === 0 ? `약 ${remaining}초` : `약 ${minutes}분${remaining ? ` ${remaining}초` : ''}`;
}

interface Props {
  ticketingId: string;
  title: string;
  onClose: () => void;
  onAdmitted: () => void;
}

export function TicketingWaitingRoomDialog({ ticketingId, title, onClose, onAdmitted }: Props) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [status, setStatus] = useState<TicketingWaitingStatus>();
  const [error, setError] = useState('');
  const [reconnecting, setReconnecting] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [initialRank, setInitialRank] = useState<number>();

  useEffect(() => {
    const node = dialog.current;
    node?.showModal();
    return () => node?.close();
  }, []);

  useEffect(() => {
    let joined = false;
    let stopped = false;
    let retryDelayMs = WAITING_RETRY_MS;
    setError('');
    setReconnecting(false);
    setStatus(undefined);

    // 숨겨진 탭에서도 신호가 45초 안에 가도록 워커 타이머로 예약하고, 탭으로 돌아오면 바로 한 번 더 확인한다
    const stop = startPolling({
      env: backgroundPollEnv,
      pauseWhenHidden: false,
      timeoutMs: WAITING_REQUEST_TIMEOUT_MS,
      delayMs: WAITING_RETRY_MS,
      run: async signal => {
        try {
          const result = await (joined ? fetchTicketingWaitingStatus : joinTicketingWaitingRoom)(ticketingId, signal);
          joined = true;
          if (stopped) return null;
          retryDelayMs = WAITING_RETRY_MS;
          setReconnecting(false);
          if (result.state === 'ADMITTED') {
            onAdmitted();
            return null;
          }
          setStatus(result);
          if (result.state !== 'WAITING' || result.pollAfterSeconds === null) return null;
          if (result.rank !== null) {
            const rank = result.rank;
            setInitialRank(current => current === undefined ? rank : Math.max(current, rank));
          }
          const delayMs = result.pollAfterSeconds * 1000;
          if (delayMs <= 5_000) return delayMs;

          // 조회 시점이 겹치지 않도록 긴 간격만 ±10%(최대 2초) 범위에서 분산한다.
          const jitterMs = Math.min(delayMs * 0.1, 2_000);
          return Math.round(delayMs + (Math.random() * 2 - 1) * jitterMs);
        } catch (cause) {
          if (stopped) return null;
          if (signal.aborted || cause instanceof TypeError || (cause instanceof ApiError && cause.status >= 500)) {
            setReconnecting(true);
            const delayMs = Math.round(retryDelayMs * (0.9 + Math.random() * 0.2));
            retryDelayMs = Math.min(retryDelayMs * 2, WAITING_MAX_RETRY_MS);
            return delayMs;
          }
          setReconnecting(false);
          setError(cause instanceof Error ? cause.message : '대기 정보를 불러오지 못했어요.');
          return null;
        }
      },
    });
    return () => {
      stopped = true;
      stop();
    };
  }, [ticketingId, attempt, onAdmitted]);

  const rank = status?.state === 'WAITING' ? status.rank : null;
  const progress = rank === null ? 0 : Math.round(((initialRank ?? rank) - rank) / ((initialRank ?? rank) + 1) * 100);
  const message = status?.state === 'IDLE' || status?.state === 'NOT_OPEN' || status?.state === 'CLOSED'
    ? terminalMessage[status.state] : '';

  return (
    <dialog ref={dialog} aria-labelledby="ticketing-waiting-title"
      onCancel={event => { event.preventDefault(); onClose(); }}
      className="m-auto max-h-[calc(100dvh-2rem)] w-[min(30rem,calc(100%-1.5rem))] overflow-y-auto rounded-2xl border border-stone-200 bg-white p-0 text-stone-900 backdrop:bg-black/55">
      <div className="flex items-start justify-between gap-3 border-b border-amber-100 bg-amber-50 p-4 sm:p-5">
        <div className="flex min-w-0 items-center gap-3">
          <span className="grid size-10 shrink-0 place-items-center rounded-xl border border-amber-300 bg-amber-200 text-amber-950">
            <Ticket size={19} aria-hidden="true" />
          </span>
          <div className="min-w-0">
            <h2 id="ticketing-waiting-title" className="text-lg font-black tracking-tight">예매 대기실</h2>
            <p className="break-words text-sm text-stone-600">{title}</p>
          </div>
        </div>
        <button type="button" onClick={onClose} aria-label="대기실 닫기"
          className="shrink-0 cursor-pointer rounded-lg p-2 text-stone-600 hover:bg-amber-100"><X size={19} /></button>
      </div>
      <div className="space-y-4 p-4 sm:p-5">
        <div aria-live="polite">
          {reconnecting && <p className="mb-3 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">
            대기실 연결을 다시 확인하고 있어요. 이 창을 열어두면 자동으로 다시 시도해요.
          </p>}
          {error ? <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{error}</p>
            : message ? <p className="rounded-lg border border-stone-200 bg-stone-50 p-3 text-sm text-stone-700">{message}</p>
            : rank !== null ? <>
              <dl className="grid grid-cols-2 gap-2.5">
                <div className="min-w-0 rounded-xl bg-stone-900 p-3 text-white sm:p-4">
                  <dt className="flex items-center gap-1.5 text-xs font-semibold text-stone-300"><Users size={14} />내 앞 인원</dt>
                  <dd className="mt-2 break-words text-2xl font-black tracking-tight tabular-nums sm:text-3xl">{rank.toLocaleString('ko-KR')}명</dd>
                </div>
                <div className="min-w-0 rounded-xl border border-stone-200 bg-stone-50 p-3 sm:p-4">
                  <dt className="flex items-center gap-1.5 text-xs font-semibold text-stone-600"><Clock3 size={14} />예상 입장 시간</dt>
                  <dd className="mt-2 break-words text-2xl font-black tracking-tight tabular-nums sm:text-3xl">
                    {status?.estimatedWaitSeconds == null ? '계산 중' : formatEstimate(status.estimatedWaitSeconds)}
                  </dd>
                </div>
              </dl>
              <div className="mt-4 space-y-2">
                <div className="flex flex-wrap justify-between gap-1 text-xs font-medium text-stone-600">
                  <span>{rank === 0 ? '곧 입장해요' : `현재 ${(rank + 1).toLocaleString('ko-KR')}번째`}</span>
                  <span>약 {status?.pollAfterSeconds}초마다 자동 갱신</span>
                </div>
                <div role="progressbar" aria-label="대기 진행" aria-valuenow={progress}
                  className="h-2 overflow-hidden rounded-full bg-stone-100">
                  <div className="h-full rounded-full bg-amber-500 transition-[width] motion-reduce:transition-none"
                    style={{ width: `${progress}%` }} />
                </div>
              </div>
            </> : <p className="flex items-center gap-2 rounded-lg border border-stone-200 bg-stone-50 p-3 text-sm text-stone-700">
              <LoaderCircle size={16} className="motion-safe:animate-spin" aria-hidden="true" /> 대기실에 등록하는 중…
            </p>}
        </div>
        {!error && rank !== null && <p className="border-t border-stone-100 pt-3 text-sm text-stone-600">
          이 창을 열어두면 차례가 왔을 때 좌석 화면으로 자동 이동해요.
        </p>}
        {(error || status?.state === 'IDLE') && <button type="button" onClick={() => {
          if (status?.state === 'IDLE') setInitialRank(undefined);
          setAttempt(value => value + 1);
        }} className="cursor-pointer rounded-lg bg-stone-900 px-3 py-2 text-sm font-bold text-white hover:bg-stone-700">
          다시 시도
        </button>}
      </div>
    </dialog>
  );
}
