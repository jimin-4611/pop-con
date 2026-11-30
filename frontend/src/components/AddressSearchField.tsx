import { useEffect, useId, useRef, useState } from 'react';
import { MapPin, X } from 'lucide-react';
import { formatPostcodeAddress, loadPostcode, type PostcodeResult } from '../api/postcode';

/**
 * [P] 주소 입력: 카카오 우편번호 서비스로 검색해서 넣고, 이어서 상세 주소(층·호)를 직접 덧붙인다.
 * 검색 창은 팝업 차단을 피하려고 칸 아래에 펼친다. 서비스를 못 불러와도 주소는 직접 칠 수 있다.
 */
export function AddressSearchField({
  label, value, onChange, onPicked, inputClassName, className = '', required = true, maxLength = 200,
}: {
  label: string;
  /** 바깥 칸 배치 (예: 두 칸 격자에서 한 줄 전체) */
  className?: string;
  value: string;
  onChange: (address: string) => void;
  /** 검색에서 고른 원본 값 (장소명 채우기 등) */
  onPicked?: (data: PostcodeResult) => void;
  inputClassName: string;
  required?: boolean;
  maxLength?: number;
}) {
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const frame = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const [error, setError] = useState('');
  const latest = useRef({ onChange, onPicked });
  latest.current = { onChange, onPicked };

  useEffect(() => {
    if (!open) return;
    let cancelled = false;
    setError('');
    loadPostcode().then(Postcode => {
      if (cancelled || !frame.current) return;
      frame.current.innerHTML = '';
      new Postcode({
        width: '100%',
        height: '100%',
        animation: false,
        oncomplete: data => {
          latest.current.onChange(formatPostcodeAddress(data).slice(0, maxLength));
          latest.current.onPicked?.(data);
          setOpen(false);
          // 상세 주소를 바로 이어 칠 수 있게
          requestAnimationFrame(() => {
            const el = input.current;
            if (!el) return;
            el.focus();
            el.setSelectionRange(el.value.length, el.value.length);
          });
        },
      }).embed(frame.current, { q: value.trim() || undefined, autoClose: false });
    }).catch((e: unknown) => {
      if (!cancelled) setError(e instanceof Error ? e.message : '우편번호 서비스를 불러오지 못했어요.');
    });
    return () => { cancelled = true; };
    // 검색어(value)는 창을 열 때의 값만 쓴다. 입력할 때마다 검색 창을 다시 만들지 않게 의존성에서 뺀다
  }, [open, maxLength]);

  return (
    <div role="group" aria-labelledby={`${id}-label`} className={`space-y-2 text-sm font-bold text-stone-700 ${className}`}>
      <label id={`${id}-label`} htmlFor={`${id}-input`} className="block">{label}</label>
      <div className="flex gap-2">
        <input ref={input} id={`${id}-input`} required={required} maxLength={maxLength} value={value}
          onChange={e => onChange(e.target.value)} placeholder="주소 검색을 누르거나 직접 입력" autoComplete="street-address"
          className={`${inputClassName} flex-1`} />
        <button type="button" onClick={() => setOpen(current => !current)} aria-expanded={open} aria-controls={`${id}-panel`}
          className="flex flex-shrink-0 cursor-pointer items-center gap-1.5 rounded-xl border-2 border-stone-900 bg-white px-3 text-xs font-black hover:bg-stone-100 focus-visible:outline-2 focus-visible:outline-amber-600">
          <MapPin aria-hidden className="size-4" /> {open ? '검색 닫기' : '주소 검색'}
        </button>
      </div>
      {open && (
        <div id={`${id}-panel`} className="overflow-hidden rounded-xl border border-stone-300 bg-white">
          <div className="flex items-center justify-between border-b border-stone-200 px-3 py-2 text-xs font-bold text-stone-600">
            <span>도로명·건물명·지번으로 검색 (카카오 우편번호 서비스)</span>
            <button type="button" onClick={() => setOpen(false)} aria-label="주소 검색 닫기"
              className="cursor-pointer rounded-full p-1 hover:bg-stone-100 focus-visible:outline-2 focus-visible:outline-amber-600">
              <X aria-hidden className="size-4" />
            </button>
          </div>
          <div ref={frame} className="h-[420px] w-full">
            {!error && <p role="status" className="p-4 text-sm font-normal text-stone-500">주소 검색을 불러오는 중…</p>}
          </div>
        </div>
      )}
      {error && <p role="alert" className="text-xs font-bold text-rose-700">{error}</p>}
      <p className="text-[11px] font-normal text-stone-500">주소를 고른 뒤 층·호수 같은 상세 주소를 이어서 입력하세요.</p>
    </div>
  );
}
