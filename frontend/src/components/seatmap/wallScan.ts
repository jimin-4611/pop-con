// [T-02] 배치도 사진에서 벽 선과 문 기호를 계산으로 잰다 (AI를 쓰지 않는다).
// 그려진 선을 따라가며 곧은 조각으로 나눠 벽으로 보고(휜 벽은 끝이 맞물린 조각 여러 개로), 벽에 붙은 문 기호(1/4 원)를 찾아 입구를 그 자리에 놓는다.
// AI가 어림으로 적은 벽·입구는 그 근처에 실제로 그려진 선·기호가 있으면 그 자리로 옮긴다.
import { FACILITY_LABELS, STAGE_BULGE_MAX, type MeasuredLine, type SeatMapAnalysis } from './model';
import type { SeatScan } from './seatScan';

type Facility = SeatMapAnalysis['facilities'][number];
type Stage = SeatMapAnalysis['stage'];

/** AI가 적은 벽을 찾아볼 범위: 기울기에서 ±이만큼(도), 자리에서 좌석 간격의 이 배수만큼 */
const WALL_TURN_REACH = 10;
const WALL_SLIDE_REACH = 2.5;
/** 선 위의 점 가운데 이만큼은 그려져 있어야 벽으로 본다 */
const WALL_INK_MIN = 0.55;
/** AI가 적은 양 끝에서 더 늘려 볼 수 있는 길이: 벽 길이의 이 비율 + 좌석 간격의 이 배수 */
const WALL_GROW_SHARE = 0.15;
const WALL_GROW_SEATS = 2;
/** 벽이 이만큼(좌석 간격의 배수) 끊겨 있어도 이어진 것으로 본다 */
const WALL_GAP = 0.5;
/** 선을 벽으로 보는 기준: 작은 그림에 딸린 선의 길이(좌석 간격의 배수), 벽 줄기라면 가장 긴 조각이 넘어야 하는 길이, 두께 한도, 이만큼(px) 끊겨도 이어진 선 */
const LINE_SEATS_MIN = 5;
const SLANT_SEATS_MIN = 3;
const LINE_THICK_MAX = 0.7;
const LINE_GAP = 2;
/** 선을 따라 그릴 때: 줄기가 곧은 선에서 이만큼(좌석 간격의 배수) 벗어나면 꺾인 것으로 보고 조각을 나눈다. 가로·세로에서 이만큼(도) 안이면 반듯한 조각이다 */
const TRACE_BEND = 0.25;
const TRACE_SNAP = 1.5;
/** 이보다(px) 굵은 벽은 굵기만큼 기운 것까지 가로·세로로 반듯하게 둔다 */
const TRACE_THICK_SNAP = 5;
/** 벽 줄기에서 이보다(좌석 간격의 배수) 짧은 조각은 그리지 않는다 */
const TRACE_PIECE_MIN = 0.6;
/** 한 줄로 놓인 두 벽 조각 사이가 이만큼(좌석 간격의 배수) 안으로 비어 있고, 그 사이가 이 비율 넘게 그려져 있으면 한 벽으로 잇는다 (문 기호가 붙은 자리는 갈림길 때문에 줄기가 짧게 끊긴다) */
const TRACE_GAP_MAX = 6;
const TRACE_GAP_INK = 0.9;
/** 끊긴 두 벽 끝을 잇는 조건: 사이 거리(좌석 간격의 배수) 범위, 잇는 선과 두 벽의 방향 차이(도), 좌석 가운데에서 떨어져야 하는 거리(좌석 크기의 배수) */
const BRIDGE_GAP_RANGE = [0.5, 20] as const;
const BRIDGE_LEAN = 20;
const BRIDGE_SEAT_CLEAR = 0.3;
/** 잇는 길이 이미 잰 벽에서 이만큼(px) 안으로 지나는 비율이 이보다 높으면 끊긴 자리가 아니다 */
const BRIDGE_WALL_NEAR = 4;
const BRIDGE_KEPT_MAX = 0.3;
/** 휜 길을 나누는 조각의 길이 (좌석 간격의 배수) */
const BRIDGE_PIECE = 4;
/** 잇는 길이 곧은 선에서 가장 많이 휘는 정도 (두 끝 사이 거리의 배수) */
const BRIDGE_BOW_MAX = 0.1;
/** 선을 따라 그리기 전에 이만큼(px) 부풀려 끊긴 선을 잇는다 */
const TRACE_JOIN = 2;
/** 좌석을 지울 때 좌석 가운데에서 지우는 범위 (좌석 크기의 배수). 너무 넓으면 좌석 바로 옆의 벽까지 지워진다 */
const SEAT_ERASE_SHARE = 0.6;
/** 좌석 가운데에서 이만큼(좌석 크기의 배수) 안에만 있는 그림 덩어리는 좌석 테두리로 보고 지운다: 비스듬히 놓인 좌석의 모서리가 닿는 거리 */
const SEAT_CORNER_SHARE = 0.85;
/** 좌석을 지운 자리 둘레에 남은 조각이 이만큼(좌석 간격의 배수)보다 작으면 좌석 모서리 자국으로 보고 지운다 */
const SEAT_SPECK_MAX = 0.5;
/** 사진에서 찾는 가로·세로 선의 최대 개수 */
const LINE_COUNT_MAX = 120;
/** 벽은 객석 가까이에 있다: 좌석·무대를 두른 상자에서 좌석 간격의 이 배수 안에 걸친 선만 벽으로 본다 (범례·표·안내문의 선을 뺀다) */
const VENUE_REACH = 6;
/** 선 양옆으로 이만큼(좌석 간격의 배수) 안에 좌석이 있으면 좌석 열 사이에 낀 선으로 본다 */
const ROW_SQUEEZE = 1.2;
/** 무대 상자에서는 이만큼(좌석 간격의 배수)까지만 벽을 찾는다 */
const STAGE_REACH = 2;
/** 객석 범위를 잡을 때 좌석이 이만큼은 모인 덩어리만 센다 */
const VENUE_BLOCK_MIN = 8;
/** 문 하나의 길이는 좌석 간격의 이 배수를 넘지 않는다 (양문 포함) */
const DOOR_LENGTH_MAX = 4;
/** 사진 가장자리(짧은 변의 이 비율 안)를 따라 거의 끝까지 이어진 선은 그림 테두리다 */
const FRAME_EDGE = 0.015;
const FRAME_SPAN = 0.9;
/** 떠 있는 네모(제목·범례·표의 테두리)로 보는 기준: 높이 범위(좌석 간격의 배수), 변 위의 점이 그려진 비율, 바깥으로 이만큼(px) 떨어진 둘레가 비어 있어야 한다 */
const LABEL_BOX_DEPTH = [1, 16] as const;
const LABEL_BOX_EDGE_MIN = 0.9;
const LABEL_BOX_CLEAR = 4;
/** 무대를 사진에서 재는 기준: 무대 그림이 AI가 읽은 상자 너비의 이만큼은 차지해야 하고, 객석 쪽 변이 좌석 간격의 이 배수보다 덜 휘었으면 곧은 무대다 */
const STAGE_SPAN_MIN = 0.6;
const STAGE_FLAT_MAX = 0.5;
/** 무대 그림의 위·아래 테두리가 원(타원)에서 벗어난 정도가 평균으로 무대 높이의 이 비율 안이면 원형 무대다 */
const STAGE_ROUND_FIT = 0.06;
/** 선의 이만큼이 무대 그림 위에 있으면 무대 테두리로 본다 */
const STAGE_LINE_SHARE = 0.6;
/** 짧은 선은 가로·세로 모두 좌석 간격의 이 배수보다 큰 그림에 이어져 있어야 벽이다. 작은 그림의 획은 글자·기호다 */
const LINE_DRAWING_MIN = 5;
/** 둘레가 이만큼 그려져 있으면 칠해진 면의 속이다 */
const SOLID_FILL_MIN = 0.95;
/** 벽은 둘레가 비어 있다: 선 양옆(좌석 간격만큼)에 그려진 점이 이 비율을 넘으면 글자·무늬 속의 획으로 보고 뺀다 */
const LINE_CROWD_MAX = 0.3;
/** 사진에서 잰 벽이 이만큼은 있어야, 선에 맞추지 못한 AI의 벽을 뺀다 */
const MEASURED_WALLS_TRUST = 3;
/** 문 기호는 가는 선이다: 원호 바로 안팎(px)에 그려진 점이 이 비율을 넘으면 문이 아니다 (칠해진 면·굵은 벽) */
const DOOR_RIM = 3;
const DOOR_RIM_INK_MAX = 0.3;
/** 문을 찾아볼 벽 조각의 최소 길이 (좌석 간격의 배수) */
const DOOR_WALL_MIN = 1;
/** 문이 벽을 가로질러 닫히는 기호(통로 양쪽 벽에 축을 두고 가운데에서 만나는 양문): 축에서 벽 쪽은 이 비율 넘게 그려져 있고(열린 문짝이 벽에 붙어 있다) 벽에 수직인 쪽은 이 비율보다 적게 그려져 있다(뚫린 통로) */
const DOOR_JAMB_INK_MIN = 0.7;
const DOOR_LEAF_INK_MAX = 0.3;
/** 양문의 두 짝은 반지름이 이 비율까지 달라도 한 쌍으로 본다 */
const DOOR_PAIR_RADIUS = 0.25;
/** 벽이 이보다(px) 굵으면 문의 축을 벽 가장자리까지 넓혀 찾는다 */
const DOOR_EDGE_THICK = 4;
/** 찾은 문의 축과 반지름을 다듬을 때 옮겨 보는 범위 (반지름의 배수) */
const DOOR_REFINE = 0.35;
/** 양문의 두 짝은 방향이 이만큼(도)까지 달라도 한 문으로 합친다 */
const DOOR_PAIR_LEAN = 15;
/** 문 기호가 이만큼 있으면 크기를 견줘, 보통 크기의 이 비율보다 작은 것을 뺀다 */
const DOOR_SIZE_DOORS_MIN = 3;
/** 벽이 아닌 선에서 찾은 문: 호가 이만큼 그려져 있고, 반지름이 벽에서 찾은 문의 보통 크기와 이 비율 안으로 같아야 한다 */
const DOOR_LOOSE_ARC_MIN = 0.97;
const DOOR_LOOSE_SIZE = 0.3;
const DOOR_SMALL_SHARE = 0.6;
/** 두 호의 한가운데가 이만큼(반지름의 배수) 안에 있으면 같은 호다 */
const DOOR_SAME_ARC = 0.4;
/** 문 기호(1/4 원)의 반지름 범위 (좌석 간격의 배수) */
const DOOR_RADIUS_RANGE = [0.9, 4] as const;
/** 원호 위의 점 가운데 이만큼은 그려져 있어야 문으로 본다 */
const DOOR_ARC_MIN = 0.88;
/** 문 기호가 이만큼은 있어야 '문을 기호로 그린 도면'으로 보고, 기호 없는 자리의 AI 입구를 뺀다 */
const DOOR_SYMBOLS_MIN = 2;
/** 마주 보는 두 문짝의 닫힌 끝 사이가 반지름의 이 배수 안이면 양문 한 짝으로 본다 */
const DOOR_PAIR_REACH = 0.5;
/** 입구로 그릴 띠의 두께 (좌석 간격의 배수) */
const DOOR_THICK = 0.5;

const DOOR_TYPES: readonly Facility['type'][] = ['ENTRANCE', 'EXIT'];

/** index: AI가 읽은 시설 목록에서의 자리. 사진에서 새로 찾은 벽은 -1 */
interface Wall extends MeasuredLine { index: number }
/** x·y: 닫힌 문의 가운데. hinge: 축. shut: 축에서 닫힌 문 끝으로 가는 방향. open: 축에서 열린 문 끝으로 가는 방향 */
interface Door {
  x: number; y: number; radius: number; angle: number; thick: number; score: number;
  hingeX: number; hingeY: number; shutX: number; shutY: number; openX: number; openY: number; crosswise: boolean;
  /** 축에서 뻗은 두 선(문짝, 벽)이 그려진 정도 (0~2). 점수가 같으면 이 값이 큰 쪽이 진짜 축이다 */
  backing: number;
  /** 벽으로 잡히지 않은 선(문간의 짧은 조각)에서 찾은 문 */
  loose: boolean;
}

const middleOf = (values: number[]) => [...values].sort((a, b) => a - b)[Math.floor(values.length / 2)] ?? 0;

/**
 * 칠해진 면(무대, 이름표, 굵은 글자)을 지운다. 벽은 가는 선이라 남는다.
 * 둘레 (2·reach+1)칸이 거의 다 그려진 점을 면의 속으로 보고, 그 속에서 reach+2칸 안의 점을 모두 지운다
 */
function dropSolids(ink: Uint8Array, width: number, height: number, reach: number) {
  const sums = (mask: Uint8Array) => {
    const table = new Int32Array((width + 1) * (height + 1));
    for (let y = 0; y < height; y += 1) {
      let row = 0;
      for (let x = 0; x < width; x += 1) {
        row += mask[y * width + x];
        table[(y + 1) * (width + 1) + x + 1] = table[y * (width + 1) + x + 1] + row;
      }
    }
    return (x: number, y: number, far: number) => {
      const left = Math.max(0, x - far);
      const top = Math.max(0, y - far);
      const right = Math.min(width, x + far + 1);
      const bottom = Math.min(height, y + far + 1);
      return table[bottom * (width + 1) + right] - table[top * (width + 1) + right] - table[bottom * (width + 1) + left] + table[top * (width + 1) + left];
    };
  };
  const drawn = sums(ink);
  const full = (reach * 2 + 1) ** 2 * SOLID_FILL_MIN;
  const core = new Uint8Array(ink.length);
  for (let y = reach; y < height - reach; y += 1) {
    for (let x = reach; x < width - reach; x += 1) if (ink[y * width + x] && drawn(x, y, reach) >= full) core[y * width + x] = 1;
  }
  const inside = sums(core);
  for (let y = 0; y < height; y += 1) {
    for (let x = 0; x < width; x += 1) if (ink[y * width + x] && inside(x, y, reach + 2) > 0) ink[y * width + x] = 0;
  }
}

/** 가로·세로로 길고 가늘게 그려진 선 (줄인 사진의 픽셀) */
function straightLines(ink: Uint8Array, width: number, height: number, pitch: number): MeasuredLine[] {
  type Run = { from: number; to: number; first: number; last: number };
  const lines: MeasuredLine[] = [];
  const minLength = pitch * LINE_SEATS_MIN;
  for (const upright of [false, true]) {
    const span = upright ? height : width;
    const rows = upright ? width : height;
    const drawn = (across: number, along: number) => ink[upright ? along * width + across : across * width + along] === 1;
    const close = (run: Run) => {
      const thick = run.last - run.first + 1;
      if (thick > pitch * LINE_THICK_MAX) return;
      const middle = (run.first + run.last + 1) / 2;
      const center = (run.from + run.to + 1) / 2;
      lines.push({ x: upright ? middle : center, y: upright ? center : middle, length: run.to - run.from + 1, thick, angle: upright ? 90 : 0 });
    };
    let open: Run[] = [];
    for (let across = 0; across <= rows; across += 1) {
      const found: Run[] = [];
      if (across < rows) {
        let start = -1;
        let last = -1;
        for (let along = 0; along <= span; along += 1) {
          if (along < span && drawn(across, along)) {
            if (start < 0) start = along;
            last = along;
          } else if (start >= 0 && (along === span || along - last > LINE_GAP)) {
            if (last - start + 1 >= minLength) found.push({ from: start, to: last, first: across, last: across });
            start = -1;
          }
        }
      }
      // 바로 앞줄의 선과 거의 같은 구간이면 같은 선의 두께다
      const next: Run[] = [];
      for (const run of found) {
        const before = open.find(other => other.last === across - 1
          && Math.min(other.to, run.to) - Math.max(other.from, run.from) >= Math.min(other.to - other.from, run.to - run.from) * 0.8);
        if (before) {
          before.last = across;
          before.from = Math.min(before.from, run.from);
          before.to = Math.max(before.to, run.to);
          next.push(before);
        } else next.push(run);
      }
      for (const run of open) if (!next.includes(run)) close(run);
      open = next;
    }
  }
  return lines.sort((a, b) => b.length - a.length).slice(0, LINE_COUNT_MAX);
}

/** 따라 그린 벽 조각. wide: 가로·세로 모두 큰 그림(객석 테두리)에 딸렸거나, 갈라지지 않고 길게 이어진 줄기의 조각인지 */
/** minor: 긴 조각이 없는 줄기의 조각. 벽으로 그리지는 않고 문의 축을 찾는 데만 쓴다 (문 기호가 여럿 붙어 잘게 끊긴 문간의 선) */
interface TracedLine extends MeasuredLine { wide: boolean; minor: boolean }

/**
 * 그려진 선을 따라가며 벽을 뽑는다. 선을 한 점 두께의 뼈대로 깎고, 갈림길 사이의 줄기마다 꺾이는 점만 남겨 곧은 조각으로 나눈다.
 * 한 줄기에서 나온 조각은 끝이 서로 맞물리므로 휜 벽도 끊기지 않는다. 짧은 조각으로만 된 줄기(문 기호, 글자 획)는 버린다.
 */
function tracedLines(ink: Uint8Array, width: number, height: number, pitch: number): TracedLine[] {
  const total = width * height;
  // 가는 선은 줄인 사진에서 점점이 끊겨 보인다: 부풀려 잇는다
  const bone = new Uint8Array(total);
  for (let y = TRACE_JOIN + 1; y < height - TRACE_JOIN - 1; y += 1) {
    for (let x = TRACE_JOIN + 1; x < width - TRACE_JOIN - 1; x += 1) {
      if (!ink[y * width + x]) continue;
      for (let dy = -TRACE_JOIN; dy <= TRACE_JOIN; dy += 1) for (let dx = -TRACE_JOIN; dx <= TRACE_JOIN; dx += 1) bone[(y + dy) * width + x + dx] = 1;
    }
  }
  // 둘레 여덟 칸: 위부터 시계 방향
  const around = [-width, -width + 1, 1, width + 1, width, width - 1, -1, -width - 1];
  // 뼈대만 남긴다 (Guo-Hall): 연결을 끊지 않는 가장자리 점을 두 방향에서 번갈아 깎는다
  let live: number[] = [];
  for (let spot = 0; spot < total; spot += 1) if (bone[spot]) live.push(spot);
  for (let changed = true; changed;) {
    changed = false;
    for (const pass of [0, 1]) {
      const gone: number[] = [];
      for (const spot of live) {
        const [up, upRight, right, downRight, down, downLeft, left, upLeft] = around.map(step => bone[spot + step]);
        const turns = Number(!up && (upRight || right)) + Number(!right && (downRight || down))
          + Number(!down && (downLeft || left)) + Number(!left && (upLeft || up));
        if (turns !== 1) continue;
        const pairs = Math.min(
          Number(upLeft || up) + Number(upRight || right) + Number(downRight || down) + Number(downLeft || left),
          Number(up || upRight) + Number(right || downRight) + Number(down || downLeft) + Number(left || upLeft));
        if (pairs < 2 || pairs > 3) continue;
        if (pass === 0 ? !((down || downLeft || !upLeft) && left) : !((up || upRight || !downRight) && right)) gone.push(spot);
      }
      if (!gone.length) continue;
      changed = true;
      for (const spot of gone) bone[spot] = 0;
      live = live.filter(spot => bone[spot]);
    }
  }
  // 계단 모양으로 남은 모서리 점을 뺀다 (이웃 둘이 서로 붙어 있어 없어도 이어진다). 갈림길로 잘못 세지 않게
  for (const spot of live) {
    for (let side = 0; side < 8; side += 2) {
      const first = bone[spot + around[side]];
      const second = bone[spot + around[(side + 2) % 8]];
      if (first && second && !bone[spot + around[(side + 4) % 8]] && !bone[spot + around[(side + 5) % 8]] && !bone[spot + around[(side + 6) % 8]]) {
        bone[spot] = 0;
        break;
      }
    }
  }
  live = live.filter(spot => bone[spot]);
  // 이어진 그림마다 크기를 잰다
  const wideMin = pitch * LINE_DRAWING_MIN;
  const wide = new Uint8Array(total);
  const seen = new Uint8Array(total);
  for (const start of live) {
    if (seen[start]) continue;
    const members = [start];
    seen[start] = 1;
    let left = width;
    let right = 0;
    let top = height;
    let bottom = 0;
    for (let at = 0; at < members.length; at += 1) {
      const spot = members[at];
      const x = spot % width;
      const y = (spot - x) / width;
      left = Math.min(left, x); right = Math.max(right, x);
      top = Math.min(top, y); bottom = Math.max(bottom, y);
      for (const step of around) if (bone[spot + step] && !seen[spot + step]) { seen[spot + step] = 1; members.push(spot + step); }
    }
    if (right - left >= wideMin && bottom - top >= wideMin) for (const spot of members) wide[spot] = 1;
  }
  // 갈림길(이웃이 셋 이상)을 빼면 남는 것은 갈라지지 않는 줄기뿐이다
  const degree = (spot: number) => around.reduce((sum, step) => sum + bone[spot + step], 0);
  const forks = live.filter(spot => degree(spot) >= 3);
  for (const spot of forks) bone[spot] = 0;
  live = live.filter(spot => bone[spot]);
  const walked = new Uint8Array(total);
  const walk = (start: number) => {
    const path = [start];
    walked[start] = 1;
    for (let spot = start; ;) {
      const next = around.map(step => spot + step).find(other => bone[other] && !walked[other]);
      if (next === undefined) break;
      walked[next] = 1;
      path.push(next);
      spot = next;
    }
    return path;
  };
  const paths: number[][] = [];
  for (const spot of live) if (!walked[spot] && degree(spot) <= 1) paths.push(walk(spot));
  // 끝이 없는 고리
  for (const spot of live) if (!walked[spot]) paths.push(walk(spot));

  const drawn = (x: number, y: number) => {
    const column = Math.round(x);
    const row = Math.round(y);
    return column >= 0 && row >= 0 && column < width && row < height && ink[row * width + column] === 1;
  };
  const tolerance = Math.max(1.2, pitch * TRACE_BEND);
  const minLength = pitch * SLANT_SEATS_MIN;
  const lines: TracedLine[] = [];
  for (const path of paths) {
    if (path.length < minLength * 0.7) continue;
    const xs = path.map(spot => spot % width);
    const ys = path.map((spot, index) => (spot - xs[index]) / width);
    // 꺾이는 점만 남긴다 (Douglas-Peucker)
    const keep = [0, path.length - 1];
    const spans: [number, number][] = [[0, path.length - 1]];
    while (spans.length) {
      const [from, to] = spans.pop()!;
      const dx = xs[to] - xs[from];
      const dy = ys[to] - ys[from];
      const reach = Math.hypot(dx, dy) || 1;
      let far = 0;
      let farAt = -1;
      for (let at = from + 1; at < to; at += 1) {
        const off = Math.abs((xs[at] - xs[from]) * dy - (ys[at] - ys[from]) * dx) / reach;
        if (off > far) { far = off; farAt = at; }
      }
      if (farAt < 0 || far <= tolerance) continue;
      keep.push(farAt);
      spans.push([from, farAt], [farAt, to]);
    }
    keep.sort((a, b) => a - b);
    const reachOf = (index: number) => Math.hypot(xs[keep[index]] - xs[keep[index - 1]], ys[keep[index]] - ys[keep[index - 1]]);
    // 긴 조각이 하나도 없는 줄기는 벽이 아니다: 문 기호(작은 원호)와 구불구불한 기호는 짧은 조각으로만 나뉜다
    let longest = 0;
    for (let index = 1; index < keep.length; index += 1) longest = Math.max(longest, reachOf(index));
    const minor = longest < minLength;
    for (let index = 1; index < keep.length; index += 1) {
      const from = keep[index - 1];
      const to = keep[index];
      const length = reachOf(index);
      // 벽 줄기 안의 짧은 조각(꺾인 턱)도 남겨야 벽이 끊기지 않는다.
      // 짧은 조각이 잇달아 나오면 작게 도는 원호다: 벽 끝에서 이어지는 문 기호이니 뺀다
      if (length < pitch * TRACE_PIECE_MIN) continue;
      if (!minor && length < minLength && ((index > 1 && reachOf(index - 1) < minLength) || (index < keep.length - 1 && reachOf(index + 1) < minLength))) continue;
      if (minor && length < pitch * DOOR_WALL_MIN) continue;
      const dx = (xs[to] - xs[from]) / length;
      const dy = (ys[to] - ys[from]) / length;
      // 두께와 가운데: 조각에 수직으로 그려진 점을 센다
      const widths: number[] = [];
      const middles: number[] = [];
      for (let sample = 1; sample <= 9; sample += 1) {
        const x = xs[from] + (dx * length * sample) / 10;
        const y = ys[from] + (dy * length * sample) / 10;
        let count = 0;
        let sum = 0;
        for (let across = -Math.ceil(pitch); across <= Math.ceil(pitch); across += 1) {
          if (!drawn(x - dy * across, y + dx * across)) continue;
          // 조각에서 떨어진 다른 선은 세지 않는다
          if (Math.abs(across) > 2 && !drawn(x - dy * (across - Math.sign(across)), y + dx * (across - Math.sign(across)))) continue;
          count += 1;
          sum += across;
        }
        if (!count) continue;
        widths.push(count);
        middles.push(sum / count);
      }
      if (!widths.length) continue;
      const thick = middleOf(widths);
      if (thick > pitch * LINE_THICK_MAX) continue;
      const middle = middleOf(middles);
      let angle = (Math.atan2(dy, dx) * 180) / Math.PI;
      angle = ((angle % 180) + 180) % 180;
      // 거의 가로·세로인 조각은 반듯하게 둔다
      // 굵은 벽은 뼈대가 굵기 안에서 흔들린다: 길이에 걸쳐 기운 폭이 굵기보다 작으면 반듯한 벽이다
      const snap = thick >= TRACE_THICK_SNAP ? Math.max(TRACE_SNAP, (Math.atan2(thick, length) * 180) / Math.PI) : TRACE_SNAP;
      for (const flat of [0, 90, 180]) if (Math.abs(angle - flat) <= snap) angle = flat % 180;
      lines.push({
        x: (xs[from] + xs[to]) / 2 - dy * middle, y: (ys[from] + ys[to]) / 2 + dx * middle,
        length: length + 1, thick, angle, wide: wide[path[from]] === 1 || path.length >= wideMin, minor,
      });
    }
  }
  // 한 줄로 놓인 조각 사이가 그려져 있으면 잇는다
  for (let joined = true; joined;) {
    joined = false;
    for (let first = 0; first < lines.length && !joined; first += 1) {
      for (let second = first + 1; second < lines.length && !joined; second += 1) {
        const a = lines[first];
        const b = lines[second];
        if (a.minor || b.minor || Math.abs((((a.angle - b.angle) % 180) + 270) % 180 - 90) > 3) continue;
        const angle = (a.angle * Math.PI) / 180;
        const dx = Math.cos(angle);
        const dy = Math.sin(angle);
        const along = (b.x - a.x) * dx + (b.y - a.y) * dy;
        const across = -(b.x - a.x) * dy + (b.y - a.y) * dx;
        const gap = Math.abs(along) - (a.length + b.length) / 2;
        if (Math.abs(across) > Math.max(a.thick, b.thick) / 2 + 1 || gap <= 0 || gap > pitch * TRACE_GAP_MAX) continue;
        const way = Math.sign(along);
        let inked = 0;
        const steps = Math.max(1, Math.round(gap));
        for (let step = 0; step <= steps; step += 1) {
          const far = way * (a.length / 2 + (gap * step) / steps);
          const lift = (across * step) / steps;
          if (drawn(a.x + dx * far - dy * lift, a.y + dy * far + dx * lift)) inked += 1;
        }
        if (inked / (steps + 1) < TRACE_GAP_INK) continue;
        const from = Math.min(-a.length / 2, along - b.length / 2);
        const to = Math.max(a.length / 2, along + b.length / 2);
        const middle = (from + to) / 2;
        const lift = (across * b.length) / (a.length + b.length);
        lines[first] = {
          x: a.x + dx * middle - dy * lift, y: a.y + dy * middle + dx * lift, length: to - from,
          thick: a.length >= b.length ? a.thick : b.thick, angle: a.length >= b.length ? a.angle : b.angle, wide: a.wide || b.wide, minor: false,
        };
        lines.splice(second, 1);
        joined = true;
      }
    }
  }
  // 굵은 벽의 모서리에서는 뼈대가 비스듬히 잘려 짧은 조각이 기운다: 긴 벽의 줄 위에 놓인 짧은 조각은 그 벽에 붙인다
  for (let joined = true; joined;) {
    joined = false;
    for (let first = 0; first < lines.length && !joined; first += 1) {
      const long = lines[first];
      if (long.minor || long.length < minLength) continue;
      const angle = (long.angle * Math.PI) / 180;
      const dx = Math.cos(angle);
      const dy = Math.sin(angle);
      for (let second = 0; second < lines.length && !joined; second += 1) {
        const stub = lines[second];
        if (second === first || stub.minor || stub.length >= minLength) continue;
        const lean = (stub.angle * Math.PI) / 180;
        const reach = Math.max(long.thick, stub.thick);
        const tips = [-1, 1].map((end) => {
          const x = stub.x + (Math.cos(lean) * stub.length * end) / 2 - long.x;
          const y = stub.y + (Math.sin(lean) * stub.length * end) / 2 - long.y;
          return [x * dx + y * dy, -x * dy + y * dx];
        });
        if (tips.some(([, across]) => Math.abs(across) > reach)) continue;
        const near = Math.min(...tips.map(([along]) => Math.abs(along)));
        const far = tips.reduce((best, tip) => (Math.abs(tip[0]) > Math.abs(best[0]) ? tip : best))[0];
        if (Math.abs(far) <= long.length / 2 || near - long.length / 2 > pitch * TRACE_GAP_MAX) continue;
        const way = Math.sign(far);
        let inked = 0;
        const steps = Math.max(1, Math.round(Math.abs(far) - long.length / 2));
        for (let step = 0; step <= steps; step += 1) {
          const along = way * (long.length / 2 + step);
          if (drawn(long.x + dx * along, long.y + dy * along)) inked += 1;
        }
        if (inked / (steps + 1) < TRACE_GAP_INK) continue;
        const from = Math.min(-long.length / 2, far);
        const to = Math.max(long.length / 2, far);
        lines[first] = { ...long, x: long.x + (dx * (from + to)) / 2, y: long.y + (dy * (from + to)) / 2, length: to - from, wide: long.wide || stub.wide };
        lines.splice(second, 1);
        joined = true;
      }
    }
  }
  return lines;
}

/**
 * AI가 읽은 시설 가운데 벽과 입구·출구를 사진에 그려진 자리로 옮기고, AI가 빠뜨린 벽·문을 보탠다.
 * 맞는 선·기호를 찾지 못한 입구는 AI가 읽은 그대로 둔다.
 * @param stage AI가 읽은 무대 (객석 범위를 잡는 데 쓰고, 사진에 그려진 무대를 찾으면 자리와 휜 정도를 그 그림대로 고친다)
 * @returns 고친 시설 목록과 무대, 사진에서 잰 벽·문의 수
 */
export function measureFacilities(scan: SeatScan, facilities: readonly Facility[], image: { width: number; height: number }, stage: Stage):
{ facilities: Facility[]; stage: Stage; walls: number; doors: number } {
  const { width, height, shrink } = scan.ink;
  const pitch = scan.pitch * shrink;
  if (!width || !height || !pitch) return { facilities: [...facilities], stage, walls: 0, doors: 0 };
  // 좌석은 지운다 (좌석 줄을 벽으로 잘못 보지 않게)
  const ink = scan.ink.data.slice();
  const half = Math.ceil(Math.min(scan.side, scan.pitch) * shrink * SEAT_ERASE_SHARE);
  const venue = { left: Infinity, top: Infinity, right: -Infinity, bottom: -Infinity };
  // 객석 범위는 좌석이 모여 있는 덩어리로만 잡는다 (안내문 글자를 좌석으로 잘못 본 낱개가 범위를 넓히지 않게)
  const crowd = scan.blocks.filter(block => block.length >= VENUE_BLOCK_MIN).flat();
  for (const seat of crowd.length ? crowd : scan.seats) {
    venue.left = Math.min(venue.left, seat.x * shrink); venue.right = Math.max(venue.right, seat.x * shrink);
    venue.top = Math.min(venue.top, seat.y * shrink); venue.bottom = Math.max(venue.bottom, seat.y * shrink);
  }
  // 좌석 가운데 둘레(half)를 지우고, 남은 그림 가운데 좌석 모서리가 닿는 범위(reach) 안에만 있는 덩어리를 지운다
  // (붙어 있는 좌석들의 테두리가 그물처럼 남은 것). 범위 밖으로 이어진 그림은 좌석 옆을 지나는 벽이라 그대로 둔다
  const reach = Math.ceil(Math.min(scan.side, scan.pitch) * shrink * SEAT_CORNER_SHARE);
  const zone = new Uint8Array(width * height);
  for (const seat of scan.seats) {
    const seatX = Math.round(seat.x * shrink);
    const seatY = Math.round(seat.y * shrink);
    for (let y = Math.max(0, seatY - reach); y <= Math.min(height - 1, seatY + reach); y += 1) {
      for (let x = Math.max(0, seatX - reach); x <= Math.min(width - 1, seatX + reach); x += 1) {
        const far = (x - seatX) ** 2 + (y - seatY) ** 2;
        if (far > reach * reach) continue;
        zone[y * width + x] = 1;
        if (far <= half * half) ink[y * width + x] = 0;
      }
    }
  }
  const sorted = new Uint8Array(width * height);
  for (let start = 0; start < ink.length; start += 1) {
    if (!ink[start] || !zone[start] || sorted[start]) continue;
    const piece = [start];
    sorted[start] = 1;
    let inside = true;
    for (let at = 0; at < piece.length; at += 1) {
      const spotX = piece[at] % width;
      const spotY = (piece[at] - spotX) / width;
      for (let dy = -1; dy <= 1; dy += 1) {
        for (let dx = -1; dx <= 1; dx += 1) {
          const nextX = spotX + dx;
          const nextY = spotY + dy;
          if (nextX < 0 || nextY < 0 || nextX >= width || nextY >= height) continue;
          const next = nextY * width + nextX;
          if (!ink[next] || sorted[next]) continue;
          if (!zone[next]) inside = false;
          sorted[next] = 1;
          piece.push(next);
        }
      }
    }
    if (inside) for (const spot of piece) ink[spot] = 0;
  }
  // 지우고 남은 좌석 모서리 자국을 지운다: 좌석 가까이에 있는 아주 작은 조각. 벽은 길게 이어져 있어 남는다
  const speck = Math.max(2, Math.round(pitch * SEAT_SPECK_MAX));
  const checked = new Uint8Array(width * height);
  const ring = half + speck;
  for (const seat of scan.seats) {
    const seatX = Math.round(seat.x * shrink);
    const seatY = Math.round(seat.y * shrink);
    for (let y = Math.max(0, seatY - ring); y <= Math.min(height - 1, seatY + ring); y += 1) {
      for (let x = Math.max(0, seatX - ring); x <= Math.min(width - 1, seatX + ring); x += 1) {
        const start = y * width + x;
        if (!ink[start] || checked[start]) continue;
        const piece = [start];
        checked[start] = 1;
        let left = x;
        let right = x;
        let top = y;
        let bottom = y;
        let small = true;
        for (let at = 0; at < piece.length && small; at += 1) {
          const spotX = piece[at] % width;
          const spotY = (piece[at] - spotX) / width;
          left = Math.min(left, spotX); right = Math.max(right, spotX);
          top = Math.min(top, spotY); bottom = Math.max(bottom, spotY);
          if (right - left > speck || bottom - top > speck) small = false;
          for (let dy = -1; dy <= 1; dy += 1) {
            for (let dx = -1; dx <= 1; dx += 1) {
              const nextX = spotX + dx;
              const nextY = spotY + dy;
              if (nextX < 0 || nextY < 0 || nextX >= width || nextY >= height) continue;
              const next = nextY * width + nextX;
              if (ink[next] && !checked[next]) { checked[next] = 1; piece.push(next); }
            }
          }
        }
        if (small) for (const spot of piece) ink[spot] = 0;
      }
    }
  }
  const drawing = ink.slice();
  dropSolids(ink, width, height, Math.ceil((pitch * LINE_THICK_MAX) / 2) + 1);
  // 무대 둘레의 벽은 무대 상자 바로 옆까지만 본다 (무대 위쪽의 제목·안내 글자를 벽으로 보지 않게)
  const stageArea = stage && {
    left: stage.left * image.width * shrink, right: stage.right * image.width * shrink,
    top: stage.top * image.height * shrink, bottom: stage.bottom * image.height * shrink,
  };
  const at = (x: number, y: number) => {
    const column = Math.round(x);
    const row = Math.round(y);
    return column >= 0 && row >= 0 && column < width && row < height && ink[row * width + column] === 1;
  };
  /** 한 점 어긋난 것까지 그려진 것으로 본다 (가는 선용) */
  const near = (x: number, y: number) => {
    const column = Math.round(x);
    const row = Math.round(y);
    if (column < 1 || row < 1 || column >= width - 1 || row >= height - 1) return false;
    const spot = row * width + column;
    return ink[spot] === 1 || ink[spot - 1] === 1 || ink[spot + 1] === 1 || ink[spot - width] === 1 || ink[spot + width] === 1;
  };
  const ends = (line: MeasuredLine) => {
    const angle = (line.angle * Math.PI) / 180;
    const dx = (Math.cos(angle) * line.length) / 2;
    const dy = (Math.sin(angle) * line.length) / 2;
    return [line.x - dx, line.y - dy, line.x + dx, line.y + dy] as const;
  };
  /** 객석 가까이에 걸친 선이고 그림 테두리가 아닌지 */
  const inVenue = (line: MeasuredLine) => {
    const [x1, y1, x2, y2] = ends(line);
    const touches = (area: { left: number; top: number; right: number; bottom: number }, margin: number) =>
      !(Math.max(x1, x2) < area.left - margin || Math.min(x1, x2) > area.right + margin
        || Math.max(y1, y2) < area.top - margin || Math.min(y1, y2) > area.bottom + margin);
    if (!touches(venue, pitch * VENUE_REACH) && !(stageArea && touches(stageArea, pitch * STAGE_REACH))) return false;
    const edge = Math.min(width, height) * FRAME_EDGE;
    const alongEdge = (Math.abs(y1 - y2) < 2 && (y1 < edge || y1 > height - edge) && Math.abs(x1 - x2) > width * FRAME_SPAN)
      || (Math.abs(x1 - x2) < 2 && (x1 < edge || x1 > width - edge) && Math.abs(y1 - y2) > height * FRAME_SPAN);
    return !alongEdge;
  };

  // ---------- 무대: AI가 읽은 상자 안에서 가장 넓게 이어진 그림을 무대로 보고, 객석 쪽 변이 휜 방향과 정도를 잰다 ----------
  // 객석이 무대 아래에 있는 가로 무대만 잰다 (무대 시설은 아래쪽 변만 둥글게 그릴 수 있다). 살피는 범위 밖으로 이어진 그림은 어디까지가 무대인지 몰라 재지 않는다
  let stageInk: Uint8Array | null = null;
  let measuredStage = stage;
  if (stage && stageArea && !stage.rotation) {
    const area = {
      left: Math.max(0, Math.floor(stageArea.left - pitch)), right: Math.min(width - 1, Math.ceil(stageArea.right + pitch)),
      top: Math.max(0, Math.floor(stageArea.top - pitch)), bottom: Math.min(height - 1, Math.ceil(stageArea.bottom + pitch)),
    };
    const seen = new Uint8Array(width * height);
    let best: { points: number[]; left: number; right: number; top: number; bottom: number } | null = null;
    for (let y = area.top; y <= area.bottom; y += 1) {
      for (let x = area.left; x <= area.right; x += 1) {
        if (!drawing[y * width + x] || seen[y * width + x]) continue;
        const piece = { points: [] as number[], left: x, right: x, top: y, bottom: y, open: false };
        const stack = [y * width + x];
        seen[y * width + x] = 1;
        while (stack.length) {
          const spot = stack.pop()!;
          const spotX = spot % width;
          const spotY = (spot - spotX) / width;
          piece.points.push(spot);
          piece.left = Math.min(piece.left, spotX); piece.right = Math.max(piece.right, spotX);
          piece.top = Math.min(piece.top, spotY); piece.bottom = Math.max(piece.bottom, spotY);
          if (spotX === area.left || spotX === area.right || spotY === area.top || spotY === area.bottom) piece.open = true;
          for (let dy = -1; dy <= 1; dy += 1) {
            for (let dx = -1; dx <= 1; dx += 1) {
              const nextX = spotX + dx;
              const nextY = spotY + dy;
              if (nextX < area.left || nextX > area.right || nextY < area.top || nextY > area.bottom) continue;
              const next = nextY * width + nextX;
              if (drawing[next] && !seen[next]) { seen[next] = 1; stack.push(next); }
            }
          }
        }
        // 살피는 범위 밖으로 이어진 그림(제목 상자, 객석 벽)은 무대가 아니다
        if (!piece.open && (!best || piece.right - piece.left > best.right - best.left)) best = piece;
      }
    }
    const wideEnough = best !== null && best.right - best.left >= (stageArea.right - stageArea.left) * STAGE_SPAN_MIN;
    // 원형 무대: 그림의 위·아래 테두리가 그림에 꽉 차는 원(타원)을 따라간다
    let isRound = false;
    if (best && wideEnough) {
      const highest = new Map<number, number>();
      const deepest = new Map<number, number>();
      for (const spot of best.points) {
        const x = spot % width;
        const y = (spot - x) / width;
        highest.set(x, Math.min(highest.get(x) ?? height, y));
        deepest.set(x, Math.max(deepest.get(x) ?? 0, y));
      }
      const halfWide = (best.right - best.left) / 2;
      const halfTall = (best.bottom - best.top) / 2;
      const midX = (best.left + best.right) / 2;
      const midY = (best.top + best.bottom) / 2;
      let off = 0;
      let seen = 0;
      for (const [x, y] of highest) {
        const across = (x - midX) / halfWide;
        if (Math.abs(across) > 0.9) continue;
        const reach = halfTall * Math.sqrt(1 - across * across);
        off += Math.abs(y - (midY - reach)) + Math.abs((deepest.get(x) ?? y) - (midY + reach));
        seen += 2;
      }
      isRound = halfTall > pitch && seen > 0 && off / seen <= halfTall * 2 * STAGE_ROUND_FIT;
      if (isRound) {
        stageInk = new Uint8Array(width * height);
        for (const spot of best.points) stageInk[spot] = 1;
        measuredStage = {
          ...stage, curve: 0, round: true,
          left: best.left / shrink / image.width, right: (best.right + 1) / shrink / image.width,
          top: best.top / shrink / image.height, bottom: (best.bottom + 1) / shrink / image.height,
        };
      }
    }
    const seatsBelow = best !== null && (venue.top + venue.bottom) / 2 > best.bottom;
    if (best && !isRound && seatsBelow && best.right - best.left >= (stageArea.right - stageArea.left) * STAGE_SPAN_MIN) {
      const span = best.right - best.left;
      const lowest = new Map<number, number>();
      for (const spot of best.points) {
        const x = spot % width;
        lowest.set(x, Math.max(lowest.get(x) ?? 0, (spot - x) / width));
      }
      const mean = (from: number, to: number) => {
        const values = [...lowest].filter(([x]) => x >= best!.left + span * from && x <= best!.left + span * to).map(([, y]) => y);
        return values.length ? values.reduce((sum, y) => sum + y, 0) / values.length : best!.bottom;
      };
      const rim = (mean(0, 0.1) + mean(0.9, 1)) / 2;
      const dip = mean(0.4, 0.6) - rim;
      const sag = Math.abs(dip);
      const curve = sag < pitch * STAGE_FLAT_MAX ? 0 : Math.round(Math.min(180, (4 * Math.atan((2 * sag) / span) * 180) / Math.PI)) * Math.sign(dip);
      // 둥근 변이 그림만큼 파고들려면 무대 두께가 그만큼은 돼야 한다 (선 하나로만 그린 무대)
      const top = Math.min(best.top, best.bottom - sag / STAGE_BULGE_MAX);
      stageInk = new Uint8Array(width * height);
      for (const spot of best.points) stageInk[spot] = 1;
      measuredStage = {
        ...stage, curve,
        left: best.left / shrink / image.width, right: (best.right + 1) / shrink / image.width,
        top: Math.max(0, top) / shrink / image.height, bottom: (best.bottom + 1) / shrink / image.height,
      };
    }
  }
  /** 무대 그림을 따라 그어진 선 (무대 테두리)은 벽이 아니다 */
  const inStage = (line: MeasuredLine) => {
    if (!stageInk) return false;
    const [x1, y1, x2, y2] = ends(line);
    const steps = Math.max(1, Math.round(line.length / 2));
    let on = 0;
    for (let step = 0; step <= steps; step += 1) {
      const x = Math.round(x1 + ((x2 - x1) * step) / steps);
      const y = Math.round(y1 + ((y2 - y1) * step) / steps);
      let touched = false;
      for (let dy = -2; dy <= 2 && !touched; dy += 1) {
        for (let dx = -2; dx <= 2 && !touched; dx += 1) {
          const nearX = x + dx;
          const nearY = y + dy;
          if (nearX >= 0 && nearY >= 0 && nearX < width && nearY < height && stageInk[nearY * width + nearX]) touched = true;
        }
      }
      if (touched) on += 1;
    }
    return on / (steps + 1) >= STAGE_LINE_SHARE;
  };

  /** 세로 변을 따라갈 때 두 점 어긋난 것까지 그려진 것으로 본다 */
  const beside = (x: number, y: number) => near(x, y) || near(x - 2, y) || near(x + 2, y);
  const drawnShare = (x1: number, y1: number, x2: number, y2: number) => {
    const steps = Math.max(1, Math.round(Math.hypot(x2 - x1, y2 - y1)));
    let hits = 0;
    for (let step = 0; step <= steps; step += 1) if (near(x1 + ((x2 - x1) * step) / steps, y1 + ((y2 - y1) * step) / steps)) hits += 1;
    return hits / (steps + 1);
  };
  /**
   * 가로 선이 '떠 있는 네모'의 한 변이면 그 네모를 돌려준다. 제목·범례·좌석 수 표의 테두리가 그렇다.
   * 객석 밖에 있고, 네 변이 닫혀 있고, 바깥 둘레에 닿는 선이 없어야 한다 (다른 벽과 이어진 방은 떠 있지 않다)
   */
  const labelBoxOf = (line: MeasuredLine) => {
    const [x1, y, x2] = ends(line);
    let found: { left: number; top: number; right: number; bottom: number } | null = null;
    for (const side of [1, -1]) {
      let gap = 0;
      for (let depth = 1; depth <= pitch * LABEL_BOX_DEPTH[1]; depth += 1) {
        if (beside(x1, y + side * depth) && beside(x2, y + side * depth)) gap = 0;
        else if ((gap += 1) > LINE_GAP) break;
        if (depth < pitch * LABEL_BOX_DEPTH[0] || drawnShare(x1, y + side * depth, x2, y + side * depth) < LABEL_BOX_EDGE_MIN) continue;
        const box = { left: Math.min(x1, x2), right: Math.max(x1, x2), top: Math.min(y, y + side * depth), bottom: Math.max(y, y + side * depth) };
        if (!found || box.bottom - box.top > found.bottom - found.top) found = box;
      }
    }
    if (!found) return null;
    const { left, top, right, bottom } = found;
    if (!(bottom < venue.top || top > venue.bottom || right < venue.left || left > venue.right)) return null;
    const far = Math.ceil(line.thick) + LABEL_BOX_CLEAR;
    let touching = 0;
    for (let x = left - far; x <= right + far; x += 1) touching += Number(at(x, top - far)) + Number(at(x, bottom + far));
    for (let row = top - far; row <= bottom + far; row += 1) touching += Number(at(left - far, row)) + Number(at(right + far, row));
    return touching > 1 ? null : found;
  };

  /** 선 양옆이 다른 그림으로 빽빽한지 (안내문 글자의 획, 무늬) */
  const crowded = (line: MeasuredLine) => {
    const angle = (line.angle * Math.PI) / 180;
    const dx = Math.cos(angle);
    const dy = Math.sin(angle);
    let seen = 0;
    let filled = 0;
    for (let along = -line.length / 2; along <= line.length / 2; along += 2) {
      for (let across = line.thick / 2 + 2; across <= pitch; across += 2) {
        for (const side of [1, -1]) {
          seen += 1;
          if (at(line.x + dx * along - dy * across * side, line.y + dy * along + dx * across * side)) filled += 1;
        }
      }
    }
    return seen > 0 && filled / seen > LINE_CROWD_MAX;
  };

  /** 좌석 열 사이에 낀 선인지: 선의 세 군데 모두 양옆 가까이에 좌석이 있으면 벽이 아니라 좌석 번호·열 표시의 획이다 */
  const amongSeats = (line: MeasuredLine) => {
    const angle = (line.angle * Math.PI) / 180;
    const dx = Math.cos(angle);
    const dy = Math.sin(angle);
    return [-0.25, 0, 0.25].every(share => {
      const x = line.x + dx * line.length * share;
      const y = line.y + dy * line.length * share;
      let above = false;
      let below = false;
      for (const seat of scan.seats) {
        const along = (seat.x * shrink - x) * dx + (seat.y * shrink - y) * dy;
        const across = -(seat.x * shrink - x) * dy + (seat.y * shrink - y) * dx;
        if (Math.abs(along) > pitch || Math.abs(across) > pitch * ROW_SQUEEZE) continue;
        if (across > 0) below = true; else above = true;
        if (above && below) return true;
      }
      return false;
    });
  };

  // ---------- AI가 적은 벽: 그 상자 근처에서 가장 진하게 그려진 곧은 선 ----------
  const walls: Wall[] = [];
  facilities.forEach((facility, index) => {
    if (facility.type !== 'WALL' || facility.curve) return;
    const boxWidth = (facility.box.right - facility.box.left) * image.width * shrink;
    const boxHeight = (facility.box.bottom - facility.box.top) * image.height * shrink;
    const centerX = ((facility.box.left + facility.box.right) / 2) * image.width * shrink;
    const centerY = ((facility.box.top + facility.box.bottom) / 2) * image.height * shrink;
    const length = Math.max(boxWidth, boxHeight);
    if (length < pitch) return;
    const base = (facility.rotation ?? 0) + (boxWidth >= boxHeight ? 0 : 90);
    const slide = Math.ceil(Math.max(pitch * WALL_SLIDE_REACH, Math.min(boxWidth, boxHeight)));
    let best = { score: 0, turnBy: 0, offset: 0 };
    for (let turnBy = -WALL_TURN_REACH; turnBy <= WALL_TURN_REACH; turnBy += 1) {
      const angle = ((base + turnBy) * Math.PI) / 180;
      const dx = Math.cos(angle);
      const dy = Math.sin(angle);
      for (let offset = -slide; offset <= slide; offset += 1) {
        const startX = centerX - dy * offset;
        const startY = centerY + dx * offset;
        let hits = 0;
        for (let along = -length / 2; along <= length / 2; along += 1) if (at(startX + dx * along, startY + dy * along)) hits += 1;
        // 같은 값이면 AI가 적은 자리에 가까운 쪽
        const score = hits / (length + 1) - (Math.abs(offset) / slide + Math.abs(turnBy) / WALL_TURN_REACH) * 0.01;
        if (score > best.score) best = { score, turnBy, offset };
      }
    }
    if (best.score < WALL_INK_MIN) return;
    const degrees = base + best.turnBy;
    const angle = (degrees * Math.PI) / 180;
    const dx = Math.cos(angle);
    const dy = Math.sin(angle);
    let lineX = centerX - dy * best.offset;
    let lineY = centerY + dx * best.offset;
    // 두께: 선에 수직으로 그려진 폭의 가운데값. 선의 가운데도 그 폭의 가운데로 옮긴다
    const widths: number[] = [];
    const middles: number[] = [];
    for (let sample = 1; sample <= 9; sample += 1) {
      const along = -length / 2 + (length * sample) / 10;
      const x = lineX + dx * along;
      const y = lineY + dy * along;
      if (!at(x, y)) continue;
      let up = 0;
      let down = 0;
      while (up < pitch * 2 && at(x - dy * (up + 1), y + dx * (up + 1))) up += 1;
      while (down < pitch * 2 && at(x + dy * (down + 1), y - dx * (down + 1))) down += 1;
      widths.push(up + down + 1);
      middles.push((up - down) / 2);
    }
    if (!widths.length) return;
    const thick = middleOf(widths);
    const middle = middleOf(middles);
    lineX -= dy * middle;
    lineY += dx * middle;
    // 양 끝: 그려진 데까지 늘리고, 안 그려진 끝은 줄인다
    const grow = length * WALL_GROW_SHARE + pitch * WALL_GROW_SEATS;
    const gapMax = pitch * WALL_GAP;
    const drawn = (along: number) => at(lineX + dx * along, lineY + dy * along)
      || at(lineX + dx * along - dy, lineY + dy * along + dx) || at(lineX + dx * along + dy, lineY + dy * along - dx);
    const end = (direction: 1 | -1) => {
      let last = 0;
      let gap = 0;
      for (let along = 0; Math.abs(along) <= length / 2 + grow; along += direction) {
        if (drawn(along)) { last = along; gap = 0; } else if (Math.abs(along) > length / 4 && (gap += 1) > gapMax) break;
      }
      return last;
    };
    const from = end(-1);
    const to = end(1);
    if (to - from < pitch || thick > pitch * LINE_THICK_MAX * 2) return;
    walls.push({
      index, x: lineX + (dx * (from + to)) / 2, y: lineY + (dy * (from + to)) / 2, length: to - from + 1, thick, angle: degrees,
    });
  });

  // ---------- 사진에 그려진 선을 따라 그린다 ----------
  // 가로·세로로 긴 선은 떠 있는 네모(제목·범례·표)를 찾는 데만 쓴다
  const upright = straightLines(ink, width, height, pitch);
  // 떠 있는 네모(제목·범례·표)의 테두리와 그 안의 선은 벽이 아니다
  const labelBoxes = upright.filter(line => line.angle === 0).map(labelBoxOf).filter(box => box !== null);
  const reachBox = pitch * 0.5;
  const inLabelBox = (line: MeasuredLine) => {
    const [x1, y1, x2, y2] = ends(line);
    return labelBoxes.some(box => [[x1, y1], [x2, y2]].every(([x, y]) =>
      x >= box.left - reachBox && x <= box.right + reachBox && y >= box.top - reachBox && y <= box.bottom + reachBox));
  };
  for (let index = walls.length - 1; index >= 0; index -= 1) if (inLabelBox(walls[index]) || inStage(walls[index])) walls.splice(index, 1);
  // 짧은 조각은 큰 그림(객석 테두리)에 딸려 있을 때만 벽이다. 글자·기호의 획은 작은 그림에 딸려 있다
  const traced = tracedLines(ink, width, height, pitch).filter(line => !crowded(line) && !inLabelBox(line) && !inStage(line));
  const measured = traced.filter(line => !line.minor && (line.length >= pitch * LINE_SEATS_MIN || line.wide) && inVenue(line) && !amongSeats(line));
  // 좌석 줄에 바짝 붙은 벽은 좌석을 지울 때 함께 지워져 끊긴다: 끊긴 두 벽 끝 사이가 원래 사진에 그려져 있으면 잇는다
  {
    const full = scan.ink.data;
    const inkedAt = (x: number, y: number) => {
      const column = Math.round(x);
      const row = Math.round(y);
      return column >= 0 && row >= 0 && column < width && row < height && full[row * width + column] === 1;
    };
    const clear = Math.min(scan.side, scan.pitch) * shrink * BRIDGE_SEAT_CLEAR;
    const tips = measured.flatMap((line, index) => {
      const [x1, y1, x2, y2] = ends(line);
      return [{ index, x: x1, y: y1 }, { index, x: x2, y: y2 }];
    });
    const leanOf = (first: number, second: number) => Math.abs((((first - second) % 180) + 270) % 180 - 90);
    const inkedNear = (x: number, y: number) => [-1, 0, 1].some(offY => [-1, 0, 1].some(offX => inkedAt(x + offX, y + offY)));
    /** 두 벽 끝을 잇는 길: 곧은 선부터 양쪽으로 조금씩 휘어 보며 원래 사진의 선을 가장 잘 따라가는 곡선을 고른다 (휜 벽) */
    const pathOf = (a: typeof tips[number], b: typeof tips[number], gap: number) => {
      const steps = Math.max(2, Math.round(gap));
      const normalX = -(b.y - a.y) / gap;
      const normalY = (b.x - a.x) / gap;
      let best: { path: (readonly [number, number])[]; inked: number } | null = null;
      const reach = Math.ceil(gap * BRIDGE_BOW_MAX);
      for (let bow = 0; bow <= reach; bow += 1) {
        for (const side of bow ? [1, -1] : [1]) {
          // 가운데가 bow만큼 벗어나는 2차 곡선
          const bendX = (a.x + b.x) / 2 + normalX * bow * side * 2;
          const bendY = (a.y + b.y) / 2 + normalY * bow * side * 2;
          const path = Array.from({ length: steps + 1 }, (_, step) => {
            const t = step / steps;
            return [
              (1 - t) * (1 - t) * a.x + 2 * t * (1 - t) * bendX + t * t * b.x, (1 - t) * (1 - t) * a.y + 2 * t * (1 - t) * bendY + t * t * b.y,
            ] as const;
          });
          const inked = path.filter(([x, y]) => inkedNear(x, y)).length / path.length;
          if (!best || inked > best.inked) best = { path, inked };
        }
      }
      return best!;
    };
    const walled = measured.map(ends);
    const spans: { from: number; to: number; gap: number; path: (readonly [number, number])[] }[] = [];
    for (let from = 0; from < tips.length; from += 1) {
      for (let to = from + 1; to < tips.length; to += 1) {
        const a = tips[from];
        const b = tips[to];
        if (a.index === b.index) continue;
        const gap = Math.hypot(b.x - a.x, b.y - a.y);
        if (gap < pitch * BRIDGE_GAP_RANGE[0] || gap > pitch * BRIDGE_GAP_RANGE[1]) continue;
        const angle = (Math.atan2(b.y - a.y, b.x - a.x) * 180) / Math.PI;
        if (leanOf(angle, measured[a.index].angle) > BRIDGE_LEAN || leanOf(angle, measured[b.index].angle) > BRIDGE_LEAN) continue;
        const { path, inked } = pathOf(a, b, gap);
        // 이미 잰 벽을 따라가는 길이면 끊긴 자리가 아니다 (벽 위에 덧그리지 않는다)
        const kept = path.filter(([x, y]) => walled.some(([x1, y1, x2, y2]) => {
          const length = Math.hypot(x2 - x1, y2 - y1) || 1;
          const along = ((x - x1) * (x2 - x1) + (y - y1) * (y2 - y1)) / length;
          return along >= 0 && along <= length && Math.abs((x - x1) * (y2 - y1) - (y - y1) * (x2 - x1)) / length <= BRIDGE_WALL_NEAR;
        })).length / path.length;
        if (inked < TRACE_GAP_INK || kept > BRIDGE_KEPT_MAX) continue;
        // 좌석 줄을 타고 가는 길은 벽이 아니다: 좌석 가운데를 지나면 잇지 않는다
        if (path.some(([x, y]) => scan.seats.some(seat => Math.hypot(seat.x * shrink - x, seat.y * shrink - y) < clear))) continue;
        spans.push({ from, to, gap, path });
      }
    }
    spans.sort((first, second) => first.gap - second.gap);
    const used = new Set<number>();
    for (const { from, to, gap, path } of spans) {
      if (used.has(from) || used.has(to)) continue;
      used.add(from).add(to);
      const thick = Math.min(measured[tips[from].index].thick, measured[tips[to].index].thick);
      // 휜 길은 곧은 조각 여러 개로 나눈다
      const pieces = Math.max(1, Math.round(gap / (pitch * BRIDGE_PIECE)));
      for (let piece = 0; piece < pieces; piece += 1) {
        const [x1, y1] = path[Math.round(((path.length - 1) * piece) / pieces)];
        const [x2, y2] = path[Math.round(((path.length - 1) * (piece + 1)) / pieces)];
        measured.push({
          x: (x1 + x2) / 2, y: (y1 + y2) / 2, length: Math.hypot(x2 - x1, y2 - y1), thick,
          angle: (((Math.atan2(y2 - y1, x2 - x1) * 180) / Math.PI) % 180 + 180) % 180, wide: true, minor: false,
        });
      }
    }
  }
  // 객석 밖으로 튀어나온 통로(로비로 나가는 문간)의 선: 벽으로 그리지는 않지만 문의 축은 여기에도 있다
  const porch: Wall[] = traced.filter(line => !measured.includes(line) && !amongSeats(line)).map(line => ({ ...line, index: -1 }));
  // AI가 적은 벽과 같은 선이면 잰 선으로 바꾼다
  const replaced = new Set<number>();
  for (const line of measured) {
    const angle = (line.angle * Math.PI) / 180;
    for (const wall of walls) {
      const lean = Math.abs((((wall.angle - line.angle) % 180) + 270) % 180 - 90);
      if (lean > 4) continue;
      const along = Math.abs((wall.x - line.x) * Math.cos(angle) + (wall.y - line.y) * Math.sin(angle));
      const across = Math.abs(-(wall.x - line.x) * Math.sin(angle) + (wall.y - line.y) * Math.cos(angle));
      const shared = (wall.length + line.length) / 2 - along;
      if (across <= (wall.thick + line.thick) / 2 + 2 && shared >= Math.min(wall.length, line.length) * 0.3) replaced.add(wall.index);
    }
  }
  const extra: Wall[] = measured.map(line => ({ ...line, index: -1 }));
  const kept = [...walls.filter(wall => !replaced.has(wall.index)), ...extra];
  const trusted = extra.length >= MEASURED_WALLS_TRUST;

  // ---------- 문: 벽 위의 한 점을 축으로 벽에서 벌어지는 1/4 원 ----------
  const doors: Door[] = [];
  const minRadius = Math.max(4, Math.round(pitch * DOOR_RADIUS_RANGE[0]));
  const maxRadius = Math.round(pitch * DOOR_RADIUS_RANGE[1]);
  const ARC_FROM = (18 * Math.PI) / 180;
  const ARC_TO = (80 * Math.PI) / 180;
  /** 축에서 from 방향(0°)부터 to 방향(90°)으로 도는 1/4 원이 그려진 정도. 문 기호가 아니면 0 */
  const arcScore = (hingeX: number, hingeY: number, fromX: number, fromY: number, toX: number, toY: number, radius: number) => {
    // 벽에서 떨어진 곳(45°)부터 본다: 여기 그려진 게 없으면 문이 아니다
    const probe = radius * Math.SQRT1_2;
    if (!near(hingeX + probe * (fromX + toX), hingeY + probe * (fromY + toY))) return 0;
    const samples = Math.max(8, Math.round(radius * (ARC_TO - ARC_FROM)));
    let hits = 0;
    let rim = 0;
    for (let sample = 0; sample <= samples; sample += 1) {
      const sweep = ARC_FROM + ((ARC_TO - ARC_FROM) * sample) / samples;
      const spot = (far: number) => [
        hingeX + far * (Math.cos(sweep) * fromX + Math.sin(sweep) * toX), hingeY + far * (Math.cos(sweep) * fromY + Math.sin(sweep) * toY),
      ] as const;
      if (near(...spot(radius))) hits += 1;
      if (at(...spot(radius - DOOR_RIM))) rim += 1;
      if (at(...spot(radius + DOOR_RIM))) rim += 1;
    }
    const score = hits / (samples + 1);
    return score < DOOR_ARC_MIN || rim > (samples + 1) * 2 * DOOR_RIM_INK_MAX ? 0 : score;
  };
  /** 축에서 한 방향으로 반지름만큼 가는 길이 그려진 비율 */
  const inkAlong = (hingeX: number, hingeY: number, wayX: number, wayY: number, radius: number) => {
    let seen = 0;
    let hits = 0;
    for (let far = Math.ceil(radius * 0.3); far <= radius * 0.9; far += 1) {
      seen += 1;
      // 축이 한두 점 어긋나 있어도 옆의 선을 본다
      if ([-2, 0, 2].some(off => near(hingeX + wayX * far - wayY * off, hingeY + wayY * far + wayX * off))) hits += 1;
    }
    return seen ? hits / seen : 0;
  };
  /** 호의 한가운데(45°) */
  const arcMiddle = (door: Door) => [
    door.hingeX + (door.radius * (door.shutX + door.openX)) * Math.SQRT1_2, door.hingeY + (door.radius * (door.shutY + door.openY)) * Math.SQRT1_2,
  ] as const;
  // 같은 문: 닫힌 자리가 겹치거나, 같은 호를 다른 축에서 본 것
  const apart = (door: Door) => !doors.some((other) => {
    const reach = Math.max(other.radius, door.radius);
    const [x, y] = arcMiddle(door);
    const [otherX, otherY] = arcMiddle(other);
    return Math.hypot(other.x - door.x, other.y - door.y) < reach * 0.75 || Math.hypot(otherX - x, otherY - y) < reach * DOOR_SAME_ARC;
  });
  const found: Door[] = [];
  const hosts = [...kept.map(wall => ({ wall, loose: false })), ...porch.map(wall => ({ wall, loose: true }))];
  for (const { wall, loose } of hosts) {
    // 꺾인 턱 같은 짧은 조각에서는 문을 찾지 않는다 (모서리를 문 기호로 잘못 본다)
    if (wall.length < pitch * DOOR_WALL_MIN) continue;
    const angle = (wall.angle * Math.PI) / 180;
    const dx = Math.cos(angle);
    const dy = Math.sin(angle);
    // 축은 벽의 가운데가 아니라 가장자리에 있을 수 있다 (굵은 벽, 두 줄로 그린 벽)
    const edge = wall.thick >= DOOR_EDGE_THICK ? Math.ceil(wall.thick / 2) + 1 : 1;
    // 호는 한 점 어긋난 것까지 그려진 것으로 보므로 축은 두 점 간격으로 훑어도 놓치지 않는다
    for (let along = -wall.length / 2 - wall.thick; along <= wall.length / 2 + wall.thick; along += 2) {
      for (let across = -edge; across <= edge; across += edge > 1 ? 2 : 1) {
        const hingeX = wall.x + dx * along - dy * across;
        const hingeY = wall.y + dy * along + dx * across;
        for (const way of [1, -1]) {
          for (const side of [1, -1]) {
            const [fromX, fromY, toX, toY] = [way * dx, way * dy, -side * dy, side * dx];
            for (let radius = minRadius; radius <= maxRadius; radius += 1) {
              const score = arcScore(hingeX, hingeY, fromX, fromY, toX, toY, radius);
              if (!score) continue;
              // 문이 닫히는 쪽: 보통은 벽을 따라 닫힌다. 벽 쪽이 그려져 있고 수직인 쪽이 비어 있으면 벽을 가로질러 닫힌다
              // 좌석 바로 옆의 작은 호는 좌석 테두리 자국이다
              const middleX = Math.round(hingeX + radius * (fromX + toX) * Math.SQRT1_2);
              const middleY = Math.round(hingeY + radius * (fromY + toY) * Math.SQRT1_2);
              if (middleX >= 0 && middleY >= 0 && middleX < width && middleY < height && zone[middleY * width + middleX]) continue;
              const leaf = inkAlong(hingeX, hingeY, toX, toY, radius);
              const jamb = inkAlong(hingeX, hingeY, fromX, fromY, radius);
              // 호만 있고 축에서 뻗은 선(문짝이나 벽)이 없으면 문 기호가 아니다
              if (leaf < DOOR_JAMB_INK_MIN && jamb < DOOR_JAMB_INK_MIN) continue;
              const crosswise = leaf < DOOR_LEAF_INK_MAX && jamb >= DOOR_JAMB_INK_MIN;
              const [shutX, shutY, openX, openY] = crosswise ? [toX, toY, fromX, fromY] : [fromX, fromY, toX, toY];
              found.push({
                x: hingeX + (shutX * radius) / 2, y: hingeY + (shutY * radius) / 2, radius, thick: wall.thick, score,
                angle: crosswise ? (wall.angle + 90) % 180 : wall.angle, hingeX, hingeY, shutX, shutY, openX, openY, crosswise, backing: leaf + jamb, loose,
              });
            }
          }
        }
      }
    }
  }
  // 같은 문이 한두 점 차이로, 또 이웃한 벽에서 여러 번 잡힌다: 점수가 높은 것부터 남기고 겹치는 것은 버린다
  found.sort((a, b) => b.score - a.score || b.backing - a.backing || b.radius - a.radius);
  for (const door of found) if (!door.loose && apart(door)) doors.push(door);
  /** 두 문짝이 마주 보고 닫히는가: 닫히는 방향이 반대이고 닫힌 끝이 맞닿는다 */
  const facing = (door: Door, other: Door) => other !== door
    && other.shutX * door.shutX + other.shutY * door.shutY < -Math.cos((DOOR_PAIR_LEAN * Math.PI) / 180)
    && Math.hypot(
      other.hingeX + other.shutX * other.radius - door.hingeX - door.shutX * door.radius,
      other.hingeY + other.shutY * other.radius - door.hingeY - door.shutY * door.radius,
    ) <= ((other.radius + door.radius) / 2) * DOOR_PAIR_REACH;
  /** 양문의 맞은편 짝: 닫힌 문 끝 너머에 축을 두고 마주 보는 1/4 원. 맞은편 축이 벽으로 잡히지 않은 자리에 있어도 찾는다 */
  const mirrorOf = (door: Door): Door | null => {
    let partner: Door | null = null;
    const slack = Math.max(2, Math.round(door.radius * DOOR_PAIR_RADIUS));
    for (let radius = Math.max(minRadius, door.radius - slack); radius <= door.radius + slack; radius += 1) {
      for (let slip = -2; slip <= 2; slip += 1) {
        const hingeX = door.hingeX + door.shutX * (door.radius + radius + slip);
        const hingeY = door.hingeY + door.shutY * (door.radius + radius + slip);
        const score = door.crosswise
          ? arcScore(hingeX, hingeY, door.openX, door.openY, -door.shutX, -door.shutY, radius)
          : arcScore(hingeX, hingeY, -door.shutX, -door.shutY, door.openX, door.openY, radius);
        if (!score || (partner && partner.score >= score)) continue;
        partner = {
          ...door, x: hingeX - (door.shutX * radius) / 2, y: hingeY - (door.shutY * radius) / 2, radius, score,
          hingeX, hingeY, shutX: -door.shutX, shutY: -door.shutY,
        };
      }
    }
    return partner;
  };
  for (const door of [...doors]) {
    if (doors.some(other => facing(door, other))) continue;
    const partner = mirrorOf(door);
    if (partner && apart(partner)) doors.push(partner);
  }
  // 한 도면의 문 기호는 크기가 비슷하다: 다른 문보다 훨씬 작은 호는 글자 획이나 좌석 자국이다
  if (doors.length >= DOOR_SIZE_DOORS_MIN) {
    const usual = middleOf(doors.map(door => door.radius));
    for (let index = doors.length - 1; index >= 0; index -= 1) if (doors[index].radius < usual * DOOR_SMALL_SHARE) doors.splice(index, 1);
  }
  // 벽이 아닌 선(문간의 짧은 조각)에는 문처럼 보이는 호가 많다. 벽에서 찾은 문과 크기가 비슷하고,
  // 마주 보는 짝이 있는 양문일 때만 받는다
  if (doors.length) {
    const usual = middleOf(doors.map(door => door.radius));
    for (const door of found) {
      if (!door.loose || door.score < DOOR_LOOSE_ARC_MIN || Math.abs(door.radius - usual) > usual * DOOR_LOOSE_SIZE || !apart(door)) continue;
      // 이미 찾은 문의 호 안쪽에 축이 있으면 이웃한 문들의 호를 엮어 본 것이다
      if (doors.some((other) => { const [x, y] = arcMiddle(other); return Math.hypot(x - door.hingeX, y - door.hingeY) < other.radius; })) continue;
      if (doors.some(other => facing(door, other))) { doors.push(door); continue; }
      const partner = mirrorOf(door);
      if (partner && apart(partner)) doors.push(door, partner);
    }
  }
  // 축과 반지름을 다듬는다: 한 점 어긋난 것까지 받아 준 탓에 축이 몇 점씩 밀려 있다. 호가 그려진 점을 가장 많이 지나는 자리로 옮긴다
  const exactArc = (hingeX: number, hingeY: number, door: Door, radius: number) => {
    const samples = Math.max(8, Math.round(radius * 1.4));
    let hits = 0;
    for (let sample = 0; sample <= samples; sample += 1) {
      const sweep = ((5 + (80 * sample) / samples) * Math.PI) / 180;
      if (at(
        hingeX + radius * (Math.cos(sweep) * door.shutX + Math.sin(sweep) * door.openX),
        hingeY + radius * (Math.cos(sweep) * door.shutY + Math.sin(sweep) * door.openY),
      )) hits += 1;
    }
    return hits / (samples + 1);
  };
  doors.forEach((door, index) => {
    const slack = Math.max(2, Math.round(door.radius * DOOR_REFINE));
    let best = { hingeX: door.hingeX, hingeY: door.hingeY, radius: door.radius, value: exactArc(door.hingeX, door.hingeY, door, door.radius) };
    for (let radius = Math.max(minRadius, door.radius - slack); radius <= door.radius + slack; radius += 1) {
      for (let shut = -slack; shut <= slack; shut += 1) {
        for (let open = -2; open <= 2; open += 1) {
          const hingeX = door.hingeX + door.shutX * shut + door.openX * open;
          const hingeY = door.hingeY + door.shutY * shut + door.openY * open;
          // 같은 값이면 덜 옮긴 쪽
          const value = exactArc(hingeX, hingeY, door, radius) - (Math.abs(radius - door.radius) + Math.abs(shut) + Math.abs(open)) * 0.001;
          if (value > best.value) best = { hingeX, hingeY, radius, value };
        }
      }
    }
    doors[index] = {
      ...door, hingeX: best.hingeX, hingeY: best.hingeY, radius: best.radius,
      x: best.hingeX + (door.shutX * best.radius) / 2, y: best.hingeY + (door.shutY * best.radius) / 2,
    };
  });
  // 마주 보고 닫히는 두 짝(양문)은 문 하나로 합친다: 닫힌 문 끝이 서로 맞닿는다
  const merged: Door[] = [];
  const paired = new Set<Door>();
  for (const door of doors) {
    if (paired.has(door)) continue;
    const pair = doors.find(other => !paired.has(other) && facing(door, other));
    if (!pair) { merged.push({ ...door }); continue; }
    paired.add(door).add(pair);
    merged.push({
      ...door, x: (door.hingeX + pair.hingeX) / 2, y: (door.hingeY + pair.hingeY) / 2,
      radius: Math.hypot(pair.hingeX - door.hingeX, pair.hingeY - door.hingeY),
    });
  }

  // ---------- 고친 시설 목록 ----------
  const toImage = (line: MeasuredLine): MeasuredLine => ({
    x: line.x / shrink, y: line.y / shrink, length: line.length / shrink, thick: line.thick / shrink, angle: line.angle,
  });
  const noBox = { left: 0, top: 0, right: 0, bottom: 0 };
  const wallAt = new Map(walls.map(wall => [wall.index, wall]));
  const claimed = new Set<Door>();
  const result: Facility[] = [];
  const doorLine = (door: Door) => toImage({ x: door.x, y: door.y, length: Math.min(door.radius, pitch * DOOR_LENGTH_MAX), thick: Math.max(door.thick, pitch * DOOR_THICK), angle: door.angle });
  facilities.forEach((facility, index) => {
    if (facility.type === 'WALL') {
      const wall = wallAt.get(index);
      // 가로·세로·비스듬한 선으로 다시 잰 벽은 아래에서 그 선으로 넣는다.
      // 선에 맞추지 못한 벽(휜 벽·어림한 벽)은, 사진에서 잰 벽이 충분하면 그쪽을 믿고 뺀다
      if (wall && !replaced.has(index)) result.push({ ...facility, rotation: 0, curve: 0, line: toImage(wall) });
      else if (!wall && !trusted) result.push(facility);
      return;
    }
    if (!DOOR_TYPES.includes(facility.type)) {
      result.push(facility);
      return;
    }
    // AI가 읽은 입구·출구: 그 근처의 문 기호 자리로 옮긴다. 이름과 종류는 AI가 읽은 것을 따른다
    const centerX = ((facility.box.left + facility.box.right) / 2) * image.width * shrink;
    const centerY = ((facility.box.top + facility.box.bottom) / 2) * image.height * shrink;
    const boxWidth = (facility.box.right - facility.box.left) * image.width * shrink;
    const boxHeight = (facility.box.bottom - facility.box.top) * image.height * shrink;
    const reach = Math.hypot(boxWidth, boxHeight) / 2 + pitch * 2;
    const close = merged.filter(door => !claimed.has(door) && Math.hypot(door.x - centerX, door.y - centerY) <= reach);
    if (close.length) {
      for (const door of close) {
        claimed.add(door);
        result.push({ type: facility.type, name: facility.name, box: facility.box, line: doorLine(door) });
      }
      return;
    }
    // 문을 기호로 그린 도면인데 이 자리에는 기호가 없다: AI가 방이나 글자를 입구로 잘못 읽은 것으로 보고 뺀다
    if (merged.length >= DOOR_SYMBOLS_MIN) return;
    // 문 기호(1/4 원)가 없는 도면: 가까운 벽이 있으면 그 벽 위로 옮긴다
    let onWall: MeasuredLine | null = null;
    let least = reach;
    for (const wall of kept) {
      const angle = (wall.angle * Math.PI) / 180;
      const along = Math.max(-wall.length / 2, Math.min(wall.length / 2, (centerX - wall.x) * Math.cos(angle) + (centerY - wall.y) * Math.sin(angle)));
      const footX = wall.x + Math.cos(angle) * along;
      const footY = wall.y + Math.sin(angle) * along;
      const far = Math.hypot(centerX - footX, centerY - footY);
      if (far < least) {
        least = far;
        const size = Math.max(boxWidth, boxHeight);
        onWall = toImage({ x: footX, y: footY, length: Math.max(pitch, Math.min(size, pitch * DOOR_RADIUS_RANGE[1])), thick: Math.max(wall.thick, pitch * DOOR_THICK), angle: wall.angle });
      }
    }
    result.push(onWall ? { ...facility, rotation: 0, curve: 0, line: onWall } : facility);
  });
  for (const line of extra) result.push({ type: 'WALL', name: FACILITY_LABELS.WALL, box: noBox, line: toImage(line) });
  // AI가 놓친 문
  for (const door of merged) {
    if (!claimed.has(door)) result.push({ type: 'ENTRANCE', name: FACILITY_LABELS.ENTRANCE, box: noBox, line: doorLine(door) });
  }
  return { facilities: result, stage: measuredStage, walls: kept.length, doors: merged.length };
}
