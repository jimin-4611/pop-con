import React, { useEffect, useState } from 'react';
import { X, Check, Loader2, SlidersHorizontal } from 'lucide-react';
import { Preferences, fetchPreferences, savePreferences } from '../api/recommend';

interface PreferencePickerProps {
  isOpen: boolean;
  /** 가입 직후 안내로 열렸으면 true (문구와 "나중에 할게요" 버튼) */
  onboarding?: boolean;
  onClose: () => void;
  onSaved: (prefs: Preferences) => void;
}

const Chip: React.FC<{ selected: boolean; disabled: boolean; label: string; onClick: () => void }> = ({
  selected,
  disabled,
  label,
  onClick,
}) => (
  <button
    type="button"
    aria-pressed={selected}
    disabled={disabled && !selected}
    onClick={onClick}
    className={`px-3 py-1.5 rounded-xl border text-xs font-bold flex items-center gap-1 transition-colors cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed ${
      selected ? 'bg-stone-900 border-stone-900 text-white' : 'bg-white border-stone-300 text-stone-700 hover:border-stone-900'
    }`}
  >
    {selected && <Check className="w-3 h-3" />}
    {label}
  </button>
);

/** [R-02] 관심사 고르기 (카테고리·지역). 추천(R-01)의 초기 취향이 된다 */
export const PreferencePicker: React.FC<PreferencePickerProps> = ({ isOpen, onboarding = false, onClose, onSaved }) => {
  const [prefs, setPrefs] = useState<Preferences | null>(null);
  const [categories, setCategories] = useState<string[]>([]);
  const [regions, setRegions] = useState<string[]>([]);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!isOpen) return;
    const controller = new AbortController();
    setError(null);
    fetchPreferences(controller.signal)
      .then((p) => {
        setPrefs(p);
        setCategories(p.categories);
        setRegions(p.regions);
      })
      .catch((e: unknown) => {
        if (!controller.signal.aborted) setError(e instanceof Error ? e.message : '관심사를 불러오지 못했어요.');
      });
    return () => controller.abort();
  }, [isOpen]);

  if (!isOpen) return null;

  const toggle = (list: string[], set: (v: string[]) => void, code: string, max: number) => {
    if (list.includes(code)) set(list.filter((c) => c !== code));
    else if (list.length < max) set([...list, code]);
  };

  const save = async () => {
    setSaving(true);
    setError(null);
    try {
      const saved = await savePreferences(categories, regions);
      onSaved(saved);
    } catch (e) {
      setError(e instanceof Error ? e.message : '저장하지 못했어요. 다시 시도해 주세요.');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 backdrop-blur-xs p-3 sm:p-4" role="dialog" aria-modal="true" aria-labelledby="pref-title">
      <div className="w-full max-w-lg bg-white border-2 border-stone-900 rounded-2xl overflow-hidden flex flex-col max-h-[90vh]">
        <div className="p-4 sm:p-5 border-b-2 border-stone-900 bg-[#faf8f5] flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0">
            <div className="w-8 h-8 rounded-lg bg-amber-400 text-stone-900 flex items-center justify-center border border-stone-900 flex-shrink-0">
              <SlidersHorizontal className="w-4 h-4" />
            </div>
            <div className="min-w-0">
              <h2 id="pref-title" className="font-black text-stone-900 text-base leading-tight">
                {onboarding ? '어떤 행사를 좋아하세요?' : '내 관심사 설정'}
              </h2>
              <p className="text-[11px] text-stone-500 font-medium">고른 관심사로 맞춤 추천을 보여 드려요.</p>
            </div>
          </div>
          <button type="button" onClick={onClose} aria-label="닫기" className="p-1.5 rounded-lg hover:bg-stone-200 text-stone-500 hover:text-stone-900 cursor-pointer">
            <X className="w-5 h-5" />
          </button>
        </div>

        <div className="p-4 sm:p-6 flex-1 overflow-y-auto space-y-5">
          {error && (
            <p role="alert" className="p-3 rounded-xl bg-rose-50 border border-rose-200 text-xs font-bold text-rose-700">
              {error}
            </p>
          )}
          {!prefs ? (
            !error && (
              <div className="py-10 flex justify-center text-stone-400">
                <Loader2 className="w-5 h-5 animate-spin" />
              </div>
            )
          ) : (
            <>
              <fieldset className="space-y-2">
                <legend className="text-sm font-black text-stone-900">
                  관심 카테고리 <span className="text-[11px] font-bold text-stone-400">최대 {prefs.maxCategories}개</span>
                </legend>
                <div className="flex flex-wrap gap-1.5">
                  {prefs.categoryOptions.map((o) => (
                    <Chip
                      key={o.code}
                      label={o.label}
                      selected={categories.includes(o.code)}
                      disabled={categories.length >= prefs.maxCategories}
                      onClick={() => toggle(categories, setCategories, o.code, prefs.maxCategories)}
                    />
                  ))}
                </div>
              </fieldset>
              <fieldset className="space-y-2">
                <legend className="text-sm font-black text-stone-900">
                  자주 가는 지역 <span className="text-[11px] font-bold text-stone-400">최대 {prefs.maxRegions}곳</span>
                </legend>
                {prefs.regionOptions.length === 0 ? (
                  <p className="text-xs text-stone-400">선택할 수 있는 지역이 없어요.</p>
                ) : (
                  <div className="flex flex-wrap gap-1.5">
                    {prefs.regionOptions.map((o) => (
                      <Chip
                        key={o.code}
                        label={o.label}
                        selected={regions.includes(o.code)}
                        disabled={regions.length >= prefs.maxRegions}
                        onClick={() => toggle(regions, setRegions, o.code, prefs.maxRegions)}
                      />
                    ))}
                  </div>
                )}
              </fieldset>
            </>
          )}
        </div>

        <div className="p-4 border-t border-stone-200 flex items-center justify-end gap-2">
          <button type="button" onClick={onClose} className="px-4 py-2 rounded-xl border border-stone-300 text-xs font-bold hover:bg-stone-100 cursor-pointer">
            {onboarding ? '나중에 할게요' : '취소'}
          </button>
          <button
            type="button"
            onClick={() => void save()}
            disabled={!prefs || saving}
            className="px-5 py-2 rounded-xl bg-stone-900 text-white text-xs font-black hover:bg-stone-800 cursor-pointer disabled:opacity-50 flex items-center gap-1"
          >
            {saving && <Loader2 className="w-3.5 h-3.5 animate-spin" />} 저장
          </button>
        </div>
      </div>
    </div>
  );
};
