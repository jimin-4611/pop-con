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
    throw new ApiError(message, response.status, body);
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
