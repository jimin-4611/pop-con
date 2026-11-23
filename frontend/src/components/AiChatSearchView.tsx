import React, { useEffect, useRef, useState } from 'react';
import { ChevronDown, Heart, Send, Sparkles, X } from 'lucide-react';
import { CultureEvent } from '../types';
import { ApiError } from '../api/http';
import { AiSearchFilters, AiSearchResult, aiSearchEvents, searchEventsByFilters } from '../api/events';

/**
 * [S] AI 대화 검색 (A안: 채팅 개선형).
 * 질문을 보내면 AI가 푼 조건을 칩으로 보여 준다. 칩을 빼거나 정렬을 바꾸면 AI를 다시 부르지 않고 조건 그대로 다시 찾는다.
 */

const MAX_QUERY_LENGTH = 200;
const PREVIEW_COUNT = 3;

const EXAMPLES = ['이번 주말 성수에서 볼만한 팝업', '부산 팝업스토어', '다음 달 대구 공연 마감 임박순', '홍대 콜라보카페'];

const SORT_OPTIONS: { value: string; label: string }[] = [
  { value: 'POPULAR', label: '인기순' },
  { value: 'ENDING', label: '마감 임박순' },
  { value: 'LATEST', label: '최신순' },
];

type ChipKey = 'category' | 'region' | 'date' | 'price' | 'keyword';

interface Turn {
  id: number;
  question: string;
  aiApplied: boolean;
  summary: string | null;
  notice: string | null;
  filters: AiSearchFilters | null;
  totalCount: number;
  events: CultureEvent[];
  expanded: boolean;
  refining: boolean;
  /** 칩을 빼서 AI가 처음 푼 조건과 달라졌는지 */
  edited: boolean;
  error?: string;
}

function chipsOf(f: AiSearchFilters): { key: ChipKey; label: string }[] {
  const chips: { key: ChipKey; label: string }[] = [];
  if (f.categoryLabel) chips.push({ key: 'category', label: f.categoryLabel });
  const region = [f.sidoName, f.sigunguName].filter(Boolean).join(' ');
  if (region) chips.push({ key: 'region', label: region });
  if (f.dateFrom || f.dateTo) {
    const from = (f.dateFrom ?? '').slice(5).replace('-', '.');
    const to = (f.dateTo ?? '').slice(5).replace('-', '.');
    chips.push({ key: 'date', label: from === to ? from : `${from} ~ ${to}` });
  }
  if (f.maxPrice !== null) chips.push({ key: 'price', label: f.maxPrice === 0 ? '무료' : `${f.maxPrice.toLocaleString()}원 이하` });
  if (f.keyword) chips.push({ key: 'keyword', label: `"${f.keyword}"` });
  return chips;
}

function withoutChip(f: AiSearchFilters, key: ChipKey): AiSearchFilters {
  switch (key) {
    case 'category':
      return { ...f, category: null, categoryLabel: null };
    case 'region':
      return { ...f, sidoCode: null, sidoName: null, sigunguCode: null, sigunguName: null, region: null };
    case 'date':
      return { ...f, dateFrom: null, dateTo: null };
    case 'price':
      return { ...f, maxPrice: null };
    case 'keyword':
      return { ...f, keyword: null };
  }
}

/** 마지막 답 아래에 보여 줄 이어서 물어보기 */
function followUps(f: AiSearchFilters | null): string[] {
  if (!f) return [];
  const list: string[] = [];
  if (!f.dateFrom) list.push('이번 주말에 하는 것만');
  if (f.sort !== 'ENDING') list.push('곧 끝나는 순으로');
  if ((f.sidoName || f.region) && f.category !== 'COLLAB_CAFE') list.push('근처 콜라보카페도');
  if (!f.sidoName && !f.region) list.push('서울에서 하는 것만');
  return list.slice(0, 3);
}

interface CompactCardProps {
  event: CultureEvent;
  liked: boolean;
  onOpen: () => void;
  onToggleLike: () => void;
}

const CompactCard: React.FC<CompactCardProps> = ({ event, liked, onOpen, onToggleLike }) => (
  <div className="relative bg-white border-2 border-stone-900 rounded-xl overflow-hidden text-left">
    <button type="button" onClick={onOpen} className="block w-full text-left cursor-pointer">
      <div className="aspect-[4/3] bg-stone-200">
        {event.imageUrl && <img src={event.imageUrl} alt="" loading="lazy" className="w-full h-full object-cover" />}
      </div>
      <div className="p-2 space-y-0.5">
        {event.dDay && (
          <span
            className="inline-block px-1.5 py-0.5 rounded text-[10px] font-black"
            style={{ background: event.dDayBg, color: event.dDayText }}
          >
            {event.dDay}
          </span>
        )}
        <div className="text-xs font-black text-stone-900 line-clamp-2">{event.title}</div>
        <div className="text-[11px] text-stone-500 truncate">
          {[event.categoryName, event.location].filter(Boolean).join(' · ')}
        </div>
      </div>
    </button>
    <button
      type="button"
      onClick={onToggleLike}
      aria-label={liked ? '찜 해제' : '찜하기'}
      className="absolute top-1.5 right-1.5 w-7 h-7 rounded-full bg-white/90 border border-stone-300 flex items-center justify-center cursor-pointer"
    >
      <Heart className={`w-3.5 h-3.5 ${liked ? 'fill-rose-500 text-rose-500' : 'text-stone-600'}`} />
    </button>
  </div>
);

interface AiChatSearchViewProps {
  onOpenDetail: (event: CultureEvent) => void;
  wishlist: number[];
  onToggleWishlist: (id: number) => void;
}

export const AiChatSearchView: React.FC<AiChatSearchViewProps> = ({ onOpenDetail, wishlist, onToggleWishlist }) => {
  const [turns, setTurns] = useState<Turn[]>([]);
  const [draft, setDraft] = useState('');
  const [loading, setLoading] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);
  const bottomRef = useRef<HTMLDivElement>(null);
  const nextId = useRef(1);

  useEffect(() => {
    inputRef.current?.focus();
  }, []);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' });
  }, [turns.length, loading]);

  const updateTurn = (id: number, patch: Partial<Turn>) =>
    setTurns((list) => list.map((t) => (t.id === id ? { ...t, ...patch } : t)));

  const ask = async (text: string) => {
    const question = text.trim();
    if (!question || loading) return;
    const id = nextId.current++;
    // 바로 앞 질문을 같이 보내서 "그중에 전시만" 같은 이어지는 말을 풀 수 있게 한다
    const previous = turns.length > 0 ? turns[turns.length - 1].question : undefined;
    setTurns((list) => [
      ...list,
      {
        id, question, aiApplied: false, summary: null, notice: null, filters: null,
        totalCount: 0, events: [], expanded: false, refining: false, edited: false,
      },
    ]);
    setDraft('');
    setLoading(true);
    try {
      const result: AiSearchResult = await aiSearchEvents(question, previous);
      updateTurn(id, {
        aiApplied: result.aiApplied,
        summary: result.summary,
        notice: result.notice,
        filters: result.filters,
        totalCount: result.totalCount,
        events: result.events,
      });
    } catch (error) {
      updateTurn(id, { error: error instanceof ApiError ? error.message : '검색에 실패했어요. 잠시 후 다시 시도해 주세요.' });
    } finally {
      setLoading(false);
      inputRef.current?.focus();
    }
  };

  const refine = async (turn: Turn, filters: AiSearchFilters) => {
    updateTurn(turn.id, { filters, refining: true, edited: true });
    try {
      const found = await searchEventsByFilters(filters);
      updateTurn(turn.id, { totalCount: found.totalCount, events: found.events, refining: false, notice: null });
    } catch (error) {
      updateTurn(turn.id, {
        refining: false,
        notice: error instanceof ApiError ? error.message : '다시 찾지 못했어요. 잠시 후 다시 시도해 주세요.',
      });
    }
  };

  const last = turns[turns.length - 1];
  const suggestions = !loading && last?.filters ? followUps(last.filters) : [];

  return (
    <div className="w-full max-w-4xl mx-auto py-2 space-y-4">
      <div className="bg-white border-2 border-stone-900 rounded-3xl p-5 sm:p-6 space-y-2">
        <h2 className="text-lg sm:text-xl font-black text-stone-900 flex items-center gap-2">
          <Sparkles className="w-5 h-5 text-amber-500" />
          AI 대화 검색
        </h2>
        <p className="text-xs text-stone-500">
          찾고 싶은 행사를 말하듯 적어 보세요. 풀어낸 조건은 칩으로 보여 드리고, 칩의 X를 누르면 그 조건만 빼고 다시 찾아요.
        </p>
        {turns.length === 0 && (
          <div className="flex flex-wrap gap-2 pt-2">
            {EXAMPLES.map((example) => (
              <button
                key={example}
                type="button"
                onClick={() => void ask(example)}
                className="px-3 py-1.5 rounded-full bg-stone-100 hover:bg-stone-900 hover:text-white border border-stone-300 text-stone-700 text-xs font-bold transition-all cursor-pointer"
              >
                {example}
              </button>
            ))}
          </div>
        )}
      </div>

      <div className="bg-white border-2 border-stone-900 rounded-3xl p-4 sm:p-5 space-y-4" aria-live="polite">
        {turns.length === 0 && (
          <p className="text-sm text-stone-400 text-center py-6">위 예시를 누르거나 아래에 질문을 적어 보세요.</p>
        )}

        {turns.map((turn) => (
          <div key={turn.id} className="space-y-2.5">
            <div className="flex justify-end">
              <div className="max-w-[80%] px-4 py-2 rounded-2xl rounded-br-sm bg-stone-900 text-white text-sm font-bold break-words">
                {turn.question}
              </div>
            </div>

            {turn.error && (
              <div role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">
                {turn.error}
              </div>
            )}

            {turn.filters && (
              <div className="max-w-full sm:max-w-[92%] p-3.5 rounded-2xl rounded-bl-sm bg-amber-50 border-2 border-amber-400 space-y-2.5">
                <div className="flex items-start gap-2 text-sm font-bold text-amber-950">
                  <Sparkles className="w-4 h-4 text-amber-600 flex-shrink-0 mt-0.5" />
                  <span>
                    {!turn.aiApplied
                      ? 'AI 검색을 쓸 수 없어 입력한 문장 그대로 키워드 검색했어요.'
                      : turn.edited
                        ? `조건을 바꿔서 ${turn.totalCount}개를 찾았어요`
                        : turn.summary ?? '질문을 아래 조건으로 풀어서 찾았어요.'}
                  </span>
                </div>
                {turn.notice && <div className="text-xs font-bold text-orange-700 pl-6">{turn.notice}</div>}

                {turn.aiApplied && (
                  <div className="flex flex-wrap items-center gap-1.5">
                    {chipsOf(turn.filters).map((chip) => (
                      <span
                        key={chip.key}
                        className="inline-flex items-center gap-1 pl-2.5 pr-1 py-0.5 rounded-full bg-white border border-amber-500 text-[11px] font-bold text-amber-950"
                      >
                        {chip.label}
                        <button
                          type="button"
                          disabled={turn.refining}
                          onClick={() => turn.filters && void refine(turn, withoutChip(turn.filters, chip.key))}
                          aria-label={`${chip.label} 조건 빼기`}
                          className="w-4 h-4 rounded-full hover:bg-amber-200 flex items-center justify-center cursor-pointer disabled:opacity-40"
                        >
                          <X className="w-3 h-3" />
                        </button>
                      </span>
                    ))}
                    <label className="relative inline-flex items-center">
                      <span className="sr-only">정렬</span>
                      <select
                        value={turn.filters.sort}
                        disabled={turn.refining}
                        onChange={(e) => turn.filters && void refine(turn, { ...turn.filters, sort: e.target.value })}
                        className="appearance-none pl-2.5 pr-6 py-0.5 rounded-full bg-white border border-amber-500 text-[11px] font-bold text-amber-950 cursor-pointer"
                      >
                        {SORT_OPTIONS.map((o) => (
                          <option key={o.value} value={o.value}>
                            {o.label}
                          </option>
                        ))}
                      </select>
                      <ChevronDown className="w-3 h-3 absolute right-2 pointer-events-none text-amber-900" />
                    </label>
                    {turn.refining && <span className="text-[11px] font-bold text-stone-500">다시 찾는 중…</span>}
                  </div>
                )}

                {turn.totalCount === 0 ? (
                  <p className="text-xs font-bold text-stone-600">
                    조건에 맞는 행사가 없어요. 칩을 빼서 조건을 넓혀 보세요.
                  </p>
                ) : (
                  <div className={`grid gap-2.5 ${turn.expanded ? 'grid-cols-2 sm:grid-cols-3 lg:grid-cols-4' : 'grid-cols-2 sm:grid-cols-4'}`}>
                    {(turn.expanded ? turn.events : turn.events.slice(0, PREVIEW_COUNT)).map((ev) => (
                      <CompactCard
                        key={ev.id}
                        event={ev}
                        liked={wishlist.includes(ev.id)}
                        onOpen={() => onOpenDetail(ev)}
                        onToggleLike={() => onToggleWishlist(ev.id)}
                      />
                    ))}
                    {!turn.expanded && turn.totalCount > PREVIEW_COUNT && (
                      <button
                        type="button"
                        onClick={() => updateTurn(turn.id, { expanded: true })}
                        className="border-2 border-stone-900 rounded-xl bg-white hover:bg-stone-100 text-sm font-black text-stone-900 flex items-center justify-center min-h-24 cursor-pointer"
                      >
                        +{turn.totalCount - PREVIEW_COUNT}개 더 보기
                      </button>
                    )}
                  </div>
                )}
                {turn.expanded && turn.totalCount > turn.events.length && (
                  <p className="text-[11px] text-stone-500">상위 {turn.events.length}개만 보여 드려요. 조건을 더 좁혀 보세요.</p>
                )}
              </div>
            )}
          </div>
        ))}

        {loading && <div className="text-sm font-bold text-stone-500 px-1">찾는 중…</div>}

        {suggestions.length > 0 && (
          <div className="flex flex-wrap items-center gap-1.5 pt-1">
            <span className="text-[11px] font-bold text-stone-500 mr-1">이어서 물어보기</span>
            {suggestions.map((s) => (
              <button
                key={s}
                type="button"
                onClick={() => void ask(s)}
                className="px-2.5 py-1 rounded-full bg-white border border-amber-500 text-[11px] font-bold text-amber-950 hover:bg-amber-100 cursor-pointer"
              >
                {s}
              </button>
            ))}
          </div>
        )}

        <form
          onSubmit={(e) => {
            e.preventDefault();
            void ask(draft);
          }}
          className="sticky bottom-3 flex items-center gap-2 bg-white border-2 border-stone-900 rounded-2xl px-3.5 py-2.5"
        >
          <input
            ref={inputRef}
            type="text"
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            maxLength={MAX_QUERY_LENGTH}
            placeholder={turns.length === 0 ? '이번 주말 성수에서 볼만한 팝업' : '이어서 물어보세요'}
            aria-label="AI에게 물어볼 내용"
            className="w-full text-sm font-bold text-stone-900 placeholder-stone-400 focus:outline-none bg-transparent"
          />
          <button
            type="submit"
            disabled={loading || !draft.trim()}
            className="flex-shrink-0 flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-stone-950 text-xs font-black disabled:opacity-40 cursor-pointer disabled:cursor-default"
          >
            <Send className="w-4 h-4" />
            <span>보내기</span>
          </button>
        </form>
        <div ref={bottomRef} />
      </div>
    </div>
  );
};
