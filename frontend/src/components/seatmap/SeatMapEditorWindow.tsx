// [T-02] 좌석 배치 편집 창. 행사 등록 화면이 새 창으로 열고, 배치 적용을 누르면 그 화면으로 돌려보낸다.
import { useCallback, useEffect, useRef, useState } from 'react';
import { SeatMapEditor } from './SeatMapEditor';
import { readEditorMessage, sendEditorMessage } from './editorWindow';
import type { SeatMapDraft } from './model';

type Link =
  | { status: 'connecting' }
  | { status: 'ready'; initial: SeatMapDraft | undefined }
  | { status: 'lost' };

const CONNECT_TIMEOUT_MS = 5000;
const APPLY_TIMEOUT_MS = 3000;

const openerWindow = (): Window | null => {
  const opener = window.opener as Window | null;
  return opener && !opener.closed ? opener : null;
};

export function SeatMapEditorWindow() {
  const [link, setLink] = useState<Link>(() => (openerWindow() ? { status: 'connecting' } : { status: 'lost' }));
  const [applyFailed, setApplyFailed] = useState(false);
  const dirty = useRef(false);
  const applied = useRef(false);
  const applyTimer = useRef(0);

  useEffect(() => {
    document.title = '좌석 배치 편집 · 팝콘';
    const opener = openerWindow();
    if (!opener) return;
    function onMessage(event: MessageEvent) {
      const message = readEditorMessage(event, openerWindow());
      if (message?.type === 'init') {
        setLink(current => (current.status === 'connecting' ? { status: 'ready', initial: message.draft ?? undefined } : current));
      }
      if (message?.type === 'applied') {
        applied.current = true;
        window.clearTimeout(applyTimer.current);
        window.close();
      }
    }
    window.addEventListener('message', onMessage);
    sendEditorMessage(opener, { type: 'ready' });
    const timeout = window.setTimeout(
      () => setLink(current => (current.status === 'connecting' ? { status: 'lost' } : current)), CONNECT_TIMEOUT_MS);
    return () => {
      window.removeEventListener('message', onMessage);
      window.clearTimeout(timeout);
      window.clearTimeout(applyTimer.current);
    };
  }, []);

  useEffect(() => {
    function beforeUnload(event: BeforeUnloadEvent) {
      if (dirty.current && !applied.current) event.preventDefault();
    }
    window.addEventListener('beforeunload', beforeUnload);
    return () => window.removeEventListener('beforeunload', beforeUnload);
  }, []);

  const setDirty = useCallback((value: boolean) => { dirty.current = value; }, []);

  function apply(draft: SeatMapDraft) {
    const opener = openerWindow();
    if (!opener) throw new Error('행사 등록 화면이 닫혀 있어요. 그 화면에서 좌석 배치를 다시 열어 주세요.');
    setApplyFailed(false);
    sendEditorMessage(opener, { type: 'apply', draft });
    window.clearTimeout(applyTimer.current);
    applyTimer.current = window.setTimeout(() => setApplyFailed(true), APPLY_TIMEOUT_MS);
  }

  if (link.status !== 'ready') {
    return (
      <main className="grid h-dvh place-items-center bg-stone-50 p-6 text-center text-stone-900">
        {link.status === 'connecting'
          ? <p role="status" className="text-sm text-stone-600">편집기를 불러오는 중…</p>
          : <div className="space-y-2">
            <h1 className="text-lg font-bold">행사 등록 화면과 연결되지 않았어요</h1>
            <p className="text-sm text-stone-600">행사 등록 화면의 ‘좌석 배치’에서 편집 창을 다시 열어 주세요.</p>
          </div>}
      </main>
    );
  }

  return (
    <div className="flex h-dvh flex-col">
      {applyFailed && (
        <p role="alert" className="shrink-0 border-b border-rose-200 bg-rose-50 px-4 py-2 text-sm text-rose-900">
          행사 등록 화면에서 응답이 없어 배치를 넘기지 못했어요. 그 화면이 열려 있는지 확인하고 다시 ‘배치 적용’을 눌러 주세요.
        </p>
      )}
      <SeatMapEditor initial={link.initial} onApply={apply} onCancel={() => window.close()} onDirtyChange={setDirty} />
    </div>
  );
}
