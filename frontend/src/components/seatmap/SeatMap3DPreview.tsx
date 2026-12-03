// [T-02] 좌석 배치 3D 미리보기 (보기 전용, WebGL2).
// 좌석은 배치도에 적힌 층(1층, 2층 …)만큼 위로 띄우고, 구역에 열 단차를 적었으면 뒤 열을 그만큼 올린다. 적지 않은 높이는 지어내지 않는다.
// 통로·입구·출구·계단은 가장 가까운 층에 붙여 그 층과 함께 올린다.
// 좌석을 누르면 그 자리에 앉아 무대를 바라본 모습을 보여 준다.
import { useEffect, useMemo, useRef, useState, type PointerEvent } from 'react';
import {
  facilityOutline, floorCount, floorOf, floorOffset, insideOutline, isShaped, sectionCells, sectionPlacer, sectionRect, seatKey,
  type FacilityType, type Rect, type SeatDerivation, type SeatFacility, type SeatKey, type SeatMapDraft, type SeatSection,
} from './model';
import { facilityColors, ghostButton } from './styles';

/** 층 사이 기본 높이. 아래층이 계단식이면 맨 뒷열 위로 HEADROOM만큼 띄운다 (둘 다 실제 치수가 없어 정한 보기용 값) */
const FLOOR_LIFT = 4;
const HEADROOM = 3;
const FLOOR_SLAB = 0.3;
const SEAT_SIZE = 0.82;
const SEAT_HEIGHT = 0.5;
/** 좌석 시점의 눈높이: 좌석이 놓인 바닥에서 한 칸 반 위. 실제 치수가 없어 정한 보기용 값이다 */
const EYE_HEIGHT = 1.5;
/** 입구·출구는 문처럼 세워서 멀리서도 보이게 한다. 계단은 층 높이만큼 따로 그린다 */
const FACILITY_HEIGHT: Record<FacilityType, number> = {
  STAGE: 1.2, WALL: 2.5, CONSOLE: 1, ENTRANCE: 2, EXIT: 2, PATH: 0.06, STAIRS: 1, STANDING: 0.1,
};
/** 통로는 2D 색이 바닥과 같아 3D에서는 조금 진하게 칠한다 */
const PATH_COLOR = '#c7bfb1';
const STEP_DEPTH = 0.5;
/** 기울이거나 휜 시설을 채우는 줄의 굵기 (칸) */
const SHAPE_STEP = 0.25;
type Vec3 = [number, number, number];
/** 상자 하나 = 가운데 위치 3 + 크기 3 + 색 3 */
const INSTANCE_FLOATS = 9;
/** 장면 전체가 화면에 들어오는 카메라 거리 = 장면 반지름 × 이 값 */
const FIT_DISTANCE = 2.4;
const MIN_PITCH = 0.15;
const MAX_PITCH = 1.5;

const rgb = (hex: string) => [1, 3, 5].map(at => parseInt(hex.slice(at, at + 2), 16) / 255);

/**
 * 층 이름 → 몇 번째 층인지. "2층"·"2F"는 2, 층 이름이 없으면 1.
 * 숫자 없는 이름(발코니 등)은 숫자 층 위에, 배치도에 나온 순서대로 한 층씩 둔다.
 */
function floorLevels(draft: SeatMapDraft) {
  const levels = new Map<string, number>();
  const named: string[] = [];
  for (const { floor } of draft.sections) {
    const key = floor.trim();
    if (levels.has(key) || named.includes(key)) continue;
    const number = /(\d+)\s*(?:층|F)/i.exec(key)?.[1];
    if (!key) levels.set(key, 1);
    else if (number) levels.set(key, Math.max(1, Number(number)));
    else named.push(key);
  }
  const top = Math.max(1, ...levels.values());
  named.forEach((key, index) => levels.set(key, top + 1 + index));
  return (section: Pick<SeatSection, 'floor'>) => levels.get(section.floor.trim()) ?? 1;
}

type Span = [number, number];
const spanOf = (rects: Rect[], axis: 'x' | 'y'): Span => [
  Math.min(...rects.map(rect => rect[axis])),
  Math.max(...rects.map(rect => rect[axis] + (axis === 'x' ? rect.width : rect.height))),
];

/**
 * 층별 평면도를 한 장에 따로 그린 배치도(2층 아래에 3층을 그린 그림 등)는 그대로 세우면 층이 앞뒤로 늘어선다.
 * 아래층과 무대 방향으로 겹치지 않게 그려진 층은, 무대에서 가장 먼 끝(뒷벽)을 아래층 뒷벽에 맞춰 위로 포갠다.
 * 이미 겹쳐 그려진 층(1층을 2층이 둘러싼 그림)은 옮기지 않는다.
 */
interface FloorStack {
  /** 무대 쪽을 향한 축 */
  axis: 'x' | 'y';
  /** 무대가 축의 작은 쪽(위·왼쪽)에 있으면 true */
  stageFirst: boolean;
  /** 구역 id → 무대 방향 축으로 옮길 칸 수 */
  shifts: Map<string, number>;
  /** 층마다 배치도에서 차지한 범위(옮기기 전)와 옮길 칸 수. 아래층부터 */
  floors: { level: number; span: Span; shift: number }[];
}
function stackFloors(draft: SeatMapDraft, levelOf: (section: SeatSection) => number): FloorStack {
  const shifts = new Map<string, number>();
  const floors: FloorStack['floors'] = [];
  const rects = draft.sections.map(sectionRect);
  if (!rects.length) return { axis: 'y', stageFirst: true, shifts, floors };
  const stage = draft.facilities.find(facility => facility.type === 'STAGE');
  const [minX, maxX] = spanOf(rects, 'x');
  const [minY, maxY] = spanOf(rects, 'y');
  const towardStageX = stage ? (stage.x + stage.width / 2 - (minX + maxX) / 2) / Math.max(1, maxX - minX) : 0;
  const towardStageY = stage ? (stage.y + stage.height / 2 - (minY + maxY) / 2) / Math.max(1, maxY - minY) : -1;
  const axis = Math.abs(towardStageX) > Math.abs(towardStageY) ? 'x' : 'y';
  const stageFirst = (axis === 'x' ? towardStageX : towardStageY) <= 0;
  const backOf = ([min, max]: Span) => (stageFirst ? max : min);

  const levels = [...new Set(draft.sections.map(levelOf))].sort((a, b) => a - b);
  let below: Span | null = null;
  for (const level of levels) {
    const sections = draft.sections.filter(section => levelOf(section) === level);
    const span = spanOf(sections.map(sectionRect), axis);
    const apart: boolean = below !== null && (span[0] >= below[1] || span[1] <= below[0]);
    const shift: number = apart && below ? backOf(below) - backOf(span) : 0;
    for (const section of sections) shifts.set(section.id, shift);
    floors.push({ level, span, shift });
    below = [span[0] + shift, span[1] + shift];
  }
  return { axis, stageFirst, shifts, floors };
}

/** 좌석 하나의 자리. position은 좌석 바닥 가운데, front는 구역이 향한 쪽(무대가 없을 때 바라보는 방향) */
interface SeatSpot { key: SeatKey; name: string; position: Vec3; front: Vec3 }
interface Model {
  instances: Float32Array; center: Vec3; radius: number;
  seats: Map<SeatKey, SeatSpot>;
  /** instances와 같은 순서. 그 상자가 좌석이면 좌석 키, 바닥·단·시설이면 null */
  owners: (SeatKey | null)[];
  /** 좌석 시점에서 바라볼 곳: 첫 무대의 윗면 가운데. 무대가 없으면 null */
  stage: Vec3 | null;
}
const FRONT: Record<SeatSection['frontEdge'], Vec3> = { TOP: [0, 0, -1], BOTTOM: [0, 0, 1], LEFT: [-1, 0, 0], RIGHT: [1, 0, 0] };

/**
 * 시설이 어느 층 것인지. 층은 무대에서 먼 쪽으로 차례로 그려져 있으므로, 한 층의 첫 열부터 다음 층의 첫 열 앞까지를 그 층으로 본다
 * (구역 뒤의 가로 통로·입구·출구·계단이 그 층에 붙는다). 첫 층보다 무대 쪽에 있는 시설은 첫 층 것이다.
 */
function floorOfFacility(facility: SeatFacility, { axis, stageFirst, floors }: FloorStack) {
  const center = axis === 'x' ? facility.x + facility.width / 2 : facility.y + facility.height / 2;
  const fromStage = (at: number) => (stageFirst ? at : -at);
  const ordered = [...floors].sort((a, b) => fromStage(stageFirst ? a.span[0] : a.span[1]) - fromStage(stageFirst ? b.span[0] : b.span[1]));
  let owner = ordered[0];
  for (const floor of ordered) {
    if (fromStage(stageFirst ? floor.span[0] : floor.span[1]) <= fromStage(center)) owner = floor;
  }
  return owner;
}

function buildModel(draft: SeatMapDraft, derivation: SeatDerivation): Model {
  const data: number[] = [];
  const low: Vec3 = [Infinity, 0, Infinity];
  const high: Vec3 = [-Infinity, 0, -Infinity];
  const owners: (SeatKey | null)[] = [];
  const box = (centerX: number, baseY: number, centerZ: number, width: number, height: number, depth: number, color: string,
    owner: SeatKey | null = null) => {
    data.push(centerX, baseY + height / 2, centerZ, width, height, depth, ...rgb(color));
    owners.push(owner);
    low[0] = Math.min(low[0], centerX - width / 2);
    low[2] = Math.min(low[2], centerZ - depth / 2);
    high[0] = Math.max(high[0], centerX + width / 2);
    high[1] = Math.max(high[1], baseY + height);
    high[2] = Math.max(high[2], centerZ + depth / 2);
  };

  // 층을 나눈 배치도는 도면이 같은 좌표를 쓰므로 그대로 포갠다. 나누지 않은 배치도는 층 이름과 그려진 위치로 어림한다
  const layered = floorCount(draft) > 1;
  const levelOf: (section: SeatSection) => number = layered ? section => floorOf(draft, section.y) + 1 : floorLevels(draft);
  const stack: FloorStack = layered ? {
    axis: 'y', stageFirst: true,
    shifts: new Map(draft.sections.map(section => [section.id, -floorOffset(draft, floorOf(draft, section.y))])),
    floors: Array.from({ length: floorCount(draft) }, (_, index) => ({
      level: index + 1, span: [floorOffset(draft, index) + 1, floorOffset(draft, index + 1) + 1] as Span, shift: -floorOffset(draft, index),
    })),
  } : stackFloors(draft, levelOf);
  const { axis, shifts } = stack;
  const topLevel = Math.max(1, ...stack.floors.map(floor => floor.level));
  // 층 높이: 아래층의 가장 높은 열(열 단차 × 열 수) 위로 머리 공간이 남게 쌓는다
  const levels = [...new Set([...draft.sections.map(levelOf), ...stack.floors.map(floor => floor.level)])].sort((a, b) => a - b);
  const tallest = (level: number) => Math.max(0, ...draft.sections.filter(section => levelOf(section) === level)
    .map(section => (section.rowRise ?? 0) * (section.rowSeats.length - 1)));
  const lifts = new Map<number, number>();
  levels.forEach((level, index) => {
    const below = levels[index - 1];
    lifts.set(level, below === undefined ? (level - 1) * FLOOR_LIFT
      : lifts.get(below)! + Math.max(FLOOR_LIFT, tallest(below) + SEAT_HEIGHT + HEADROOM) + (level - below - 1) * FLOOR_LIFT);
  });
  const liftOf = (level: number) => lifts.get(level) ?? (level - 1) * FLOOR_LIFT;
  /** 그 층 바로 아래층의 바닥 높이 (없으면 0) */
  const liftBelow = (level: number) => liftOf(Math.max(...levels.filter(other => other < level), level - 1));

  for (const facility of draft.facilities) {
    // 무대는 층을 따라 올라가지 않는다
    const floor = facility.type === 'STAGE' ? undefined : floorOfFacility(facility, stack);
    const level = floor?.level ?? 1;
    const lift = liftOf(level);
    const shift = floor?.shift ?? 0;
    const left = facility.x - 1 + (axis === 'x' ? shift : 0);
    const top = facility.y - 1 + (axis === 'y' ? shift : 0);
    const centerX = left + facility.width / 2;
    const centerZ = top + facility.height / 2;

    if (facility.type === 'STAIRS') {
      // 위층 계단은 아래층에서 그 층으로, 1층 계단은 (위층이 있으면) 2층으로 올라간다. 긴 변을 따라 오른다
      const next = levels.find(other => other > level);
      const base = level > 1 ? liftBelow(level) : 0;
      const rise = level > 1 ? lift - base : topLevel > 1 && next !== undefined ? liftOf(next) : FACILITY_HEIGHT.STAIRS;
      const alongX = facility.width >= facility.height;
      const length = alongX ? facility.width : facility.height;
      const steps = Math.max(2, Math.round(length / STEP_DEPTH));
      // 높은 쪽 끝: 그 층 구역에 가까운 끝. 1층 계단은 무대에서 먼 끝(위층이 놓이는 쪽)
      const sections = draft.sections.filter(section => levelOf(section) === level).map(sectionRect);
      const target = sections.length
        ? sections.reduce((sum, rect) => sum + (alongX ? rect.x - 1 + rect.width / 2 : rect.y - 1 + rect.height / 2), 0) / sections.length
          + (alongX === (axis === 'x') ? shift : 0)
        : Infinity;
      const start = alongX ? left : top;
      const highAtEnd = level > 1
        ? Math.abs(start + length - target) < Math.abs(start - target)
        : (alongX === (axis === 'x') ? stack.stageFirst : true);
      for (let step = 0; step < steps; step += 1) {
        const height = rise * (step + 1) / steps;
        const offset = (highAtEnd ? step + 0.5 : steps - step - 0.5) * length / steps;
        box(alongX ? left + offset : centerX, base, alongX ? centerZ : top + offset,
          alongX ? length / steps : facility.width, height, alongX ? facility.height : length / steps, facilityColors.STAIRS.fill);
      }
      continue;
    }

    const color = facility.type === 'PATH' ? PATH_COLOR : facilityColors[facility.type].fill;
    if (lift > 0) {
      // 위층 시설 아래에도 바닥을 깔아 그 층 바닥이 이어져 보이게 한다
      box(centerX, lift - FLOOR_SLAB, centerZ, facility.width, FLOOR_SLAB, facility.height, '#a8a29e');
    }
    if (isShaped(facility)) {
      // 기울이거나 휜 시설: 상자는 돌릴 수 없으니 테두리 안을 잘게 나눈 줄로 채운다
      const outline = facilityOutline(facility).map(point => ({ x: point.x + (axis === 'x' ? shift : 0), y: point.y + (axis === 'y' ? shift : 0) }));
      const minX = Math.min(...outline.map(point => point.x));
      const maxX = Math.max(...outline.map(point => point.x));
      const minZ = Math.min(...outline.map(point => point.y));
      const maxZ = Math.max(...outline.map(point => point.y));
      for (let z = minZ + SHAPE_STEP / 2; z < maxZ; z += SHAPE_STEP) {
        let from: number | null = null;
        for (let x = minX + SHAPE_STEP / 2; x < maxX + SHAPE_STEP; x += SHAPE_STEP) {
          const inside = x < maxX && insideOutline(outline, x, z);
          if (inside && from === null) from = x - SHAPE_STEP / 2;
          if (!inside && from !== null) {
            const to = x - SHAPE_STEP / 2;
            box((from + to) / 2, lift, z, to - from, FACILITY_HEIGHT[facility.type], SHAPE_STEP, color);
            from = null;
          }
        }
      }
      continue;
    }
    box(centerX, lift, centerZ, facility.width, FACILITY_HEIGHT[facility.type], facility.height, color);
  }

  const gradeColors = new Map(draft.grades.map(grade => [grade.id, grade.color]));
  const seats = new Map(derivation.seats.map(seat => [seat.key, seat]));
  const spots = new Map<SeatKey, SeatSpot>();
  for (const section of draft.sections) {
    const lift = liftOf(levelOf(section));
    const shift = shifts.get(section.id) ?? 0;
    const shiftX = axis === 'x' ? shift : 0;
    const shiftZ = axis === 'y' ? shift : 0;
    if (lift > 0) {
      const rect = sectionRect(section);
      box(rect.x - 1 + rect.width / 2 + shiftX, lift - FLOOR_SLAB, rect.y - 1 + rect.height / 2 + shiftZ,
        rect.width + 0.4, FLOOR_SLAB, rect.height + 0.4, '#a8a29e');
    }
    const place = sectionPlacer(section);
    for (const cell of sectionCells(section)) {
      const seat = seats.get(seatKey(cell.x, cell.y));
      if (!seat || seat.sectionId !== section.id) continue;
      // 열 단차가 있는 구역은 뒤 열일수록 높다. 그만큼 좌석 아래를 단으로 채운다
      const rise = (section.rowRise ?? 0) * cell.row;
      // 기울이거나 휜 구역은 좌석이 놓이는 자리만 옮긴다 (상자는 돌리지 않는다)
      const at = place(cell.x - 0.5, cell.y - 0.5);
      const position: Vec3 = [at.x + shiftX, lift + rise, at.y + shiftZ];
      if (rise > 0) box(position[0], lift, position[2], 1, rise, 1, '#a8a29e');
      box(position[0], position[1], position[2], SEAT_SIZE, SEAT_HEIGHT, SEAT_SIZE, gradeColors.get(seat.gradeId) ?? '#a8a29e', seat.key);
      spots.set(seat.key, { key: seat.key, name: seat.name, position, front: FRONT[section.frontEdge] });
    }
  }

  if (!data.length) {
    low[0] = 0;
    low[2] = 0;
    high[0] = draft.columns;
    high[2] = draft.rows;
  }
  const center: Vec3 = [(low[0] + high[0]) / 2, high[1] / 2, (low[2] + high[2]) / 2];
  const radius = Math.max(4, Math.hypot(high[0] - low[0], high[1], high[2] - low[2]) / 2);
  const ground = [center[0], -0.1, center[2], high[0] - low[0] + 4, 0.2, high[2] - low[2] + 4, ...rgb('#e7e5e4')];
  const mainStage = draft.facilities.find(facility => facility.type === 'STAGE');
  const stage: Vec3 | null = mainStage
    ? [mainStage.x - 1 + mainStage.width / 2, FACILITY_HEIGHT.STAGE, mainStage.y - 1 + mainStage.height / 2] : null;
  return { instances: new Float32Array([...ground, ...data]), center, radius, seats: spots, owners: [null, ...owners], stage };
}

// ---------- 행렬 (열 우선 4×4) ----------

const subtract = (a: Vec3, b: Vec3): Vec3 => [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
const cross = (a: Vec3, b: Vec3): Vec3 => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const dot = (a: Vec3, b: Vec3) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
const normalize = (v: Vec3): Vec3 => { const length = Math.hypot(...v) || 1; return [v[0] / length, v[1] / length, v[2] / length]; };

function perspective(fovY: number, aspect: number, near: number, far: number) {
  const f = 1 / Math.tan(fovY / 2);
  return [f / aspect, 0, 0, 0, 0, f, 0, 0, 0, 0, (far + near) / (near - far), -1, 0, 0, (2 * far * near) / (near - far), 0];
}

function lookAt(eye: Vec3, target: Vec3) {
  const back = normalize(subtract(eye, target));
  const right = normalize(cross([0, 1, 0], back));
  const up = cross(back, right);
  return [right[0], up[0], back[0], 0, right[1], up[1], back[1], 0, right[2], up[2], back[2], 0, -dot(right, eye), -dot(up, eye), -dot(back, eye), 1];
}

function multiply(a: number[], b: number[]) {
  const out = new Float32Array(16);
  for (let column = 0; column < 4; column += 1) {
    for (let row = 0; row < 4; row += 1) {
      let sum = 0;
      for (let k = 0; k < 4; k += 1) sum += a[k * 4 + row] * b[column * 4 + k];
      out[column * 4 + row] = sum;
    }
  }
  return out;
}

// ---------- WebGL ----------

const VERTEX_SHADER = `#version 300 es
in vec3 aPosition;
in vec3 aNormal;
in vec3 iCenter;
in vec3 iSize;
in vec3 iColor;
uniform mat4 uViewProjection;
out vec3 vColor;
void main() {
  float light = 0.55 + 0.45 * max(dot(aNormal, normalize(vec3(0.35, 1.0, 0.55))), 0.0);
  vColor = iColor * light;
  gl_Position = uViewProjection * vec4(aPosition * iSize + iCenter, 1.0);
}`;
const FRAGMENT_SHADER = `#version 300 es
precision mediump float;
in vec3 vColor;
out vec4 outColor;
void main() { outColor = vec4(vColor, 1.0); }`;

/** 한 변 1짜리 상자: 면 6개 × 꼭짓점 6개, 꼭짓점마다 위치 3 + 법선 3 */
function cubeVertices() {
  const faces: [Vec3, Vec3, Vec3][] = [
    [[1, 0, 0], [0, 1, 0], [0, 0, 1]], [[-1, 0, 0], [0, 0, 1], [0, 1, 0]],
    [[0, 1, 0], [0, 0, 1], [1, 0, 0]], [[0, -1, 0], [1, 0, 0], [0, 0, 1]],
    [[0, 0, 1], [1, 0, 0], [0, 1, 0]], [[0, 0, -1], [0, 1, 0], [1, 0, 0]],
  ];
  const corners = [[-1, -1], [1, -1], [1, 1], [-1, -1], [1, 1], [-1, 1]];
  const data: number[] = [];
  for (const [normal, u, v] of faces) {
    for (const [a, b] of corners) {
      data.push(...normal.map((n, axis) => (n + u[axis] * a + v[axis] * b) / 2), ...normal);
    }
  }
  return new Float32Array(data);
}

interface Scene { gl: WebGL2RenderingContext; viewProjection: WebGLUniformLocation | null; instances: WebGLBuffer | null; count: number }

function createScene(canvas: HTMLCanvasElement): Scene | null {
  const gl = canvas.getContext('webgl2', { antialias: true });
  if (!gl) return null;
  const program = gl.createProgram();
  for (const [type, source] of [[gl.VERTEX_SHADER, VERTEX_SHADER], [gl.FRAGMENT_SHADER, FRAGMENT_SHADER]] as const) {
    const shader = gl.createShader(type);
    if (!shader) return null;
    gl.shaderSource(shader, source);
    gl.compileShader(shader);
    gl.attachShader(program, shader);
  }
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) return null;
  gl.useProgram(program);
  gl.bindVertexArray(gl.createVertexArray());

  const attribute = (name: string, stride: number, offset: number, perInstance: boolean) => {
    const location = gl.getAttribLocation(program, name);
    gl.enableVertexAttribArray(location);
    gl.vertexAttribPointer(location, 3, gl.FLOAT, false, stride * 4, offset * 4);
    gl.vertexAttribDivisor(location, perInstance ? 1 : 0);
  };
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
  gl.bufferData(gl.ARRAY_BUFFER, cubeVertices(), gl.STATIC_DRAW);
  attribute('aPosition', 6, 0, false);
  attribute('aNormal', 6, 3, false);
  const instances = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, instances);
  attribute('iCenter', INSTANCE_FLOATS, 0, true);
  attribute('iSize', INSTANCE_FLOATS, 3, true);
  attribute('iColor', INSTANCE_FLOATS, 6, true);

  gl.enable(gl.DEPTH_TEST);
  gl.enable(gl.CULL_FACE);
  gl.clearColor(0.96, 0.96, 0.957, 1);
  return { gl, viewProjection: gl.getUniformLocation(program, 'uViewProjection'), instances, count: 0 };
}

interface Camera { yaw: number; pitch: number; distance: number }
/** 좌석 시점: 어느 좌석에 앉았는지, 무대 쪽에서 얼마나 고개를 돌렸는지, 화각 */
interface SeatLook { key: SeatKey | null; yaw: number; pitch: number; fov: number }
interface View { eye: Vec3; target: Vec3; fov: number; near: number; far: number }

const ORBIT_FOV = 0.8;
const SEAT_FOV = 1.1;
const MIN_SEAT_FOV = 0.45;
const MAX_SEAT_FOV = 1.4;
const MAX_LOOK_PITCH = 1.3;
/** 이보다 적게 움직인 누르기는 끌기가 아니라 좌석 고르기로 본다 (px) */
const CLICK_SLOP = 5;

function viewOf(model: Model, camera: Camera, look: SeatLook): View {
  const spot = look.key ? model.seats.get(look.key) : undefined;
  if (!spot) {
    const { yaw, pitch, distance } = camera;
    const [x, y, z] = model.center;
    return {
      eye: [x + distance * Math.sin(yaw) * Math.cos(pitch), y + distance * Math.sin(pitch), z + distance * Math.cos(yaw) * Math.cos(pitch)],
      target: model.center, fov: ORBIT_FOV, near: 0.5, far: distance * 4 + 200,
    };
  }
  const eye: Vec3 = [spot.position[0], spot.position[1] + EYE_HEIGHT, spot.position[2]];
  const toStage = model.stage ? normalize(subtract(model.stage, eye)) : spot.front;
  const yaw = Math.atan2(toStage[0], toStage[2]) + look.yaw;
  const pitch = Math.min(MAX_LOOK_PITCH, Math.max(-MAX_LOOK_PITCH, Math.asin(toStage[1]) + look.pitch));
  return {
    eye, fov: look.fov, near: 0.1, far: model.radius * 4 + 200,
    target: [eye[0] + Math.sin(yaw) * Math.cos(pitch), eye[1] + Math.sin(pitch), eye[2] + Math.cos(yaw) * Math.cos(pitch)],
  };
}

/**
 * 화면의 한 점(-1~1)을 지나는 시선이 가장 먼저 닿는 좌석. 그려진 모든 상자와 견줘서,
 * 바닥·단·시설에 먼저 닿으면(좌석이 가려져 있으면) 아무것도 고르지 않는다.
 */
function pickSeat(model: Model, view: View, aspect: number, screenX: number, screenY: number): SeatSpot | null {
  const forward = normalize(subtract(view.target, view.eye));
  const right = normalize(cross(forward, [0, 1, 0]));
  const up = cross(right, forward);
  const reach = Math.tan(view.fov / 2);
  const ray = normalize([0, 1, 2].map(axis =>
    forward[axis] + right[axis] * screenX * reach * aspect + up[axis] * screenY * reach) as Vec3);
  const boxes = model.instances;
  let nearest: SeatKey | null = null;
  let nearestAt = Infinity;
  for (let index = 0; index < model.owners.length; index += 1) {
    const at = index * INSTANCE_FLOATS;
    const owner = model.owners[index];
    let enter = 0;
    let leave = nearestAt;
    for (let axis = 0; axis < 3 && enter <= leave; axis += 1) {
      // 좌석 사이 틈을 눌러도 잡히게, 좌석은 그려진 크기보다 넓은 한 칸 전체로 본다
      const half = owner && axis !== 1 ? 0.5 : boxes[at + 3 + axis] / 2;
      const a = (boxes[at + axis] - half - view.eye[axis]) / ray[axis];
      const b = (boxes[at + axis] + half - view.eye[axis]) / ray[axis];
      enter = Math.max(enter, Math.min(a, b));
      leave = Math.min(leave, Math.max(a, b));
    }
    // 앉아 있는 좌석처럼 시선이 상자 안에서 시작하는 것은 건너뛴다
    if (enter <= leave && enter > 0.05 && enter < nearestAt) {
      nearest = owner;
      nearestAt = enter;
    }
  }
  return nearest ? model.seats.get(nearest) ?? null : null;
}

export function SeatMap3DPreview({ draft, derivation }: { draft: SeatMapDraft; derivation: SeatDerivation }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const scene = useRef<Scene | null>(null);
  const model = useMemo(() => buildModel(draft, derivation), [draft, derivation]);
  const camera = useRef<Camera>({ yaw: 0, pitch: 0.6, distance: model.radius * FIT_DISTANCE });
  const look = useRef<SeatLook>({ key: null, yaw: 0, pitch: 0, fov: SEAT_FOV });
  const latest = useRef(model);
  const fitted = useRef(model.radius);
  const drag = useRef<{ x: number; y: number; startX: number; startY: number } | null>(null);
  const frame = useRef(0);
  const [unsupported, setUnsupported] = useState(false);
  const [seatKeyInView, setSeatKeyInView] = useState<SeatKey | null>(null);
  // 배치가 바뀌어 그 좌석이 없어지면 전체 보기로 돌아간다
  const seatInView = seatKeyInView ? model.seats.get(seatKeyInView) : undefined;

  function draw() {
    cancelAnimationFrame(frame.current);
    frame.current = requestAnimationFrame(() => {
      const current = scene.current;
      const element = canvas.current;
      if (!current || !element) return;
      const { gl } = current;
      const ratio = Math.min(window.devicePixelRatio || 1, 2);
      const width = Math.max(1, Math.round(element.clientWidth * ratio));
      const height = Math.max(1, Math.round(element.clientHeight * ratio));
      if (element.width !== width || element.height !== height) {
        element.width = width;
        element.height = height;
      }
      const view = viewOf(latest.current, camera.current, look.current);
      gl.viewport(0, 0, width, height);
      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
      gl.uniformMatrix4fv(current.viewProjection, false,
        multiply(perspective(view.fov, width / height, view.near, view.far), lookAt(view.eye, view.target)));
      gl.drawArraysInstanced(gl.TRIANGLES, 0, 36, current.count);
    });
  }

  function sitAt(key: SeatKey | null) {
    look.current = { key, yaw: 0, pitch: 0, fov: SEAT_FOV };
    setSeatKeyInView(key);
    draw();
  }

  useEffect(() => {
    const element = canvas.current;
    if (!element) return;
    scene.current = createScene(element);
    if (!scene.current) {
      setUnsupported(true);
      return;
    }
    const observer = new ResizeObserver(draw);
    observer.observe(element);
    return () => {
      observer.disconnect();
      cancelAnimationFrame(frame.current);
      scene.current?.gl.getExtension('WEBGL_lose_context')?.loseContext();
      scene.current = null;
    };
  }, []);

  useEffect(() => {
    latest.current = model;
    if (look.current.key && !model.seats.has(look.current.key)) look.current.key = null;
    const current = scene.current;
    if (!current) return;
    if (fitted.current !== model.radius) {
      fitted.current = model.radius;
      camera.current.distance = model.radius * FIT_DISTANCE;
    }
    current.gl.bindBuffer(current.gl.ARRAY_BUFFER, current.instances);
    current.gl.bufferData(current.gl.ARRAY_BUFFER, model.instances, current.gl.DYNAMIC_DRAW);
    current.count = model.instances.length / INSTANCE_FLOATS;
    draw();
  }, [model]);

  /** 끌기: 전체 보기에서는 배치도를 돌리고, 좌석 시점에서는 고개를 돌린다 (화면을 잡아끄는 방향) */
  function turn(dx: number, dy: number) {
    if (look.current.key) {
      look.current.yaw += dx;
      look.current.pitch = Math.min(MAX_LOOK_PITCH, Math.max(-MAX_LOOK_PITCH, look.current.pitch + dy));
    } else {
      camera.current.yaw -= dx;
      camera.current.pitch = Math.min(MAX_PITCH, Math.max(MIN_PITCH, camera.current.pitch + dy));
    }
    draw();
  }

  function pointerMove(event: PointerEvent<HTMLCanvasElement>) {
    const from = drag.current;
    if (!from) return;
    const scale = look.current.key ? 0.4 : 1;
    turn((event.clientX - from.x) * 0.008 * scale, (event.clientY - from.y) * 0.006 * scale);
    drag.current = { ...from, x: event.clientX, y: event.clientY };
  }

  function pointerUp(event: PointerEvent<HTMLCanvasElement>) {
    const from = drag.current;
    drag.current = null;
    if (!from || Math.hypot(event.clientX - from.startX, event.clientY - from.startY) > CLICK_SLOP) return;
    const bounds = event.currentTarget.getBoundingClientRect();
    const spot = pickSeat(latest.current, viewOf(latest.current, camera.current, look.current), bounds.width / bounds.height,
      ((event.clientX - bounds.left) / bounds.width) * 2 - 1, 1 - ((event.clientY - bounds.top) / bounds.height) * 2);
    if (spot) sitAt(spot.key);
  }

  function zoom(factor: number) {
    if (look.current.key) {
      look.current.fov = Math.min(MAX_SEAT_FOV, Math.max(MIN_SEAT_FOV, look.current.fov * factor));
    } else {
      camera.current.distance = Math.min(model.radius * 8, Math.max(4, camera.current.distance * factor));
    }
    draw();
  }
  const zoomNow = useRef(zoom);
  zoomNow.current = zoom;

  // 휠은 확대에만 쓰고 페이지는 따라 움직이지 않게 한다 (React의 onWheel은 passive라 막을 수 없다)
  useEffect(() => {
    const element = canvas.current;
    if (!element) return;
    const onWheel = (event: WheelEvent) => {
      event.preventDefault();
      zoomNow.current(event.deltaY > 0 ? 1.1 : 0.9);
    };
    element.addEventListener('wheel', onWheel, { passive: false });
    return () => element.removeEventListener('wheel', onWheel);
  }, [unsupported]);

  return (
    <div className="flex h-full min-h-0 flex-col">
      <div className="flex h-10 shrink-0 items-center gap-3 border-b border-stone-200 bg-white px-4 text-sm text-stone-700" aria-live="polite">
        {seatInView ? (
          <>
            <p className="min-w-0 flex-1 truncate font-semibold text-stone-900" title={seatInView.name}>{seatInView.name}</p>
            <button type="button" onClick={() => sitAt(null)} className={`${ghostButton} shrink-0 py-1`}>전체 보기로</button>
          </>
        ) : <p className="min-w-0 flex-1 truncate">끌어서 돌리고 휠로 확대해요. 좌석을 누르면 그 자리에서 무대가 어떻게 보이는지 볼 수 있어요.</p>}
      </div>
      {unsupported
        ? <p role="alert" className="m-6 rounded-xl border border-stone-200 bg-white px-4 py-3 text-sm text-stone-700">이 브라우저에서는 3D 미리보기를 쓸 수 없어요.</p>
        : <canvas ref={canvas} role="img" tabIndex={0}
          aria-label={seatInView
            ? `${seatInView.name}에서 본 무대. 방향키로 둘러보고 Esc로 전체 보기로 돌아가요.`
            : `좌석 배치 3D 미리보기. 좌석 ${derivation.seats.length.toLocaleString('ko-KR')}석, 구역 ${draft.sections.length}개. 방향키로 돌리고 +, - 로 확대해요.`}
          style={{ touchAction: 'none' }} className="block min-h-0 w-full flex-1 cursor-grab focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-amber-600"
          onPointerDown={event => {
            event.currentTarget.setPointerCapture(event.pointerId);
            drag.current = { x: event.clientX, y: event.clientY, startX: event.clientX, startY: event.clientY };
          }}
          onPointerMove={pointerMove} onPointerUp={pointerUp} onPointerCancel={() => { drag.current = null; }}
          onKeyDown={event => {
            if (event.key === 'ArrowLeft') turn(0.1, 0);
            else if (event.key === 'ArrowRight') turn(-0.1, 0);
            else if (event.key === 'ArrowUp') turn(0, 0.08);
            else if (event.key === 'ArrowDown') turn(0, -0.08);
            else if (event.key === '+' || event.key === '=') zoom(0.9);
            else if (event.key === '-') zoom(1.1);
            else if (event.key === 'Escape' && look.current.key) sitAt(null);
            else return;
            event.preventDefault();
          }} />}
    </div>
  );
}
