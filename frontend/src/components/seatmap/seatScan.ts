// [T-02] 배치도 사진에서 좌석 네모를 계산으로 찾는다 (AI를 쓰지 않는다).
// 바탕색과 다른 작은 덩어리 가운데 크기가 가장 흔한 것을 좌석으로 본다. 같은 그림이면 언제나 같은 값이 나온다.
// AI는 구역 이름·등급·무대처럼 글자와 뜻을 읽는 데만 쓰고, 좌석 수·열 구성·기울기는 여기서 구한다.
import { SECTION_MAX_ROW_SEATS, SECTION_MAX_ROWS, type AnalysisBox, type AnalysisSection, type ImageSize } from './model';

/** 사진에서 찾은 좌석 하나의 가운데 (사진 픽셀) */
export interface FoundSeat { x: number; y: number }

export interface SeatScan {
  seats: FoundSeat[];
  /** 좌석 네모 한 변의 크기 (사진 픽셀) */
  side: number;
  /** 이웃한 좌석 가운데 사이의 거리 */
  pitch: number;
  /** 서로 붙어 있는 좌석 덩어리. 통로가 덩어리를 가른다 */
  blocks: FoundSeat[][];
  /** 그려진 점(1)과 바탕(0). 사진을 shrink배로 줄인 width×height 크기. 벽·문을 잴 때 쓴다 */
  ink: { data: Uint8Array; width: number; height: number; shrink: number };
}

/** 구역 하나에 대해 사진에서 계산한 값 */
export interface SectionSeats {
  seats: FoundSeat[];
  /** 무대에 가까운 열부터, 열마다 좌석 수 */
  rowSeats: number[];
  rotation: number;
  box: AnalysisBox;
  /** 열이 깔끔하게 갈리지 않아 좌석 수는 맞아도 열 구성은 어림한 경우 */
  roughRows: boolean;
  /**
   * 좌석을 격자에 맞췄을 때만 있다. 이때 rowSeats는 열마다 격자 폭이고, holes는 그 가운데 좌석이 없는 자리
   * [열, 왼쪽부터 몇 번째] (0부터), rowPitch·seatPitch는 열 간격·좌석 간격 (사진 전체의 좌석 간격 = 1)
   */
  holes?: [number, number][];
  rowPitch?: number;
  seatPitch?: number;
  /** 빈자리로 보였지만 사진에 그려져 있어 좌석으로 채운 수 (워터마크·표시에 가려진 좌석) */
  covered?: number;
  /** 열마다 옆으로 어긋난 정도 (좌석 수 단위, 무대를 위로 놓았을 때 오른쪽이 +). rowSeats와 길이가 같다 */
  rowShifts?: number[];
  /** 열이 무대를 감싸며 휜 구역에만 있다: 가장 긴 열이 휘는 각도 (도). 뒤쪽 열도 좌석 간격은 같다 */
  curve?: number;
}

/** 이보다 큰 사진은 줄여서 본다 (긴 변, px) */
const SCAN_MAX_SIDE = 3000;
/** 바탕색과 이만큼 달라야 그려진 것으로 본다 (색 채널 0~255) */
const INK_GAP = 20;
/** 덩어리 속 구멍(좌석 안 번호)은 사진 넓이의 이 비율보다 작을 때만 메운다 */
const HOLE_SHARE = 0.0002;
/** 좌석 본래 색에서 (바탕색까지 거리의) 이 비율 안에 드는 점만 좌석으로 보는 단계들. 작을수록 좌석 사이 틈이 잘 빠진다 */
const FIRM_SHARES = [0.45, 0.3] as const;
/** 좌석으로 볼 덩어리의 가로세로 비율과 채움 정도 (45° 기운 네모는 테두리 상자의 절반만 채운다) */
const SEAT_ASPECT_MAX = 1.8;
const SEAT_FILL_MIN = 0.45;
/** 가로세로로 붙은 좌석 덩어리로 보려면 테두리 상자를 이만큼은 채워야 한다 */
const JOINED_FILL_MIN = 0.6;
/** 가장 흔한 크기에서 이 비율 안에 들어야 좌석이다 */
const SEAT_SIZE_RANGE = [0.65, 1.45] as const;
/** 좌석이 이보다 작게 찍혔으면(px) 하나씩 가려내기 어렵다 */
export const SEAT_SIDE_MIN = 4;
/** 좌석이 이보다 작게 찍혔으면(px) 사진을 키워서도 찾아본다: 키우는 배수들과, 키운 쪽을 쓰려면 좌석이 이 배수보다 많이 나와야 한다 */
const SEAT_SIDE_SMALL = 9;
const SCAN_ZOOMS = [2, 3] as const;
const SCAN_ZOOM_GAIN = 1.03;
/** 좌석이 이만큼은 있어야 배치도로 본다 */
const SEAT_COUNT_MIN = 20;
/** 붙은 덩어리의 색이 좌석 색과 이 안으로 같아야 좌석으로 본다 (색 채널 0~255) */
const SEAT_COLOR_GAP = 24;
/** 붙어 찍힌 좌석을 한 방향으로 몇 개까지 갈라 보는지 */
const JOINED_MAX = 4;
/** 좌석 사이가 좌석 간격의 이 배수 안이면 같은 덩어리 */
const BLOCK_REACH = 1.7;
/** 이보다 작은 덩어리는 좌석이 아니라 글자·기호로 본다 */
const BLOCK_SEATS_MIN = 4;
/** 같은 열이 통로 건너로 이어질 때, 통로 폭을 좌석 간격의 몇 배까지 보는지 */
const AISLE_REACH = 6;
/** 격자 칸 가운데 이만큼은 좌석이 있어야 격자로 본다 */
const LATTICE_FILL_MIN = 0.4;
/** 간격이 사진 전체의 좌석 간격과 이 비율 안으로 같으면 1로 본다 */
const PITCH_SNAP = 0.06;
/** 다른 방법으로 찾은 좌석을 보탤 때, 이미 찾은 좌석과의 거리 범위 (좌석 간격의 배수) */
const EXTRA_SEAT_REACH = [0.75, 1.5] as const;
/** 한 열로 묶인 좌석의 깊이가 열 간격의 이 비율만큼 벌어지면 두 열이 붙은 것으로 본다 */
const ROW_THICK_SHARE = 0.75;
/** 좌석의 이만큼이 반듯한 열에 있으면 반듯한 구역으로 본다 */
const FLAT_SEATS_SHARE = 0.85;
/** 휜 열로 보려면 가장 긴 열이 좌석 간격의 이 배수만큼은 휘어 들어가야 한다 */
const ARC_SAG_MIN = 0.5;
/** 앞 열에 열 간격의 이 비율보다 가까이 붙은 줄은 새 열로 치지 않는다 (큰 덩어리를 잘못 갈라 생긴 줄) */
const ROW_FOLD_SHARE = 0.5;
/** 격자의 빈자리가 이만큼 그려져 있으면 가려진 좌석으로 본다 (워터마크·표시에 덮여 못 찾은 좌석) */
const HOLE_COVERED_MIN = 0.6;
/** 가려진 좌석을 채우려면: 열 간격이 좌석 크기의 이 배수는 되고, 열 사이가 그려진 비율이 이보다 낮아야 한다 (구역 바탕이 칠해진 그림은 빈자리와 좌석을 가릴 수 없다) */
const HOLE_ROW_GAP_MIN = 1.5;
const HOLE_PANEL_MAX = 0.3;
/** 휜 열로 보려면 원의 반지름이 좌석 간격의 이 배수보다 작아야 한다 (더 크면 곧은 열) */
const ARC_RADIUS_MAX = 150;
/** 원을 맞출 때 쓰는 열의 최소 좌석 수 */
const ARC_ROW_SEATS_MIN = 5;
const FRONT_TURN = { TOP: 0, RIGHT: 90, BOTTOM: 180, LEFT: -90 } as const;

/** 사진을 눈으로 보기에 반시계로 degrees만큼 돌렸을 때의 좌표 (y는 아래로 커진다) */
function turn(x: number, y: number, degrees: number): [number, number] {
  const angle = (degrees * Math.PI) / 180;
  const cos = Math.cos(angle);
  const sin = Math.sin(angle);
  return [x * cos + y * sin, -x * sin + y * cos];
}

const median = (values: number[]) => [...values].sort((a, b) => a - b)[Math.floor(values.length / 2)] ?? 0;

/** 사진 전체에서 좌석을 찾는다. 좌석이 너무 작거나 거의 없으면 null */
export function scanSeats(bitmap: ImageBitmap): SeatScan | null {
  let best = scanAt(bitmap, 1);
  if (best && best.side >= SEAT_SIDE_SMALL) return best;
  // 좌석이 작게 찍힌 그림은 키워서 다시 본다 (부드럽게 키우면 좌석 사이의 한 점짜리 틈이 넓어져 좌석이 갈린다)
  for (const zoom of SCAN_ZOOMS) {
    if (Math.max(bitmap.width, bitmap.height) * zoom > SCAN_MAX_SIDE) break;
    const found = scanAt(bitmap, zoom);
    if (found && (!best || found.seats.length > best.seats.length * SCAN_ZOOM_GAIN)) best = found;
  }
  // 키워서 봐도 좌석이 몇 점뿐인 그림은 좌석끼리 뭉개져 믿을 수 없다 (확인해 보니 일부 구역만 잡혔다)
  return best && best.side >= SEAT_SIDE_MIN ? best : null;
}

/** @param zoom 사진을 이 배수로 키워서(1이면 그대로, 너무 큰 사진은 줄여서) 본다 */
function scanAt(bitmap: ImageBitmap, zoom: number): SeatScan | null {
  const shrink = Math.min(zoom, SCAN_MAX_SIDE / Math.max(bitmap.width, bitmap.height));
  const width = Math.max(1, Math.round(bitmap.width * shrink));
  const height = Math.max(1, Math.round(bitmap.height * shrink));
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const context = canvas.getContext('2d', { willReadFrequently: true });
  if (!context) return null;
  context.fillStyle = '#ffffff';
  context.fillRect(0, 0, width, height);
  context.drawImage(bitmap, 0, 0, width, height);
  const { data } = context.getImageData(0, 0, width, height);
  const total = width * height;

  // 바탕색: 가장 많이 나오는 색
  const tones = new Uint32Array(4096);
  for (let at = 0; at < total; at += 3) {
    tones[((data[at * 4] >> 4) << 8) | ((data[at * 4 + 1] >> 4) << 4) | (data[at * 4 + 2] >> 4)] += 1;
  }
  let tone = 0;
  for (let key = 1; key < 4096; key += 1) if (tones[key] > tones[tone]) tone = key;
  const paper = [((tone >> 8) << 4) + 8, (((tone >> 4) & 15) << 4) + 8, ((tone & 15) << 4) + 8];

  // 바탕보다 밝은 쪽과 어두운 쪽 가운데 많은 쪽만 그려진 것으로 본다.
  // (어두운 바탕에 흰 좌석을 그린 그림은 좌석 사이 틈이 바탕보다 더 어두워서, 양쪽을 다 잡으면 좌석이 틈으로 이어져 버린다)
  const ink = new Uint8Array(total);
  const paperLight = paper[0] + paper[1] + paper[2];
  let lighter = 0;
  let darker = 0;
  for (let at = 0; at < total; at += 1) {
    const gap = Math.max(Math.abs(data[at * 4] - paper[0]), Math.abs(data[at * 4 + 1] - paper[1]), Math.abs(data[at * 4 + 2] - paper[2]));
    if (gap <= INK_GAP) continue;
    if (data[at * 4] + data[at * 4 + 1] + data[at * 4 + 2] > paperLight) { ink[at] = 2; lighter += 1; } else { ink[at] = 1; darker += 1; }
  }
  const inkSide = lighter > darker ? 2 : 1;
  for (let at = 0; at < total; at += 1) ink[at] = ink[at] === inkSide ? 1 : 0;

  const drawn = ink.slice();

  // 좌석끼리 붙어 찍힌 그림: 좌석 사이 틈은 좌석 색과 바탕색이 섞인 흐린 색이다.
  // 좌석 본래 색(그려진 것 가운데 가장 많이 쓰인 색)에 가까운 점만 남기면 틈이 빠져 좌석이 서로 떨어진다
  const inkTones = new Uint32Array(4096);
  const toneAt = (at: number) => ((data[at * 4] >> 4) << 8) | ((data[at * 4 + 1] >> 4) << 4) | (data[at * 4 + 2] >> 4);
  for (let at = 0; at < total; at += 1) if (ink[at]) inkTones[toneAt(at)] += 1;
  let seatTone = 0;
  for (let key = 1; key < 4096; key += 1) if (inkTones[key] > inkTones[seatTone]) seatTone = key;
  const seatColor = [((seatTone >> 8) << 4) + 8, (((seatTone >> 4) & 15) << 4) + 8, ((seatTone & 15) << 4) + 8];
  const span = Math.max(Math.abs(seatColor[0] - paper[0]), Math.abs(seatColor[1] - paper[1]), Math.abs(seatColor[2] - paper[2]));
  const firm = (share: number) => {
    const mask = new Uint8Array(total);
    for (let at = 0; at < total; at += 1) {
      if (ink[at] && Math.max(Math.abs(data[at * 4] - seatColor[0]), Math.abs(data[at * 4 + 1] - seatColor[1]), Math.abs(data[at * 4 + 2] - seatColor[2])) <= span * share) mask[at] = 1;
    }
    return mask;
  };

  // 좌석 안에 번호가 적힌 그림: 덩어리 속에 갇힌 작은 구멍을 메운다
  const holeMax = Math.max(8, Math.round(total * HOLE_SHARE));
  const queue = new Int32Array(total);
  const solidify = (ink: Uint8Array) => {
  const solid = ink.slice();
  const visited = new Uint8Array(total);
  for (let start = 0; start < total; start += 1) {
    if (ink[start] || visited[start]) continue;
    let head = 0;
    let tail = 0;
    queue[tail++] = start;
    visited[start] = 1;
    while (head < tail) {
      const at = queue[head++];
      const x = at % width;
      if (x > 0 && !ink[at - 1] && !visited[at - 1]) { visited[at - 1] = 1; queue[tail++] = at - 1; }
      if (x < width - 1 && !ink[at + 1] && !visited[at + 1]) { visited[at + 1] = 1; queue[tail++] = at + 1; }
      if (at >= width && !ink[at - width] && !visited[at - width]) { visited[at - width] = 1; queue[tail++] = at - width; }
      if (at < total - width && !ink[at + width] && !visited[at + width]) { visited[at + width] = 1; queue[tail++] = at + width; }
    }
    if (tail <= holeMax) for (let index = 0; index < tail; index += 1) solid[queue[index]] = 1;
  }
  return solid;
  };
  // 좌석끼리 붙어 찍힌 그림은 덩어리를 한두 겹 깎아야 갈린다
  const thinner = (from: Uint8Array) => {
    const thinned = new Uint8Array(total);
    for (let y = 1; y < height - 1; y += 1) {
      for (let x = 1; x < width - 1; x += 1) {
        const at = y * width + x;
        if (from[at] && from[at - 1] && from[at + 1] && from[at - width] && from[at + width]) thinned[at] = 1;
      }
    }
    return thinned;
  };
  /** @param grown 깎아 낸 만큼 좌석 크기에 되돌려 줄 값(px) */
  const find = (ink: Uint8Array, grown: number): SeatScan | null => {
    // 이어진 덩어리마다 넓이와 테두리 상자를 구한다
    const stack = new Int32Array(total);
    /** long·thick·lean: 덩어리가 뻗은 방향의 길이와 그에 수직인 두께(px), 뻗은 방향(라디안) */
    type Blob = { x: number; y: number; area: number; w: number; h: number; color: [number, number, number]; long: number; thick: number; lean: number };
    const blobs: Blob[] = [];
    /** 길쭉한 덩어리. 좌석 몇 개가 붙어 찍힌 것일 수 있다 */
    const long: Blob[] = [];
    for (let start = 0; start < total; start += 1) {
      if (ink[start] !== 1) continue;
      let top = 0;
      stack[top++] = start;
      ink[start] = 2;
      let area = 0;
      let red = 0; let green = 0; let blue = 0;
      let sumX = 0; let sumY = 0; let sumXX = 0; let sumYY = 0; let sumXY = 0;
      let left = width; let right = 0; let up = height; let down = 0;
      while (top > 0) {
        const at = stack[--top];
        const x = at % width;
        const y = (at - x) / width;
        area += 1;
        red += data[at * 4]; green += data[at * 4 + 1]; blue += data[at * 4 + 2];
        sumX += x; sumY += y; sumXX += x * x; sumYY += y * y; sumXY += x * y;
        if (x < left) left = x;
        if (x > right) right = x;
        if (y < up) up = y;
        if (y > down) down = y;
        if (x > 0 && ink[at - 1] === 1) { ink[at - 1] = 2; stack[top++] = at - 1; }
        if (x < width - 1 && ink[at + 1] === 1) { ink[at + 1] = 2; stack[top++] = at + 1; }
        if (y > 0 && ink[at - width] === 1) { ink[at - width] = 2; stack[top++] = at - width; }
        if (y < height - 1 && ink[at + width] === 1) { ink[at + width] = 2; stack[top++] = at + width; }
      }
      const w = right - left + 1;
      const h = down - up + 1;
      if (w < 2 || h < 2 || area / (w * h) < SEAT_FILL_MIN) continue;
      // 고르게 찬 막대는 길이 = √(12 × 분산). 기울어진 덩어리도 뻗은 방향으로 잰다
      const meanX = sumX / area;
      const meanY = sumY / area;
      const varX = sumXX / area - meanX * meanX;
      const varY = sumYY / area - meanY * meanY;
      const cross = sumXY / area - meanX * meanY;
      const spread = Math.hypot((varX - varY) / 2, cross);
      const blob: Blob = {
        x: (left + right + 1) / 2, y: (up + down + 1) / 2, area, w, h, color: [red / area, green / area, blue / area],
        long: Math.sqrt(12 * ((varX + varY) / 2 + spread) + 1), thick: Math.sqrt(12 * Math.max(0, (varX + varY) / 2 - spread) + 1),
        lean: Math.atan2(2 * cross, varX - varY) / 2,
      };
      if (Math.max(w, h) / Math.min(w, h) > SEAT_ASPECT_MAX) long.push(blob); else blobs.push(blob);
    }
    if (blobs.length < SEAT_COUNT_MIN) return null;

    // 가장 흔한 크기가 좌석이다
    const sizes = new Map<number, number>();
    for (const blob of blobs) {
      const key = Math.round(Math.sqrt(blob.w * blob.h));
      sizes.set(key, (sizes.get(key) ?? 0) + 1);
    }
    let common = 0;
    let most = 0;
    for (const [key] of sizes) {
      const near = (sizes.get(key - 1) ?? 0) + (sizes.get(key) ?? 0) * 2 + (sizes.get(key + 1) ?? 0);
      if (near > most) { most = near; common = key; }
    }
    const seatSized = (length: number, unit: number) => length >= unit * SEAT_SIZE_RANGE[0] && length <= unit * SEAT_SIZE_RANGE[1];
    const sized = blobs.filter(blob => seatSized(blob.w, common) && seatSized(blob.h, common));
    const side = median(sized.map(blob => Math.sqrt(blob.w * blob.h)));
    if (sized.length < SEAT_COUNT_MIN || side + grown < SEAT_SIDE_MIN) return null;

    // 이웃 좌석까지의 거리와, 서로 붙은 덩어리
    const cell = side * 3;
    const grid = new Map<string, number[]>();
    sized.forEach((blob, index) => {
      const key = `${Math.floor(blob.x / cell)},${Math.floor(blob.y / cell)}`;
      const list = grid.get(key);
      if (list) list.push(index); else grid.set(key, [index]);
    });
    const around = (index: number) => {
      const blob = sized[index];
      const cx = Math.floor(blob.x / cell);
      const cy = Math.floor(blob.y / cell);
      const found: number[] = [];
      for (let gx = cx - 1; gx <= cx + 1; gx += 1) {
        for (let gy = cy - 1; gy <= cy + 1; gy += 1) {
          for (const other of grid.get(`${gx},${gy}`) ?? []) if (other !== index) found.push(other);
        }
      }
      return found;
    };
    const far = (a: number, b: number) => Math.hypot(sized[a].x - sized[b].x, sized[a].y - sized[b].y);
    const nearest = sized.map((_, index) => Math.min(Infinity, ...around(index).map(other => far(index, other))));
    const pitch = median(nearest.filter(Number.isFinite));
    if (!pitch) return null;

    // 옆 좌석과 붙어 한 덩어리로 찍힌 좌석을 가른다
    const joined: Blob[] = [];
    const area1 = median(sized.map(blob => blob.area));
    const width1 = median(sized.map(blob => blob.thick));
    const single = new Set(sized);
    for (const blob of [...long, ...blobs]) {
      if (single.has(blob)) continue;
      // 구역 이름표처럼 좌석과 색이 다른 덩어리는 좌석이 아니다
      const alike = sized.filter(seat => Math.max(Math.abs(seat.color[0] - blob.color[0]), Math.abs(seat.color[1] - blob.color[1]), Math.abs(seat.color[2] - blob.color[2])) < SEAT_COLOR_GAP);
      if (alike.length < SEAT_COUNT_MIN / 4) continue;
      // 기울어진 채 한 줄로 붙은 좌석: 두께가 좌석 하나만 하고, 길이와 넓이가 좌석 몇 개만큼일 때
      const lined = Math.round((blob.long - width1) / pitch) + 1;
      if (lined >= 2 && lined <= JOINED_MAX && seatSized(blob.thick, width1) && Math.abs(blob.area - lined * area1) < area1 * 0.35) {
        for (let seat = 0; seat < lined; seat += 1) {
          const along = (seat - (lined - 1) / 2) * (blob.long / lined);
          joined.push({ ...blob, x: blob.x + Math.cos(blob.lean) * along, y: blob.y + Math.sin(blob.lean) * along });
        }
        continue;
      }
      // 반듯하게 가로세로로 붙은 좌석: 가로·세로가 좌석 간격으로 딱 나뉘는 덩어리만
      if (blob.area / (blob.w * blob.h) < JOINED_FILL_MIN) continue;
      const across = Math.round((blob.w - side) / pitch) + 1;
      const down = Math.round((blob.h - side) / pitch) + 1;
      if (across < 1 || down < 1 || across > JOINED_MAX || down > JOINED_MAX || across * down < 2) continue;
      if (Math.abs(blob.w - side - (across - 1) * pitch) > side * 0.5 || Math.abs(blob.h - side - (down - 1) * pitch) > side * 0.5) continue;
      for (let column = 0; column < across; column += 1) {
        for (let row = 0; row < down; row += 1) {
          joined.push({ ...blob, x: blob.x + (column - (across - 1) / 2) * pitch, y: blob.y + (row - (down - 1) / 2) * pitch });
        }
      }
    }
    if (joined.length) {
      const before = sized.length;
      sized.push(...joined);
      for (let index = before; index < sized.length; index += 1) {
        const key = `${Math.floor(sized[index].x / cell)},${Math.floor(sized[index].y / cell)}`;
        const list = grid.get(key);
        if (list) list.push(index); else grid.set(key, [index]);
      }
    }

    const parent = sized.map((_, index) => index);
    const root = (index: number): number => {
      let at = index;
      while (parent[at] !== at) { parent[at] = parent[parent[at]]; at = parent[at]; }
      return at;
    };
    sized.forEach((_, index) => {
      for (const other of around(index)) if (far(index, other) <= pitch * BLOCK_REACH) parent[root(index)] = root(other);
    });
    const groups = new Map<number, number[]>();
    sized.forEach((_, index) => {
      const key = root(index);
      const list = groups.get(key);
      if (list) list.push(index); else groups.set(key, [index]);
    });
    // 좌석은 모여 있다. 서너 개도 안 되는 덩어리는 글자·기호일 수 있어, 큰 덩어리의 좌석과 색이 같을 때만 좌석으로 본다
    const big = [...groups.values()].filter(group => group.length >= BLOCK_SEATS_MIN);
    const known = big.flat().map(index => sized[index].color);
    const seatColored = (index: number) => {
      const color = sized[index].color;
      let alike = 0;
      for (const other of known) {
        if (Math.max(Math.abs(other[0] - color[0]), Math.abs(other[1] - color[1]), Math.abs(other[2] - color[2])) < SEAT_COLOR_GAP) alike += 1;
        if (alike >= SEAT_COUNT_MIN / 4) return true;
      }
      return false;
    };
    const small = [...groups.values()].filter(group => group.length < BLOCK_SEATS_MIN && group.every(seatColored));
    const blocks = [...big, ...small].map(group => group.map(index => ({ x: sized[index].x / shrink, y: sized[index].y / shrink })));
    const seats = blocks.flat();
    if (seats.length < SEAT_COUNT_MIN) return null;
    return { seats, side: (side + grown) / shrink, pitch: pitch / shrink, blocks, ink: { data: drawn, width, height, shrink } };
  };
  // 그대로 본 것과 깎아 본 것 가운데 좌석을 가장 많이 찾은 쪽을 쓴다
  const once = thinner(solidify(ink));
  const tries = [find(ink.slice(), 0), find(once, 2), find(thinner(once), 4)];
  for (const share of FIRM_SHARES) {
    const whole = solidify(firm(share));
    tries.push(find(whole.slice(), 0), find(thinner(whole), 2));
  }
  let best: SeatScan | null = null;
  for (const found of tries) {
    if (found && (!best || found.seats.length > best.seats.length)) best = found;
  }
  if (!best) return null;
  // 가장 많이 찾은 쪽이 놓친 좌석(번호 글자에 갈라진 좌석 등)을 다른 쪽에서 찾았으면 보탠다:
  // 이미 찾은 좌석과 겹치지 않으면서 바로 옆자리인 것만
  const picked = best;
  for (const found of tries) {
    if (!found || found === picked || Math.abs(found.pitch - picked.pitch) > picked.pitch * 0.15) continue;
    for (const seat of found.seats) {
      let near = -1;
      let least = Infinity;
      picked.blocks.forEach((block, at) => {
        for (const other of block) {
          const far = Math.hypot(other.x - seat.x, other.y - seat.y);
          if (far < least) { least = far; near = at; }
        }
      });
      if (near >= 0 && least >= picked.pitch * EXTRA_SEAT_REACH[0] && least <= picked.pitch * EXTRA_SEAT_REACH[1]) picked.blocks[near].push(seat);
    }
  }
  picked.seats = picked.blocks.flat();
  return best;
}

interface Row { seats: [number, number][]; }

/**
 * 좌석을 열로 묶는다. 좌석마다 바로 오른쪽 옆자리를 찾아 이어 가므로 휜 열도 따라간다.
 * @param points 무대 쪽이 위가 되게 돌린 좌표 [가로, 깊이]
 * @returns 무대에 가까운 열부터. 열 안의 좌석은 왼쪽부터
 */
function chainRows(points: [number, number][], pitch: number): Row[] {
  const next = new Int32Array(points.length).fill(-1);
  const previous = new Int32Array(points.length).fill(-1);
  const links: { from: number; to: number; far: number }[] = [];
  points.forEach(([x, y], from) => {
    points.forEach(([otherX, otherY], to) => {
      const across = otherX - x;
      if (across > pitch * 0.4 && across < pitch * 1.7 && Math.abs(otherY - y) < pitch * 0.6) {
        links.push({ from, to, far: Math.hypot(across, otherY - y) });
      }
    });
  });
  links.sort((a, b) => a.far - b.far);
  for (const { from, to } of links) {
    if (next[from] < 0 && previous[to] < 0) { next[from] = to; previous[to] = from; }
  }
  let rows: Row[] = [];
  points.forEach((_, start) => {
    if (previous[start] >= 0) return;
    const seats: [number, number][] = [];
    for (let at = start; at >= 0; at = next[at]) seats.push(points[at]);
    rows.push({ seats });
  });
  // 통로로 끊긴 같은 열을 잇는다: 끝자리에서 열이 가던 방향으로 내다본 자리에 다른 토막이 시작하면 한 열
  const slope = (seats: [number, number][], fromEnd: boolean) => {
    const part = fromEnd ? seats.slice(-4) : seats.slice(0, 4);
    const run = part[part.length - 1][0] - part[0][0];
    return run > 0 ? (part[part.length - 1][1] - part[0][1]) / run : 0;
  };
  for (let merged = true; merged;) {
    merged = false;
    rows.sort((a, b) => a.seats[0][0] - b.seats[0][0]);
    search: for (let left = 0; left < rows.length; left += 1) {
      const end = rows[left].seats[rows[left].seats.length - 1];
      let best = -1;
      let least = pitch * 0.7;
      for (let right = 0; right < rows.length; right += 1) {
        if (right === left) continue;
        const start = rows[right].seats[0];
        const gap = start[0] - end[0];
        if (gap <= pitch * 0.4 || gap > pitch * AISLE_REACH) continue;
        const lean = (slope(rows[left].seats, true) + slope(rows[right].seats, false)) / 2;
        const miss = Math.abs(start[1] - (end[1] + lean * gap));
        if (miss < least) { least = miss; best = right; }
      }
      if (best >= 0) {
        rows[left].seats.push(...rows[best].seats);
        rows = rows.filter((_, at) => at !== best);
        merged = true;
        break search;
      }
    }
  }
  return rows.sort((a, b) => median(a.seats.map(seat => seat[1])) - median(b.seats.map(seat => seat[1])));
}

/**
 * 휜 열들이 함께 도는 원의 중심을 구한다 (열마다 반지름만 다른 같은 중심의 원으로 보고 최소제곱으로 맞춘다).
 * 무대 쪽(위)에 중심이 있고 반지름이 적당할 때만 돌려준다. 좌표는 무대 쪽이 위인 [가로, 깊이]
 */
function arcCenter(rows: Row[], pitch: number): [number, number] | null {
  // 원: x² + y² + Dx + Ey + F = 0. 열마다 평균을 빼면 F가 사라져 D·E만 남는다
  let xx = 0; let xy = 0; let yy = 0; let xz = 0; let yz = 0;
  let used = 0;
  for (const row of rows) {
    if (row.seats.length < ARC_ROW_SEATS_MIN) continue;
    const count = row.seats.length;
    const meanX = row.seats.reduce((sum, seat) => sum + seat[0], 0) / count;
    const meanY = row.seats.reduce((sum, seat) => sum + seat[1], 0) / count;
    const meanZ = row.seats.reduce((sum, seat) => sum + seat[0] * seat[0] + seat[1] * seat[1], 0) / count;
    for (const seat of row.seats) {
      const x = seat[0] - meanX;
      const y = seat[1] - meanY;
      const z = seat[0] * seat[0] + seat[1] * seat[1] - meanZ;
      xx += x * x; xy += x * y; yy += y * y; xz += x * z; yz += y * z;
    }
    used += 1;
  }
  const det = xx * yy - xy * xy;
  if (used < 2 || Math.abs(det) < 1e-6) return null;
  const centerX = (xz * yy - yz * xy) / det / 2;
  const centerY = (yz * xx - xz * xy) / det / 2;
  const nearest = Math.min(...rows.flatMap(row => row.seats.map(seat => Math.hypot(seat[0] - centerX, seat[1] - centerY))));
  const front = Math.min(...rows.flatMap(row => row.seats.map(seat => seat[1])));
  if (!(centerY < front - pitch) || nearest < pitch * 2 || nearest > pitch * ARC_RADIUS_MAX) return null;
  return [centerX, centerY];
}

/**
 * 찾은 좌석을 AI가 읽은 구역 상자에 나눠 담고, 구역마다 열 구성·기울기·상자를 다시 구한다.
 * 좌석 덩어리 단위로 담아서, 상자가 조금 어긋나 있어도 덩어리가 통째로 제 구역에 간다.
 * 좌석을 하나도 못 받은 구역은 null.
 */
export function seatsBySection(scan: SeatScan, sections: readonly AnalysisSection[], size: ImageSize): (SectionSeats | null)[] {
  const frames = sections.map(section => ({
    cx: ((section.box.left + section.box.right) / 2) * size.width,
    cy: ((section.box.top + section.box.bottom) / 2) * size.height,
    halfWidth: ((section.box.right - section.box.left) / 2) * size.width,
    halfHeight: ((section.box.bottom - section.box.top) / 2) * size.height,
    rotation: section.rotation ?? 0,
    seated: section.kind === 'SEATS',
  }));
  /** 좌석이 구역 상자에서 벗어난 정도 (0이면 안쪽) */
  const outside = (seat: FoundSeat, at: number) => {
    const frame = frames[at];
    const [x, y] = turn(seat.x - frame.cx, seat.y - frame.cy, frame.rotation);
    return Math.max(0, Math.abs(x) - frame.halfWidth, Math.abs(y) - frame.halfHeight);
  };
  const home = (seat: FoundSeat) => {
    let best = -1;
    let least = scan.pitch * 1.5;
    frames.forEach((frame, at) => {
      if (!frame.seated) return;
      const miss = outside(seat, at);
      if (miss < least || (miss === least && best >= 0 && miss === 0
        && Math.hypot(seat.x - frame.cx, seat.y - frame.cy) < Math.hypot(seat.x - frames[best].cx, seat.y - frames[best].cy))) {
        least = miss;
        best = at;
      }
    });
    return best;
  };

  const held: FoundSeat[][] = sections.map(() => []);
  for (const block of scan.blocks) {
    const homes = block.map(home);
    const votes = new Map<number, number>();
    for (const at of homes) if (at >= 0) votes.set(at, (votes.get(at) ?? 0) + 1);
    const ranked = [...votes.entries()].sort((a, b) => b[1] - a[1]);
    if (!ranked.length) continue;
    // 덩어리가 두 구역에 걸쳐 있으면(구역 사이가 좁은 그림) 좌석마다 따로 담는다
    const shared = ranked.length > 1 && ranked[1][1] >= block.length * 0.25;
    block.forEach((seat, index) => {
      const at = shared ? homes[index] : ranked[0][0];
      if (at >= 0) held[at].push(seat);
    });
  }

  return sections.map((section, at) => {
    const seats = held[at];
    if (!seats.length) return null;
    const frame = frames[at];
    const front = FRONT_TURN[section.frontEdge];
    const rows = chainRows(seats.map(seat => turn(seat.x - frame.cx, seat.y - frame.cy, frame.rotation + front)), scan.pitch);
    let rowSeats = rows.map(row => row.seats.length);
    // 열이 누운 각도만큼 기울기를 바로잡는다 (휜 열은 양 끝을 이은 선으로 본다)
    const leans = rows.filter(row => row.seats.length >= 4).map(row => {
      const first = row.seats[0];
      const last = row.seats[row.seats.length - 1];
      return (Math.atan2(last[1] - first[1], last[0] - first[0]) * 180) / Math.PI;
    });
    const rotation = Math.round(Math.max(-180, Math.min(180, frame.rotation + (leans.length ? median(leans) : 0))));

    // 좌석을 격자에 맞춘다: 가로는 좌석 간격, 세로는 열 간격으로 나눠 [열, 왼쪽부터 몇 번째] 자리를 정한다.
    // 사진에서 좌석이 없는 자리(통로·빈자리)는 빈칸으로 남아 좌석 사이 간격이 사진과 같아진다
    let turned = rotation;
    let points = seats.map(seat => turn(seat.x - frame.cx, seat.y - frame.cy, turned + front));
    const chained = chainRows(points, scan.pitch);
    // 좌석 대부분이 반듯한 열에 있으면 반듯한 구역이다 (열 밖에 따로 그려진 휠체어석 같은 것이 몇 열을 휘게 이어도 흔들리지 않게)
    const level = chained.filter(row => Math.max(...row.seats.map(point => point[1])) - Math.min(...row.seats.map(point => point[1])) < scan.pitch * 0.5);
    let flat = level.reduce((sum, row) => sum + row.seats.length, 0) >= seats.length * FLAT_SEATS_SHARE;
    // 휜 열: 모든 열이 한 점을 중심으로 도는 원이라고 보고 그 중심을 구한 뒤, 원을 펴서(가로 = 호의 길이, 세로 = 반지름) 격자에 맞춘다
    let arc = flat ? null : arcCenter(chained, scan.pitch);
    if (arc) {
      // 가장 긴 열이 휘어 들어간 깊이가 좌석 반 칸도 안 되면 휜 열이 아니다
      const [centerX, centerY] = arc;
      const radius = median(points.map(point => Math.hypot(point[0] - centerX, point[1] - centerY)));
      const longest = Math.max(...chained.map(row => row.seats[row.seats.length - 1][0] - row.seats[0][0]));
      if ((longest * longest) / (8 * radius) < scan.pitch * ARC_SAG_MIN) { arc = null; flat = true; }
    }
    if (arc) {
      // 원의 축(중심에서 똑바로 뒤쪽)이 좌석 한가운데를 지나게 기울기를 다시 잡는다
      const center = arc;
      const lean = (median(points.map(point => Math.atan2(point[0] - center[0], point[1] - center[1]))) * 180) / Math.PI;
      turned = Math.round(Math.max(-180, Math.min(180, rotation - lean)));
      arc = turn(center[0], center[1], turned - rotation);
      points = seats.map(seat => turn(seat.x - frame.cx, seat.y - frame.cy, turned + front));
      const [centerX, centerY] = arc;
      points = points.map(point => {
        const reach = Math.hypot(point[0] - centerX, point[1] - centerY);
        return [Math.atan2(point[0] - centerX, point[1] - centerY) * reach, reach];
      });
    }
    const depthOf = (row: [number, number][]) => median(row.map(point => point[1]));
    let levels: [number, number][][] = chained.map(row => row.seats);
    if (flat || arc) {
      // 반듯한 열(펴 놓은 휜 열 포함)은 깊이만으로 묶는다 (넓은 통로로 끊긴 토막도 같은 열이 된다)
      levels = [];
      for (const point of [...points].sort((p, q) => p[1] - q[1])) {
        const last = levels[levels.length - 1];
        if (last && point[1] - last[last.length - 1][1] <= scan.pitch * 0.5) last.push(point); else levels.push([point]);
      }
    }
    levels.forEach(row => row.sort((p, q) => p[0] - q[0]));
    const steps = levels.flatMap(row => row.slice(1).map((point, index) => point[0] - row[index][0])).filter(step => step < scan.pitch * BLOCK_REACH);
    const seatStep = steps.length ? median(steps) : scan.pitch;
    const found = levels.map(depthOf);
    const drops = found.slice(1).map((depth, index) => depth - found[index]);
    const rowStep = drops.length ? Math.max(median(drops), scan.pitch * 0.5) : scan.pitch;
    // 앞 열에 바짝 붙은 줄은 앞 열에 합치고, 같은 자리에 겹친 좌석은 하나만 둔다
    const folded: [number, number][][] = [];
    for (const row of levels) {
      const last = folded[folded.length - 1];
      if (!last || depthOf(row) - depthOf(last) >= rowStep * ROW_FOLD_SHARE) { folded.push([...row]); continue; }
      const joined = [...last, ...row].sort((p, q) => p[0] - q[0]);
      last.length = 0;
      for (const point of joined) if (!last.length || point[0] - last[last.length - 1][0] >= seatStep * 0.5) last.push(point);
    }
    levels = folded;
    // 한 열이 열 간격만큼 두껍게 묶였으면(열 사이에 따로 그려진 좌석이 두 열을 이어 붙인 것) 깊이를 열 간격으로 끊어 다시 묶는다
    const spread = (row: [number, number][]) => Math.max(...row.map(point => point[1])) - Math.min(...row.map(point => point[1]));
    if ((flat || arc) && levels.some(row => spread(row) >= rowStep * ROW_THICK_SHARE)) {
      const top = Math.min(...points.map(point => point[1]));
      let cos = 0;
      let sin = 0;
      for (const point of points) {
        const turnOf = ((point[1] - top) / rowStep) * 2 * Math.PI;
        cos += Math.cos(turnOf);
        sin += Math.sin(turnOf);
      }
      const start = top + (Math.atan2(sin, cos) / (2 * Math.PI)) * rowStep;
      const bins = new Map<number, [number, number][]>();
      for (const point of points) {
        const row = Math.round((point[1] - start) / rowStep);
        bins.set(row, [...(bins.get(row) ?? []), point]);
      }
      levels = [...bins.entries()].sort((a, b) => a[0] - b[0]).map(([, row]) => {
        const kept: [number, number][] = [];
        for (const point of row.sort((p, q) => p[0] - q[0])) if (!kept.length || point[0] - kept[kept.length - 1][0] >= seatStep * 0.5) kept.push(point);
        return kept;
      });
    }
    // AI가 읽은 열 수보다 한 열 많고 그 열이 맨 앞이나 맨 뒤에 한 자리뿐이면 좌석이 아니라 구역 이름표다
    if (levels.length === section.rowSeats.length + 1) {
      if (levels[0].length === 1) levels = levels.slice(1);
      else if (levels[levels.length - 1].length === 1) levels = levels.slice(0, -1);
    }
    const depths = levels.map(depthOf);
    const rowAt: number[] = [];
    depths.forEach((depth, index) => {
      rowAt.push(index ? rowAt[index - 1] + Math.max(1, Math.round((depth - depths[index - 1]) / rowStep)) : 0);
    });
    // 열마다 격자에서 옆으로 어긋난 정도(-0.5~0.5칸)를 재고, 전체가 한쪽으로 덜 치우치게 왼쪽 기준을 잡는다
    // 맨 앞 열의 깊이는 모든 열에서 거꾸로 셈한 값의 가운데로 잡는다 (한 열이 어긋나게 재어져도 전체가 밀리지 않는다)
    const base = median(depths.map((depth, index) => depth - rowAt[index] * rowStep));
    const first = Math.min(...points.map(point => point[0]));
    const slip = (row: [number, number][], origin: number) => {
      let cos = 0;
      let sin = 0;
      for (const point of row) {
        const turnOf = ((point[0] - origin) / seatStep) * 2 * Math.PI;
        cos += Math.cos(turnOf);
        sin += Math.sin(turnOf);
      }
      return Math.atan2(sin, cos) / (2 * Math.PI);
    };
    const leftmost = first + slip(points, first) * seatStep;
    const slips = levels.map(row => slip(row, leftmost));
    const taken = new Set<string>();
    let low = 0;
    let wide = 0;
    const cells: [number, number][] = [];
    levels.forEach((row, index) => {
      let before = -Infinity;
      for (const point of row) {
        const column = Math.max(before + 1, Math.round((point[0] - leftmost) / seatStep - slips[index]));
        before = column;
        low = Math.min(low, column);
        cells.push([rowAt[index], column]);
      }
    });
    for (const [row, column] of cells) {
      taken.add(`${row},${column - low}`);
      wide = Math.max(wide, column - low + 1);
    }
    const origin = leftmost + low * seatStep;
    const deep = rowAt[rowAt.length - 1] + 1;
    const snap = (ratio: number) => (Math.abs(ratio - 1) < PITCH_SNAP ? 1 : Math.round(ratio * 100) / 100);
    const clamp = (value: number) => Math.min(1, Math.max(0, value));
    // 격자가 대부분 비면(격자로 볼 수 없는 구역) 자리 맞춤을 쓰지 않는다
    if (seats.length >= deep * wide * LATTICE_FILL_MIN && wide <= SECTION_MAX_ROW_SEATS && deep <= SECTION_MAX_ROWS) {
      const holes: [number, number][] = [];
      for (let row = 0; row < deep; row += 1) {
        for (let column = 0; column < wide; column += 1) if (!taken.has(`${row},${column}`)) holes.push([row, column]);
      }
      // 빈자리인데 사진에는 무언가 그려져 있으면 가려진 좌석이다. 열 사이가 비어 있는 그림에서만 가린다
      const { data, width, height, shrink } = scan.ink;
      const rowSlip = Array<number>(deep).fill(0);
      slips.forEach((value, index) => { rowSlip[rowAt[index]] = value; });
      const filled = (row: number, column: number, halfX: number, halfY: number) => {
        const across = origin + (column + rowSlip[Math.floor(row)]) * seatStep;
        const depth = base + row * rowStep;
        const flatSpot: [number, number] = arc
          ? [arc[0] + Math.sin(across / depth) * depth, arc[1] + Math.cos(across / depth) * depth]
          : [across, depth];
        const [x, y] = turn(flatSpot[0], flatSpot[1], -(turned + front));
        const centerX = Math.round((frame.cx + x) * shrink);
        const centerY = Math.round((frame.cy + y) * shrink);
        let seen = 0;
        let drawn = 0;
        for (let dy = -halfY; dy <= halfY; dy += 1) {
          for (let dx = -halfX; dx <= halfX; dx += 1) {
            seen += 1;
            const px = centerX + dx;
            const py = centerY + dy;
            if (px >= 0 && py >= 0 && px < width && py < height && data[py * width + px]) drawn += 1;
          }
        }
        return drawn / seen;
      };
      const reach = Math.max(1, Math.round(scan.side * shrink * 0.3));
      let covered = 0;
      if (rowStep >= scan.side * HOLE_ROW_GAP_MIN && deep > 1) {
        let gaps = 0;
        let painted = 0;
        for (const key of taken) {
          const [row, column] = key.split(',').map(Number);
          if (row >= deep - 1) continue;
          gaps += 1;
          if (filled(row + 0.5, column, reach, 1) >= HOLE_COVERED_MIN) painted += 1;
        }
        if (gaps && painted / gaps <= HOLE_PANEL_MAX) {
          for (let at = holes.length - 1; at >= 0; at -= 1) {
            if (filled(holes[at][0], holes[at][1], reach, reach) >= HOLE_COVERED_MIN) { holes.splice(at, 1); covered += 1; }
          }
        }
      }
      const rowShifts = Array<number>(deep).fill(0);
      const middle = base + ((deep - 1) * rowStep) / 2;
      let spot: [number, number] = [origin + ((wide - 1) * seatStep) / 2, middle];
      let curve: number | undefined;
      if (arc) {
        // 구역 가운데는 원의 축 위에 둔다. 열마다 축에서 벗어난 만큼은 어긋남으로 담는다
        spot = [arc[0], arc[1] + middle];
        curve = Math.round(((wide * seatStep) / middle) * (180 / Math.PI) * 100) / 100;
        rowShifts.fill(origin / seatStep + (wide - 1) / 2);
      }
      slips.forEach((value, index) => { rowShifts[rowAt[index]] += value; });
      // 구역 가운데를 사진 좌표로 되돌리고, 상자는 '좌석 한 칸 = 좌석 간격'이 되는 크기로 잡는다
      const [dx, dy] = turn(spot[0], spot[1], -(turned + front));
      const sideways = section.frontEdge === 'LEFT' || section.frontEdge === 'RIGHT';
      const halfWidth = ((sideways ? deep : wide) * scan.pitch) / 2;
      const halfHeight = ((sideways ? wide : deep) * scan.pitch) / 2;
      // 상자가 사진 밖으로 나가도 자르지 않는다 (자르면 가운데가 어긋난다)
      return {
        seats, rowSeats: Array<number>(deep).fill(wide), rotation: turned, roughRows: false, holes, covered,
        rowPitch: snap(rowStep / scan.pitch), seatPitch: snap(seatStep / scan.pitch),
        rowShifts: rowShifts.map(value => Math.round(value * 100) / 100), ...(curve ? { curve } : {}),
        box: {
          left: (frame.cx + dx - halfWidth) / size.width, right: (frame.cx + dx + halfWidth) / size.width,
          top: (frame.cy + dy - halfHeight) / size.height, bottom: (frame.cy + dy + halfHeight) / size.height,
        },
      };
    }

    // 좌석이 실제로 놓인 범위로 상자를 다시 잡는다
    const local = seats.map(seat => turn(seat.x - frame.cx, seat.y - frame.cy, rotation));
    const xs = local.map(point => point[0]);
    const ys = local.map(point => point[1]);
    const [dx, dy] = turn((Math.min(...xs) + Math.max(...xs)) / 2, (Math.min(...ys) + Math.max(...ys)) / 2, -rotation);
    const halfWidth = (Math.max(...xs) - Math.min(...xs) + scan.pitch) / 2;
    const halfHeight = (Math.max(...ys) - Math.min(...ys) + scan.pitch) / 2;
    const box = {
      left: clamp((frame.cx + dx - halfWidth) / size.width), right: clamp((frame.cx + dx + halfWidth) / size.width),
      top: clamp((frame.cy + dy - halfHeight) / size.height), bottom: clamp((frame.cy + dy + halfHeight) / size.height),
    };
    // 휜 구역은 한 줄로 반듯하게 갈리지 않는다. 한두 석짜리 열이 많으면 열 구성은 어림으로 본다
    const thin = rowSeats.filter(count => count <= 2).length;
    const roughRows = thin > Math.max(1, rowSeats.length * 0.2);
    if (roughRows) {
      const rows = Math.max(1, Math.min(section.rowSeats.length || Math.round(Math.sqrt(seats.length)), seats.length));
      rowSeats = Array.from({ length: rows }, (_, row) => Math.floor(seats.length / rows) + (row < seats.length % rows ? 1 : 0));
    }
    return { seats, rowSeats, rotation, box, roughRows };
  });
}
