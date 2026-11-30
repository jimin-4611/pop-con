import { apiFetch } from './http';

/** [H-01] 티켓북, [H-02] 관람 메모·별점, [H-04] 연말 결산. 시각은 서버(Asia/Seoul) LocalDateTime 문자열 */

export type EventCategoryCode = 'PERFORMANCE' | 'MOVIE' | 'EXHIBITION' | 'POPUP' | 'COLLAB_CAFE' | 'FESTIVAL';

export const CATEGORY_LABEL: Record<string, string> = {
  PERFORMANCE: '공연',
  MOVIE: '영화',
  EXHIBITION: '전시',
  POPUP: '팝업스토어',
  COLLAB_CAFE: '콜라보카페',
  FESTIVAL: '축제',
};

/** 결산 구성비 막대 색 (파스텔 단색) */
export const CATEGORY_COLOR: Record<string, string> = {
  PERFORMANCE: '#ddd6fe',
  MOVIE: '#bae6fd',
  EXHIBITION: '#bbf7d0',
  POPUP: '#fbcfe8',
  COLLAB_CAFE: '#fed7aa',
  FESTIVAL: '#fef08a',
};

export interface TicketbookEntry {
  eventId: number;
  title: string;
  category: EventCategoryCode | string;
  genreName: string | null;
  posterUrl: string | null;
  venueName: string | null;
  regionName: string | null;
  showStartsAt: string;
  ticketCount: number;
  seatNames: string | null;
  totalPrice: number;
  /** VIEWED: 입장했거나 공연이 끝남 / UPCOMING: 관람 예정 */
  status: 'VIEWED' | 'UPCOMING';
  checkedIn: boolean;
  viewedAt: string;
  rating: number | null;
  memo: string | null;
  /** 메모·별점을 남길 수 있으면 true */
  recordEditable: boolean;
  /** [P][T] 회차로 나눠 파는 행사의 회차 번호 (단일 공연은 null) */
  roundNo: number | null;
}

export interface TicketbookPage {
  year: number;
  years: number[];
  viewedCount: number;
  upcomingCount: number;
  entries: TicketbookEntry[];
}

export function fetchTicketbook(year: number, signal?: AbortSignal): Promise<TicketbookPage> {
  return apiFetch<TicketbookPage>(`/api/my/ticketbook?year=${year}`, { signal });
}

export function saveViewingRecord(eventId: number, rating: number | null, memo: string | null): Promise<TicketbookEntry> {
  return apiFetch<TicketbookEntry>(`/api/my/ticketbook/${eventId}/record`, {
    method: 'PUT',
    body: JSON.stringify({ rating, memo }),
  });
}

export interface RecapShare { name: string; count: number; percent: number }
export interface RecapPlace { name: string; count: number }
export interface RecapHighlight { eventId: number; title: string; date: string }

export interface RecapStats {
  year: number;
  viewCount: number;
  ticketCount: number;
  totalSpent: number;
  categories: RecapShare[];
  topVenues: RecapPlace[];
  topRegions: RecapPlace[];
  /** 1~12월 관람 수 */
  monthly: number[];
  busiestMonth: number | null;
  firstView: RecapHighlight | null;
  lastView: RecapHighlight | null;
  ratedCount: number;
  averageRating: number | null;
  topCategory: string | null;
  persona: string;
  generatedAt: string;
}

export function fetchRecap(year: number, signal?: AbortSignal): Promise<RecapStats> {
  return apiFetch<RecapStats>(`/api/my/recap/${year}`, { signal });
}
