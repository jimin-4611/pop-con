import { useEffect, useState } from 'react';
import { ArrowRight, CalendarDays, ChevronLeft, ChevronRight, Clock3, Search } from 'lucide-react';
import { fetchTicketing, type GeneralEntryEvent, type TicketingEvent } from '../api/ticketing';

/** 목록 한 칸. entry = [P] 인원 예약(입장권) 행사 (id = 행사 ID, 행사 상세에서 예매) */
type ListItem = TicketingEvent & { entry?: boolean };

function entryItem(e: GeneralEntryEvent): ListItem {
  return {
    id: e.eventId, title: e.title, category: e.category, venue: e.venue, address: e.address, description: null,
    opensAt: e.opensAt, closesAt: e.closesAt, imageUrl: e.imageUrl, minPrice: e.minPrice, maxPrice: e.maxPrice,
    maxPerMember: e.maxPerMember, startDate: e.startDate, endDate: e.endDate, ended: false,
    eventId: e.eventId, headEventId: e.eventId, roundCount: 1, roundNo: null, showStartsAt: null, entry: true,
  };
}
import { categoryName, priceLabel } from './ticketingDisplay';

type Filter = 'all' | 'live' | 'upcoming' | 'wishlist';
const dayFormat = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' });
const dateFormat = new Intl.DateTimeFormat('ko-KR', {
  month: 'long', day: 'numeric', weekday: 'short', hour: '2-digit', minute: '2-digit',
  hour12: false, timeZone: 'Asia/Seoul',
});
const shortDate = new Intl.DateTimeFormat('ko-KR', {
  month: 'numeric', day: 'numeric', timeZone: 'Asia/Seoul',
});
const weekday = new Intl.DateTimeFormat('ko-KR', { weekday: 'short', timeZone: 'Asia/Seoul' });
const filterLabels: Record<Filter, string> = { all: '전체 티켓팅', live: '진행 중', upcoming: '오픈 예정', wishlist: '찜 목록' };
const dayMilliseconds = 86_400_000;
/**
 * wishlistEventIds: 찜한 행사 ID (대표 행사 기준). '찜 목록' 칸은 이 행사들의 티켓팅만 보여 준다.
 * signedIn이 false면 '찜 목록'에서 로그인을 안내한다.
 */
export function TicketingView({ kind = 'ticketing', onOpen, onOpenEntry, wishlistEventIds = [], signedIn = false, onLogin }: {
  /** 'ticketing' = 티켓팅(대기실 행사), 'general' = [P] 일반예매(대기실 없는 좌석 행사 + 인원 예약) */
  kind?: 'ticketing' | 'general';
  /** 좌석 행사: 티켓팅 상세(티켓팅 ID) */
  onOpen: (id: number) => void;
  /** [P] 인원 예약 행사: 행사 상세(행사 ID) */
  onOpenEntry?: (eventId: number) => void;
  wishlistEventIds?: number[];
  signedIn?: boolean;
  onLogin?: () => void;
}) {
  const word = kind === 'general' ? '일반예매' : '티켓팅';
  const [events, setEvents] = useState<ListItem[] | null>(null);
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
    setEvents(null);
    fetchTicketing(controller.signal, kind).then(({ events, entries, serverNow }) => {
      if (controller.signal.aborted) return;
      const start = performance.now();
      const base = Date.parse(serverNow);
      setNow(base);
      setEvents([...events, ...(entries ?? []).map(entryItem)]);
      timer = setInterval(() => setNow(base + performance.now() - start), 30_000);
    }).catch(error => {
      if (!controller.signal.aborted) {
        setLoadError(error instanceof Error ? error.message : `${word}을 불러오지 못했어요.`);
      }
    });
    return () => {
      controller.abort();
      clearInterval(timer);
    };
  }, [reload, kind]);

  const today = dayFormat.format(new Date(now));
  const weekStart = new Date(today + 'T00:00:00+09:00').getTime() + weekOffset * 7 * dayMilliseconds;
  const days = Array.from({ length: 7 }, (_, index) => new Date(weekStart + index * dayMilliseconds));
  const live = (events ?? []).filter(event => Date.parse(event.opensAt) <= now && now < Date.parse(event.closesAt));
  const upcoming = (events ?? []).filter(event => now < Date.parse(event.opensAt));
  const search = query.trim().toLocaleLowerCase('ko-KR');
  function matches(event: ListItem) {
    return (!date || dayFormat.format(new Date(event.opensAt)) === date)
      && (!search || [event.title, categoryName(event.category), event.venue].join(' ').toLocaleLowerCase('ko-KR').includes(search));
  }
  const liveMatches = live.filter(matches).sort((a, b) => a.closesAt.localeCompare(b.closesAt));
  const upcomingMatches = upcoming.filter(matches).sort((a, b) => a.opensAt.localeCompare(b.opensAt));
  // [찜 목록] 진행 중·오픈 예정 중 찜한 행사의 티켓팅 (회차가 여럿이면 대표 행사 기준)
  const wished = new Set(wishlistEventIds);
  const wishMatches = [...liveMatches, ...upcomingMatches].filter(event => wished.has(event.headEventId) || wished.has(event.eventId));
  const visibleCount = filter === 'wishlist' ? wishMatches.length
    : (filter === 'upcoming' ? 0 : liveMatches.length) + (filter === 'live' ? 0 : upcomingMatches.length);

  function renderSection(title: string, list: ListItem[], isLive: boolean, emptyText?: string) {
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
            {emptyText ?? `조건에 맞는 ${isLive ? '진행 중인' : '오픈 예정'} ${word}이 없어요.`}
          </p>
        ) : (
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {list.map(event => {
              const eventLive = Date.parse(event.opensAt) <= now;
              return (
              <article key={`${event.entry ? 'e' : 't'}${event.id}`} className="overflow-hidden rounded-2xl border border-stone-200 bg-white">
                <div className="relative aspect-[16/10] overflow-hidden bg-stone-100">
                  {event.imageUrl && <img src={event.imageUrl} alt="" loading="lazy"
                    referrerPolicy="no-referrer" className="size-full object-cover" />}
                  <span className={`absolute left-3 top-3 rounded-md px-2.5 py-1 text-xs font-bold ${eventLive ? 'bg-rose-600 text-white' : 'bg-amber-200 text-stone-900'}`}>
                    {eventLive ? '진행 중' : '오픈 예정'}
                  </span>
                  {kind === 'general' && (
                    <span className="absolute right-3 top-3 rounded-md bg-white/90 px-2.5 py-1 text-xs font-bold text-stone-800">
                      {event.entry ? '인원 예약' : '좌석 지정'}
                    </span>
                  )}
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
                  {/* [P][T] 예매 시작·종료 */}
                  <dl className="grid grid-cols-[auto_1fr] gap-x-2 gap-y-1 text-sm">
                    <dt className="flex items-center gap-1 text-stone-500"><CalendarDays size={14} aria-hidden="true" />예매 시작</dt>
                    <dd className="font-bold tabular-nums">{dateFormat.format(new Date(event.opensAt))}</dd>
                    <dt className="flex items-center gap-1 text-stone-500"><Clock3 size={14} aria-hidden="true" />예매 종료</dt>
                    <dd className="font-bold tabular-nums">{dateFormat.format(new Date(event.closesAt))}</dd>
                  </dl>
                  <div className="flex items-center justify-between gap-3 border-t border-stone-100 pt-3">
                    <span className="text-sm font-bold">{priceLabel(event)}</span>
                    <button type="button" onClick={() => (event.entry ? onOpenEntry?.(event.id) : onOpen(event.id))}
                      className="flex cursor-pointer items-center gap-1 rounded-lg bg-stone-900 px-3 py-2 text-xs font-bold text-white hover:bg-stone-700">
                      {word} 보기 <ArrowRight size={14} />
                    </button>
                  </div>
                </div>
              </article>
              );
            })}
          </div>
        )}
      </section>
    );
  }

  return (
    <div className="space-y-8 pb-10">
      <h1 className="text-2xl font-black tracking-tight">{word}</h1>
      {kind === 'general' && (
        <p className="-mt-6 text-sm text-stone-500">대기실 없이 바로 예매하는 행사예요. 좌석 지정은 좌석을 고르고, 인원 예약은 행사 상세에서 회차를 골라 예매해요.</p>
      )}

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
          {date ? date + ' 오픈 · ' : ''}총 {visibleCount}개의 {word}
        </p>
        {filter === 'wishlist' ? (
          signedIn ? renderSection(`찜한 ${word}`, wishMatches, false, `찜한 행사 중 진행 중이거나 오픈 예정인 ${word}이 없어요.`)
            : <p className="rounded-2xl border border-dashed border-stone-300 p-8 text-center text-sm text-stone-500">
              로그인하면 찜한 행사의 티켓팅을 볼 수 있어요.{' '}
              {onLogin && <button type="button" onClick={onLogin} className="cursor-pointer font-bold underline">로그인</button>}
            </p>
        ) : <>
          {filter !== 'upcoming' && renderSection(`지금 진행 중인 ${word}`, liveMatches, true)}
          {filter !== 'live' && renderSection(`곧 오픈하는 ${word}`, upcomingMatches, false)}
        </>}
      </>}
    </div>
  );
}
