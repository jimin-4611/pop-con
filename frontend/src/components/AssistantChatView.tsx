import React, { useEffect, useRef, useState } from 'react';
import { ArrowRight, ArrowUp, CalendarDays, ChevronDown, CircleHelp, Heart, MessageCircle, RotateCcw, Sparkles, Ticket, Timer, X } from 'lucide-react';
import { CultureEvent } from '../types';
import { ApiError } from '../api/http';
import { AiSearchFilters, searchEventsByFilters } from '../api/events';
import { ASSISTANT_MAX_QUESTION_LENGTH, AssistantKind, AssistantLink, AssistantTurn, askAssistant } from '../api/assistant';
import { assistantLinkTarget } from './assistant/assistantLinks';

/**
 * [S] AI 어시스턴트. 행사 찾기와 팝콘 이용 안내를 한 대화창에서 한다.
 * 행사 찾기면 AI가 푼 조건을 칩으로 보여 준다. 칩을 빼거나 정렬을 바꾸면 AI를 다시 부르지 않고 조건 그대로 다시 찾는다.
 * 이용 안내면 답과 함께 관련 화면으로 가는 버튼을 보여 준다.
 * variant='page'는 메뉴의 AI 도우미 화면, 'panel'은 모든 화면 구석에서 여는 작은 창이다.
 */

const PREVIEW_COUNT = 3;
/** 서버에 함께 보내는 앞선 대화 수 (서버 Policy.ASSISTANT_HISTORY_TURNS) */
const HISTORY_TURNS = 6;

const EXAMPLES: { text: string; hint: string; icon: React.ElementType }[] = [
  { text: '이번 주말 성수에서 볼만한 팝업', hint: '행사 찾기', icon: CalendarDays },
  { text: '예매 취소는 언제까지 돼요?', hint: '이용 안내', icon: Ticket },
  { text: '다음 달 대구 공연 마감 임박순', hint: '행사 찾기', icon: Timer },
  { text: '관계자는 어떻게 신청해요?', hint: '이용 안내', icon: CircleHelp },
];

/**
 * 이 화면에서만 쓰는 모션 (공통 CSS는 건드리지 않는다).
 * 등장: rise / slide / pop / card-in. 반복: blob·particle·wobble·orbit·shine·shimmer·glow.
 * '동작 줄이기'를 켠 사용자에게는 모두 끈다.
 */
const VIEW_STYLE = `
@keyframes aiChatRise { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: none; } }
@keyframes aiChatDot { 0%, 80%, 100% { opacity: .25; transform: translateY(0); } 40% { opacity: 1; transform: translateY(-3px); } }
@keyframes aiSlideL { from { opacity: 0; transform: translateX(-14px) scale(.97); } to { opacity: 1; transform: none; } }
@keyframes aiSlideR { from { opacity: 0; transform: translateX(14px) scale(.97); } to { opacity: 1; transform: none; } }
@keyframes aiPop { 0% { opacity: 0; transform: scale(.6); } 70% { opacity: 1; transform: scale(1.08); } 100% { transform: scale(1); } }
@keyframes aiCardIn { from { opacity: 0; transform: translateY(14px) rotate(-1.5deg); } to { opacity: 1; transform: none; } }
@keyframes aiBlobA { 0% { transform: translate(0, 0) scale(1); } 50% { transform: translate(-26px, 18px) scale(1.12); } 100% { transform: translate(10px, -8px) scale(.95); } }
@keyframes aiBlobB { 0% { transform: translate(0, 0) scale(1); } 50% { transform: translate(22px, -12px) scale(.88); } 100% { transform: translate(-14px, 10px) scale(1.1); } }
@keyframes aiFloat {
  0% { opacity: 0; transform: translateY(24px) rotate(0deg) scale(.7); }
  15% { opacity: 1; }
  85% { opacity: .9; }
  100% { opacity: 0; transform: translateY(-110px) rotate(200deg) scale(1.05); }
}
@keyframes aiWobble { 0%, 100% { transform: rotate(-4deg); } 50% { transform: rotate(4deg) translateY(-2px); } }
@keyframes aiOrbit { to { transform: rotate(360deg); } }
@keyframes aiTwinkle { 0%, 100% { opacity: .2; transform: scale(.6); } 50% { opacity: 1; transform: scale(1.15); } }
@keyframes aiShine { 0%, 65% { transform: translateX(-120%) skewX(-20deg); } 100% { transform: translateX(260%) skewX(-20deg); } }
@keyframes aiGradient { 0% { background-position: 0% 50%; } 100% { background-position: 200% 50%; } }
@keyframes aiShimmer { from { background-position: -200% 0; } to { background-position: 200% 0; } }
@keyframes aiBob { 0%, 100% { transform: translateY(0); } 50% { transform: translateY(-6px); } }
@keyframes aiSpin { to { transform: rotate(360deg); } }
@keyframes aiGlow { 0%, 100% { box-shadow: 0 0 0 0 rgba(251, 191, 36, .55); } 50% { box-shadow: 0 0 0 7px rgba(251, 191, 36, 0); } }
@keyframes aiWiggle { 0%, 100% { transform: rotate(0); } 25% { transform: rotate(-14deg) scale(1.1); } 75% { transform: rotate(10deg) scale(1.1); } }
@keyframes aiStatus { from { opacity: 0; transform: translateY(5px); } to { opacity: 1; transform: none; } }

.ai-chat-rise { animation: aiChatRise .28s ease-out both; }
.ai-chat-dot { animation: aiChatDot 1.1s infinite ease-in-out; }
.ai-slide-l { animation: aiSlideL .42s cubic-bezier(.2, 1.1, .4, 1) both; }
.ai-slide-r { animation: aiSlideR .34s cubic-bezier(.2, 1.1, .4, 1) both; }
.ai-pop { animation: aiPop .38s cubic-bezier(.3, 1.4, .5, 1) backwards; }
.ai-card-in { animation: aiCardIn .5s cubic-bezier(.2, 1.2, .4, 1) backwards; }
.ai-blob-a { animation: aiBlobA 11s ease-in-out infinite alternate; }
.ai-blob-b { animation: aiBlobB 9s ease-in-out infinite alternate; }
.ai-particle { animation: aiFloat linear infinite; }
.ai-wobble { animation: aiWobble 3.6s ease-in-out infinite; }
.ai-orbit { animation: aiOrbit 5s linear infinite; }
.ai-twinkle { animation: aiTwinkle 1.8s ease-in-out infinite; }
.ai-shine { position: relative; overflow: hidden; }
.ai-shine::after {
  content: ''; position: absolute; inset: 0; width: 40%;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, .55), transparent);
  animation: aiShine 3.2s ease-in-out infinite; pointer-events: none;
}
.ai-gradient-text {
  background: linear-gradient(90deg, #f59e0b, #f97316, #e11d48, #f59e0b);
  background-size: 200% 100%; -webkit-background-clip: text; background-clip: text; color: transparent;
  animation: aiGradient 4s linear infinite;
}
.ai-shimmer {
  background: linear-gradient(90deg, #e7e5e4 25%, #fafaf9 50%, #e7e5e4 75%);
  background-size: 200% 100%; animation: aiShimmer 1.4s ease-in-out infinite;
}
.ai-bob { animation: aiBob 2.8s ease-in-out infinite; }
.ai-spin { animation: aiSpin 1.6s linear infinite; }
.ai-glow { animation: aiGlow 1.8s ease-out infinite; }
.ai-ex:hover .ai-ex-icon { animation: aiWiggle .5s ease-in-out; }
.ai-status { animation: aiStatus .3s ease-out both; }

@media (prefers-reduced-motion: reduce) {
  .ai-chat-rise, .ai-chat-dot, .ai-slide-l, .ai-slide-r, .ai-pop, .ai-card-in, .ai-blob-a, .ai-blob-b,
  .ai-particle, .ai-wobble, .ai-orbit, .ai-twinkle, .ai-shine::after, .ai-gradient-text, .ai-shimmer,
  .ai-bob, .ai-spin, .ai-glow, .ai-ex:hover .ai-ex-icon, .ai-status { animation: none; }
  .ai-particle { display: none; }
}
`;

/** 머리 카드 배경에 떠오르는 조각들: [왼쪽 %, 크기 px, 길이 s, 지연 s, 모양] */
const PARTICLES: [number, number, number, number, 'dot' | 'star' | 'ring'][] = [
  [52, 8, 7.5, 0, 'dot'],
  [61, 14, 9, 1.8, 'star'],
  [70, 6, 6.5, 3.2, 'dot'],
  [78, 12, 8.5, .6, 'ring'],
  [86, 16, 10, 2.6, 'star'],
  [93, 7, 7, 4.4, 'dot'],
  [66, 10, 11, 5.6, 'ring'],
  [82, 6, 6, 6.4, 'dot'],
];

/** 기다리는 동안 돌아가며 보여 주는 진행 문구 */
const LOADING_STEPS = ['질문을 읽고 있어요', '행사를 찾을지, 이용 방법을 안내할지 고르고 있어요', '답을 정리하고 있어요'];
const LOADING_STEP_MS = 1400;

/** AI 쪽 말풍선 앞에 붙는 동그란 표시. 생각하는 중이면 별이 돈다 */
const AiAvatar: React.FC<{ thinking?: boolean }> = ({ thinking = false }) => (
  <div className="relative flex-shrink-0 w-8 h-8 rounded-full bg-amber-400 border-2 border-stone-900 flex items-center justify-center" aria-hidden="true">
    <Sparkles className={`w-4 h-4 text-stone-900 ${thinking ? 'ai-spin' : ''}`} />
    {thinking && <span className="absolute inset-0 rounded-full ai-glow" />}
  </div>
);

const SORT_OPTIONS: { value: string; label: string }[] = [
  { value: 'POPULAR', label: '인기순' },
  { value: 'ENDING', label: '마감 임박순' },
  { value: 'LATEST', label: '최신순' },
];

type ChipKey = 'category' | 'region' | 'date' | 'price' | 'keyword' | 'tag';

interface Turn {
  id: number;
  question: string;
  /** 답을 받기 전이거나 오류면 null */
  kind: AssistantKind | null;
  /** kind=HELP: 이용 안내 답과 이동 버튼 */
  answer: string | null;
  links: AssistantLink[];
  /** kind=SEARCH: false면 AI 없이 질문 그대로 키워드 검색한 결과 */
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
  if (f.tag) chips.push({ key: 'tag', label: `#${f.tag}` });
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
    case 'tag':
      return { ...f, tag: null };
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
  /** 순서대로 나타나게 하는 지연(ms) */
  delay: number;
  liked: boolean;
  onOpen: () => void;
  onToggleLike: () => void;
}

const CompactCard: React.FC<CompactCardProps> = ({ event, delay, liked, onOpen, onToggleLike }) => (
  <div className="ai-card-in group relative bg-white border-2 border-stone-900 rounded-xl overflow-hidden text-left transition-transform duration-200 hover:-translate-y-1 hover:rotate-[-0.6deg]"
    style={{ animationDelay: `${delay}ms` }}>
    <button type="button" onClick={onOpen} className="block w-full text-left cursor-pointer">
      <div className="aspect-[4/3] bg-stone-200 overflow-hidden border-b-2 border-stone-900">
        {event.imageUrl && (
          <img src={event.imageUrl} alt="" loading="lazy"
            className="w-full h-full object-cover transition-transform duration-300 group-hover:scale-105" />
        )}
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
      className="absolute top-1.5 right-1.5 w-7 h-7 rounded-full bg-white/90 border border-stone-300 flex items-center justify-center cursor-pointer transition-transform hover:scale-115 active:scale-90"
    >
      <Heart className={`w-3.5 h-3.5 ${liked ? 'fill-rose-500 text-rose-500' : 'text-stone-600'}`} />
    </button>
  </div>
);

const SkeletonCard: React.FC<{ delay: number }> = ({ delay }) => (
  <div className="ai-card-in border-2 border-stone-200 rounded-xl overflow-hidden bg-white" style={{ animationDelay: `${delay}ms` }} aria-hidden="true">
    <div className="aspect-[4/3] ai-shimmer" />
    <div className="p-2 space-y-1.5">
      <div className="h-2.5 w-3/4 rounded ai-shimmer" />
      <div className="h-2 w-1/2 rounded ai-shimmer" />
    </div>
  </div>
);

/** 앞선 대화를 서버에 보낼 말로 바꾼다. 무관한 질문과 오류 난 질문은 뺀다 */
function historyOf(turns: Turn[]): AssistantTurn[] {
  return turns
    .filter((t) => t.kind === 'SEARCH' || t.kind === 'HELP')
    .slice(-HISTORY_TURNS / 2)
    .flatMap((t) => [
      { fromUser: true, text: t.question },
      { fromUser: false, text: t.kind === 'HELP' ? t.answer ?? '' : t.summary ?? '행사를 찾아 보여 드렸어요.' },
    ]);
}

interface AssistantChatViewProps {
  variant?: 'page' | 'panel';
  onOpenDetail: (event: CultureEvent) => void;
  wishlist: number[];
  onToggleWishlist: (id: number) => void;
  /** 이동 버튼을 눌렀을 때 (서버 AssistantLink 키) */
  onLink: (key: string) => void;
  /** panel에서 창 닫기 */
  onClose?: () => void;
}

export const AssistantChatView: React.FC<AssistantChatViewProps> = ({
  variant = 'page', onOpenDetail, wishlist, onToggleWishlist, onLink, onClose,
}) => {
  const isPanel = variant === 'panel';
  const [turns, setTurns] = useState<Turn[]>([]);
  const [draft, setDraft] = useState('');
  const [loading, setLoading] = useState(false);
  const [loadingStep, setLoadingStep] = useState(0);
  const inputRef = useRef<HTMLInputElement>(null);
  const bottomRef = useRef<HTMLDivElement>(null);
  const nextId = useRef(1);

  useEffect(() => {
    inputRef.current?.focus();
  }, []);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' });
  }, [turns.length, loading]);

  // 기다리는 동안 진행 문구를 한 단계씩 넘긴다 (마지막 단계에서 멈춤)
  useEffect(() => {
    if (!loading) return;
    setLoadingStep(0);
    const timer = window.setInterval(
      () => setLoadingStep((step) => Math.min(step + 1, LOADING_STEPS.length - 1)),
      LOADING_STEP_MS,
    );
    return () => window.clearInterval(timer);
  }, [loading]);

  const updateTurn = (id: number, patch: Partial<Turn>) =>
    setTurns((list) => list.map((t) => (t.id === id ? { ...t, ...patch } : t)));

  const ask = async (text: string) => {
    const question = text.trim();
    if (!question || loading) return;
    const id = nextId.current++;
    // 앞선 대화를 같이 보내서 "그중에 전시만", "그럼 양도는요?" 같은 이어지는 말을 풀 수 있게 한다
    const history = historyOf(turns);
    setTurns((list) => [
      ...list,
      {
        id, question, kind: null, answer: null, links: [], aiApplied: false, summary: null, notice: null, filters: null,
        totalCount: 0, events: [], expanded: false, refining: false, edited: false,
      },
    ]);
    setDraft('');
    setLoading(true);
    try {
      const result = await askAssistant(question, history);
      updateTurn(id, {
        kind: result.kind,
        answer: result.answer,
        links: result.links.filter((link) => assistantLinkTarget(link.key) !== null),
        aiApplied: result.aiApplied,
        summary: result.summary,
        notice: result.notice,
        filters: result.filters,
        totalCount: result.totalCount,
        events: result.events,
      });
    } catch (error) {
      updateTurn(id, { error: error instanceof ApiError ? error.message : '답을 받지 못했어요. 잠시 후 다시 시도해 주세요.' });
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
  const suggestions = !loading && last?.kind === 'SEARCH' && last.aiApplied ? followUps(last.filters) : [];

  const resetConversation = () => { setTurns([]); setDraft(''); inputRef.current?.focus(); };

  const examples = (
    <div className={`relative grid gap-2 ${isPanel ? 'grid-cols-1' : 'grid-cols-1 sm:grid-cols-2 pt-4'}`}>
      {EXAMPLES.map(({ text, hint, icon: Icon }, i) => (
        <button
          key={text}
          type="button"
          onClick={() => void ask(text)}
          style={{ animationDelay: `${120 + i * 80}ms` }}
          className="ai-ex ai-card-in group flex items-center gap-3 p-3 rounded-2xl bg-white/90 border-2 border-stone-200 hover:border-stone-900 hover:bg-amber-50 hover:-translate-y-0.5 active:translate-y-0 text-left transition-all cursor-pointer"
        >
          <span className="ai-ex-icon flex-shrink-0 w-9 h-9 rounded-xl bg-stone-100 group-hover:bg-amber-400 flex items-center justify-center transition-colors">
            <Icon className="w-4 h-4 text-stone-700 group-hover:text-stone-900" />
          </span>
          <span className="min-w-0">
            <span className="block text-sm font-black text-stone-900 truncate">{text}</span>
            <span className="block text-[11px] font-bold text-stone-500">{hint}</span>
          </span>
        </button>
      ))}
      </div>
  );

  const form = (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        void ask(draft);
      }}
      className={`${isPanel ? '' : 'sticky bottom-3 '}flex items-center gap-2 bg-white border-2 border-stone-900 rounded-2xl pl-3.5 pr-2 py-2 transition-shadow focus-within:ring-4 focus-within:ring-amber-200`}
    >
      <Sparkles className={`w-4 h-4 text-amber-500 flex-shrink-0 ${draft.trim() ? 'ai-twinkle' : ''}`} aria-hidden="true" />
      <input
        ref={inputRef}
        type="text"
        value={draft}
        onChange={(e) => setDraft(e.target.value)}
        maxLength={ASSISTANT_MAX_QUESTION_LENGTH}
        placeholder={turns.length === 0 ? '행사 찾기나 이용 방법을 물어보세요' : '이어서 물어보세요'}
        aria-label="AI 도우미에게 물어볼 내용"
        className="w-full py-1.5 text-sm font-bold text-stone-900 placeholder-stone-400 focus:outline-none bg-transparent"
      />
      {draft.length > ASSISTANT_MAX_QUESTION_LENGTH * 0.8 && (
        <span className="flex-shrink-0 text-[10px] font-bold text-stone-400">{draft.length}/{ASSISTANT_MAX_QUESTION_LENGTH}</span>
      )}
      <button
        type="submit"
        disabled={loading || !draft.trim()}
        aria-label="보내기"
        className={`${!loading && draft.trim() ? 'ai-glow' : ''} flex-shrink-0 w-9 h-9 flex items-center justify-center rounded-xl active:scale-90 bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-stone-950 disabled:bg-stone-100 disabled:border-stone-300 disabled:text-stone-400 cursor-pointer disabled:cursor-default transition-all`}
      >
        <ArrowUp className="w-4 h-4" strokeWidth={3} />
      </button>
    </form>
  );

  return (
    <div className={isPanel ? 'flex flex-col h-full min-h-0' : 'w-full max-w-4xl mx-auto py-2 space-y-4'}>
      <style>{VIEW_STYLE}</style>
      {isPanel ? (
        <div className="flex items-center gap-2.5 px-4 py-3 border-b-2 border-stone-900 bg-amber-50">
          <div className="flex-shrink-0 w-9 h-9 rounded-xl bg-amber-400 border-2 border-stone-900 flex items-center justify-center" aria-hidden="true">
            <Sparkles className="w-4 h-4 text-stone-900" />
          </div>
          <div className="min-w-0">
            <h2 className="text-sm font-black text-stone-900">팝콘 AI 도우미</h2>
            <p className="text-[11px] font-bold text-stone-500 truncate">행사 찾기 · 이용 방법 안내</p>
          </div>
          <div className="ml-auto flex items-center gap-1">
            {turns.length > 0 && (
              <button type="button" disabled={loading} onClick={resetConversation} aria-label="새 대화"
                className="w-8 h-8 rounded-lg hover:bg-amber-100 flex items-center justify-center cursor-pointer disabled:opacity-40">
                <RotateCcw className="w-4 h-4 text-stone-700" />
              </button>
            )}
            {onClose && (
              <button type="button" onClick={onClose} aria-label="AI 도우미 닫기"
                className="w-8 h-8 rounded-lg hover:bg-amber-100 flex items-center justify-center cursor-pointer">
                <X className="w-4 h-4 text-stone-700" />
              </button>
            )}
          </div>
        </div>
      ) : (
      <div className="relative overflow-hidden bg-white border-2 border-stone-900 rounded-3xl p-5 sm:p-6">
        <div className="pointer-events-none absolute inset-0" aria-hidden="true">
          <div className="ai-blob-a absolute -top-16 -right-12 w-52 h-52 rounded-full bg-amber-100" />
          <div className="ai-blob-b absolute top-6 right-32 w-20 h-20 rounded-full bg-orange-100" />
          <div className="ai-blob-b absolute -bottom-10 right-4 w-24 h-24 rounded-full bg-rose-50" />
          {PARTICLES.map(([left, size, duration, delay, shape], i) => (
            <span
              key={i}
              className="ai-particle absolute bottom-2"
              style={{ left: `${left}%`, width: size, height: size, animationDuration: `${duration}s`, animationDelay: `${delay}s` }}
            >
              {shape === 'star' ? (
                <Sparkles className="w-full h-full text-amber-400" />
              ) : (
                <span className={`block w-full h-full rounded-full ${shape === 'ring' ? 'border-2 border-orange-300' : 'bg-amber-300'}`} />
              )}
            </span>
          ))}
        </div>
        <div className="relative flex items-start gap-3.5">
          <div className="relative flex-shrink-0 w-12 h-12">
            <div className="ai-wobble w-12 h-12 rounded-2xl bg-amber-400 border-2 border-stone-900 flex items-center justify-center">
              <Sparkles className="w-6 h-6 text-stone-900" />
            </div>
            <div className="ai-orbit absolute -inset-2.5 pointer-events-none" aria-hidden="true">
              <span className="ai-twinkle absolute -top-0.5 left-1/2 -ml-1 w-2 h-2 rounded-full bg-orange-500" />
            </div>
            <Sparkles className="ai-twinkle absolute -bottom-1.5 -right-2 w-3.5 h-3.5 text-amber-500" style={{ animationDelay: '.9s' }} aria-hidden="true" />
          </div>
          <div className="min-w-0 space-y-1">
            <div className="flex flex-wrap items-center gap-2">
              <h2 className="text-lg sm:text-xl font-black text-stone-900">
                <span className="ai-gradient-text">AI</span> 도우미
              </h2>
              <span className="ai-shine px-2 py-0.5 rounded-full bg-stone-900 text-amber-300 text-[10px] font-black tracking-wide">BETA</span>
            </div>
            <p className="text-xs sm:text-[13px] text-stone-600 leading-relaxed">
              보고 싶은 행사도, 팝콘 이용 방법도 말하듯 물어보세요. 찾은 행사의 조건은 칩으로 보여 드리고, 칩의 X를 누르면 그 조건만 빼고 다시 찾아요.
            </p>
          </div>
          {turns.length > 0 && (
            <button
              type="button"
              disabled={loading}
              onClick={resetConversation}
              className="relative ml-auto flex-shrink-0 inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl border-2 border-stone-900 bg-white hover:bg-stone-100 text-[11px] font-black text-stone-900 cursor-pointer disabled:opacity-40"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              <span className="hidden sm:inline">새 대화</span>
            </button>
          )}
        </div>
        {turns.length === 0 && examples}
      </div>
      )}

      <div className={isPanel ? 'flex-1 min-h-0 overflow-y-auto p-3 space-y-4' : 'bg-white border-2 border-stone-900 rounded-3xl p-4 sm:p-5 space-y-4'} aria-live="polite">
        {turns.length === 0 && isPanel && (
          <div className="space-y-2">
            <p className="text-sm font-bold text-stone-700">안녕하세요! 보고 싶은 행사를 찾아 드리고, 예매·취소·양도·회원가입 같은 팝콘 이용 방법을 알려 드려요.</p>
            {examples}
          </div>
        )}
        {turns.length === 0 && !isPanel && (
          <div className="flex flex-col items-center gap-2 py-8 text-center">
            <div className="ai-bob relative w-14 h-14 rounded-full bg-amber-50 border-2 border-amber-200 flex items-center justify-center">
              <MessageCircle className="w-7 h-7 text-amber-400" />
              <span className="absolute inset-0 flex items-center justify-center gap-0.5 pb-0.5" aria-hidden="true">
                {[0, 1, 2].map((i) => (
                  <span key={i} className="ai-chat-dot w-1 h-1 rounded-full bg-amber-500" style={{ animationDelay: `${i * 0.15}s` }} />
                ))}
              </span>
            </div>
            <p className="text-sm font-bold text-stone-500">위 예시를 누르거나 아래에 질문을 적어 보세요.</p>
            <p className="text-[11px] text-stone-400">행사는 지역·날짜·종류·가격을 한 문장에, 이용 방법은 궁금한 그대로 물어보세요.</p>
          </div>
        )}

        {turns.map((turn) => (
          <div key={turn.id} className="space-y-2.5">
            <div className="flex justify-end ai-slide-r">
              <div className="max-w-[80%] px-4 py-2.5 rounded-2xl rounded-br-md bg-stone-900 text-white text-sm font-bold break-words">
                {turn.question}
              </div>
            </div>

            {turn.error && (
              <div className="flex items-start gap-2 ai-slide-l">
                <AiAvatar />
                <div role="alert" className="px-4 py-3 rounded-2xl rounded-tl-md bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">
                  {turn.error}
                </div>
              </div>
            )}

            {turn.kind === 'HELP' && (
              <div className="flex items-start gap-2 ai-slide-l">
                <AiAvatar />
                <div className="min-w-0 sm:max-w-[92%] p-3.5 rounded-2xl rounded-tl-md bg-amber-50 border-2 border-amber-400 space-y-2.5">
                  <p className="text-sm font-bold text-amber-950 whitespace-pre-line break-words">{turn.answer}</p>
                  {turn.links.length > 0 && (
                    <div className="flex flex-wrap gap-1.5">
                      {turn.links.map((link, i) => (
                        <button
                          key={link.key}
                          type="button"
                          onClick={() => onLink(link.key)}
                          style={{ animationDelay: `${200 + i * 70}ms` }}
                          className="ai-pop inline-flex items-center gap-1 px-3 py-1.5 rounded-full bg-white border-2 border-stone-900 hover:bg-amber-400 text-[11px] font-black text-stone-900 transition-colors cursor-pointer"
                        >
                          {link.label}
                          <ArrowRight className="w-3 h-3" aria-hidden="true" />
                        </button>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            )}

            {turn.kind === 'OFF_TOPIC' && (
              <div className="flex items-start gap-2 ai-slide-l">
                <AiAvatar />
                <div className="min-w-0 sm:max-w-[92%] p-3.5 rounded-2xl rounded-tl-md bg-stone-50 border-2 border-stone-300 space-y-2">
                  <p className="text-sm font-bold text-stone-800">
                    이 질문은 도와드리기 어려워요. 저는 공연·전시·팝업 같은 행사를 찾아 드리고, 팝콘 이용 방법을 안내해 드려요.
                  </p>
                  <p className="text-xs text-stone-500">이렇게 물어보세요.</p>
                  <div className="flex flex-wrap gap-1.5">
                    {EXAMPLES.slice(0, 2).map(({ text }) => (
                      <button
                        key={text}
                        type="button"
                        disabled={loading}
                        onClick={() => void ask(text)}
                        className="px-3 py-1.5 rounded-full bg-white border-2 border-stone-200 hover:border-stone-900 hover:bg-amber-50 text-[11px] font-black text-stone-800 transition-colors cursor-pointer disabled:opacity-40"
                      >
                        {text}
                      </button>
                    ))}
                  </div>
                </div>
              </div>
            )}

            {turn.kind === 'SEARCH' && turn.filters && (
              <div className="flex items-start gap-2 ai-slide-l">
              <AiAvatar />
              <div className="min-w-0 flex-1 sm:max-w-[92%] p-3.5 rounded-2xl rounded-tl-md bg-amber-50 border-2 border-amber-400 space-y-2.5">
                <div className="flex items-start justify-between gap-2 text-sm font-bold text-amber-950">
                  <span>
                    {!turn.aiApplied
                      ? '지금은 AI를 쓸 수 없어 입력한 문장 그대로 행사를 검색했어요.'
                      : turn.edited
                        ? `조건을 바꿔서 ${turn.totalCount}개를 찾았어요`
                        : turn.summary ?? '질문을 아래 조건으로 풀어서 찾았어요.'}
                  </span>
                  <span key={turn.totalCount} className="ai-pop flex-shrink-0 px-2 py-0.5 rounded-full bg-stone-900 text-amber-300 text-[11px] font-black"
                    style={{ animationDelay: '.25s' }}>
                    {turn.totalCount.toLocaleString()}개
                  </span>
                </div>
                {turn.notice && (
                  <div className="px-2.5 py-1.5 rounded-lg bg-orange-100 text-xs font-bold text-orange-800">{turn.notice}</div>
                )}

                {turn.aiApplied && (
                  <div className="flex flex-wrap items-center gap-1.5">
                    {chipsOf(turn.filters).map((chip, i) => (
                      <span
                        key={chip.key}
                        style={{ animationDelay: `${300 + i * 70}ms` }}
                        className="ai-pop inline-flex items-center gap-1 pl-2.5 pr-1 py-1 rounded-full bg-white border-2 border-amber-400 text-[11px] font-black text-amber-950"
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
                    <label className="ai-pop relative inline-flex items-center" style={{ animationDelay: '.5s' }}>
                      <span className="sr-only">정렬</span>
                      <select
                        value={turn.filters.sort}
                        disabled={turn.refining}
                        onChange={(e) => turn.filters && void refine(turn, { ...turn.filters, sort: e.target.value })}
                        className="appearance-none pl-2.5 pr-6 py-1 rounded-full bg-amber-400 border-2 border-stone-900 text-[11px] font-black text-stone-900 cursor-pointer"
                      >
                        {SORT_OPTIONS.map((o) => (
                          <option key={o.value} value={o.value}>
                            {o.label}
                          </option>
                        ))}
                      </select>
                      <ChevronDown className="w-3 h-3 absolute right-2 pointer-events-none text-stone-900" />
                    </label>
                    {turn.refining && (
                      <span className="inline-flex items-center gap-1 text-[11px] font-bold text-stone-500">
                        <Sparkles className="w-3 h-3 text-amber-500 ai-spin" aria-hidden="true" /> 다시 찾는 중…
                      </span>
                    )}
                  </div>
                )}

                {turn.totalCount === 0 ? (
                  <p className="text-xs font-bold text-stone-600">
                    조건에 맞는 행사가 없어요. 칩을 빼서 조건을 넓혀 보세요.
                  </p>
                ) : (
                  <div className={`grid gap-2.5 transition-opacity ${turn.refining ? 'opacity-50' : ''} ${isPanel ? 'grid-cols-2' : turn.expanded ? 'grid-cols-2 sm:grid-cols-3 lg:grid-cols-4' : 'grid-cols-2 sm:grid-cols-4'}`}>
                    {(turn.expanded ? turn.events : turn.events.slice(0, PREVIEW_COUNT)).map((ev, i) => (
                      <CompactCard
                        key={ev.id}
                        event={ev}
                        delay={turn.expanded && i >= PREVIEW_COUNT ? (i - PREVIEW_COUNT) * 45 : 420 + i * 90}
                        liked={wishlist.includes(ev.id)}
                        onOpen={() => onOpenDetail(ev)}
                        onToggleLike={() => onToggleWishlist(ev.id)}
                      />
                    ))}
                    {!turn.expanded && turn.totalCount > PREVIEW_COUNT && (
                      <button
                        type="button"
                        onClick={() => updateTurn(turn.id, { expanded: true })}
                        style={{ animationDelay: `${420 + PREVIEW_COUNT * 90}ms` }}
                        className="ai-card-in border-2 border-dashed border-stone-900 rounded-xl bg-white hover:bg-amber-400 hover:border-solid text-stone-900 flex flex-col items-center justify-center gap-0.5 min-h-24 transition-colors cursor-pointer"
                      >
                        <span className="text-lg font-black">+{(turn.totalCount - PREVIEW_COUNT).toLocaleString()}</span>
                        <span className="text-[11px] font-black">더 보기</span>
                      </button>
                    )}
                  </div>
                )}
                {turn.expanded && turn.totalCount > turn.events.length && (
                  <p className="text-[11px] text-stone-500">상위 {turn.events.length}개만 보여 드려요. 조건을 더 좁혀 보세요.</p>
                )}
              </div>
              </div>
            )}
          </div>
        ))}

        {loading && (
          <div className="flex items-start gap-2 ai-slide-l" role="status">
            <AiAvatar thinking />
            <div className="flex-1 sm:max-w-[92%] p-3.5 rounded-2xl rounded-tl-md bg-amber-50 border-2 border-amber-200 space-y-2.5">
              <div className="flex items-center gap-2 text-sm font-bold text-amber-900">
                <span className="flex gap-1" aria-hidden="true">
                  {[0, 1, 2].map((i) => (
                    <span key={i} className="ai-chat-dot w-1.5 h-1.5 rounded-full bg-amber-600" style={{ animationDelay: `${i * 0.15}s` }} />
                  ))}
                </span>
                <span key={loadingStep} className="ai-status">{LOADING_STEPS[loadingStep]}</span>
              </div>
              <div className="h-1 rounded-full bg-amber-100 overflow-hidden" aria-hidden="true">
                <div className="h-full rounded-full bg-amber-400 transition-all duration-1000 ease-out"
                  style={{ width: `${((loadingStep + 1) / (LOADING_STEPS.length + 1)) * 100}%` }} />
              </div>
              <div className={`grid gap-2.5 ${isPanel ? 'grid-cols-2' : 'grid-cols-2 sm:grid-cols-4'}`}>
                {[0, 1, 2].map((i) => <SkeletonCard key={i} delay={i * 90} />)}
              </div>
            </div>
          </div>
        )}

        {suggestions.length > 0 && (
          <div className="flex flex-wrap items-center gap-1.5 pt-1 pl-10">
            <span className="text-[11px] font-black text-stone-500 mr-1">이어서 물어보기</span>
            {suggestions.map((s, i) => (
              <button
                key={s}
                type="button"
                onClick={() => void ask(s)}
                style={{ animationDelay: `${700 + i * 80}ms` }}
                className="ai-pop px-3 py-1.5 rounded-full bg-white border-2 border-stone-200 hover:border-stone-900 hover:bg-amber-50 text-[11px] font-black text-stone-800 transition-colors cursor-pointer"
              >
                {s}
              </button>
            ))}
          </div>
        )}

        {!isPanel && form}
        <div ref={bottomRef} />
      </div>
      {isPanel && <div className="p-3 border-t-2 border-stone-200">{form}</div>}
    </div>
  );
};
