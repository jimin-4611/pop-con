/**
 * 관계자 행사 등록 초안. 필드는 기준 스키마(event, event_schedule, seat_grade, layout_section,
 * entry_ticket_type)에 맞춰 두었다. 지금은 서버 등록 API가 없어 이 브라우저(localStorage)에만 저장한다.
 * TODO(확인 필요): 행사 등록 API(P·T 파트)가 들어오면 저장·검수 요청을 서버로 바꾼다.
 */

export type EventCategory = 'PERFORMANCE' | 'MOVIE' | 'EXHIBITION' | 'POPUP' | 'COLLAB_CAFE' | 'FESTIVAL';
export type SaleType = 'SEAT' | 'ENTRY' | 'INFO';
export type SaleMethod = 'FIRST_COME' | 'LOTTERY';

export const CATEGORY_LABEL: Record<EventCategory, string> = {
  PERFORMANCE: '공연',
  MOVIE: '영화',
  EXHIBITION: '전시',
  POPUP: '팝업스토어',
  COLLAB_CAFE: '콜라보카페',
  FESTIVAL: '축제',
};

export const SALE_TYPE_INFO: Record<SaleType, { label: string; desc: string }> = {
  SEAT: { label: '지정석', desc: '좌석을 골라 예매합니다. 공연·영화에 맞아요.' },
  ENTRY: { label: '입장권', desc: '좌석 없이 권종별 수량으로 판매합니다. 전시·팝업·축제에 맞아요.' },
  INFO: { label: '정보만', desc: '팝콘에서는 소개만 하고 외부 사이트에서 예매합니다.' },
};

/** 정책값 (AGENTS.md 8장). 화면 안내와 입력 범위에 쓴다 */
export const POLICY = {
  maxPerMember: 4,
  lotteryMaxPerMember: 2,
  holdMinutes: 5,
  cancelDeadlineHours: 24,
  transferDeadlineHours: 3,
  groupBookingSize: 4,
} as const;

export const LIMITS = { title: 100, summary: 60, description: 2000, notice: 1000, rows: 40, seatsPerRow: 60, scheduleBulkDays: 60 } as const;

/** 등급 색 (등급 순서대로) */
export const GRADE_COLORS = ['#e11d48', '#7c3aed', '#2563eb', '#059669', '#d97706', '#57534e'];

export interface ScheduleDraft {
  id: string;
  date: string;
  time: string;
}

export interface GradeDraft {
  id: string;
  name: string;
  price: number;
}

/** 배치도 캔버스 크기 (칸 단위). 좌석 한 칸 = cell 픽셀 */
export const CANVAS = { cols: 72, rows: 48, cell: 14 } as const;

/** 축척: 캔버스 한 칸 = 50cm */
export const CELL_METERS = 0.5;

/** 칸 수 → "12.5m" */
export function formatMeters(cells: number): string {
  const meters = cells * CELL_METERS;
  return `${meters >= 100 ? Math.round(meters) : meters.toFixed(1)}m`;
}

/** m → 칸 (격자에 맞춰 반올림) */
export function metersToCells(meters: number): number {
  return Math.round(meters / CELL_METERS);
}

/**
 * 구역 종류.
 * seats: 지정석 블록. rows = 열 수, seatsPerRow = 기준 열 좌석 수.
 * standing: 스탠딩 구역. 좌석 없이 정원(capacity)만 판다. rows = 높이(칸), seatsPerRow = 너비(칸).
 * table: 테이블석. rows = 테이블 줄 수, seatsPerRow = 줄당 테이블 수, tableSeats = 테이블당 좌석 수.
 */
export type SectionKind = 'seats' | 'standing' | 'table';

/** 좌석 한 자리의 특수 종류. 지정하지 않은 자리는 일반석 */
export type SeatKind = 'wheelchair' | 'limited';

export const SEAT_KINDS: Record<SeatKind, { label: string; desc: string }> = {
  wheelchair: { label: '휠체어석', desc: '휠체어를 탄 채 관람하는 자리' },
  limited: { label: '시야제한석', desc: '기둥·구조물로 무대가 일부 가려지는 자리' },
};

/** 테이블 하나가 차지하는 칸 수 (가로·세로) */
export const TABLE_PITCH = 3;
export const MAX_TABLE_SEATS = 12;
export const MAX_STANDING_CAPACITY = 20000;

export interface SectionDraft {
  id: string;
  name: string;
  kind: SectionKind;
  rows: number;
  seatsPerRow: number;
  gradeId: string;
  /** 캔버스에서 왼쪽 위 좌석의 위치 (칸) */
  x: number;
  y: number;
  /** 구역 중심 기준 회전 (도) */
  rotation: number;
  /** 통로 등으로 빼 놓은 좌석. "행-열" (0부터) */
  removed: string[];
  /**
   * 한 열이 휘는 각도 (도, -180~180). 0이면 직선.
   * 양수: 양끝이 위(1열 쪽)로 말려 무대를 감싼다. 음수: 양끝이 아래로 휜다 (반대 방향).
   */
  curve: number;
  /** 부채꼴: 휜 블록에서 원의 중심에서 멀어질수록 열이 길어져 양옆이 방사형으로 벌어진다 */
  fan: boolean;
  /** 열별 좌석 수를 직접 정한 값. 키는 열 번호(0부터). 없는 열은 자동 계산 */
  rowSeats: Record<string, number>;
  /** 직선으로 바꿀 때 기억해 둔 곡률. 다시 곡선·부채꼴로 바꾸면 이 값으로 돌아간다 */
  savedCurve: number;
  /** 스탠딩 정원 */
  capacity: number;
  /** 스탠딩 구역 모양 */
  areaShape: 'rect' | 'ellipse';
  /** 테이블당 좌석 수 */
  tableSeats: number;
  /** 특수 좌석. 키는 removed와 같은 "열-번호" */
  seatKinds: Record<string, SeatKind>;
}

/** 좌석 한 개의 캔버스 위치 (칸 단위, 구역 회전 적용 전). angle은 좌석이 도는 각도(도) */
export interface SeatPoint {
  r: number;
  c: number;
  x: number;
  y: number;
  angle: number;
}

export type StageShape = 'proscenium' | 'thrust' | 'runway' | 'semicircle' | 'arena' | 'screen' | 'none';

/** 무대 모양. defaultLabel은 모양을 바꿀 때 글자를 바꾸지 않았으면 함께 바꿔 넣는 이름 */
export const STAGE_SHAPES: Record<StageShape, { label: string; desc: string; defaultLabel: string }> = {
  proscenium: { label: '일반 무대', desc: '객석 앞쪽의 사각 무대 (프로시니엄)', defaultLabel: 'STAGE' },
  thrust: { label: '돌출 무대', desc: '가운데가 객석 쪽으로 튀어나온 T자 무대', defaultLabel: 'STAGE' },
  runway: { label: '런웨이', desc: '객석 사이로 길게 뻗은 통로형 무대', defaultLabel: 'RUNWAY' },
  semicircle: { label: '반원 무대', desc: '객석 쪽이 둥근 아치형 무대', defaultLabel: 'STAGE' },
  arena: { label: '원형 무대', desc: '객석이 사방에서 둘러싸는 가운데 무대', defaultLabel: 'ARENA' },
  screen: { label: '스크린', desc: '영화관·상영회 스크린', defaultLabel: 'SCREEN' },
  none: { label: '무대 없음', desc: '전시·팝업처럼 무대가 없는 공간', defaultLabel: '' },
};

export const STAGE_LABEL_MAX = 12;

export interface StageDraft {
  x: number;
  y: number;
  w: number;
  h: number;
  shape: StageShape;
  /** 무대 위에 쓰는 글자 (예: STAGE, SCREEN, 메인 무대) */
  label: string;
  /** 무대 중심 기준 회전 (도) */
  rotation: number;
}

/** 배치도 아래에 깔아 두는 사진의 위치·크기 (칸) */
export interface ImageBox {
  x: number;
  y: number;
  w: number;
  h: number;
}

export interface TicketTypeDraft {
  id: string;
  name: string;
  price: number;
  /** 회차당 판매 수량 */
  quantity: number;
}

export interface EventDraft {
  id: string;
  /** DRAFT: 작성 중, READY: 작성 완료 (검수 요청 전) */
  status: 'DRAFT' | 'READY';
  updatedAt: string;

  title: string;
  category: EventCategory | '';
  saleType: SaleType;
  /** https:// 이미지 주소, 또는 올린 파일을 줄인 data:image/jpeg URL */
  posterUrl: string;
  ageRating: string;
  runningMinutes: number | null;
  organizerName: string;
  summary: string;

  venueName: string;
  venueAddress: string;
  startDate: string;
  endDate: string;
  schedules: ScheduleDraft[];
  externalUrl: string;

  grades: GradeDraft[];
  sections: SectionDraft[];
  stage: StageDraft;
  /** 배치도 밑그림 사진 (줄인 JPEG data URL). 이 브라우저에만 저장된다 */
  seatMapImage: string | null;
  seatMapImageBox: ImageBox | null;
  seatMapImageOpacity: number;
  ticketTypes: TicketTypeDraft[];
  priceText: string;

  saleMethod: SaleMethod;
  saleOpenAt: string;
  saleCloseAt: string;
  maxPerMember: number;
  useWaitingRoom: boolean;
  useGroupBooking: boolean;
  useWaitlist: boolean;

  description: string;
  notice: string;
  contact: string;
}

export const STEPS = ['기본 정보', '장소·일정', '좌석·가격', '판매 정책', '상세 소개', '검수 요청'] as const;

const DEFAULT_STAGE: StageDraft = { x: 22, y: 2, w: 28, h: 4, shape: 'proscenium', label: 'STAGE', rotation: 0 };

/** 예전에 저장한 초안(위치 정보 없음)을 지금 모양으로 맞춘다. 위치가 없는 구역은 무대 아래로 차례로 쌓는다 */
export function normalizeDraft(d: EventDraft): EventDraft {
  let cursorY = 9;
  const sections = (d.sections ?? []).map((s) => {
    const placed = typeof s.x === 'number' && typeof s.y === 'number';
    const next: SectionDraft = {
      ...s,
      x: placed ? s.x : Math.max(0, Math.round((CANVAS.cols - s.seatsPerRow) / 2)),
      y: placed ? s.y : Math.min(cursorY, Math.max(0, CANVAS.rows - s.rows)),
      rotation: s.rotation ?? 0,
      removed: s.removed ?? [],
      curve: s.curve ?? 0,
      fan: s.fan ?? false,
      rowSeats: s.rowSeats ?? {},
      savedCurve: s.savedCurve ?? 0,
      kind: s.kind ?? 'seats',
      capacity: s.capacity ?? 0,
      areaShape: s.areaShape ?? 'rect',
      tableSeats: s.tableSeats ?? 4,
      seatKinds: s.seatKinds ?? {},
    };
    if (!placed) cursorY += s.rows + 2;
    return next;
  });
  return {
    ...d,
    sections,
    stage: { ...DEFAULT_STAGE, ...(d.stage ?? {}) },
    seatMapImage: d.seatMapImage ?? null,
    seatMapImageBox: d.seatMapImageBox ?? null,
    seatMapImageOpacity: d.seatMapImageOpacity ?? 0.5,
  };
}

/** 새 구역의 종류별 기본값 (지정석) */
export const SECTION_EXTRAS: Pick<SectionDraft, 'kind' | 'capacity' | 'areaShape' | 'tableSeats' | 'seatKinds'> = {
  kind: 'seats',
  capacity: 0,
  areaShape: 'rect',
  tableSeats: 4,
  seatKinds: {},
};

export function uid(): string {
  return Math.random().toString(36).slice(2, 10) + Date.now().toString(36);
}

export function newDraft(organizerName: string): EventDraft {
  const gradeId = uid();
  return {
    id: uid(),
    status: 'DRAFT',
    updatedAt: new Date().toISOString(),
    title: '',
    category: '',
    saleType: 'SEAT',
    posterUrl: '',
    ageRating: '',
    runningMinutes: null,
    organizerName,
    summary: '',
    venueName: '',
    venueAddress: '',
    startDate: '',
    endDate: '',
    schedules: [],
    externalUrl: '',
    grades: [{ id: gradeId, name: 'R석', price: 0 }],
    sections: [{ id: uid(), name: '1층 A구역', rows: 10, seatsPerRow: 12, gradeId, x: 30, y: 9, rotation: 0, removed: [], curve: 0, fan: false, rowSeats: {}, savedCurve: 0, ...SECTION_EXTRAS }],
    stage: { ...DEFAULT_STAGE },
    seatMapImage: null,
    seatMapImageBox: null,
    seatMapImageOpacity: 0.5,
    ticketTypes: [{ id: uid(), name: '일반', price: 0, quantity: 100 }],
    priceText: '',
    saleMethod: 'FIRST_COME',
    saleOpenAt: '',
    saleCloseAt: '',
    maxPerMember: POLICY.maxPerMember,
    useWaitingRoom: true,
    useGroupBooking: false,
    useWaitlist: true,
    description: '',
    notice: '',
    contact: '',
  };
}

const STORAGE_PREFIX = 'popcon.partner.eventDrafts.';

export function loadDrafts(memberId: number): EventDraft[] {
  try {
    const raw = localStorage.getItem(STORAGE_PREFIX + memberId);
    const parsed: unknown = raw ? JSON.parse(raw) : [];
    return Array.isArray(parsed) ? (parsed as EventDraft[]).map(normalizeDraft) : [];
  } catch {
    return [];
  }
}

/** 저장에 실패하면(저장 공간 차단 등) false */
export function saveDrafts(memberId: number, drafts: EventDraft[]): boolean {
  try {
    localStorage.setItem(STORAGE_PREFIX + memberId, JSON.stringify(drafts));
    return true;
  } catch {
    return false;
  }
}

export const MAX_ROW_SEATS = 120;
export const MAX_CURVE = 180;

/** 휜 블록에서 r번째 열이 원의 중심에서 몇 번째 바깥 열인지 (양수 곡률은 1열이 가장 안쪽, 음수는 마지막 열이 가장 안쪽) */
function ringIndex(section: SectionDraft, r: number): number {
  return section.curve >= 0 ? r : Math.max(0, section.rows - 1 - r);
}

/** r번째 열의 좌석 수. 직접 정한 값이 있으면 그 값, 부채꼴이면 바깥 열일수록 길어진다 */
/** 구역이 회전 전에 차지하는 크기 (칸). 회전 중심은 이 상자의 가운데다 */
export function sectionSize(section: SectionDraft): { w: number; h: number } {
  if (section.kind === 'table') return { w: section.seatsPerRow * TABLE_PITCH, h: section.rows * TABLE_PITCH };
  return { w: section.seatsPerRow, h: section.rows };
}

export function rowSeatCount(section: SectionDraft, r: number): number {
  const fixed = section.rowSeats?.[String(r)];
  if (typeof fixed === 'number' && fixed > 0) return Math.min(Math.round(fixed), MAX_ROW_SEATS);
  const base = Math.max(0, section.seatsPerRow);
  if (!section.fan || section.curve === 0) return base;
  const theta = (Math.abs(section.curve) * Math.PI) / 180;
  return Math.min(Math.round(base + theta * ringIndex(section, r)), MAX_ROW_SEATS);
}

/**
 * 구역의 모든 좌석 위치 (칸, 구역 회전 전).
 * 직선: 열마다 가운데 정렬한 격자. 열 길이가 다르면 짧은 열이 가운데로 모인다.
 * 곡선: 기준 열 길이(seatsPerRow)를 호 길이로 하는 동심원 위에 한 칸 간격으로 놓는다.
 *  - 양수 곡률: 원의 중심이 블록 위쪽. 양끝이 1열 쪽으로 말려 올라간다.
 *  - 음수 곡률: 양수 모양을 위아래로 뒤집은 것. 열 번호(1열이 위)는 그대로다.
 */
export function seatPoints(section: SectionDraft): SeatPoint[] {
  const points: SeatPoint[] = [];
  if (section.kind === 'standing') return points;
  if (section.kind === 'table') {
    // 테이블 i의 j번째 좌석. 키는 "i-j" (r = 테이블 번호, c = 좌석 번호)
    const n = Math.max(1, Math.min(section.tableSeats, MAX_TABLE_SEATS));
    const radius = n <= 4 ? 1.05 : 1.2;
    for (let tr = 0; tr < section.rows; tr += 1) {
      for (let tc = 0; tc < section.seatsPerRow; tc += 1) {
        const index = tr * section.seatsPerRow + tc;
        const cx = section.x + tc * TABLE_PITCH + TABLE_PITCH / 2;
        const cy = section.y + tr * TABLE_PITCH + TABLE_PITCH / 2;
        for (let j = 0; j < n; j += 1) {
          const a = (2 * Math.PI * j) / n - Math.PI / 2;
          points.push({ r: index, c: j, x: cx + radius * Math.cos(a), y: cy + radius * Math.sin(a), angle: (a * 180) / Math.PI + 90 });
        }
      }
    }
    return points;
  }
  const rows = Math.max(0, section.rows);
  const theta = (Math.abs(section.curve) * Math.PI) / 180;
  const flip = section.curve < 0;
  const innerRadius = theta < 0.001 ? 0 : Math.max(section.seatsPerRow, 1) / theta;
  for (let r = 0; r < rows; r += 1) {
    const n = rowSeatCount(section, r);
    const radius = innerRadius + ringIndex(section, r);
    for (let c = 0; c < n; c += 1) {
      if (theta < 0.001) {
        points.push({ r, c, x: section.x + (section.seatsPerRow - n) / 2 + c + 0.5, y: section.y + r + 0.5, angle: 0 });
        continue;
      }
      const phi = (c - (n - 1) / 2) / radius;
      const lift = radius * (1 - Math.cos(phi));
      points.push({
        r,
        c,
        x: section.x + section.seatsPerRow / 2 + radius * Math.sin(phi),
        y: section.y + r + 0.5 + (flip ? lift : -lift),
        angle: ((flip ? phi : -phi) * 180) / Math.PI,
      });
    }
  }
  return points;
}

export function seatCount(section: SectionDraft): number {
  if (section.kind === 'standing') return Math.max(0, Math.min(section.capacity, MAX_STANDING_CAPACITY));
  const removed = new Set(section.removed ?? []);
  return seatPoints(section).filter((p) => !removed.has(`${p.r}-${p.c}`)).length;
}

/** 특수 좌석 수 (빼 놓은 좌석은 세지 않는다) */
export function seatKindCount(section: SectionDraft, kind: SeatKind): number {
  if (section.kind === 'standing') return 0;
  const removed = new Set(section.removed ?? []);
  const live = new Set(seatPoints(section).map((p) => `${p.r}-${p.c}`).filter((key) => !removed.has(key)));
  return Object.entries(section.seatKinds ?? {}).filter(([key, value]) => value === kind && live.has(key)).length;
}

/** 회차당 판매 가능 수 (지정석: 좌석 수, 입장권: 권종 수량 합) */
export function capacityPerSchedule(d: EventDraft): number {
  if (d.saleType === 'SEAT') return d.sections.reduce((sum, s) => sum + seatCount(s), 0);
  if (d.saleType === 'ENTRY') return d.ticketTypes.reduce((sum, t) => sum + Math.max(0, t.quantity), 0);
  return 0;
}

export function priceRange(d: EventDraft): string {
  const prices =
    d.saleType === 'SEAT' ? d.grades.map((g) => g.price) : d.saleType === 'ENTRY' ? d.ticketTypes.map((t) => t.price) : [];
  if (prices.length === 0) return d.priceText || '-';
  const min = Math.min(...prices);
  const max = Math.max(...prices);
  const won = (n: number) => (n === 0 ? '무료' : `${n.toLocaleString()}원`);
  return min === max ? won(min) : `${won(min)} ~ ${won(max)}`;
}

function firstScheduleAt(d: EventDraft): string | null {
  const times = d.schedules.filter((s) => s.date && s.time).map((s) => `${s.date}T${s.time}`).sort();
  return times[0] ?? null;
}

/** 단계별 입력 오류. 빈 배열이면 그 단계는 통과 */
export function validateStep(d: EventDraft, step: number): string[] {
  const errors: string[] = [];
  const sells = d.saleType !== 'INFO';

  if (step === 0) {
    if (!d.title.trim()) errors.push('행사명을 입력하세요.');
    if (d.title.length > LIMITS.title) errors.push(`행사명은 ${LIMITS.title}자까지 쓸 수 있어요.`);
    if (!d.category) errors.push('카테고리를 고르세요.');
    if (d.posterUrl && !/^(https?:\/\/|data:image\/)/.test(d.posterUrl)) errors.push('포스터 주소는 http:// 또는 https:// 로 시작해야 해요.');
  }

  if (step === 1) {
    if (!d.venueName.trim()) errors.push('장소명을 입력하세요.');
    if (!d.venueAddress.trim()) errors.push('주소를 입력하세요.');
    if (!d.startDate || !d.endDate) errors.push('행사 기간을 입력하세요.');
    else if (d.endDate < d.startDate) errors.push('종료일이 시작일보다 빠릅니다.');
    if (!sells) {
      if (!/^https?:\/\//.test(d.externalUrl)) errors.push('외부 예매 링크를 http:// 또는 https:// 로 시작하는 주소로 입력하세요.');
    } else {
      if (d.schedules.length === 0) errors.push('회차를 한 개 이상 추가하세요.');
      if (d.schedules.some((s) => !s.date || !s.time)) errors.push('날짜나 시간이 비어 있는 회차가 있어요.');
      if (d.startDate && d.endDate && d.schedules.some((s) => s.date && (s.date < d.startDate || s.date > d.endDate))) {
        errors.push('행사 기간을 벗어난 회차가 있어요.');
      }
      const keys = d.schedules.map((s) => `${s.date} ${s.time}`);
      if (new Set(keys).size !== keys.length) errors.push('같은 날짜·시간의 회차가 중복됐어요.');
    }
  }

  if (step === 2) {
    if (d.saleType === 'SEAT') {
      if (d.grades.length === 0) errors.push('좌석 등급을 한 개 이상 만드세요.');
      if (d.grades.some((g) => !g.name.trim())) errors.push('이름이 비어 있는 등급이 있어요.');
      if (d.grades.some((g) => g.price < 0)) errors.push('가격은 0원 이상이어야 해요.');
      if (d.sections.length === 0) errors.push('구역을 한 개 이상 만드세요.');
      if (d.sections.some((s) => !s.name.trim())) errors.push('이름이 비어 있는 구역이 있어요.');
      if (d.sections.some((s) => s.kind === 'seats'
        && (s.rows < 1 || s.rows > LIMITS.rows || s.seatsPerRow < 1 || s.seatsPerRow > LIMITS.seatsPerRow))) {
        errors.push(`좌석 구역은 1~${LIMITS.rows}열, 열당 1~${LIMITS.seatsPerRow}석으로 입력하세요.`);
      }
      if (d.sections.some((s) => s.kind === 'standing' && (s.capacity < 1 || s.capacity > MAX_STANDING_CAPACITY))) {
        errors.push(`스탠딩 구역의 정원은 1~${MAX_STANDING_CAPACITY.toLocaleString()}명으로 정하세요.`);
      }
      if (d.sections.some((s) => s.kind === 'table' && (s.tableSeats < 1 || s.tableSeats > MAX_TABLE_SEATS))) {
        errors.push(`테이블당 좌석은 1~${MAX_TABLE_SEATS}석으로 정하세요.`);
      }
      if (d.sections.some((s) => !d.grades.some((g) => g.id === s.gradeId))) errors.push('등급이 지정되지 않은 구역이 있어요.');
      if (d.sections.some((s) => Math.abs(s.curve) > MAX_CURVE)) errors.push(`곡률은 -${MAX_CURVE}~${MAX_CURVE}도로 정하세요.`);
    }
    if (d.saleType === 'ENTRY') {
      if (d.ticketTypes.length === 0) errors.push('권종을 한 개 이상 만드세요.');
      if (d.ticketTypes.some((t) => !t.name.trim())) errors.push('이름이 비어 있는 권종이 있어요.');
      if (d.ticketTypes.some((t) => t.price < 0)) errors.push('가격은 0원 이상이어야 해요.');
      if (d.ticketTypes.some((t) => t.quantity < 1)) errors.push('권종 수량은 1 이상이어야 해요.');
    }
  }

  if (step === 3 && sells) {
    const first = firstScheduleAt(d);
    if (!d.saleOpenAt) errors.push('예매 오픈 일시를 입력하세요.');
    else if (first && d.saleOpenAt >= first) errors.push('예매 오픈은 첫 회차 시작보다 빨라야 해요.');
    if (d.saleCloseAt && d.saleOpenAt && d.saleCloseAt <= d.saleOpenAt) errors.push('판매 종료는 예매 오픈보다 늦어야 해요.');
    const max = d.saleMethod === 'LOTTERY' ? POLICY.lotteryMaxPerMember : POLICY.maxPerMember;
    if (d.maxPerMember < 1 || d.maxPerMember > max) errors.push(`1인 최대 매수는 1~${max}매로 정하세요.`);
  }

  if (step === 4) {
    if (!d.description.trim()) errors.push('행사 소개를 입력하세요.');
  }

  if (step === 5) {
    for (let i = 0; i < 5; i += 1) {
      if (validateStep(d, i).length > 0) errors.push(`'${STEPS[i]}' 단계에 채우지 않은 항목이 있어요.`);
    }
  }

  return errors;
}
