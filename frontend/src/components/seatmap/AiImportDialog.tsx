// [T-02] 좌석 배치도 이미지로 초안 만들기(AI)
import { useEffect, useRef, useState } from 'react';
import { ImageUp, LoaderCircle, Sparkles, X } from 'lucide-react';
import { analyzeSeatMapImage } from '../../api/seatMap';
import {
  SEAT_MAP_AI_IMAGE_MAX_BYTES, SEAT_MAP_AI_IMAGE_TYPES, deriveSeats, fromAnalysis,
  type ImageSize, type SeatMapAnalysis, type SeatMapDraft,
} from './model';
import { ghostButton, iconButton, primaryButton } from './styles';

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

type Phase =
  | { step: 'pick' }
  | { step: 'loading' }
  | { step: 'done'; analysis: SeatMapAnalysis; draft: SeatMapDraft | null }
  | { step: 'error'; message: string };

interface Props {
  onClose(): void;
  onApply(draft: SeatMapDraft): void;
}

export function AiImportDialog({ onClose, onApply }: Props) {
  const dialog = useRef<HTMLDialogElement>(null);
  const request = useRef<AbortController | null>(null);
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState('');
  const [size, setSize] = useState<ImageSize>({ width: 0, height: 0 });
  const [phase, setPhase] = useState<Phase>({ step: 'pick' });
  const [fileMessage, setFileMessage] = useState('');

  useEffect(() => {
    dialog.current?.showModal();
    return () => request.current?.abort();
  }, []);

  useEffect(() => () => { if (preview) URL.revokeObjectURL(preview); }, [preview]);

  function pick(next: File | undefined) {
    setPhase({ step: 'pick' });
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
    try {
      const analysis = await analyzeSeatMapImage(await asUploadable(file), controller.signal);
      const draft = analysis.seatMap && analysis.sections.length ? fromAnalysis(analysis, size) : null;
      setPhase({ step: 'done', analysis, draft });
    } catch (error) {
      if (controller.signal.aborted) {
        setPhase({ step: 'pick' });
        return;
      }
      setPhase({ step: 'error', message: error instanceof Error ? error.message : '이미지를 읽지 못했어요. 잠시 후 다시 시도해 주세요.' });
    } finally {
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

  return (
    <dialog ref={dialog} aria-labelledby="seatmap-ai-title" onCancel={event => { event.preventDefault(); close(); }}
      className="m-auto w-[min(32rem,calc(100vw-2rem))] rounded-2xl border border-stone-200 bg-white p-0 text-stone-900 shadow-xl backdrop:bg-stone-950/40">
      <div className="space-y-4 p-5">
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 id="seatmap-ai-title" className="flex items-center gap-1.5 text-lg font-bold"><Sparkles size={18} className="text-amber-600" />이미지로 자동 생성</h2>
            <p className="mt-1 text-sm text-stone-600">공연장 좌석 배치도 사진을 올리면 구역과 좌석 초안을 만들어 드려요. 만든 뒤에 꼭 확인하고 고쳐 주세요.</p>
          </div>
          <button type="button" aria-label="닫기" onClick={close} className={iconButton}><X size={16} /></button>
        </div>

        <label className={`${ghostButton} w-full py-3 ${phase.step === 'loading' ? 'pointer-events-none opacity-40' : ''}`}>
          <ImageUp size={16} />{file ? '다른 이미지 고르기' : '이미지 고르기'}
          <input type="file" accept={PICKABLE_TYPES.join(',')} className="sr-only" disabled={phase.step === 'loading'}
            onChange={event => { pick(event.target.files?.[0]); event.target.value = ''; }} />
        </label>
        <p className="text-xs text-stone-500">JPG·PNG·WEBP·GIF, 5MB까지</p>
        {fileMessage && <p role="alert" className="text-sm text-rose-700">{fileMessage}</p>}

        {preview && (
          <figure className="overflow-hidden rounded-xl border border-stone-200 bg-stone-50">
            <img src={preview} alt="올린 좌석 배치도 미리보기" className="max-h-64 w-full object-contain"
              onLoad={event => setSize({ width: event.currentTarget.naturalWidth, height: event.currentTarget.naturalHeight })} />
          </figure>
        )}

        <div aria-live="polite">
          {phase.step === 'loading' && (
            <p className="flex items-center gap-2 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2.5 text-sm">
              <LoaderCircle size={16} className="shrink-0 animate-spin" />이미지를 읽고 있어요. 1~2분쯤 걸릴 수 있어요.
            </p>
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
                  <p className="text-xs text-stone-600">적용하면 지금 배치가 바뀌어요. 되돌리기로 돌아올 수 있어요. 등급 가격은 직접 넣어 주세요.</p>
                </>
              ) : (
                <p className="font-bold">좌석 배치를 찾지 못했어요. 다른 이미지로 다시 시도해 주세요.</p>
              )}
            </div>
          )}
        </div>

        <div className="flex flex-wrap justify-end gap-2">
          {phase.step === 'loading'
            ? <button type="button" onClick={() => request.current?.abort()} className={ghostButton}>분석 취소</button>
            : <button type="button" onClick={close} className={ghostButton}>닫기</button>}
          {phase.step === 'done' && phase.draft
            ? <button type="button" className={primaryButton} onClick={() => { onApply(phase.draft!); dialog.current?.close(); }}>편집기에 적용</button>
            : <button type="button" disabled={!file || phase.step === 'loading'} onClick={() => void analyze()} className={primaryButton}>
              {phase.step === 'error' ? '다시 시도' : '분석 시작'}
            </button>}
        </div>
      </div>
    </dialog>
  );
}
