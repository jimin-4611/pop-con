import { useEffect, useState } from 'react';
import { ArrowRight, CalendarDays, ChevronLeft, ChevronRight, Clock3, Search } from 'lucide-react';
import { fetchTicketing, type TicketingEvent } from '../api/ticketing';
import { categoryName, priceLabel } from './ticketingDisplay';

type Filter = 'all' | 'live' | 'upcoming';
const dayFormat = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' });
const dateFormat = new Intl.DateTimeFormat('ko-KR', {
  month: 'long', day: 'numeric', weekday: 'short', hour: '2-digit', minute: '2-digit',
  hour12: false, timeZone: 'Asia/Seoul',
});
const shortDate = new Intl.DateTimeFormat('ko-KR', {
  month: 'numeric', day: 'numeric', timeZone: 'Asia/Seoul',
});
const weekday = new Intl.DateTimeFormat('ko-KR', { weekday: 'short', timeZone: 'Asia/Seoul' });
const filterLabels: Record<Filter, string> = { all: '전체 티켓팅', live: '진행 중', upcoming: '오픈 예정' };
const dayMilliseconds = 86_400_000;
export function TicketingView({ onOpen }: { onOpen: (id: number) => void }) {
  const [events, setEvents] = useState<TicketingEvent[] | null>(null);
  const [loadError, setLoadError] = useState('');
  const [reload, setReload] = useState(0);
  const [now, setNow] = useState(Date.now);
  const [filter, setFilter] = useState<Filter>('all');
  const [query, setQuery] = useState('');
  const [date, setDate] = useState('');
  const [weekOffset, setWeekOffset] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setInterval> | undefined;
    setLoadError('');
    fetchTicketing(controller.signal).then(({ events, serverNow }) => {
      if (controller.signal.aborted) return;
      const start = performance.now();
      const base = Date.parse(serverNow);
      setNow(base);
      setEvents(events);
      timer = setInterval(() => setNow(base + performance.now() - start), 30_000);
    }).catch(error => {
      if (!controller.signal.aborted) {
        setLoadError(error instanceof Error ? error.message : '티켓팅을 불러오지 못했어요.');
      }
    });
    return () => {
      controller.abort();
      clearInterval(timer);
    };
  }, [reload]);

  const today = dayFormat.format(new Date(now));
  const weekStart = new Date(today + 'T00:00:00+09:00').getTime() + weekOffset * 7 * dayMilliseconds;
  const days = Array.from({ length: 7 }, (_, index) => new Date(weekStart + index * dayMilliseconds));
  const live = (events ?? []).filter(event => Date.parse(event.opensAt) <= now && now < Date.parse(event.closesAt));
  const upcoming = (events ?? []).filter(event => now < Date.parse(event.opensAt));
  const search = query.trim().toLocaleLowerCase('ko-KR');
  function matches(event: TicketingEvent) {
    return (!date || dayFormat.format(new Date(event.opensAt)) === date)
      && (!search || [event.title, categoryName(event.category), event.venue].join(' ').toLocaleLowerCase('ko-KR').includes(search));
  }
  const liveMatches = live.filter(matches).sort((a, b) => a.closesAt.localeCompare(b.closesAt));
  const upcomingMatches = upcoming.filter(matches).sort((a, b) => a.opensAt.localeCompare(b.opensAt));
  const visibleCount = (filter === 'upcoming' ? 0 : liveMatches.length) + (filter === 'live' ? 0 : upcomingMatches.length);

  function renderSection(title: string, list: TicketingEvent[], isLive: boolean) {
    return (
      <section aria-label={title} className="space-y-4">
        <div className="flex flex-wrap items-end justify-between gap-2">
          <h2 className="flex items-center gap-2 text-xl font-black tracking-tight">
            {isLive ? <span className="size-2 rounded-full bg-rose-500" aria-hidden="true" /> : <Clock3 size={19} />}
            {title}<span className="text-sm font-medium text-stone-500">{list.length}</span>
          </h2>
          <p className="text-xs text-stone-500">{isLive ? '판매 종료가 가까운 순' : '티켓 오픈이 가까운 순'}</p>
        </div>
        {list.length === 0 ? (
          <p className="rounded-2xl border border-dashed border-stone-300 p-8 text-center text-sm text-stone-500">
            조건에 맞는 {isLive ? '진행 중인' : '오픈 예정'} 티켓팅이 없어요.
          </p>
        ) : (
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {list.map(event => (
              <article key={event.id} className="overflow-hidden rounded-2xl border border-stone-200 bg-white">
                <div className="relative aspect-[16/10] overflow-hidden bg-stone-100">
                  {event.imageUrl && <img src={event.imageUrl} alt="" loading="lazy"
                    referrerPolicy="no-referrer" className="size-full object-cover" />}
                  <span className={`absolute left-3 top-3 rounded-md px-2.5 py-1 text-xs font-bold ${isLive ? 'bg-rose-600 text-white' : 'bg-amber-200 text-stone-900'}`}>
                    {isLive ? '진행 중' : '오픈 예정'}
                  </span>
                </div>
                <div className="space-y-3 p-4">
                  <p className="text-xs text-stone-500">{categoryName(event.category)}{event.venue && ` · ${event.venue}`}</p>
                  <h3 className="min-h-12 text-base font-extrabold leading-6 tracking-tight">{event.title}</h3>
                  <p className="flex items-center gap-1.5 text-sm font-bold">
                    <CalendarDays size={15} aria-hidden="true" />
                    {/* 진행 중이면 이미 지난 오픈 시각 대신 판매 종료 시각을 보인다 (목록 정렬 기준과 같다) */}
                    <span className="font-medium text-stone-500">{isLive ? '판매 종료' : '티켓 오픈'}</span>
                    {dateFormat.format(new Date(isLive ? event.closesAt : event.opensAt))}
                  </p>
                  <div className="flex items-center justify-between gap-3 border-t border-stone-100 pt-3">
                    <span className="text-sm font-bold">{priceLabel(event)}</span>
                    <button type="button" onClick={() => onOpen(event.id)}
                      className="flex cursor-pointer items-center gap-1 rounded-lg bg-stone-900 px-3 py-2 text-xs font-bold text-white hover:bg-stone-700">
                      티켓팅 보기 <ArrowRight size={14} />
                    </button>
                  </div>
                </div>
              </article>
            ))}
          </div>
        )}
      </section>
    );
  }

  return (
    <div className="space-y-8 pb-10">
      <h1 className="text-2xl font-black tracking-tight">티켓팅</h1>

      <section aria-label="티켓팅 검색과 날짜 선택" className="space-y-5 rounded-2xl border border-stone-200 bg-white p-4 sm:p-5">
        <div className="flex flex-col gap-3 sm:flex-row">
          <label className="flex min-w-0 flex-1 items-center gap-2 rounded-xl border border-stone-300 px-3 focus-within:outline-2 focus-within:outline-amber-600">
            <Search size={18} className="shrink-0 text-stone-400" />
            <input aria-label="티켓팅 검색" type="search" placeholder="행사명, 장소, 카테고리 검색" value={query}
              onChange={event => setQuery(event.target.value)}
              className="min-w-0 flex-1 bg-transparent py-3 text-sm outline-none" />
          </label>
          <label className="flex items-center gap-2 rounded-xl border border-stone-300 px-3 text-sm">
            <CalendarDays size={18} className="text-stone-400" />
            <span className="whitespace-nowrap text-stone-500">오픈 날짜</span>
            <input type="date" aria-label="티켓 오픈 날짜" value={date} onChange={event => setDate(event.target.value)}
              className="min-w-0 flex-1 bg-transparent py-3" />
          </label>
        </div>
        <div className="flex items-center gap-2">
          <button type="button" aria-label="이전 주" onClick={() => setWeekOffset(value => value - 1)}
            className="shrink-0 cursor-pointer rounded-lg p-1.5 hover:bg-stone-100"><ChevronLeft size={18} /></button>
          <div className="grid min-w-0 flex-1 grid-cols-7 gap-1.5">
            {days.map(day => {
              const key = dayFormat.format(day);
              return (
                <button type="button" key={key} aria-pressed={date === key} onClick={() => setDate(date === key ? '' : key)}
                  className={`flex cursor-pointer flex-col items-center gap-1 rounded-xl border py-3 text-xs transition-colors ${date === key ? 'border-stone-900 bg-stone-900 text-white' : 'border-stone-100 bg-stone-50 hover:border-stone-400'}`}>
                  <span className="text-[10px] sm:text-xs">{key === today ? '오늘' : weekday.format(day)}</span>
                  <span className="font-bold">{shortDate.format(day)}</span>
                </button>
              );
            })}
          </div>
          <button type="button" aria-label="다음 주" onClick={() => setWeekOffset(value => value + 1)}
            className="shrink-0 cursor-pointer rounded-lg p-1.5 hover:bg-stone-100"><ChevronRight size={18} /></button>
        </div>
      </section>

      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-stone-200 pb-4">
        <div className="flex flex-wrap gap-2" aria-label="티켓팅 상태">
          {(Object.keys(filterLabels) as Filter[]).map(key => (
            <button type="button" key={key} aria-pressed={filter === key} onClick={() => setFilter(key)}
              className={`cursor-pointer rounded-full border px-4 py-2 text-sm font-bold ${filter === key ? 'border-stone-900 bg-stone-900 text-white' : 'border-stone-200 bg-white hover:border-stone-400'}`}>
              {filterLabels[key]}
            </button>
          ))}
        </div>
        <button type="button" className="cursor-pointer text-xs text-stone-500 underline underline-offset-4"
          onClick={() => { setFilter('all'); setQuery(''); setDate(''); setWeekOffset(0); }}>필터 초기화</button>
      </div>
      {loadError ? <div role="alert" className="flex items-center gap-3 text-sm text-stone-700">
        {loadError}
        <button type="button" onClick={() => setReload(value => value + 1)} className="cursor-pointer underline">다시 시도</button>
      </div> : events === null ? <p role="status" className="text-sm text-stone-500">티켓팅 불러오는 중…</p> : <>
        <p role="status" className="text-sm text-stone-500">
          {date ? date + ' 오픈 · ' : ''}총 {visibleCount}개의 티켓팅
        </p>
        {filter !== 'upcoming' && renderSection('지금 진행 중인 티켓팅', liveMatches, true)}
        {filter !== 'live' && renderSection('곧 오픈하는 티켓팅', upcomingMatches, false)}
      </>}
    </div>
  );
}
