// [T-02] 좌석 배치 편집 창과 행사 등록 화면이 주고받는 메시지. 같은 출처의 서로 아는 창끼리만 받는다.
import { useCallback, useEffect, useRef, useState } from 'react';
import { parseDraft, type SeatMapDraft } from './model';
import { newId } from '../../utils/newId';

export const SEAT_MAP_EDITOR_PARAM = 'seatmap-editor';
const WINDOW_NAME = 'popcon-seatmap-editor';
const WINDOW_FEATURES = 'popup,width=1440,height=900';
const TAG = 'popcon:seatmap-editor';
const REASON_MAX_LENGTH = 300;
/** 편집 창이 행사 등록 화면에 "아직 열려 있다"고 알리는 간격. 등록 화면이 새로 고쳐져도 이 신호로 창을 다시 찾는다 */
export const EDITOR_PING_INTERVAL_MS = 2000;

export type EditorMessage =
  | { type: 'ready' }
  | { type: 'ping' }
  | { type: 'init'; draft: SeatMapDraft | null }
  | { type: 'apply'; draft: SeatMapDraft }
  | { type: 'applied' }
  | { type: 'rejected'; reason: string };

/** 받은 쪽에서 본 메시지. 다른 창이 보낸 초안은 다시 읽고, 못 읽으면 draft가 null이다 */
type ReceivedMessage =
  | Exclude<EditorMessage, { type: 'apply' }>
  | { type: 'apply'; draft: SeatMapDraft | null };

const editorUrl = () => `${import.meta.env.BASE_URL}index.html?${SEAT_MAP_EDITOR_PARAM}=1`;

export function sendEditorMessage(target: Window, message: EditorMessage) {
  target.postMessage({ tag: TAG, ...message }, window.location.origin);
}

/** 다른 창에서 온 값은 믿지 않는다. 출처와 보낸 창(isSender)을 확인하고 초안은 다시 읽는다 */
export function readEditorMessage(event: MessageEvent, isSender: (source: Window) => boolean): ReceivedMessage | null {
  if (event.origin !== window.location.origin || !isWindow(event.source) || !isSender(event.source)) return null;
  const data: unknown = event.data;
  if (typeof data !== 'object' || data === null) return null;
  const { tag, type, draft, reason } = data as { tag?: unknown; type?: unknown; draft?: unknown; reason?: unknown };
  if (tag !== TAG) return null;
  if (type === 'ready' || type === 'ping' || type === 'applied') return { type };
  if (type === 'init' || type === 'apply') return { type, draft: parseDraft(draft) };
  if (type === 'rejected') return { type, reason: typeof reason === 'string' ? reason.slice(0, REASON_MAX_LENGTH) : '' };
  return null;
}

function isWindow(source: MessageEventSource | null): source is Window {
  return source !== null && 'postMessage' in source && 'closed' in source;
}

/** 이 화면이 연 좌석 편집 창인지. 같은 출처일 때만 부른다 (다른 출처 창의 속성은 읽을 수 없다) */
function isOwnEditor(candidate: Window): boolean {
  try {
    return candidate.opener === window && new URL(candidate.location.href).searchParams.has(SEAT_MAP_EDITOR_PARAM);
  } catch {
    return false;
  }
}

/**
 * 행사 등록 화면 쪽. 편집 창을 열고, 창이 보낸 배치를 onApply로 넘긴다.
 * onApply는 적용하지 못한 이유를 돌려준다 (적용했으면 null). 그 이유는 편집 창에 그대로 보인다.
 * 등록 화면이 다른 탭으로 바뀌거나 새로 고쳐져도 편집 창은 닫지 않는다. 창이 보내는 신호로 다시 연결한다.
 */
export function useSeatMapEditorWindow(initial: SeatMapDraft | undefined, onApply: (draft: SeatMapDraft) => string | null) {
  const popup = useRef<Window | null>(null);
  const latest = useRef({ initial, onApply });
  const [isOpen, setIsOpen] = useState(false);

  useEffect(() => {
    latest.current = { initial, onApply };
  });

  const adopt = useCallback((target: Window) => {
    popup.current = target;
    setIsOpen(true);
  }, []);

  useEffect(() => {
    function onMessage(event: MessageEvent) {
      const known = popup.current;
      const message = readEditorMessage(event, source => source === known || isOwnEditor(source));
      if (!message) return;
      const target = event.source as Window;
      if (target !== known) adopt(target);
      if (message.type === 'ready') sendEditorMessage(target, { type: 'init', draft: latest.current.initial ?? null });
      if (message.type === 'apply') {
        const problem = message.draft
          ? latest.current.onApply(message.draft)
          : '좌석 배치를 읽지 못했어요. 편집 창을 닫고 다시 열어 주세요.';
        sendEditorMessage(target, problem ? { type: 'rejected', reason: problem } : { type: 'applied' });
        // 적용하면 편집 창은 스스로 닫힌다. 닫힘 확인(0.5초)을 기다리지 않고 바로 다음 단계로 갈 수 있게 한다
        if (!problem) {
          popup.current = null;
          setIsOpen(false);
        }
      }
    }
    window.addEventListener('message', onMessage);
    return () => window.removeEventListener('message', onMessage);
  }, [adopt]);

  useEffect(() => {
    if (!isOpen) return;
    const watch = window.setInterval(() => {
      if (!popup.current || popup.current.closed) {
        popup.current = null;
        setIsOpen(false);
      }
    }, 500);
    return () => window.clearInterval(watch);
  }, [isOpen]);

  /** 창을 열거나 이미 열린 창을 앞으로 가져온다. 브라우저가 막으면 false */
  const open = useCallback(() => {
    const current = popup.current;
    if (current && !current.closed) {
      current.focus();
      return true;
    }
    // 같은 이름의 창이 남아 있으면(이 화면을 새로 고친 뒤 등) 그 창을 그대로 쓴다. 주소를 다시 열면 편집하던 배치가 지워진다
    let target = window.open('', WINDOW_NAME, WINDOW_FEATURES);
    if (!target) return false;
    if (!isOwnEditor(target)) {
      let isBlank = false;
      try {
        isBlank = target.location.href === 'about:blank';
      } catch {
        isBlank = false;
      }
      // 다른 등록 화면이 연 편집 창이면 건드리지 않고 새 창을 따로 연다
      if (!isBlank) target = window.open(editorUrl(), `${WINDOW_NAME}-${newId()}`, WINDOW_FEATURES);
      else target.location.replace(editorUrl());
      if (!target) return false;
    }
    adopt(target);
    target.focus();
    return true;
  }, [adopt]);

  /** 등록 내용을 통째로 바꿀 때(임시저장 불러오기, 수정할 행사 다시 읽기 등) 옛 배치로 덮어쓰지 않게 창을 닫는다 */
  const close = useCallback(() => {
    popup.current?.close();
    popup.current = null;
    setIsOpen(false);
  }, []);

  return { isOpen, open, close };
}
