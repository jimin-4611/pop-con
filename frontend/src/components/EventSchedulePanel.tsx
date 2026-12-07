import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Clock, Loader2, Minus, Plus, Ticket, Timer } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  EntryHold, EntryTicketType, EntryTickets, EventSchedules, confirmEntryHold, fetchEntryTickets, fetchEventSchedules,
  formatScheduleTime, holdEntryTicket, releaseEntryHold,
} from '../api/entryTickets';
import { fetchOrderPayment, type OrderPaymentStatus } from '../api/orderPayment';
import { fetchTicketingDetail, type TicketingRound } from '../api/ticketing';
import { OrderPaymentPanel } from './OrderPaymentPanel';
import { secondsLeft as serverSecondsLeft } from '../utils/serverTime';

/**
 * [P][C-05] 행사 상세의 회차 표시와 입장권(ENTRY) 예매.
 * - useEventScheduleData: 회차(/schedules)와 입장권 권종(/entry-tickets)을 한 번에 읽는다
 * - ScheduleTableRows: "회차·프로그램 안내" 탭 표의 줄
 * - ScheduleBookingPanel: "1. 관람 일자 선택 / 2. 회차 및 시간대 선택" 칸 + 입장권 선점·결제(무료는 바로 확정)
 * 지정석 행사는 모든 회차를 날짜별로 한 번에 보여 주고, 회차를 누르면 그 회차 예매(대기실 입장)로 바로 간다.
 */

export interface EventScheduleData {
  loading: boolean;
  error: string | null;
  schedules: EventSchedules | null;
  entry: EntryTickets | null;
  reload: () => void;
}

export function useEventScheduleData(eventId: number, isEntry: boolean): EventScheduleData {
  const [schedules, setSchedules] = useState<EventSchedules | null>(null);
  const [entry, setEntry] = useState<EntryTickets | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [nonce, setNonce] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    Promise.all([
      fetchEventSchedules(eventId, controller.signal),
      isEntry ? fetchEntryTickets(eventId, controller.signal) : Promise.resolve(null),
    ])
      .then(([s, e]) => {
        setSchedules(s);
        setEntry(e);
      })
      .catch((e: unknown) => {
        if (controller.signal.aborted) return;
        setError(e instanceof ApiError && e.status === 404 ? null : '회차 정보를 불러오지 못했어요.');
        setSchedules(null);
        setEntry(null);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [eventId, isEntry, nonce]);

  return { loading, error, schedules, entry, reload: () => setNonce((n) => n + 1) };
}

const won = (n: number) => (n === 0 ? '무료' : `${n.toLocaleString('ko-KR')}원`);

type ScheduleOpenFields = { bookable: boolean; bookingClosesAt: string | null };

/** 서버 시각(Asia/Seoul, 오프셋 없는 문자열)을 시각 값으로 (공통 규칙 1: 서버 시각 기준) */
function seoulTime(value: string): number {
  return Date.parse(/(?:[zZ]|[+-]\d\d:?\d\d)$/.test(value) ? value : `${value}+09:00`);
}

/** [P][T] 이 회차의 예매 마감이 지났는지 */
export function bookingClosed(s: ScheduleOpenFields, now: number): boolean {
  return s.bookingClosesAt !== null && now >= seoulTime(s.bookingClosesAt);
}

/** [P][T] 지금 예매할 수 있는 회차: 서버 판정(bookable) + 화면을 열어 둔 사이 예매 마감이 지났는지 */
export function scheduleOpen(s: ScheduleOpenFields, now: number): boolean {
  return s.bookable && !bookingClosed(s, now);
}

/** 화면을 열어 둔 채 예매 마감이 지나도 버튼이 막히도록 주기적으로 다시 그린다 */
export function useNow(intervalMs = 10_000): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), intervalMs);
    return () => clearInterval(timer);
  }, [intervalMs]);
  return now;
}

/** 로그인하지 않았을 때 예매 칸 위에 보이는 안내 */
export function LoginToBook({ onLogin }: { onLogin: () => void }) {
  return (
    <p className="flex flex-wrap items-center gap-2 rounded-lg bg-amber-50 px-3 py-2 text-[11.5px] font-bold text-amber-900">
      로그인하면 예매할 수 있어요.
      <button type="button" onClick={onLogin} className="cursor-pointer underline hover:text-stone-950">로그인</button>
    </p>
  );
}

/** [P] 입장권 회차에서 결제 진행 중인(선점된) 수량. 권종별 holding을 더한다 */
function entryHolding(entry: EntryTickets | null, scheduleId: number): number {
  return (entry?.types ?? []).filter((t) => t.scheduleId === scheduleId).reduce((sum, t) => sum + (t.holding ?? 0), 0);
}

/** [BBB-4] 이미 끝난 회차: 끝나는 시각(없으면 시작 시각)이 지났다. 서버 상태는 SCHEDULED 그대로라 화면에서만 구분한다 */
function scheduleEnded(s: { startsAt: string; endsAt?: string | null }, now: number): boolean {
  const end = s.endsAt || s.startsAt;
  return Boolean(end) && seoulTime(end) < now;
}

function statusLabel(s: { status: string; bookable: boolean; bookingClosesAt: string | null; remaining: number | null;
  ticketingId: number | null; bookingOpensAt?: string | null; startsAt: string; endsAt?: string | null },
  now: number = Date.now(), holding = 0): string {
  if (s.status === 'CANCELLED') return '회차 취소';
  if (scheduleEnded(s, now)) return '종료';
  if (s.bookable && bookingClosed(s, now)) return '예매 종료';
  if (s.bookable) return s.remaining !== null ? `잔여 ${s.remaining}` : '예매 가능';
  // [P] 오픈 전 회차는 서버가 bookable=false로 준다. 마감과 헷갈리지 않게 따로 표시한다
  if (s.bookingOpensAt && now < seoulTime(s.bookingOpensAt)) return '오픈 예정';
  // 공통 규칙 3: 남은 수량이 없어도 선점 중인 수량이 있으면 매진이 아니다
  if (s.remaining === 0 && holding > 0 && !bookingClosed(s, now)) return `결제 진행 중 ${holding}매`;
  if (s.remaining === 0) return '매진';
  return '예매 마감';
}

export const ScheduleTableRows: React.FC<{ data: EventScheduleData }> = ({ data }) => {
  const list = data.schedules?.schedules ?? [];
  if (data.loading) {
    return (
      <tr>
        <td colSpan={4} className="p-3 text-center text-stone-400">불러오는 중…</td>
      </tr>
    );
  }
  if (list.length === 0) {
    return (
      <tr>
        <td colSpan={4} className="p-3 text-center text-stone-400">
          {data.error ?? '등록된 회차가 없어요.'}
        </td>
      </tr>
    );
  }
  return (
    <>
      {list.map((s) => (
        <tr key={s.scheduleId} className="border-b border-stone-100 text-[11px] sm:text-xs">
          <td className="p-1.5 font-mono whitespace-nowrap">{formatScheduleTime(s.startsAt).slice(0, 9)}</td>
          <td className="p-1.5 whitespace-nowrap">
            {s.roundNo}회 · {s.startsAt.slice(11, 16)}~{s.endsAt.slice(11, 16)}
          </td>
          <td className={`p-1.5 break-words ${s.cast ? 'text-stone-800' : 'text-stone-500'}`}>{s.cast || '-'}</td>
          <td className={`p-1.5 font-bold whitespace-nowrap ${s.bookable ? 'text-emerald-700' : 'text-stone-400'}`}>
            {statusLabel(s, Date.now(), entryHolding(data.entry, s.scheduleId))}
          </td>
        </tr>
      ))}
    </>
  );
};

interface BookingPanelProps {
  data: EventScheduleData;
  isEntry: boolean;
  /** 고른 회차 (주소의 schedule=, 뒤로 가기로 돌아와도 유지) */
  scheduleId: number | null;
  onScheduleChange: (scheduleId: number | null) => void;
  /** 지정석: 그 회차의 티켓팅으로. enter면 예매하기를 다시 누르지 않고 대기실 입장을 요청한다 (매진이면 대기 신청 화면) */
  onBookSeat: (ticketingId: number, scheduleId: number, enter: boolean) => void;
  /** 로그인하지 않으면 회차는 볼 수 있지만 예매 버튼은 막는다 */
  signedIn: boolean;
  onLogin: () => void;
}

export const ScheduleBookingPanel: React.FC<BookingPanelProps> = (props) => {
  return (
    <>
      {!props.signedIn && !props.data.loading && (props.data.schedules?.schedules.length ?? 0) > 0 && (
        <LoginToBook onLogin={props.onLogin} />
      )}
      {props.isEntry ? <EntryScheduleSelect {...props} /> : <SeatRoundList {...props} />}
    </>
  );
};

/** [P][T] 지정석 회차의 남은 좌석 (티켓팅 상세의 회차 목록: 공통 규칙 3의 선점 중 좌석 포함) */
function useSeatRounds(ticketingId: number | null) {
  const [rounds, setRounds] = useState<ReadonlyMap<number, TicketingRound>>(new Map());
  useEffect(() => {
    if (ticketingId === null) return;
    const controller = new AbortController();
    fetchTicketingDetail(String(ticketingId), controller.signal)
      .then(detail => setRounds(new Map(detail.rounds.map(round => [round.ticketingId, round]))))
      .catch(() => undefined);
    return () => controller.abort();
  }, [ticketingId]);
  return rounds;
}

function seatRoundLabel(round: TicketingRound | undefined, fallback: string) {
  if (!round) return fallback;
  if (!round.open) return '판매 종료';
  if (round.available > 0) return `잔여 ${round.available}석`;
  return round.holding > 0 ? `결제 진행 중 ${round.holding}석` : '매진';
}

function SeatRoundList({ data, scheduleId, onScheduleChange, onBookSeat, signedIn }: BookingPanelProps) {
  const schedules = data.schedules?.schedules ?? [];
  const rounds = useSeatRounds(data.schedules?.ticketingId ?? null);
  const now = useNow();
  const byDate = useMemo(() => {
    const groups = new Map<string, typeof schedules>();
    for (const s of schedules) {
      const day = s.startsAt.slice(0, 10);
      groups.set(day, [...(groups.get(day) ?? []), s]);
    }
    return [...groups.entries()];
  }, [schedules]);

  if (data.loading) return <p className="text-[11.5px] text-stone-400 font-medium">회차를 불러오는 중…</p>;
  if (schedules.length === 0) {
    return <p className="text-[11.5px] text-stone-400 font-medium">{data.error ?? '등록된 회차가 없어요.'}</p>;
  }
  return (
    <div className="space-y-1">
      <div className="flex items-center justify-between text-xs font-bold text-stone-600">
        <span>회차 선택</span>
        <span className="text-stone-400">전체 {schedules.length}개 회차</span>
      </div>
      <div className="max-h-96 space-y-2.5 overflow-y-auto rounded-xl bg-stone-100 px-3 py-2.5">
        {byDate.map(([day, list]) => (
          <section key={day} aria-label={`${formatScheduleTime(`${day}T`).trim()} 회차`}>
            <h3 className="mb-1.5 text-[11px] font-black text-stone-700">{formatScheduleTime(`${day}T`).trim()}</h3>
            <ul className="grid grid-cols-1 gap-1.5 sm:grid-cols-2">
              {list.map((s) => {
                const round = s.ticketingId !== null ? rounds.get(s.ticketingId) : undefined;
                // [P][T] 이 회차의 예매 마감이 지났으면 남은 좌석과 상관없이 막는다
                const closed = !scheduleOpen(s, now);
                const label = scheduleEnded(s, now) ? '종료'
                  : closed && s.bookable ? '예매 종료' : seatRoundLabel(round, statusLabel(s, now));
                const soldOut = !closed && round !== undefined && round.open && round.available === 0;
                const ticketingId = s.ticketingId;
                const disabled = closed || ticketingId === null || !signedIn;
                const chosen = scheduleId === s.scheduleId;
                return (
                  <li key={s.scheduleId}>
                    <button
                      type="button"
                      disabled={disabled}
                      aria-current={chosen ? 'true' : undefined}
                      aria-label={`${s.roundNo}회 ${formatScheduleTime(s.startsAt)} ${label}, ${soldOut ? '대기 신청 보기' : '예매하기'}`}
                      onClick={() => {
                        if (ticketingId === null) return;
                        onScheduleChange(s.scheduleId);
                        onBookSeat(ticketingId, s.scheduleId, !soldOut);
                      }}
                      className={`flex w-full items-center justify-between gap-2 rounded-lg border px-3 py-2 text-left text-xs transition-all cursor-pointer disabled:cursor-not-allowed ${
                        chosen
                          ? 'border-stone-900 bg-amber-50 ring-2 ring-stone-900'
                          : disabled
                            ? 'border-stone-200 bg-white/60 text-stone-400'
                            : 'border-stone-300 bg-white text-stone-800 hover:border-stone-900'
                      }`}
                    >
                      <span className="min-w-0">
                        <span className="block font-black">
                          {s.roundNo}회 · {s.startsAt.slice(11, 16)}~{s.endsAt.slice(11, 16)}
                        </span>
                        <span className={`text-[10.5px] ${closed ? '' : soldOut ? 'text-rose-700' : 'text-emerald-700'}`}>{label}</span>
                      </span>
                      {!closed && !signedIn && (
                        <span className="flex-shrink-0 text-[10.5px] font-bold text-stone-400">로그인 필요</span>
                      )}
                      {!disabled && (
                        <span className="flex flex-shrink-0 items-center gap-1 rounded-md border-2 border-stone-900 bg-amber-400 px-2 py-1 text-[11px] font-black text-stone-950">
                          <Ticket className="h-3 w-3" aria-hidden="true" />
                          {soldOut ? '대기 신청' : '예매'}
                        </span>
                      )}
                    </button>
                  </li>
                );
              })}
            </ul>
          </section>
        ))}
      </div>
    </div>
  );
}

function EntryScheduleSelect({ data, scheduleId, onScheduleChange, signedIn }: BookingPanelProps) {
  const schedules = data.schedules?.schedules ?? [];
  const now = useNow();
  const dates = useMemo(() => [...new Set(schedules.map((s) => s.startsAt.slice(0, 10)))], [schedules]);
  const selected = schedules.find((s) => s.scheduleId === scheduleId) ?? null;
  const [date, setDate] = useState<string | null>(null);

  // 처음 열면 고른 회차의 날짜, 없으면 예매할 수 있는 가장 빠른 날짜를 고른다
  useEffect(() => {
    if (dates.length === 0) {
      setDate(null);
      return;
    }
    setDate((current) => {
      if (current && dates.includes(current)) return current;
      const firstOpen = (selected ?? schedules.find((s) => scheduleOpen(s, Date.now())))?.startsAt.slice(0, 10);
      return firstOpen ?? dates[0];
    });
  }, [dates, schedules, selected]);

  const daySchedules = schedules.filter((s) => date && s.startsAt.startsWith(date));
  // 회차가 없는 입장권(기간권)은 회차 선택 없이 권종만
  const entryTypes = data.entry?.types ?? [];
  const typesForSelection = entryTypes.filter((t) => (selected ? t.scheduleId === selected.scheduleId : t.scheduleId === null));

  return (
    <>
      <div className="space-y-1">
        <div className="text-xs font-bold text-stone-600">1. 관람 일자 선택:</div>
        <div className="py-2.5 px-3 rounded-xl bg-stone-100">
          {data.loading ? (
            <p className="text-[11.5px] text-stone-400 font-medium">불러오는 중…</p>
          ) : dates.length === 0 ? (
            <p className="text-[11.5px] text-stone-400 font-medium">{data.error ?? '선택할 수 있는 날짜가 없어요.'}</p>
          ) : (
            <div className="flex gap-1.5 overflow-x-auto scrollbar-none">
              {dates.map((d) => {
                const open = schedules.some((s) => s.startsAt.startsWith(d) && scheduleOpen(s, now));
                return (
                  <button
                    key={d}
                    type="button"
                    onClick={() => {
                      setDate(d);
                      onScheduleChange(null);
                    }}
                    aria-pressed={date === d}
                    className={`flex-shrink-0 px-3 py-1.5 rounded-lg text-xs font-bold border cursor-pointer transition-all ${
                      date === d
                        ? 'bg-stone-900 text-white border-stone-900'
                        : open
                          ? 'bg-white text-stone-800 border-stone-300 hover:border-stone-900'
                          : 'bg-white text-stone-400 border-stone-200'
                    }`}
                  >
                    {formatScheduleTime(`${d}T`).trim()}
                  </button>
                );
              })}
            </div>
          )}
        </div>
      </div>
      <div className="space-y-1">
        <div className="flex items-center justify-between text-xs font-bold text-stone-600">
          <span>2. 회차 및 시간대 선택:</span>
          <span className="text-xs text-stone-400">{daySchedules.length}개 회차</span>
        </div>
        <div className="py-2.5 px-3 rounded-xl bg-stone-100">
          {daySchedules.length === 0 ? (
            <p className="text-[11.5px] text-stone-400 font-medium">등록된 회차가 없어요.</p>
          ) : (
            <div className="grid grid-cols-2 sm:grid-cols-3 gap-1.5">
              {daySchedules.map((s) => {
                const open = scheduleOpen(s, now);
                return (
                  <button
                    key={s.scheduleId}
                    type="button"
                    disabled={!open}
                    aria-pressed={scheduleId === s.scheduleId}
                    onClick={() => onScheduleChange(s.scheduleId)}
                    className={`px-2.5 py-2 rounded-lg text-left border text-xs transition-all cursor-pointer disabled:cursor-not-allowed ${
                      scheduleId === s.scheduleId
                        ? 'bg-stone-900 text-white border-stone-900'
                        : open
                          ? 'bg-white text-stone-800 border-stone-300 hover:border-stone-900'
                          : 'bg-white/60 text-stone-400 border-stone-200'
                    }`}
                  >
                    <span className="font-black block">
                      {s.roundNo}회 {s.startsAt.slice(11, 16)}
                    </span>
                    <span className="text-[10.5px] opacity-80">{statusLabel(s, now, entryHolding(data.entry, s.scheduleId))}</span>
                  </button>
                );
              })}
            </div>
          )}
        </div>
      </div>

      <EntryPurchase
        key={selected?.scheduleId ?? 'none'}
        types={typesForSelection}
        needsSchedule={schedules.length > 0 && !selected}
        closed={selected !== null && !scheduleOpen(selected, now)}
        signedIn={signedIn}
        onChanged={data.reload}
      />
    </>
  );
}

/** 서버 만료 시각까지 남은 초 (공통 규칙 1: 서버가 준 만료 시각·서버 시각 기준. 브라우저 시계로는 받은 뒤 흐른 시간만 잰다) */
function useSecondsLeft(expiresAt: string | null, serverNow: string, receivedAt: number): number {
  const [, setTick] = useState(0);
  useEffect(() => {
    if (!expiresAt) return;
    const timer = setInterval(() => setTick(tick => tick + 1), 1000);
    return () => clearInterval(timer);
  }, [expiresAt]);
  if (!expiresAt) return 0;
  return serverSecondsLeft(expiresAt, serverNow, receivedAt);
}

/** 결제 결과(OrderPaymentStatus.displayStatus)별 안내. 확정은 확정 화면으로 바뀐다 */
const ENTRY_RESULT_TEXT: Record<string, string> = {
  FAILED: '결제가 승인되지 않아 선택한 입장권이 반환됐어요.',
  EXPIRED: '선점 시간이 지났어요. 다시 선택해 주세요.',
  CANCELLED: '입장권 선점이 취소됐어요. 결제한 금액은 자동으로 환불돼요.',
};

function EntryPurchase({ types, needsSchedule, closed, signedIn, onChanged }: {
  types: EntryTicketType[];
  needsSchedule: boolean;
  /** 고른 회차의 예매 마감이 지났다 */
  closed: boolean;
  signedIn: boolean;
  onChanged: () => void;
}) {
  const [typeId, setTypeId] = useState<number | null>(types[0]?.ticketTypeId ?? null);
  const [qty, setQty] = useState(1);
  const [hold, setHold] = useState<EntryHold | null>(null);
  const [holdReceivedAt, setHoldReceivedAt] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const secondsLeft = useSecondsLeft(hold?.status === 'HOLD' ? hold.expiresAt : null, hold?.serverNow ?? '', holdReceivedAt);
  const receiveHold = (next: EntryHold) => {
    setHoldReceivedAt(Date.now());
    setHold(next);
  };
  const type = types.find((t) => t.ticketTypeId === typeId) ?? types[0] ?? null;
  const max = type ? Math.max(1, Math.min(type.maxPerMember, type.remaining)) : 1;

  const closeHold = useCallback((text: string) => {
    setHold(null);
    setMessage(text);
    onChanged();
  }, [onChanged]);

  const settled = useCallback((status: OrderPaymentStatus) => {
    if (status.displayStatus !== 'CONFIRMED') {
      closeHold(ENTRY_RESULT_TEXT[status.displayStatus] ?? '');
      return;
    }
    setHold(previous => previous && { ...previous, status: 'CONFIRMED' });
    onChanged();
  }, [closeHold, onChanged]);

  // 선점 시간이 끝나면 서버에 묻는다. 결제가 진행 중이면 선점은 풀리지 않고 결과를 기다린다
  const holdId = hold?.status === 'HOLD' && secondsLeft === 0 ? hold.holdId : null;
  useEffect(() => {
    if (holdId === null) return;
    let alive = true;
    fetchOrderPayment('entry', holdId)
      .then(status => {
        if (alive && status.displayStatus !== 'CONFIRMING' && status.displayStatus !== 'HOLDING') settled(status);
      })
      .catch(() => { if (alive) closeHold(ENTRY_RESULT_TEXT.EXPIRED); });
    return () => { alive = false; };
  }, [holdId, settled, closeHold]);

  const run = async (action: () => Promise<void>) => {
    if (busy) return;
    setBusy(true);
    setMessage('');
    try {
      await action();
    } catch (e) {
      setMessage(e instanceof Error ? e.message : '요청을 처리하지 못했어요.');
    } finally {
      setBusy(false);
    }
  };

  if (needsSchedule) {
    return <p className="text-[11.5px] text-stone-500 font-medium px-1">회차를 고르면 입장권을 예매할 수 있어요.</p>;
  }
  if (!type) {
    return <p className="text-[11.5px] text-stone-400 font-medium px-1">이 회차에는 판매 중인 입장권이 없어요.</p>;
  }

  if (hold) {
    const done = hold.status === 'CONFIRMED';
    return (
      <div className={`p-3 rounded-xl border-2 space-y-2 ${done ? 'bg-emerald-50 border-emerald-700' : 'bg-amber-50 border-amber-500'}`}>
        <div className="flex items-center justify-between gap-2 text-xs font-black text-stone-900">
          <span>{done ? '예매가 확정됐어요' : '입장권을 잡아 두었어요'}</span>
          {!done && (
            <span className="flex items-center gap-1 font-mono text-amber-800">
              <Timer className="w-3.5 h-3.5" />
              {Math.floor(secondsLeft / 60)}:{String(secondsLeft % 60).padStart(2, '0')}
            </span>
          )}
        </div>
        <p className="text-xs text-stone-700">
          {hold.typeName} · {hold.qty}매 · <strong>{won(hold.amount)}</strong>
          {hold.scheduleStartsAt && <span className="text-stone-500"> · {formatScheduleTime(hold.scheduleStartsAt)}</span>}
        </p>
        {!done && hold.amount > 0 && (
          <OrderPaymentPanel kind="entry" orderId={hold.holdId} amount={hold.amount} expired={secondsLeft === 0}
            onSettled={settled} />
        )}
        {!done && (
          <div className={hold.amount === 0 ? 'grid grid-cols-2 gap-2' : ''}>
            <button
              type="button"
              disabled={busy}
              onClick={() => void run(async () => {
                await releaseEntryHold(hold.holdId);
                setHold(null);
                onChanged();
              })}
              className="w-full py-2 rounded-lg bg-white border border-stone-300 text-xs font-bold text-stone-700 cursor-pointer disabled:opacity-50"
            >
              선택 취소
            </button>
            {hold.amount === 0 && (
              <button
                type="button"
                disabled={busy || !hold.confirmable}
                onClick={() => void run(async () => {
                  receiveHold(await confirmEntryHold(hold.holdId));
                  onChanged();
                })}
                className="py-2 rounded-lg bg-stone-900 text-white text-xs font-black cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed"
              >
                무료 예매 확정
              </button>
            )}
          </div>
        )}
        {message && <p role="status" className="text-[11px] font-bold text-rose-700">{message}</p>}
      </div>
    );
  }

  return (
    <div className="p-3 rounded-xl bg-white border border-stone-200 space-y-2.5">
      {types.length > 1 && (
        <div className="flex flex-wrap gap-1.5">
          {types.map((t) => (
            <button
              key={t.ticketTypeId}
              type="button"
              aria-pressed={t.ticketTypeId === type.ticketTypeId}
              onClick={() => {
                setTypeId(t.ticketTypeId);
                setQty(1);
              }}
              className={`px-2.5 py-1 rounded-lg text-xs font-bold border cursor-pointer ${
                t.ticketTypeId === type.ticketTypeId ? 'bg-stone-900 text-white border-stone-900' : 'bg-white border-stone-300'
              }`}
            >
              {t.name} {won(t.price)}
            </button>
          ))}
        </div>
      )}
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
        <div className="min-w-0">
          <div className="font-black text-stone-900">
            {type.name} · {won(type.price)}
          </div>
          <div className="text-stone-500 flex items-center gap-1">
            <Clock className="w-3 h-3" />
            남은 수량 {type.remaining}매{type.holding > 0 && type.remaining === 0 ? ` · 결제 진행 중 ${type.holding}매` : ''} · 1인 최대 {type.maxPerMember}매
          </div>
        </div>
        <div className="flex items-center gap-1.5" role="group" aria-label="매수">
          <button type="button" aria-label="한 장 빼기" disabled={qty <= 1} onClick={() => setQty((q) => q - 1)}
            className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 cursor-pointer">
            <Minus className="w-3.5 h-3.5" />
          </button>
          <span className="w-6 text-center font-mono font-black">{qty}</span>
          <button type="button" aria-label="한 장 더하기" disabled={qty >= max} onClick={() => setQty((q) => q + 1)}
            className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 cursor-pointer">
            <Plus className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>
      <button
        type="button"
        disabled={busy || closed || !signedIn || type.state !== 'ON_SALE'}
        onClick={() => void run(async () => {
          receiveHold(await holdEntryTicket(type.ticketTypeId, qty));
          onChanged(); // 회차의 잔여 수량을 다시 읽는다 (선점한 만큼 줄어든다)
        })}
        className="w-full py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-stone-950 text-xs font-black flex items-center justify-center gap-1.5 cursor-pointer disabled:bg-stone-200 disabled:border-stone-300 disabled:text-stone-400 disabled:cursor-not-allowed"
      >
        {busy ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Ticket className="w-3.5 h-3.5" />}
        {closed ? '예매 종료'
          : type.state === 'SOLD_OUT' ? '매진'
          : type.state === 'PAYMENT_PENDING' ? `결제 진행 중 ${type.holding}매`
          : type.state === 'NOT_OPEN' ? '판매 예정'
          : type.state !== 'ON_SALE' ? '판매 종료'
          : !signedIn ? '로그인 후 예매할 수 있어요'
          : `${qty}매 예매하기 · ${won(type.price * qty)}`}
      </button>
      {message && <p role="status" className="text-[11px] font-bold text-rose-700">{message}</p>}
    </div>
  );
}
