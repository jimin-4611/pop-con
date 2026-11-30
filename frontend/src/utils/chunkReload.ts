/**
 * 배포 뒤에 열어 둔 탭. 새 빌드는 이전 화면 조각(해시 붙은 js)을 지우므로, 예전 탭이 그 조각을 받으려 하면 404가 난다.
 * 그러면 한 번 새로고침해 새 버전을 받는다. 새로고침 직후 또 실패하면 반복하지 않고 화면에 안내만 한다.
 */

export const CHUNK_RELOAD_KEY = 'popcon_chunk_reload_at';
/** 이 시간 안에 이미 새로고침했으면 다시 하지 않는다 (무한 새로고침 방지) */
export const CHUNK_RELOAD_GUARD_MS = 10_000;

/** 브라우저마다 다른 "동적 import 실패" 오류인지 */
export function isChunkLoadError(error: unknown): boolean {
  if (!(error instanceof Error)) return false;
  if (error.name === 'ChunkLoadError') return true;
  return /Failed to fetch dynamically imported module|error loading dynamically imported module|Importing a module script failed|Unable to preload CSS/i
    .test(error.message);
}

export function shouldReloadForChunkError(lastReloadAt: string | null, now: number): boolean {
  const last = lastReloadAt === null ? NaN : Number(lastReloadAt);
  return !Number.isFinite(last) || now - last < 0 || now - last >= CHUNK_RELOAD_GUARD_MS;
}

interface StorageLike {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
}

/** 새로고침했으면 true. 저장소를 못 쓰면 반복을 막을 수 없으니 새로고침하지 않는다 */
export function reloadForNewVersion(storage: StorageLike | undefined, now: number, reload: () => void): boolean {
  if (!storage) return false;
  try {
    if (!shouldReloadForChunkError(storage.getItem(CHUNK_RELOAD_KEY), now)) return false;
    storage.setItem(CHUNK_RELOAD_KEY, String(now));
  } catch {
    return false;
  }
  reload();
  return true;
}

export function sessionStorageOrUndefined(): StorageLike | undefined {
  try {
    return typeof window === 'undefined' ? undefined : window.sessionStorage;
  } catch {
    return undefined;
  }
}
