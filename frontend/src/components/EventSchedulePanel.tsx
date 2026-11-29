import React, { useEffect, useMemo, useState } from 'react';
import { Clock, Loader2, Minus, Plus, Ticket, Timer } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  EntryHold, EntryTicketType, EntryTickets, EventSchedules, confirmEntryHold, fetchEntryTickets, fetchEventSchedules,
  formatScheduleTime, holdEntryTicket, releaseEntryHold,
} from '../api/entryTickets';

/**
 * [P][C-05] 행사 상세의 회차 표시와 입장권(ENTRY) 예매.
 * - useEventScheduleData: 회차(/schedules)와 입장권 권종(/entry-tickets)을 한 번에 읽는다
 * - ScheduleTableRows: "회차·프로그램 안내" 탭 표의 줄
 * - ScheduleBookingPanel: "1. 관람 일자 선택 / 2. 회차 및 시간대 선택" 칸 + 입장권 선점·확정
 * 지정석 행사는 회차를 고른 뒤 기존 예매 버튼(티켓팅 페이지)으로 간다.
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

function statusLabel(s: { status: string; bookable: boolean; remaining: number | null; ticketingId: number | null }): string {
  if (s.status === 'CANCELLED') return '회차 취소';
  if (s.bookable) return s.remaining !== null ? `잔여 ${s.remaining}` : '예매 가능';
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
          <td className="p-1.5 text-stone-500">-</td>
          <td className={`p-1.5 font-bold whitespace-nowrap ${s.bookable ? 'text-emerald-700' : 'text-stone-400'}`}>
            {statusLabel(s)}
          </td>
        </tr>
      ))}
    </>
  );
};

interface BookingPanelProps {
  data: EventScheduleData;
  isEntry: boolean;
  /** 지정석: 연결된 티켓팅 예매 페이지로 */
  onBookSeat: () => void;
}

export const ScheduleBookingPanel: React.FC<BookingPanelProps> = ({ data, isEntry, onBookSeat }) => {
  const schedules = data.schedules?.schedules ?? [];
  const dates = useMemo(() => [...new Set(schedules.map((s) => s.startsAt.slice(0, 10)))], [schedules]);
  const [date, setDate] = useState<string | null>(null);
  const [scheduleId, setScheduleId] = useState<number | null>(null);

  // 처음 열면 예매할 수 있는 가장 빠른 날짜를 고른다
  useEffect(() => {
    if (dates.length === 0) {
      setDate(null);
      return;
    }
    setDate((current) => {
      if (current && dates.includes(current)) return current;
      const firstOpen = schedules.find((s) => s.bookable)?.startsAt.slice(0, 10);
      return firstOpen ?? dates[0];
    });
  }, [dates, schedules]);

  const daySchedules = schedules.filter((s) => date && s.startsAt.startsWith(date));
  const selected = schedules.find((s) => s.scheduleId === scheduleId) ?? null;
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
                const open = schedules.some((s) => s.startsAt.startsWith(d) && s.bookable);
                return (
                  <button
                    key={d}
                    type="button"
                    onClick={() => {
                      setDate(d);
                      setScheduleId(null);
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
              {daySchedules.map((s) => (
                <button
                  key={s.scheduleId}
                  type="button"
                  disabled={!s.bookable}
                  aria-pressed={scheduleId === s.scheduleId}
                  onClick={() => setScheduleId(s.scheduleId)}
                  className={`px-2.5 py-2 rounded-lg text-left border text-xs transition-all cursor-pointer disabled:cursor-not-allowed ${
                    scheduleId === s.scheduleId
                      ? 'bg-stone-900 text-white border-stone-900'
                      : s.bookable
                        ? 'bg-white text-stone-800 border-stone-300 hover:border-stone-900'
                        : 'bg-white/60 text-stone-400 border-stone-200'
                  }`}
                >
                  <span className="font-black block">
                    {s.roundNo}회 {s.startsAt.slice(11, 16)}
                  </span>
                  <span className="text-[10.5px] opacity-80">{statusLabel(s)}</span>
                </button>
              ))}
            </div>
          )}
        </div>
      </div>

      {isEntry ? (
        <EntryPurchase
          key={selected?.scheduleId ?? 'none'}
          types={typesForSelection}
          needsSchedule={schedules.length > 0 && !selected}
          paymentReady={data.entry?.paymentReady ?? false}
          onChanged={data.reload}
        />
      ) : (
        data.schedules?.ticketingId != null && selected && (
          <button
            type="button"
            onClick={onBookSeat}
            className="w-full py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-stone-950 text-xs font-black flex items-center justify-center gap-1.5 cursor-pointer"
          >
            <Ticket className="w-3.5 h-3.5" />
            {selected.roundNo}회 ({formatScheduleTime(selected.startsAt)}) 좌석 고르기
          </button>
        )
      )}
    </>
  );
};

/** 서버 만료 시각까지 남은 초 (공통 규칙 1: 서버가 준 만료 시각 기준) */
function useSecondsLeft(expiresAt: string | null): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!expiresAt) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [expiresAt]);
  if (!expiresAt) return 0;
  return Math.max(0, Math.floor((new Date(expiresAt).getTime() - now) / 1000));
}

function EntryPurchase({ types, needsSchedule, paymentReady, onChanged }: {
  types: EntryTicketType[];
  needsSchedule: boolean;
  paymentReady: boolean;
  onChanged: () => void;
}) {
  const [typeId, setTypeId] = useState<number | null>(types[0]?.ticketTypeId ?? null);
  const [qty, setQty] = useState(1);
  const [hold, setHold] = useState<EntryHold | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const secondsLeft = useSecondsLeft(hold?.status === 'HOLD' ? hold.expiresAt : null);
  const type = types.find((t) => t.ticketTypeId === typeId) ?? types[0] ?? null;
  const max = type ? Math.max(1, Math.min(type.maxPerMember, type.remaining)) : 1;

  useEffect(() => {
    if (hold?.status === 'HOLD' && secondsLeft === 0) {
      setHold(null);
      setMessage('선점 시간이 지났어요. 다시 선택해 주세요.');
      onChanged();
    }
  }, [hold, secondsLeft, onChanged]);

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
        {!done && (
          <div className="grid grid-cols-2 gap-2">
            <button
              type="button"
              disabled={busy}
              onClick={() => void run(async () => {
                await releaseEntryHold(hold.holdId);
                setHold(null);
                onChanged();
              })}
              className="py-2 rounded-lg bg-white border border-stone-300 text-xs font-bold text-stone-700 cursor-pointer disabled:opacity-50"
            >
              선택 취소
            </button>
            <button
              type="button"
              disabled={busy || !hold.confirmable}
              onClick={() => void run(async () => {
                setHold(await confirmEntryHold(hold.holdId));
                onChanged();
              })}
              className="py-2 rounded-lg bg-stone-900 text-white text-xs font-black cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed"
            >
              {hold.amount === 0 ? '무료 예매 확정' : paymentReady ? '결제 건너뛰고 확정 (테스트)' : '결제 준비 중'}
            </button>
          </div>
        )}
        {!done && !hold.confirmable && (
          <p className="text-[11px] text-stone-500">
            유료 입장권 결제는 준비 중이에요. 선점은 {Math.floor(secondsLeft / 60)}분 뒤 자동으로 풀려요.
          </p>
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
            남은 수량 {type.remaining}매 · 1인 최대 {type.maxPerMember}매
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
        disabled={busy || type.state !== 'ON_SALE'}
        onClick={() => void run(async () => setHold(await holdEntryTicket(type.ticketTypeId, qty)))}
        className="w-full py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-stone-950 text-xs font-black flex items-center justify-center gap-1.5 cursor-pointer disabled:bg-stone-200 disabled:border-stone-300 disabled:text-stone-400 disabled:cursor-not-allowed"
      >
        {busy ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Ticket className="w-3.5 h-3.5" />}
        {type.state === 'ON_SALE' ? `${qty}매 예매하기 · ${won(type.price * qty)}`
          : type.state === 'SOLD_OUT' ? '매진' : type.state === 'NOT_OPEN' ? '판매 예정' : '판매 종료'}
      </button>
      {message && <p role="status" className="text-[11px] font-bold text-rose-700">{message}</p>}
    </div>
  );
}
