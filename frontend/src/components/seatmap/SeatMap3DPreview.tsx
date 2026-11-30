// [T-02] 좌석 배치 3D 미리보기 (보기 전용, WebGL2).
// 좌석은 층마다 평평하게 놓고, 배치도에 적힌 층(1층, 2층 …)만큼 위로 띄운다. 열 경사 같은 값은 지어내지 않는다.
import { useEffect, useMemo, useRef, useState, type PointerEvent } from 'react';
import {
  sectionCells, sectionRect, seatKey,
  type FacilityType, type Rect, type SeatDerivation, type SeatMapDraft, type SeatSection,
} from './model';
import { facilityColors } from './styles';

const FLOOR_LIFT = 4;
const FLOOR_SLAB = 0.3;
const SEAT_SIZE = 0.82;
const SEAT_HEIGHT = 0.5;
const FACILITY_HEIGHT: Record<FacilityType, number> = {
  STAGE: 1.2, WALL: 2.5, CONSOLE: 1, ENTRANCE: 0.1, EXIT: 0.1, PATH: 0.05, STANDING: 0.1,
};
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
 * 이미 겹쳐 그려진 층(1층을 2층이 둘러싼 그림)은 옮기지 않는다. 구역 id → 무대 방향 축으로 옮길 칸 수.
 */
function stackFloors(draft: SeatMapDraft, levelOf: (section: SeatSection) => number): { axis: 'x' | 'y'; shifts: Map<string, number> } {
  const shifts = new Map<string, number>();
  const rects = draft.sections.map(sectionRect);
  if (!rects.length) return { axis: 'y', shifts };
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
    below = [span[0] + shift, span[1] + shift];
  }
  return { axis, shifts };
}

interface Model { instances: Float32Array; center: Vec3; radius: number }

function buildModel(draft: SeatMapDraft, derivation: SeatDerivation): Model {
  const data: number[] = [];
  const low: Vec3 = [Infinity, 0, Infinity];
  const high: Vec3 = [-Infinity, 0, -Infinity];
  const box = (centerX: number, baseY: number, centerZ: number, width: number, height: number, depth: number, color: string) => {
    data.push(centerX, baseY + height / 2, centerZ, width, height, depth, ...rgb(color));
    low[0] = Math.min(low[0], centerX - width / 2);
    low[2] = Math.min(low[2], centerZ - depth / 2);
    high[0] = Math.max(high[0], centerX + width / 2);
    high[1] = Math.max(high[1], baseY + height);
    high[2] = Math.max(high[2], centerZ + depth / 2);
  };

  for (const facility of draft.facilities) {
    box(facility.x - 1 + facility.width / 2, 0, facility.y - 1 + facility.height / 2,
      facility.width, FACILITY_HEIGHT[facility.type], facility.height, facilityColors[facility.type].fill);
  }

  const gradeColors = new Map(draft.grades.map(grade => [grade.id, grade.color]));
  const seats = new Map(derivation.seats.map(seat => [seat.key, seat]));
  const levelOf = floorLevels(draft);
  const { axis, shifts } = stackFloors(draft, levelOf);
  for (const section of draft.sections) {
    const lift = (levelOf(section) - 1) * FLOOR_LIFT;
    const shift = shifts.get(section.id) ?? 0;
    const shiftX = axis === 'x' ? shift : 0;
    const shiftZ = axis === 'y' ? shift : 0;
    if (lift > 0) {
      const rect = sectionRect(section);
      box(rect.x - 1 + rect.width / 2 + shiftX, lift - FLOOR_SLAB, rect.y - 1 + rect.height / 2 + shiftZ,
        rect.width + 0.4, FLOOR_SLAB, rect.height + 0.4, '#a8a29e');
    }
    for (const cell of sectionCells(section)) {
      const seat = seats.get(seatKey(cell.x, cell.y));
      if (!seat || seat.sectionId !== section.id) continue;
      box(cell.x - 0.5 + shiftX, lift, cell.y - 0.5 + shiftZ, SEAT_SIZE, SEAT_HEIGHT, SEAT_SIZE, gradeColors.get(seat.gradeId) ?? '#a8a29e');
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
  return { instances: new Float32Array([...ground, ...data]), center, radius };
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

export function SeatMap3DPreview({ draft, derivation }: { draft: SeatMapDraft; derivation: SeatDerivation }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const scene = useRef<Scene | null>(null);
  const model = useMemo(() => buildModel(draft, derivation), [draft, derivation]);
  const camera = useRef<Camera>({ yaw: 0, pitch: 0.6, distance: model.radius * FIT_DISTANCE });
  const fitted = useRef(model.radius);
  const drag = useRef<{ x: number; y: number } | null>(null);
  const frame = useRef(0);
  const [unsupported, setUnsupported] = useState(false);
  const target = useRef<Vec3>(model.center);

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
      const { yaw, pitch, distance } = camera.current;
      const [x, y, z] = target.current;
      const eye: Vec3 = [
        x + distance * Math.sin(yaw) * Math.cos(pitch), y + distance * Math.sin(pitch), z + distance * Math.cos(yaw) * Math.cos(pitch),
      ];
      gl.viewport(0, 0, width, height);
      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
      gl.uniformMatrix4fv(current.viewProjection, false,
        multiply(perspective(0.8, width / height, 0.5, distance * 4 + 200), lookAt(eye, target.current)));
      gl.drawArraysInstanced(gl.TRIANGLES, 0, 36, current.count);
    });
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
    const current = scene.current;
    if (!current) return;
    target.current = model.center;
    if (fitted.current !== model.radius) {
      fitted.current = model.radius;
      camera.current.distance = model.radius * FIT_DISTANCE;
    }
    current.gl.bindBuffer(current.gl.ARRAY_BUFFER, current.instances);
    current.gl.bufferData(current.gl.ARRAY_BUFFER, model.instances, current.gl.DYNAMIC_DRAW);
    current.count = model.instances.length / INSTANCE_FLOATS;
    draw();
  }, [model]);

  function pointerMove(event: PointerEvent<HTMLCanvasElement>) {
    const from = drag.current;
    if (!from) return;
    const view = camera.current;
    view.yaw -= (event.clientX - from.x) * 0.008;
    view.pitch = Math.min(MAX_PITCH, Math.max(MIN_PITCH, view.pitch + (event.clientY - from.y) * 0.006));
    drag.current = { x: event.clientX, y: event.clientY };
    draw();
  }

  function zoom(factor: number) {
    const view = camera.current;
    view.distance = Math.min(model.radius * 8, Math.max(4, view.distance * factor));
    draw();
  }

  return (
    <div className="flex h-full min-h-0 flex-col">
      <p className="min-h-10 shrink-0 truncate border-b border-stone-200 bg-white px-4 py-2 text-sm text-stone-700">
        끌어서 돌리고 휠로 확대해요.
      </p>
      {unsupported
        ? <p role="alert" className="m-6 rounded-xl border border-stone-200 bg-white px-4 py-3 text-sm text-stone-700">이 브라우저에서는 3D 미리보기를 쓸 수 없어요.</p>
        : <canvas ref={canvas} role="img" tabIndex={0}
          aria-label={`좌석 배치 3D 미리보기. 좌석 ${derivation.seats.length.toLocaleString('ko-KR')}석, 구역 ${draft.sections.length}개. 방향키로 돌리고 +, - 로 확대해요.`}
          style={{ touchAction: 'none' }} className="block min-h-0 w-full flex-1 cursor-grab focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-amber-600"
          onPointerDown={event => { event.currentTarget.setPointerCapture(event.pointerId); drag.current = { x: event.clientX, y: event.clientY }; }}
          onPointerMove={pointerMove} onPointerUp={() => { drag.current = null; }} onPointerCancel={() => { drag.current = null; }}
          onWheel={event => zoom(event.deltaY > 0 ? 1.1 : 0.9)}
          onKeyDown={event => {
            const view = camera.current;
            if (event.key === 'ArrowLeft') view.yaw -= 0.1;
            else if (event.key === 'ArrowRight') view.yaw += 0.1;
            else if (event.key === 'ArrowUp') view.pitch = Math.min(MAX_PITCH, view.pitch + 0.08);
            else if (event.key === 'ArrowDown') view.pitch = Math.max(MIN_PITCH, view.pitch - 0.08);
            else if (event.key === '+' || event.key === '=') { zoom(0.9); return; }
            else if (event.key === '-') { zoom(1.1); return; }
            else return;
            event.preventDefault();
            draw();
          }} />}
    </div>
  );
}
