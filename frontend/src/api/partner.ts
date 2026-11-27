import { apiFetch } from './http';

/** 관계자 API (/api/partner/**). 서버가 ROLE_PARTNER를 검사하고, 아니면 401/403이 온다 */

export type PartnerType = 'ORGANIZER' | 'STAY' | 'SELLER';

/** [M-08] 내 관계자 정보. 승인된 신청이 없으면 신청 관련 값은 null */
export interface PartnerProfile {
  organization: string | null;
  managerName: string | null;
  contact: string | null;
  contactEmail: string | null;
  bizNo: string | null;
  introduction: string | null;
  plannedEventName: string | null;
  requestedAt: string | null;
  approvedAt: string | null;
  types: { partnerType: PartnerType; approvedAt: string }[];
}

export function fetchPartnerProfile(): Promise<PartnerProfile> {
  return apiFetch<PartnerProfile>('/api/partner/me');
}
