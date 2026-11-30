import { useEffect, useId, useRef, useState } from 'react';
import { X } from 'lucide-react';
import { imageFileProblem, isAllowedImageUrl, uploadErrorMessage, uploadImage } from '../../api/uploads';
import { ImageDropButton } from './ImageDropButton';

const defaultLabel = 'block text-xs font-black text-stone-700';
const defaultInput = 'w-full rounded-xl border border-stone-300 bg-white px-3 py-2 text-sm focus:outline-none focus:border-stone-900';

/**
 * [공통] 이미지 한 장: 파일을 올리거나 이미지 주소를 직접 쓴다. 폼에는 어느 쪽이든 주소 문자열 하나만 넘긴다.
 * preview를 끄면 화면 다른 곳의 큰 미리보기(예: 포스터 영역)를 쓴다.
 */
export function ImageUploadField({
  label, value, onChange, hint, preview = true, inputClassName = defaultInput, labelClassName = defaultLabel,
}: {
  label: string;
  value: string;
  onChange: (url: string) => void;
  hint?: string;
  preview?: boolean;
  inputClassName?: string;
  labelClassName?: string;
}) {
  const id = useId();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const url = value.trim();
  // 업로드가 끝난 시점의 폼 상태 위에 주소를 넣도록, 그 사이 다시 그려진 최신 onChange를 쓴다
  const latestOnChange = useRef(onChange);
  latestOnChange.current = onChange;
  const input = useRef<HTMLInputElement>(null);
  useEffect(() => {
    input.current?.setCustomValidity(url && !isAllowedImageUrl(url)
      ? 'http:// 또는 https://로 시작하는 이미지 주소를 넣거나, 파일을 올려 주세요.' : '');
  }, [url]);

  async function upload(files: File[]) {
    const file = files[0];
    const problem = imageFileProblem(file);
    if (problem) {
      setError(problem);
      return;
    }
    setError('');
    setBusy(true);
    try {
      const uploaded = await uploadImage(file);
      latestOnChange.current(uploaded);
    } catch (e) {
      setError(uploadErrorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div role="group" aria-labelledby={`${id}-label`} className="min-w-0 space-y-2">
      <span id={`${id}-label`} className={labelClassName}>{label}</span>
      <div className={preview && url ? 'flex items-stretch gap-3' : ''}>
        {preview && url && <Thumbnail key={url} url={url} onRemove={() => onChange('')} />}
        <div className="min-w-0 flex-1">
          <ImageDropButton busy={busy} busyText="이미지를 올리는 중…" onFiles={files => void upload(files)}
            describedBy={hint ? `${id}-hint` : undefined} />
        </div>
      </div>
      <label className="block space-y-1">
        <span className="block text-[11px] font-bold text-stone-500">또는 이미지 주소 입력</span>
        {/* type="url"이면 브라우저가 올린 파일 경로(/uploads/...)를 형식 오류로 보고 폼 검사(reportValidity)를 막는다.
            서버와 같은 규칙(isAllowedImageUrl)으로 직접 검사한다 */}
        <input ref={input} type="text" inputMode="url" autoComplete="off" spellCheck={false} maxLength={500}
          value={value} disabled={busy} placeholder="https://"
          onChange={event => { setError(''); onChange(event.target.value); }} className={inputClassName} />
      </label>
      {hint && <p id={`${id}-hint`} className="text-[11px] text-stone-500">{hint}</p>}
      {error && <p role="alert" className="text-xs font-bold text-rose-700">{error}</p>}
    </div>
  );
}

function Thumbnail({ url, onRemove }: { url: string; onRemove: () => void }) {
  const [failed, setFailed] = useState(false);
  const allowed = isAllowedImageUrl(url);
  return (
    <figure className="relative size-20 flex-shrink-0 overflow-hidden rounded-xl border border-stone-200 bg-stone-100">
      {allowed && !failed
        ? <img src={url} alt="선택한 이미지 미리보기" referrerPolicy="no-referrer" onError={() => setFailed(true)}
          className="size-full object-cover" />
        : <figcaption className="flex size-full items-center justify-center p-1 text-center text-[10px] font-bold text-stone-500">
          {allowed ? '불러올 수 없는 이미지' : '주소를 확인해 주세요'}
        </figcaption>}
      <button type="button" onClick={onRemove} aria-label="이미지 지우기"
        className="absolute right-1 top-1 rounded-full bg-white/90 p-1.5 text-stone-700 shadow hover:bg-white cursor-pointer focus-visible:outline-2 focus-visible:outline-amber-600">
        <X aria-hidden className="size-4" />
      </button>
    </figure>
  );
}
