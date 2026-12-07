import { apiFetch } from './http';

/** [T-18] 관리자: 대기실 입장 속도 (/api/admin/waiting-room/admission) */

export type AdmissionVerdict = 'OVERLOADED' | 'BUSY' | 'HEALTHY' | 'NO_REPORT' | 'FIXED';

/** 서버 한 대가 최근 5초 동안 보고한 예매 API 부하 */
export interface AdmissionServerLoad {
  instanceId: string;
  requests: number;
  /** 요청이 적으면 판정에 쓰지 않는다 */
  p95Millis: number;
  inFlight: number;
  dbActive: number;
  dbMax: number;
  dbWaiting: number;
  /** 0~1. 잴 수 없으면 -1 */
  cpu: number;
  reportedAt: number;
}

export interface AdmissionStatus {
  /** 전체 입장 속도 (명/초) */
  rate: number;
  /** 회차 하나가 intervalMillis마다 들여보내는 인원 */
  batchPerRoom: number;
  intervalMillis: number;
  /** 아직 조절한 적이 없으면 null */
  verdict: AdmissionVerdict | null;
  reason: string | null;
  /** 판매 중이고 줄 선 사람이 있는 회차 수 */
  rooms: number;
  updatedAt: number;
  servers: AdmissionServerLoad[];
}

export function fetchAdmissionStatus(): Promise<AdmissionStatus> {
  return apiFetch<AdmissionStatus>('/api/admin/waiting-room/admission');
}
