// [T-02] 좌석 배치 편집 창과 행사 등록 화면이 주고받는 메시지. 같은 출처의 서로 아는 창끼리만 받는다.
import { useCallback, useEffect, useRef, useState } from 'react';
import { parseDraft, type SeatMapDraft } from './model';

export const SEAT_MAP_EDITOR_PARAM = 'seatmap-editor';
const WINDOW_NAME = 'popcon-seatmap-editor';
const TAG = 'popcon:seatmap-editor';

export type EditorMessage =
  | { type: 'ready' }
  | { type: 'init'; draft: SeatMapDraft | null }
  | { type: 'apply'; draft: SeatMapDraft }
  | { type: 'applied' };

export function sendEditorMessage(target: Window, message: EditorMessage) {
  target.postMessage({ tag: TAG, ...message }, window.location.origin);
}

/** 다른 창에서 온 값은 믿지 않는다. 보낸 창·출처를 확인하고 초안은 다시 읽는다 */
export function readEditorMessage(event: MessageEvent, from: Window | null): EditorMessage | null {
  if (!from || event.source !== from || event.origin !== window.location.origin) return null;
  const data: unknown = event.data;
  if (typeof data !== 'object' || data === null) return null;
  const { tag, type, draft } = data as { tag?: unknown; type?: unknown; draft?: unknown };
  if (tag !== TAG) return null;
  if (type === 'ready' || type === 'applied') return { type };
  if (type === 'init') return { type, draft: parseDraft(draft) };
  if (type === 'apply') {
    const parsed = parseDraft(draft);
    return parsed && { type, draft: parsed };
  }
  return null;
}

/** 행사 등록 화면 쪽. 편집 창을 열고, 창이 보낸 배치를 onApply로 넘긴다 */
export function useSeatMapEditorWindow(initial: SeatMapDraft | undefined, onApply: (draft: SeatMapDraft) => void) {
  const popup = useRef<Window | null>(null);
  const latest = useRef({ initial, onApply });
  const [isOpen, setIsOpen] = useState(false);

  useEffect(() => {
    latest.current = { initial, onApply };
  });

  useEffect(() => {
    if (!isOpen) return;
    function onMessage(event: MessageEvent) {
      const target = popup.current;
      const message = readEditorMessage(event, target);
      if (!message || !target) return;
      if (message.type === 'ready') sendEditorMessage(target, { type: 'init', draft: latest.current.initial ?? null });
      if (message.type === 'apply') {
        latest.current.onApply(message.draft);
        sendEditorMessage(target, { type: 'applied' });
      }
    }
    window.addEventListener('message', onMessage);
    const watch = window.setInterval(() => {
      if (popup.current?.closed) {
        popup.current = null;
        setIsOpen(false);
      }
    }, 500);
    return () => {
      window.removeEventListener('message', onMessage);
      window.clearInterval(watch);
    };
  }, [isOpen]);

  useEffect(() => () => popup.current?.close(), []);

  /** 창을 열거나 이미 열린 창을 앞으로 가져온다. 브라우저가 막으면 false */
  const open = useCallback(() => {
    if (popup.current && !popup.current.closed) {
      popup.current.focus();
      return true;
    }
    // Spring은 /popspot/ 를 index.html로 넘기면서 쿼리를 버리므로 index.html을 직접 연다
    const opened = window.open(`${import.meta.env.BASE_URL}index.html?${SEAT_MAP_EDITOR_PARAM}=1`, WINDOW_NAME, 'popup,width=1440,height=900');
    if (!opened) return false;
    popup.current = opened;
    setIsOpen(true);
    return true;
  }, []);

  return { isOpen, open };
}
