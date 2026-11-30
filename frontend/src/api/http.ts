/**
 * Spring API 공통 호출. 세션 쿠키로 로그인 상태를 유지하고,
 * 상태를 바꾸는 요청(POST 등)에는 Spring Security CSRF 토큰(XSRF-TOKEN 쿠키 → X-XSRF-TOKEN 헤더)을 붙인다.
 */

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly body?: unknown,
  ) {
    super(message);
  }
}

/**
 * 서버에 그 API가 아예 없을 때의 404 (Spring 기본 오류 본문: message 없이 error·path만).
 * 예매·결제 API는 cluster 프로필에서만 켜져서, team-dev처럼 local 프로필만 켠 서버에서는 이렇게 온다.
 * 서비스가 돌려주는 404(행사 없음 등)는 message가 있어서 구분된다.
 */
export function isEndpointMissing(error: unknown): boolean {
  if (!(error instanceof ApiError) || error.status !== 404) return false;
  const body = error.body as { message?: unknown; error?: unknown; path?: unknown } | undefined;
  return !!body && typeof body.message !== 'string' && typeof body.path === 'string';
}

/** isEndpointMissing일 때 보여 줄 안내 */
export function featureOffMessage(feature: string): string {
  return `이 서버에서는 ${feature} 기능이 꺼져 있어요. 예매·결제가 켜진 서버에서 열어 주세요. (개발 환경: cluster 프로필 필요)`;
}

function readCookie(name: string): string | null {
  const match = document.cookie.split('; ').find((row) => row.startsWith(name + '='));
  return match ? decodeURIComponent(match.split('=')[1]) : null;
}

/** CSRF 쿠키가 없으면 서버에 한 번 요청해서 받아 둔다 */
async function ensureCsrfToken(): Promise<string | null> {
  let token = readCookie('XSRF-TOKEN');
  if (!token) {
    await fetch('/api/auth/csrf', { credentials: 'same-origin', cache: 'no-store' });
    token = readCookie('XSRF-TOKEN');
  }
  return token;
}

export async function apiFetch<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const headers = new Headers(init.headers);
  headers.set('Accept', 'application/json');
  headers.set('X-Requested-With', 'XMLHttpRequest');
  if (init.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (method !== 'GET' && method !== 'HEAD') {
    const token = await ensureCsrfToken();
    if (token) headers.set('X-XSRF-TOKEN', token);
  }

  const response = await fetch(path, { ...init, method, headers, credentials: 'same-origin', cache: 'no-store' });
  const text = await response.text();
  const body = text ? safeJson(text) : undefined;

  if (!response.ok) {
    const message =
      (body && typeof body === 'object' && 'message' in body && typeof (body as { message: unknown }).message === 'string'
        ? (body as { message: string }).message
        : null) ?? defaultMessage(response.status);
    const error = new ApiError(message, response.status, body);
    // 서버에 API가 없으면(예매 기능이 꺼진 서버) "찾을 수 없어요." 대신 이유를 알려 준다
    if (isEndpointMissing(error)) throw new ApiError(featureOffMessage('이'), response.status, body);
    throw error;
  }
  return body as T;
}

function safeJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}

function defaultMessage(status: number): string {
  if (status === 401) return '로그인이 필요해요.';
  if (status === 403) return '권한이 없어요.';
  if (status === 404) return '찾을 수 없어요.';
  return '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.';
}

/** 파일 업로드(multipart). 브라우저가 boundary를 붙이도록 Content-Type은 직접 정하지 않는다 */
export async function apiUpload<T>(path: string, form: FormData, init: Omit<RequestInit, 'body' | 'method'> = {}): Promise<T> {
  const headers = new Headers(init.headers);
  headers.set('Accept', 'application/json');
  headers.set('X-Requested-With', 'XMLHttpRequest');
  const token = await ensureCsrfToken();
  if (token) headers.set('X-XSRF-TOKEN', token);

  const response = await fetch(path, { ...init, method: 'POST', body: form, headers, credentials: 'same-origin', cache: 'no-store' });
  const text = await response.text();
  const body = text ? safeJson(text) : undefined;
  if (!response.ok) {
    const message = body && typeof body === 'object' && typeof (body as { message?: unknown }).message === 'string'
      ? (body as { message: string }).message
      : response.status === 413 ? '이미지는 5MB까지 올릴 수 있어요.' : defaultMessage(response.status);
    throw new ApiError(message, response.status, body);
  }
  return body as T;
}
