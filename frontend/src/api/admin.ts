import { apiFetch } from './http';

/** 관리자 API (/api/admin/**). 서버가 ROLE_ADMIN을 검사하고, 아니면 401/403이 온다 */

export interface Page<T> {
  content: T[];
  totalCount: number;
  page: number;
  size: number;
  totalPages: number;
  hasPrev: boolean;
  hasNext: boolean;
}

export type MemberStatus = 'ACTIVE' | 'SUSPENDED' | 'WITHDRAWN';
export type MemberRole = 'ROLE_USER' | 'ROLE_PARTNER' | 'ROLE_ADMIN';

export interface AdminMemberRow {
  memberId: number;
  loginId: string | null;
  name: string | null;
  nickname: string;
  email: string | null;
  emailVerified: boolean;
  role: MemberRole;
  status: MemberStatus;
  /** 승인된 관계자 유형, 쉼표 구분 (ORGANIZER,STAY,SELLER) */
  partnerTypes: string | null;
  lastLoginAt: string | null;
  createdAt: string;
}

export interface SuspensionHistoryRow {
  suspensionId: number;
  action: 'SUSPEND' | 'RELEASE';
  reason: string;
  adminNickname: string;
  createdAt: string;
}

export type PartnerRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export interface PartnerRequestRow {
  requestId: number;
  memberId: number;
  loginId: string | null;
  name: string | null;
  nickname: string;
  email: string | null;
  memberStatus: MemberStatus;
  organization: string;
  contact: string;
  bizNo: string | null;
  introduction: string | null;
  /** [M-08] 회원가입 때 받은 주최사 정보 */
  managerName: string | null;
  contactEmail: string | null;
  plannedEventName: string | null;
  expectedDailyVisitors: number | null;
  status: PartnerRequestStatus;
  rejectReason: string | null;
  partnerTypes: string | null;
  reviewerNickname: string | null;
  reviewedAt: string | null;
  createdAt: string;
}

function query(params: Record<string, string | number | undefined>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== '') search.set(key, String(value));
  }
  return search.toString();
}

function post(path: string, body?: unknown): Promise<void> {
  return apiFetch<void>(path, { method: 'POST', body: body === undefined ? undefined : JSON.stringify(body) });
}

/** [A-02] 회원 목록 */
export function fetchAdminMembers(params: {
  status?: MemberStatus;
  role?: MemberRole;
  keyword?: string;
  page: number;
  size: number;
}, signal?: AbortSignal): Promise<Page<AdminMemberRow>> {
  return apiFetch<Page<AdminMemberRow>>(`/api/admin/members?${query(params)}`, { signal });
}

/** [A-02] 정지·해제 이력 (최신순) */
export function fetchSuspensionHistory(memberId: number): Promise<SuspensionHistoryRow[]> {
  return apiFetch<SuspensionHistoryRow[]>(`/api/admin/members/${memberId}/suspensions`);
}

export function suspendMember(memberId: number, reason: string): Promise<void> {
  return post(`/api/admin/members/${memberId}/suspend`, { reason });
}

export function releaseMember(memberId: number, reason: string): Promise<void> {
  return post(`/api/admin/members/${memberId}/release`, { reason });
}

/** [A-03] 관계자 신청 목록 */
export function fetchPartnerRequests(params: {
  status?: PartnerRequestStatus;
  page: number;
  size: number;
}, signal?: AbortSignal): Promise<Page<PartnerRequestRow>> {
  return apiFetch<Page<PartnerRequestRow>>(`/api/admin/partner-requests?${query(params)}`, { signal });
}

export function approvePartnerRequest(requestId: number): Promise<void> {
  return post(`/api/admin/partner-requests/${requestId}/approve`);
}

export function rejectPartnerRequest(requestId: number, reason: string): Promise<void> {
  return post(`/api/admin/partner-requests/${requestId}/reject`, { reason });
}

/** 대시보드 집계 */
export interface AdminSummary {
  members: {
    total: number;
    active: number;
    suspended: number;
    withdrawn: number;
    partners: number;
    admins: number;
    joinedRecently: number;
  };
  /** joinedRecently를 센 기간 (일) */
  recentJoinDays: number;
  pendingPartnerRequests: number;
  ongoingEvents: number;
}

export type AdminActivityType = 'SUSPEND' | 'RELEASE' | 'PARTNER_APPROVED' | 'PARTNER_REJECTED';

/** 처리 이력 한 줄: 정지·해제, 관계자 승인·반려 */
export interface AdminActivityRow {
  type: AdminActivityType;
  targetMemberId: number;
  targetNickname: string;
  organization: string | null;
  reason: string | null;
  adminNickname: string;
  actedAt: string;
}

export function fetchAdminSummary(): Promise<AdminSummary> {
  return apiFetch<AdminSummary>('/api/admin/summary');
}

export function fetchAdminActivity(page: number, size: number): Promise<Page<AdminActivityRow>> {
  return apiFetch<Page<AdminActivityRow>>(`/api/admin/activity?${query({ page, size })}`);
}
