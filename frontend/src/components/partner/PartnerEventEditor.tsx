import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ArrowLeft, Check, ChevronLeft, ChevronRight, ImageOff, Plus, Save, Trash2, Upload } from 'lucide-react';
import { SeatMapEditor } from './SeatMapEditor';
import { PHOTO_ACCEPT, loadPhoto } from './seatMapPhoto';

/** 올린 포스터 파일은 긴 변 이 크기(px)로 줄여 저장한다 */
const POSTER_MAX_EDGE = 800;
import {
  CATEGORY_LABEL, EventCategory, EventDraft, GRADE_COLORS, LIMITS, POLICY, SALE_TYPE_INFO, STEPS, SaleType,
  capacityPerSchedule, priceRange, seatCount, uid, validateStep,
} from './eventDraft';

/**
 * 관계자 행사 등록 (6단계). 예매 사이트 파트너센터의 등록 흐름을 따른다:
 * 기본 정보 → 장소·일정 → 좌석·가격 → 판매 정책 → 상세 소개 → 검수 요청.
 * 저장은 부모(관계자 센터)가 맡는다. 지금은 이 브라우저에만 저장된다.
 */

const INPUT_BASE =
  'px-3 py-2 bg-white border-2 border-stone-300 rounded-xl text-sm text-stone-900 placeholder:text-stone-400 focus:outline-hidden focus:border-stone-900';
const INPUT = `${INPUT_BASE} w-full`;
const SMALL_BUTTON =
  'inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border-2 border-stone-900 bg-white hover:bg-stone-100 text-xs font-black cursor-pointer';

function toInt(value: string, fallback = 0): number {
  const n = parseInt(value.replace(/[^0-9]/g, ''), 10);
  return Number.isNaN(n) ? fallback : n;
}

function Field({ label, required, hint, children }: { label: string; required?: boolean; hint?: string; children: ReactNode }) {
  return (
    <div className="grid grid-cols-1 sm:grid-cols-[9.5rem_minmax(0,1fr)] gap-1.5 sm:gap-4 py-3 border-b border-stone-200 last:border-b-0">
      <div className="text-sm font-bold text-stone-800 sm:pt-2">
        {label}
        {required && <span className="text-rose-600 ml-0.5" aria-label="필수">*</span>}
      </div>
      <div className="min-w-0 space-y-1.5">
        {children}
        {hint && <p className="text-xs text-stone-500">{hint}</p>}
      </div>
    </div>
  );
}

function Toggle({ checked, disabled, onChange, label, desc }: {
  checked: boolean; disabled?: boolean; onChange: (next: boolean) => void; label: string; desc: string;
}) {
  return (
    <label className={`flex items-start gap-3 p-3 rounded-xl border-2 ${disabled ? 'border-stone-200 bg-stone-50 opacity-60' : 'border-stone-300 cursor-pointer'}`}>
      <input type="checkbox" checked={checked} disabled={disabled} onChange={(e) => onChange(e.target.checked)}
        className="mt-0.5 w-4 h-4 accent-stone-900" />
      <span className="min-w-0">
        <span className="block text-sm font-bold text-stone-900">{label}</span>
        <span className="block text-xs text-stone-500">{desc}</span>
      </span>
    </label>
  );
}

interface PartnerEventEditorProps {
  initial: EventDraft;
  /** 저장에 성공하면 true */
  onSave: (draft: EventDraft) => boolean;
  onClose: () => void;
}

export function PartnerEventEditor({ initial, onSave, onClose }: PartnerEventEditorProps) {
  const [draft, setDraft] = useState<EventDraft>(initial);
  const [step, setStep] = useState(0);
  const [showErrors, setShowErrors] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [bulkTime, setBulkTime] = useState('19:00');
  const [posterFailed, setPosterFailed] = useState(false);
  const [posterBusy, setPosterBusy] = useState(false);
  const [posterError, setPosterError] = useState<string | null>(null);
  const posterInput = useRef<HTMLInputElement>(null);
  const errorBox = useRef<HTMLUListElement>(null);
  const posterIsFile = draft.posterUrl.startsWith('data:');

  // TODO(확인 필요): 서버 등록 API가 생기면 파일 업로드 API로 올리고 받은 주소를 저장한다. 지금은 초안과 같이 브라우저에 둔다
  const uploadPoster = async (file: File) => {
    setPosterBusy(true);
    setPosterError(null);
    try {
      const photo = await loadPhoto(file, POSTER_MAX_EDGE);
      setPosterFailed(false);
      set({ posterUrl: photo.dataUrl });
    } catch (e) {
      setPosterError(e instanceof Error ? e.message : '포스터를 올리지 못했어요.');
    } finally {
      setPosterBusy(false);
    }
  };

  // 아래쪽 버튼을 눌러 오류가 나면 위쪽 안내가 보이게 올려 준다
  useEffect(() => {
    if (showErrors) errorBox.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, [showErrors]);

  const set = (patch: Partial<EventDraft>) => {
    setDraft((d) => ({ ...d, ...patch }));
    setDirty(true);
    setMessage(null);
  };

  const sells = draft.saleType !== 'INFO';
  const errors = validateStep(draft, step);
  const lottery = draft.saleMethod === 'LOTTERY';
  const maxPerMemberLimit = lottery ? POLICY.lotteryMaxPerMember : POLICY.maxPerMember;
  const capacity = capacityPerSchedule(draft);
  // 배치도를 그리는 단계는 캔버스를 넓게 쓰도록 오른쪽 요약을 접는다
  const wide = step === 2 && draft.saleType === 'SEAT';

  const save = (next: EventDraft = draft): boolean => {
    const saved = { ...next, updatedAt: new Date().toISOString() };
    if (!onSave(saved)) {
      setMessage('저장하지 못했어요. 브라우저의 저장 공간 설정을 확인해 주세요.');
      return false;
    }
    setDraft(saved);
    setDirty(false);
    setMessage('임시 저장했어요. 이 브라우저에만 저장됩니다.');
    return true;
  };

  const goTo = (next: number) => {
    setStep(next);
    setShowErrors(false);
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  const next = () => {
    if (errors.length > 0) {
      setShowErrors(true);
      return;
    }
    goTo(step + 1);
  };

  const close = () => {
    if (dirty && !confirm('저장하지 않은 내용이 있어요. 나가시겠어요?')) return;
    onClose();
  };

  const complete = () => {
    if (errors.length > 0) {
      setShowErrors(true);
      return;
    }
    if (save({ ...draft, status: 'READY' })) onClose();
  };

  const changeSaleType = (saleType: SaleType) => set({ saleType });

  const changeSaleMethod = (saleMethod: EventDraft['saleMethod']) =>
    set(
      saleMethod === 'LOTTERY'
        // 추첨 회차는 대기실·그룹 예매를 쓰지 않는다 (공통 규칙 6)
        ? { saleMethod, useWaitingRoom: false, useGroupBooking: false, maxPerMember: Math.min(draft.maxPerMember, POLICY.lotteryMaxPerMember) }
        : { saleMethod },
    );

  const addBulkSchedules = () => {
    if (!draft.startDate || !draft.endDate || draft.endDate < draft.startDate || !bulkTime) {
      setMessage('행사 기간과 시간을 먼저 입력해 주세요.');
      return;
    }
    const existing = new Set(draft.schedules.map((s) => `${s.date} ${s.time}`));
    const added = [...draft.schedules];
    const cursor = new Date(`${draft.startDate}T00:00:00`);
    const end = new Date(`${draft.endDate}T00:00:00`);
    for (let i = 0; i < LIMITS.scheduleBulkDays && cursor <= end; i += 1) {
      const date = `${cursor.getFullYear()}-${String(cursor.getMonth() + 1).padStart(2, '0')}-${String(cursor.getDate()).padStart(2, '0')}`;
      if (!existing.has(`${date} ${bulkTime}`)) added.push({ id: uid(), date, time: bulkTime });
      cursor.setDate(cursor.getDate() + 1);
    }
    added.sort((a, b) => `${a.date} ${a.time}`.localeCompare(`${b.date} ${b.time}`));
    set({ schedules: added });
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <button type="button" onClick={close} className={SMALL_BUTTON}>
          <ArrowLeft className="w-3.5 h-3.5" />
          내 행사 목록
        </button>
        <span className="text-xs text-stone-500">
          {draft.status === 'READY' ? '작성 완료' : '작성 중'} · {dirty ? '저장하지 않은 변경 있음' : '저장됨'}
        </span>
      </div>

      <ol className="flex gap-1.5 overflow-x-auto bg-white border-2 border-stone-900 rounded-2xl p-1.5">
        {STEPS.map((label, index) => {
          const done = index < 5 && validateStep(draft, index).length === 0;
          return (
            <li key={label} className="flex-shrink-0">
              <button
                type="button"
                aria-current={step === index ? 'step' : undefined}
                onClick={() => goTo(index)}
                className={`flex items-center gap-1.5 px-3 py-2 rounded-xl text-xs font-black whitespace-nowrap cursor-pointer ${
                  step === index ? 'bg-stone-900 text-white' : 'text-stone-700 hover:bg-stone-100'
                }`}
              >
                <span className={`w-5 h-5 rounded-full flex items-center justify-center text-[11px] ${
                  done ? 'bg-emerald-500 text-white' : step === index ? 'bg-amber-400 text-stone-950' : 'bg-stone-200 text-stone-700'
                }`}>
                  {done ? <Check className="w-3 h-3" /> : index + 1}
                </span>
                {label}
              </button>
            </li>
          );
        })}
      </ol>

      <div className={`grid grid-cols-1 gap-4 items-start ${wide ? '' : 'lg:grid-cols-[minmax(0,1fr)_17rem]'}`}>
        <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-6 min-w-0">
          <h2 className="text-base font-black text-stone-900 pb-2 border-b-2 border-stone-900">
            {step + 1}. {STEPS[step]}
          </h2>

          {showErrors && errors.length > 0 && (
            <ul ref={errorBox} role="alert" className="mt-3 px-4 py-3 rounded-xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800 list-disc list-inside space-y-0.5">
              {errors.map((e) => <li key={e}>{e}</li>)}
            </ul>
          )}

          {step === 0 && (
            <div>
              <Field label="행사명" required hint={`${draft.title.length} / ${LIMITS.title}자`}>
                <input className={INPUT} value={draft.title} maxLength={LIMITS.title}
                  onChange={(e) => set({ title: e.target.value })} placeholder="뮤지컬 〈팝콘〉 서울 공연" />
              </Field>
              <Field label="카테고리" required>
                <div className="flex flex-wrap gap-1.5">
                  {(Object.keys(CATEGORY_LABEL) as EventCategory[]).map((key) => (
                    <button key={key} type="button" aria-pressed={draft.category === key} onClick={() => set({ category: key })}
                      className={`px-3 py-1.5 rounded-xl border-2 text-xs font-black cursor-pointer ${
                        draft.category === key ? 'bg-stone-900 text-white border-stone-900' : 'bg-white text-stone-700 border-stone-300 hover:border-stone-900'
                      }`}>
                      {CATEGORY_LABEL[key]}
                    </button>
                  ))}
                </div>
              </Field>
              <Field label="판매 유형" required hint="판매 유형에 따라 다음 단계의 입력 항목이 달라집니다.">
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                  {(Object.keys(SALE_TYPE_INFO) as SaleType[]).map((key) => (
                    <button key={key} type="button" aria-pressed={draft.saleType === key} onClick={() => changeSaleType(key)}
                      className={`p-3 rounded-xl border-2 text-left cursor-pointer ${
                        draft.saleType === key ? 'border-stone-900 bg-amber-50' : 'border-stone-300 bg-white hover:border-stone-900'
                      }`}>
                      <span className="block text-sm font-black text-stone-900">{SALE_TYPE_INFO[key].label}</span>
                      <span className="block text-xs text-stone-600 mt-0.5">{SALE_TYPE_INFO[key].desc}</span>
                    </button>
                  ))}
                </div>
              </Field>
              <Field label="한 줄 소개" hint={`목록 카드에 보이는 문구예요. ${draft.summary.length} / ${LIMITS.summary}자`}>
                <input className={INPUT} value={draft.summary} maxLength={LIMITS.summary} onChange={(e) => set({ summary: e.target.value })} />
              </Field>
              <Field label="포스터 이미지"
                hint="파일을 올리거나 https:// 이미지 주소를 넣으세요. 파일은 긴 변 800px로 줄여 저장해요. 오른쪽 요약에서 미리 볼 수 있어요.">
                <div className="flex flex-wrap items-center gap-2">
                  <input ref={posterInput} type="file" accept={PHOTO_ACCEPT} className="hidden"
                    onChange={(e) => {
                      const file = e.target.files?.[0];
                      e.target.value = '';
                      if (file) void uploadPoster(file);
                    }} />
                  <button type="button" className={SMALL_BUTTON} disabled={posterBusy} onClick={() => posterInput.current?.click()}>
                    <Upload className="w-3.5 h-3.5" /> {posterBusy ? '줄이는 중…' : '파일 올리기'}
                  </button>
                  {posterIsFile ? (
                    <>
                      <span className="text-xs font-bold text-stone-700">올린 파일을 쓰는 중</span>
                      <button type="button" className={SMALL_BUTTON} onClick={() => set({ posterUrl: '' })}>
                        <Trash2 className="w-3.5 h-3.5" /> 지우기
                      </button>
                    </>
                  ) : (
                    <input className={`${INPUT_BASE} flex-1 min-w-48`} type="url" value={draft.posterUrl} placeholder="또는 https:// 이미지 주소"
                      onChange={(e) => { setPosterFailed(false); setPosterError(null); set({ posterUrl: e.target.value.trim() }); }} />
                  )}
                </div>
                {posterError && <p className="text-xs font-bold text-rose-600">{posterError}</p>}
              </Field>
              <Field label="주최·기획사">
                <input className={INPUT} value={draft.organizerName} onChange={(e) => set({ organizerName: e.target.value })} />
              </Field>
              <Field label="관람 등급">
                <select className={INPUT} value={draft.ageRating} onChange={(e) => set({ ageRating: e.target.value })}>
                  <option value="">선택 안 함</option>
                  {['전체 관람가', '만 7세 이상', '만 12세 이상', '만 15세 이상', '만 19세 이상'].map((v) => <option key={v}>{v}</option>)}
                </select>
              </Field>
              <Field label="관람 시간" hint="분 단위. 인터미션을 포함한 전체 시간.">
                <input className={`${INPUT} sm:max-w-40`} inputMode="numeric" value={draft.runningMinutes ?? ''}
                  onChange={(e) => set({ runningMinutes: e.target.value === '' ? null : Math.min(toInt(e.target.value), 999) })} placeholder="120" />
              </Field>
            </div>
          )}

          {step === 1 && (
            <div>
              <Field label="장소명" required>
                <input className={INPUT} value={draft.venueName} onChange={(e) => set({ venueName: e.target.value })} placeholder="샤롯데씨어터" />
              </Field>
              <Field label="주소" required hint="도로명 주소로 적어 주세요. 지역 검색에 쓰입니다.">
                <input className={INPUT} value={draft.venueAddress} onChange={(e) => set({ venueAddress: e.target.value })} placeholder="서울 송파구 올림픽로 240" />
              </Field>
              <Field label="행사 기간" required>
                <div className="flex flex-wrap items-center gap-2">
                  <input className={`${INPUT_BASE} w-auto`} type="date" aria-label="시작일" value={draft.startDate} onChange={(e) => set({ startDate: e.target.value })} />
                  <span className="text-stone-500">~</span>
                  <input className={`${INPUT_BASE} w-auto`} type="date" aria-label="종료일" value={draft.endDate} min={draft.startDate} onChange={(e) => set({ endDate: e.target.value })} />
                </div>
              </Field>

              {!sells ? (
                <Field label="외부 예매 링크" required hint="'정보만' 유형은 회차를 받지 않고, 이 링크로 연결합니다.">
                  <input className={INPUT} type="url" value={draft.externalUrl} placeholder="https://"
                    onChange={(e) => set({ externalUrl: e.target.value.trim() })} />
                </Field>
              ) : (
                <Field label="회차" required hint={`총 ${draft.schedules.length}회차. 회차마다 좌석·재고가 따로 관리됩니다.`}>
                  <div className="flex flex-wrap items-center gap-2 p-2.5 rounded-xl bg-stone-50 border border-stone-200">
                    <span className="text-xs font-bold text-stone-700">기간 내 매일</span>
                    <input className={`${INPUT_BASE} w-auto py-1.5`} type="time" aria-label="일괄 추가할 시간" value={bulkTime} onChange={(e) => setBulkTime(e.target.value)} />
                    <button type="button" onClick={addBulkSchedules} className={SMALL_BUTTON}>회차 한꺼번에 추가</button>
                  </div>
                  <ul className="space-y-1.5">
                    {draft.schedules.map((schedule, index) => (
                      <li key={schedule.id} className="flex flex-wrap items-center gap-2">
                        <span className="w-10 text-xs font-mono text-stone-500">{index + 1}회</span>
                        <input className={`${INPUT_BASE} w-auto py-1.5`} type="date" aria-label={`${index + 1}회차 날짜`} value={schedule.date}
                          min={draft.startDate} max={draft.endDate}
                          onChange={(e) => set({ schedules: draft.schedules.map((s) => (s.id === schedule.id ? { ...s, date: e.target.value } : s)) })} />
                        <input className={`${INPUT_BASE} w-auto py-1.5`} type="time" aria-label={`${index + 1}회차 시간`} value={schedule.time}
                          onChange={(e) => set({ schedules: draft.schedules.map((s) => (s.id === schedule.id ? { ...s, time: e.target.value } : s)) })} />
                        <button type="button" aria-label={`${index + 1}회차 삭제`} onClick={() => set({ schedules: draft.schedules.filter((s) => s.id !== schedule.id) })}
                          className="p-1.5 rounded-lg text-stone-500 hover:bg-rose-50 hover:text-rose-700 cursor-pointer">
                          <Trash2 className="w-4 h-4" />
                        </button>
                      </li>
                    ))}
                  </ul>
                  <div className="flex flex-wrap gap-2">
                    <button type="button" className={SMALL_BUTTON}
                      onClick={() => set({ schedules: [...draft.schedules, { id: uid(), date: draft.startDate, time: bulkTime }] })}>
                      <Plus className="w-3.5 h-3.5" />
                      회차 추가
                    </button>
                    {draft.schedules.length > 0 && (
                      <button type="button" onClick={() => confirm('회차를 모두 지울까요?') && set({ schedules: [] })}
                        className="text-xs font-bold text-stone-500 hover:text-rose-700 underline cursor-pointer">
                        모두 지우기
                      </button>
                    )}
                  </div>
                </Field>
              )}
            </div>
          )}

          {step === 2 && draft.saleType === 'SEAT' && (
            <div className="pt-3 space-y-5">
              <section className="space-y-2">
                <h3 className="text-sm font-black text-stone-900">좌석 등급과 가격</h3>
                {draft.grades.map((grade, index) => (
                  <div key={grade.id} className="flex flex-wrap items-center gap-2">
                    <span className="w-3 h-3 rounded-[3px] flex-shrink-0" style={{ background: GRADE_COLORS[index % GRADE_COLORS.length] }} />
                    <input className={`${INPUT_BASE} w-32`} aria-label="등급 이름" value={grade.name} placeholder="VIP석"
                      onChange={(e) => set({ grades: draft.grades.map((g) => (g.id === grade.id ? { ...g, name: e.target.value } : g)) })} />
                    <input className={`${INPUT_BASE} w-36 text-right`} aria-label={`${grade.name} 가격`} inputMode="numeric" value={grade.price.toLocaleString()}
                      onChange={(e) => set({ grades: draft.grades.map((g) => (g.id === grade.id ? { ...g, price: toInt(e.target.value) } : g)) })} />
                    <span className="text-sm text-stone-600">원</span>
                    <span className="text-xs font-mono text-stone-500">
                      {draft.sections.filter((s) => s.gradeId === grade.id).reduce((sum, s) => sum + seatCount(s), 0).toLocaleString()}석
                    </span>
                    {draft.grades.length > 1 && (
                      <button type="button" aria-label={`${grade.name} 등급 삭제`} onClick={() => set({ grades: draft.grades.filter((g) => g.id !== grade.id) })}
                        className="p-1.5 rounded-lg text-stone-500 hover:bg-rose-50 hover:text-rose-700 cursor-pointer">
                        <Trash2 className="w-4 h-4" />
                      </button>
                    )}
                  </div>
                ))}
                {draft.grades.length < GRADE_COLORS.length && (
                  <button type="button" className={SMALL_BUTTON} onClick={() => set({ grades: [...draft.grades, { id: uid(), name: '', price: 0 }] })}>
                    <Plus className="w-3.5 h-3.5" />
                    등급 추가
                  </button>
                )}
              </section>

              <section className="space-y-2">
                <h3 className="text-sm font-black text-stone-900">
                  좌석 배치도 <span className="font-normal text-stone-500 text-xs">· 회차당 {capacity.toLocaleString()}석</span>
                </h3>
                <SeatMapEditor grades={draft.grades} sections={draft.sections} stage={draft.stage}
                  seatMapImage={draft.seatMapImage} seatMapImageBox={draft.seatMapImageBox}
                  seatMapImageOpacity={draft.seatMapImageOpacity}
                  onChange={(layout) => set(layout)} />
              </section>
            </div>
          )}

          {step === 2 && draft.saleType === 'ENTRY' && (
            <div className="pt-3 space-y-2">
              <h3 className="text-sm font-black text-stone-900">권종과 가격</h3>
              <p className="text-xs text-stone-500">수량은 회차 하나에서 팔 수 있는 매수입니다.</p>
              {draft.ticketTypes.map((type) => (
                <div key={type.id} className="flex flex-wrap items-center gap-2 p-2.5 rounded-xl border border-stone-200">
                  <input className={`${INPUT_BASE} w-36`} aria-label="권종 이름" value={type.name} placeholder="일반"
                    onChange={(e) => set({ ticketTypes: draft.ticketTypes.map((t) => (t.id === type.id ? { ...t, name: e.target.value } : t)) })} />
                  <input className={`${INPUT_BASE} w-32 text-right`} aria-label={`${type.name} 가격`} inputMode="numeric" value={type.price.toLocaleString()}
                    onChange={(e) => set({ ticketTypes: draft.ticketTypes.map((t) => (t.id === type.id ? { ...t, price: toInt(e.target.value) } : t)) })} />
                  <span className="text-sm text-stone-600">원</span>
                  <input className={`${INPUT_BASE} w-24 text-right`} aria-label={`${type.name} 회차당 수량`} inputMode="numeric" value={type.quantity}
                    onChange={(e) => set({ ticketTypes: draft.ticketTypes.map((t) => (t.id === type.id ? { ...t, quantity: Math.min(toInt(e.target.value), 100000) } : t)) })} />
                  <span className="text-xs text-stone-600">매 / 회차</span>
                  {draft.ticketTypes.length > 1 && (
                    <button type="button" aria-label={`${type.name} 권종 삭제`} onClick={() => set({ ticketTypes: draft.ticketTypes.filter((t) => t.id !== type.id) })}
                      className="p-1.5 rounded-lg text-stone-500 hover:bg-rose-50 hover:text-rose-700 cursor-pointer">
                      <Trash2 className="w-4 h-4" />
                    </button>
                  )}
                </div>
              ))}
              <button type="button" className={SMALL_BUTTON}
                onClick={() => set({ ticketTypes: [...draft.ticketTypes, { id: uid(), name: '', price: 0, quantity: 100 }] })}>
                <Plus className="w-3.5 h-3.5" />
                권종 추가
              </button>
            </div>
          )}

          {step === 2 && draft.saleType === 'INFO' && (
            <Field label="가격 안내" hint="팝콘에서 판매하지 않으므로 안내 문구만 받습니다. 예: 성인 15,000원 / 청소년 10,000원">
              <input className={INPUT} value={draft.priceText} onChange={(e) => set({ priceText: e.target.value })} />
            </Field>
          )}

          {step === 3 && !sells && (
            <p className="py-8 text-sm text-stone-500 text-center">'정보만' 유형은 외부 사이트에서 판매하므로 정할 판매 정책이 없습니다.</p>
          )}

          {step === 3 && sells && (
            <div>
              <Field label="판매 방식" required>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                  {([['FIRST_COME', '선착순', '오픈 시각부터 먼저 결제한 순서로 판매합니다.'], ['LOTTERY', '추첨', '응모를 받은 뒤 추첨으로 구매권을 줍니다.']] as const).map(([key, label, desc]) => (
                    <button key={key} type="button" aria-pressed={draft.saleMethod === key} onClick={() => changeSaleMethod(key)}
                      className={`p-3 rounded-xl border-2 text-left cursor-pointer ${
                        draft.saleMethod === key ? 'border-stone-900 bg-amber-50' : 'border-stone-300 bg-white hover:border-stone-900'
                      }`}>
                      <span className="block text-sm font-black text-stone-900">{label}</span>
                      <span className="block text-xs text-stone-600 mt-0.5">{desc}</span>
                    </button>
                  ))}
                </div>
              </Field>
              <Field label={lottery ? '응모 시작 일시' : '예매 오픈 일시'} required hint="첫 회차 시작보다 빨라야 합니다.">
                <input className={`${INPUT_BASE} w-full sm:w-auto`} type="datetime-local" value={draft.saleOpenAt} onChange={(e) => set({ saleOpenAt: e.target.value })} />
              </Field>
              <Field label="판매 종료 일시" hint="비워 두면 각 회차 시작 전까지 판매합니다.">
                <input className={`${INPUT_BASE} w-full sm:w-auto`} type="datetime-local" value={draft.saleCloseAt} min={draft.saleOpenAt} onChange={(e) => set({ saleCloseAt: e.target.value })} />
              </Field>
              <Field label="1인 최대 매수" required hint={`한 회차에서 한 사람이 가질 수 있는 매수. ${lottery ? '추첨은' : '최대'} ${maxPerMemberLimit}매까지.`}>
                <div className="flex gap-1.5">
                  {Array.from({ length: maxPerMemberLimit }, (_, i) => i + 1).map((n) => (
                    <button key={n} type="button" aria-pressed={draft.maxPerMember === n} onClick={() => set({ maxPerMember: n })}
                      className={`w-11 py-1.5 rounded-xl border-2 text-sm font-black cursor-pointer ${
                        draft.maxPerMember === n ? 'bg-stone-900 text-white border-stone-900' : 'bg-white text-stone-700 border-stone-300 hover:border-stone-900'
                      }`}>
                      {n}매
                    </button>
                  ))}
                </div>
              </Field>
              <Field label="부가 기능">
                <div className="space-y-2">
                  <Toggle label="예매 대기실" desc="오픈 직전 접속자를 순서대로 입장시켜 서버 몰림을 막습니다."
                    checked={draft.useWaitingRoom} disabled={lottery} onChange={(v) => set({ useWaitingRoom: v })} />
                  <Toggle label="그룹 예매" desc={`친구 최대 ${POLICY.groupBookingSize}명이 함께 좌석을 고릅니다. 선착순 지정석에서만 쓸 수 있어요.`}
                    checked={draft.useGroupBooking} disabled={lottery || draft.saleType !== 'SEAT'} onChange={(v) => set({ useGroupBooking: v })} />
                  <Toggle label="취소표 대기열" desc="매진 뒤 취소된 좌석을 대기 신청자에게 먼저 배정합니다."
                    checked={draft.useWaitlist} onChange={(v) => set({ useWaitlist: v })} />
                </div>
              </Field>
              <div className="mt-3 p-3.5 rounded-xl bg-stone-50 border border-stone-200 text-xs text-stone-600 space-y-1">
                <div className="font-black text-stone-800">모든 행사에 똑같이 적용되는 팝콘 정책</div>
                <div>· 좌석 선점은 {POLICY.holdMinutes}분 동안 유지됩니다.</div>
                <div>· 취소는 회차 시작 {POLICY.cancelDeadlineHours}시간 전까지 할 수 있고, 그 뒤에는 양도만 됩니다.</div>
                <div>· 양도는 티켓당 1회, 회차 시작 {POLICY.transferDeadlineHours}시간 전까지 할 수 있습니다.</div>
              </div>
            </div>
          )}

          {step === 4 && (
            <div>
              <Field label="행사 소개" required hint={`${draft.description.length} / ${LIMITS.description}자`}>
                <textarea className={INPUT} rows={8} maxLength={LIMITS.description} value={draft.description}
                  onChange={(e) => set({ description: e.target.value })} placeholder="작품 소개, 출연진, 프로그램 등을 적어 주세요." />
              </Field>
              <Field label="예매 유의사항" hint={`${draft.notice.length} / ${LIMITS.notice}자`}>
                <textarea className={INPUT} rows={4} maxLength={LIMITS.notice} value={draft.notice}
                  onChange={(e) => set({ notice: e.target.value })} placeholder="입장 시간, 지연 입장, 주차 안내 등" />
              </Field>
              <Field label="문의 연락처">
                <input className={INPUT} value={draft.contact} onChange={(e) => set({ contact: e.target.value })} placeholder="02-000-0000 또는 이메일" />
              </Field>
            </div>
          )}

          {step === 5 && (
            <div className="pt-3 space-y-4">
              <dl className="text-sm">
                {[
                  ['행사명', draft.title],
                  ['카테고리 · 판매 유형', `${draft.category ? CATEGORY_LABEL[draft.category] : '-'} · ${SALE_TYPE_INFO[draft.saleType].label}`],
                  ['장소', [draft.venueName, draft.venueAddress].filter(Boolean).join(' · ')],
                  ['행사 기간', draft.startDate && draft.endDate ? `${draft.startDate} ~ ${draft.endDate}` : ''],
                  ['회차', sells ? `${draft.schedules.length}회차` : '외부 예매'],
                  ['가격', priceRange(draft)],
                  ['회차당 판매 수', sells ? `${capacity.toLocaleString()}${draft.saleType === 'SEAT' ? '석' : '매'}` : '-'],
                  ['판매 방식', sells ? `${lottery ? '추첨' : '선착순'} · 1인 ${draft.maxPerMember}매` : '-'],
                  [lottery ? '응모 시작' : '예매 오픈', sells ? draft.saleOpenAt.replace('T', ' ') : '-'],
                  ['부가 기능', sells ? [draft.useWaitingRoom && '대기실', draft.useGroupBooking && '그룹 예매', draft.useWaitlist && '취소표 대기열'].filter(Boolean).join(', ') || '없음' : '-'],
                ].map(([label, value]) => (
                  <div key={label} className="flex justify-between gap-4 py-2 border-b border-stone-200">
                    <dt className="text-stone-500 flex-shrink-0">{label}</dt>
                    <dd className="font-bold text-stone-900 text-right break-words min-w-0">{value || <span className="text-rose-600">미입력</span>}</dd>
                  </div>
                ))}
              </dl>

              {errors.length > 0 ? (
                <ul className="px-4 py-3 rounded-xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800 list-disc list-inside space-y-0.5">
                  {errors.map((e) => <li key={e}>{e}</li>)}
                </ul>
              ) : (
                <div className="px-4 py-3 rounded-xl bg-emerald-50 border-2 border-emerald-300 text-sm font-bold text-emerald-900">
                  필수 항목을 모두 채웠어요.
                </div>
              )}

              <div role="note" className="px-4 py-3 rounded-xl bg-amber-50 border-2 border-amber-400 text-sm text-amber-950">
                <b>검수 요청은 아직 서버에 연결되지 않았어요.</b> '작성 완료'를 누르면 이 브라우저에 완료 상태로 저장됩니다.
                행사 등록 기능이 열리면 여기서 바로 관리자 검수를 요청할 수 있게 됩니다.
              </div>
            </div>
          )}

          {message && <p role="status" className="mt-3 text-xs font-bold text-stone-600">{message}</p>}

          <div className="flex flex-wrap items-center justify-between gap-2 pt-4 mt-4 border-t-2 border-stone-200">
            <button type="button" disabled={step === 0} onClick={() => goTo(step - 1)} className={`${SMALL_BUTTON} disabled:opacity-30 disabled:cursor-default`}>
              <ChevronLeft className="w-3.5 h-3.5" />
              이전
            </button>
            <div className="flex items-center gap-2">
              <button type="button" onClick={() => save()} className={SMALL_BUTTON}>
                <Save className="w-3.5 h-3.5" />
                임시 저장
              </button>
              {step < 5 ? (
                <button type="button" onClick={next}
                  className="inline-flex items-center gap-1 px-4 py-1.5 rounded-xl border-2 border-stone-900 bg-amber-400 hover:bg-amber-300 text-xs font-black cursor-pointer">
                  다음
                  <ChevronRight className="w-3.5 h-3.5" />
                </button>
              ) : (
                <button type="button" onClick={complete} disabled={errors.length > 0}
                  className="inline-flex items-center gap-1 px-4 py-1.5 rounded-xl border-2 border-stone-900 bg-amber-400 hover:bg-amber-300 text-xs font-black cursor-pointer disabled:opacity-40 disabled:cursor-default">
                  <Check className="w-3.5 h-3.5" />
                  작성 완료
                </button>
              )}
            </div>
          </div>
        </div>

        {!wide && (
        <aside className="bg-white border-2 border-stone-900 rounded-2xl p-4 space-y-3 lg:sticky lg:top-24">
          <div className="aspect-[3/4] rounded-xl bg-stone-100 border border-stone-200 overflow-hidden flex items-center justify-center">
            {draft.posterUrl && !posterFailed ? (
              <img src={draft.posterUrl} alt="포스터 미리보기" className="w-full h-full object-cover" onError={() => setPosterFailed(true)} />
            ) : (
              <span className="flex flex-col items-center gap-1 text-xs text-stone-400">
                <ImageOff className="w-6 h-6" />
                {posterFailed ? '이미지를 불러오지 못했어요' : '포스터 미리보기'}
              </span>
            )}
          </div>
          <div>
            <div className="text-[11px] font-bold text-stone-500">
              {draft.category ? CATEGORY_LABEL[draft.category] : '카테고리'} · {SALE_TYPE_INFO[draft.saleType].label}
            </div>
            <div className="text-sm font-black text-stone-900 break-words">{draft.title || '행사명'}</div>
            {draft.summary && <div className="text-xs text-stone-600 mt-0.5 break-words">{draft.summary}</div>}
          </div>
          <dl className="text-xs space-y-1">
            <div className="flex justify-between gap-2"><dt className="text-stone-500">기간</dt><dd className="font-bold text-right">{draft.startDate ? `${draft.startDate} ~ ${draft.endDate}` : '-'}</dd></div>
            <div className="flex justify-between gap-2"><dt className="text-stone-500">장소</dt><dd className="font-bold text-right break-words min-w-0">{draft.venueName || '-'}</dd></div>
            <div className="flex justify-between gap-2"><dt className="text-stone-500">가격</dt><dd className="font-bold text-right">{priceRange(draft)}</dd></div>
            {sells && (
              <div className="flex justify-between gap-2">
                <dt className="text-stone-500">판매 규모</dt>
                <dd className="font-bold text-right">{draft.schedules.length}회차 × {capacity.toLocaleString()}{draft.saleType === 'SEAT' ? '석' : '매'}</dd>
              </div>
            )}
          </dl>
        </aside>
        )}
      </div>
    </div>
  );
}
