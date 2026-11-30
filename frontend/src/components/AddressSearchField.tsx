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
  // 열린 검색 창의 검색어. 객체로 두어 같은 검색어로 Enter를 다시 눌러도 새로 검색한다
  const [search, setSearch] = useState<{ query: string } | null>(null);
  const open = search !== null;
  const [error, setError] = useState('');
  const latest = useRef({ onChange, onPicked });
  latest.current = { onChange, onPicked };

  useEffect(() => {
    if (!search) return;
    let cancelled = false;
    setError('');
    loadPostcode().then(Postcode => {
      if (cancelled || !frame.current) return;
      frame.current.replaceChildren();
      new Postcode({
        width: '100%',
        height: '100%',
        animation: false,
        oncomplete: data => {
          latest.current.onChange(formatPostcodeAddress(data).slice(0, maxLength));
          latest.current.onPicked?.(data);
          setSearch(null);
          // 상세 주소를 바로 이어 칠 수 있게
          requestAnimationFrame(() => {
            const el = input.current;
            if (!el) return;
            el.focus();
            el.setSelectionRange(el.value.length, el.value.length);
          });
        },
      }).embed(frame.current, { q: search.query || undefined, autoClose: false });
    }).catch((e: unknown) => {
      if (!cancelled) setError(e instanceof Error ? e.message : '우편번호 서비스를 불러오지 못했어요.');
    });
    return () => { cancelled = true; };
  }, [search, maxLength]);

  return (
    <div role="group" aria-labelledby={`${id}-label`} className={`space-y-2 text-sm font-bold text-stone-700 ${className}`}>
      <label id={`${id}-label`} htmlFor={`${id}-input`} className="block">{label}</label>
      <div className="flex gap-2">
        <input ref={input} id={`${id}-input`} required={required} maxLength={maxLength} value={value}
          onChange={e => onChange(e.target.value)}
          onKeyDown={e => {
            // Enter는 폼 제출(다음 단계) 대신 주소 검색. 한글 조합을 끝내는 Enter는 그대로 둔다
            if (e.key !== 'Enter' || e.nativeEvent.isComposing) return;
            e.preventDefault();
            setSearch({ query: value.trim() });
          }}
          enterKeyHint="search" placeholder="주소 검색을 누르거나 직접 입력" autoComplete="street-address"
          className={`${inputClassName} flex-1`} />
        <button type="button" onClick={() => setSearch(current => (current ? null : { query: value.trim() }))} aria-expanded={open} aria-controls={`${id}-panel`}
          className="flex flex-shrink-0 cursor-pointer items-center gap-1.5 rounded-xl border-2 border-stone-900 bg-white px-3 text-xs font-black hover:bg-stone-100 focus-visible:outline-2 focus-visible:outline-amber-600">
          <MapPin aria-hidden className="size-4" /> {open ? '검색 닫기' : '주소 검색'}
        </button>
      </div>
      {open && (
        <div id={`${id}-panel`} className="overflow-hidden rounded-xl border border-stone-300 bg-white">
          <div className="flex items-center justify-between border-b border-stone-200 px-3 py-2 text-xs font-bold text-stone-600">
            <span>도로명·건물명·지번으로 검색 (카카오 우편번호 서비스)</span>
            <button type="button" onClick={() => setSearch(null)} aria-label="주소 검색 닫기"
              className="cursor-pointer rounded-full p-1 hover:bg-stone-100 focus-visible:outline-2 focus-visible:outline-amber-600">
              <X aria-hidden className="size-4" />
            </button>
          </div>
          <div className="relative h-[420px] w-full">
            {!error && <p role="status" className="absolute inset-x-0 top-0 p-4 text-sm font-normal text-stone-500">주소 검색을 불러오는 중…</p>}
            {/* 우편번호 서비스가 이 칸을 채운다. React가 그리는 노드는 두지 않는다 */}
            <div ref={frame} className="relative h-full w-full" />
          </div>
        </div>
      )}
      {error && <p role="alert" className="text-xs font-bold text-rose-700">{error}</p>}
      <p className="text-[11px] font-normal text-stone-500">주소를 고른 뒤 층·호수 같은 상세 주소를 이어서 입력하세요.</p>
    </div>
  );
}
