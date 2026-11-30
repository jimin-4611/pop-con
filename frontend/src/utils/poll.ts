/**
 * 주기 조회 공통. setInterval 대신 앞 요청이 끝난 뒤에 다음 요청을 예약한다 (응답이 느려도 요청이 쌓이지 않게).
 * 요청마다 제한 시간을 두고, 기본으로 탭이 숨겨진 동안은 멈췄다가 다시 보이면 바로 한 번 읽는다.
 */

/** 타이머·화면 표시 상태. 테스트와 백그라운드 타이머(대기실)에서 바꿔 끼운다 */
export interface PollEnv {
  setTimer(fn: () => void, ms: number): unknown;
  clearTimer(handle: unknown): void;
  isHidden(): boolean;
  onVisibilityChange(fn: () => void): () => void;
}

export interface PollOptions {
  /**
   * 한 번 읽기. 숫자를 돌려주면 그만큼 뒤에 다음 요청, null이면 멈춘다. 아무것도 안 돌려주면 delayMs.
   * 던진 오류는 무시하고 다음 주기에 다시 읽는다 (화면 오류 표시는 run 안에서 한다).
   */
  run: (signal: AbortSignal) => Promise<number | null | void>;
  /** 다음 요청까지 대기 시간. 함수면 지금까지 끝난 요청 수를 받아 정한다 (점점 늘리기) */
  delayMs: number | ((completed: number) => number);
  /** 요청 하나의 제한 시간. 지나면 그 요청을 끊고 다음 주기로 */
  timeoutMs?: number;
  /** 이만큼 읽고도 끝나지 않으면 멈추고 onExhausted */
  maxAttempts?: number;
  onExhausted?: () => void;
  /** 기본 true. false면 숨겨진 탭에서도 계속 읽는다 (대기실 신호처럼 끊기면 안 되는 것) */
  pauseWhenHidden?: boolean;
  /** 기본 true. false면 첫 요청도 delayMs 뒤에 */
  immediate?: boolean;
  env?: PollEnv;
}

/** 요청 하나의 기본 제한 시간 */
export const POLL_REQUEST_TIMEOUT_MS = 5000;

export const browserPollEnv: PollEnv = {
  setTimer: (fn, ms) => setTimeout(fn, ms),
  clearTimer: handle => clearTimeout(handle as ReturnType<typeof setTimeout>),
  isHidden: () => typeof document !== 'undefined' && document.visibilityState === 'hidden',
  onVisibilityChange: fn => {
    if (typeof document === 'undefined') return () => undefined;
    document.addEventListener('visibilitychange', fn);
    return () => document.removeEventListener('visibilitychange', fn);
  },
};

/** 확정 대기처럼 금방 끝나는 조회: 1초씩 5번 → 2초씩 10번 → 5초 */
export const settleBackoff = (completed: number) => completed < 5 ? 1000 : completed < 15 ? 2000 : 5000;
/** settleBackoff로 약 2분 반 */
export const SETTLE_MAX_ATTEMPTS = 40;

/** 조회를 시작하고, 멈추는 함수를 돌려준다 (useEffect 정리 함수로 그대로 쓴다) */
export function startPolling(options: PollOptions): () => void {
  const env = options.env ?? browserPollEnv;
  const pauseWhenHidden = options.pauseWhenHidden ?? true;
  let stopped = false;
  let inFlight = false;
  let attempts = 0;
  let timer: unknown;
  let current: AbortController | undefined;

  const nextDelay = () => typeof options.delayMs === 'function' ? options.delayMs(attempts) : options.delayMs;
  const clearPending = () => {
    if (timer !== undefined) env.clearTimer(timer);
    timer = undefined;
  };
  const schedule = (ms: number) => {
    clearPending();
    timer = env.setTimer(() => { timer = undefined; void tick(); }, ms);
  };

  async function tick() {
    if (stopped || inFlight) return;
    // 숨겨진 탭은 다음 예약 없이 멈춘다. 다시 보이면 visibilitychange가 깨운다
    if (pauseWhenHidden && env.isHidden()) return;
    inFlight = true;
    const controller = new AbortController();
    current = controller;
    const timeout = options.timeoutMs ? env.setTimer(() => controller.abort(), options.timeoutMs) : undefined;
    let result: number | null | void;
    try {
      result = await options.run(controller.signal);
    } catch {
      result = undefined;
    } finally {
      if (timeout !== undefined) env.clearTimer(timeout);
      inFlight = false;
      current = undefined;
    }
    if (stopped) return;
    attempts++;
    if (result === null) {
      stop();
      return;
    }
    if (options.maxAttempts !== undefined && attempts >= options.maxAttempts) {
      stop();
      options.onExhausted?.();
      return;
    }
    schedule(typeof result === 'number' ? result : nextDelay());
  }

  const offVisibility = env.onVisibilityChange(() => {
    if (stopped || inFlight || env.isHidden()) return;
    // 돌아오면 남은 대기 없이 바로 읽는다 (숨겨진 동안 늦게 깨는 타이머도 기다리지 않게)
    clearPending();
    void tick();
  });

  function stop() {
    stopped = true;
    clearPending();
    offVisibility();
  }

  if (options.immediate ?? true) void tick();
  else schedule(nextDelay());

  return () => {
    stop();
    current?.abort();
  };
}
