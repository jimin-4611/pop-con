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

/** 좌석 배치도 사진 분석 결과. 위치·폭은 사진 크기에 대한 비율(0~1) */
export interface SeatMapAnalysis {
  sections: {
    /** SEATS: 지정석 블록, STANDING: 스탠딩 구역, TABLE: 테이블석 */
    kind: 'SEATS' | 'STANDING' | 'TABLE';
    name: string;
    gradeName: string;
    rows: number;
    seatsPerRow: number;
    rowSeats: number[];
    centerX: number;
    centerY: number;
    width: number;
    height: number;
    /** 스탠딩 정원 */
    capacity: number;
    /** 테이블당 좌석 수 */
    tableSeats: number;
    rotation: number;
    curve: number;
    fan: boolean;
  }[];
  stage: { found: boolean; left: number; top: number; right: number; bottom: number };
  note: string;
}

/** 좌석 배치도 사진으로 구역 초안 만들기. imageBase64는 data URL 앞부분을 뗀 값 */
export function analyzeSeatMap(imageBase64: string, mediaType: string): Promise<SeatMapAnalysis> {
  return apiFetch<SeatMapAnalysis>('/api/partner/seat-map/analyze', {
    method: 'POST',
    body: JSON.stringify({ imageBase64, mediaType }),
  });
}
