/**
 * 숨겨진 탭에서도 제때 깨는 타이머 (backgroundTimer.ts가 쓴다).
 * 크롬은 5분 넘게 숨겨진 페이지의 연속 타이머를 1분 단위로 몰아 깨우지만, 전용 워커의 타이머는 그렇게 묶지 않는다.
 */
const scope = self as unknown as {
  onmessage: ((event: MessageEvent<{ id: number; ms?: number; cancel?: boolean }>) => void) | null;
  postMessage(message: number): void;
};
const timers = new Map<number, ReturnType<typeof setTimeout>>();

scope.onmessage = ({ data }) => {
  const existing = timers.get(data.id);
  if (existing !== undefined) clearTimeout(existing);
  timers.delete(data.id);
  if (data.cancel) return;
  timers.set(data.id, setTimeout(() => {
    timers.delete(data.id);
    scope.postMessage(data.id);
  }, data.ms ?? 0));
};
