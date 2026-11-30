import { browserPollEnv, type PollEnv } from './poll';

/**
 * [T-18] 대기실 신호용 타이머. 서버는 45초 동안 신호가 없으면 대기에서 뺀다.
 * 크롬은 오래 숨겨진 탭의 setTimeout 연쇄를 1분 간격으로 깨워서 신호가 끊기므로, 워커 타이머로 예약한다.
 * 워커를 못 쓰는 브라우저는 일반 타이머를 쓴다.
 */

let worker: Worker | null | undefined;
let nextId = 1;
const callbacks = new Map<number, () => void>();

function timerWorker(): Worker | null {
  if (worker !== undefined) return worker;
  try {
    worker = new Worker(new URL('./timerWorker.ts', import.meta.url), { type: 'module' });
    worker.onmessage = (event: MessageEvent<number>) => {
      const fn = callbacks.get(event.data);
      callbacks.delete(event.data);
      fn?.();
    };
    worker.onerror = () => {
      // 워커가 죽으면 기다리던 예약을 일반 타이머로 넘긴다
      worker?.terminate();
      worker = null;
      const pending = [...callbacks.values()];
      callbacks.clear();
      pending.forEach(fn => setTimeout(fn, 0));
    };
  } catch {
    worker = null;
  }
  return worker;
}

type Handle = { worker: number } | { plain: ReturnType<typeof setTimeout> };

export const backgroundPollEnv: PollEnv = {
  ...browserPollEnv,
  setTimer(fn, ms): Handle {
    const target = timerWorker();
    if (!target) return { plain: setTimeout(fn, ms) };
    const id = nextId++;
    callbacks.set(id, fn);
    target.postMessage({ id, ms });
    return { worker: id };
  },
  clearTimer(handle) {
    const value = handle as Handle;
    if ('plain' in value) {
      clearTimeout(value.plain);
      return;
    }
    callbacks.delete(value.worker);
    worker?.postMessage({ id: value.worker, cancel: true });
  },
};
