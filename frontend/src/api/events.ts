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

export interface PageDto<T> {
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

export const PAGE_SIZE = 60; // 서버 PageRequest.MAX_SIZE

/** 둘러보기 목록 정렬: 인기순(조회수) / 마감임박순 / 최신순(시작일 늦은 순). 서버 EventSearchCondition.Sort와 같다 */
export type EventSort = 'popular' | 'ending' | 'latest';

export interface EventPageQuery {
  /** 화면 카테고리 id ('all'이면 전체) */
  category?: string;
  /** 제목·주최·장소 이름 검색어 (서버 keyword) */
  keyword?: string;
  sort?: EventSort;
  page: number;
  size: number;
}

export interface EventPage {
  events: CultureEvent[];
  totalCount: number;
  page: number;
  totalPages: number;
}

/** 행사 목록 한 페이지 (서버 페이징 GET /api/events). 둘러보기·검색 화면은 보이는 페이지만 받는다 */
export async function fetchEventPage(query: EventPageQuery, signal?: AbortSignal): Promise<EventPage> {
  const params = new URLSearchParams({
    sort: query.sort ?? 'popular',
    page: String(query.page),
    size: String(Math.min(query.size, PAGE_SIZE)),
  });
  if (query.category && query.category !== 'all') params.set('category', query.category.toUpperCase());
  const keyword = query.keyword?.trim();
  if (keyword) params.set('keyword', keyword);
  const page = await apiFetch<PageDto<EventSummaryDto>>(`/api/events?${params}`, { signal });
  return {
    events: page.content.map((dto) => toCultureEvent(dto)),
    totalCount: page.totalCount,
    page: page.page,
    totalPages: Math.max(1, page.totalPages),
  };
}

/**
 * 진행 중·예정 행사 전체 (인기순). 지도 탐색 화면만 쓴다: 반경 안의 행사를 브라우저에서 고르는데 서버에 위치 검색이 없어서다.
 * 첫 화면에서는 받지 않고 지도 탭을 열 때 한 번 받는다.
 * 나머지 페이지는 동시에 몇 개씩만 받고, 끝내 못 받은 페이지는 빼고 보여 준다 (첫 페이지가 실패하면 오류).
 * [BBF-7] 페이지는 최신순(시작일·ID, 조회수와 무관한 순서)으로 받는다. 인기순(조회수)으로 받으면 받는 사이
 * 조회수가 바뀌어 행사가 페이지 사이를 옮겨 다니며 겹치거나 빠졌다. 인기순 정렬은 다 받은 뒤 여기서 한다.
 * TODO(확인 필요): 행사가 더 늘면 서버에 위치(범위) 검색 API를 두고 지도도 필요한 범위만 받는다.
 */
export async function fetchAllEvents(signal?: AbortSignal): Promise<CultureEvent[]> {
  const pageUrl = (page: number) => `/api/events?sort=latest&size=${PAGE_SIZE}&page=${page}`;
  const first = await apiFetch<PageDto<EventSummaryDto>>(pageUrl(1), { signal });
  const rest = await fetchPages(2, first.totalPages,
    async page => (await apiFetch<PageDto<EventSummaryDto>>(pageUrl(page), { signal })).content, { signal });
  if (rest.failedPages.length > 0) console.warn('행사 목록 일부 페이지를 받지 못했어요.', rest.failedPages);
  // 받는 사이 새 행사가 등록되면 한 줄씩 밀려 같은 행사가 두 페이지에 걸칠 수 있다. 먼저 나온 것만 남긴다
  const seen = new Set<number>();
  const all = [...first.content, ...rest.items].filter(dto => !seen.has(dto.id) && seen.add(dto.id));
  // 서버 인기순과 같은 순서 (조회수 내림차순, 같으면 ID 내림차순)
  all.sort((a, b) => b.viewCount - a.viewCount || b.id - a.id);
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

/** [S] AI 어시스턴트가 행사 찾기 질문을 풀어낸 조건 */
export interface AiSearchFilters {
  category: string | null;
  categoryLabel: string | null;
  keyword: string | null;
  /** 소개 태그 검색어 (# 없이) */
  tag: string | null;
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

/**
 * [S] AI 어시스턴트에서 조건 칩을 빼거나 정렬을 바꿀 때: AI를 다시 부르지 않고 조건 그대로 목록 검색
 */
export async function searchEventsByFilters(
  f: AiSearchFilters,
  signal?: AbortSignal,
): Promise<{ totalCount: number; events: CultureEvent[] }> {
  const params = new URLSearchParams({ size: String(PAGE_SIZE), sort: f.sort.toLowerCase() });
  const optional: [string, string | number | null][] = [
    ['category', f.category],
    ['keyword', f.keyword],
    ['tag', f.tag],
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

/**
 * 앱이 주소(event=)나 다른 화면의 링크로 먼저 받아 둔 상세. 상세 화면이 같은 상세를 한 번 더 받지 않게
 * (서버는 상세를 받을 때마다 조회수를 올린다) 다음 fetchEventDetail 한 번에만 넘겨준다.
 */
const handedOverDetails = new Map<number, EventDetailDto>();

export function fetchEventDetail(id: number, signal?: AbortSignal): Promise<EventDetailDto> {
  const handed = handedOverDetails.get(id);
  if (handed) {
    handedOverDetails.delete(id);
    return Promise.resolve(handed);
  }
  return apiFetch<EventDetailDto>(`/api/events/${id}`, { signal });
}

/**
 * 목록에 없는 행사를 id로 열 때: 상세를 받아 카드 모양으로 바꾼다. 받은 상세는 상세 화면에 넘긴다.
 * 없거나 공개되지 않은 행사면 서버 404(ApiError)를 그대로 던진다.
 */
export async function fetchEventForOpen(id: number, signal?: AbortSignal): Promise<CultureEvent> {
  const detail = await apiFetch<EventDetailDto>(`/api/events/${id}`, { signal });
  handedOverDetails.set(id, detail);
  return detailToCultureEvent(detail);
}

export function detailToCultureEvent(dto: EventDetailDto): CultureEvent {
  return toCultureEvent({
    ...dto,
    venueName: dto.venue?.name ?? null,
    venueAddress: dto.venue?.address ?? null,
    lat: dto.venue?.lat ?? null,
    lng: dto.venue?.lng ?? null,
    sidoName: null,
    sigunguName: null,
  });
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

/**
 * 예매 시작·종료를 '12.01(월) 10:00 ~ 12.04(목) 15:50'처럼. 없으면 null.
 * 시작·종료 연도가 다르거나 올해가 아니면 연도를 붙인다 ('2025.01.01(수) 10:00 ~ 2027.01.19(화) 10:00').
 * now: 올해를 정하는 기준 (기본 지금)
 */
export function formatBookingPeriod(opensAt?: string | null, closesAt?: string | null, now: Date = new Date()): string | null {
  if (!opensAt || !closesAt) return null;
  const parse = (value: string) => new Date(value.length === 16 ? `${value}:00` : value);
  const opens = parse(opensAt);
  const closes = parse(closesAt);
  const valid = !Number.isNaN(opens.getTime()) && !Number.isNaN(closes.getTime());
  const withYear = valid && (opens.getFullYear() !== closes.getFullYear() || opens.getFullYear() !== now.getFullYear());
  const fmt = (d: Date, raw: string) => {
    if (Number.isNaN(d.getTime())) return raw.replace('T', ' ').slice(0, 16);
    const day = '일월화수목금토'[d.getDay()];
    const two = (n: number) => String(n).padStart(2, '0');
    const year = withYear ? `${d.getFullYear()}.` : '';
    return `${year}${two(d.getMonth() + 1)}.${two(d.getDate())}(${day}) ${two(d.getHours())}:${two(d.getMinutes())}`;
  };
  return `${fmt(opens, opensAt)} ~ ${fmt(closes, closesAt)}`;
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
