import { useRef, useState, type ReactNode } from 'react';
import { ArrowLeft, ArrowRight, CalendarDays, Check, Ticket } from 'lucide-react';
import { ReservationSlotsEditor, isValidReservationSlot, type ReservationSlot } from './ReservationSlotsEditor';
import { UniversalSpaceStudio } from './UniversalSpaceStudio';
import { CustomGridSandboxStudio, type SandboxLayout } from './CustomGridSandboxStudio';
import { registerTicketing, ticketingLayout } from '../api/ticketingRegistration';
import { registerEntryEvent } from '../api/entryTickets';

type RegistrationMode = 'ticketing' | 'general';
type ReservationUnit = 'seat' | 'quantity';
type Category = 'performance' | 'movie' | 'exhibition' | 'popup' | 'collab_cafe' | 'festival';

const categories: Record<Category, string> = {
  performance: '공연', movie: '영화', exhibition: '전시', popup: '팝업스토어',
  collab_cafe: '콜라보카페', festival: '축제',
};
const inputClass = 'block w-full min-w-0 rounded-xl border border-stone-300 bg-white px-3 py-2.5 text-sm outline-none focus:border-stone-900 focus-visible:outline-2 focus-visible:outline-amber-600';
const draftKey = 'popcon.event-registration.draft';

function isStoredSlot(value: unknown): value is ReservationSlot {
  if (!value || typeof value !== 'object') return false;
  const slot = value as Record<string, unknown>;
  return ['id', 'date', 'startsAt', 'endsAt', 'capacity'].every(key => typeof slot[key] === 'string')
    && isValidReservationSlot(value as ReservationSlot);
}

function Field({ label, children }: { label: string; children: ReactNode }) {
  return <label className="block space-y-2 text-sm font-bold text-stone-700"><span>{label}</span>{children}</label>;
}

function PosterPreview({ url }: { url: string }) {
  const [status, setStatus] = useState<'loading' | 'loaded' | 'error'>('loading');
  const isImageUrl = /^https?:\/\//i.test(url);
  return (
    <figure aria-label="포스터 미리보기" aria-busy={Boolean(url) && isImageUrl && status === 'loading'}
      className="relative flex aspect-[3/4] w-full items-center justify-center overflow-hidden rounded-xl border border-stone-200 bg-stone-50">
      {url && isImageUrl && <img src={url} alt="행사 포스터 미리보기"
        onLoad={() => setStatus('loaded')} onError={() => setStatus('error')}
        className={`size-full object-contain ${status === 'loaded' ? '' : 'invisible'}`} />}
      {url && (!isImageUrl || status !== 'loaded') && <p role="status" className="absolute inset-0 flex items-center justify-center p-4 text-center text-sm text-stone-500">
        {!isImageUrl ? 'http:// 또는 https://로 시작하는 이미지 URL을 입력하세요.'
          : status === 'error' ? '이미지를 불러올 수 없습니다. URL을 확인해 주세요.' : '이미지를 불러오는 중…'}
      </p>}
    </figure>
  );
}

export function EventRegistrationPage() {
  const [mode, setMode] = useState<RegistrationMode | null>(null);
  const [unit, setUnit] = useState<ReservationUnit>('seat');
  const [step, setStep] = useState(0);
  const [title, setTitle] = useState('');
  const [category, setCategory] = useState<Category>('performance');
  const [description, setDescription] = useState('');
  const [poster, setPoster] = useState('');
  const [venue, setVenue] = useState('');
  const [address, setAddress] = useState('');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const [price, setPrice] = useState('');
  const [opensAt, setOpensAt] = useState('');
  const [closesAt, setClosesAt] = useState('');
  const [maxPerMember, setMaxPerMember] = useState('1');
  const [scheduleDate, setScheduleDate] = useState('');
  const [scheduleTime, setScheduleTime] = useState('');
  const [slots, setSlots] = useState<ReservationSlot[]>([]);
  const [studioOpen, setStudioOpen] = useState(false);
  const [layout, setLayout] = useState<SandboxLayout>();
  const [submitting, setSubmitting] = useState(false);
  const [registeredId, setRegisteredId] = useState<number>();
  const [message, setMessage] = useState('');
  const [hasDraft, setHasDraft] = useState(() => {
    try { return localStorage.getItem(draftKey) !== null; } catch { return false; }
  });
  const form = useRef<HTMLFormElement>(null);
  const isTicketing = mode === 'ticketing';
  const steps = ['기본정보', isTicketing ? '티켓팅 설정' : '예약 설정', '최종확인'];

  function selectMode(value: RegistrationMode) {
    setMode(value);
    setUnit(value === 'ticketing' ? 'seat' : 'quantity');
    setStep(0);
    setStudioOpen(false);
    setRegisteredId(undefined);
    setMessage('');
  }

  function next() {
    setMessage('');
    if (!form.current?.reportValidity()) return;
    if (step === 0 && (!title.trim() || !venue.trim() || !address.trim() || !description.trim())) {
      setMessage('행사명·장소·주소·설명을 입력하세요.');
      return;
    }
    if (step === 0 && startDate > endDate) {
      setMessage('행사 종료일은 시작일 이후로 선택하세요.');
      return;
    }
    if (step === 1) {
      if (opensAt >= closesAt) {
        setMessage('접수 종료 시각은 시작 시각보다 늦게 설정하세요.');
        return;
      }
      if (unit === 'quantity' && (!slots.length || !slots.every(isValidReservationSlot))) {
        setMessage('방문 시간대를 추가하고 날짜·시각·정원을 모두 입력하세요.');
        return;
      }
      if (unit === 'quantity' && slots.some(slot => slot.date < startDate || slot.date > endDate)) {
        setMessage('방문 날짜는 행사 기간 안에서 선택하세요.');
        return;
      }
      if (isTicketing && (studioOpen || !layout)) {
        setMessage('좌석을 배치하고 배치 적용을 눌러 주세요.');
        return;
      }
      if (!isTicketing && unit === 'seat' && (scheduleDate < startDate || scheduleDate > endDate)) {
        setMessage('회차 날짜는 행사 기간 안에서 선택하세요.');
        return;
      }
    }
    setStep(value => value + 1);
    window.scrollTo({ top: 0, behavior: 'instant' });
  }

  function saveDraft() {
    const draft = {
      mode, unit, title: title.trim(), category, description, poster, venue, address,
      startDate, endDate, price, opensAt, closesAt, maxPerMember,
      schedule: unit === 'seat' ? { date: scheduleDate, time: scheduleTime } : slots,
    };
    try {
      localStorage.setItem(draftKey, JSON.stringify(draft));
      setHasDraft(true);
      setMessage('등록 내용을 이 브라우저에 임시 저장했습니다.');
    } catch {
      setMessage('임시 저장에 실패했습니다. 브라우저 저장 공간을 확인해 주세요.');
    }
  }

  function applyLayout(snapshot: SandboxLayout) {
    try {
      ticketingLayout(snapshot);
      setLayout(snapshot);
      setStudioOpen(false);
      setMessage('좌석 배치를 적용했어요.');
    } catch (error) {
      setMessage(error instanceof Error ? error.message : '좌석 배치를 확인해 주세요.');
    }
  }

  async function submitTicketing() {
    if (!layout || submitting || registeredId) return;
    setSubmitting(true);
    setMessage('');
    try {
      const result = await registerTicketing({
        ...ticketingLayout(layout),
        title: title.trim(), category: category.toUpperCase(), description: description.trim(),
        posterUrl: poster.trim(), venue: venue.trim(), address: address.trim(), startDate, endDate,
        bookingOpensAt: opensAt, bookingClosesAt: closesAt, maxPerMember: Number(maxPerMember),
      });
      setRegisteredId(result.ticketingId);
      setMessage(`티켓팅을 등록했어요. 등록 번호 ${result.ticketingId} · 승인 대기`);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : '티켓팅 등록에 실패했어요.');
    } finally {
      setSubmitting(false);
    }
  }

  // [P] 일반예매 · 인원 예약: 서버에 저장 (방문 시간대 → 회차 + 입장권, 관리자 승인 대기)
  async function submitGeneral() {
    if (submitting || registeredId) return;
    if (unit !== 'quantity') {
      // TODO(확인 필요): 좌석 지정 일반예매는 배치도 저장이 아직 없어 서버에 등록하지 못한다
      setMessage('좌석 지정 일반예매는 아직 등록할 수 없어요. 티켓팅으로 등록하거나 인원 예약으로 바꿔 주세요.');
      return;
    }
    setSubmitting(true);
    setMessage('');
    try {
      const result = await registerEntryEvent({
        title: title.trim(), category: category.toUpperCase(), description: description.trim(),
        posterUrl: poster.trim(), venue: venue.trim(), address: address.trim(), startDate, endDate,
        bookingOpensAt: opensAt, bookingClosesAt: closesAt, maxPerMember: Number(maxPerMember), price: Number(price),
        slots: slots.map(slot => ({ date: slot.date, startsAt: slot.startsAt, endsAt: slot.endsAt, capacity: Number(slot.capacity) })),
      });
      setRegisteredId(result.eventId);
      setMessage(`일반예매 행사를 등록했어요. 등록 번호 ${result.eventId} · 회차 ${result.scheduleCount}개 · 승인 대기`);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : '일반예매 등록에 실패했어요.');
    } finally {
      setSubmitting(false);
    }
  }

  function loadDraft() {
    try {
      const data = JSON.parse(localStorage.getItem(draftKey) || 'null');
      const fields = [
        ['title', setTitle], ['description', setDescription], ['poster', setPoster],
        ['venue', setVenue], ['address', setAddress], ['startDate', setStartDate],
        ['endDate', setEndDate], ['price', setPrice], ['opensAt', setOpensAt],
        ['closesAt', setClosesAt], ['maxPerMember', setMaxPerMember],
      ] as const;
      if (!data || !['ticketing', 'general'].includes(data.mode)
        || !['seat', 'quantity'].includes(data.unit)
        || !Object.hasOwn(categories, data.category)
        || !fields.every(([key]) => typeof data[key] === 'string')
        || !['1', '2', '3', '4'].includes(data.maxPerMember)) throw new Error('Invalid draft');
      if (data.unit === 'quantity'
        && (!Array.isArray(data.schedule) || !data.schedule.length || !data.schedule.every(isStoredSlot))) throw new Error('Invalid slots');
      if (data.unit === 'seat'
        && (!data.schedule || typeof data.schedule.date !== 'string' || typeof data.schedule.time !== 'string')) throw new Error('Invalid schedule');

      fields.forEach(([key, setter]) => setter(data[key]));
      setMode(data.mode);
      setUnit(data.mode === 'ticketing' ? 'seat' : data.unit);
      setCategory(data.category);
      if (data.unit === 'quantity') setSlots(data.schedule);
      else {
        setScheduleDate(data.schedule.date);
        setScheduleTime(data.schedule.time);
      }
      setStep(0);
      setMessage('임시 저장한 내용을 불러왔습니다.');
    } catch {
      setMessage('저장한 내용을 불러오지 못했습니다. 새로 입력해 주세요.');
    }
  }

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-5 py-8 sm:px-8">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-black tracking-tight">
          {mode ? (isTicketing ? '티켓팅 행사등록' : '일반예매 행사등록') : '행사등록'}
        </h1>
        {mode && <button type="button" disabled={submitting}
          onClick={() => { setMode(null); setMessage(''); if (registeredId) setLayout(undefined); }}
          className="cursor-pointer text-sm text-stone-500 underline underline-offset-4">예매 방식 변경</button>}
      </div>

      {!mode ? (
        <section aria-labelledby="registration-mode-title" className="space-y-4">
          <h2 id="registration-mode-title" className="text-base font-bold text-stone-700">예매 방식 선택</h2>
          <div className="grid gap-4 sm:grid-cols-2">
            <button type="button" onClick={() => selectMode('ticketing')}
              className="group cursor-pointer rounded-2xl border border-stone-200 bg-white p-6 text-left hover:border-stone-900">
              <Ticket className="mb-5 size-6 text-stone-500" />
              <span className="flex items-center justify-between text-xl font-extrabold">티켓팅<ArrowRight size={18} /></span>
              <span className="mt-2 block text-sm text-stone-500">티켓 오픈 시각과 좌석 배치 설정</span>
            </button>
            <button type="button" onClick={() => selectMode('general')}
              className="group cursor-pointer rounded-2xl border border-stone-200 bg-white p-6 text-left hover:border-stone-900">
              <CalendarDays className="mb-5 size-6 text-stone-500" />
              <span className="flex items-center justify-between text-xl font-extrabold">일반예매<ArrowRight size={18} /></span>
              <span className="mt-2 block text-sm text-stone-500">방문 시간대와 정원 설정</span>
            </button>
          </div>
          {hasDraft && <button type="button" onClick={loadDraft}
            className="cursor-pointer text-sm text-stone-600 underline underline-offset-4">임시저장 불러오기</button>}
          {message && <p role="status" className="text-sm text-stone-600">{message}</p>}
        </section>
      ) : (
        <>
          <ol aria-label="행사등록 단계" className="flex border-b border-stone-200">
            {steps.map((label, index) => <li key={index} aria-current={step === index ? 'step' : undefined}
              className={`flex flex-1 items-center justify-center gap-2 border-b-2 py-3 text-sm ${step === index ? 'border-stone-900 font-bold text-stone-900' : 'border-transparent text-stone-400'}`}>
              {step > index && <Check size={15} />}{label}
            </li>)}
          </ol>

          <form ref={form} onSubmit={event => {
            event.preventDefault();
            if (step < 2) next();
            else if (isTicketing) void submitTicketing();
            else void submitGeneral();
          }}
            className="space-y-6">
            {step === 0 && (
              <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
              <section className="space-y-5 rounded-2xl border border-stone-200 bg-white p-5 sm:p-6" aria-label="행사 기본정보">
                <Field label="행사명"><input required maxLength={200} value={title} onChange={e => setTitle(e.target.value)}
                  placeholder="행사명을 입력하세요" className={inputClass} /></Field>
                <div className="grid gap-5 sm:grid-cols-2">
                  <Field label="카테고리"><select value={category} onChange={e => setCategory(e.target.value as Category)} className={inputClass}>
                    {(Object.entries(categories) as [Category, string][]).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                  </select></Field>
                  {!isTicketing && <Field label="가격 (원)"><input type="number" required min="0" step="1" value={price} onChange={e => setPrice(e.target.value)}
                    placeholder="무료 행사는 0" className={inputClass} /></Field>}
                  <Field label="행사 시작일"><input type="date" required value={startDate} onChange={e => setStartDate(e.target.value)} className={inputClass} /></Field>
                  <Field label="행사 종료일"><input type="date" required min={startDate} value={endDate} onChange={e => setEndDate(e.target.value)} className={inputClass} /></Field>
                  <Field label="장소명"><input required maxLength={100} value={venue} onChange={e => setVenue(e.target.value)} placeholder="행사가 열리는 장소" className={inputClass} /></Field>
                  <Field label="주소"><input required maxLength={200} value={address} onChange={e => setAddress(e.target.value)} placeholder="도로명 주소" className={inputClass} /></Field>
                </div>
                <Field label="포스터 이미지 URL"><input type="url" maxLength={500} value={poster} onChange={e => setPoster(e.target.value)}
                  placeholder="https://" className={inputClass} /></Field>
                <Field label="행사 설명"><textarea required maxLength={10000} rows={5} value={description} onChange={e => setDescription(e.target.value)}
                  placeholder="행사 내용을 입력하세요" className={inputClass} /></Field>
              </section>
              <aside aria-label="포스터 영역" className="min-w-0 lg:sticky lg:top-24">
                <PosterPreview key={poster.trim()} url={poster.trim()} />
              </aside>
              </div>
            )}

            {step === 1 && (
              <>
                <section className="space-y-5 rounded-2xl border border-stone-200 bg-white p-5 sm:p-6">
                  <h2 className="text-lg font-bold">{isTicketing ? '티켓 오픈 일정' : '예약 접수 기간'}</h2>
                  <div className="grid gap-5 sm:grid-cols-2">
                    <Field label={isTicketing ? '티켓 오픈 시각' : '예약 접수 시작'}>
                      <input type="datetime-local" required value={opensAt} onChange={e => setOpensAt(e.target.value)} className={inputClass} />
                    </Field>
                    <Field label={isTicketing ? '티켓 판매 종료' : '예약 접수 종료'}>
                      <input type="datetime-local" required min={opensAt} value={closesAt} onChange={e => setClosesAt(e.target.value)} className={inputClass} />
                    </Field>
                    <Field label="1인당 예약 한도"><select value={maxPerMember} onChange={e => setMaxPerMember(e.target.value)} className={inputClass}>
                      {[1, 2, 3, 4].map(value => <option key={value} value={value}>{value}{unit === 'seat' ? '매' : '명'}</option>)}
                    </select></Field>
                  </div>
                  {!isTicketing && <fieldset className="border-t border-stone-100 pt-4">
                    <legend className="text-sm font-bold">예약 단위</legend>
                    <div className="mt-2 flex gap-5 text-sm">
                      <label className="flex items-center gap-2"><input type="radio" name="reservation-unit" checked={unit === 'seat'}
                        onChange={() => setUnit('seat')} className="accent-stone-900" />좌석 지정</label>
                      <label className="flex items-center gap-2"><input type="radio" name="reservation-unit" checked={unit === 'quantity'}
                        onChange={() => setUnit('quantity')} className="accent-stone-900" />인원 예약</label>
                    </div>
                  </fieldset>}
                </section>

                {isTicketing ? (
                  <section className="space-y-5 rounded-2xl border border-stone-200 bg-white p-5 sm:p-6">
                    <h2 className="text-lg font-bold">좌석 배치</h2>
                    <button type="button" onClick={() => setStudioOpen(value => !value)} aria-expanded={studioOpen}
                      className="cursor-pointer rounded-xl border border-stone-300 px-4 py-2 text-sm font-bold">
                      {studioOpen ? '편집 취소' : '좌석 배치 편집'}
                    </button>
                    {studioOpen ? <CustomGridSandboxStudio forTicketing initialLayout={layout}
                      venueName={venue} onSaveLayout={applyLayout} />
                      : layout && <p>{layout.columns} × {layout.rows} · {ticketingLayout(layout).seats.length}석</p>}
                  </section>
                ) : unit === 'quantity' ? (
                  <ReservationSlotsEditor slots={slots} onChange={setSlots} />
                ) : (
                  <section className="space-y-5 rounded-2xl border border-stone-200 bg-white p-5 sm:p-6">
                    <h2 className="text-lg font-bold">회차와 좌석</h2>
                    <div className="grid gap-5 sm:grid-cols-2">
                      <Field label="회차 날짜"><input type="date" required min={startDate} max={endDate} value={scheduleDate}
                        onChange={e => setScheduleDate(e.target.value)} className={inputClass} /></Field>
                      <Field label="회차 시작 시각"><input type="time" required value={scheduleTime} onChange={e => setScheduleTime(e.target.value)} className={inputClass} /></Field>
                    </div>
                    <button type="button" onClick={() => setStudioOpen(value => !value)} aria-expanded={studioOpen}
                      className="cursor-pointer rounded-xl border border-stone-300 px-4 py-2 text-sm font-bold">{studioOpen ? '좌석 배치 닫기' : '좌석 배치 편집'}</button>
                    {studioOpen && <UniversalSpaceStudio venueName={venue} eventCategory={category} onShowToast={setMessage} />}
                    {studioOpen && <p className="text-xs text-stone-500">좌석 배치는 화면 미리보기이며, 배치도 저장은 추후 연결됩니다.</p>}
                  </section>
                )}

              </>
            )}

            {step === 2 && (
              <section className="space-y-6 rounded-2xl border border-stone-200 bg-white p-5 sm:p-6" aria-label="등록 내용 확인">
                {poster.trim() && <div className="max-w-64"><PosterPreview key={poster.trim()} url={poster.trim()} /></div>}
                <div className="border-b border-stone-100 pb-5">
                  <p className="mb-2 text-sm text-stone-500">{isTicketing ? '티켓팅' : '일반예매'} · {categories[category]}</p>
                  <h2 className="text-xl font-extrabold">{title}</h2>
                  <p className="mt-3 whitespace-pre-wrap text-sm leading-6 text-stone-600">{description}</p>
                </div>
                <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-4 text-sm">
                  <dt className="text-stone-500">행사 기간</dt><dd>{startDate} ~ {endDate}</dd>
                  <dt className="text-stone-500">장소</dt><dd>{venue}<br />{address}</dd>
                  {!isTicketing && <><dt className="text-stone-500">가격</dt><dd>{Number(price).toLocaleString('ko-KR')}원</dd></>}
                  <dt className="text-stone-500">접수 기간</dt><dd>{opensAt.replace('T', ' ')} ~ {closesAt.replace('T', ' ')}</dd>
                  <dt className="text-stone-500">예약 단위</dt><dd>{unit === 'seat' ? '좌석 지정' : '인원 예약'}</dd>
                  <dt className="text-stone-500">1인 한도</dt><dd>{maxPerMember}{unit === 'seat' ? '매' : '명'}</dd>
                  {isTicketing && layout && <><dt className="text-stone-500">좌석 배치</dt><dd>{layout.columns} × {layout.rows} · {ticketingLayout(layout).seats.length}석</dd></>}
                  {!isTicketing && unit === 'seat' && <><dt className="text-stone-500">회차</dt><dd>{scheduleDate} {scheduleTime}</dd></>}
                </dl>
                {unit === 'quantity' && <div className="overflow-x-auto">
                  <table className="w-full text-left text-sm">
                    <caption className="mb-3 text-left font-bold">방문 시간대</caption>
                    <thead className="border-b border-stone-200 text-stone-500"><tr><th className="py-2 font-medium">날짜</th><th className="py-2 font-medium">시간</th><th className="py-2 font-medium">정원</th></tr></thead>
                    <tbody>{slots.map(slot => <tr key={slot.id} className="border-b border-stone-100">
                      <td className="py-3">{slot.date}</td><td className="py-3">{slot.startsAt} ~ {slot.endsAt}</td><td className="py-3">{slot.capacity}명</td>
                    </tr>)}</tbody>
                  </table>
                </div>}
              </section>
            )}
            {message && <p role="status" className="rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-stone-700">{message}</p>}
            <div className="flex flex-wrap items-center justify-between gap-3">
              <button type="button" onClick={() => { setStep(value => Math.max(0, value - 1)); setMessage(''); }}
                disabled={step === 0 || submitting || Boolean(registeredId)} className="flex cursor-pointer items-center gap-1.5 rounded-xl border border-stone-300 px-4 py-2.5 text-sm font-bold disabled:cursor-default disabled:opacity-40">
                <ArrowLeft size={16} />이전
              </button>
              <div className="flex flex-wrap items-center justify-end gap-2">
                {!isTicketing && step === 2 && !registeredId && (
                  <button type="button" onClick={saveDraft} disabled={submitting}
                    className="cursor-pointer rounded-xl border border-stone-300 px-4 py-2.5 text-sm font-bold disabled:opacity-50">
                    이 브라우저에 임시저장
                  </button>
                )}
                <button type="submit" disabled={submitting || Boolean(registeredId)}
                  className="flex cursor-pointer items-center gap-1.5 rounded-xl bg-stone-900 px-5 py-2.5 text-sm font-bold text-white hover:bg-stone-700 disabled:opacity-50">
                  {submitting ? '등록 중…' : registeredId ? '등록 완료' : step < 2 ? '다음' : isTicketing ? '티켓팅 등록' : '일반예매 등록'}<ArrowRight size={16} />
                </button>
              </div>
            </div>
          </form>
        </>
      )}
    </div>
  );
}
