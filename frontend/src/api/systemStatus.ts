import { apiFetch } from './http';

/** [A] 관리자 시스템 상태 (/api/admin/system-status). 서버가 직접 확인한 값이다 */

/** UP 정상 / SLOW 지연 / DOWN 응답 없음 / OFF 이 서버에서 쓰지 않거나 설정이 비어 있음 */
export type SystemState = 'UP' | 'SLOW' | 'DOWN' | 'OFF';

export interface SystemNode {
  id: string;
  state: SystemState;
  /** 확인에 걸린 시간(ms). DOWN·OFF면 null */
  latencyMs: number | null;
  detail: string | null;
}

export interface SystemLink {
  id: string;
  /** 최근 1분 동안 지나간 건수. 잴 수 없는 연결은 null */
  perMinute: number | null;
  unit: string | null;
}

/** 메인 앱 서버 한 대. 여러 대를 띄우면 대수만큼 온다 */
export interface SystemInstance {
  id: string;
  /** UP 보고 중 / DOWN 보고가 끊김 */
  state: SystemState;
  requestsPerMinute: number;
  queriesPerMinute: number;
  reportedAt: number;
  /** 이 응답을 만든 서버인지 */
  self: boolean;
}

export interface SystemStatus {
  checkedAt: number;
  nodes: SystemNode[];
  links: SystemLink[];
  instances: SystemInstance[];
}

export function fetchSystemStatus(): Promise<SystemStatus> {
  return apiFetch<SystemStatus>('/api/admin/system-status');
}

/** [A] 서버 제어 (/api/admin/servers). 이 PC의 Docker Compose로 뜬 컨테이너 */
export interface ManagedServer {
  id: string;
  name: string;
  /** Compose 서비스 이름 (spring, payment, redis ...) */
  service: string;
  running: boolean;
  statusText: string;
  /** 콘솔에서 켜고 끌 수 있는 서비스인지 */
  controllable: boolean;
  /** 이 응답을 만든 서버인지 */
  self: boolean;
}

export interface ManagedServers {
  /** false면 서버가 Docker에 붙어 있지 않아 제어할 수 없다 (reason에 이유) */
  available: boolean;
  reason: string | null;
  servers: ManagedServer[];
}

export type ServerAction = 'start' | 'stop' | 'restart';

export function fetchManagedServers(): Promise<ManagedServers> {
  return apiFetch<ManagedServers>('/api/admin/servers');
}

/** 같은 서비스의 기존 서버를 본떠 한 대를 더 만들고 켠다 */
export function createServer(service: string): Promise<ManagedServer> {
  return apiFetch<ManagedServer>(`/api/admin/services/${service}/servers`, { method: 'POST' });
}

/** 요청만 접수된다. 켜져 있으면 정상 종료한 뒤 지우므로 목록에서 사라지는 데 시간이 걸린다 */
export function deleteServer(id: string): Promise<void> {
  return apiFetch<void>(`/api/admin/servers/${id}`, { method: 'DELETE' });
}

/** 요청만 접수된다. 실제로 켜지고 꺼지는 데는 몇 초 걸리므로 목록을 다시 불러 확인한다 */
export function controlServer(id: string, action: ServerAction): Promise<void> {
  return apiFetch<void>(`/api/admin/servers/${id}/${action}`, { method: 'POST' });
}

/** [A] 그래프 (/api/admin/system-metrics). 서버마다 stepSeconds 간격으로 잰 값 */
export interface MetricPoint {
  t: number;
  requestsPerSecond: number;
  /** 평균 응답 시간(ms). 그 구간에 요청이 없었으면 0 */
  avgMillis: number;
  /** 5xx 응답 수 */
  errorsPerSecond: number;
  queriesPerSecond: number;
  /** 이 서버 프로세스의 CPU. 코어 하나를 다 쓰면 100 */
  cpuPercent: number;
  heapMb: number;
  dbActive: number;
}

export interface SystemMetrics {
  now: number;
  stepSeconds: number;
  servers: { id: string; points: MetricPoint[] }[];
}

export function fetchSystemMetrics(minutes: number): Promise<SystemMetrics> {
  return apiFetch<SystemMetrics>(`/api/admin/system-metrics?minutes=${minutes}`);
}
