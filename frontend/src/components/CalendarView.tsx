import React, { useEffect, useMemo, useState } from 'react';
import { CultureEvent, EventCategory } from '../types';
import { fetchCalendarEvents } from '../api/events';
import { ChevronLeft, ChevronRight, Calendar as CalIcon, MapPin, Loader2 } from 'lucide-react';

/**
 * [C-04] 일정 캘린더
 * - 달마다 서버 GET /api/events/calendar?month=yyyy-MM&category= 로 그 달과 기간이 겹치는 행사를 받는다.
 * - 칸마다 그날 시작(오픈)·끝(마감)하는 행사 수, 오른쪽에는 고른 날짜의 행사 목록 (오픈·마감 버튼으로 골라 보기).
 */

interface CalendarViewProps {
  onOpenEvent: (event: CultureEvent) => void;
}

/** 고른 날짜 목록을 그날 오픈(시작)·마감(종료)하는 행사로 좁혀 보기 */
type DayFilter = 'open' | 'close';

// 색은 달력 칸의 오픈(초록)·마감(빨강) 숫자와 맞춘다
const DAY_FILTERS: { id: DayFilter; label: string; active: string; idle: string }[] = [
  { id: 'open', label: '오픈', active: 'bg-emerald-600 border-emerald-600 text-white',
    idle: 'bg-white border-emerald-600 text-emerald-700 hover:bg-emerald-50' },
  { id: 'close', label: '마감', active: 'bg-rose-500 border-rose-500 text-white',
    idle: 'bg-white border-rose-500 text-rose-600 hover:bg-rose-50' },
];

const EMPTY_TEXT: Record<DayFilter | 'all', string> = {
  all: '이날 열리는 행사가 없습니다.',
  open: '이날 오픈하는 행사가 없습니다.',
  close: '이날 마감하는 행사가 없습니다.',
};

// 캘린더는 카테고리별로만 본다 ('전체' 없음, 기본값 공연)
const CATEGORIES: { id: Exclude<EventCategory, 'all'>; label: string }[] = [
  { id: 'performance', label: '공연' },
  { id: 'movie', label: '영화' },
  { id: 'exhibition', label: '전시' },
  { id: 'popup', label: '팝업스토어' },
  { id: 'collab_cafe', label: '콜라보카페' },
  { id: 'festival', label: '축제' },
];

const DAYS_OF_WEEK = ['일', '월', '화', '수', '목', '금', '토'];

/** 오늘 날짜 yyyy-MM-dd (서비스 기준 시간대 Asia/Seoul) */
function seoulToday(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Seoul' }).format(new Date());
}

const pad = (n: number) => String(n).padStart(2, '0');

/** yyyy-MM 에 delta 달을 더한다 */
function addMonths(month: string, delta: number): string {
  const [y, m] = month.split('-').map(Number);
  const d = new Date(Date.UTC(y, m - 1 + delta, 1));
  return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}`;
}

/**
 * 달력 줄 수 고정: 6주(42칸).
 * 2025년 3월처럼 1일이 토요일이고 31일까지 있는 달이 6주를 쓰므로, 모든 달을 이 크기에 맞춰
 * 달을 넘겨도 달력 높이가 바뀌지 않게 한다. 남는 칸은 다음 달 날짜로 채운다.
 */
const CALENDAR_WEEKS = 6;

/** 그 달을 보여줄 칸 (일요일 시작, 앞뒤 달 날짜 포함, 항상 6주) */
function buildCells(month: string): { date: string; day: number; inMonth: boolean }[] {
  const [y, m] = month.split('-').map(Number);
  const first = new Date(Date.UTC(y, m - 1, 1));
  const start = new Date(first);
  start.setUTCDate(first.getUTCDate() - first.getUTCDay());
  const end = new Date(start);
  end.setUTCDate(start.getUTCDate() + CALENDAR_WEEKS * 7 - 1);

  const cells = [];
  for (const d = new Date(start); d <= end; d.setUTCDate(d.getUTCDate() + 1)) {
    cells.push({
      date: `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}`,
      day: d.getUTCDate(),
      inMonth: d.getUTCMonth() === m - 1,
    });
  }
  return cells;
}

/** 그 달을 처음 열 때 고를 날짜: 오늘이 그 달이면 오늘, 아니면 1일 */
function defaultSelected(month: string, today: string): string {
  return today.startsWith(month) ? today : `${month}-01`;
}

export const CalendarView: React.FC<CalendarViewProps> = ({ onOpenEvent }) => {
  const today = useMemo(seoulToday, []);
  const [month, setMonth] = useState<string>(() => today.slice(0, 7));
  const [selectedDate, setSelectedDate] = useState<string>(today);
  const [selectedCat, setSelectedCat] = useState<Exclude<EventCategory, 'all'>>('performance');

  const [monthEvents, setMonthEvents] = useState<CultureEvent[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [error, setError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    fetchCalendarEvents(month, selectedCat, controller.signal)
      .then(setMonthEvents)
      .catch((e: unknown) => {
        if (controller.signal.aborted) return;
        setMonthEvents([]);
        setError(e instanceof Error ? e.message : '일정을 불러오지 못했어요.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [month, selectedCat, reloadKey]);

  const moveMonth = (delta: number) => {
    const next = addMonths(month, delta);
    setMonth(next);
    setSelectedDate(defaultSelected(next, today));
  };

  const cells = useMemo(() => buildCells(month), [month]);

  // 날짜별 오픈·마감 수
  const { opens, closes } = useMemo(() => {
    const o = new Map<string, number>();
    const c = new Map<string, number>();
    for (const ev of monthEvents) {
      o.set(ev.startDate, (o.get(ev.startDate) ?? 0) + 1);
      c.set(ev.endDate, (c.get(ev.endDate) ?? 0) + 1);
    }
    return { opens: o, closes: c };
  }, [monthEvents]);

  // 고른 날짜의 행사. 오픈·마감 버튼을 누르면 그날 시작(오픈)하거나 끝(마감)나는 행사만,
  // 아무것도 누르지 않으면 그날 열려 있는 행사 전체 (시작일 ≤ 날짜 ≤ 종료일)
  const [dayFilter, setDayFilter] = useState<DayFilter | null>(null);
  const dayOpens = useMemo(() => monthEvents.filter((ev) => ev.startDate === selectedDate), [monthEvents, selectedDate]);
  const dayCloses = useMemo(() => monthEvents.filter((ev) => ev.endDate === selectedDate), [monthEvents, selectedDate]);
  const dayEvents = useMemo(() => {
    if (dayFilter === 'open') return dayOpens;
    if (dayFilter === 'close') return dayCloses;
    return monthEvents.filter((ev) => ev.startDate <= selectedDate && selectedDate <= ev.endDate);
  }, [dayFilter, dayOpens, dayCloses, monthEvents, selectedDate]);

  const [, selMonth, selDay] = selectedDate.split('-').map(Number);

  return (
    <div className="space-y-6 max-w-5xl mx-auto py-2">
      {/* Calendar Header Card */}
      <div className="bg-white border-2 border-stone-900 rounded-2xl p-5">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <div className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-stone-100 border border-stone-300 text-xs font-bold text-stone-800">
              <CalIcon className="w-3.5 h-3.5 text-stone-700" />
              <span>일정 캘린더</span>
            </div>
            <h2 className="text-xl sm:text-2xl font-black text-stone-900 tracking-tight mt-1.5">
              날짜별 문화 일정 모아보기
            </h2>
            <p className="text-xs sm:text-sm text-stone-500 mt-0.5">
              오픈일과 마감일을 캘린더에서 한눈에 확인하세요.
            </p>
          </div>

          <div className="flex items-center gap-2">
            <button
              onClick={() => moveMonth(-1)}
              className="p-2 rounded-lg border border-stone-300 hover:bg-stone-100"
              aria-label="이전 달"
            >
              <ChevronLeft className="w-4 h-4 text-stone-700" />
            </button>
            <span className="font-mono font-black text-base px-2">{month.replace('-', '.')}</span>
            <button
              onClick={() => moveMonth(1)}
              className="p-2 rounded-lg border border-stone-300 hover:bg-stone-100"
              aria-label="다음 달"
            >
              <ChevronRight className="w-4 h-4 text-stone-700" />
            </button>
            {!today.startsWith(month) && (
              <button
                onClick={() => {
                  setMonth(today.slice(0, 7));
                  setSelectedDate(today);
                }}
                className="px-2.5 py-1.5 rounded-lg border border-stone-300 hover:bg-stone-100 text-xs font-bold text-stone-700"
              >
                오늘
              </button>
            )}
          </div>
        </div>

        {/* Category Pills inside Calendar */}
        <div className="flex items-center gap-1.5 mt-4 pt-3 border-t border-stone-200 overflow-x-auto scrollbar-none">
          {CATEGORIES.map((c) => (
            <button
              key={c.id}
              onClick={() => setSelectedCat(c.id)}
              className={`px-3 py-1 rounded-lg text-xs font-bold transition-all border flex-shrink-0 ${
                selectedCat === c.id
                  ? 'bg-stone-900 text-white border-stone-900'
                  : 'bg-stone-50 text-stone-600 border-stone-200 hover:bg-stone-100'
              }`}
            >
              {c.label}
            </button>
          ))}
        </div>
      </div>

      {/* Calendar Grid & Selected Day Schedule */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        {/* Left: Monthly Grid */}
        <div className="lg:col-span-2 bg-white border-2 border-stone-900 rounded-2xl p-5 relative">
          <div className="grid grid-cols-7 gap-1 text-center font-bold text-xs text-stone-400 pb-2 border-b border-stone-100">
            {DAYS_OF_WEEK.map((d, i) => (
              <div key={d} className={i === 0 ? 'text-rose-500' : i === 6 ? 'text-blue-500' : ''}>
                {d}
              </div>
            ))}
          </div>

          <p className="sm:hidden flex items-center justify-end gap-3 mt-2 text-[10px] font-bold text-stone-500">
            <span className="flex items-center gap-1"><span className="w-1.5 h-1.5 rounded-full bg-emerald-600" />오픈</span>
            <span className="flex items-center gap-1"><span className="w-1.5 h-1.5 rounded-full bg-rose-500" />마감</span>
          </p>
          <div className="grid grid-cols-7 gap-1 sm:gap-1.5 mt-2">
            {cells.map((cell) => {
              const isSelected = cell.date === selectedDate;
              const isToday = cell.date === today;
              const openCount = cell.inMonth ? opens.get(cell.date) ?? 0 : 0;
              const closeCount = cell.inMonth ? closes.get(cell.date) ?? 0 : 0;

              return (
                <button
                  key={cell.date}
                  onClick={() => {
                    if (!cell.inMonth) setMonth(cell.date.slice(0, 7));
                    setSelectedDate(cell.date);
                  }}
                  className={`h-16 sm:h-[4.5rem] p-1 sm:p-1.5 rounded-lg sm:rounded-xl border flex flex-col justify-between text-left transition-all ${
                    isSelected
                      ? 'bg-stone-900 text-white border-stone-900'
                      : isToday
                      ? 'bg-amber-50 border-amber-400 text-stone-800 hover:bg-amber-100'
                      : cell.inMonth
                      ? 'bg-stone-50 hover:bg-stone-100 border-stone-200 text-stone-800'
                      : 'bg-white border-stone-100 text-stone-300 hover:bg-stone-50'
                  }`}
                  aria-label={`${cell.date}${openCount ? ` 오픈 ${openCount}` : ''}${closeCount ? ` 마감 ${closeCount}` : ''}`}
                >
                  <span className="text-xs font-mono font-bold">{cell.day}</span>

                  <span className="flex flex-col gap-0.5 min-w-0">
                    {openCount > 0 && (
                      <span className={`text-[10px] font-bold truncate ${isSelected ? 'text-emerald-300' : 'text-emerald-700'}`}>
                        <span className="sm:hidden">●</span><span className="hidden sm:inline">오픈 </span>{openCount}
                      </span>
                    )}
                    {closeCount > 0 && (
                      <span className={`text-[10px] font-bold truncate ${isSelected ? 'text-rose-300' : 'text-rose-600'}`}>
                        <span className="sm:hidden">●</span><span className="hidden sm:inline">마감 </span>{closeCount}
                      </span>
                    )}
                  </span>
                </button>
              );
            })}
          </div>

          {loading && (
            <div className="absolute inset-0 rounded-2xl bg-white/60 flex items-center justify-center">
              <Loader2 className="w-6 h-6 animate-spin text-stone-400" />
            </div>
          )}
        </div>

        {/* Right: Selected Day Events
            넓은 화면: 높이를 달력에 맞춘다 (lg:h-0 + lg:min-h-full → 이 칸은 줄 높이를 늘리지 않고 달력 높이만큼 채움).
            행사가 많으면 목록 안에서 스크롤된다. */}
        <div className="bg-white border-2 border-stone-900 rounded-2xl p-5 flex flex-col justify-between gap-3 lg:h-0 lg:min-h-full">
          <div className="flex flex-col gap-3 min-h-0 flex-1">
          <div className="flex items-center justify-between pb-3 border-b border-stone-200 flex-shrink-0">
            <span className="font-mono text-xl font-black text-stone-900">
              {selMonth}월 {selDay}일
            </span>
            <span className="text-xs font-mono font-bold text-stone-600">
              {loading ? '불러오는 중…'
                : `${dayFilter === 'open' ? '오픈 ' : dayFilter === 'close' ? '마감 ' : ''}${dayEvents.length}개 행사`}
            </span>
          </div>

          {error ? (
            <div className="py-8 text-center space-y-3">
              <p className="text-sm font-bold text-rose-700">{error}</p>
              <button
                onClick={() => setReloadKey((k) => k + 1)}
                className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black"
              >
                다시 불러오기
              </button>
            </div>
          ) : !loading && dayEvents.length === 0 ? (
            <p className="py-8 text-center text-sm text-stone-400 font-medium">{EMPTY_TEXT[dayFilter ?? 'all']}</p>
          ) : (
            <ul className="divide-y divide-stone-100 max-h-[480px] lg:max-h-none lg:flex-1 lg:min-h-0 overflow-y-auto">
              {dayEvents.map((ev) => (
                <li key={ev.id}>
                  <button
                    onClick={() => onOpenEvent(ev)}
                    className="w-full text-left py-2.5 px-2 hover:bg-stone-50 rounded-lg transition-colors group space-y-1"
                  >
                    <div className="flex items-center justify-between gap-2 text-xs">
                      <span className="px-2 py-0.5 rounded text-[10px] font-bold border border-stone-900 bg-stone-50 text-stone-800">
                        {ev.categoryName}
                      </span>
                      {ev.price && <span className="text-stone-500 font-mono text-[11px] truncate">{ev.price}</span>}
                    </div>

                    <h4 className="font-black text-xs sm:text-sm text-stone-900 group-hover:text-rose-600 transition-colors line-clamp-1">
                      {ev.title}
                    </h4>

                    <div className="text-[11px] text-stone-500 space-y-0.5">
                      <div className="font-mono">{ev.date}</div>
                      {ev.spot && (
                        <div className="flex items-center gap-0.5 truncate">
                          <MapPin className="w-3 h-3 text-stone-400 flex-shrink-0" /> {ev.spot}
                        </div>
                      )}
                    </div>
                  </button>
                </li>
              ))}
            </ul>
          )}
          </div>

          {/* 오픈·마감 버튼: 누르면 그날 오픈(또는 마감)하는 행사만 목록에 보이고, 다시 누르면 전체로 돌아간다 */}
          <div role="group" aria-label="목록 보기" className="flex-shrink-0 grid grid-cols-2 gap-2">
            {DAY_FILTERS.map(({ id, label, active, idle }) => {
              const count = id === 'open' ? dayOpens.length : dayCloses.length;
              const on = dayFilter === id;
              return (
                <button
                  key={id}
                  type="button"
                  aria-pressed={on}
                  onClick={() => setDayFilter(on ? null : id)}
                  title={on ? '다시 누르면 이날 열려 있는 행사 전체를 봐요' : `이날 ${label}하는 행사만 봐요`}
                  className={`py-2.5 rounded-xl border-2 text-xs font-black flex items-center justify-center gap-1.5 transition-colors cursor-pointer ${on ? active : idle}`}
                >
                  <span>{label}</span>
                  <span className="font-mono">{count}</span>
                </button>
              );
            })}
          </div>
        </div>
      </div>
    </div>
  );
};
