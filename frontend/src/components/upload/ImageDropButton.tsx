import { useRef, useState, type DragEvent } from 'react';
import { ImageUp, LoaderCircle } from 'lucide-react';
import { UPLOAD_IMAGE_ACCEPT, UPLOAD_IMAGE_MAX_BYTES } from '../../api/uploads';

/**
 * [공통] 이미지 업로드: 누르면 파일 선택, 끌어다 놓아도 된다. 버튼이라 키보드(Tab, Enter, Space)로도 연다.
 */
export function ImageDropButton({ multiple = false, busy, disabled = false, busyText, onFiles, describedBy }: {
  multiple?: boolean;
  busy: boolean;
  disabled?: boolean;
  busyText: string;
  onFiles: (files: File[]) => void;
  describedBy?: string;
}) {
  const input = useRef<HTMLInputElement>(null);
  const [dragging, setDragging] = useState(false);
  const off = busy || disabled;

  function drop(event: DragEvent<HTMLButtonElement>) {
    event.preventDefault();
    setDragging(false);
    if (off) return;
    const files = Array.from(event.dataTransfer.files);
    if (files.length) onFiles(multiple ? files : files.slice(0, 1));
  }

  return (
    <>
      <button type="button" disabled={off} aria-describedby={describedBy} aria-busy={busy}
        onClick={() => input.current?.click()}
        onDragOver={event => { event.preventDefault(); if (!off) setDragging(true); }}
        onDragLeave={() => setDragging(false)}
        onDrop={drop}
        className={`flex w-full min-h-20 flex-col items-center justify-center gap-1 rounded-xl border-2 border-dashed px-3 py-3 text-center text-xs font-bold transition-colors cursor-pointer disabled:cursor-default disabled:opacity-60 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-amber-600 ${
          dragging ? 'border-amber-500 bg-amber-50 text-stone-900' : 'border-stone-300 bg-stone-50 text-stone-600 hover:border-stone-500 hover:bg-white'}`}>
        {busy
          ? <><LoaderCircle aria-hidden className="size-5 animate-spin" /><span>{busyText}</span></>
          : <><ImageUp aria-hidden className="size-5" /><span className="text-stone-900">파일 선택</span>
            <span className="font-medium text-stone-500">또는 여기에 끌어다 놓기 · JPG, PNG, WEBP · {UPLOAD_IMAGE_MAX_BYTES / (1024 * 1024)}MB까지</span></>}
      </button>
      <input ref={input} type="file" accept={UPLOAD_IMAGE_ACCEPT} multiple={multiple} hidden tabIndex={-1}
        onChange={event => {
          const files = Array.from(event.target.files ?? []);
          event.target.value = '';
          if (files.length) onFiles(files);
        }} />
    </>
  );
}
