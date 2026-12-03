// [T-02] 배치도 사진에서 벽 선과 문 기호를 계산으로 잰다 (AI를 쓰지 않는다).
// 길고 가늘게 그려진 곧은 선을 벽으로 보고(휜 벽은 짧은 곧은 조각 여러 개로), 벽에 붙은 문 기호(1/4 원)를 찾아 입구를 그 자리에 놓는다.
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
/** 곧게 그려진 선을 벽으로 보는 기준: 가로·세로 선의 길이(좌석 간격의 배수), 비스듬한 선·휜 벽 조각의 길이, 두께 한도, 이만큼(px) 끊겨도 이어진 선 */
const LINE_SEATS_MIN = 5;
const SLANT_SEATS_MIN = 3;
const LINE_THICK_MAX = 0.7;
const LINE_GAP = 2;
/** 좌석을 지울 때 좌석 가운데에서 지우는 범위 (좌석 크기의 배수). 너무 넓으면 좌석 바로 옆의 벽까지 지워진다 */
const SEAT_ERASE_SHARE = 0.6;
/** 사진에서 찾는 벽의 최대 개수 (가로·세로, 비스듬한 선 각각) */
const LINE_COUNT_MAX = 120;
/** 비스듬한 선을 찾을 때 살펴보는 후보 수와, 그려진 점이 이보다 많으면(사진·그림이 섞인 배치도) 찾지 않는다 */
const SLANT_TRIES_MAX = 400;
const SLANT_POINTS_MAX = 400_000;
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
/** 문 기호(1/4 원)의 반지름 범위 (좌석 간격의 배수) */
const DOOR_RADIUS_RANGE = [0.9, 4] as const;
/** 원호 위의 점 가운데 이만큼은 그려져 있어야 문으로 본다 */
const DOOR_ARC_MIN = 0.88;
/** 문 기호가 이만큼은 있어야 '문을 기호로 그린 도면'으로 보고, 기호 없는 자리의 AI 입구를 뺀다 */
const DOOR_SYMBOLS_MIN = 2;
/** 두 문의 가운데 사이가 (두 반지름의 합)의 이 배수 안이면 양문 한 짝으로 본다 */
const DOOR_PAIR_REACH = 1.1;
/** 입구로 그릴 띠의 두께 (좌석 간격의 배수) */
const DOOR_THICK = 0.5;

const DOOR_TYPES: readonly Facility['type'][] = ['ENTRANCE', 'EXIT'];

/** index: AI가 읽은 시설 목록에서의 자리. 사진에서 새로 찾은 벽은 -1 */
interface Wall extends MeasuredLine { index: number }
interface Door { x: number; y: number; radius: number; angle: number; thick: number; score: number }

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

/**
 * 비스듬하게 그려진 곧은 선. 휜 벽은 짧은 곧은 조각 여러 개로 나온다.
 * 모든 점이 '자기를 지나는 직선'에 표를 던져(허프 변환) 표가 가장 많은 직선부터 그 위의 이어진 구간을 선으로 뽑고, 뽑은 점은 지운다.
 * @param ink 가로·세로 선을 지운 점들. 찾은 선을 지우면서 바뀐다
 */
function slantedLines(ink: Uint8Array, width: number, height: number, pitch: number): MeasuredLine[] {
  let count = 0;
  for (let at = 0; at < ink.length; at += 1) count += ink[at];
  if (!count || count > SLANT_POINTS_MAX) return [];
  const reach = Math.ceil(Math.hypot(width, height));
  const bins = reach * 2 + 1;
  const cos = new Float64Array(180);
  const sin = new Float64Array(180);
  for (let turn = 0; turn < 180; turn += 1) {
    cos[turn] = Math.cos((turn * Math.PI) / 180);
    sin[turn] = Math.sin((turn * Math.PI) / 180);
  }
  const votes = new Int32Array(180 * bins);
  const vote = (x: number, y: number, by: number) => {
    for (let turn = 0; turn < 180; turn += 1) votes[turn * bins + Math.round(x * cos[turn] + y * sin[turn]) + reach] += by;
  };
  for (let y = 0; y < height; y += 1) for (let x = 0; x < width; x += 1) if (ink[y * width + x]) vote(x, y, 1);
  const at = (x: number, y: number) => {
    const column = Math.round(x);
    const row = Math.round(y);
    return column >= 0 && row >= 0 && column < width && row < height && ink[row * width + column] === 1;
  };
  const minLength = pitch * SLANT_SEATS_MIN;
  const lines: MeasuredLine[] = [];
  for (let tries = 0; tries < SLANT_TRIES_MAX && lines.length < LINE_COUNT_MAX; tries += 1) {
    let top = 0;
    for (let cell = 1; cell < votes.length; cell += 1) if (votes[cell] > votes[top]) top = cell;
    if (votes[top] < minLength * 0.8) break;
    const turn = Math.floor(top / bins);
    const offset = (top % bins) - reach;
    // 직선: 법선 (cos, sin)으로 offset만큼 떨어져 있고, (-sin, cos) 방향으로 뻗는다
    const normalX = cos[turn];
    const normalY = sin[turn];
    const baseX = offset * normalX;
    const baseY = offset * normalY;
    const drawn = (along: number) => {
      const x = baseX - normalY * along;
      const y = baseY + normalX * along;
      return at(x, y) || at(x + normalX, y + normalY) || at(x - normalX, y - normalY);
    };
    let from = 0;
    let to = -1;
    let start = NaN;
    let last = NaN;
    for (let along = -reach; along <= reach + LINE_GAP + 1; along += 1) {
      if (along <= reach && drawn(along)) {
        if (Number.isNaN(start)) start = along;
        last = along;
      } else if (!Number.isNaN(start) && along - last > LINE_GAP) {
        if (last - start > to - from) { from = start; to = last; }
        start = NaN;
      }
    }
    if (to - from + 1 < minLength) {
      votes[top] = 0;
      continue;
    }
    // 두께와 선의 가운데
    const widths: number[] = [];
    const middles: number[] = [];
    for (let sample = 1; sample <= 9; sample += 1) {
      const along = from + ((to - from) * sample) / 10;
      const x = baseX - normalY * along;
      const y = baseY + normalX * along;
      let up = 0;
      let down = 0;
      while (up < pitch && at(x + normalX * (up + 1), y + normalY * (up + 1))) up += 1;
      while (down < pitch && at(x - normalX * (down + 1), y - normalY * (down + 1))) down += 1;
      widths.push(up + down + 1);
      middles.push((up - down) / 2);
    }
    const thick = middleOf(widths);
    const middle = middleOf(middles);
    // 뽑은 선의 점은 지우고 표도 거둔다 (같은 선을 다시 뽑지 않게)
    const half = Math.ceil(thick / 2) + 1.5;
    for (let along = from - 1; along <= to + 1; along += 0.5) {
      for (let across = middle - half; across <= middle + half; across += 0.5) {
        const column = Math.round(baseX - normalY * along + normalX * across);
        const row = Math.round(baseY + normalX * along + normalY * across);
        if (column < 0 || row < 0 || column >= width || row >= height || !ink[row * width + column]) continue;
        ink[row * width + column] = 0;
        vote(column, row, -1);
      }
    }
    votes[top] = 0;
    if (thick > pitch * LINE_THICK_MAX) continue;
    const center = (from + to) / 2;
    lines.push({
      x: baseX - normalY * center + normalX * middle, y: baseY + normalX * center + normalY * middle,
      length: to - from + 1, thick, angle: turn + 90,
    });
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
  for (const seat of scan.seats) {
    const seatX = Math.round(seat.x * shrink);
    const seatY = Math.round(seat.y * shrink);
    for (let y = Math.max(0, seatY - half); y <= Math.min(height - 1, seatY + half); y += 1) {
      for (let x = Math.max(0, seatX - half); x <= Math.min(width - 1, seatX + half); x += 1) ink[y * width + x] = 0;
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
    const seatsBelow = best !== null && (venue.top + venue.bottom) / 2 > best.bottom;
    if (best && seatsBelow && best.right - best.left >= (stageArea.right - stageArea.left) * STAGE_SPAN_MIN) {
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

  // ---------- 사진에 그려진 선: 가로·세로 선, 그다음 비스듬한 선 ----------
  const upright = straightLines(ink, width, height, pitch);
  const rest = ink.slice();
  for (const line of upright) {
    const [x1, y1, x2, y2] = ends(line);
    const pad = Math.ceil(line.thick / 2) + 1;
    for (let y = Math.max(0, Math.floor(Math.min(y1, y2)) - pad); y <= Math.min(height - 1, Math.ceil(Math.max(y1, y2)) + pad); y += 1) {
      for (let x = Math.max(0, Math.floor(Math.min(x1, x2)) - pad); x <= Math.min(width - 1, Math.ceil(Math.max(x1, x2)) + pad); x += 1) rest[y * width + x] = 0;
    }
  }
  // 떠 있는 네모(제목·범례·표)의 테두리와 그 안의 선은 벽이 아니다
  const labelBoxes = upright.filter(line => line.angle === 0).map(labelBoxOf).filter(box => box !== null);
  const reachBox = pitch * 0.5;
  const inLabelBox = (line: MeasuredLine) => {
    const [x1, y1, x2, y2] = ends(line);
    return labelBoxes.some(box => [[x1, y1], [x2, y2]].every(([x, y]) =>
      x >= box.left - reachBox && x <= box.right + reachBox && y >= box.top - reachBox && y <= box.bottom + reachBox));
  };
  for (let index = walls.length - 1; index >= 0; index -= 1) if (inLabelBox(walls[index]) || inStage(walls[index])) walls.splice(index, 1);
  const found = [...upright, ...slantedLines(rest, width, height, pitch)]
    .filter(line => inVenue(line) && !crowded(line) && !amongSeats(line) && !inLabelBox(line) && !inStage(line));
  // 짧은 선은 큰 그림(객석 테두리)에 이어져 있을 때만 벽이다. 글자·기호의 획은 작은 그림에 딸려 있다
  const reachWide = pitch * LINE_DRAWING_MIN;
  const inWideDrawing = (line: MeasuredLine) => {
    let seed = -1;
    for (let dy = -3; dy <= 3 && seed < 0; dy += 1) {
      for (let dx = -3; dx <= 3 && seed < 0; dx += 1) if (at(line.x + dx, line.y + dy)) seed = Math.round(line.y + dy) * width + Math.round(line.x + dx);
    }
    if (seed < 0) return false;
    const seen = new Set<number>([seed]);
    const stack = [seed];
    let left = width;
    let right = 0;
    let top = height;
    let bottom = 0;
    while (stack.length) {
      const spot = stack.pop()!;
      const x = spot % width;
      const y = (spot - x) / width;
      left = Math.min(left, x); right = Math.max(right, x);
      top = Math.min(top, y); bottom = Math.max(bottom, y);
      if (right - left >= reachWide && bottom - top >= reachWide) return true;
      // 가는 선은 줄인 사진에서 한 점씩 끊겨 보이므로 한 점 건너까지 이어진 것으로 본다
      for (let dy = -2; dy <= 2; dy += 1) {
        for (let dx = -2; dx <= 2; dx += 1) {
          const nextX = x + dx;
          const nextY = y + dy;
          if (nextX < 0 || nextY < 0 || nextX >= width || nextY >= height) continue;
          const next = nextY * width + nextX;
          if (ink[next] && !seen.has(next)) { seen.add(next); stack.push(next); }
        }
      }
    }
    return false;
  };
  const measured = found.filter(line => line.length >= pitch * LINE_SEATS_MIN || inWideDrawing(line));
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
  for (const wall of kept) {
    const angle = (wall.angle * Math.PI) / 180;
    const dx = Math.cos(angle);
    const dy = Math.sin(angle);
    const found: Door[] = [];
    for (let along = -wall.length / 2 - wall.thick; along <= wall.length / 2 + wall.thick; along += 1) {
      const hingeX = wall.x + dx * along;
      const hingeY = wall.y + dy * along;
      for (const way of [1, -1]) {
        for (const side of [1, -1]) {
          for (let radius = minRadius; radius <= maxRadius; radius += 1) {
            // 벽에서 떨어진 곳(45°)부터 본다: 여기 그려진 게 없으면 문이 아니다
            const probe = radius * Math.SQRT1_2;
            if (!near(hingeX + probe * (way * dx - side * dy), hingeY + probe * (way * dy + side * dx))) continue;
            const samples = Math.max(8, Math.round(radius * (ARC_TO - ARC_FROM)));
            let hits = 0;
            let rim = 0;
            for (let sample = 0; sample <= samples; sample += 1) {
              const sweep = ARC_FROM + ((ARC_TO - ARC_FROM) * sample) / samples;
              const alongWall = Math.cos(sweep) * way;
              const away = Math.sin(sweep) * side;
              const spot = (far: number) => [hingeX + far * (alongWall * dx - away * dy), hingeY + far * (alongWall * dy + away * dx)] as const;
              if (near(...spot(radius))) hits += 1;
              if (at(...spot(radius - DOOR_RIM))) rim += 1;
              if (at(...spot(radius + DOOR_RIM))) rim += 1;
            }
            const score = hits / (samples + 1);
            if (score < DOOR_ARC_MIN || rim > (samples + 1) * 2 * DOOR_RIM_INK_MAX) continue;
            // 문이 열리는 자리(벽 위, 축에서 반지름만큼)가 입구다
            found.push({ x: hingeX + (dx * way * radius) / 2, y: hingeY + (dy * way * radius) / 2, radius, angle: wall.angle, thick: wall.thick, score });
          }
        }
      }
    }
    // 같은 문이 한두 점 차이로 여러 번 잡힌다: 점수가 높은 것부터 남기고 겹치는 것은 버린다
    found.sort((a, b) => b.score - a.score || b.radius - a.radius);
    for (const door of found) {
      if (!doors.some(other => Math.hypot(other.x - door.x, other.y - door.y) < Math.max(other.radius, door.radius) * 0.75)) doors.push(door);
    }
  }
  // 나란히 붙은 두 짝(양문)은 문 하나로 합친다
  const merged: Door[] = [];
  for (const door of doors) {
    const pair = merged.find(other => Math.abs(other.angle - door.angle) < 1
      && Math.hypot(other.x - door.x, other.y - door.y) <= (other.radius + door.radius) * DOOR_PAIR_REACH);
    if (pair) {
      const span = Math.hypot(pair.x - door.x, pair.y - door.y) + (pair.radius + door.radius) / 2;
      pair.x = (pair.x + door.x) / 2;
      pair.y = (pair.y + door.y) / 2;
      pair.radius = span;
    } else merged.push({ ...door });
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
