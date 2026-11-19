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
