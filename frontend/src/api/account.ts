import { apiFetch } from './http';
import type { OrganizerApplicationInput, SocialProvider } from './auth';

/**
 * [M-03] 아이디 찾기·비밀번호 재설정, [M-05] 내 정보·비밀번호 변경·탈퇴, [M-09] 소셜 계정 연결,
 * [M-08] 내 정보에서 관계자 신청.
 * 입력 칸 오류는 ApiError.body.fieldErrors 에 칸 이름별로 온다.
 */

/** [M-03] 아이디 찾기 메일. 가입 여부와 관계없이 같은 문구가 온다 */
export async function requestLoginIdMail(email: string): Promise<string> {
  const r = await apiFetch<{ message: string }>('/api/auth/find-id', {
    method: 'POST',
    body: JSON.stringify({ email }),
  });
  return r.message;
}

/** [M-03] 비밀번호 재설정 메일. 가입 여부와 관계없이 같은 문구가 온다 */
export async function requestPasswordReset(loginId: string, email: string): Promise<string> {
  const r = await apiFetch<{ message: string }>('/api/auth/password-reset', {
    method: 'POST',
    body: JSON.stringify({ loginId, email }),
  });
  return r.message;
}

export type ResetTokenStatus = 'VALID' | 'EXPIRED' | 'INVALID';

/** [M-03] 메일 링크가 쓸 수 있는지 (토큰을 쓰지 않는다) */
export async function checkResetToken(token: string): Promise<ResetTokenStatus> {
  const r = await apiFetch<{ result: ResetTokenStatus }>('/api/auth/password-reset/check', {
    method: 'POST',
    body: JSON.stringify({ token }),
  });
  return r.result;
}

/** [M-03] 새 비밀번호 저장 */
export async function confirmPasswordReset(token: string, password: string, passwordConfirm: string): Promise<string> {
  const r = await apiFetch<{ message: string }>('/api/auth/password-reset/confirm', {
    method: 'POST',
    body: JSON.stringify({ token, password, passwordConfirm }),
  });
  return r.message;
}

export interface LinkedSocial {
  provider: 'KAKAO' | 'NAVER' | 'GOOGLE';
  providerEmail: string | null;
  connectedAt: string;
  lastLoginAt: string | null;
}

/** [M-05] 내 정보 (/api/my/profile) */
export interface MyProfile {
  loginId: string | null;
  name: string | null;
  nickname: string;
  email: string | null;
  emailVerified: boolean;
  /** 숫자만 */
  phone: string | null;
  /** yyyy-MM-dd */
  birthDate: string | null;
  gender: 'M' | 'F' | null;
  marketingAgreed: boolean;
  /** 비밀번호로 로그인하는 회원이면 true. 소셜 전용 회원은 false */
  hasPassword: boolean;
  role: string;
  status: 'ACTIVE' | 'SUSPENDED' | 'WITHDRAWN';
  createdAt: string;
  socialAccounts: LinkedSocial[];
}

export function fetchMyProfile(signal?: AbortSignal): Promise<MyProfile> {
  return apiFetch<MyProfile>('/api/my/profile', { signal });
}

export function updateMyProfile(input: { nickname?: string; phone?: string; marketingAgreed?: boolean }): Promise<MyProfile> {
  return apiFetch<MyProfile>('/api/my/profile', { method: 'PUT', body: JSON.stringify(input) });
}

/** [M-05] 이메일 변경 → 새 주소로 인증 메일. 소셜 전용 회원은 currentPassword 없이 */
export function changeMyEmail(email: string, currentPassword: string): Promise<MyProfile> {
  return apiFetch<MyProfile>('/api/my/email', {
    method: 'POST',
    body: JSON.stringify({ email, currentPassword: currentPassword || null }),
  });
}

export async function changeMyPassword(currentPassword: string, newPassword: string, newPasswordConfirm: string): Promise<string> {
  const r = await apiFetch<{ message: string }>('/api/my/password', {
    method: 'POST',
    body: JSON.stringify({ currentPassword, newPassword, newPasswordConfirm }),
  });
  return r.message;
}

/** [M-05] 탈퇴. 성공하면 서버가 로그인 세션도 끝낸다 */
export async function withdrawMe(currentPassword: string | null, confirmText: string | null): Promise<string> {
  const r = await apiFetch<{ message: string }>('/api/my/withdraw', {
    method: 'POST',
    body: JSON.stringify({ currentPassword, confirmText }),
  });
  return r.message;
}

/**
 * [M-09] 소셜 계정 연결 시작. 소셜 동의 화면에 다녀온 뒤 ?tab=my&socialLinked=KAKAO 또는 ?socialLinkError= 로 돌아온다.
 * 로그인 상태는 바뀌지 않는다.
 */
export function startSocialLink(provider: SocialProvider): void {
  window.location.href = `/oauth2/authorization/${provider}?mode=link`;
}

export function unlinkSocial(provider: SocialProvider): Promise<MyProfile> {
  return apiFetch<MyProfile>(`/api/my/social/${provider}`, { method: 'DELETE' });
}

export const SOCIAL_LABEL: Record<LinkedSocial['provider'], string> = {
  KAKAO: '카카오',
  NAVER: '네이버',
  GOOGLE: '구글',
};

/** [M-08] 관계자 유형 (AGENTS.md 7장) */
export type PartnerType = 'ORGANIZER' | 'STAY' | 'SELLER';

export const PARTNER_TYPE_LABEL: Record<PartnerType, string> = {
  ORGANIZER: '행사 주최',
  STAY: '숙소',
  SELLER: '판매처',
};

/** [M-08] 가장 최근 관계자 신청 */
export interface MyPartnerRequest {
  requestId: number;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  types: PartnerType[];
  rejectReason: string | null;
  requestedAt: string;
  reviewedAt: string | null;
  organization: string;
  managerName: string | null;
  contactEmail: string | null;
  contact: string;
  plannedEventName: string | null;
  expectedDailyVisitors: number | null;
  introduction: string | null;
}

/** [M-08] 내 관계자 신청 현황 (/api/my/partner-request) */
export interface MyPartnerStatus {
  approvedTypes: { partnerType: PartnerType; approvedAt: string }[];
  /** 아직 승인받지 않은 유형 */
  requestableTypes: PartnerType[];
  canApply: boolean;
  /** canApply가 false인 이유 (심사 중, 정지 계정 등) */
  applyBlockedReason: string | null;
  latest: MyPartnerRequest | null;
}

export interface PartnerApplicationInput extends OrganizerApplicationInput {
  types: PartnerType[];
}

export function fetchMyPartnerStatus(signal?: AbortSignal): Promise<MyPartnerStatus> {
  return apiFetch<MyPartnerStatus>('/api/my/partner-request', { signal });
}

/** [M-08] 관계자 신청. 입력 오류는 ApiError.body.fieldErrors, 심사 중 신청이 있으면 409 */
export function applyPartner(input: PartnerApplicationInput): Promise<MyPartnerStatus> {
  return apiFetch<MyPartnerStatus>('/api/my/partner-request', { method: 'POST', body: JSON.stringify(input) });
}
