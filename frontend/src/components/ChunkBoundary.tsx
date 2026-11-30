import { Component, Suspense, type ErrorInfo, type ReactNode } from 'react';
import { RefreshCw } from 'lucide-react';
import { isChunkLoadError } from '../utils/chunkReload';

/**
 * 나눠 받는 화면(lazy) 주변의 로딩 표시와 오류 경계. 이 경계 밖(상단 메뉴 등)은 그대로 남는다.
 * resetKey가 바뀌면(다른 탭으로 이동 등) 오류 표시를 지우고 다시 그린다.
 */

interface Props {
  children: ReactNode;
  /** 로딩 중 표시. 창(모달)은 null */
  fallback?: ReactNode;
  resetKey?: unknown;
  /** 'overlay'면 화면 아래 작은 알림으로 */
  variant?: 'page' | 'overlay';
}

interface State {
  error: unknown;
  resetKey: unknown;
}

export class ChunkBoundary extends Component<Props, State> {
  state: State = { error: null, resetKey: this.props.resetKey };

  static getDerivedStateFromError(error: unknown): Partial<State> {
    return { error };
  }

  static getDerivedStateFromProps(props: Props, state: State): Partial<State> | null {
    return Object.is(props.resetKey, state.resetKey) ? null : { error: null, resetKey: props.resetKey };
  }

  componentDidCatch(error: unknown, info: ErrorInfo) {
    console.error('화면을 그리지 못했어요.', error, info.componentStack);
  }

  render() {
    const { error } = this.state;
    if (error === null) {
      return <Suspense fallback={this.props.fallback ?? null}>{this.props.children}</Suspense>;
    }
    const stale = isChunkLoadError(error);
    const text = stale ? '새 버전이 있어요. 새로고침해 주세요.' : '화면을 표시하지 못했어요. 새로고침해 주세요.';
    const button = (
      <button type="button" onClick={() => window.location.reload()}
        className="inline-flex shrink-0 cursor-pointer items-center gap-1.5 rounded-lg bg-stone-900 px-3 py-2 text-sm font-bold text-white hover:bg-stone-700">
        <RefreshCw size={14} aria-hidden="true" /> 새로고침
      </button>
    );
    if (this.props.variant === 'overlay') {
      return (
        <div role="alert" className="fixed inset-x-4 bottom-4 z-[110] mx-auto flex max-w-md items-center gap-3 rounded-xl border border-stone-300 bg-white p-4 text-sm text-stone-800 shadow-lg">
          <p className="min-w-0 flex-1 break-words">{text}</p>
          {button}
        </div>
      );
    }
    return (
      <div role="alert" className="mx-auto max-w-md space-y-3 rounded-2xl border border-stone-200 bg-white p-6 text-center">
        <p className="text-sm font-semibold text-stone-800">{text}</p>
        {button}
      </div>
    );
  }
}

export const pageFallback = <p role="status" className="p-6 text-center text-sm text-stone-500">화면을 불러오는 중…</p>;
