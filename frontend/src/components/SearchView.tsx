import React, { useState, useRef, useEffect, useCallback } from 'react';
import { Search, X, ArrowLeft, Sparkles, MapPin, Clock, Loader2 } from 'lucide-react';
import { CultureEvent } from '../types';
import { EventCard } from './EventCard';
import { Pagination } from './Pagination';
import {
  SearchHistoryItem, SearchResult, clearSearchHistory, deleteSearchHistory, fetchSearchHistory, searchEvents, splitHighlight,
} from '../api/search';
import { fetchEventPage, type EventPage } from '../api/events';

/**
 * [S] 통합 검색 화면. 서버 GET /api/events/search(Elasticsearch, 꺼져 있으면 MySQL)로 찾는다.
 * - 입력 중에는 찾지 않고 엔터·인기 검색어·최근 검색어를 누르면 검색한다 (최근 검색어에 저장)
 * - 결과는 페이지 번호로 나눠 본다 (서버 페이징, 한 페이지 PAGE_SIZE개)
 * - 로그인 회원은 검색창 아래에 최근 검색어가 보이고 하나씩·전체 지울 수 있다
 * - 검색어가 없거나 검색 서버에 닿지 못하면 행사 목록 API(GET /api/events, 서버 페이징)에서 본다
 */
interface SearchViewProps {
  onOpenDetail: (event: CultureEvent) => void;
  onBackToExplore: () => void;
  wishlist: number[];
  onToggleWishlist: (id: number) => void;
  initialQuery?: string;
  /** 로그인했으면 최근 검색어를 보여 준다 */
  signedIn?: boolean;
}

const PAGE_SIZE = 24;

function HighlightedTitle({ text }: { text: string }) {
  return (
    <>
      {splitHighlight(text).map((part, i) =>
        part.hit ? (
          <mark key={i} className="bg-amber-200 text-stone-900 rounded-sm px-0.5">{part.text}</mark>
        ) : (
          <React.Fragment key={i}>{part.text}</React.Fragment>
        ),
      )}
    </>
  );
}

export const SearchView: React.FC<SearchViewProps> = ({
  onOpenDetail,
  onBackToExplore,
  wishlist,
  onToggleWishlist,
  initialQuery = '',
  signedIn = false,
}) => {
  const [query, setQuery] = useState(initialQuery);
  const [selectedCategory, setSelectedCategory] = useState<string>('all');
  const [selectedLocation, setSelectedLocation] = useState<string>('all');
  const inputRef = useRef<HTMLInputElement>(null);

  const [result, setResult] = useState<SearchResult | null>(null);
  const [loading, setLoading] = useState(false);
  const [offline, setOffline] = useState(false);
  /** 실제로 찾은 검색어 (엔터 등으로 확정한 값). 입력칸(query)과 따로 둔다. nonce: 같은 검색어를 다시 눌러도 새 검색 */
  const [search, setSearch] = useState<{ q: string; nonce: number }>(() => ({ q: initialQuery.trim(), nonce: 0 }));
  /** 최근 검색어에 이미 남긴 검색 (카테고리·페이지만 바꿀 때는 다시 저장하지 않는다) */
  const savedNonce = useRef(0);
  const [page, setPage] = useState(1);
  const resultsRef = useRef<HTMLDivElement>(null);
  const [history, setHistory] = useState<SearchHistoryItem[]>([]);
  const [historyError, setHistoryError] = useState('');
  // 검색어가 없거나 검색 서버에 닿지 못했을 때 보는 행사 목록 (보이는 페이지만 받는다)
  const [browse, setBrowse] = useState<EventPage | null>(null);
  const [browseLoading, setBrowseLoading] = useState(false);
  const [browseError, setBrowseError] = useState('');

  // Autofocus on mount
  useEffect(() => {
    inputRef.current?.focus();
  }, []);

  const popularTags = [
    '잔망루피',
    '지킬앤하이드',
    '모네 미디어아트',
    '성수 에스팩토리',
    '스튜디오 지브리',
    '콜라보카페',
    '샤롯데씨어터',
    '독립영화',
  ];

  const categories = [
    { id: 'all', label: '전체' },
    { id: 'popup', label: '팝업스토어' },
    { id: 'performance', label: '공연' },
    { id: 'exhibition', label: '전시' },
    { id: 'movie', label: '영화' },
    { id: 'collab_cafe', label: '콜라보카페' },
    { id: 'festival', label: '축제' },
  ];

  const locations = [
    { id: 'all', label: '전체 지역' },
    { id: '성수', label: '성수' },
    { id: '잠실', label: '잠실' },
    { id: '더현대', label: '더현대/여의도' },
    { id: '홍대', label: '홍대' },
  ];

  const loadHistory = useCallback(async () => {
    if (!signedIn) {
      setHistory([]);
      return;
    }
    try {
      setHistory(await fetchSearchHistory());
      setHistoryError('');
    } catch {
      setHistoryError('최근 검색어를 불러오지 못했어요.');
    }
  }, [signedIn]);

  useEffect(() => {
    void loadHistory();
  }, [loadHistory]);

  // 검색: 확정한 검색어(search)·카테고리·페이지가 바뀔 때만 서버에 묻는다. 새 검색어는 첫 페이지에서 한 번만 최근 검색어에 저장
  useEffect(() => {
    const q = search.q;
    if (!q) {
      setResult(null);
      setOffline(false);
      setLoading(false);
      return;
    }
    const save = search.nonce !== 0 && search.nonce !== savedNonce.current && page === 1;
    const controller = new AbortController();
    setLoading(true);
    searchEvents(q, { category: selectedCategory, page, size: PAGE_SIZE, save, signal: controller.signal })
      .then((res) => {
        setResult(res);
        setOffline(false);
        if (save) {
          savedNonce.current = search.nonce;
          void loadHistory();
        }
      })
      .catch(() => {
        if (controller.signal.aborted) return;
        setResult(null);
        setOffline(true);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [search, selectedCategory, page, loadHistory]);

  /** 엔터·인기 검색어·최근 검색어: 이 검색어로 첫 페이지부터 찾는다 (빈 값이면 전체 행사) */
  const submit = (value: string) => {
    setQuery(value);
    setPage(1);
    setSearch({ q: value.trim(), nonce: Date.now() });
  };

  const goPage = (next: number) => {
    setPage(next);
    resultsRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };

  const removeHistory = async (item: SearchHistoryItem) => {
    setHistory((list) => list.filter((h) => h.historyId !== item.historyId));
    try {
      await deleteSearchHistory(item.historyId);
    } catch {
      void loadHistory();
    }
  };

  const clearHistory = async () => {
    const before = history;
    setHistory([]);
    try {
      await clearSearchHistory();
    } catch {
      setHistory(before);
      setHistoryError('최근 검색어를 지우지 못했어요. 다시 시도해 주세요.');
    }
  };

  // 검색어가 없으면 행사 목록(지역 칩은 장소 이름 검색어로), 검색 서버에 닿지 못하면 같은 목록 API에서 검색어로 찾는다
  const searchedQuery = search.q;
  const browsing = !searchedQuery || offline;
  const browseKeyword = searchedQuery || (selectedLocation === 'all' ? '' : selectedLocation);
  useEffect(() => {
    if (!browsing) {
      setBrowse(null);
      setBrowseError('');
      return;
    }
    const controller = new AbortController();
    setBrowseLoading(true);
    setBrowseError('');
    fetchEventPage({ category: selectedCategory, keyword: browseKeyword, sort: 'popular', page, size: PAGE_SIZE }, controller.signal)
      .then(setBrowse)
      .catch(() => {
        if (controller.signal.aborted) return;
        setBrowse(null);
        setBrowseError('행사 목록을 불러오지 못했어요. 잠시 후 다시 시도해 주세요.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setBrowseLoading(false);
      });
    return () => controller.abort();
  }, [browsing, browseKeyword, selectedCategory, page]);

  const usingServer = Boolean(searchedQuery) && !offline && result !== null;
  const byLocation = (ev: CultureEvent) =>
    selectedLocation === 'all' || ev.location.includes(selectedLocation) || ev.spot.includes(selectedLocation);

  // 검색 결과는 서버가 페이지를 나눠 준다. 검색어가 있을 때 지역 칩은 받은 페이지 안에서 거른다
  const pageData: { events: CultureEvent[]; totalCount: number; totalPages: number } | null = usingServer ? result : browse;
  const filterInPage = Boolean(searchedQuery) && selectedLocation !== 'all';
  const filteredEvents = pageData ? (filterInPage ? pageData.events.filter(byLocation) : pageData.events) : [];
  const totalPages = Math.max(1, pageData?.totalPages ?? 1);
  const currentPage = Math.min(page, totalPages);
  const totalCount = pageData ? (filterInPage ? filteredEvents.length : pageData.totalCount) : 0;
  const busy = loading || browseLoading;

  const resetAll = () => {
    setQuery('');
    setSearch({ q: '', nonce: Date.now() });
    setPage(1);
    setSelectedCategory('all');
    setSelectedLocation('all');
  };

  return (
    <div className="w-full max-w-5xl mx-auto py-2 space-y-6 select-none animate-in fade-in duration-200">

      {/* 1. Top Navigation Bar (Back button) */}
      <div className="flex items-center justify-between">
        <button
          onClick={onBackToExplore}
          className="flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-white hover:bg-stone-100 border-2 border-stone-900 text-stone-900 text-xs font-bold transition-all active:translate-x-0.5 active:translate-y-0.5 cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>둘러보기로 돌아가기</span>
        </button>

        <span className="text-xs font-mono font-bold text-stone-400">
          통합 검색 모드
        </span>
      </div>

      {/* 2. Large Centered Search Box */}
      <div className="bg-white border-2 border-stone-900 rounded-3xl p-4 sm:p-8 space-y-5">

        {/* Search Input Bar */}
        <form
          role="search"
          onSubmit={(e) => {
            e.preventDefault();
            submit(query);
          }}
          className="relative flex items-center bg-stone-50 border-2 border-stone-900 rounded-2xl px-4 py-3.5 focus-within:bg-white focus-within:border-stone-900 transition-all"
        >
          <Search className="w-6 h-6 text-stone-700 flex-shrink-0 mr-3" />
          <input
            ref={inputRef}
            type="search"
            value={query}
            maxLength={100}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="어떤 팝업스토어, 공연, 전시를 찾으시나요?"
            aria-label="행사 검색어"
            className="w-full min-w-0 text-base sm:text-lg font-bold text-stone-900 placeholder-stone-400 focus:outline-none bg-transparent [&::-webkit-search-cancel-button]:hidden"
          />
          {loading && <Loader2 className="w-5 h-5 text-stone-400 animate-spin flex-shrink-0 ml-2" aria-label="검색 중" />}
          {query && (
            <button
              type="button"
              onClick={() => {
                // 입력칸만 비운다. 결과는 다음 엔터 때 바뀐다
                setQuery('');
                inputRef.current?.focus();
              }}
              className="p-1 rounded-full hover:bg-stone-200 text-stone-400 hover:text-stone-700 cursor-pointer ml-2 flex-shrink-0"
              title="검색어 지우기"
              aria-label="검색어 지우기"
            >
              <X className="w-5 h-5" />
            </button>
          )}
        </form>

        {/* [S] 최근 검색어 (로그인 회원) */}
        {signedIn && (history.length > 0 || historyError) && (
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-xs font-bold text-stone-400 flex items-center gap-1 mr-1">
              <Clock className="w-3.5 h-3.5 text-stone-500" />
              <span>최근 검색어:</span>
            </span>
            {history.map((item) => (
              <span
                key={item.historyId}
                className="inline-flex items-center gap-1 pl-3 pr-1 py-0.5 rounded-full bg-white border border-stone-300 text-stone-700 text-xs font-medium max-w-full"
              >
                <button type="button" onClick={() => submit(item.keyword)} className="truncate cursor-pointer hover:text-stone-950">
                  {item.keyword}
                </button>
                <button
                  type="button"
                  onClick={() => void removeHistory(item)}
                  aria-label={`최근 검색어 ${item.keyword} 지우기`}
                  className="p-0.5 rounded-full hover:bg-stone-200 text-stone-400 hover:text-stone-700 cursor-pointer flex-shrink-0"
                >
                  <X className="w-3 h-3" />
                </button>
              </span>
            ))}
            {history.length > 0 && (
              <button type="button" onClick={() => void clearHistory()} className="text-[11px] font-bold text-stone-400 hover:text-stone-700 underline cursor-pointer">
                전체 삭제
              </button>
            )}
            {historyError && <span className="text-[11px] text-rose-600">{historyError}</span>}
          </div>
        )}

        {/* Popular Trending Tags */}
        <div className="flex flex-wrap items-center gap-2 pt-1">
          <span className="text-xs font-bold text-stone-400 flex items-center gap-1 mr-1">
            <Sparkles className="w-3.5 h-3.5 text-amber-500" />
            <span>인기 검색어:</span>
          </span>
          {popularTags.map((tag) => (
            <button
              key={tag}
              onClick={() => submit(tag)}
              className="px-3 py-1 rounded-full bg-stone-100 hover:bg-stone-900 hover:text-white border border-stone-300 hover:border-stone-900 text-stone-700 text-xs font-medium transition-all cursor-pointer"
            >
              #{tag}
            </button>
          ))}
        </div>

        {/* Category & Location Sub-filters */}
        <div className="pt-3 border-t border-stone-200 flex flex-col sm:flex-row sm:items-center justify-between gap-3 text-xs">
          {/* Categories */}
          <div className="flex items-center gap-1.5 overflow-x-auto scrollbar-none pb-1 sm:pb-0">
            {categories.map((cat) => {
              const isActive = selectedCategory === cat.id;
              return (
                <button
                  key={cat.id}
                  onClick={() => { setSelectedCategory(cat.id); setPage(1); }}
                  className={`px-3 py-1.5 rounded-xl font-bold transition-all border cursor-pointer flex-shrink-0 ${
                    isActive
                      ? 'bg-stone-900 text-white border-stone-900'
                      : 'bg-white text-stone-600 border-stone-300 hover:border-stone-900'
                  }`}
                >
                  {cat.label}
                </button>
              );
            })}
          </div>

          {/* Locations */}
          <div className="flex items-center gap-1.5 overflow-x-auto scrollbar-none">
            <MapPin className="w-3.5 h-3.5 text-stone-500 flex-shrink-0" />
            {locations.map((loc) => {
              const isActive = selectedLocation === loc.id;
              return (
                <button
                  key={loc.id}
                  onClick={() => { setSelectedLocation(loc.id); if (!searchedQuery) setPage(1); }}
                  className={`px-2.5 py-1 rounded-lg font-bold border transition-all cursor-pointer flex-shrink-0 ${
                    isActive
                      ? 'bg-stone-800 text-white border-stone-800'
                      : 'bg-white text-stone-600 border-stone-200 hover:border-stone-400'
                  }`}
                >
                  {loc.label}
                </button>
              );
            })}
          </div>
        </div>

      </div>

      {/* 3. Search Results Grid */}
      <div ref={resultsRef} className="space-y-4 scroll-mt-24">

        {/* Results Header */}
        <div className="flex items-center justify-between gap-3 px-1">
          <div className="min-w-0">
            <h3 className="text-lg font-black text-stone-900 tracking-tight break-words">
              {searchedQuery ? `'${searchedQuery}' 검색 결과` : '전체 추천 행사'}
            </h3>
            <p className="text-xs text-stone-500 mt-0.5">
              총 <strong className="text-stone-900 font-mono">{totalCount}</strong>개의 행사가 검색되었습니다.
              {offline && <span className="ml-1 text-amber-700">검색 서버에 연결하지 못해 행사 이름·장소로만 찾았어요.</span>}
            </p>
          </div>

          {(query || searchedQuery || selectedCategory !== 'all' || selectedLocation !== 'all') && (
            <button
              onClick={resetAll}
              className="text-xs font-bold text-stone-500 hover:text-stone-900 underline cursor-pointer flex-shrink-0"
            >
              필터 초기화
            </button>
          )}
        </div>

        {/* Event Cards Grid */}
        {busy && !pageData ? (
          <div className="py-16 flex justify-center">
            <Loader2 className="w-6 h-6 animate-spin text-stone-400" />
          </div>
        ) : browsing && browseError ? (
          <p role="alert" className="bg-white border-2 border-rose-300 rounded-3xl p-8 text-center text-sm font-bold text-rose-700">{browseError}</p>
        ) : filteredEvents.length > 0 ? (
          <>
            <div aria-busy={busy}
              className={`grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 transition-opacity ${busy ? 'opacity-50' : ''}`}>
              {filteredEvents.map((ev) => {
                const highlight = usingServer ? result!.highlights[String(ev.id)] : undefined;
                return (
                  <EventCard
                    key={ev.id}
                    event={ev}
                    onOpenDetail={(target) => onOpenDetail(target)}
                    isLiked={wishlist.includes(ev.id)}
                    onToggleLike={(e) => {
                      e.stopPropagation();
                      onToggleWishlist(ev.id);
                    }}
                    titleNode={highlight ? <HighlightedTitle text={highlight} /> : undefined}
                  />
                );
              })}
            </div>
            <Pagination page={currentPage} totalPages={totalPages} onChange={goPage} />
          </>
        ) : (
          <div className="bg-white border-2 border-stone-900 rounded-3xl p-8 sm:p-12 text-center space-y-3">
            <p className="text-base font-black text-stone-800 break-words">
              {searchedQuery ? `'${searchedQuery}'에 해당하는 행사를 찾을 수 없습니다.` : '조건에 맞는 행사가 없습니다.'}
            </p>
            <p className="text-xs text-stone-500 max-w-sm mx-auto">
              단어의 철자가 정확한지 확인하시거나, 다른 인기 검색어(#잔망루피, #지브리)를 클릭해보세요!
            </p>
            <button
              onClick={resetAll}
              className="mt-2 px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-bold hover:bg-stone-800 transition-all cursor-pointer"
            >
              전체 행사 둘러보기
            </button>
          </div>
        )}

      </div>

    </div>
  );
};
