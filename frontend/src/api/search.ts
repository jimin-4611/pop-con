import { apiFetch } from './http';
import { EventSummaryDto, toCultureEvent } from './events';
import { CultureEvent } from '../types';

/**
 * [S] 통합 검색 (GET /api/events/search). 서버가 Elasticsearch(nori)로 찾고, 엔진이 꺼져 있으면 MySQL 검색으로 대신한다.
 * 로그인 회원은 첫 페이지 검색어가 최근 검색어(/api/my/search-history)에 저장된다.
 */

/** 서버 하이라이트 표시 글자 (HTML이 아니다): U+E000 ~ U+E001 사이가 검색어에 맞은 부분 */
export const HIGHLIGHT_START = '';
export const HIGHLIGHT_END = '';

export interface SearchResult {
  query: string | null;
  engine: 'ELASTICSEARCH' | 'MYSQL';
  totalCount: number;
  page: number;
  totalPages: number;
  events: CultureEvent[];
  /** 행사 ID → 하이라이트 표시 글자를 넣은 제목 */
  highlights: Record<string, string>;
}

export interface SearchHistoryItem {
  historyId: number;
  keyword: string;
  searchedAt: string;
}

export async function searchEvents(
  q: string,
  options: { category?: string; page?: number; size?: number; save?: boolean; signal?: AbortSignal } = {},
): Promise<SearchResult> {
  const params = new URLSearchParams({ q, page: String(options.page ?? 1), size: String(options.size ?? 24) });
  if (options.category && options.category !== 'all') params.set('category', options.category.toUpperCase());
  // 엔터·추천 검색어로 검색했을 때만 최근 검색어에 남긴다 (입력 중 자동 검색은 남기지 않음)
  if (options.save) params.set('save', 'true');
  const res = await apiFetch<{
    query: string | null;
    engine: 'ELASTICSEARCH' | 'MYSQL';
    result: { content: EventSummaryDto[]; totalCount: number; page: number; totalPages: number };
    highlights: Record<string, string>;
  }>(`/api/events/search?${params}`, { signal: options.signal });
  return {
    query: res.query,
    engine: res.engine,
    totalCount: res.result.totalCount,
    page: res.result.page,
    totalPages: res.result.totalPages,
    events: res.result.content.map((dto) => toCultureEvent(dto)),
    highlights: res.highlights ?? {},
  };
}

export function fetchSearchHistory(signal?: AbortSignal): Promise<SearchHistoryItem[]> {
  return apiFetch<SearchHistoryItem[]>('/api/my/search-history', { signal });
}

export function deleteSearchHistory(historyId: number): Promise<void> {
  return apiFetch<void>(`/api/my/search-history/${historyId}`, { method: 'DELETE' });
}

export function clearSearchHistory(): Promise<void> {
  return apiFetch<void>('/api/my/search-history', { method: 'DELETE' });
}

/** 하이라이트 표시 글자로 나눈 조각. hit=true인 조각을 강조해서 그린다 (글자로만 그려 XSS 없음) */
export function splitHighlight(text: string): { text: string; hit: boolean }[] {
  const parts: { text: string; hit: boolean }[] = [];
  let rest = text;
  while (rest.length > 0) {
    const start = rest.indexOf(HIGHLIGHT_START);
    if (start < 0) {
      parts.push({ text: rest, hit: false });
      break;
    }
    if (start > 0) parts.push({ text: rest.slice(0, start), hit: false });
    const end = rest.indexOf(HIGHLIGHT_END, start + 1);
    if (end < 0) {
      parts.push({ text: rest.slice(start + 1), hit: false });
      break;
    }
    parts.push({ text: rest.slice(start + 1, end), hit: true });
    rest = rest.slice(end + 1);
  }
  return parts.filter((p) => p.text.length > 0);
}
