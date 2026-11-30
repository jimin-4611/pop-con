import { apiFetch } from './http';
import { CurrentUser } from '../types';

/** [M-02] 현재 로그인 회원. 로그인 전이면 null */
export async function fetchMe(): Promise<CurrentUser | null> {
  const me = await apiFetch<CurrentUser | undefined>('/api/auth/me');
  return me ?? null;
}

export function login(loginId: string, password: string): Promise<CurrentUser> {
  return apiFetch<CurrentUser>('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ loginId, password }),
  });
}

export type SocialProvider = 'kakao' | 'naver' | 'google';

/** [M-09] 서버에 키가 설정된 소셜 로그인 */
export function fetchSocialProviders(): Promise<SocialProvider[]> {
  return apiFetch<SocialProvider[]>('/api/auth/social/providers');
}

/**
 * [M-09] 소셜 로그인 시작. 소셜 동의 화면으로 이동했다가 /popspot/index.html 로 돌아온다.
 * mode: 회원가입 탭이면 signup, 로그인 탭이면 login.
 *  - 가입하려는데 이미 가입된 계정, 로그인하려는데 가입 안 된 계정이면 ?socialPending=1 로 돌아와 사용자에게 묻는다
 */
export function startSocialLogin(provider: SocialProvider, mode: 'signup' | 'login'): void {
  rememberLoginReturn();
  window.location.href = `/oauth2/authorization/${provider}?mode=${mode}`;
}

// ===== 로그인 뒤 화면: 로그인 전에 보던 화면을 유지하고, 다른 계정으로 바뀌었으면 메인으로 =====

const LOGIN_RETURN_KEY = 'popcon_login_return';
/** 지금 로그인한 회원 ID. 소셜 로그인으로 페이지를 떠났다 돌아왔을 때 계정이 바뀌었는지 비교한다 */
const LOGIN_MEMBER_KEY = 'popcon_login_member';

export interface LoginReturn {
  /** 로그인 전에 보던 화면 주소 (경로 + 쿼리) */
  path: string;
  /** 로그인 전에 이미 로그인해 있던 회원 ID. 로그인 안 된 상태였으면 null */
  prevMemberId: number | null;
}

/** 지금 로그인한 회원을 기억한다 (로그아웃이면 null) */
export function rememberLoginMember(memberId: number | null): void {
  try {
    if (memberId === null) sessionStorage.removeItem(LOGIN_MEMBER_KEY);
    else sessionStorage.setItem(LOGIN_MEMBER_KEY, String(memberId));
  } catch {
    // 저장소를 못 쓰면 소셜 로그인 뒤에 메인으로 돌아간다 (예전 동작)
  }
}

/** 소셜 로그인으로 떠나기 전에 지금 화면과 회원을 적어 둔다 */
function rememberLoginReturn(): void {
  try {
    const prev = Number(sessionStorage.getItem(LOGIN_MEMBER_KEY));
    const value: LoginReturn = {
      path: window.location.pathname + window.location.search,
      prevMemberId: Number.isFinite(prev) && prev > 0 ? prev : null,
    };
    sessionStorage.setItem(LOGIN_RETURN_KEY, JSON.stringify(value));
  } catch {
    // 저장소를 못 쓰면 메인으로 돌아간다
  }
}

/** 소셜 로그인에서 돌아왔을 때 한 번 꺼낸다 (꺼내면 지운다) */
export function takeLoginReturn(): LoginReturn | null {
  try {
    const raw = sessionStorage.getItem(LOGIN_RETURN_KEY);
    sessionStorage.removeItem(LOGIN_RETURN_KEY);
    if (!raw) return null;
    const value = JSON.parse(raw) as Partial<LoginReturn>;
    // 같은 사이트 안의 경로만 되살린다
    if (typeof value.path !== 'string' || !value.path.startsWith('/') || value.path.startsWith('//')) return null;
    return { path: value.path, prevMemberId: typeof value.prevMemberId === 'number' ? value.prevMemberId : null };
  } catch {
    return null;
  }
}

export interface SocialPending {
  /** ALREADY_REGISTERED: 이미 가입된 계정 → 로그인할까요? / NOT_REGISTERED: 가입 안 된 계정 → 가입할까요? */
  type: 'ALREADY_REGISTERED' | 'NOT_REGISTERED';
  provider: 'KAKAO' | 'NAVER' | 'GOOGLE';
  nickname: string | null;
}

/** [M-09] 확인 대기 중인 소셜 로그인. 없거나 시간이 지났으면 null */
export async function fetchSocialPending(): Promise<SocialPending | null> {
  const pending = await apiFetch<SocialPending | undefined>('/api/auth/social/pending');
  return pending ?? null;
}

/** [M-09] "예": 로그인(이미 가입된 경우) 또는 가입 후 로그인 */
export function confirmSocialPending(): Promise<CurrentUser> {
  return apiFetch<CurrentUser>('/api/auth/social/pending/confirm', { method: 'POST' });
}

/** [M-09] "아니오" */
export async function cancelSocialPending(): Promise<void> {
  await apiFetch<void>('/api/auth/social/pending/cancel', { method: 'POST' });
}

export interface SocialProfileInput {
  name: string;
  nickname: string;
  email: string;
  /** 숫자만 */
  phone: string;
  /** yyyy-MM-dd */
  birthDate: string | null;
  gender: 'M' | 'F' | '';
  agreeAge: boolean;
  agreeTerms: boolean;
  agreePrivacy: boolean;
  agreeIdentity: boolean;
  agreeMarketing: boolean;
}

/** [M-09] 소셜 가입 회원의 추가 정보 저장. 입력 오류는 ApiError.body.fieldErrors 에 필드별로 온다 */
export function completeSocialProfile(input: SocialProfileInput): Promise<CurrentUser> {
  return apiFetch<CurrentUser>('/api/auth/social/profile', {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

export async function logout(): Promise<void> {
  await apiFetch<void>('/api/auth/logout', { method: 'POST' });
}

export interface OrganizerApplicationInput {
  organization: string;
  managerName: string;
  /** 답변을 받을 이메일 (회원 이메일과 별개) */
  contactEmail: string;
  contact: string;
  plannedEventName: string;
  expectedDailyVisitors: number | null;
  introduction: string;
  privacyAgreed: boolean;
}

export interface SignupInput {
  memberType: 'USER' | 'ORGANIZER';
  loginId: string;
  password: string;
  passwordConfirm: string;
  name: string;
  nickname: string;
  email: string;
  /** 숫자만 */
  phone: string;
  /** yyyy-MM-dd */
  birthDate: string | null;
  gender: 'M' | 'F' | '';
  agreeAge: boolean;
  agreeTerms: boolean;
  agreePrivacy: boolean;
  agreeIdentity: boolean;
  agreeMarketing: boolean;
  /** 행사 주최사로 가입할 때만 */
  organizer: OrganizerApplicationInput | null;
}

export interface SignupResult {
  message: string;
  emailVerificationRequired: boolean;
}

/** [M-01] 가입. 입력 오류는 ApiError.body.fieldErrors 에 필드별로 온다 */
export function signup(input: SignupInput): Promise<SignupResult> {
  return apiFetch<SignupResult>('/api/auth/signup', {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

export async function isLoginIdAvailable(loginId: string): Promise<boolean> {
  const r = await apiFetch<{ available: boolean }>(`/api/auth/check-login-id?loginId=${encodeURIComponent(loginId)}`);
  return r.available;
}

export async function isEmailAvailable(email: string): Promise<boolean> {
  const r = await apiFetch<{ available: boolean }>(`/api/auth/check-email?email=${encodeURIComponent(email)}`);
  return r.available;
}

export type VerifyResult = 'VERIFIED' | 'ALREADY_VERIFIED' | 'EXPIRED' | 'INVALID';

/** [M-10] 메일 링크 토큰으로 이메일 인증 */
export async function verifyEmail(token: string): Promise<VerifyResult> {
  const r = await apiFetch<{ result: VerifyResult }>('/api/auth/verify-email', {
    method: 'POST',
    body: JSON.stringify({ token }),
  });
  return r.result;
}

/** [M-10] 인증 메일 다시 받기 */
export async function resendVerification(): Promise<string> {
  const r = await apiFetch<{ message: string }>('/api/auth/verify-email/resend', { method: 'POST' });
  return r.message;
}
