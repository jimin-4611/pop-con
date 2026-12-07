import { useEffect, useRef, useSyncExternalStore } from 'react';

/**
 * 스스로 열리는 창(다른 화면 안이나 App 바깥 줄에서 여는 창)이 떠 있는지 App에 알린다.
 * App은 이 값도 보고 뒤쪽 화면(PageShell)을 inert로 막는다. App이 직접 여는 창은 ModalLayer·appModalOpen을 쓴다.
 * 창은 PageShell 바깥에 그려야 한다 (안에 있으면 창까지 막힌다). 화면 안에서 여는 창은 createPortal로 body에 그린다.
 */
let openCount = 0;
const listeners = new Set<() => void>();

function emit() {
  listeners.forEach(listener => listener());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => { listeners.delete(listener); };
}

/** open인 동안 뒤쪽 화면을 막아 달라고 알린다 */
export function useBlockBackground(open: boolean) {
  useEffect(() => {
    if (!open) return;
    openCount += 1;
    emit();
    return () => {
      openCount -= 1;
      emit();
    };
  }, [open]);
}

/** App: 스스로 열리는 창이 하나라도 떠 있는지 */
export function useBackgroundBlocked(): boolean {
  return useSyncExternalStore(subscribe, () => openCount > 0);
}

/** open인 동안 Esc로 닫는다 (창 안에 포커스가 없어도) */
export function useEscapeToClose(open: boolean, onClose: () => void) {
  const latest = useRef(onClose);
  latest.current = onClose;
  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') latest.current();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open]);
}
