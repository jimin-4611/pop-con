import { apiFetch } from './http';
import { fetchPages } from '../utils/pages';
import { CultureEvent, EventCategory, HeroBannerItem } from '../types';

/** 서버 /api/events 카드 응답 (EventSummaryResponse) */
export interface EventSummaryDto {
  id: number;
  title: string;
  category: string | null;
  categoryLabel: string | null;
  genreName: string | null;
  saleType: string | null;
  posterUrl: string | null;
  startDate: string;
  endDate: string;
  periodLabel: string;
  minPrice: number | null;
  maxPrice: number | null;
  priceLabel: string | null;
  venueName: string | null;
  venueAddress: string | null;
  lat: number | null;
  lng: number | null;
  sidoName: string | null;
  sigunguName: string | null;
  viewCount: number;
  wishCount: number;
  badge: string | null;
  /** [P][T] 예매 시작·종료 'YYYY-MM-DDTHH:mm:ss' (한국 시간). 예매가 없는 행사는 null */
  bookingOpensAt: string | null;
  bookingClosesAt: string | null;
}

/** 서버 /api/events/{id} 상세 응답 (EventDetailResponse) */
export interface EventDetailDto extends Omit<EventSummaryDto, 'venueName' | 'venueAddress' | 'lat' | 'lng' | 'sidoName' | 'sigunguName'> {
  saleTypeLabel: string;
  source: string | null;
  description: string | null;
  ageRating: string | null;
  runningMinutes: number | null;
  organizerName: string | null;
  sourceUrl: string | null;
  venue: { name: string; address: string | null; lat: number | null; lng: number | null } | null;
  regionLabel: string | null;
  operatingHours: { dayOfWeek: number; dayLabel: string; openTime: string | null; closeTime: string | null }[];
  links: { provider: string; url: string }[];
  tags: string[];
  /** [P][C-10] 주최 측 행사 공지 (없으면 null) */
  notice: string | null;
}

interface PageDto<T> {
  content: T[];
  totalCount: number;
  page: number;
  size: number;
  totalPages: number;
}

export interface RegionCountDto {
  regionCode: string;
  name: string;
  eventCount: number;
}

const PAGE_SIZE = 60; // 서버 PageRequest.MAX_SIZE

/**
 * 진행 중·예정 행사 전체. 화면들이 목록을 브라우저에서 거르므로 한 번에 모두 받는다.
 * 나머지 페이지는 동시에 몇 개씩만 받고, 끝내 못 받은 페이지는 빼고 보여 준다 (첫 페이지가 실패하면 오류).
 * TODO(확인 필요): 행사가 수천 건으로 늘면 둘러보기 목록·검색·지역 필터를 서버 페이징(page, size)으로 옮긴다.
 */
export async function fetchAllEvents(signal?: AbortSignal): Promise<CultureEvent[]> {
  const pageUrl = (page: number) => `/api/events?sort=popular&size=${PAGE_SIZE}&page=${page}`;
  const first = await apiFetch<PageDto<EventSummaryDto>>(pageUrl(1), { signal });
  const rest = await fetchPages(2, first.totalPages,
    async page => (await apiFetch<PageDto<EventSummaryDto>>(pageUrl(page), { signal })).content, { signal });
  if (rest.failedPages.length > 0) console.warn('행사 목록 일부 페이지를 받지 못했어요.', rest.failedPages);
  const all = [...first.content, ...rest.items];
  return all.map((dto, index) => toCultureEvent(dto, index < 10 ? index + 1 : undefined));
}

export async function fetchPopularEvents(signal?: AbortSignal): Promise<CultureEvent[]> {
  const list = await apiFetch<EventSummaryDto[]>('/api/events/popular', { signal });
  return list.map((dto) => toCultureEvent(dto));
}

/**
 * [C-04] 캘린더: 그 달(month = yyyy-MM)과 기간이 겹치는 행사. 시작일 오름차순.
 * category는 서버 코드(PERFORMANCE 등). 없으면 전체.
 */
export async function fetchCalendarEvents(
  month: string,
  category?: Exclude<EventCategory, 'all'>,
  signal?: AbortSignal,
): Promise<CultureEvent[]> {
  const params = new URLSearchParams({ month });
  if (category) params.set('category', category.toUpperCase());
  const list = await apiFetch<EventSummaryDto[]>(`/api/events/calendar?${params}`, { signal });
  return list.map((dto) => toCultureEvent(dto));
}

/** [S] 자연어 검색이 풀어낸 조건 */
export interface AiSearchFilters {
  category: string | null;
  categoryLabel: string | null;
  keyword: string | null;
  sidoCode: string | null;
  sidoName: string | null;
  sigunguCode: string | null;
  sigunguName: string | null;
  /** 지역 코드가 없는 지역(부산 등)의 주소 검색어 */
  region: string | null;
  dateFrom: string | null;
  dateTo: string | null;
  maxPrice: number | null;
  sort: string;
}

export interface AiSearchResult {
  query: string;
  /** false면 AI 없이 질문 전체를 키워드로 검색한 결과 */
  aiApplied: boolean;
  /** true면 행사 검색이 아닌 질문이라 검색하지 않았다 */
  offTopic: boolean;
  summary: string | null;
  /** 조건을 그대로 적용하지 못했을 때의 안내 */
  notice: string | null;
  filters: AiSearchFilters;
  totalCount: number;
  events: CultureEvent[];
}

/** [S] 자연어 검색. 질문을 서버가 검색 조건으로 풀어 맞는 행사를 돌려준다 */
export async function aiSearchEvents(q: string, previous?: string, signal?: AbortSignal): Promise<AiSearchResult> {
  const params = new URLSearchParams({ q, size: String(PAGE_SIZE) });
  if (previous) params.set('prev', previous);
  const res = await apiFetch<{
    query: string;
    aiApplied: boolean;
    offTopic: boolean;
    summary: string | null;
    notice: string | null;
    filters: AiSearchFilters;
    result: PageDto<EventSummaryDto>;
  }>(`/api/events/ai-search?${params}`, { signal });
  return {
    query: res.query,
    aiApplied: res.aiApplied,
    offTopic: res.offTopic,
    summary: res.summary,
    notice: res.notice,
    filters: res.filters,
    totalCount: res.result.totalCount,
    events: res.result.content.map((dto) => toCultureEvent(dto)),
  };
}

/**
 * [S] AI 대화 검색에서 조건 칩을 빼거나 정렬을 바꿀 때: AI를 다시 부르지 않고 조건 그대로 목록 검색
 */
export async function searchEventsByFilters(
  f: AiSearchFilters,
  signal?: AbortSignal,
): Promise<{ totalCount: number; events: CultureEvent[] }> {
  const params = new URLSearchParams({ size: String(PAGE_SIZE), sort: f.sort.toLowerCase() });
  const optional: [string, string | number | null][] = [
    ['category', f.category],
    ['keyword', f.keyword],
    ['sido', f.sidoCode],
    ['sigungu', f.sigunguCode],
    ['region', f.region],
    ['dateFrom', f.dateFrom],
    ['dateTo', f.dateTo],
    ['maxPrice', f.maxPrice],
  ];
  for (const [key, value] of optional) {
    if (value !== null && value !== '') params.set(key, String(value));
  }
  const page = await apiFetch<PageDto<EventSummaryDto>>(`/api/events?${params}`, { signal });
  return { totalCount: page.totalCount, events: page.content.map((dto) => toCultureEvent(dto)) };
}

export function fetchEventDetail(id: number, signal?: AbortSignal): Promise<EventDetailDto> {
  return apiFetch<EventDetailDto>(`/api/events/${id}`, { signal });
}

export function fetchSidoRegions(signal?: AbortSignal): Promise<RegionCountDto[]> {
  return apiFetch<RegionCountDto[]>('/api/regions', { signal });
}

const CATEGORY_MAP: Record<string, Exclude<EventCategory, 'all'>> = {
  PERFORMANCE: 'performance',
  MOVIE: 'movie',
  EXHIBITION: 'exhibition',
  POPUP: 'popup',
  COLLAB_CAFE: 'collab_cafe',
  FESTIVAL: 'festival',
};

const SALE_TYPE_MAP: Record<string, CultureEvent['bookingType']> = {
  SEAT: 'seat',
  ENTRY: 'slot',
  INFO: 'info',
};

/** 서버 상태 배지 색: 진행 중(초록) / 마감 임박(빨강) / 오픈 전(파랑) */
export function badgeColors(badge: string | null | undefined): { bg: string; text: string } {
  if (!badge) return { bg: '#f5f5f4', text: '#57534e' };
  if (badge.includes('마감')) return { bg: '#fee2e2', text: '#b91c1c' };
  if (badge === '진행 중') return { bg: '#dcfce7', text: '#166534' };
  if (badge.startsWith('D-')) return { bg: '#dbeafe', text: '#1e40af' };
  return { bg: '#f5f5f4', text: '#57534e' };
}

function compact(n: number): string {
  if (n >= 10000) return (n / 10000).toFixed(1).replace(/\.0$/, '') + '만';
  if (n >= 1000) return (n / 1000).toFixed(1).replace(/\.0$/, '') + 'k';
  return String(n);
}

export function toCultureEvent(dto: EventSummaryDto, ranking?: number): CultureEvent {
  const colors = badgeColors(dto.badge);
  const category = (dto.category && CATEGORY_MAP[dto.category]) || 'performance';
  return {
    id: dto.id,
    ranking,
    title: dto.title,
    category,
    categoryName: dto.categoryLabel ?? '',
    genreName: dto.genreName ?? undefined,
    location: dto.sigunguName ?? dto.sidoName ?? '',
    spot: dto.venueName ?? '',
    venueAddress: dto.venueAddress ?? undefined,
    lat: dto.lat ?? undefined,
    lng: dto.lng ?? undefined,
    date: dto.periodLabel,
    startDate: dto.startDate,
    endDate: dto.endDate,
    price: dto.priceLabel ?? undefined,
    priceNum: dto.maxPrice ?? dto.minPrice ?? undefined,
    dDay: dto.badge ?? '',
    dDayBg: colors.bg,
    dDayText: colors.text,
    imageUrl: dto.posterUrl ?? undefined,
    bookingType: (dto.saleType && SALE_TYPE_MAP[dto.saleType]) || 'info',
    hasSeating: dto.saleType === 'SEAT',
    likes: compact(dto.wishCount),
    viewCount: compact(dto.viewCount),
    tags: dto.genreName ? [dto.genreName] : [],
    bookingOpensAt: dto.bookingOpensAt ?? undefined,
    bookingClosesAt: dto.bookingClosesAt ?? undefined,
  };
}

/** 예매 시작·종료를 '12.01(월) 10:00 ~ 12.04(목) 15:50'처럼. 없으면 null */
export function formatBookingPeriod(opensAt?: string | null, closesAt?: string | null): string | null {
  if (!opensAt || !closesAt) return null;
  const fmt = (value: string) => {
    const d = new Date(value.length === 16 ? `${value}:00` : value);
    if (Number.isNaN(d.getTime())) return value.replace('T', ' ').slice(0, 16);
    const day = '일월화수목금토'[d.getDay()];
    const two = (n: number) => String(n).padStart(2, '0');
    return `${two(d.getMonth() + 1)}.${two(d.getDate())}(${day}) ${two(d.getHours())}:${two(d.getMinutes())}`;
  };
  return `${fmt(opensAt)} ~ ${fmt(closesAt)}`;
}

export function toHeroBanner(ev: CultureEvent): HeroBannerItem {
  return {
    id: ev.id,
    category: ev.category === 'all' ? 'performance' : ev.category,
    tag: ev.categoryName,
    title: ev.title,
    spot: ev.spot,
    period: ev.date,
    dDay: ev.dDay,
    imageUrl: ev.imageUrl,
  };
}
