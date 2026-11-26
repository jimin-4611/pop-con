import type { SeatMapAnalysis } from '../../api/partner';
import {
  CANVAS, GRADE_COLORS, GradeDraft, ImageBox, SECTION_EXTRAS, SectionDraft, StageDraft, TABLE_PITCH, seatPoints, sectionSize, uid,
} from './eventDraft';

/** 배치도 사진: 줄여서 저장·전송한다. 긴 변 기준 픽셀 */
const MAX_EDGE = 1280;
const JPEG_QUALITY = 0.82;
const MAX_FILE_BYTES = 15 * 1024 * 1024;
const ACCEPTED = ['image/jpeg', 'image/png', 'image/webp'];

export const PHOTO_ACCEPT = ACCEPTED.join(',');

export interface LoadedPhoto {
  dataUrl: string;
  width: number;
  height: number;
}

/** 사진 파일을 긴 변 maxEdge px(기본 1280) JPEG로 줄인다. 잘못된 파일이면 사용자에게 보여 줄 문장으로 throw */
export async function loadPhoto(file: File, maxEdge = MAX_EDGE): Promise<LoadedPhoto> {
  if (!ACCEPTED.includes(file.type)) throw new Error('JPG, PNG, WEBP 사진만 올릴 수 있어요.');
  if (file.size > MAX_FILE_BYTES) throw new Error('사진은 15MB까지 올릴 수 있어요.');
  let bitmap: ImageBitmap;
  try {
    bitmap = await createImageBitmap(file);
  } catch {
    throw new Error('사진을 열지 못했어요. 다른 파일로 시도해 주세요.');
  }
  const scale = Math.min(1, maxEdge / Math.max(bitmap.width, bitmap.height));
  const width = Math.max(1, Math.round(bitmap.width * scale));
  const height = Math.max(1, Math.round(bitmap.height * scale));
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const context = canvas.getContext('2d');
  if (!context) throw new Error('이 브라우저에서는 사진을 처리할 수 없어요.');
  context.fillStyle = '#ffffff';
  context.fillRect(0, 0, width, height);
  context.drawImage(bitmap, 0, 0, width, height);
  bitmap.close();
  return { dataUrl: canvas.toDataURL('image/jpeg', JPEG_QUALITY), width, height };
}

/** data URL에서 사진 크기를 다시 읽는다 (저장된 사진으로 분석할 때) */
export function photoSize(dataUrl: string): Promise<{ width: number; height: number }> {
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => resolve({ width: image.naturalWidth, height: image.naturalHeight });
    image.onerror = () => reject(new Error('저장된 사진을 읽지 못했어요. 사진을 다시 넣어 주세요.'));
    image.src = dataUrl;
  });
}

/** 사진을 캔버스 안에 비율대로 꽉 맞춘 위치 (칸) */
export function fitBox(width: number, height: number): ImageBox {
  const scale = Math.min(CANVAS.cols / width, CANVAS.rows / height);
  const w = width * scale;
  const h = height * scale;
  return { x: (CANVAS.cols - w) / 2, y: (CANVAS.rows - h) / 2, w, h };
}

function median(values: number[]): number {
  if (values.length === 0) return 1;
  const sorted = [...values].sort((a, b) => a - b);
  const mid = Math.floor(sorted.length / 2);
  return sorted.length % 2 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}

/** 구역의 화면상 중심 (회전까지 적용). 구역을 사진 속 자리에 맞출 때 쓴다 */
function visualCenter(section: SectionDraft): { x: number; y: number } {
  const points = seatPoints(section);
  const size = sectionSize(section);
  const xs = points.map((p) => p.x);
  const ys = points.map((p) => p.y);
  const px = section.x + size.w / 2;
  const py = section.y + size.h / 2;
  const bx = points.length ? (Math.min(...xs) + Math.max(...xs)) / 2 : px;
  const by = points.length ? (Math.min(...ys) + Math.max(...ys)) / 2 : py;
  const rad = (section.rotation * Math.PI) / 180;
  return {
    x: px + (bx - px) * Math.cos(rad) - (by - py) * Math.sin(rad),
    y: py + (bx - px) * Math.sin(rad) + (by - py) * Math.cos(rad),
  };
}

export interface PhotoLayout {
  sections: SectionDraft[];
  grades: GradeDraft[];
  stage: StageDraft;
  box: ImageBox;
  /** 이름이 맞는 등급이 없어 새로 만든 등급 이름 */
  addedGrades: string[];
}

/**
 * 사진 분석 결과 → 편집기 구역.
 * 좌석 한 칸이 캔버스 한 칸이 되도록 사진 크기를 맞춘 뒤(사진 속 좌석 간격의 중앙값 기준),
 * 구역을 사진 속 자리에 놓는다. 사진도 같은 위치·크기로 깔아서 따라 고칠 수 있게 한다.
 */
export function layoutFromAnalysis(
  analysis: SeatMapAnalysis,
  photo: { width: number; height: number },
  grades: GradeDraft[],
  currentStage: StageDraft,
): PhotoLayout {
  const fit = fitBox(photo.width, photo.height);

  const cellsPerSeat = analysis.sections
    .filter((s) => s.kind === 'SEATS')
    .map((s) => {
      const longest = Math.max(s.seatsPerRow, ...s.rowSeats.filter((n) => n > 0));
      const sideways = Math.abs(Math.sin((s.rotation * Math.PI) / 180)) > 0.7;
      const across = sideways ? s.rows : longest;
      return across > 0 && s.width > 0 ? (s.width * fit.w) / across : 0;
    })
    .filter((v) => v > 0);
  const k = clamp(1 / median(cellsPerSeat), 0.3, 3);
  const cx = CANVAS.cols / 2;
  const cy = CANVAS.rows / 2;
  const box: ImageBox = { x: cx + (fit.x - cx) * k, y: cy + (fit.y - cy) * k, w: fit.w * k, h: fit.h * k };

  const nextGrades = [...grades];
  const addedGrades: string[] = [];
  const gradeIdFor = (name: string): string => {
    const wanted = name.trim().toLowerCase();
    const found = nextGrades.find((g) => g.name.trim().toLowerCase() === wanted);
    if (found) return found.id;
    if (nextGrades.length < GRADE_COLORS.length) {
      const grade = { id: uid(), name: name.trim(), price: 0 };
      nextGrades.push(grade);
      addedGrades.push(grade.name);
      return grade.id;
    }
    return nextGrades[0]?.id ?? '';
  };

  const sections = analysis.sections.map((s) => {
    const rowSeats: Record<string, number> = {};
    const uniform = s.rowSeats.length === 0 || s.rowSeats.every((n) => n === s.seatsPerRow || n <= 0);
    if (!uniform) {
      s.rowSeats.slice(0, s.rows).forEach((n, r) => {
        if (n > 0) rowSeats[String(r)] = n;
      });
    }
    const base: SectionDraft = {
      ...SECTION_EXTRAS,
      id: uid(),
      name: s.name,
      rows: s.rows,
      seatsPerRow: s.seatsPerRow,
      gradeId: gradeIdFor(s.gradeName),
      x: 0,
      y: 0,
      rotation: Math.round(s.rotation / 5) * 5 % 360,
      removed: [],
      curve: Math.round(s.curve / 5) * 5,
      fan: s.fan && s.curve !== 0,
      rowSeats,
      savedCurve: 0,
    };
    // 스탠딩은 사진 속 크기(칸)를 그대로, 테이블은 테이블 수로 크기를 정한다
    const section: SectionDraft = s.kind === 'STANDING'
      ? {
          ...base, kind: 'standing', curve: 0, fan: false, rowSeats: {}, capacity: s.capacity,
          seatsPerRow: Math.max(2, Math.round(s.width * box.w)),
          rows: Math.max(2, Math.round(s.height * box.h)),
        }
      : s.kind === 'TABLE'
        ? {
            ...base, kind: 'table', curve: 0, fan: false, rowSeats: {}, tableSeats: Math.max(1, s.tableSeats),
            // 모델이 센 테이블 수를 쓰고, 세지 못했으면(0) 사진 속 크기로 어림한다
            seatsPerRow: s.seatsPerRow > 0 ? s.seatsPerRow : Math.max(1, Math.round((s.width * box.w) / TABLE_PITCH)),
            rows: s.rows > 0 ? s.rows : Math.max(1, Math.round((s.height * box.h) / TABLE_PITCH)),
          }
        : base;
    const center = visualCenter(section);
    const targetX = box.x + s.centerX * box.w;
    const targetY = box.y + s.centerY * box.h;
    return {
      ...section,
      x: clamp(Math.round(targetX - center.x), 0, CANVAS.cols - 1),
      y: clamp(Math.round(targetY - center.y), 0, CANVAS.rows - 1),
    };
  });

  const st = analysis.stage;
  const stage: StageDraft = st.found
    ? {
        ...currentStage,
        x: clamp(Math.round(box.x + st.left * box.w), 0, CANVAS.cols - 2),
        y: clamp(Math.round(box.y + st.top * box.h), 0, CANVAS.rows - 1),
        w: clamp(Math.round((st.right - st.left) * box.w), 2, CANVAS.cols),
        h: clamp(Math.round((st.bottom - st.top) * box.h), 1, CANVAS.rows),
      }
    : currentStage;

  return { sections, grades: nextGrades, stage, box, addedGrades };
}
