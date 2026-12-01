import React, { useEffect, useRef, useState } from 'react';
import { Sparkles } from 'lucide-react';
import { ChunkBoundary } from '../ChunkBoundary';
import { lazyNamed } from '../../utils/lazyNamed';
import type { CultureEvent } from '../../types';

const AssistantChatView = lazyNamed(() => import('../AssistantChatView'), 'AssistantChatView');

/** 이 너비 아래에서는 창이 화면을 거의 다 덮으므로, 다른 화면으로 옮겨 갈 때 창을 닫는다 */
const NARROW_SCREEN = '(max-width: 639px)';

interface AssistantLauncherProps {
  /** AI 도우미 전체 화면에 있을 때처럼 버튼을 감출 때 (열어 둔 대화는 그대로 남는다) */
  hidden: boolean;
  onOpenDetail: (event: CultureEvent) => void;
  wishlist: number[];
  onToggleWishlist: (id: number) => void;
  onLink: (key: string) => void;
}

/**
 * [S] 모든 화면 오른쪽 아래의 AI 도우미 버튼과 작은 대화창. 처음 연 뒤에는 닫아도 대화가 남는다.
 */
export const AssistantLauncher: React.FC<AssistantLauncherProps> = ({ hidden, onOpenDetail, wishlist, onToggleWishlist, onLink }) => {
  const [open, setOpen] = useState(false);
  const [mounted, setMounted] = useState(false);
  const panelRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    panelRef.current?.querySelector('input')?.focus();
    // 로그인 창처럼 위에 뜬 다른 창을 닫는 Esc에는 반응하지 않는다
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && panelRef.current?.contains(document.activeElement)) setOpen(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open]);

  const closeOnNarrowScreen = () => {
    if (window.matchMedia(NARROW_SCREEN).matches) setOpen(false);
  };

  return (
    <div className={hidden ? 'hidden' : undefined}>
      {!open && (
        <button
          type="button"
          onClick={() => { setMounted(true); setOpen(true); }}
          aria-label="AI 도우미 열기"
          className="fixed right-4 bottom-4 z-40 inline-flex items-center gap-2 pl-3 pr-4 py-3 rounded-full bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-sm font-black text-stone-900 shadow-[3px_3px_0_0_#1c1917] hover:-translate-y-0.5 active:translate-y-0 transition-transform cursor-pointer"
        >
          <Sparkles className="w-5 h-5" aria-hidden="true" />
          <span className="hidden sm:inline">AI 도우미</span>
        </button>
      )}
      {mounted && (
        <div
          ref={panelRef}
          role="dialog"
          aria-label="팝콘 AI 도우미"
          className={open
            ? 'fixed z-40 inset-x-2 bottom-2 top-16 sm:inset-auto sm:right-4 sm:bottom-4 sm:w-[400px] sm:h-[min(640px,calc(100vh-6rem))] flex flex-col bg-white border-2 border-stone-900 rounded-3xl overflow-hidden shadow-[4px_4px_0_0_#1c1917]'
            : 'hidden'}
        >
          <ChunkBoundary variant="overlay">
            <AssistantChatView
              variant="panel"
              onClose={() => setOpen(false)}
              onOpenDetail={(event) => { closeOnNarrowScreen(); onOpenDetail(event); }}
              wishlist={wishlist}
              onToggleWishlist={onToggleWishlist}
              onLink={(key) => { closeOnNarrowScreen(); onLink(key); }}
            />
          </ChunkBoundary>
        </div>
      )}
    </div>
  );
};
