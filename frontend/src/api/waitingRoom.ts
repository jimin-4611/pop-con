const base = '/study/waiting-room';

export type PracticeEvent = {
  roomId: number;
  name: string;
  opensAt: string;
  opened: boolean;
};

export type WaitingStatus =
  | { state: 'IDLE' | 'ADMITTED'; rank: null; pollAfterSeconds: null }
  | { state: 'WAITING'; rank: number; pollAfterSeconds: number };

async function request(path: string, options: RequestInit) {
  const headers = new Headers(options.headers);
  headers.set('Accept', 'application/json');
  // Spring Security returns a 401 without a browser Basic-auth prompt for AJAX requests.
  headers.set('X-Requested-With', 'XMLHttpRequest');
  const response = await fetch(base + path, { ...options, headers, cache: 'no-store' });

  if (response.redirected || response.status === 401) {
    throw new Error('실습 페이지에서 Spring에 로그인한 뒤 다시 시도해 주세요.');
  }
  if (response.status === 404) {
    throw new Error('Spring에서 waiting-room-practice 프로필을 켜 주세요.');
  }
  if (!response.ok) {
    throw new Error('대기실 요청에 실패했어요. 다시 시도해 주세요.');
  }

  return response;
}

export async function listPracticeEvents(signal: AbortSignal): Promise<PracticeEvent[]> {
  const response = await request('/events', { signal });
  return response.json();
}

export async function readWaitingStatus(roomId: string, signal: AbortSignal, join = false): Promise<WaitingStatus> {
  const path = '/' + encodeURIComponent(roomId);
  const response = await request(path + '/status', { signal });
  const status: WaitingStatus = await response.json();

  if (join && status.state === 'IDLE') {
    const header = response.headers.get('X-CSRF-Header');
    const token = response.headers.get('X-CSRF-Token');
    if (!header || !token) throw new Error('Spring 로그인 상태를 확인해 주세요.');
    await request(path + '/join', { method: 'POST', headers: { [header]: token }, signal });
    return readWaitingStatus(roomId, signal);
  }

  return status;
}
