import { useId, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, X } from 'lucide-react';
import { imageFileProblem, isAllowedImageUrl, uploadErrorMessage, uploadImage } from '../../api/uploads';
import { ImageDropButton } from './ImageDropButton';

const defaultLabel = 'block text-xs font-black text-stone-700';
const defaultInput = 'w-full rounded-xl border border-stone-300 bg-white px-3 py-2 text-sm focus:outline-none focus:border-stone-900';
const iconButton = 'rounded-full bg-white/90 p-1.5 text-stone-700 shadow hover:bg-white cursor-pointer disabled:opacity-30 disabled:cursor-default focus-visible:outline-2 focus-visible:outline-amber-600';

/**
 * [공통] 이미지 여러 장: 순서를 지키고 첫 장이 대표. 파일로 올리거나 주소로 하나씩 더하고, 버튼으로 순서를 바꾸거나 지운다.
 */
export function ImageListUploadField({
  label, values, onChange, max, hint, inputClassName = defaultInput, labelClassName = defaultLabel,
}: {
  label: string;
  values: string[];
  onChange: (urls: string[]) => void;
  max: number;
  hint?: string;
  inputClassName?: string;
  labelClassName?: string;
}) {
  const id = useId();
  const [uploading, setUploading] = useState(0);
  const [errors, setErrors] = useState<string[]>([]);
  const [typed, setTyped] = useState('');
  // 업로드가 끝났을 때 그 사이에 바뀐 목록 위에 더하기 위해 최신 값과 onChange를 둔다
  const latest = useRef({ values, onChange });
  latest.current = { values, onChange };
  const room = max - values.length - uploading;

  function add(urls: string[]) {
    const merged = [...latest.current.values];
    for (const url of urls) if (!merged.includes(url)) merged.push(url);
    latest.current.onChange(merged.slice(0, max));
  }

  async function upload(files: File[]) {
    const problems: string[] = [];
    if (files.length > room) problems.push(`사진은 최대 ${max}장이라 ${files.length - Math.max(room, 0)}장은 빼고 올려요.`);
    const accepted: File[] = [];
    for (const file of files.slice(0, Math.max(room, 0))) {
      const problem = imageFileProblem(file);
      if (problem) problems.push(`${file.name}: ${problem}`);
      else accepted.push(file);
    }
    setErrors(problems);
    if (!accepted.length) return;
    setUploading(count => count + accepted.length);
    const results = await Promise.allSettled(accepted.map(uploadImage));
    setUploading(count => count - accepted.length);
    add(results.flatMap(result => (result.status === 'fulfilled' ? [result.value] : [])));
    const failed = results.flatMap((result, index) =>
      result.status === 'rejected' ? [`${accepted[index].name}: ${uploadErrorMessage(result.reason)}`] : []);
    if (failed.length) setErrors(current => [...current, ...failed]);
  }

  function addTyped() {
    const url = typed.trim();
    if (!url) return;
    if (!isAllowedImageUrl(url)) {
      setErrors(['http:// 또는 https:// 로 시작하는 이미지 주소를 입력해 주세요.']);
      return;
    }
    if (room <= 0) {
      setErrors([`사진은 최대 ${max}장까지 넣을 수 있어요.`]);
      return;
    }
    setErrors([]);
    add([url]);
    setTyped('');
  }

  function move(index: number, offset: -1 | 1) {
    const next = [...values];
    [next[index], next[index + offset]] = [next[index + offset], next[index]];
    onChange(next);
  }

  return (
    <div role="group" aria-labelledby={`${id}-label`} className="min-w-0 space-y-2">
      <span id={`${id}-label`} className={labelClassName}>
        {label} <span className="font-bold text-stone-500">({values.length}/{max})</span>
      </span>
      {values.length > 0 && (
        <ol aria-label="올린 사진 순서" className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          {values.map((url, index) => (
            <li key={url} className="relative aspect-[4/3] overflow-hidden rounded-xl border border-stone-200 bg-stone-100">
              <ListThumbnail url={url} index={index} />
              {index === 0 && <span className="absolute left-1.5 top-1.5 rounded-full bg-amber-400 px-2 py-0.5 text-[10px] font-black text-stone-900">대표</span>}
              <div className="absolute inset-x-1 bottom-1 flex justify-between gap-1">
                <span className="flex gap-1">
                  <button type="button" disabled={index === 0} onClick={() => move(index, -1)}
                    aria-label={`${index + 1}번째 사진을 앞으로`} className={iconButton}><ChevronLeft aria-hidden className="size-4" /></button>
                  <button type="button" disabled={index === values.length - 1} onClick={() => move(index, 1)}
                    aria-label={`${index + 1}번째 사진을 뒤로`} className={iconButton}><ChevronRight aria-hidden className="size-4" /></button>
                </span>
                <button type="button" onClick={() => onChange(values.filter((_, i) => i !== index))}
                  aria-label={`${index + 1}번째 사진 지우기`} className={iconButton}><X aria-hidden className="size-4" /></button>
              </div>
            </li>
          ))}
        </ol>
      )}
      <ImageDropButton multiple busy={uploading > 0} disabled={room <= 0} busyText={`사진 ${uploading}장을 올리는 중…`}
        onFiles={files => void upload(files)} describedBy={hint ? `${id}-hint` : undefined} />
      <div className="space-y-1">
        <label htmlFor={`${id}-url`} className="block text-[11px] font-bold text-stone-500">또는 이미지 주소로 추가</label>
        <div className="flex gap-2">
          {/* 추가 전 임시 입력이라 폼 검사에 걸리지 않게 text로 둔다. 주소 검사는 추가할 때 isAllowedImageUrl로 한다 */}
          <input id={`${id}-url`} type="text" inputMode="url" autoComplete="off" spellCheck={false} maxLength={500} value={typed} placeholder="https://"
            onChange={event => setTyped(event.target.value)}
            onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); addTyped(); } }}
            className={`${inputClassName} min-w-0 flex-1`} />
          <button type="button" onClick={addTyped} disabled={!typed.trim() || room <= 0}
            className="flex-shrink-0 rounded-xl border-2 border-stone-900 bg-white px-3 text-xs font-black hover:bg-stone-100 cursor-pointer disabled:opacity-40 disabled:cursor-default">
            추가
          </button>
        </div>
      </div>
      {hint && <p id={`${id}-hint`} className="text-[11px] text-stone-500">{hint}</p>}
      {errors.length > 0 && (
        <ul role="alert" className="space-y-0.5 text-xs font-bold text-rose-700">
          {errors.map((message, index) => <li key={`${index}-${message}`}>{message}</li>)}
        </ul>
      )}
    </div>
  );
}

function ListThumbnail({ url, index }: { url: string; index: number }) {
  const [failed, setFailed] = useState(false);
  if (!isAllowedImageUrl(url) || failed) {
    return <p className="flex size-full items-center justify-center p-2 text-center text-[11px] font-bold text-stone-500 break-all">
      {failed ? '불러올 수 없는 이미지' : url}
    </p>;
  }
  return <img src={url} alt={`${index + 1}번째 사진`} referrerPolicy="no-referrer" onError={() => setFailed(true)}
    className="size-full object-cover" />;
}
