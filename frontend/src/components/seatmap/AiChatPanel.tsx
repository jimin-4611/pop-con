// [T-02] AI와 대화하며 좌석 배치도 만들기. 답이 오면 배치도에 바로 반영한다 (되돌리기로 돌아갈 수 있다).
import { useEffect, useRef, useState, type KeyboardEvent } from 'react';
import { LoaderCircle, RotateCcw, SendHorizontal, Sparkles } from 'lucide-react';
import { chatSeatMap, type SeatMapChatTurn } from '../../api/seatMap';
import { applyChatResult, deriveSeats, type SeatMapDraft } from './model';
import { ghostButton, inputClass, primaryButton } from './styles';

interface ChatMessage extends SeatMapChatTurn {
  id: number;
  /** 이 답으로 배치도가 바뀌었을 때의 요약 */
  applied?: string;
}

interface Props {
  draft: SeatMapDraft;
  /** 편집기가 지금 배치도에서 찾은 문제. AI에게 함께 알려 준다 */
  problems: readonly string[];
  /** AI가 바꾼 배치도를 편집기에 반영한다 */
  onChange(next: SeatMapDraft): void;
}

const TEXT_MAX = 1000;
const examples = [
  '1층에 3구역, 구역마다 10열 12석으로 만들어 줘',
  '가운데 구역은 VIP석, 양옆은 R석으로 해 줘',
  '2층에 5열짜리 구역 3개를 추가해 줘',
  'VIP석 15만원, R석 11만원으로 해 줘',
  '2층은 계단식으로 해 줘',
];

export function AiChatPanel({ draft, problems, onChange }: Props) {
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [input, setInput] = useState('');
  const [waiting, setWaiting] = useState(false);
  const [error, setError] = useState('');
  const request = useRef<AbortController | null>(null);
  const nextId = useRef(1);
  const latest = useRef({ draft, problems });
  const log = useRef<HTMLDivElement>(null);

  useEffect(() => { latest.current = { draft, problems }; }, [draft, problems]);
  useEffect(() => () => request.current?.abort(), []);
  useEffect(() => {
    log.current?.scrollTo({ top: log.current.scrollHeight });
  }, [messages, waiting, error]);

  async function ask(history: ChatMessage[]) {
    const controller = new AbortController();
    request.current = controller;
    setError('');
    setWaiting(true);
    try {
      const result = await chatSeatMap(history.map(({ role, text }) => ({ role, text })), latest.current.draft, latest.current.problems,
        controller.signal);
      const before = latest.current.draft;
      const next = applyChatResult(before, result.analysis, result.prices, result.rises, result.tilts);
      let applied: string | undefined;
      if (next !== before) {
        onChange(next);
        const derived = deriveSeats(next);
        const layoutChanged = result.analysis !== null && next.facilities !== before.facilities;
        const what = layoutChanged
          ? `배치도에 반영했어요 · 구역 ${next.sections.length}개 · ${derived.seats.length.toLocaleString('ko-KR')}석`
          : `${[next.grades !== before.grades && '가격', result.rises.length > 0 && '열 단차', result.tilts.length > 0 && '기울기·굴곡'].filter(Boolean).join('·')} 변경을 반영했어요`;
        // 반영한 뒤에도 남은 문제는 바로 알려서 이어서 고쳐 달라고 할 수 있게 한다
        applied = derived.problems.length ? `${what} · 확인할 것 ${derived.problems.length}개` : what;
      }
      setMessages([...history, { id: nextId.current++, role: 'assistant', text: result.reply || '완료했어요.', applied }]);
    } catch (problem) {
      if (!controller.signal.aborted) setError(problem instanceof Error ? problem.message : 'AI가 답하지 못했어요. 잠시 후 다시 시도해 주세요.');
    } finally {
      if (request.current === controller) {
        request.current = null;
        setWaiting(false);
      }
    }
  }

  function send(text: string) {
    const trimmed = text.trim().slice(0, TEXT_MAX);
    if (!trimmed || waiting) return;
    const history: ChatMessage[] = [...messages, { id: nextId.current++, role: 'user', text: trimmed }];
    setMessages(history);
    setInput('');
    void ask(history);
  }

  function reset() {
    request.current?.abort();
    request.current = null;
    setWaiting(false);
    setMessages([]);
    setError('');
  }

  function keyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    // 한글 조합 중의 Enter는 글자를 확정하는 키라 보내지 않는다
    if (event.key !== 'Enter' || event.shiftKey || event.nativeEvent.isComposing) return;
    event.preventDefault();
    send(input);
  }

  const lastIsUser = messages[messages.length - 1]?.role === 'user';

  return (
    <section aria-label="AI 대화" className="flex h-full min-h-0 flex-col">
      <div className="flex h-10 shrink-0 items-center justify-between gap-2 px-3">
        <h2 className="flex min-w-0 items-center gap-1.5 truncate text-xs font-bold text-stone-600"><Sparkles size={14} className="shrink-0 text-amber-600" />말로 만들고 고치기</h2>
        <button type="button" onClick={reset} disabled={!messages.length && !error} className={`${ghostButton} shrink-0 px-2 py-1 text-xs`}>
          <RotateCcw size={13} />새 대화
        </button>
      </div>

      <div ref={log} role="log" aria-live="polite" aria-label="대화 내용" className="min-h-0 flex-1 space-y-2.5 overflow-y-auto px-3 pb-3">
        {!messages.length && (
          <div className="space-y-2.5">
            <p className="rounded-2xl border border-stone-200 bg-white px-3 py-2.5 text-sm text-stone-700">
              만들고 싶은 공연장을 말로 알려 주세요. 층·구역·열·좌석 수·등급을 말하면 배치도를 만들어 3D로 바로 보여 드려요.
              만든 뒤에도 계속 말로 고칠 수 있어요.
            </p>
            <ul className="space-y-1.5">
              {examples.map(example => (
                <li key={example}>
                  <button type="button" onClick={() => send(example)} disabled={waiting}
                    className="w-full cursor-pointer rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-left text-sm hover:bg-amber-100 focus-visible:outline-2 focus-visible:outline-amber-600">
                    {example}
                  </button>
                </li>
              ))}
            </ul>
          </div>
        )}
        {messages.map(message => (
          <div key={message.id} className={`flex ${message.role === 'user' ? 'justify-end' : 'justify-start'}`}>
            <div className={`max-w-[88%] whitespace-pre-wrap break-words rounded-2xl px-3 py-2 text-sm ${message.role === 'user'
              ? 'bg-stone-900 text-white' : 'border border-stone-200 bg-white text-stone-900'}`}>
              <span className="sr-only">{message.role === 'user' ? '나: ' : 'AI: '}</span>
              {message.text}
              {message.applied && (
                <p className="mt-1.5 rounded-lg bg-emerald-50 px-2 py-1 text-xs font-bold text-emerald-800">{message.applied}</p>
              )}
            </div>
          </div>
        ))}
        {waiting && (
          <div className="flex items-center gap-2 rounded-2xl border border-amber-200 bg-amber-50 px-3 py-2 text-sm">
            <LoaderCircle size={15} className="shrink-0 animate-spin" />
            <span className="min-w-0 flex-1">배치도를 만들고 있어요. 큰 배치도는 1~2분 걸려요.</span>
            <button type="button" onClick={() => { request.current?.abort(); request.current = null; setWaiting(false); }}
              className={`${ghostButton} px-2 py-1 text-xs`}>취소</button>
          </div>
        )}
        {error && (
          <div role="alert" className="space-y-1.5 rounded-2xl border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-900">
            <p>{error}</p>
            {lastIsUser && <button type="button" onClick={() => void ask(messages)} className={`${ghostButton} px-2 py-1 text-xs`}>다시 시도</button>}
          </div>
        )}
        {!waiting && !error && lastIsUser && (
          <button type="button" onClick={() => void ask(messages)} className={`${ghostButton} px-2 py-1 text-xs`}>이 요청 다시 보내기</button>
        )}
      </div>

      <form className="shrink-0 space-y-1.5 border-t border-stone-200 bg-white p-3" onSubmit={event => { event.preventDefault(); send(input); }}>
        <label htmlFor="seatmap-ai-chat-input" className="sr-only">AI에게 보낼 말</label>
        <textarea id="seatmap-ai-chat-input" rows={3} maxLength={TEXT_MAX} value={input} onChange={event => setInput(event.target.value)}
          onKeyDown={keyDown} placeholder="예: 1층 가운데 구역 뒤에 3열 더 넣어 줘" className={`${inputClass} resize-none`} />
        <div className="flex items-center justify-between gap-2">
          <p className="text-xs text-stone-500">Enter로 보내기 · Shift+Enter 줄바꿈</p>
          <button type="submit" disabled={waiting || !input.trim()} className={`${primaryButton} px-3 py-1.5`}>
            <SendHorizontal size={14} />보내기
          </button>
        </div>
        <p className="text-xs text-stone-500">AI가 모양을 바꾼 구역은 좌석별로 칠한 등급과 뺀 좌석이 지워져요. 되돌리기(Ctrl+Z)로 돌아올 수 있어요.</p>
      </form>
    </section>
  );
}
