// [T-02] 좌석 배치도 편집 모델. 초안(draft)만 원본이고, 좌석 하나하나는 구역에서 매번 계산한다.
// React를 쓰지 않는 순수 함수만 둔다.

// 저장한 좌석별 수정의 키("가로,세로")가 세 자리까지라 999칸이 가장 큰 크기다. 서버 Policy와 같게 둔다
export const SEAT_MAP_MAX_COLUMNS = 999;
export const SEAT_MAP_MAX_ROWS = 999;
export const SEAT_MAP_MAX_SEATS = 5000;
export const SEAT_MAP_MAX_FACILITIES = 500;
export const SEAT_NAME_MAX_LENGTH = 50;
export const FACILITY_NAME_MAX_LENGTH = 100;
/** [P] 좌석 가격 상한 (서버 Policy.REGISTRATION_MAX_PRICE). 1인 최대 4매 합계가 넘치지 않게 둔다 */
export const SEAT_PRICE_MAX = 10_000_000;
export const SECTION_MAX_ROWS = SEAT_MAP_MAX_ROWS;
export const SECTION_MAX_ROW_SEATS = SEAT_MAP_MAX_COLUMNS;
export const SEAT_START_MAX = 999;
export const SECTION_ROW_RISE_MAX = 2;
export const SECTION_ROTATION_MAX = 180;
export const SECTION_CURVE_MAX = 180;
/** 구역 미세 이동의 한도 (칸) */
export const SECTION_SHIFT_MAX = 6;
/** 사진에서 잰 시설을 화면에 그릴 때의 가장 얇은 두께 (칸) */
export const FACILITY_THICK_MIN = 0.15;
/** 사진의 선에 맞추지 못한 벽을 가늘게 그릴 때의 두께 (칸) */
const WALL_THICK_UNMEASURED = 0.3;
/** 열 간격·좌석 간격: 열과 열, 좌석과 좌석 사이 거리 (좌석 한 칸 = 1) */
export const SECTION_ROW_PITCH_MIN = 0.5;
export const SECTION_ROW_PITCH_MAX = 4;
export const GRADE_NAME_MAX_LENGTH = 10;
export const FLOOR_MAX_LENGTH = 10;
export const SECTION_NAME_MAX_LENGTH = 20;
export const SEAT_MAP_AI_IMAGE_MAX_BYTES = 5 * 1024 * 1024;
export const SEAT_MAP_AI_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/webp'] as const;

export type FrontEdge = 'TOP' | 'BOTTOM' | 'LEFT' | 'RIGHT';
export type Numbering = 'LTR' | 'RTL';
export type RowAlign = 'LEFT' | 'CENTER' | 'RIGHT';

export const FACILITY_TYPES = ['STAGE', 'ENTRANCE', 'EXIT', 'CONSOLE', 'WALL', 'PATH', 'STAIRS', 'STANDING'] as const;
export type FacilityType = typeof FACILITY_TYPES[number];
export const FACILITY_LABELS: Record<FacilityType, string> = {
  STAGE: '무대', ENTRANCE: '입구', EXIT: '출구', CONSOLE: '콘솔', WALL: '벽', PATH: '통로', STAIRS: '계단', STANDING: '스탠딩',
};

export interface SeatGrade { id: string; name: string; price: number; color: string }
export interface SeatSection {
  id: string; floor: string; name: string;
  x: number; y: number;
  rowSeats: number[];
  /** 열마다 첫 좌석 번호 (rowSeats와 길이가 같다). 첫 좌석은 numbering 방향이 시작되는 끝 */
  seatStarts: number[];
  /** 무대에서 가장 가까운 열의 이름. 숫자("1", "4") 또는 대문자("A", "C"), 다음 열은 1씩 늘어난다 */
  firstRowLabel: string;
  frontEdge: FrontEdge;
  numbering: Numbering;
  align: RowAlign;
  gradeId: string;
  /** 열 단차: 뒤로 한 열 갈 때마다 올라가는 높이 (좌석 한 칸 폭 = 1). 없거나 0이면 평평하다. 3D 미리보기에만 쓴다 */
  rowRise?: number;
  /** 기울기(도). 구역 가운데를 축으로 시계 방향. 없거나 0이면 반듯하다 */
  rotation?: number;
  /** 굴곡(도). 가장 긴 열이 무대를 감싸며 휘는 각도. 음수면 반대로 휜다. 없거나 0이면 곧다 */
  curve?: number;
  /** 열 간격: 열과 열 사이 거리 (좌석 한 칸 = 1). 없거나 1이면 열이 붙어 있다. 기울기처럼 화면에서만 벌어져 보인다 */
  rowPitch?: number;
  /** 좌석 간격: 한 열 안에서 좌석과 좌석 사이 거리 (기본 1). 열 간격처럼 화면에서만 벌어져 보인다 */
  seatPitch?: number;
  /** 뺀 자리(통로·빈자리)가 좌석 번호를 차지하지 않고, 남은 좌석끼리 번호를 이어 매긴다. 사진에서 자리를 재어 만든 구역에 쓴다 */
  packNumbers?: true;
  /** 미세 이동 (칸 단위). 칸에 딱 맞지 않는 사진 속 자리를 화면에서만 맞춘다 */
  shiftX?: number;
  shiftY?: number;
  /** 열마다 옆으로 어긋난 정도 (좌석 수 단위, 관객 기준 오른쪽이 +). 엇갈려 놓인 열을 화면에서만 맞춘다. rowSeats와 길이가 같다 */
  rowShifts?: number[];
  /** 굴곡이 있을 때 뒤쪽 열도 좌석 간격을 그대로 둔다 (없으면 모든 열이 같은 각도로 벌어져 뒤쪽 열일수록 간격이 넓다) */
  evenSeats?: true;
}
export type SeatKey = `${number},${number}`;
export interface SeatOverride { gradeId?: string; removed?: true }
export interface SeatFacility {
  id: string; type: FacilityType; name: string; x: number; y: number; width: number; height: number;
  /** 스탠딩처럼 층을 알고 있는 시설의 층 이름. 층별 도면으로 나눌 때 쓴다 */
  floor?: string;
  /** 기울기(도). 시설 가운데를 축으로 시계 방향. 없거나 0이면 반듯하다 */
  rotation?: number;
  /**
   * 굴곡(도). 양수면 가운데가 아래로(세로로 긴 시설은 오른쪽으로) 볼록하다. 음수는 반대.
   * 무대는 객석 쪽 변만 둥글어지고, 다른 시설은 긴 변을 따라 띠처럼 휜다. 없거나 0이면 곧다
   */
  curve?: number;
  /** 미세 이동 (칸 단위). 칸에 딱 맞지 않는 사진 속 자리를 화면에서만 맞춘다 */
  shiftX?: number;
  shiftY?: number;
  /** 화면에 그리는 긴 변의 길이와 짧은 변의 두께 (칸 단위). 사진에서 잰 벽·문처럼 한 칸보다 얇은 시설에 쓴다. 없으면 차지한 칸 그대로 */
  span?: number;
  thick?: number;
  /** 원형 무대 (무대만). 차지한 칸에 꽉 차는 원·타원으로 그리고 굴곡은 쓰지 않는다 */
  round?: true;
}
/**
 * 층별 도면. 격자(rows)를 위에서부터 rows칸씩 띠로 잘라 아래층부터 차례로 쓴다 (names[0] = 맨 아래층 = 격자 맨 위 띠).
 * 저장·예매 화면은 지금처럼 한 장의 격자를 그대로 쓰고, 편집기만 띠를 같은 자리에 겹쳐 보여 준다.
 */
export interface FloorPlan { names: string[]; rows: number }
export interface SeatMapDraft {
  columns: number; rows: number;
  grades: SeatGrade[]; sections: SeatSection[];
  overrides: Record<SeatKey, SeatOverride>; facilities: SeatFacility[];
  /** 없으면 층을 나누지 않은 한 장짜리 배치도 */
  floors?: FloorPlan;
}
export const FLOOR_MAX_COUNT = 10;
export const floorCount = (draft: SeatMapDraft) => draft.floors?.names.length ?? 1;
/** 한 층 도면의 세로 칸 수 */
export const floorRows = (draft: SeatMapDraft) => draft.floors?.rows ?? draft.rows;
/** 그 층 도면이 격자에서 시작하는 줄 바로 위까지의 칸 수 */
export const floorOffset = (draft: SeatMapDraft, floor: number) => floor * floorRows(draft);
/** 격자의 세로 칸 y가 몇 번째 층(0부터)인지 */
export const floorOf = (draft: SeatMapDraft, y: number) =>
  Math.min(floorCount(draft) - 1, Math.max(0, Math.floor((y - 1) / floorRows(draft))));
export const floorLabel = (draft: SeatMapDraft, floor: number) => draft.floors?.names[floor] ?? '';

export const GRADE_COLORS = ['#f59e0b', '#a855f7', '#10b981', '#3b82f6', '#ef4444', '#06b6d4', '#ec4899', '#84cc16', '#6366f1', '#f97316', '#14b8a6', '#78716c'];
const GRADE_NAME_SUGGESTIONS = ['VIP석', 'R석', 'S석', 'A석', 'B석', 'C석', '일반석', '휠체어석'];

export const seatKey = (x: number, y: number): SeatKey => `${x},${y}`;

export function emptyDraft(): SeatMapDraft {
  return {
    columns: 40, rows: 24,
    grades: [
      { id: 'g1', name: 'VIP석', price: 0, color: GRADE_COLORS[0] },
      { id: 'g2', name: 'R석', price: 0, color: GRADE_COLORS[1] },
      { id: 'g3', name: 'S석', price: 0, color: GRADE_COLORS[2] },
    ],
    sections: [],
    overrides: {},
    facilities: [{ id: 'f1', type: 'STAGE', name: '무대', x: 11, y: 1, width: 20, height: 2 }],
  };
}

/** 아직 쓰지 않은 새 id. 목록이 한 층 것만 담고 있어도 다른 층과 겹치지 않게 무작위로 짓는다 */
export function newId(prefix: string, items: readonly { id: string }[]) {
  for (;;) {
    const id = `${prefix}${Math.random().toString(36).slice(2, 9)}`;
    if (!items.some(item => item.id === id)) return id;
  }
}

// ---------- 문구 ----------

function hasFinalConsonant(word: string) {
  const ch = word.trim().at(-1) ?? '';
  const code = ch.charCodeAt(0);
  if (code >= 0xac00 && code <= 0xd7a3) return (code - 0xac00) % 28 !== 0;
  return /[013678LMNRlmnr]/.test(ch);
}
/** 받침에 맞는 조사를 붙인다. josa('A구역', '이', '가') → 'A구역이' */
export const josa = (word: string, withFinal: string, withoutFinal: string) =>
  word + (hasFinalConsonant(word) ? withFinal : withoutFinal);

const tidy = (text: string) => text.trim().replace(/\s+/g, ' ');

export function sectionLabel(section: Pick<SeatSection, 'floor' | 'name'>) {
  return [tidy(section.floor), tidy(section.name)].filter(Boolean).join(' ') || '이름 없는 구역';
}

export function facilityLabel(facility: Pick<SeatFacility, 'type' | 'name'>) {
  return tidy(facility.name) || FACILITY_LABELS[facility.type];
}

/** 첫 열 이름으로 쓸 수 있는 값: 1~999 숫자(앞자리 0 없음) 또는 대문자 1~2자. 서버 정규화와 같은 규칙 */
export const isRowLabelStart = (start: string) => /^(?:[1-9]\d{0,2}|[A-Z]{1,2})$/.test(start);

/** A=1, Z=26, AA=27 … (엑셀 열 이름과 같은 방식) */
const lettersToNumber = (letters: string) => [...letters].reduce((n, ch) => n * 26 + ch.charCodeAt(0) - 64, 0);
function numberToLetters(value: number) {
  let n = value;
  let label = '';
  while (n > 0) {
    n -= 1;
    label = String.fromCharCode(65 + (n % 26)) + label;
    n = Math.floor(n / 26);
  }
  return label;
}

/** index번째 열(0부터)의 이름. 첫 열 이름 start에서 이어진다: "4" → 4, 5, 6…, "C" → C, D … Z, AA */
export function rowLabel(index: number, start: string) {
  if (/^[A-Z]+$/.test(start)) return numberToLetters(lettersToNumber(start) + index);
  const first = /^\d+$/.test(start) ? Number(start) : 1;
  return String(first + index);
}

export function seatName(gradeName: string, floor: string, section: string, row: string, number: number) {
  return [gradeName, floor, section, `${row}열`, `${number}번`].map(tidy).filter(Boolean).join(' ');
}

export const formatWon = (price: number) => `${price.toLocaleString('ko-KR')}원`;

// ---------- 구역 기하 ----------

export interface SectionCell { x: number; y: number; row: number; index: number; number: number }

export function sectionSize(section: Pick<SeatSection, 'rowSeats' | 'frontEdge'>) {
  const depth = section.rowSeats.length;
  const across = Math.max(0, ...section.rowSeats);
  return section.frontEdge === 'TOP' || section.frontEdge === 'BOTTOM'
    ? { width: across, height: depth } : { width: depth, height: across };
}

/**
 * 구역의 좌석 칸. 1열은 무대 쪽(frontEdge)에 붙고, 열 번호는 무대에서 멀어질수록 커진다.
 * 좌석 번호·줄 맞춤의 왼쪽/오른쪽은 무대를 바라보는 관객 기준이다.
 * 무대가 아래(BOTTOM)면 관객의 왼쪽이 화면 오른쪽, 무대가 왼쪽(LEFT)이면 관객의 왼쪽이 화면 아래다.
 */
export function sectionCells(section: SeatSection): SectionCell[] {
  const depth = section.rowSeats.length;
  const across = Math.max(0, ...section.rowSeats);
  const cells: SectionCell[] = [];
  for (let row = 0; row < depth; row += 1) {
    const length = section.rowSeats[row];
    const first = section.seatStarts[row] ?? 1;
    const offset = section.align === 'LEFT' ? 0
      : section.align === 'RIGHT' ? across - length : Math.floor((across - length) / 2);
    for (let index = 0; index < length; index += 1) {
      const p = offset + index;
      const [dx, dy] = section.frontEdge === 'TOP' ? [p, row]
        : section.frontEdge === 'BOTTOM' ? [across - 1 - p, depth - 1 - row]
          : section.frontEdge === 'LEFT' ? [row, across - 1 - p]
            : [depth - 1 - row, p];
      cells.push({
        x: section.x + dx, y: section.y + dy, row, index,
        number: first + (section.numbering === 'LTR' ? index : length - 1 - index),
      });
    }
  }
  return cells;
}

export function normalizeRowSeats(rowSeats: readonly number[]) {
  const rows = rowSeats.slice(0, SECTION_MAX_ROWS)
    .map(n => Math.min(SECTION_MAX_ROW_SEATS, Math.max(1, Math.round(Number.isFinite(n) ? n : 1))));
  return rows.length ? rows : [1];
}

/** 첫 좌석 번호를 열 수에 맞춘다. 모자란 열은 마지막 값(없으면 1)을 따른다 */
export function normalizeSeatStarts(seatStarts: readonly number[], rows: number) {
  const starts = seatStarts.slice(0, rows)
    .map(n => Math.min(SEAT_START_MAX, Math.max(1, Math.round(Number.isFinite(n) ? n : 1))));
  const fill = starts.at(-1) ?? 1;
  while (starts.length < rows) starts.push(fill);
  return starts;
}

// ---------- 기울기·굴곡: 화면에 놓이는 자리 ----------
// DB의 좌석 위치는 가로·세로 정수 칸이라 기울인 자리를 담을 수 없다. 그래서 구역은 지금처럼 반듯한 칸을 차지한 채로 저장하고,
// 화면(편집기 2D·3D, 예매 화면)에서만 아래 계산으로 기울이고 휘어서 그린다.

/** 화면에 놓이는 자리. x·y는 칸 단위(칸 (1,1)의 가운데가 0.5, 0.5), angle은 시계 방향 도 */
export interface SeatPlace { x: number; y: number; angle: number }

export const isTilted = (section: Pick<SeatSection, 'rotation' | 'curve' | 'rowPitch' | 'seatPitch' | 'shiftX' | 'shiftY' | 'rowShifts'>) =>
  Boolean(section.rotation) || Boolean(section.curve) || (section.rowPitch !== undefined && section.rowPitch !== 1)
  || (section.seatPitch !== undefined && section.seatPitch !== 1)
  || Boolean(section.shiftX) || Boolean(section.shiftY) || Boolean(section.rowShifts?.some(Boolean));

/** 그 구역의 칸 좌표(연속값)를 화면 자리로 옮기는 함수. 반듯한 구역이면 그대로 돌려준다 */
export function sectionPlacer(section: SeatSection): (x: number, y: number) => SeatPlace {
  if (!isTilted(section)) return (x, y) => ({ x, y, angle: 0 });
  const size = sectionSize(section);
  const across = section.frontEdge === 'TOP' || section.frontEdge === 'BOTTOM' ? size.width : size.height;
  const bent = bender(section.x - 1 + size.width / 2, section.y - 1 + size.height / 2, section.frontEdge, across,
    section.rotation ?? 0, section.curve ?? 0, section.rowPitch ?? 1, section.seatPitch ?? 1, section.evenSeats === true);
  const shiftX = section.shiftX ?? 0;
  const shiftY = section.shiftY ?? 0;
  const rowShifts = section.rowShifts;
  if (!shiftX && !shiftY && !rowShifts) return bent;
  // 열 어긋남: 그 칸이 몇 번째 열인지 보고, 열이 뻗는 방향(무대 쪽을 시계 방향으로 90도 돌린 쪽)으로 옮긴 뒤 놓는다
  const left = section.x - 1;
  const top = section.y - 1;
  const depth = section.rowSeats.length;
  const front = section.frontEdge;
  const [rightX, rightY] = front === 'TOP' ? [1, 0] : front === 'BOTTOM' ? [-1, 0] : front === 'LEFT' ? [0, -1] : [0, 1];
  return (x, y) => {
    const deep = front === 'TOP' ? y - top : front === 'BOTTOM' ? top + size.height - y : front === 'LEFT' ? x - left : left + size.width - x;
    const slide = rowShifts?.[clamp(Math.floor(deep), 0, depth - 1)] ?? 0;
    const place = bent(x + rightX * slide, y + rightY * slide);
    return { x: place.x + shiftX, y: place.y + shiftY, angle: place.angle };
  };
}

/**
 * 가운데(centerX, centerY)를 축으로 rotation만큼 돌리고, front 쪽을 감싸며 across 길이가 curve만큼 휘게 옮기는 함수.
 * rowPitch·seatPitch: 앞뒤(열)·좌우(좌석) 방향 간격을 가운데 기준으로 그 배수만큼 벌린다.
 * 구역과 시설(띠 모양)이 함께 쓴다
 */
function bender(centerX: number, centerY: number, front: FrontEdge, across: number, rotation: number, curve: number,
  rowPitch = 1, seatPitch = 1, evenSeats = false): (x: number, y: number) => SeatPlace {
  // front: 무대 쪽, right: front를 시계 방향으로 90도 돌린 쪽 (열이 뻗는 방향)
  const [frontX, frontY] = front === 'TOP' ? [0, -1] : front === 'BOTTOM' ? [0, 1]
    : front === 'LEFT' ? [-1, 0] : [1, 0];
  const rightX = -frontY;
  const rightY = frontX;
  const bend = (curve * Math.PI) / 180;
  // 가장 긴 열이 bend만큼 휘는 원의 반지름. 원의 중심은 가운데에서 무대 쪽으로 radius만큼 떨어져 있다
  const radius = Math.abs(bend) < 1e-3 ? 0 : (across * seatPitch) / bend;
  const turn = (rotation * Math.PI) / 180;
  const cos = Math.cos(turn);
  const sin = Math.sin(turn);
  return (x, y) => {
    const dx = x - centerX;
    const dy = y - centerY;
    let side = (dx * rightX + dy * rightY) * seatPitch;
    let back = -(dx * frontX + dy * frontY) * rowPitch;
    let swing = 0;
    if (radius) {
      const reach = radius + back;
      swing = side / (evenSeats && reach * radius > 0 ? reach : radius);
      side = reach * Math.sin(swing);
      back = reach * Math.cos(swing) - radius;
    }
    const localX = side * rightX - back * frontX;
    const localY = side * rightY - back * frontY;
    return {
      x: centerX + localX * cos - localY * sin,
      y: centerY + localX * sin + localY * cos,
      angle: rotation - (swing * 180) / Math.PI,
    };
  };
}

/** 기울인 구역이 화면에서 차지하는 테두리 (칸 단위 점들). 반듯한 구역이면 네 귀퉁이 */
export function sectionOutline(section: SeatSection): { x: number; y: number }[] {
  const place = sectionPlacer(section);
  const { width, height } = sectionSize(section);
  const left = section.x - 1;
  const top = section.y - 1;
  const steps = isTilted(section) ? 12 : 1;
  const points: { x: number; y: number }[] = [];
  const edge = (fromX: number, fromY: number, toX: number, toY: number) => {
    for (let step = 0; step < steps; step += 1) {
      points.push(place(fromX + ((toX - fromX) * step) / steps, fromY + ((toY - fromY) * step) / steps));
    }
  };
  edge(left, top, left + width, top);
  edge(left + width, top, left + width, top + height);
  edge(left + width, top + height, left, top + height);
  edge(left, top + height, left, top);
  return points;
}

export const isShaped = (facility: Pick<SeatFacility, 'rotation' | 'curve' | 'shiftX' | 'shiftY' | 'span' | 'thick' | 'round'>) =>
  Boolean(facility.rotation) || Boolean(facility.curve) || Boolean(facility.shiftX) || Boolean(facility.shiftY)
  || facility.span !== undefined || facility.thick !== undefined || facility.round === true;

const OUTLINE_STEPS = 16;
/** 무대의 둥근 변이 파고드는 깊이는 무대 두께의 이만큼까지 */
export const STAGE_BULGE_MAX = 0.85;

/**
 * 시설이 화면에서 차지하는 테두리 (칸 단위 점들). 반듯한 시설이면 네 귀퉁이.
 * 무대는 뒤쪽 변은 곧고 객석 쪽 변(가로로 길면 아래, 세로로 길면 오른쪽)만 둥글다. 차지한 칸 밖으로 나가지 않는다.
 * 원형 무대(round)는 차지한 칸에 꽉 차는 원·타원이다.
 * 다른 시설(벽·통로 등)은 긴 변을 따라 띠처럼 휘고, 휜 만큼 차지한 칸 밖으로 나간다.
 */
export function facilityOutline(facility: SeatFacility): { x: number; y: number }[] {
  const left = facility.x - 1;
  const top = facility.y - 1;
  const { width, height } = facility;
  const corners = [{ x: left, y: top }, { x: left + width, y: top }, { x: left + width, y: top + height }, { x: left, y: top + height }];
  if (!isShaped(facility)) return corners;
  const wide = width >= height;
  const centerX = left + width / 2;
  const centerY = top + height / 2;
  const rotation = facility.rotation ?? 0;
  const curve = facility.curve ?? 0;
  const shiftX = facility.shiftX ?? 0;
  const shiftY = facility.shiftY ?? 0;
  if (facility.type !== 'STAGE') {
    // 사진에서 잰 길이·두께가 있으면 가운데를 그대로 두고 그 크기로 그린다
    const long = facility.span ?? (wide ? width : height);
    const short = facility.thick ?? (wide ? height : width);
    const halfX = (wide ? long : short) / 2;
    const halfY = (wide ? short : long) / 2;
    const drawn = [{ x: centerX - halfX, y: centerY - halfY }, { x: centerX + halfX, y: centerY - halfY },
      { x: centerX + halfX, y: centerY + halfY }, { x: centerX - halfX, y: centerY + halfY }];
    const place = bender(centerX, centerY, wide ? 'TOP' : 'LEFT', long, rotation, curve);
    const steps = rotation || curve ? OUTLINE_STEPS : 1;
    const points: { x: number; y: number }[] = [];
    drawn.forEach((from, index) => {
      const to = drawn[(index + 1) % 4];
      for (let step = 0; step < steps; step += 1) {
        const at = place(from.x + ((to.x - from.x) * step) / steps, from.y + ((to.y - from.y) * step) / steps);
        points.push({ x: at.x + shiftX, y: at.y + shiftY });
      }
    });
    return points;
  }
  if (facility.round) {
    const turned = (rotation * Math.PI) / 180;
    return Array.from({ length: OUTLINE_STEPS * 2 }, (_, step) => {
      const angle = (step * Math.PI) / OUTLINE_STEPS;
      const u = (Math.cos(angle) * width) / 2;
      const v = (Math.sin(angle) * height) / 2;
      return { x: centerX + u * Math.cos(turned) - v * Math.sin(turned) + shiftX, y: centerY + u * Math.sin(turned) + v * Math.cos(turned) + shiftY };
    });
  }
  const length = wide ? width : height;
  const depth = wide ? height : width;
  const bend = (Math.abs(curve) * Math.PI) / 180;
  // 객석 쪽 변이 length를 현으로 bend만큼 휘는 원호. offset(u): 가운데에서 0, 양 끝에서 sag
  const radius = bend < 1e-3 ? 0 : length / 2 / Math.sin(Math.min(bend, Math.PI) / 2);
  const offset = (u: number) => (radius ? radius - Math.sqrt(Math.max(0, radius * radius - u * u)) : 0);
  const sag = offset(length / 2);
  const squeeze = sag > depth * STAGE_BULGE_MAX ? (depth * STAGE_BULGE_MAX) / sag : 1;
  const turn = bender(centerX, centerY, 'TOP', length, rotation, 0);
  // u: 긴 변을 따라 가운데가 0, d: 뒤쪽 변에서 객석 쪽으로 잰 깊이
  const at = (u: number, d: number) => {
    const spot = wide ? turn(centerX + u, top + d) : turn(left + d, centerY + u);
    return { x: spot.x, y: spot.y };
  };
  const points = [at(-length / 2, 0), at(length / 2, 0)];
  for (let step = 0; step <= OUTLINE_STEPS; step += 1) {
    const u = length / 2 - (length * step) / OUTLINE_STEPS;
    const dip = squeeze * (curve > 0 ? offset(u) : sag - offset(u));
    points.push(at(u, depth - dip));
  }
  return shiftX || shiftY ? points.map(point => ({ x: point.x + shiftX, y: point.y + shiftY })) : points;
}

/** 점이 테두리(다각형) 안에 있는지 */
export function insideOutline(outline: readonly { x: number; y: number }[], x: number, y: number) {
  let inside = false;
  for (let i = 0, j = outline.length - 1; i < outline.length; j = i, i += 1) {
    const a = outline[i];
    const b = outline[j];
    if ((a.y > y) !== (b.y > y) && x < ((b.x - a.x) * (y - a.y)) / (b.y - a.y) + a.x) inside = !inside;
  }
  return inside;
}

/** 기울인 구역의 좌석이 화면에 놓이는 자리: 좌석 이름 → 자리. 기울인 구역이 없으면 빈 Map */
export function tiltedSeatPlaces(draft: SeatMapDraft, seats: readonly DerivedSeat[]): Map<string, SeatPlace> {
  const places = new Map<string, SeatPlace>();
  const placers = new Map(draft.sections.filter(isTilted).map(section => [section.id, sectionPlacer(section)]));
  if (!placers.size) return places;
  for (const seat of seats) {
    const place = placers.get(seat.sectionId);
    if (place) places.set(seat.name, place(seat.x - 0.5, seat.y - 0.5));
  }
  return places;
}

// ---------- 좌석 계산과 문제 ----------

export interface DerivedSeat {
  key: SeatKey; x: number; y: number;
  name: string; price: number; gradeId: string; sectionId: string;
  row: string; number: number; removed: boolean;
}

export type ProblemCode =
  | 'GRID_SIZE' | 'GRADE_NAME' | 'PRICE_INVALID' | 'FREE_PRICE' | 'OUTSIDE_GRID' | 'OVERLAP'
  | 'DUPLICATE_SECTION' | 'DUPLICATE_NAME' | 'NAME_TOO_LONG' | 'ROW_LABEL' | 'SEAT_START'
  | 'NO_SEATS' | 'TOO_MANY_SEATS' | 'TOO_MANY_FACILITIES' | 'BLOCKED_SECTION' | 'NO_STAIRS';

export interface ProblemTarget { kind: 'section' | 'facility' | 'grade'; id: string }
export interface SeatMapProblem {
  code: ProblemCode;
  severity: 'error' | 'warning';
  message: string;
  target?: ProblemTarget;
}

export interface SeatDerivation {
  seats: DerivedSeat[];
  removed: DerivedSeat[];
  problems: SeatMapProblem[];
}

/** 사람이 지나갈 수 없는 시설. 나머지(통로·계단·입구·출구·스탠딩)와 빈칸은 지나갈 수 있다 */
const SOLID_FACILITIES: ReadonlySet<FacilityType> = new Set(['STAGE', 'WALL', 'CONSOLE']);

/**
 * 들어갈 길이 없는 구역의 id. 층마다 따로 본다. 그 층에 입구·출구가 있으면 거기서, 없고 계단이 있으면 계단에서,
 * 둘 다 없으면 도면 바깥에서 빈칸·통로를 따라 걸어 본다 (위·아래·옆으로만).
 * 걸어서 닿은 칸이 구역의 어느 좌석 옆에도 없으면 막힌 구역이다.
 */
function blockedSections(draft: SeatMapDraft, seats: readonly DerivedSeat[]): Set<string> {
  // 층 도면 바깥을 한 칸 두른 격자. 칸 번호 = y * width + x (x: 0~columns+1, y: 0~rows+1, y는 그 층 안에서의 줄)
  const width = draft.columns + 2;
  const rows = floorRows(draft);
  const height = rows + 2;
  const blocked = new Set(seats.map(seat => seat.sectionId));
  for (let floor = 0; floor < floorCount(draft); floor += 1) {
    const top = floorOffset(draft, floor);
    const inside = (x: number, y: number) => x >= 1 && y >= 1 && x <= draft.columns && y <= rows;
    const here = seats.filter(seat => floorOf(draft, seat.y) === floor);
    const solid = new Uint8Array(width * height);
    for (const seat of here) solid[(seat.y - top) * width + seat.x] = 1;
    const doors: number[] = [];
    const stairs: number[] = [];
    for (const facility of draft.facilities) {
      if (floorOf(draft, facility.y) !== floor) continue;
      const door = facility.type === 'ENTRANCE' || facility.type === 'EXIT';
      const stair = facility.type === 'STAIRS';
      if (!door && !stair && !SOLID_FACILITIES.has(facility.type)) continue;
      for (let y = facility.y - top; y < facility.y - top + facility.height; y += 1) {
        for (let x = facility.x; x < facility.x + facility.width; x += 1) {
          if (!inside(x, y)) continue;
          if (door) doors.push(y * width + x);
          else if (stair) stairs.push(y * width + x);
          else solid[y * width + x] = 1;
        }
      }
    }
    const queue = doors.length ? doors : stairs;
    const fromInside = queue.length > 0;
    if (!fromInside) {
      for (let x = 0; x < width; x += 1) queue.push(x, (height - 1) * width + x);
      for (let y = 1; y < height - 1; y += 1) queue.push(y * width, y * width + width - 1);
    }
    const reached = new Uint8Array(width * height);
    for (const cell of queue) reached[cell] = 1;
    for (let head = 0; head < queue.length; head += 1) {
      const x = queue[head] % width;
      const y = (queue[head] - x) / width;
      for (const [nextX, nextY] of [[x + 1, y], [x - 1, y], [x, y + 1], [x, y - 1]]) {
        // 입구·출구·계단에서 출발했으면 도면 안에서만 걷는다 (바깥으로 돌아 들어가는 길은 없다)
        if (nextX < 0 || nextY < 0 || nextX >= width || nextY >= height || (fromInside && !inside(nextX, nextY))) continue;
        const next = nextY * width + nextX;
        if (reached[next] || solid[next]) continue;
        reached[next] = 1;
        queue.push(next);
      }
    }
    for (const seat of here) {
      if (!blocked.has(seat.sectionId)) continue;
      const at = (seat.y - top) * width + seat.x;
      if (reached[at + 1] || reached[at - 1] || reached[at + width] || reached[at - width]) blocked.delete(seat.sectionId);
    }
  }
  return blocked;
}

const validPrice = (price: number) => Number.isInteger(price) && price >= 0 && price <= SEAT_PRICE_MAX;

export function deriveSeats(draft: SeatMapDraft): SeatDerivation {
  const problems: SeatMapProblem[] = [];
  const error = (code: ProblemCode, message: string, target?: ProblemTarget) =>
    problems.push({ code, severity: 'error', message, target });

  if (!Number.isInteger(draft.columns) || draft.columns < 1 || draft.columns > SEAT_MAP_MAX_COLUMNS
    || !Number.isInteger(draft.rows) || draft.rows < 1 || draft.rows > SEAT_MAP_MAX_ROWS) {
    error('GRID_SIZE', `배치도 크기는 가로 1~${SEAT_MAP_MAX_COLUMNS}칸, 세로 1~${SEAT_MAP_MAX_ROWS}칸이에요.`);
  }

  const grades = new Map(draft.grades.map(grade => [grade.id, grade]));
  const gradeNames = new Set<string>();
  for (const grade of draft.grades) {
    const target: ProblemTarget = { kind: 'grade', id: grade.id };
    const name = grade.name.trim();
    if (!name) error('GRADE_NAME', '이름이 비어 있는 등급이 있어요.', target);
    else if (/\s/.test(name)) error('GRADE_NAME', `등급 이름 ‘${name}’에서 띄어쓰기를 빼 주세요.`, target);
    else if (gradeNames.has(name.toUpperCase())) error('GRADE_NAME', `등급 ‘${name}’이 두 번 있어요.`, target);
    gradeNames.add(name.toUpperCase());
    if (!validPrice(grade.price)) error('PRICE_INVALID', `‘${name || '이름 없는 등급'}’ 가격을 0원부터 ${formatWon(SEAT_PRICE_MAX)}까지 정수로 입력해 주세요.`, target);
  }

  const inGrid = (x: number, y: number) => x >= 1 && y >= 1 && x <= draft.columns && y <= draft.rows;
  type Owner = { target: ProblemTarget; label: string; tilted?: boolean };
  const occupied = new Map<SeatKey, Owner>();
  const overlaps = new Set<string>();
  function occupy(key: SeatKey, owner: Owner) {
    const current = occupied.get(key);
    if (!current) {
      occupied.set(key, owner);
      return;
    }
    if (current.target.id === owner.target.id) return;
    const pair = [current.target.id, owner.target.id].sort().join('|');
    if (overlaps.has(pair)) return;
    overlaps.add(pair);
    // 기울인 구역은 차지한 칸과 보이는 자리가 달라서, 칸이 겹쳐도 막지 않고 알려만 준다 (저장할 때 겹친 좌석은 빈칸으로 옮겨 적는다)
    if (current.tilted || owner.tilted) {
      problems.push({
        code: 'OVERLAP', severity: 'warning', target: owner.target,
        message: `${josa(current.label, '과', '와')} ${josa(owner.label, '이', '가')} 차지한 칸이 겹쳐요. 기울인 구역이라 저장은 되지만, 화면에서 겹쳐 보이지 않는지 확인해 주세요.`,
      });
      return;
    }
    error('OVERLAP', `${josa(current.label, '과', '와')} ${josa(owner.label, '이', '가')} 겹쳐요.`, owner.target);
  }

  const seats: DerivedSeat[] = [];
  const removed: DerivedSeat[] = [];
  const sectionKeys = new Set<string>();
  const usedGrades = new Set<string>();
  for (const section of draft.sections) {
    const target: ProblemTarget = { kind: 'section', id: section.id };
    const label = sectionLabel(section);
    const identity = `${tidy(section.floor)}|${tidy(section.name)}`.toUpperCase();
    if (sectionKeys.has(identity)) {
      error('DUPLICATE_SECTION', `${josa(label, '이', '가')} 두 번 있어요. 층이나 구역 이름을 바꿔 주세요.`, target);
    }
    sectionKeys.add(identity);
    if (!isRowLabelStart(section.firstRowLabel)) {
      error('ROW_LABEL', `${label}의 첫 열 이름은 1~999 숫자나 A~ZZ 영문 대문자로 적어 주세요.`, target);
    }
    if (section.seatStarts.length !== section.rowSeats.length
      || section.seatStarts.some(n => !Number.isInteger(n) || n < 1 || n > SEAT_START_MAX)) {
      error('SEAT_START', `${label}의 열별 첫 좌석 번호를 열마다 1~${SEAT_START_MAX}로 적어 주세요.`, target);
    }

    let outside = false;
    let tooLong = false;
    const cells = sectionCells(section);
    if (section.packNumbers) {
      // 뺀 자리는 번호를 차지하지 않는다: 열마다 남은 좌석만 차례로 번호를 매긴다
      const kept = new Map<number, SectionCell[]>();
      for (const cell of cells) {
        if (draft.overrides[seatKey(cell.x, cell.y)]?.removed) continue;
        const row = kept.get(cell.row);
        if (row) row.push(cell); else kept.set(cell.row, [cell]);
      }
      for (const [row, seated] of kept) {
        seated.sort((a, b) => a.index - b.index);
        const first = section.seatStarts[row] ?? 1;
        seated.forEach((cell, nth) => { cell.number = first + (section.numbering === 'LTR' ? nth : seated.length - 1 - nth); });
      }
    }
    for (const cell of cells) {
      if (!inGrid(cell.x, cell.y)) {
        outside = true;
        continue;
      }
      const key = seatKey(cell.x, cell.y);
      const override = draft.overrides[key];
      const grade = grades.get(override?.gradeId ?? section.gradeId) ?? grades.get(section.gradeId);
      const row = rowLabel(cell.row, section.firstRowLabel);
      const seat: DerivedSeat = {
        key, x: cell.x, y: cell.y,
        name: seatName(grade?.name ?? '', section.floor, section.name, row, cell.number),
        price: grade?.price ?? 0, gradeId: grade?.id ?? section.gradeId, sectionId: section.id,
        row, number: cell.number, removed: override?.removed === true,
      };
      if (seat.removed) {
        removed.push(seat);
        continue;
      }
      seats.push(seat);
      usedGrades.add(seat.gradeId);
      occupy(key, { target, label, tilted: isTilted(section) });
      if (seat.name.length > SEAT_NAME_MAX_LENGTH) tooLong = true;
    }
    if (!grades.has(section.gradeId)) error('GRADE_NAME', `${label}의 등급을 골라 주세요.`, target);
    const sectionBox = sectionRect(section);
    if (!outside && floorOf(draft, sectionBox.y) !== floorOf(draft, sectionBox.y + sectionBox.height - 1)) {
      error('OUTSIDE_GRID', `${josa(label, '이', '가')} 그 층 도면 아래로 넘어갔어요. 위로 옮기거나 층 도면을 넓혀 주세요.`, target);
    }
    if (outside) error('OUTSIDE_GRID', `${josa(label, '이', '가')} 배치도 밖으로 나갔어요. 옮기거나 배치도를 넓혀 주세요.`, target);
    if (tooLong) error('NAME_TOO_LONG', `${label} 좌석 이름이 ${SEAT_NAME_MAX_LENGTH}자를 넘어요. 층·구역·등급 이름을 줄여 주세요.`, target);
  }

  for (const facility of draft.facilities) {
    const target: ProblemTarget = { kind: 'facility', id: facility.id };
    const label = facilityLabel(facility);
    let outside = false;
    for (let y = facility.y; y < facility.y + facility.height; y += 1) {
      for (let x = facility.x; x < facility.x + facility.width; x += 1) {
        if (inGrid(x, y)) occupy(seatKey(x, y), { target, label });
        else outside = true;
      }
    }
    if (outside) error('OUTSIDE_GRID', `${josa(label, '이', '가')} 배치도 밖으로 나갔어요.`, target);
    else if (floorOf(draft, facility.y) !== floorOf(draft, facility.y + facility.height - 1)) {
      error('OUTSIDE_GRID', `${josa(label, '이', '가')} 그 층 도면 아래로 넘어갔어요.`, target);
    }
  }

  const labels = new Map(draft.sections.map(section => [section.id, sectionLabel(section)]));
  const names = new Map<string, DerivedSeat>();
  let duplicates = 0;
  for (const seat of seats) {
    const key = seat.name.toUpperCase();
    const first = names.get(key);
    if (!first) {
      names.set(key, seat);
    } else if (duplicates < 3) {
      duplicates += 1;
      const where = first.sectionId === seat.sectionId ? ''
        : ` (${labels.get(first.sectionId)}, ${labels.get(seat.sectionId)})`;
      error('DUPLICATE_NAME', `좌석 이름 ‘${seat.name}’이 두 번 나와요${where}.`, { kind: 'section', id: seat.sectionId });
    }
  }

  if (!seats.length) error('NO_SEATS', '예매할 좌석을 한 자리 이상 만들어 주세요.');
  if (seats.length > SEAT_MAP_MAX_SEATS) {
    error('TOO_MANY_SEATS', `좌석은 ${SEAT_MAP_MAX_SEATS.toLocaleString('ko-KR')}석까지 만들 수 있어요. 지금 ${seats.length.toLocaleString('ko-KR')}석이에요.`);
  }
  if (draft.facilities.length > SEAT_MAP_MAX_FACILITIES) {
    error('TOO_MANY_FACILITIES', `시설은 ${SEAT_MAP_MAX_FACILITIES}개까지 둘 수 있어요.`);
  }

  // 기울인 구역이 화면에서 다른 좌석·시설과 겹쳐 보이는지 (같은 층끼리만). 구역 쌍마다 한 번만 알린다
  const tilted = draft.sections.filter(isTilted);
  if (tilted.length) {
    const labelsById = new Map(draft.sections.map(section => [section.id, sectionLabel(section)]));
    const placers = new Map(tilted.map(section => [section.id, sectionPlacer(section)]));
    const placed = seats.map(seat => {
      const place = placers.get(seat.sectionId);
      const at = place ? place(seat.x - 0.5, seat.y - 0.5) : { x: seat.x - 0.5, y: seat.y - 0.5 };
      return { seat, x: at.x, y: at.y, floor: floorOf(draft, seat.y), tilted: Boolean(place) };
    });
    const buckets = new Map<string, typeof placed>();
    for (const item of placed) {
      const bucket = `${item.floor}:${Math.floor(item.x)}:${Math.floor(item.y)}`;
      buckets.set(bucket, [...(buckets.get(bucket) ?? []), item]);
    }
    const outlines = new Map(draft.facilities.filter(isShaped).map(facility => [facility.id, facilityOutline(facility)]));
    const told = new Set<string>();
    const tell = (id: string, other: string, otherLabel: string) => {
      const pair = [id, other].sort().join('|');
      if (told.has(pair)) return;
      told.add(pair);
      problems.push({
        code: 'OVERLAP', severity: 'warning', target: { kind: 'section', id },
        message: `기울인 ${josa(labelsById.get(id) ?? '구역', '이', '가')} ${josa(otherLabel, '과', '와')} 겹쳐 보여요. 옮기거나 각도를 줄여 주세요.`,
      });
    };
    for (const item of placed) {
      if (!item.tilted) continue;
      for (let dy = -1; dy <= 1; dy += 1) {
        for (let dx = -1; dx <= 1; dx += 1) {
          for (const other of buckets.get(`${item.floor}:${Math.floor(item.x) + dx}:${Math.floor(item.y) + dy}`) ?? []) {
            if (other.seat.sectionId === item.seat.sectionId) continue;
            if (Math.hypot(other.x - item.x, other.y - item.y) < 0.75) tell(item.seat.sectionId, other.seat.sectionId, labelsById.get(other.seat.sectionId) ?? '다른 구역');
          }
        }
      }
      for (const facility of draft.facilities) {
        if (floorOf(draft, facility.y) !== item.floor) continue;
        // 기울이거나 사진에서 잰 시설은 차지한 칸이 아니라 화면에 그려진 모양으로 본다 (비스듬한 벽 옆의 좌석을 겹쳤다고 하지 않게)
        const covered = isShaped(facility)
          ? insideOutline(outlines.get(facility.id) ?? [], item.x, item.y)
          : item.x > facility.x - 1 && item.x < facility.x - 1 + facility.width && item.y > facility.y - 1 && item.y < facility.y - 1 + facility.height;
        if (covered) tell(item.seat.sectionId, facility.id, facilityLabel(facility));
      }
    }
  }

  const blocked = blockedSections(draft, seats);
  const hasDoors = draft.facilities.some(facility => facility.type === 'ENTRANCE' || facility.type === 'EXIT');
  for (const section of draft.sections) {
    if (!blocked.has(section.id)) continue;
    const label = sectionLabel(section);
    problems.push({
      code: 'BLOCKED_SECTION', severity: 'warning', target: { kind: 'section', id: section.id },
      message: hasDoors
        ? `${label}에 들어갈 길이 없어요. 입구·출구에서 이 구역까지 통로나 빈칸이 이어지게 해 주세요.`
        : `${josa(label, '이', '가')} 다른 구역·벽에 둘러싸여 들어갈 길이 없어요. 통로를 내 주세요.`,
    });
  }

  const floors = new Set(draft.sections.map(section => tidy(section.floor).toUpperCase()));
  if ((floors.size > 1 || floorCount(draft) > 1) && !draft.facilities.some(facility => facility.type === 'STAIRS')) {
    problems.push({
      code: 'NO_STAIRS', severity: 'warning',
      message: `층이 ${Math.max(floors.size, floorCount(draft))}개인데 계단이 없어요. 위층으로 올라가는 계단을 시설로 그려 주세요.`,
    });
  }

  for (const grade of draft.grades) {
    if (usedGrades.has(grade.id) && grade.price === 0) {
      problems.push({
        code: 'FREE_PRICE', severity: 'warning', target: { kind: 'grade', id: grade.id },
        message: `‘${grade.name}’ 가격이 0원이라 무료로 팔려요. 유료라면 가격을 넣어 주세요.`,
      });
    }
  }

  problems.sort((a, b) => (a.severity === b.severity ? 0 : a.severity === 'error' ? -1 : 1));
  return { seats, removed, problems };
}

export interface TicketingPayload {
  columns: number;
  rows: number;
  seats: { name: string; x: number; y: number; price: number }[];
  facilities: { name: string; type: FacilityType; x: number; y: number; width: number; height: number }[];
}

/** 등록 API에 보낼 배치. 막히는 문제가 있으면 첫 문제를 한국어 메시지로 던진다 */
export function toTicketingPayload(draft: SeatMapDraft): TicketingPayload {
  const { seats, problems } = deriveSeats(draft);
  const blocking = problems.find(problem => problem.severity === 'error');
  if (blocking) throw new Error(blocking.message);
  // DB는 한 칸에 좌석 하나만 받는다. 기울인 구역 때문에 칸이 겹친 좌석은 비어 있는 칸으로 옮겨 적는다
  // (예매 화면은 편집기 상태를 읽어 제자리에 그리므로, 옮겨 적은 칸은 겹치지 않기 위한 번호일 뿐이다).
  const tiltedIds = new Set(draft.sections.filter(isTilted).map(section => section.id));
  const taken = new Set<SeatKey>();
  const moved: DerivedSeat[] = [];
  const placed: TicketingPayload['seats'] = [];
  for (const seat of [...seats].sort((a, b) => Number(tiltedIds.has(a.sectionId)) - Number(tiltedIds.has(b.sectionId)))) {
    if (taken.has(seat.key)) {
      moved.push(seat);
      continue;
    }
    taken.add(seat.key);
    placed.push({ name: seat.name, x: seat.x, y: seat.y, price: seat.price });
  }
  let rows = draft.rows;
  let cursor = 0;
  for (const seat of moved) {
    while (taken.has(seatKey((cursor % draft.columns) + 1, Math.floor(cursor / draft.columns) + 1))) cursor += 1;
    const x = (cursor % draft.columns) + 1;
    const y = Math.floor(cursor / draft.columns) + 1;
    if (y > SEAT_MAP_MAX_ROWS) throw new Error('겹친 좌석을 옮겨 적을 빈칸이 없어요. 기울인 구역을 다른 구역과 떨어뜨려 주세요.');
    taken.add(seatKey(x, y));
    rows = Math.max(rows, y);
    placed.push({ name: seat.name, x, y, price: seat.price });
  }
  return {
    columns: draft.columns,
    rows,
    seats: placed,
    facilities: draft.facilities.map(facility => ({
      name: facilityLabel(facility).slice(0, FACILITY_NAME_MAX_LENGTH), type: facility.type,
      x: facility.x, y: facility.y, width: facility.width, height: facility.height,
    })),
  };
}

// ---------- 배치 보조 ----------

export interface Rect { x: number; y: number; width: number; height: number }

const intersects = (a: Rect, b: Rect) =>
  a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height;

export function sectionRect(section: SeatSection): Rect {
  return { x: section.x, y: section.y, ...sectionSize(section) };
}

function occupiedRects(draft: SeatMapDraft, exceptId?: string): Rect[] {
  return [
    ...draft.sections.filter(section => section.id !== exceptId).map(sectionRect),
    ...draft.facilities.filter(facility => facility.id !== exceptId),
  ];
}

const fitsGrid = (rect: Rect, columns: number, rows: number) =>
  rect.x >= 1 && rect.y >= 1 && rect.x + rect.width - 1 <= columns && rect.y + rect.height - 1 <= rows;

/** 다른 구역·시설과 겹치지 않는 빈자리. 무대 아래 한 칸 띄운 곳부터, 같은 줄이면 가운데에 가까운 곳 */
export function findFreeSpot(draft: SeatMapDraft, width: number, height: number, floor = 0): { x: number; y: number } {
  const top = floorOffset(draft, floor);
  const bottom = top + floorRows(draft);
  const taken = occupiedRects(draft);
  const center = (draft.columns - width) / 2 + 1;
  const xs = Array.from({ length: Math.max(0, draft.columns - width + 1) }, (_, i) => i + 1)
    .sort((a, b) => Math.abs(a - center) - Math.abs(b - center));
  // 무대는 보통 1층에만 있다. 다른 층에서도 같은 자리(무대 아래 한 칸)부터 찾는다
  const belowStage = Math.max(top + 1, ...draft.facilities.filter(facility => facility.type === 'STAGE')
    .map(facility => top + facility.y - floorOffset(draft, floorOf(draft, facility.y)) + facility.height + 1));
  for (const start of [belowStage, top + 1]) {
    for (let y = start; y + height - 1 <= bottom; y += 1) {
      for (const x of xs) {
        const rect = { x, y, width, height };
        if (!taken.some(other => intersects(rect, other))) return { x, y };
      }
    }
  }
  return { x: 1, y: top + 1 };
}

/** 겹치면 가까운 빈자리로 옮긴다. 자리가 없으면 그대로 둔다 */
function nudge(rect: Rect, taken: readonly Rect[], columns: number, rows: number): Rect {
  const free = (candidate: Rect) => fitsGrid(candidate, columns, rows) && !taken.some(other => intersects(candidate, other));
  const start = {
    ...rect,
    x: Math.min(Math.max(1, rect.x), Math.max(1, columns - rect.width + 1)),
    y: Math.min(Math.max(1, rect.y), Math.max(1, rows - rect.height + 1)),
  };
  if (free(start)) return start;
  for (let distance = 1; distance <= Math.max(columns, rows); distance += 1) {
    const ring: Rect[] = [];
    for (let dy = -distance; dy <= distance; dy += 1) {
      for (let dx = -distance; dx <= distance; dx += 1) {
        if (Math.max(Math.abs(dx), Math.abs(dy)) === distance) ring.push({ ...start, x: start.x + dx, y: start.y + dy });
      }
    }
    ring.sort((a, b) => Math.hypot(a.x - start.x, a.y - start.y) - Math.hypot(b.x - start.x, b.y - start.y));
    const found = ring.find(free);
    if (found) return found;
  }
  return start;
}

function nextSectionName(name: string) {
  const match = name.match(/^(.*?)(\d+|[A-Z])([^\dA-Z]*)$/);
  if (!match) return name ? `${name} 2` : '';
  const [, prefix, token, suffix] = match;
  if (/\d/.test(token)) return `${prefix}${Number(token) + 1}${suffix}`;
  return token === 'Z' ? `${name} 2` : `${prefix}${String.fromCharCode(token.charCodeAt(0) + 1)}${suffix}`;
}

// ---------- 리듀서 ----------

export type SectionShape = Omit<SeatSection, 'id' | 'x' | 'y'>;

export type SeatMapAction =
  | { type: 'replace'; draft: SeatMapDraft }
  | { type: 'resizeGrid'; columns: number; rows: number }
  | { type: 'addFloor' }
  | { type: 'deleteFloor'; floor: number }
  | { type: 'addGrade'; id: string }
  | { type: 'updateGrade'; id: string; patch: Partial<Omit<SeatGrade, 'id'>> }
  | { type: 'deleteGrade'; id: string; replaceWith?: string }
  | { type: 'addSection'; id: string; section: SectionShape; floor?: number }
  | { type: 'updateSection'; id: string; patch: Partial<Omit<SeatSection, 'id'>> }
  | { type: 'duplicateSection'; id: string; newId: string }
  | { type: 'deleteSection'; id: string }
  | { type: 'moveSection'; id: string; dx: number; dy: number }
  | { type: 'paintSeats'; keys: readonly SeatKey[]; gradeId: string }
  | { type: 'setSeatsRemoved'; keys: readonly SeatKey[]; removed: boolean }
  | { type: 'addFacility'; facility: SeatFacility }
  | { type: 'updateFacility'; id: string; patch: Partial<Omit<SeatFacility, 'id'>> }
  | { type: 'moveFacility'; id: string; dx: number; dy: number }
  | { type: 'deleteFacility'; id: string };

export function isGradeInUse(draft: SeatMapDraft, gradeId: string) {
  return draft.sections.some(section => section.gradeId === gradeId)
    || Object.values(draft.overrides).some(override => override.gradeId === gradeId);
}

function cleanOverride(override: SeatOverride, sectionGradeId: string): SeatOverride | null {
  const next: SeatOverride = {};
  if (override.gradeId && override.gradeId !== sectionGradeId) next.gradeId = override.gradeId;
  if (override.removed) next.removed = true;
  return next.gradeId || next.removed ? next : null;
}

/** 구역 모양이 바뀌어도 같은 열·같은 자리의 예외(등급·빠진 좌석)는 따라간다 */
function replaceSection(draft: SeatMapDraft, previous: SeatSection, next: SeatSection): SeatMapDraft {
  const overrides = { ...draft.overrides };
  const target = new Map(sectionCells(next).map(cell => [`${cell.row}:${cell.index}`, seatKey(cell.x, cell.y)]));
  const moved: [SeatKey, SeatOverride][] = [];
  for (const cell of sectionCells(previous)) {
    const key = seatKey(cell.x, cell.y);
    const override = overrides[key];
    if (!override) continue;
    delete overrides[key];
    const to = target.get(`${cell.row}:${cell.index}`);
    if (to) moved.push([to, override]);
  }
  for (const [key, override] of moved) {
    const clean = cleanOverride(override, next.gradeId);
    if (clean) overrides[key] = clean;
  }
  return { ...draft, sections: draft.sections.map(section => (section.id === previous.id ? next : section)), overrides };
}

function sectionOwners(draft: SeatMapDraft) {
  const owners = new Map<SeatKey, SeatSection>();
  for (const section of draft.sections) {
    for (const cell of sectionCells(section)) owners.set(seatKey(cell.x, cell.y), section);
  }
  return owners;
}

function editOverrides(draft: SeatMapDraft, keys: readonly SeatKey[],
  edit: (current: SeatOverride, section: SeatSection) => SeatOverride): SeatMapDraft {
  const owners = sectionOwners(draft);
  const overrides = { ...draft.overrides };
  let changed = false;
  for (const key of keys) {
    const section = owners.get(key);
    if (!section) continue;
    const before = overrides[key];
    const after = cleanOverride(edit(before ?? {}, section), section.gradeId);
    if (before?.gradeId === after?.gradeId && before?.removed === after?.removed) continue;
    changed = true;
    if (after) overrides[key] = after;
    else delete overrides[key];
  }
  return changed ? { ...draft, overrides } : draft;
}

const clamp = (value: number, min: number, max: number) => Math.min(max, Math.max(min, value));

/** 이동한 블록이 배치도 안에 남도록 맞춘 위치. 이미 밖에 있으면 더 밖으로만 못 나가게 한다 */
export function shiftWithinGrid(rect: Rect, dx: number, dy: number, columns: number, rows: number) {
  return {
    x: clamp(rect.x + dx, 1, Math.max(rect.x, columns - rect.width + 1, 1)),
    y: clamp(rect.y + dy, 1, Math.max(rect.y, rows - rect.height + 1, 1)),
  };
}

/** 이동한 블록이 그 층 도면 안에 남도록 맞춘 위치. 이미 밖에 있으면 더 밖으로만 못 나가게 한다 */
export function shiftWithinFloor(draft: SeatMapDraft, rect: Rect, dx: number, dy: number) {
  const top = floorOffset(draft, floorOf(draft, rect.y));
  return {
    x: clamp(rect.x + dx, 1, Math.max(rect.x, draft.columns - rect.width + 1, 1)),
    y: clamp(rect.y + dy, top + 1, Math.max(rect.y, top + floorRows(draft) - rect.height + 1, top + 1)),
  };
}

/** 세로 칸을 옮긴 배치도. move가 null을 돌려준 줄의 구역·시설·좌석별 수정은 버린다 */
function moveRows(draft: SeatMapDraft, move: (y: number) => number | null) {
  const sections = draft.sections.flatMap(section => { const y = move(section.y); return y === null ? [] : [{ ...section, y }]; });
  const facilities = draft.facilities.flatMap(facility => { const y = move(facility.y); return y === null ? [] : [{ ...facility, y }]; });
  const overrides: SeatMapDraft['overrides'] = {};
  for (const [key, override] of Object.entries(draft.overrides) as [SeatKey, SeatOverride][]) {
    const [x, y] = key.split(',').map(Number);
    const to = move(y);
    if (to !== null) overrides[seatKey(x, to)] = override;
  }
  return { sections, facilities, overrides };
}

export function seatMapReducer(draft: SeatMapDraft, action: SeatMapAction): SeatMapDraft {
  switch (action.type) {
    case 'replace':
      return action.draft;

    case 'resizeGrid': {
      // rows는 한 층 도면의 세로 칸 수다. 층이 여럿이면 위층들이 그만큼 밀린다
      const count = floorCount(draft);
      const before = floorRows(draft);
      const columns = clamp(Math.round(action.columns), 1, SEAT_MAP_MAX_COLUMNS);
      const rows = clamp(Math.round(action.rows), 1, Math.floor(SEAT_MAP_MAX_ROWS / count));
      if (!Number.isFinite(columns) || !Number.isFinite(rows)) return draft;
      if (columns === draft.columns && rows === before) return draft;
      if (!draft.floors) return { ...draft, columns, rows };
      return {
        ...draft, columns, rows: rows * count, floors: { ...draft.floors, rows },
        ...moveRows(draft, y => y + floorOf(draft, y) * (rows - before)),
      };
    }

    case 'addFloor': {
      const count = floorCount(draft);
      const rows = floorRows(draft);
      if (count >= FLOOR_MAX_COUNT || (count + 1) * rows > SEAT_MAP_MAX_ROWS) return draft;
      const names = draft.floors ? [...draft.floors.names] : ['1층'];
      const used = new Set([...names, ...draft.sections.map(section => tidy(section.floor))]);
      let number = names.length + 1;
      while (used.has(`${number}층`)) number += 1;
      names.push(`${number}층`);
      return {
        ...draft, rows: (count + 1) * rows, floors: { names, rows },
        // 층을 처음 나눌 때, 층 이름이 없던 구역은 1층이 된다
        sections: draft.floors ? draft.sections : draft.sections.map(section => (tidy(section.floor) ? section : { ...section, floor: names[0] })),
      };
    }

    case 'deleteFloor': {
      const count = floorCount(draft);
      const rows = floorRows(draft);
      if (!draft.floors || count <= 1 || action.floor < 0 || action.floor >= count) return draft;
      return {
        ...draft, rows: (count - 1) * rows,
        floors: { rows, names: draft.floors.names.filter((_, index) => index !== action.floor) },
        ...moveRows(draft, y => {
          const floor = floorOf(draft, y);
          return floor === action.floor ? null : floor > action.floor ? y - rows : y;
        }),
      };
    }

    case 'addGrade': {
      const usedNames = new Set(draft.grades.map(grade => grade.name));
      const usedColors = new Set(draft.grades.map(grade => grade.color));
      const name = GRADE_NAME_SUGGESTIONS.find(candidate => !usedNames.has(candidate)) ?? `등급${draft.grades.length + 1}`;
      const color = GRADE_COLORS.find(candidate => !usedColors.has(candidate)) ?? GRADE_COLORS[draft.grades.length % GRADE_COLORS.length];
      return { ...draft, grades: [...draft.grades, { id: action.id, name, price: 0, color }] };
    }

    case 'updateGrade': {
      const patch = { ...action.patch };
      if (patch.name !== undefined) patch.name = patch.name.replace(/\s+/g, '').slice(0, GRADE_NAME_MAX_LENGTH);
      return { ...draft, grades: draft.grades.map(grade => (grade.id === action.id ? { ...grade, ...patch } : grade)) };
    }

    case 'deleteGrade': {
      if (draft.grades.length <= 1 || !draft.grades.some(grade => grade.id === action.id)) return draft;
      const inUse = isGradeInUse(draft, action.id);
      const replacement = action.replaceWith;
      if (inUse && (!replacement || replacement === action.id || !draft.grades.some(grade => grade.id === replacement))) return draft;
      const reassigned: SeatMapDraft = {
        ...draft,
        grades: draft.grades.filter(grade => grade.id !== action.id),
        sections: draft.sections.map(section => (section.gradeId === action.id && replacement ? { ...section, gradeId: replacement } : section)),
      };
      const owners = sectionOwners(reassigned);
      const overrides: Record<SeatKey, SeatOverride> = {};
      for (const [key, override] of Object.entries(draft.overrides) as [SeatKey, SeatOverride][]) {
        const section = owners.get(key);
        const swapped = override.gradeId === action.id ? { ...override, gradeId: replacement } : override;
        const clean = section ? cleanOverride(swapped, section.gradeId) : null;
        if (clean) overrides[key] = clean;
      }
      return { ...reassigned, overrides };
    }

    case 'addSection': {
      const rowSeats = normalizeRowSeats(action.section.rowSeats);
      const shape = { ...action.section, rowSeats, seatStarts: normalizeSeatStarts(action.section.seatStarts, rowSeats.length) };
      const size = sectionSize(shape);
      const floor = clamp(action.floor ?? 0, 0, floorCount(draft) - 1);
      const spot = findFreeSpot(draft, size.width, size.height, floor);
      // 층을 나눈 배치도에서는 구역의 층 이름이 그 층을 따른다
      const named = draft.floors ? { ...shape, floor: floorLabel(draft, floor) } : shape;
      return { ...draft, sections: [...draft.sections, { ...named, id: action.id, ...spot }] };
    }

    case 'updateSection': {
      const previous = draft.sections.find(section => section.id === action.id);
      if (!previous) return draft;
      const next: SeatSection = { ...previous, ...action.patch, id: previous.id };
      if (action.patch.rowSeats) next.rowSeats = normalizeRowSeats(action.patch.rowSeats);
      next.seatStarts = normalizeSeatStarts(next.seatStarts, next.rowSeats.length);
      // 열 수가 바뀌면 열마다 재어 둔 어긋남은 더 맞지 않는다
      if (next.rowShifts && next.rowShifts.length !== next.rowSeats.length) delete next.rowShifts;
      if (action.patch.rowPitch !== undefined) {
        next.rowPitch = clamp(Math.round((action.patch.rowPitch || 1) * 100) / 100, SECTION_ROW_PITCH_MIN, SECTION_ROW_PITCH_MAX);
      }
      if (action.patch.seatPitch !== undefined) {
        next.seatPitch = clamp(Math.round((action.patch.seatPitch || 1) * 100) / 100, SECTION_ROW_PITCH_MIN, SECTION_ROW_PITCH_MAX);
      }
      next.floor = next.floor.slice(0, FLOOR_MAX_LENGTH);
      next.name = next.name.slice(0, SECTION_NAME_MAX_LENGTH);
      return replaceSection(draft, previous, next);
    }

    case 'duplicateSection': {
      const source = draft.sections.find(section => section.id === action.id);
      if (!source) return draft;
      const taken = new Set(draft.sections.filter(section => tidy(section.floor) === tidy(source.floor)).map(section => tidy(section.name)));
      let name = nextSectionName(tidy(source.name));
      for (let tries = 0; taken.has(name) && tries < 30; tries += 1) name = nextSectionName(name);
      const size = sectionSize(source);
      const beside = { x: source.x + size.width + 1, y: source.y, ...size };
      const floor = floorOf(draft, source.y);
      const spot = fitsGrid(beside, draft.columns, floorOffset(draft, floor) + floorRows(draft))
        && !occupiedRects(draft).some(other => intersects(beside, other))
        ? beside : findFreeSpot(draft, size.width, size.height, floor);
      const copy: SeatSection = { ...source, id: action.newId, name: name.slice(0, SECTION_NAME_MAX_LENGTH), x: spot.x, y: spot.y };
      const withCopy = { ...draft, sections: [...draft.sections, copy] };
      const overrides = { ...draft.overrides };
      const targets = new Map(sectionCells(copy).map(cell => [`${cell.row}:${cell.index}`, seatKey(cell.x, cell.y)]));
      for (const cell of sectionCells(source)) {
        const override = draft.overrides[seatKey(cell.x, cell.y)];
        const to = targets.get(`${cell.row}:${cell.index}`);
        if (override && to) overrides[to] = override;
      }
      return { ...withCopy, overrides };
    }

    case 'deleteSection': {
      const target = draft.sections.find(section => section.id === action.id);
      if (!target) return draft;
      const rest = { ...draft, sections: draft.sections.filter(section => section.id !== action.id) };
      const owners = sectionOwners(rest);
      const overrides = { ...draft.overrides };
      for (const cell of sectionCells(target)) {
        const key = seatKey(cell.x, cell.y);
        if (!owners.has(key)) delete overrides[key];
      }
      return { ...rest, overrides };
    }

    case 'moveSection': {
      const previous = draft.sections.find(section => section.id === action.id);
      if (!previous) return draft;
      const spot = shiftWithinFloor(draft, sectionRect(previous), action.dx, action.dy);
      if (spot.x === previous.x && spot.y === previous.y) return draft;
      return replaceSection(draft, previous, { ...previous, ...spot });
    }

    case 'paintSeats':
      if (!draft.grades.some(grade => grade.id === action.gradeId)) return draft;
      return editOverrides(draft, action.keys, current => ({ ...current, gradeId: action.gradeId }));

    case 'setSeatsRemoved':
      return editOverrides(draft, action.keys, current => (action.removed
        ? { ...current, removed: true } : { gradeId: current.gradeId }));

    case 'addFacility':
      if (draft.facilities.some(facility => facility.id === action.facility.id)) return draft;
      return { ...draft, facilities: [...draft.facilities, action.facility] };

    case 'updateFacility': {
      const patch = { ...action.patch };
      if (patch.name !== undefined) patch.name = patch.name.slice(0, FACILITY_NAME_MAX_LENGTH);
      for (const key of ['width', 'height', 'x', 'y'] as const) {
        if (patch[key] !== undefined) patch[key] = Math.max(1, Math.round(patch[key]));
      }
      // 크기를 손으로 바꾸면 사진에서 잰 길이·두께는 버리고 차지한 칸대로 그린다
      const resized = patch.width !== undefined || patch.height !== undefined;
      if (patch.rotation !== undefined) patch.rotation = clamp(Math.round(patch.rotation) || 0, -SECTION_ROTATION_MAX, SECTION_ROTATION_MAX);
      if (patch.curve !== undefined) patch.curve = clamp(Math.round(patch.curve) || 0, -SECTION_CURVE_MAX, SECTION_CURVE_MAX);
      return {
        ...draft,
        facilities: draft.facilities.map(facility => {
          if (facility.id !== action.id) return facility;
          const next = { ...facility, ...patch };
          if (resized && (next.width !== facility.width || next.height !== facility.height)) { delete next.span; delete next.thick; }
          if (!next.round || next.type !== 'STAGE') delete next.round;
          return next;
        }),
      };
    }

    case 'moveFacility': {
      const previous = draft.facilities.find(facility => facility.id === action.id);
      if (!previous) return draft;
      const spot = shiftWithinFloor(draft, previous, action.dx, action.dy);
      if (spot.x === previous.x && spot.y === previous.y) return draft;
      return { ...draft, facilities: draft.facilities.map(facility => (facility.id === action.id ? { ...facility, ...spot } : facility)) };
    }

    case 'deleteFacility':
      return draft.facilities.some(facility => facility.id === action.id)
        ? { ...draft, facilities: draft.facilities.filter(facility => facility.id !== action.id) } : draft;
  }
}

// ---------- 되돌리기 ----------

export interface SeatMapHistory {
  past: SeatMapDraft[];
  present: SeatMapDraft;
  future: SeatMapDraft[];
  /** 같은 group으로 이어진 편집(드래그 칠하기, 연속 이동)은 한 번에 되돌린다 */
  group?: string;
}

export type HistoryCommand =
  | { type: 'do'; action: SeatMapAction; group?: string }
  | { type: 'undo' }
  | { type: 'redo' }
  | { type: 'endGroup' };

const HISTORY_LIMIT = 100;

export const startHistory = (draft: SeatMapDraft): SeatMapHistory => ({ past: [], present: draft, future: [] });

export function historyReducer(history: SeatMapHistory, command: HistoryCommand): SeatMapHistory {
  switch (command.type) {
    case 'do': {
      const next = seatMapReducer(history.present, command.action);
      if (next === history.present) return history;
      if (command.group && command.group === history.group) return { ...history, present: next, future: [] };
      return { past: [...history.past, history.present].slice(-HISTORY_LIMIT), present: next, future: [], group: command.group };
    }
    case 'undo': {
      const previous = history.past.at(-1);
      if (!previous) return history;
      return { past: history.past.slice(0, -1), present: previous, future: [history.present, ...history.future] };
    }
    case 'redo': {
      const [next, ...future] = history.future;
      if (!next) return history;
      return { past: [...history.past, history.present], present: next, future };
    }
    case 'endGroup':
      return history.group ? { ...history, group: undefined } : history;
  }
}

// ---------- 이미지 분석 결과 ----------

export interface AnalysisBox { left: number; top: number; right: number; bottom: number }
export interface AnalysisSection {
  kind: 'SEATS' | 'STANDING';
  floor: string; name: string; gradeName: string;
  rowSeats: number[];
  seatStarts: number[];
  firstRowLabel: string;
  frontEdge: FrontEdge;
  numbering: Numbering;
  box: AnalysisBox;
  capacity: number;
  /** 기울기·굴곡(도). 없으면 반듯하다 */
  rotation?: number;
  curve?: number;
  /** 사진에서 좌석 자리를 재어 얻은 값 (서버가 주지 않는다). 열 간격(좌석 한 칸 = 1)과, 좌석이 없는 자리 [열, 왼쪽부터 몇 번째] (둘 다 0부터) */
  rowPitch?: number;
  seatPitch?: number;
  holes?: [number, number][];
  /** 사진에서 잰 열마다의 어긋남(좌석 수 단위)과, 뒤쪽 열도 좌석 간격이 같은 부채꼴인지 */
  rowShifts?: number[];
  evenSeats?: boolean;
}
/** 기울기·굴곡(도). 0인 값은 담지 않는다. round는 원형 무대 (사진에서 잰 무대에만 붙는다. 서버가 주지 않는다) */
export interface AnalysisShape { rotation?: number; curve?: number; round?: true }
export interface SeatMapAnalysis {
  seatMap: boolean;
  note: string;
  stage: (AnalysisBox & AnalysisShape) | null;
  grades: string[];
  sections: AnalysisSection[];
  facilities: ({ type: Exclude<FacilityType, 'STANDING'>; name: string; box: AnalysisBox; line?: MeasuredLine } & AnalysisShape)[];
}
/** 사진에서 잰 곧은 띠(벽·문): 가운데(x, y)·길이·두께는 사진 픽셀, angle은 긴 방향의 기울기(시계 방향 도). 서버가 주지 않는다 */
export interface MeasuredLine { x: number; y: number; length: number; thick: number; angle: number }

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);
const text = (value: unknown, max: number) => (typeof value === 'string' ? tidy(value).slice(0, max) : '');
const numberIn = (value: unknown, min: number, max: number) =>
  typeof value === 'number' && Number.isFinite(value) ? Math.min(max, Math.max(min, value)) : null;
const gradeNameOf = (value: unknown) => text(value, 40).replace(/\s+/g, '').slice(0, GRADE_NAME_MAX_LENGTH);

/** 서버와 같은 규칙: 맞으면 그대로, 아니면 종류만 보고 "A"나 "1" */
function rowLabelStartOf(value: unknown) {
  const start = typeof value === 'string' ? value.trim().toUpperCase().replace(/열$/, '').trim() : '';
  if (isRowLabelStart(start)) return start;
  return /^[A-Z]/.test(start) ? 'A' : '1';
}

/** 기울기·굴곡을 읽는다. 0이거나 없는 값은 빼고 돌려준다 */
function shapeOf(value: Record<string, unknown>): AnalysisShape {
  const rotation = Math.round(numberIn(value.rotation, -SECTION_ROTATION_MAX, SECTION_ROTATION_MAX) ?? 0);
  const curve = Math.round(numberIn(value.curve, -SECTION_CURVE_MAX, SECTION_CURVE_MAX) ?? 0);
  return { ...(rotation ? { rotation } : {}), ...(curve ? { curve } : {}) };
}

function parseBox(value: unknown): AnalysisBox | null {
  if (!isRecord(value)) return null;
  const left = numberIn(value.left, 0, 1);
  const top = numberIn(value.top, 0, 1);
  const right = numberIn(value.right, 0, 1);
  const bottom = numberIn(value.bottom, 0, 1);
  if (left === null || top === null || right === null || bottom === null) return null;
  if (right - left < 0.001 || bottom - top < 0.001) return null;
  return { left, top, right, bottom };
}

/** 서버 응답도 믿지 않고 모양과 범위를 다시 맞춘다 */
export function parseAnalysis(raw: unknown): SeatMapAnalysis {
  if (!isRecord(raw)) throw new Error('분석 결과를 읽지 못했어요. 다시 시도해 주세요.');
  const facilityTypes = new Set<string>(FACILITY_TYPES.filter(type => type !== 'STANDING'));
  const stageBox = isRecord(raw.stage) && raw.stage.found === true ? parseBox(raw.stage) : null;
  const stageRecord = stageBox && isRecord(raw.stage) ? { ...stageBox, ...shapeOf(raw.stage) } : null;
  const sections: AnalysisSection[] = [];
  for (const item of Array.isArray(raw.sections) ? raw.sections.slice(0, 60) : []) {
    if (!isRecord(item)) continue;
    const box = parseBox(item);
    if (!box) continue;
    const kind = item.kind === 'STANDING' ? 'STANDING' : 'SEATS';
    const rowSeats = Array.isArray(item.rowSeats)
      ? item.rowSeats.slice(0, 60).map(n => numberIn(n, 1, 80)).filter((n): n is number => n !== null).map(Math.round) : [];
    if (kind === 'SEATS' && !rowSeats.length) continue;
    const rows = kind === 'SEATS' ? rowSeats : [];
    const seatStarts = Array.isArray(item.seatStarts)
      ? item.seatStarts.map(n => Math.round(numberIn(n, 1, SEAT_START_MAX) ?? 1)) : [];
    sections.push({
      kind,
      floor: text(item.floor, FLOOR_MAX_LENGTH),
      name: text(item.name, SECTION_NAME_MAX_LENGTH),
      gradeName: gradeNameOf(item.gradeName) || '일반석',
      rowSeats: rows,
      seatStarts: normalizeSeatStarts(seatStarts, rows.length),
      firstRowLabel: rowLabelStartOf(item.firstRowLabel),
      frontEdge: item.frontEdge === 'BOTTOM' || item.frontEdge === 'LEFT' || item.frontEdge === 'RIGHT' ? item.frontEdge : 'TOP',
      numbering: item.numbering === 'RTL' ? 'RTL' : 'LTR',
      box,
      capacity: Math.round(numberIn(item.capacity, 0, 100_000) ?? 0),
      ...(kind === 'SEATS' ? shapeOf(item) : {}),
    });
  }
  const facilities: SeatMapAnalysis['facilities'] = [];
  for (const item of Array.isArray(raw.facilities) ? raw.facilities.slice(0, SEAT_MAP_MAX_FACILITIES) : []) {
    if (!isRecord(item) || typeof item.type !== 'string' || !facilityTypes.has(item.type)) continue;
    const box = parseBox(item);
    if (box) facilities.push({ type: item.type as Exclude<FacilityType, 'STANDING'>, name: text(item.name, 40), box, ...shapeOf(item) });
  }
  return {
    seatMap: raw.seatMap === true,
    note: text(raw.note, 500),
    stage: stageRecord,
    grades: (Array.isArray(raw.grades) ? raw.grades : [])
      .map(grade => (isRecord(grade) ? gradeNameOf(grade.name) : '')).filter(Boolean),
    sections,
    facilities,
  };
}

export interface ImageSize { width: number; height: number }
const GRID_MARGIN = 1;
/** 구역 사이에 통로 한 칸쯤 남도록 조금 크게 잡는다 */
const BREATHING_ROOM = 1.15;
/** 사진의 빈 여백이 그대로 옮겨진 빈 줄. 이보다 길게 이어지면 이만큼만 남긴다 */
const MAX_EMPTY_RUN = 3;
const GRID_SNAP = 1e-6;

/**
 * 아무것도 없는 줄이 maxRun보다 길게 이어진 곳을 줄인다 (무대와 객석 사이, 따로 그린 층 평면 사이의 사진 여백).
 * 바깥 여백은 언제나 한 칸만 남긴다.
 * at[옛 칸] = 새 칸. 구역·시설이 놓인 칸은 순서와 간격이 그대로다.
 */
function closeGaps(rects: readonly Rect[], axis: 'x' | 'y', length: number, maxRun: number) {
  const used = new Array<boolean>(length + 1).fill(false);
  for (const rect of rects) {
    const size = axis === 'x' ? rect.width : rect.height;
    for (let cell = rect[axis]; cell < rect[axis] + size && cell <= length; cell += 1) used[cell] = true;
  }
  const at: number[] = [];
  let next = 0;
  let run = 0;
  let last = 0;
  for (let cell = 1; cell <= length; cell += 1) {
    run = used[cell] ? 0 : run + 1;
    if (used[cell] || run <= (last ? maxRun : GRID_MARGIN)) next += 1;
    if (used[cell]) last = next;
    at[cell] = next;
  }
  return { at, length: last ? last + GRID_MARGIN : length };
}

/**
 * 분석 결과를 초안으로 바꾼다.
 * 칸 크기는 가장 빽빽한 구역의 좌석이 상자 안에 들어가도록 정하고(가로·세로 같은 비율),
 * 배치도가 최대 크기를 넘으면 그만큼 줄인다. 블록은 상자 가운데에 두고 겹치면 가까운 빈자리로 민다.
 * 무대를 먼저, 그다음 큰 구역부터 놓는다. 스탠딩은 좌석을 팔 수 없으니 수용 인원을 적은 시설로 둔다.
 * 다 놓은 뒤 길게 빈 줄(사진 여백)은 줄인다.
 * exact: 상자가 이미 좌석 한 칸 크기에 맞춰 그려졌을 때(AI 대화). 넉넉하게 키우지 않고, 일부러 띄운 안쪽 간격을 줄이지 않고,
 * 시설 상자는 걸친 칸까지 덮는 대신 가장 가까운 칸에 맞춘다 (2칸짜리 통로가 3칸이 되어 옆 구역과 겹치지 않게).
 */
export function fromAnalysis(analysis: SeatMapAnalysis, image: ImageSize = { width: 1000, height: 1000 }, exact = false): SeatMapDraft {
  // 사진에서 좌석 자리를 잰 구역이 있으면 사진의 거리를 그대로 옮긴다 (좌석 간격 = 1칸). 넉넉하게 키우거나 빈 줄을 줄이지 않는다
  const measured = analysis.sections.some(section => section.holes !== undefined);
  const spacing = exact || measured ? 1 : BREATHING_ROOM;
  const maxEmptyRun = exact || measured ? Infinity : MAX_EMPTY_RUN;
  const imageWidth = image.width > 0 ? image.width : 1000;
  const imageHeight = image.height > 0 ? image.height : 1000;

  const gradeNames: string[] = [];
  const usedGrades = new Set(analysis.sections.filter(s => s.kind === 'SEATS').map(s => s.gradeName));
  // 대화로 만든 배치도는 좌석 구역이 쓰는 등급만 남긴다 (스탠딩 구역에 붙은 등급 등은 뺀다). 사진은 범례에 있던 등급을 그대로 둔다
  const legend = exact ? analysis.grades.filter(name => usedGrades.has(name)) : analysis.grades;
  for (const name of [...legend, ...analysis.sections.filter(s => s.kind === 'SEATS').map(s => s.gradeName)]) {
    if (name && !gradeNames.includes(name)) gradeNames.push(name);
  }
  if (!gradeNames.length) gradeNames.push('일반석');
  const grades: SeatGrade[] = gradeNames.map((name, index) => ({
    id: `g${index + 1}`, name, price: 0, color: GRADE_COLORS[index % GRADE_COLORS.length],
  }));
  const gradeIdByName = new Map(grades.map(grade => [grade.name, grade.id]));

  const seatSections = analysis.sections.filter(section => section.kind === 'SEATS');
  const shapes = seatSections.map(section => sectionSize({ rowSeats: section.rowSeats, frontEdge: section.frontEdge }));
  let scale = 0;
  seatSections.forEach((section, index) => {
    // 사진에서 좌석 자리를 잰 배치도는 잰 구역만으로 축척을 잡는다 (못 잰 구역의 어림 상자가 전체를 키우면 잰 좌석 간격이 어긋난다)
    if (measured && section.holes === undefined) return;
    const boxWidth = (section.box.right - section.box.left) * imageWidth;
    const boxHeight = (section.box.bottom - section.box.top) * imageHeight;
    scale = Math.max(scale, shapes[index].width / boxWidth, shapes[index].height / boxHeight);
  });
  scale = scale > 0 ? scale * spacing : 38 / imageWidth;
  scale = Math.min(scale,
    (SEAT_MAP_MAX_COLUMNS - 2 * GRID_MARGIN) / imageWidth,
    (SEAT_MAP_MAX_ROWS - 2 * GRID_MARGIN) / imageHeight);
  const widest = Math.max(0, ...shapes.map(shape => shape.width));
  const tallest = Math.max(0, ...shapes.map(shape => shape.height));
  const columns = clamp(Math.max(Math.ceil(imageWidth * scale) + 2 * GRID_MARGIN, widest + 2, 10), 1, SEAT_MAP_MAX_COLUMNS);
  const rows = clamp(Math.max(Math.ceil(imageHeight * scale) + 2 * GRID_MARGIN, tallest + 2, 8), 1, SEAT_MAP_MAX_ROWS);

  const toGrid = (box: AnalysisBox) => ({
    left: GRID_MARGIN + box.left * imageWidth * scale,
    top: GRID_MARGIN + box.top * imageHeight * scale,
    right: GRID_MARGIN + box.right * imageWidth * scale,
    bottom: GRID_MARGIN + box.bottom * imageHeight * scale,
  });
  const boxRect = (box: AnalysisBox): Rect => {
    const cells = toGrid(box);
    if (exact) {
      const left = Math.round(cells.left);
      const top = Math.round(cells.top);
      return { x: left + 1, y: top + 1, width: Math.max(1, Math.round(cells.right) - left), height: Math.max(1, Math.round(cells.bottom) - top) };
    }
    // 칸 경계에 딱 맞는 상자가 소수 오차로 한 칸 넘치지 않게 한다
    const x = Math.floor(cells.left + GRID_SNAP) + 1;
    const y = Math.floor(cells.top + GRID_SNAP) + 1;
    return { x, y, width: Math.max(1, Math.ceil(cells.right - GRID_SNAP) - x + 1), height: Math.max(1, Math.ceil(cells.bottom - GRID_SNAP) - y + 1) };
  };
  const centeredRect = (box: AnalysisBox, width: number, height: number): Rect => {
    const cells = toGrid(box);
    return {
      x: Math.round((cells.left + cells.right) / 2 - width / 2) + 1,
      y: Math.round((cells.top + cells.bottom) / 2 - height / 2) + 1,
      width, height,
    };
  };
  const fitToGrid = (rect: Rect): Rect => ({
    ...rect, width: Math.min(rect.width, columns), height: Math.min(rect.height, rows),
  });

  const taken: Rect[] = [];
  const place = (rect: Rect) => {
    const placed = nudge(fitToGrid(rect), taken, columns, rows);
    taken.push(placed);
    return placed;
  };

  const facilities: SeatFacility[] = [];
  const shapeIn = ({ rotation, curve, round }: AnalysisShape): AnalysisShape =>
    ({ ...(rotation ? { rotation } : {}), ...(curve && !round ? { curve } : {}), ...(round ? { round } : {}) });
  const addFacility = (type: FacilityType, name: string, rect: Rect, floor = '', shape: AnalysisShape = {}) => {
    const placed = place(rect);
    facilities.push({
      id: `f${facilities.length + 1}`, type, name: name.slice(0, FACILITY_NAME_MAX_LENGTH), ...placed, ...(floor ? { floor } : {}),
      ...shapeIn(type === 'STAGE' ? shape : { ...shape, round: undefined }),
    });
  };

  // 메인 무대를 시설 목록에 한 번 더 적어 보낸 것(AI가 가끔 그런다)은 같은 무대로 본다
  const main = analysis.stage;
  const sameAsMain = (box: AnalysisBox) => main !== null
    && box.left < main.right && main.left < box.right && box.top < main.bottom && main.top < box.bottom;
  if (main) addFacility('STAGE', '무대', boxRect(main), '', main);
  for (const facility of analysis.facilities.filter(item => item.type === 'STAGE' && !sameAsMain(item.box))) {
    addFacility('STAGE', '무대', boxRect(facility.box), '', facility);
  }

  const usedNames = new Set<string>();
  const sections: SeatSection[] = [];
  const holesBySection = new Map<string, [number, number][]>();
  const order = seatSections.map((section, index) => ({ section, size: shapes[index] }))
    .sort((a, b) => b.size.width * b.size.height - a.size.width * a.size.height);
  for (const { section, size } of order) {
    let name = section.name;
    const identity = () => `${section.floor}|${name}`.toUpperCase();
    for (let n = 2; usedNames.has(identity()); n += 1) name = `${section.name || '구역'} ${n}`.slice(0, SECTION_NAME_MAX_LENGTH);
    usedNames.add(identity());
    const spot = place(centeredRect(section.box, size.width, size.height));
    // 사진에서 잰 구역은 칸에 맞추며 생긴 어긋남(반 칸 안팎)을 미세 이동으로 되돌린다
    const cells = toGrid(section.box);
    const shift = (exactCenter: number, placedCenter: number) => clamp(Math.round((exactCenter - placedCenter) * 100) / 100, -SECTION_SHIFT_MAX, SECTION_SHIFT_MAX);
    const shiftX = section.holes ? shift((cells.left + cells.right) / 2, spot.x - 1 + size.width / 2) : 0;
    const shiftY = section.holes ? shift((cells.top + cells.bottom) / 2, spot.y - 1 + size.height / 2) : 0;
    const rowShifts = section.holes && section.rowShifts?.length === section.rowSeats.length && section.rowShifts.some(Boolean)
      ? section.rowShifts.map(value => Math.round(value * 100) / 100) : null;
    sections.push({
      id: `s${sections.length + 1}`, floor: section.floor, name, x: spot.x, y: spot.y,
      rowSeats: section.rowSeats, seatStarts: section.seatStarts, firstRowLabel: section.firstRowLabel,
      frontEdge: section.frontEdge, numbering: section.numbering, align: section.holes ? 'LEFT' : 'CENTER',
      gradeId: gradeIdByName.get(section.gradeName) ?? grades[0].id,
      ...shapeIn(section),
      ...(section.rowPitch && section.rowPitch !== 1 ? { rowPitch: clamp(Math.round(section.rowPitch * 100) / 100, SECTION_ROW_PITCH_MIN, SECTION_ROW_PITCH_MAX) } : {}),
      ...(section.seatPitch && section.seatPitch !== 1 ? { seatPitch: clamp(Math.round(section.seatPitch * 100) / 100, SECTION_ROW_PITCH_MIN, SECTION_ROW_PITCH_MAX) } : {}),
      ...(section.holes ? { packNumbers: true as const } : {}),
      ...(shiftX ? { shiftX } : {}), ...(shiftY ? { shiftY } : {}), ...(rowShifts ? { rowShifts } : {}),
      ...(section.holes && section.evenSeats && section.curve ? { evenSeats: true as const } : {}),
    });
    holesBySection.set(sections[sections.length - 1].id, section.holes ?? []);
  }

  for (const section of analysis.sections.filter(item => item.kind === 'STANDING')) {
    const label = [section.floor, section.name, section.name.includes('스탠딩') ? '' : '스탠딩'].filter(Boolean).join(' ');
    addFacility('STANDING', section.capacity > 0 ? `${label} ${section.capacity.toLocaleString('ko-KR')}명` : label, boxRect(section.box), section.floor);
  }
  for (const facility of analysis.facilities.filter(item => item.type !== 'STAGE')) {
    if (!facility.line) {
      addFacility(facility.type, facility.name || FACILITY_LABELS[facility.type], boxRect(facility.box), '', facility);
      // 좌석 자리를 사진대로 옮긴 배치도에서는 벽이 한 칸 두께로 그려지면 좌석을 덮는다. 선에 맞추지 못한 벽(휜 벽 등)도 가늘게 그린다
      if (measured && facility.type === 'WALL') facilities[facilities.length - 1].thick = WALL_THICK_UNMEASURED;
      continue;
    }
    // 사진에서 잰 띠: 칸은 가장 가까운 자리를 차지하고, 화면에는 잰 자리·길이·두께·기울기 그대로 그린다
    const { line } = facility;
    let angle = ((line.angle % 180) + 180) % 180;
    if (angle > 90) angle -= 180;
    const span = Math.max(FACILITY_THICK_MIN, Math.round(line.length * scale * 100) / 100);
    const cells = Math.max(1, Math.round(span));
    // 한 칸짜리는 가로·세로를 가릴 수 없으니 가로로 두고 기울기로 방향을 준다
    const wide = Math.abs(angle) <= 45 || cells === 1;
    const rotation = Math.round((wide ? angle : angle > 0 ? angle - 90 : angle + 90) * 100) / 100;
    const centerX = GRID_MARGIN + line.x * scale;
    const centerY = GRID_MARGIN + line.y * scale;
    const width = wide ? cells : 1;
    const height = wide ? 1 : cells;
    const placed = place({ x: Math.round(centerX - width / 2) + 1, y: Math.round(centerY - height / 2) + 1, width, height });
    const shift = (exact: number, grid: number) => clamp(Math.round((exact - grid) * 100) / 100, -SECTION_SHIFT_MAX, SECTION_SHIFT_MAX);
    const shiftX = shift(centerX, placed.x - 1 + placed.width / 2);
    const shiftY = shift(centerY, placed.y - 1 + placed.height / 2);
    facilities.push({
      id: `f${facilities.length + 1}`, type: facility.type, name: (facility.name || FACILITY_LABELS[facility.type]).slice(0, FACILITY_NAME_MAX_LENGTH), ...placed,
      ...(rotation ? { rotation } : {}), ...(shiftX ? { shiftX } : {}), ...(shiftY ? { shiftY } : {}),
      span, thick: clamp(Math.round(line.thick * scale * 100) / 100, FACILITY_THICK_MIN, 1),
    });
  }

  const across = closeGaps(taken, 'x', columns, maxEmptyRun);
  const down = closeGaps(taken, 'y', rows, maxEmptyRun);
  for (const item of [...sections, ...facilities]) {
    item.x = across.at[item.x] ?? item.x;
    item.y = down.at[item.y] ?? item.y;
  }
  // 사진에서 좌석이 없던 자리(통로·빈자리)는 뺀 좌석으로 둔다
  const overrides: SeatMapDraft['overrides'] = {};
  for (const section of sections) {
    const holes = new Set((holesBySection.get(section.id) ?? []).map(([row, index]) => `${row},${index}`));
    if (!holes.size) continue;
    for (const cell of sectionCells(section)) {
      if (holes.has(`${cell.row},${cell.index}`)) overrides[seatKey(cell.x, cell.y)] = { removed: true };
    }
  }
  return {
    columns: clamp(Math.max(across.length, 10), 1, SEAT_MAP_MAX_COLUMNS),
    rows: clamp(Math.max(down.length, 8), 1, SEAT_MAP_MAX_ROWS),
    grades, sections, overrides, facilities,
  };
}

// ---------- AI 대화 ----------

export interface ChatGradePrice { gradeName: string; price: number }
export interface ChatRowRise { floor: string; name: string; rowRise: number }
export interface ChatTilt { floor: string; name: string; rotation: number; curve: number }
const sectionIdentity = (section: Pick<SeatSection, 'floor' | 'name'>) => `${tidy(section.floor)}|${tidy(section.name)}`.toUpperCase();
const sameList = (a: readonly number[], b: readonly number[]) => a.length === b.length && a.every((value, index) => value === b[index]);

/**
 * 배치도가 통째로 다시 만들어져도, 모양이 그대로인 구역(이름·열별 좌석 수·방향·맞춤이 같음)의 좌석별 수정
 * (칠한 등급, 뺀 좌석)은 구역이 옮겨진 만큼 따라 옮긴다. 모양이 바뀐 구역의 수정은 버린다.
 */
function carryOverrides(before: SeatMapDraft, after: SeatMapDraft): SeatMapDraft['overrides'] {
  const oldSections = new Map(before.sections.map(section => [sectionIdentity(section), section]));
  const oldGradeNames = new Map(before.grades.map(grade => [grade.id, grade.name]));
  const newGradeIds = new Map(after.grades.map(grade => [grade.name, grade.id]));
  const overrides: SeatMapDraft['overrides'] = {};
  for (const section of after.sections) {
    const old = oldSections.get(sectionIdentity(section));
    if (!old || old.frontEdge !== section.frontEdge || old.align !== section.align || !sameList(old.rowSeats, section.rowSeats)) continue;
    for (const cell of sectionCells(old)) {
      const override = before.overrides[seatKey(cell.x, cell.y)];
      if (!override) continue;
      const gradeId = override.gradeId ? newGradeIds.get(oldGradeNames.get(override.gradeId) ?? '') : undefined;
      const kept: SeatOverride = { ...(gradeId && gradeId !== section.gradeId ? { gradeId } : {}), ...(override.removed ? { removed: true as const } : {}) };
      if (kept.gradeId || kept.removed) overrides[seatKey(cell.x - old.x + section.x, cell.y - old.y + section.y)] = kept;
    }
  }
  return overrides;
}

/**
 * 지금 초안을 분석 결과와 같은 모양으로 바꾼다 (AI 대화에 "지금 배치도"로 보낸다).
 * 위치는 정사각형 캔버스에 대한 비율이고 바깥 여백 한 칸을 빼고 잰다. fromAnalysis(…, 1)로 되돌리면 같은 칸에 놓인다
 * (맨 첫 줄·첫 칸까지 쓴 배치도는 여백이 생기면서 전체가 한 칸 밀린다).
 * 좌석별로 칠한 등급과 뺀 좌석, 열 단차는 담지 않는다.
 */
export function toAnalysis(draft: SeatMapDraft): { analysis: SeatMapAnalysis; seatUnit: number } {
  const side = Math.max(draft.columns, draft.rows);
  const rects = [...draft.sections.map(sectionRect), ...draft.facilities];
  const marginX = Math.min(GRID_MARGIN, ...rects.map(rect => rect.x - 1));
  const marginY = Math.min(GRID_MARGIN, ...rects.map(rect => rect.y - 1));
  const ratio = (cells: number) => clamp(cells / side, 0, 1);
  const boxOf = (rect: Rect): AnalysisBox => ({
    left: ratio(rect.x - 1 - marginX), top: ratio(rect.y - 1 - marginY),
    right: ratio(rect.x - 1 - marginX + rect.width), bottom: ratio(rect.y - 1 - marginY + rect.height),
  });
  const gradeNames = new Map(draft.grades.map(grade => [grade.id, grade.name]));
  const stage = draft.facilities.find(facility => facility.type === 'STAGE');
  const sections: AnalysisSection[] = draft.sections.map(section => ({
    kind: 'SEATS', floor: section.floor, name: section.name, gradeName: gradeNames.get(section.gradeId) || '일반석',
    rowSeats: section.rowSeats, seatStarts: section.seatStarts, firstRowLabel: section.firstRowLabel,
    frontEdge: section.frontEdge, numbering: section.numbering, box: boxOf(sectionRect(section)), capacity: 0,
    ...shapeOf({ rotation: section.rotation, curve: section.curve }),
  }));
  const facilities: SeatMapAnalysis['facilities'] = [];
  for (const facility of draft.facilities) {
    if (facility === stage) continue;
    if (facility.type !== 'STANDING') {
      facilities.push({ type: facility.type, name: facility.name, box: boxOf(facility), ...shapeOf({ rotation: facility.rotation, curve: facility.curve }) });
      continue;
    }
    // fromAnalysis가 붙인 "… 스탠딩 500명"을 다시 이름과 정원으로 나눈다
    const [, labeled = '', capacity = ''] = /^(.*?)(?:\s*스탠딩)?(?:\s+([\d,]+)명)?$/.exec(facility.name) ?? [];
    const floor = facility.floor ?? '';
    // 이름 앞에 붙여 둔 층 이름은 떼어 층 칸으로 보낸다 (다시 받을 때 두 번 붙지 않게)
    const bare = floor && `${labeled} `.startsWith(`${floor} `) ? labeled.slice(floor.length + 1) : labeled;
    const name = bare || '스탠딩';
    sections.push({
      kind: 'STANDING', floor, name: name.slice(0, SECTION_NAME_MAX_LENGTH), gradeName: '일반석', rowSeats: [], seatStarts: [],
      firstRowLabel: '1', frontEdge: 'TOP', numbering: 'LTR', box: boxOf(facility), capacity: Number(capacity.replace(/,/g, '')) || 0,
    });
  }
  return {
    analysis: {
      seatMap: true, note: '', stage: stage ? { ...boxOf(stage), ...shapeOf({ rotation: stage.rotation, curve: stage.curve }), ...(stage.round ? { round: true as const } : {}) } : null,
      grades: draft.grades.map(grade => grade.name).filter(Boolean), sections, facilities,
    },
    seatUnit: 1 / side,
  };
}

/**
 * AI 대화의 답을 지금 초안에 반영한 새 초안. 바뀐 것이 없으면 받은 초안을 그대로 돌려준다.
 * 배치도가 통째로 바뀌어도 이름이 같은 등급의 가격·색, 이름이 같은 구역의 열 정렬·열 단차는 이어 가고,
 * 모양이 그대로인 구역의 좌석별 수정도 남긴다 (carryOverrides).
 */
export function applyChatResult(draft: SeatMapDraft, analysis: SeatMapAnalysis | null, prices: readonly ChatGradePrice[],
  rises: readonly ChatRowRise[] = [], tilts: readonly ChatTilt[] = []): SeatMapDraft {
  let next = draft;
  if (analysis?.seatMap && analysis.sections.length) {
    const made = fromAnalysis(analysis, undefined, true);
    const oldGrades = new Map(draft.grades.map(grade => [grade.name, grade]));
    const oldSections = new Map(draft.sections.map(section => [sectionIdentity(section), section]));
    const takenColors = new Set(made.grades.map(grade => oldGrades.get(grade.name)?.color).filter(Boolean));
    const freeColors = GRADE_COLORS.filter(color => !takenColors.has(color));
    next = {
      ...made,
      grades: made.grades.map(grade => {
        const old = oldGrades.get(grade.name);
        return old ? { ...grade, price: old.price, color: old.color } : { ...grade, color: freeColors.shift() ?? grade.color };
      }),
      sections: made.sections.map(section => {
        const old = oldSections.get(sectionIdentity(section));
        return old ? { ...section, align: old.align, rowRise: old.rowRise, rotation: old.rotation, curve: old.curve, rowPitch: old.rowPitch, seatPitch: old.seatPitch, shiftX: old.shiftX, shiftY: old.shiftY, evenSeats: old.evenSeats,
          ...(old.rowShifts?.length === section.rowSeats.length ? { rowShifts: old.rowShifts } : {}) } : section;
      }),
    };
    // 서버는 원형 무대를 모른다. 대화로 배치를 다시 만들어도 원형이던 무대는 원형으로 둔다
    if (draft.facilities.some(facility => facility.type === 'STAGE' && facility.round)) {
      const stageAt = next.facilities.findIndex(facility => facility.type === 'STAGE');
      if (stageAt >= 0) next = { ...next, facilities: next.facilities.map((facility, index) => (index === stageAt ? { ...facility, round: true as const } : facility)) };
    }
    next = layerize({ ...next, overrides: carryOverrides(draft, next) }, draft);
  }
  const priced = new Map(prices.map(item => [item.gradeName, clamp(Math.round(item.price), 0, SEAT_PRICE_MAX)]));
  if (next.grades.some(grade => priced.has(grade.name) && priced.get(grade.name) !== grade.price)) {
    next = { ...next, grades: next.grades.map(grade => (priced.has(grade.name) ? { ...grade, price: priced.get(grade.name)! } : grade)) };
  }
  const risen = new Map(rises.map(item => [sectionIdentity(item), clamp(Math.round(item.rowRise * 100) / 100, 0, SECTION_ROW_RISE_MAX)]));
  if (next.sections.some(section => risen.has(sectionIdentity(section)) && risen.get(sectionIdentity(section)) !== (section.rowRise ?? 0))) {
    next = {
      ...next,
      sections: next.sections.map(section => (risen.has(sectionIdentity(section)) ? { ...section, rowRise: risen.get(sectionIdentity(section)) } : section)),
    };
  }
  const turned = new Map(tilts.map(item => [sectionIdentity(item), {
    rotation: clamp(Math.round(item.rotation), -SECTION_ROTATION_MAX, SECTION_ROTATION_MAX),
    curve: clamp(Math.round(item.curve), -SECTION_CURVE_MAX, SECTION_CURVE_MAX),
  }]));
  if (next.sections.some(section => {
    const to = turned.get(sectionIdentity(section));
    return to && (to.rotation !== (section.rotation ?? 0) || to.curve !== (section.curve ?? 0));
  })) {
    next = { ...next, sections: next.sections.map(section => ({ ...section, ...turned.get(sectionIdentity(section)) })) };
  }
  return next;
}

// ---------- 층별 도면으로 나누기 ----------

const floorNumber = (label: string) => Number(/(\d+)\s*(?:층|F)/i.exec(label)?.[1] ?? NaN);

/**
 * 한 장에 층을 차례로 그린 배치도(사진 분석·AI 대화 결과)를 층별 도면으로 나눈다.
 * 구역의 층 이름이 둘 이상이고 층끼리 세로로 겹치지 않게 그려져 있을 때만 나누고, 아니면 그대로 돌려준다.
 * 시설은 세로로 가장 가까운 층의 것으로 본다: 층의 좌석 범위 안에 있으면 그 층, 두 층 사이에 있으면 가까운 쪽
 * (아래층 뒤쪽 벽·입구는 아래층, 위층 도면 위쪽 외벽은 위층). 첫 층보다 위에 있는 무대 등은 첫 층이다.
 * 층끼리는 맨 뒤 열을 맞춰 겹친다. previous(층을 나눠 둔 이전 배치도)에 모양이 같은 구역이 있으면 그 구역이 있던 자리를 지킨다.
 */
export function layerize(flat: SeatMapDraft, previous?: SeatMapDraft): SeatMapDraft {
  // 좌석 구역이 없어도 층을 아는 시설(스탠딩)이 있으면 그 층도 한 층이다
  const floored = flat.facilities.filter(facility => tidy(facility.floor ?? ''));
  const labels: string[] = [];
  for (const label of [...flat.sections.map(section => tidy(section.floor)), ...floored.map(facility => tidy(facility.floor ?? ''))]) {
    if (!labels.includes(label)) labels.push(label);
  }
  if (labels.length < 2 || labels.length > FLOOR_MAX_COUNT) return flat;

  const spans = labels.map(label => {
    const rects: Rect[] = [...flat.sections.filter(section => tidy(section.floor) === label).map(sectionRect),
      ...floored.filter(facility => tidy(facility.floor ?? '') === label)];
    return { label, top: Math.min(...rects.map(rect => rect.y)), bottom: Math.max(...rects.map(rect => rect.y + rect.height)) };
  }).sort((a, b) => a.top - b.top);
  if (spans.some((span, index) => index > 0 && span.top < spans[index - 1].bottom)) return flat;

  const ownerOf = (facility: SeatFacility) => {
    if (tidy(facility.floor ?? '')) return tidy(facility.floor ?? '');
    const center = facility.y + facility.height / 2;
    const far = (span: typeof spans[number]) => Math.max(span.top - center, center - span.bottom, 0);
    let owner = spans[0];
    for (const span of spans) if (far(span) < far(owner)) owner = span;
    return owner.label;
  };
  const owners = new Map(flat.facilities.map(facility => [facility.id, ownerOf(facility)]));

  // 층마다 그 층 안에서의 세로 위치 = 지금 위치 + shift
  const shifts = new Map<string, number>();
  if (previous?.floors) {
    const before = new Map(previous.sections.map(section => [sectionIdentity(section), section]));
    for (const section of flat.sections) {
      const label = tidy(section.floor);
      const old = before.get(sectionIdentity(section));
      if (shifts.has(label) || !old || old.frontEdge !== section.frontEdge || !sameList(old.rowSeats, section.rowSeats)) continue;
      shifts.set(label, old.y - floorOffset(previous, floorOf(previous, old.y)) - section.y);
    }
  }
  const kept = spans.find(span => shifts.has(span.label));
  const back = kept ? kept.bottom + shifts.get(kept.label)! : 0;
  for (const span of spans) if (!shifts.has(span.label)) shifts.set(span.label, back - span.bottom);

  const extents = spans.map(span => {
    const mine = flat.facilities.filter(facility => owners.get(facility.id) === span.label);
    const shift = shifts.get(span.label)!;
    return {
      top: Math.min(span.top, ...mine.map(facility => facility.y)) + shift,
      bottom: Math.max(span.bottom, ...mine.map(facility => facility.y + facility.height)) + shift,
    };
  });
  // 어느 층이든 도면 위쪽으로 넘치면 모든 층을 같이 내린다
  const lift = Math.max(0, GRID_MARGIN + 1 - Math.min(...extents.map(extent => extent.top)));
  const rows = Math.max(previous?.floors?.rows ?? 0, Math.max(...extents.map(extent => extent.bottom)) - 1 + lift + GRID_MARGIN, 8);
  if (rows * labels.length > SEAT_MAP_MAX_ROWS) return flat;

  // 아래층부터: 층 번호가 있으면 번호순, 없으면 무대에서 가까운 순
  const names = spans.map((span, index) => ({ label: span.label, order: Number.isNaN(floorNumber(span.label)) ? 1000 + index : floorNumber(span.label) }))
    .sort((a, b) => a.order - b.order).map(item => item.label);
  const moveOf = (label: string) => shifts.get(label)! + lift + names.indexOf(label) * rows;

  const overrides: SeatMapDraft['overrides'] = {};
  const sections = flat.sections.map(section => {
    const move = moveOf(tidy(section.floor));
    for (const cell of sectionCells(section)) {
      const override = flat.overrides[seatKey(cell.x, cell.y)];
      if (override) overrides[seatKey(cell.x, cell.y + move)] = override;
    }
    return { ...section, y: section.y + move };
  });
  const facilities = flat.facilities.map(facility => ({ ...facility, y: facility.y + moveOf(owners.get(facility.id)!) }));
  return { ...flat, rows: rows * labels.length, floors: { names: names.map(name => name || '1층'), rows }, sections, facilities, overrides };
}

// ---------- 저장한 편집기 상태 [P-03] ----------

const intIn = (value: unknown, min: number, max: number) => {
  const n = numberIn(value, min, max);
  return n === null ? null : Math.round(n);
};
const idOf = (value: unknown) => (typeof value === 'string' && value.length > 0 && value.length <= 40 ? value : null);
const oneOf = <T extends string>(value: unknown, options: readonly T[], fallback: T): T =>
  (options as readonly unknown[]).includes(value) ? value as T : fallback;

/**
 * 서버에 저장해 둔 편집기 상태(seat_layout.editor_draft)를 다시 초안으로 읽는다. 모양이 틀린 항목은 버리고,
 * 초안으로 쓸 수 없으면 null. 겹침·이름 같은 배치 문제는 그대로 두고 편집기(deriveSeats)가 보여 준다.
 */
export function parseDraft(raw: unknown): SeatMapDraft | null {
  if (!isRecord(raw)) return null;
  const columns = intIn(raw.columns, 1, SEAT_MAP_MAX_COLUMNS);
  const rows = intIn(raw.rows, 1, SEAT_MAP_MAX_ROWS);
  if (columns === null || rows === null || !Array.isArray(raw.grades) || !Array.isArray(raw.sections)) return null;

  const grades: SeatGrade[] = [];
  for (const item of raw.grades) {
    const id = isRecord(item) ? idOf(item.id) : null;
    if (!isRecord(item) || !id || grades.some(grade => grade.id === id)) continue;
    grades.push({
      id,
      name: typeof item.name === 'string' ? item.name.slice(0, GRADE_NAME_MAX_LENGTH) : '',
      price: intIn(item.price, 0, SEAT_PRICE_MAX) ?? 0,
      color: typeof item.color === 'string' && /^#[0-9a-f]{6}$/i.test(item.color)
        ? item.color : GRADE_COLORS[grades.length % GRADE_COLORS.length],
    });
  }
  if (!grades.length) return null;
  const gradeIds = new Set(grades.map(grade => grade.id));

  const sections: SeatSection[] = [];
  for (const item of raw.sections) {
    const id = isRecord(item) ? idOf(item.id) : null;
    if (!isRecord(item) || !id || sections.some(section => section.id === id)) continue;
    const x = intIn(item.x, 1, SEAT_MAP_MAX_COLUMNS);
    const y = intIn(item.y, 1, SEAT_MAP_MAX_ROWS);
    if (x === null || y === null || !Array.isArray(item.rowSeats)) continue;
    const rowSeats = normalizeRowSeats(item.rowSeats.map(Number));
    sections.push({
      id, x, y, rowSeats,
      floor: typeof item.floor === 'string' ? item.floor.slice(0, FLOOR_MAX_LENGTH) : '',
      name: typeof item.name === 'string' ? item.name.slice(0, SECTION_NAME_MAX_LENGTH) : '',
      seatStarts: normalizeSeatStarts(Array.isArray(item.seatStarts) ? item.seatStarts.map(Number) : [], rowSeats.length),
      firstRowLabel: typeof item.firstRowLabel === 'string' && isRowLabelStart(item.firstRowLabel) ? item.firstRowLabel : '1',
      frontEdge: oneOf(item.frontEdge, ['TOP', 'BOTTOM', 'LEFT', 'RIGHT'] as const, 'TOP'),
      numbering: oneOf(item.numbering, ['LTR', 'RTL'] as const, 'LTR'),
      align: oneOf(item.align, ['LEFT', 'CENTER', 'RIGHT'] as const, 'CENTER'),
      rowRise: Math.round((numberIn(item.rowRise, 0, SECTION_ROW_RISE_MAX) ?? 0) * 100) / 100,
      rotation: Math.round(numberIn(item.rotation, -SECTION_ROTATION_MAX, SECTION_ROTATION_MAX) ?? 0),
      curve: Math.round((numberIn(item.curve, -SECTION_CURVE_MAX, SECTION_CURVE_MAX) ?? 0) * 100) / 100,
      rowPitch: Math.round((numberIn(item.rowPitch, SECTION_ROW_PITCH_MIN, SECTION_ROW_PITCH_MAX) ?? 1) * 100) / 100,
      seatPitch: Math.round((numberIn(item.seatPitch, SECTION_ROW_PITCH_MIN, SECTION_ROW_PITCH_MAX) ?? 1) * 100) / 100,
      ...(item.packNumbers === true ? { packNumbers: true as const } : {}),
      ...(numberIn(item.shiftX, -SECTION_SHIFT_MAX, SECTION_SHIFT_MAX) ? { shiftX: Math.round(Number(item.shiftX) * 100) / 100 } : {}),
      ...(numberIn(item.shiftY, -SECTION_SHIFT_MAX, SECTION_SHIFT_MAX) ? { shiftY: Math.round(Number(item.shiftY) * 100) / 100 } : {}),
      ...(Array.isArray(item.rowShifts) && item.rowShifts.length === rowSeats.length
        ? { rowShifts: item.rowShifts.map((value: unknown) => Math.round((numberIn(value, -SECTION_MAX_ROW_SEATS, SECTION_MAX_ROW_SEATS) ?? 0) * 100) / 100) } : {}),
      ...(item.evenSeats === true ? { evenSeats: true as const } : {}),
      gradeId: typeof item.gradeId === 'string' && gradeIds.has(item.gradeId) ? item.gradeId : grades[0].id,
    });
  }

  const overrides: Record<SeatKey, SeatOverride> = {};
  for (const [key, value] of Object.entries(isRecord(raw.overrides) ? raw.overrides : {})) {
    if (!/^\d{1,3},\d{1,3}$/.test(key) || !isRecord(value)) continue;
    const override: SeatOverride = {};
    if (typeof value.gradeId === 'string' && gradeIds.has(value.gradeId)) override.gradeId = value.gradeId;
    if (value.removed === true) override.removed = true;
    if (override.gradeId || override.removed) overrides[key as SeatKey] = override;
  }

  const facilities: SeatFacility[] = [];
  for (const item of Array.isArray(raw.facilities) ? raw.facilities.slice(0, SEAT_MAP_MAX_FACILITIES) : []) {
    const id = isRecord(item) ? idOf(item.id) : null;
    if (!isRecord(item) || !id || facilities.some(facility => facility.id === id)
      || !(FACILITY_TYPES as readonly unknown[]).includes(item.type)) continue;
    const x = intIn(item.x, 1, SEAT_MAP_MAX_COLUMNS);
    const y = intIn(item.y, 1, SEAT_MAP_MAX_ROWS);
    const width = intIn(item.width, 1, SEAT_MAP_MAX_COLUMNS);
    const height = intIn(item.height, 1, SEAT_MAP_MAX_ROWS);
    if (x === null || y === null || width === null || height === null) continue;
    facilities.push({
      id, type: item.type as FacilityType, x, y, width, height,
      name: typeof item.name === 'string' ? item.name.slice(0, FACILITY_NAME_MAX_LENGTH) : '',
      ...(typeof item.floor === 'string' && item.floor.trim() ? { floor: item.floor.slice(0, FLOOR_MAX_LENGTH) } : {}),
      ...shapeOf(item),
      ...(numberIn(item.shiftX, -SECTION_SHIFT_MAX, SECTION_SHIFT_MAX) ? { shiftX: Math.round(Number(item.shiftX) * 100) / 100 } : {}),
      ...(numberIn(item.shiftY, -SECTION_SHIFT_MAX, SECTION_SHIFT_MAX) ? { shiftY: Math.round(Number(item.shiftY) * 100) / 100 } : {}),
      ...(numberIn(item.span, FACILITY_THICK_MIN, SEAT_MAP_MAX_COLUMNS + SEAT_MAP_MAX_ROWS) ? { span: Math.round(Number(item.span) * 100) / 100 } : {}),
      ...(numberIn(item.thick, FACILITY_THICK_MIN, 1) ? { thick: Math.round(Number(item.thick) * 100) / 100 } : {}),
      ...(item.round === true && item.type === 'STAGE' ? { round: true as const } : {}),
    });
  }

  // 층 도면 정보는 격자 크기와 맞을 때만 쓴다. 안 맞으면 층을 나누지 않은 배치도로 읽는다
  const names = isRecord(raw.floors) && Array.isArray(raw.floors.names)
    ? raw.floors.names.filter((name): name is string => typeof name === 'string').map(name => name.slice(0, FLOOR_MAX_LENGTH)) : [];
  const perFloor = isRecord(raw.floors) ? intIn(raw.floors.rows, 1, SEAT_MAP_MAX_ROWS) : null;
  const floors = perFloor !== null && names.length >= 1 && names.length <= FLOOR_MAX_COUNT && names.length * perFloor === rows
    ? { names, rows: perFloor } : undefined;
  return { columns, rows, grades, sections, overrides, facilities, ...(floors ? { floors } : {}) };
}

export interface GradeSummary { grade: SeatGrade; count: number; revenue: number }

export function summarizeGrades(draft: SeatMapDraft, seats: readonly DerivedSeat[]): GradeSummary[] {
  const counts = new Map<string, number>();
  for (const seat of seats) counts.set(seat.gradeId, (counts.get(seat.gradeId) ?? 0) + 1);
  return draft.grades.map(grade => {
    const count = counts.get(grade.id) ?? 0;
    return { grade, count, revenue: validPrice(grade.price) ? count * grade.price : 0 };
  });
}
