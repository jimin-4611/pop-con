// [T-02] 좌석 배치도 이미지로 초안 만들기(AI)
// 좌석 네모는 사진에서 계산으로 찾고(seatScan), AI는 구역 이름·등급·무대·시설을 한 번 읽는 데만 쓴다.
// 계산으로 가려내지 못한 구역만 그 부분을 잘라 키워(기울어진 구역은 반듯하게 돌려) AI가 센다.
// 사진 위에 AI 포인터와 구역 상자를 겹쳐 그려, 지금 무엇을 읽고 있는지 보여 준다.
import { useEffect, useRef, useState } from 'react';
import { Check, ImageUp, LoaderCircle, MousePointer2, Sparkles, TriangleAlert, X } from 'lucide-react';
import { analyzeSeatMapImage, countSeatMapSection } from '../../api/seatMap';
import {
  SEAT_MAP_AI_IMAGE_MAX_BYTES, SEAT_MAP_AI_IMAGE_TYPES, deriveSeats, fromAnalysis, normalizeSeatStarts,
  type AnalysisSection, type ImageSize, type SeatMapAnalysis, type SeatMapDraft,
} from './model';
import { scanSeats, seatsBySection, type FoundSeat, type SectionSeats } from './seatScan';
import { ghostButton, iconButton, primaryButton } from './styles';
import { measureFacilities } from './wallScan';

/** 서버는 JPG·PNG·WEBP만 받는다. GIF는(확장자만 jpg인 것도) 여기서 PNG로 바꿔 보낸다 */
async function asUploadable(file: File): Promise<File> {
  const head = new Uint8Array(await file.slice(0, 3).arrayBuffer());
  if (head[0] !== 0x47 || head[1] !== 0x49 || head[2] !== 0x46) return file;
  const bitmap = await createImageBitmap(file);
  const canvas = document.createElement('canvas');
  canvas.width = bitmap.width;
  canvas.height = bitmap.height;
  canvas.getContext('2d')?.drawImage(bitmap, 0, 0);
  bitmap.close();
  const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, 'image/png'));
  if (!blob) throw new Error('이미지를 읽지 못했어요. JPG나 PNG로 바꿔서 다시 올려 주세요.');
  if (blob.size > SEAT_MAP_AI_IMAGE_MAX_BYTES) throw new Error('이미지를 PNG로 바꾸니 5MB를 넘어요. 더 작은 이미지로 올려 주세요.');
  return new File([blob], `${file.name.replace(/\.[^.]+$/, '')}.png`, { type: 'image/png' });
}

const PICKABLE_TYPES: readonly string[] = [...SEAT_MAP_AI_IMAGE_TYPES, 'image/gif'];

/** 구역을 잘라 보낼 때 긴 변의 크기(px). 좌석 하나가 또렷이 보일 만큼 키운다 */
const SECTION_CROP_SIDE = 1400;
/** 구역 상자 둘레에 붙이는 여백 (사진 긴 변에 대한 비율). 상자가 조금 어긋나도 끝 열이 잘리지 않게 */
const SECTION_CROP_PAD = 0.03;
/** 한꺼번에 세는 구역 수 */
const SECTION_COUNT_PARALLEL = 3;
/** 구역 하나를 최대 몇 번 세어 보는지 */
const SECTION_COUNT_TRIES = 3;
/** 사진에서 센 좌석 수가 AI가 읽은 수의 이 범위(배)를 벗어나면 좌석을 제대로 못 찾은 것으로 본다 */
const SCAN_TRUST_RANGE = [0.5, 2] as const;
/** 사진에서 센 구역을 하나씩 보여 주는 간격 (ms) */
const POINTER_STEP_MS = 350;
/** 무대 쪽 변을 위로 올리려면 반시계 방향으로 돌려야 하는 각도 */
const FRONT_TURN = { TOP: 0, RIGHT: 90, BOTTOM: 180, LEFT: -90 } as const;

/** 구역 하나를 잘라 무대 쪽이 위가 되게 돌리고 키운 PNG. 기울어진 구역은 기울기만큼 되돌려 열이 가로로 놓이게 한다 */
async function cropSection(bitmap: ImageBitmap, section: AnalysisSection): Promise<Blob | null> {
  const { left, top, right, bottom } = section.box;
  const boxWidth = (right - left) * bitmap.width;
  const boxHeight = (bottom - top) * bitmap.height;
  const sideways = section.frontEdge === 'LEFT' || section.frontEdge === 'RIGHT';
  const pad = SECTION_CROP_PAD * Math.max(bitmap.width, bitmap.height);
  const width = (sideways ? boxHeight : boxWidth) + pad * 2;
  const height = (sideways ? boxWidth : boxHeight) + pad * 2;
  const zoom = SECTION_CROP_SIDE / Math.max(width, height);
  const canvas = document.createElement('canvas');
  canvas.width = Math.round(width * zoom);
  canvas.height = Math.round(height * zoom);
  const context = canvas.getContext('2d');
  if (!context) return null;
  context.fillStyle = '#ffffff';
  context.fillRect(0, 0, canvas.width, canvas.height);
  context.imageSmoothingQuality = 'high';
  context.translate(canvas.width / 2, canvas.height / 2);
  // 캔버스의 rotate는 시계 방향이 양수라 부호를 뒤집는다
  context.rotate((-((section.rotation ?? 0) + FRONT_TURN[section.frontEdge]) * Math.PI) / 180);
  context.scale(zoom, zoom);
  context.drawImage(bitmap, -((left + right) / 2) * bitmap.width, -((top + bottom) / 2) * bitmap.height);
  return new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
}

/** 구역 하나의 진행 상태. seats는 다시 센 좌석 수 */
type Mark = { state: 'found' | 'counting' | 'done' | 'unsure' | 'kept'; seats?: number };
interface Pointer { x: number; y: number; label: string }
interface Progress {
  /** 첫 단계에서 읽은 배치도 (구역 상자를 그리는 데 쓴다). 아직이면 null */
  analysis: SeatMapAnalysis | null;
  marks: Mark[];
  pointer: Pointer;
  log: string[];
  /** 사진에서 계산으로 찾은 좌석 (사진 픽셀)과 좌석 한 변의 크기 */
  dots: FoundSeat[];
  dotSize: number;
}

type Phase =
  | { step: 'pick' }
  | { step: 'loading' }
  | { step: 'done'; analysis: SeatMapAnalysis; draft: SeatMapDraft | null }
  | { step: 'error'; message: string };

interface Props {
  onClose(): void;
  onApply(draft: SeatMapDraft): void;
}

/** 사진에서 엉뚱하게 잡히기 쉬운 시설: 벽과 문 */
const STRUCTURE_TYPES: readonly string[] = ['WALL', 'ENTRANCE', 'EXIT'];
const sectionTitle = (section: AnalysisSection) => [section.floor, section.name].filter(Boolean).join(' ') || '구역';
const seatsOf = (rowSeats: readonly number[]) => rowSeats.reduce((sum, n) => sum + n, 0);
/** 전체를 살펴보는 동안 포인터가 도는 자리 (사진 비율) */
const SCAN_PATH: readonly [number, number][] = [[0.5, 0.12], [0.2, 0.35], [0.5, 0.4], [0.8, 0.35], [0.78, 0.7], [0.5, 0.75], [0.22, 0.7]];

export function AiImportDialog({ onClose, onApply }: Props) {
  const dialog = useRef<HTMLDialogElement>(null);
  const request = useRef<AbortController | null>(null);
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState('');
  const [size, setSize] = useState<ImageSize>({ width: 0, height: 0 });
  const [phase, setPhase] = useState<Phase>({ step: 'pick' });
  const [progress, setProgress] = useState<Progress | null>(null);
  const [fileMessage, setFileMessage] = useState('');
  /** 벽·문은 빼고 좌석·무대만 가져올지 (사진에서 벽이 엉뚱하게 잡혔을 때) */
  const [skipStructure, setSkipStructure] = useState(false);

  useEffect(() => {
    dialog.current?.showModal();
    return () => request.current?.abort();
  }, []);

  useEffect(() => () => { if (preview) URL.revokeObjectURL(preview); }, [preview]);

  const isStructure = (type: string) => STRUCTURE_TYPES.includes(type);
  const wallCount = phase.step === 'done' ? phase.analysis.facilities.filter(facility => facility.type === 'WALL').length : 0;
  const structureCount = phase.step === 'done' ? phase.analysis.facilities.filter(facility => isStructure(facility.type)).length : 0;
  /** 적용할 초안. 벽·문을 빼기로 했으면 그것 없이 배치를 다시 만든다 (벽이 차지하던 빈 칸도 함께 없어진다) */
  const applied = (analysis: SeatMapAnalysis, draft: SeatMapDraft) => (skipStructure
    ? fromAnalysis({ ...analysis, facilities: analysis.facilities.filter(facility => !isStructure(facility.type)) }, size)
    : draft);

  function pick(next: File | undefined) {
    setPhase({ step: 'pick' });
    setSkipStructure(false);
    setProgress(null);
    if (!next) return;
    if (!PICKABLE_TYPES.includes(next.type)) {
      setFileMessage('JPG, PNG, WEBP, GIF 이미지만 올릴 수 있어요.');
      return;
    }
    if (next.size > SEAT_MAP_AI_IMAGE_MAX_BYTES) {
      setFileMessage('이미지는 5MB까지 올릴 수 있어요.');
      return;
    }
    setFileMessage('');
    setFile(next);
    setSize({ width: 0, height: 0 });
    setPreview(URL.createObjectURL(next));
  }

  async function analyze() {
    if (!file) return;
    const controller = new AbortController();
    request.current = controller;
    setPhase({ step: 'loading' });
    setProgress({ analysis: null, marks: [], dots: [], dotSize: 0, pointer: { x: 0.5, y: 0.5, label: '배치도 전체를 살펴보는 중' }, log: ['배치도 전체에서 구역·무대·시설을 찾고 있어요.'] });
    let scanStep = 0;
    const sweep = window.setInterval(() => {
      const [x, y] = SCAN_PATH[scanStep % SCAN_PATH.length];
      scanStep += 1;
      setProgress(current => current && { ...current, pointer: { ...current.pointer, x, y } });
    }, 1100);
    let bitmap: ImageBitmap | null = null;
    try {
      const upload = await asUploadable(file);
      // ① 좌석 네모는 계산으로 찾는다 (AI를 쓰지 않는다). 좌석이 너무 작거나 서로 붙어 찍힌 그림은 못 찾는다
      bitmap = await createImageBitmap(upload);
      const source = bitmap;
      const seatScan = scanSeats(source);
      setProgress(current => current && {
        ...current, dots: seatScan?.seats ?? [], dotSize: seatScan?.side ?? 0,
        log: [...current.log, seatScan
          ? `좌석 네모 ${seatScan.seats.length.toLocaleString('ko-KR')}개를 찾았어요. 사진 위 초록 점이 찾은 좌석이에요.`
          : '좌석이 작거나 서로 붙어 있어 하나씩 가려내지 못했어요. 더 크고 또렷한 그림이면 정확해져요. 이번에는 AI가 구역마다 세요.'],
      });
      // ② 구역 이름·등급·무대·시설은 AI가 한 번 읽는다
      const overview = await analyzeSeatMapImage(upload, controller.signal);
      window.clearInterval(sweep);
      if (!overview.seatMap || !overview.sections.length) {
        setPhase({ step: 'done', analysis: overview, draft: null });
        return;
      }
      const targets = overview.sections.map((section, index) => ({ section, index })).filter(({ section }) => section.kind === 'SEATS');
      setProgress(current => current && {
        ...current, analysis: overview, marks: overview.sections.map(() => ({ state: 'found' })),
        log: [...current.log, `구역 ${overview.sections.length}개를 찾았어요.`],
      });
      const recounted = new Map<number, number[]>();
      const doubtful: string[] = [];
      const settle = (index: number, mark: Mark, line: string) => setProgress(current => current && {
        ...current, marks: current.marks.map((old, at) => (at === index ? mark : old)), log: [...current.log, line],
      });

      // ③ 찾은 좌석을 구역에 나눠 담는다. AI가 읽은 값과 크게 어긋나는 구역은 좌석을 제대로 못 찾은 것이라 AI에게 넘긴다
      const counted = seatScan ? seatsBySection(seatScan, overview.sections, { width: source.width, height: source.height }) : [];
      const measured = new Map<number, SectionSeats>();
      const queue: typeof targets = [];
      for (const target of targets) {
        const { section, index } = target;
        const found = counted[index];
        const read = seatsOf(section.rowSeats);
        if (!found || (read > 0 && (found.seats.length < read * SCAN_TRUST_RANGE[0] || found.seats.length > read * SCAN_TRUST_RANGE[1]))) {
          queue.push(target);
          continue;
        }
        measured.set(index, found);
        const title = sectionTitle(section);
        setProgress(current => current && {
          ...current, pointer: { x: (found.box.left + found.box.right) / 2, y: (found.box.top + found.box.bottom) / 2, label: `${title} 좌석 세는 중` },
        });
        await new Promise(resolve => window.setTimeout(resolve, POINTER_STEP_MS));
        if (controller.signal.aborted) throw new DOMException('aborted', 'AbortError');
        settle(index, { state: 'done', seats: found.seats.length },
          `${title}: ${found.rowSeats.length}열 ${found.seats.length.toLocaleString('ko-KR')}석 · 사진에서 직접 셈${found.roughRows ? ' (열 구성은 어림)' : ''}`);
      }
      const loose = seatScan ? seatScan.seats.length - [...measured.values()].reduce((sum, found) => sum + found.seats.length, 0) : 0;
      // 구역에 담기지 못한 점(글자·기호를 좌석으로 잘못 본 것일 수 있다)은 사진에서 지운다
      const kept = [...measured.values()].flatMap(found => found.seats);
      const waiting = queue.length;
      setProgress(current => current && {
        ...current, dots: kept,
        log: waiting ? [...current.log, `구역 ${waiting}개는 사진에서 좌석을 가려내지 못해 AI가 확대해서 세요.`] : current.log,
      });

      // ④ 남은 구역만 잘라 키워 AI가 센다. 세지 못한 구역은 처음 읽은 값을 그대로 둔다
      const work = async () => {
        for (let next = queue.shift(); next; next = queue.shift()) {
          const { section, index } = next;
          const title = sectionTitle(section);
          const before = seatsOf(section.rowSeats);
          setProgress(current => current && {
            ...current, marks: current.marks.map((old, at) => (at === index ? { state: 'counting' } : old)),
            pointer: { x: (section.box.left + section.box.right) / 2, y: (section.box.top + section.box.bottom) / 2, label: `${title} 좌석 세는 중` },
          });
          try {
            const image = await cropSection(source, section);
            // 같은 그림을 두 번 세어 본다. 값이 다르면 한 번 더 세어 가운데 값을 쓰고 '확인 필요'로 표시한다
            const ask = async () => {
              if (!image) return null;
              try {
                const counted = await countSeatMapSection(image, section.rowSeats.length, controller.signal);
                return counted.rowSeats.length ? counted : null;
              } catch (error) {
                if (controller.signal.aborted) throw error;
                return null;
              }
            };
            let counts = (await Promise.all([ask(), ask()])).filter(count => count !== null);
            const same = () => new Set(counts.map(count => seatsOf(count.rowSeats))).size === 1;
            if (counts.length < SECTION_COUNT_TRIES - 1 || !same()) {
              const again = await ask();
              if (again) counts = [...counts, again];
            }
            if (counts.length) {
              const picked = [...counts].sort((x, y) => seatsOf(x.rowSeats) - seatsOf(y.rowSeats))[Math.floor(counts.length / 2)];
              const unsure = counts.length < 2 || !same();
              recounted.set(index, picked.rowSeats);
              if (unsure) doubtful.push(title);
              const seats = seatsOf(picked.rowSeats);
              const said = (n: number) => `${n.toLocaleString('ko-KR')}석`;
              settle(index, { state: unsure ? 'unsure' : 'done', seats }, unsure
                ? `${title}: ${picked.rowSeats.length}열 ${said(seats)} · 셀 때마다 값이 달라요 (${counts.map(count => said(seatsOf(count.rowSeats))).join(', ')}). 꼭 확인해 주세요.`
                : `${title}: ${picked.rowSeats.length}열 ${said(seats)}${seats === before ? '' : ` (처음 읽은 값 ${said(before)})`}`);
            } else {
              settle(index, { state: 'kept', seats: before }, `${title}: 다시 세지 못해 처음 읽은 ${before.toLocaleString('ko-KR')}석을 그대로 둬요.`);
            }
          } catch (error) {
            if (controller.signal.aborted) throw error;
            settle(index, { state: 'kept', seats: before }, `${title}: 다시 세지 못해 처음 읽은 ${before.toLocaleString('ko-KR')}석을 그대로 둬요.`);
          }
        }
      };
      await Promise.all(Array.from({ length: Math.min(SECTION_COUNT_PARALLEL, queue.length) }, work));

      // ⑤ 벽과 문도 사진에 그려진 자리로 맞춘다 (계산, AI를 쓰지 않는다)
      const structure = seatScan ? measureFacilities(seatScan, overview.facilities, { width: source.width, height: source.height }, overview.stage) : null;
      const analysis: SeatMapAnalysis = {
        ...overview,
        facilities: structure?.facilities ?? overview.facilities,
        stage: structure ? structure.stage : overview.stage,
        note: [
          `좌석 구역 ${targets.length}개 가운데 ${measured.size}개는 사진에서 직접 세고, ${recounted.size}개는 AI가 확대해서 셌어요.`,
          measured.size + recounted.size < targets.length ? '나머지는 처음 읽은 값이에요.' : '',
          !queue.length && loose > 0 ? `어느 구역에도 들지 않은 좌석 ${loose}개가 있어요. 빠진 구역이 없는지 확인해 주세요.` : '',
          structure && structure.walls + structure.doors > 0 ? `벽 ${structure.walls}곳과 문 ${structure.doors}곳은 사진에 그려진 자리에 맞췄어요.` : '',
          doubtful.length ? `셀 때마다 값이 달랐던 구역: ${doubtful.join(', ')}. 이 구역은 좌석 수를 꼭 확인해 주세요.` : '',
        ].filter(Boolean).join(' '),
        sections: overview.sections.map((section, index) => {
          const found = measured.get(index);
          if (found) {
            return {
              ...section, rowSeats: found.rowSeats, seatStarts: normalizeSeatStarts(section.seatStarts, found.rowSeats.length), rotation: found.rotation, box: found.box,
              ...(found.holes ? { holes: found.holes, rowPitch: found.rowPitch, seatPitch: found.seatPitch, rowShifts: found.rowShifts, curve: found.curve ?? 0, evenSeats: found.curve !== undefined } : {}),
            };
          }
          const rowSeats = recounted.get(index);
          return rowSeats ? { ...section, rowSeats, seatStarts: normalizeSeatStarts(section.seatStarts, rowSeats.length) } : section;
        }),
      };
      setProgress(current => current && { ...current, pointer: { ...current.pointer, label: '다 읽었어요' } });
      setPhase({ step: 'done', analysis, draft: fromAnalysis(analysis, size) });
    } catch (error) {
      if (controller.signal.aborted) {
        setPhase({ step: 'pick' });
        setProgress(null);
        return;
      }
      setPhase({ step: 'error', message: error instanceof Error ? error.message : '이미지를 읽지 못했어요. 잠시 후 다시 시도해 주세요.' });
    } finally {
      window.clearInterval(sweep);
      bitmap?.close();
      if (request.current === controller) request.current = null;
    }
  }

  function close() {
    request.current?.abort();
    dialog.current?.close();
    onClose();
  }

  const result = phase.step === 'done' && phase.draft ? deriveSeats(phase.draft) : null;
  const standing = phase.step === 'done' ? phase.analysis.sections.filter(section => section.kind === 'STANDING').length : 0;
  const loading = phase.step === 'loading';
  const counted = progress?.marks.filter(mark => mark.state === 'done' || mark.state === 'unsure' || mark.state === 'kept').length ?? 0;
  const toCount = progress?.analysis?.sections.filter(section => section.kind === 'SEATS').length ?? 0;

  return (
    <dialog ref={dialog} aria-labelledby="seatmap-ai-title" onCancel={event => { event.preventDefault(); close(); }}
      className="m-auto w-[min(44rem,calc(100vw-2rem))] rounded-2xl border border-stone-200 bg-white p-0 text-stone-900 shadow-xl backdrop:bg-stone-950/40">
      <div className="space-y-4 p-5">
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 id="seatmap-ai-title" className="flex items-center gap-1.5 text-lg font-bold"><Sparkles size={18} className="text-amber-600" />이미지로 자동 생성</h2>
            <p className="mt-1 text-sm text-stone-600">공연장 좌석 배치도 사진을 올리면 구역과 좌석 초안을 만들어 드려요. 만든 뒤에 꼭 확인하고 고쳐 주세요.</p>
          </div>
          <button type="button" aria-label="닫기" onClick={close} className={iconButton}><X size={16} /></button>
        </div>

        <label className={`${ghostButton} w-full py-3 ${loading ? 'pointer-events-none opacity-40' : ''}`}>
          <ImageUp size={16} />{file ? '다른 이미지 고르기' : '이미지 고르기'}
          <input type="file" accept={PICKABLE_TYPES.join(',')} className="sr-only" disabled={loading}
            onChange={event => { pick(event.target.files?.[0]); event.target.value = ''; }} />
        </label>
        <p className="text-xs text-stone-500">JPG·PNG·WEBP·GIF, 5MB까지</p>
        {fileMessage && <p role="alert" className="text-sm text-rose-700">{fileMessage}</p>}

        {preview && (
          <figure className="flex justify-center overflow-hidden rounded-xl border border-stone-200 bg-stone-50">
            {/* 사진과 똑같은 크기의 틀. 그 위에 구역 상자와 AI 포인터를 사진 비율(%)로 겹친다 */}
            <div className="relative inline-block max-w-full">
              <img src={preview} alt="올린 좌석 배치도 미리보기" className="block max-h-[22rem] max-w-full"
                onLoad={event => setSize({ width: event.currentTarget.naturalWidth, height: event.currentTarget.naturalHeight })} />
              {progress && (
                <div aria-hidden="true" className="pointer-events-none absolute inset-0 overflow-hidden">
                  {progress.dots.length > 0 && size.width > 0 && (
                    <svg viewBox={`0 0 ${size.width} ${size.height}`} className="absolute inset-0 h-full w-full">
                      {progress.dots.map((seat, index) => (
                        <circle key={index} cx={seat.x} cy={seat.y} r={Math.max(1, progress.dotSize * 0.22)} className="fill-emerald-500" />
                      ))}
                    </svg>
                  )}
                  {progress.analysis?.sections.map((section, index) => {
                    const mark = progress.marks[index];
                    if (!mark || section.kind !== 'SEATS') return null;
                    const tone = mark.state === 'counting' ? 'border-amber-500 bg-amber-300/25 animate-pulse'
                      : mark.state === 'done' ? 'border-emerald-600 bg-emerald-300/20'
                      : mark.state === 'unsure' ? 'border-amber-600 bg-amber-200/30'
                        : mark.state === 'kept' ? 'border-rose-500 bg-rose-300/15' : 'border-stone-500/70 border-dashed';
                    return (
                      <div key={index} className={`absolute rounded border-2 ${tone}`}
                        style={{
                          left: `${section.box.left * 100}%`, top: `${section.box.top * 100}%`,
                          width: `${(section.box.right - section.box.left) * 100}%`, height: `${(section.box.bottom - section.box.top) * 100}%`,
                        }}>
                        {mark.seats !== undefined && (
                          <span className={`absolute left-0 top-0 whitespace-nowrap rounded-br px-1 text-[10px] font-bold leading-4 text-white ${mark.state === 'done' ? 'bg-emerald-600' : mark.state === 'unsure' ? 'bg-amber-600' : 'bg-rose-500'}`}>
                            {mark.seats.toLocaleString('ko-KR')}석{mark.state === 'unsure' && ' ?'}
                          </span>
                        )}
                      </div>
                    );
                  })}
                  <div className="absolute transition-[left,top] duration-700 ease-in-out"
                    style={{ left: `${progress.pointer.x * 100}%`, top: `${progress.pointer.y * 100}%` }}>
                    <MousePointer2 size={22} className="fill-amber-400 text-stone-900 drop-shadow" />
                    <span className="absolute left-4 top-5 whitespace-nowrap rounded-full bg-stone-900 px-2 py-0.5 text-[11px] font-bold text-white shadow">
                      AI · {progress.pointer.label}
                    </span>
                  </div>
                </div>
              )}
            </div>
          </figure>
        )}

        <div aria-live="polite" className="space-y-2">
          {loading && (
            <p className="flex items-center gap-2 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2.5 text-sm">
              <LoaderCircle size={16} className="shrink-0 animate-spin" />
              {toCount ? `구역마다 좌석을 세고 있어요. (${counted}/${toCount})` : '배치도 전체를 살펴보고 있어요.'}
              {' '}그림에 따라 몇 분 걸릴 수 있어요.
            </p>
          )}
          {progress && progress.log.length > 0 && (
            <ol className="max-h-36 space-y-0.5 overflow-y-auto rounded-xl border border-stone-200 bg-white px-3 py-2 text-xs text-stone-700">
              {progress.log.map((line, index) => (
                <li key={index} className="flex items-start gap-1.5">
                  {line.includes('다시 세지 못해') || line.includes('값이 달라요')
                    ? <TriangleAlert size={12} className="mt-0.5 shrink-0 text-rose-600" />
                    : <Check size={12} className="mt-0.5 shrink-0 text-emerald-600" />}
                  <span>{line}</span>
                </li>
              ))}
            </ol>
          )}
          {phase.step === 'error' && <p role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2.5 text-sm text-rose-900">{phase.message}</p>}
          {phase.step === 'done' && (
            <div className="space-y-2 rounded-xl border border-stone-200 bg-stone-50 px-3 py-2.5 text-sm">
              {phase.analysis.note && <p>{phase.analysis.note}</p>}
              {result ? (
                <>
                  <p className="font-bold">
                    구역 {phase.draft!.sections.length}개 · 좌석 {result.seats.length.toLocaleString('ko-KR')}석
                    {standing > 0 && ` · 스탠딩 ${standing}곳`}
                  </p>
                  {structureCount > 0 && (
                    <label className="flex items-center gap-2">
                      <input type="checkbox" checked={skipStructure} onChange={e => setSkipStructure(e.target.checked)} />
                      <span>벽·문은 빼고 가져오기 (벽 {wallCount}개 · 문 {structureCount - wallCount}개)</span>
                    </label>
                  )}
                  <p className="text-xs text-stone-600">적용하면 지금 배치가 바뀌어요. 되돌리기로 돌아올 수 있어요. 등급 가격은 직접 넣어 주세요.</p>
                </>
              ) : (
                <p className="font-bold">좌석 배치를 찾지 못했어요. 다른 이미지로 다시 시도해 주세요.</p>
              )}
            </div>
          )}
        </div>

        <div className="flex flex-wrap justify-end gap-2">
          {loading
            ? <button type="button" onClick={() => request.current?.abort()} className={ghostButton}>분석 취소</button>
            : <button type="button" onClick={close} className={ghostButton}>닫기</button>}
          {phase.step === 'done' && phase.draft
            ? <button type="button" className={primaryButton} onClick={() => { onApply(applied(phase.analysis, phase.draft!)); dialog.current?.close(); }}>편집기에 적용</button>
            : <button type="button" disabled={!file || loading} onClick={() => void analyze()} className={primaryButton}>
              {phase.step === 'error' ? '다시 시도' : '분석 시작'}
            </button>}
        </div>
      </div>
    </dialog>
  );
}
