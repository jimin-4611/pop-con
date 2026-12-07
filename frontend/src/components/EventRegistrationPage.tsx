import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { ArrowLeft, ArrowRight, CalendarDays, Check, RefreshCw, Ticket } from 'lucide-react';
import {
  ReservationSlotsEditor, isValidReservationSlot, sortSlots, type ReservationSlot, type TimeSlot,
} from './ReservationSlotsEditor';
import { SEAT_PRICE_MAX, deriveSeats, parseDraft, toTicketingPayload, type SeatMapDraft } from './seatmap/model';
import { useSeatMapEditorWindow } from './seatmap/editorWindow';
import {
  SEAT_MAX_ROUNDS, fetchTicketingForEdit, isVersionConflict, registerTicketing, updateTicketing,
  type LayoutPayload, type TicketingEditView, type TicketingInput,
} from '../api/ticketingRegistration';
import { ApiError } from '../api/http';
import { registerEntryEvent } from '../api/entryTickets';
import { TagInput } from './TagInput';

/** 행사 공지 최대 글자 수 (서버 Policy.EVENT_NOTICE_MAX_LENGTH) */
const NOTICE_MAX_LENGTH = 2000;
import { isAllowedImageUrl } from '../api/uploads';
import { ImageUploadField } from './upload/ImageUploadField';
import { AddressSearchField } from './AddressSearchField';
import { newId } from '../utils/newId';
import {
  REGISTRATION_MODES, followStartDate, lastRoundStart, nextFullHourInSeoul, nextRound, type RegistrationMode,
} from './registrationModel';
import { useLeaveGuard } from '../utils/leaveGuard';

// 편집기는 열 때만 받는다 (지정석 편집기는 새 창에서 열린다: seatmap/editorWindow)
/** [P] 일반예매 예약 접수 최소 기간 (하루). 이보다 짧으면 티켓팅으로 등록하게 안내한다 */
const GENERAL_MIN_PERIOD_MS = 24 * 60 * 60 * 1000;
const SHORT_PERIOD_MESSAGE = '예약 접수 기간이 짧을 경우 티켓팅으로 행사를 등록해주세요.';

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

const newRound = (): TimeSlot => ({ id: newId(), date: '', startsAt: '', endsAt: '' });

function isStoredRound(value: unknown): value is TimeSlot {
  if (!value || typeof value !== 'object') return false;
  const round = value as Record<string, unknown>;
  return ['id', 'date', 'startsAt', 'endsAt'].every(key => typeof round[key] === 'string');
}

/** [P][T] 회차 한 줄 검사. 서버(POST /api/partner/ticketing)와 같은 규칙 */
function roundProblem(round: TimeSlot, rounds: TimeSlot[], startDate: string, endDate: string, opensAt: string) {
  if (!round.date || !round.startsAt || !round.endsAt) return '회차 날짜와 시작·종료 시각을 입력하세요.';
  if (round.date < startDate || round.date > endDate) return '회차 날짜는 행사 기간 안에서 선택하세요.';
  if (round.startsAt >= round.endsAt) return '회차의 종료 시각은 시작보다 늦어야 해요.';
  if (rounds.some(other => other !== round && other.date === round.date && other.startsAt === round.startsAt)) {
    return '같은 날짜·시작 시각의 회차가 겹쳐요.';
  }
  if (opensAt && opensAt >= `${round.date}T${round.startsAt}`) return '티켓 오픈 시각은 모든 회차 시작보다 빨라야 해요.';
  return null;
}

function roundsProblem(rounds: TimeSlot[], startDate: string, endDate: string, opensAt: string) {
  if (!rounds.length) return '공연 회차를 1개 이상 추가하세요.';
  if (rounds.length > SEAT_MAX_ROUNDS) return `회차는 ${SEAT_MAX_ROUNDS}개까지 등록할 수 있어요.`;
  for (const [index, round] of rounds.entries()) {
    const problem = roundProblem(round, rounds, startDate, endDate, opensAt);
    if (problem) return `${index + 1}회차: ${problem}`;
  }
  return null;
}

function Field({ label, children }: { label: string; children: ReactNode }) {
  return <label className="block space-y-2 text-sm font-bold text-stone-700"><span>{label}</span>{children}</label>;
}

function PosterPreview({ url }: { url: string }) {
  const [status, setStatus] = useState<'loading' | 'loaded' | 'error'>('loading');
  const isImageUrl = isAllowedImageUrl(url);
  return (
    <figure aria-label="포스터 미리보기" aria-busy={Boolean(url) && isImageUrl && status === 'loading'}
      className="relative flex aspect-[3/4] w-full items-center justify-center overflow-hidden rounded-xl border border-stone-200 bg-stone-50">
      {url && isImageUrl && <img src={url} alt="행사 포스터 미리보기"
        onLoad={() => setStatus('loaded')} onError={() => setStatus('error')}
        className={`size-full object-contain ${status === 'loaded' ? '' : 'invisible'}`} />}
      {url && (!isImageUrl || status !== 'loaded') && <p role="status" className="absolute inset-0 flex items-center justify-center p-4 text-center text-sm text-stone-500">
        {!isImageUrl ? 'http:// 또는 https://로 시작하는 이미지 URL을 입력하거나 파일을 올려 주세요.'
          : status === 'error' ? '이미지를 불러올 수 없습니다. URL을 확인해 주세요.' : '이미지를 불러오는 중…'}
      </p>}
    </figure>
  );
}

// [T-02] 적용한 좌석 배치 한 줄 요약
function layoutSummary(layout: SeatMapDraft) {
  const seats = deriveSeats(layout).seats;
  const grades = layout.grades
    .map(grade => ({ grade, count: seats.filter(seat => seat.gradeId === grade.id).length }))
    .filter(item => item.count > 0)
    .map(item => `${item.grade.name} ${item.count.toLocaleString('ko-KR')}석`);
  return `${seats.length.toLocaleString('ko-KR')}석 · 구역 ${layout.sections.length}개 · ${grades.join(', ')}`;
}

const EDIT_STATUS: Record<string, string> = { PENDING: '심사 대기', APPROVED: '공개 중', REJECTED: '반려' };

/** [P-03] 저장해 둔 편집기 상태. 읽을 수 없으면 null (예전 배치도) */
function readDraft(text: string | null) {
  if (!text) return null;
  try {
    return parseDraft(JSON.parse(text));
  } catch {
    return null;
  }
}

/** [P-03] 수정 중인 티켓팅. version은 저장할 때 보낼 배치도 version */
interface EditSession { view: TicketingEditView; version: number }

const MODE_ICONS = { ticketing: Ticket, general: CalendarDays };

export function EventRegistrationPage({ editTicketingId, onBack, initialMode, onOpenMyEvents, onRestart }: {
  /** [P-03] 있으면 등록한 티켓팅 수정 화면 */
  editTicketingId?: number;
  onBack?: () => void;
  /** [P] 관계자 센터에서 예매 방식을 골라 들어오면 방식 선택을 건너뛴다 (새 등록일 때만) */
  initialMode?: RegistrationMode;
  onOpenMyEvents?: () => void;
  onRestart?: () => void;
} = {}) {
  const startMode = editTicketingId ? null : initialMode ?? null;
  const [mode, setMode] = useState<RegistrationMode | null>(startMode);
  const [unit, setUnit] = useState<ReservationUnit>(startMode === 'general' ? 'quantity' : 'seat');
  const [step, setStep] = useState(0);
  const [title, setTitle] = useState('');
  const [category, setCategory] = useState<Category>('performance');
  const [description, setDescription] = useState('');
  // [P][C-10] 행사 공지 · [P][C-05] 소개 태그
  const [notice, setNotice] = useState('');
  const [tags, setTags] = useState<string[]>([]);
  const [poster, setPoster] = useState('');
  const [venue, setVenue] = useState('');
  const [address, setAddress] = useState('');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const [price, setPrice] = useState('');
  const [opensAt, setOpensAt] = useState(() => startMode === 'ticketing' ? nextFullHourInSeoul(new Date()) : '');
  // null이면 손대지 않은 것: 티켓팅은 마지막 회차 시작을 따라간다. 직접 고치거나 불러온 값은 그대로 둔다
  const [closesAtInput, setClosesAtInput] = useState<string | null>(null);
  const [maxPerMember, setMaxPerMember] = useState('1');
  const [scheduleDate, setScheduleDate] = useState('');
  const [scheduleTime, setScheduleTime] = useState('');
  const [slots, setSlots] = useState<ReservationSlot[]>([]);
  const [rounds, setRounds] = useState<TimeSlot[]>(() => [nextRound(undefined, '', '')]);
  const [studioOpen, setStudioOpen] = useState(false);
  const [layout, setLayout] = useState<SeatMapDraft>();
  const [submitting, setSubmitting] = useState(false);
  const [registeredId, setRegisteredId] = useState<number>();
  const [message, setMessage] = useState('');
  const [hasDraft, setHasDraft] = useState(() => {
    try { return localStorage.getItem(draftKey) !== null; } catch { return false; }
  });
  const [edit, setEdit] = useState<EditSession | null>(null);
  const [loadError, setLoadError] = useState('');
  const [conflict, setConflict] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const isTicketing = mode === 'ticketing';
  // [P][T] 좌석 지정은 티켓팅이든 일반예매든 같은 방식(공연 회차 + 좌석 배치도 + 지정석 등록)으로 받는다
  const usesSeatMap = isTicketing || unit === 'seat';
  const closesAt = closesAtInput ?? (usesSeatMap ? lastRoundStart(rounds) : '');
  // [P] 일반예매 예약 접수 기간이 하루보다 짧을 때 띄우는 안내 팝업
  const [shortPeriodOpen, setShortPeriodOpen] = useState(false);
  // [P-03] 예전 배치도는 새 배치를 적용하기 전까지 지금 좌석을 그대로 다시 보낸다
  const savedLayout = edit && !layout ? edit.view.layout : undefined;
  const seatEditor = useSeatMapEditorWindow(layout, applyLayout);
  // [P-03] 판매 흔적 등으로 고칠 수 없는 티켓팅은 같은 화면을 읽기 전용으로 보여 준다
  const readOnly = edit !== null && !edit.view.editable;
  // [P] 저장하지 않고 나가려 하면 묻는다. 불러온(또는 처음) 상태와 지금 입력을 비교한다
  const snapshot = useMemo(() => JSON.stringify({
    mode, unit, title, category, description, notice, tags, poster, venue, address, startDate, endDate, price,
    opensAt, closesAt, maxPerMember, slots, rounds: rounds.map(({ id: _id, ...round }) => round), layout,
  }), [mode, unit, title, category, description, notice, tags, poster, venue, address, startDate, endDate, price,
    opensAt, closesAt, maxPerMember, slots, rounds, layout]);
  const [baseline, setBaseline] = useState<string | null>(null);
  useEffect(() => { if (baseline === null) setBaseline(snapshot); }, [baseline, snapshot]);
  const dirty = mode !== null && !readOnly && registeredId === undefined && baseline !== null && snapshot !== baseline;
  useEffect(() => {
    if (!dirty) return;
    const warn = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = ''; };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [dirty]);
  // 상단 메뉴 탭·알림 링크·로그아웃으로 나갈 때도 묻는다 (App의 이동 함수가 확인한다)
  useLeaveGuard(dirty, '저장하지 않은 입력 내용이 있어요. 이 화면을 나갈까요?');

  useEffect(() => {
    if (!editTicketingId) return;
    const controller = new AbortController();
    setLoadError('');
    fetchTicketingForEdit(editTicketingId, controller.signal).then(view => {
      const draft = readDraft(view.editorDraft);
      const loaded = view.category.toLowerCase();
      setMode('ticketing');
      setUnit('seat');
      setStep(0);
      setStudioOpen(false);
      seatEditor.close();
      setRegisteredId(undefined);
      setConflict(false);
      setMessage('');
      setTitle(view.title);
      setCategory(Object.hasOwn(categories, loaded) ? loaded as Category : 'performance');
      setDescription(view.description ?? '');
      setNotice(view.notice ?? '');
      setTags(view.tags ?? []);
      setPoster(view.posterUrl ?? '');
      setVenue(view.venue ?? '');
      setAddress(view.address ?? '');
      setStartDate(view.startDate);
      setEndDate(view.endDate);
      setOpensAt(view.bookingOpensAt.slice(0, 16));
      setClosesAtInput(view.bookingClosesAt.slice(0, 16));
      setMaxPerMember(String(view.maxPerMember));
      // 회차가 없는 예전 티켓팅은 빈 회차 한 줄로 시작한다
      setRounds(view.rounds.length
        ? view.rounds.map(round => ({
          id: newId(), date: round.date, startsAt: round.startsAt.slice(0, 5), endsAt: round.endsAt.slice(0, 5),
          cast: round.cast ?? '',
        }))
        : [newRound()]);
      setLayout(draft ?? undefined);
      setEdit({ view, version: view.version });
      setBaseline(null);
    }).catch((error: unknown) => {
      if (!controller.signal.aborted) setLoadError(error instanceof Error ? error.message : '티켓팅을 불러오지 못했어요.');
    });
    return () => controller.abort();
  }, [editTicketingId, reloadKey]);
  const steps = ['기본정보', isTicketing ? '티켓팅 설정' : '예약 설정', '최종확인'];

  function selectMode(value: RegistrationMode) {
    setMode(value);
    setUnit(value === 'ticketing' ? 'seat' : 'quantity');
    if (value === 'ticketing') setOpensAt(current => current || nextFullHourInSeoul(new Date()));
    setStep(0);
    setStudioOpen(false);
    // 일반예매로 바꾸면 좌석 배치를 쓰지 않는다. 티켓팅을 다시 고르면 편집 중인 창은 그대로 둔다
    if (value !== 'ticketing') seatEditor.close();
    setRegisteredId(undefined);
    setMessage('');
    setBaseline(null);
  }

  function next() {
    setMessage('');
    if (readOnly) {
      // 읽기 전용은 저장하지 않으니 단계만 넘긴다 (지난 회차 같은 검사로 막히지 않게)
      setStep(value => value + 1);
      window.scrollTo({ top: 0, behavior: 'instant' });
      return;
    }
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
      // [P] 일반예매는 접수 기간이 하루 이상이어야 한다. 짧게 여는 판매는 티켓팅(대기실)으로 받는다
      if (!isTicketing && Date.parse(closesAt) - Date.parse(opensAt) < GENERAL_MIN_PERIOD_MS) {
        setShortPeriodOpen(true);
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
      if (unit === 'quantity') {
        // [P] 서버 EntryRegistrationService.requireSellable과 같은 검사
        const starts = slots.map(slot => `${slot.date}T${slot.startsAt}`).sort();
        if (opensAt >= starts[0]) {
          setMessage('예약 접수 시작은 모든 방문 시간대 시작보다 빨라야 해요.');
          return;
        }
        if (closesAt > starts[starts.length - 1]) {
          setMessage('예약 접수 종료는 마지막 방문 시간대 시작보다 늦을 수 없어요.');
          return;
        }
      }
      if (usesSeatMap) {
        const sorted = sortSlots(rounds);
        const problem = roundsProblem(sorted, startDate, endDate, opensAt);
        setRounds(sorted);
        if (problem) {
          setMessage(problem);
          return;
        }
      }
      if (usesSeatMap && (seatEditor.isOpen || (!layout && !savedLayout))) {
        setMessage(seatEditor.isOpen ? '좌석 배치 편집 창에서 배치 적용을 눌러 주세요.' : '좌석을 배치하고 배치 적용을 눌러 주세요.');
        return;
      }
    }
    setStep(value => value + 1);
    window.scrollTo({ top: 0, behavior: 'instant' });
  }

  // [P][T] 티켓팅은 오픈·마감·1인 한도와 회차 목록, 적용한 좌석 배치(SeatMapDraft)까지 저장한다
  function saveDraft() {
    const draft = {
      mode, unit, title: title.trim(), category, description, notice, tags, poster, venue, address,
      startDate, endDate, price, opensAt, closesAt, maxPerMember,
      schedule: unit === 'seat' ? { date: scheduleDate, time: scheduleTime } : slots,
      rounds,
      layout: usesSeatMap ? layout ?? null : null,
    };
    try {
      localStorage.setItem(draftKey, JSON.stringify(draft));
      setHasDraft(true);
      setMessage('등록 내용을 이 브라우저에 임시 저장했습니다.');
    } catch {
      setMessage('임시 저장에 실패했습니다. 브라우저 저장 공간을 확인해 주세요.');
    }
  }

  /** 편집 창이 보낸 배치를 적용한다. 못 하면 그 이유를 돌려주고, 편집 창은 닫히지 않고 이유를 보여 준다 */
  function applyLayout(snapshot: SeatMapDraft): string | null {
    if (!isTicketing) return '행사 등록 화면에서 티켓팅을 고른 뒤 다시 배치 적용을 눌러 주세요.';
    try {
      toTicketingPayload(snapshot);
      setLayout(snapshot);
      setMessage('좌석 배치를 적용했어요.');
      return null;
    } catch (error) {
      const problem = error instanceof Error ? error.message : '좌석 배치를 확인해 주세요.';
      setMessage(problem);
      return problem;
    }
  }

  function openSeatEditor() {
    if (!seatEditor.open()) setMessage('브라우저가 새 창을 막았어요. 주소창의 팝업 차단을 풀고 다시 눌러 주세요.');
  }

  async function submitTicketing() {
    if ((!layout && !savedLayout) || submitting || registeredId || (edit && !edit.view.editable)) return;
    setSubmitting(true);
    setMessage('');
    setConflict(false);
    try {
      let seats: LayoutPayload;
      if (layout) seats = toTicketingPayload(layout);
      else {
        const { columns, rows, seats: current, facilities } = savedLayout!;
        seats = { columns, rows, seats: current, facilities };
      }
      const input: TicketingInput = {
        ...seats,
        title: title.trim(), category: category.toUpperCase(), description: description.trim(),
        posterUrl: poster.trim(), venue: venue.trim(), address: address.trim(), startDate, endDate,
        bookingOpensAt: opensAt, bookingClosesAt: closesAt, maxPerMember: Number(maxPerMember),
        editorDraft: layout ? JSON.stringify(layout) : null,
        rounds: sortSlots(rounds).map(({ date, startsAt, endsAt, cast }) => ({ date, startsAt, endsAt, cast: cast?.trim() || null })),
        notice: notice.trim() || null,
        tags,
        // [T-18][P] 좌석 지정 일반예매는 대기실 없이 판다. 수정은 등록할 때 정한 값을 그대로 둔다
        useWaitingRoom: edit ? edit.view.useWaitingRoom : isTicketing,
      };
      if (edit) {
        const result = await updateTicketing(edit.view.ticketingId, edit.version, input);
        setEdit({ ...edit, version: result.version });
        setRegisteredId(result.ticketingId);
        setMessage('수정을 저장했어요. 다시 심사 대기 중이에요. 관리자가 승인하면 다시 공개돼요.');
      } else {
        const result = await registerTicketing(input);
        setRegisteredId(result.ticketingId);
        setMessage(`티켓팅을 등록했어요. 등록 번호 ${result.ticketingId} · 회차 ${result.roundCount}개 · 승인 대기`);
      }
    } catch (error) {
      if (edit && isVersionConflict(error)) setConflict(true);
      else {
        if (edit && error instanceof ApiError && error.status === 409) {
          setEdit({ ...edit, view: { ...edit.view, editable: false, blockedReason: error.message } });
        }
        setMessage(error instanceof Error ? error.message : edit ? '수정을 저장하지 못했어요.' : '티켓팅 등록에 실패했어요.');
      }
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
        slots: slots.map(slot => ({
          date: slot.date, startsAt: slot.startsAt, endsAt: slot.endsAt, capacity: Number(slot.capacity),
          cast: slot.cast?.trim() || null,
        })),
        notice: notice.trim() || null,
        tags,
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
        ['closesAt', setClosesAtInput], ['maxPerMember', setMaxPerMember],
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
      setNotice(typeof data.notice === 'string' ? data.notice : '');
      setTags(Array.isArray(data.tags) ? data.tags.filter((tag: unknown): tag is string => typeof tag === 'string') : []);
      setRounds(Array.isArray(data.rounds) && data.rounds.length && data.rounds.every(isStoredRound) ? data.rounds : [newRound()]);
      const savedSeatMap = (data.mode === 'ticketing' || data.unit === 'seat') && data.layout ? parseDraft(data.layout) : null;
      setLayout(savedSeatMap ?? undefined);
      setStudioOpen(false);
      seatEditor.close();
      setRegisteredId(undefined);
      setMode(data.mode);
      setUnit(data.mode === 'ticketing' ? 'seat' : data.unit);
      setCategory(data.category);
      if (data.unit === 'quantity') setSlots(data.schedule);
      else {
        setScheduleDate(data.schedule.date);
        setScheduleTime(data.schedule.time);
      }
      setStep(0);
      setMessage(data.mode === 'ticketing' && data.layout && !savedSeatMap
        ? '임시 저장한 내용을 불러왔습니다. 좌석 배치는 읽지 못해 다시 배치해야 해요.'
        : '임시 저장한 내용을 불러왔습니다.');
    } catch {
      setMessage('저장한 내용을 불러오지 못했습니다. 새로 입력해 주세요.');
    }
  }

  return (
    // 아래 여백은 화면 오른쪽 아래 AI 도우미 버튼이 '다음' 버튼을 가리지 않게 둔다
    <div className="mx-auto max-w-5xl space-y-6 px-5 pt-8 pb-28 sm:px-8">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-black tracking-tight">
          {editTicketingId ? (readOnly ? '티켓팅 보기' : '티켓팅 수정') : mode ? (isTicketing ? '티켓팅 행사등록' : '일반예매 행사등록') : '행사등록'}
        </h1>
        {editTicketingId && onBack && <button type="button" disabled={submitting}
          onClick={() => { if (!dirty || window.confirm('저장하지 않은 수정 내용이 있어요. 내 행사로 나갈까요?')) onBack(); }}
          className="cursor-pointer text-sm text-stone-500 underline underline-offset-4">내 행사로</button>}
        {mode && !editTicketingId && <button type="button" disabled={submitting}
          onClick={() => {
            setMode(null);
            setMessage('');
            if (registeredId) {
              setLayout(undefined);
              seatEditor.close();
            }
          }}
          className="cursor-pointer text-sm text-stone-500 underline underline-offset-4">예매 방식 변경</button>}
      </div>

      {editTicketingId && !edit ? (
        <section aria-live="polite" className="space-y-3 rounded-2xl border border-stone-200 bg-white p-5 sm:p-6">
          {loadError ? <>
            <p role="alert" className="text-sm font-bold text-rose-700">{loadError}</p>
            <button type="button" onClick={() => setReloadKey(value => value + 1)}
              className="flex cursor-pointer items-center gap-1.5 rounded-xl border border-stone-300 px-4 py-2 text-sm font-bold">
              <RefreshCw size={15} />다시 시도
            </button>
          </> : <p className="text-sm text-stone-500">등록한 티켓팅을 불러오는 중…</p>}
        </section>
      ) : !mode ? (
        <section aria-labelledby="registration-mode-title" className="space-y-4">
          <h2 id="registration-mode-title" className="text-base font-bold text-stone-700">예매 방식 선택</h2>
          <div className="grid gap-4 sm:grid-cols-2">
            {REGISTRATION_MODES.map(({ mode: value, label, hint }) => {
              const Icon = MODE_ICONS[value];
              return <button key={value} type="button" onClick={() => selectMode(value)}
                className="group cursor-pointer rounded-2xl border border-stone-200 bg-white p-6 text-left hover:border-stone-900">
                <Icon className="mb-5 size-6 text-stone-500" />
                <span className="flex items-center justify-between text-xl font-extrabold">{label}<ArrowRight size={18} /></span>
                <span className="mt-2 block text-sm text-stone-500">{hint}</span>
              </button>;
            })}
          </div>
          {hasDraft && <button type="button" onClick={loadDraft}
            className="cursor-pointer text-sm text-stone-600 underline underline-offset-4">임시저장 불러오기</button>}
          {message && <p role="status" className="text-sm text-stone-600">{message}</p>}
        </section>
      ) : (
        <>
          {edit && <EditNotice edit={edit} />}
          <ol aria-label="행사등록 단계" className="flex border-b border-stone-200">
            {steps.map((label, index) => <li key={index} aria-current={step === index ? 'step' : undefined}
              className={`flex flex-1 items-center justify-center gap-2 border-b-2 py-3 text-sm ${step === index ? 'border-stone-900 font-bold text-stone-900' : 'border-transparent text-stone-400'}`}>
              {step > index && <Check size={15} />}{label}
            </li>)}
          </ol>

          <form ref={form} onSubmit={event => {
            event.preventDefault();
            if (step < 2) next();
            else if (usesSeatMap) void submitTicketing();
            else void submitGeneral();
          }}
            className="space-y-6">
            {/* [P-03] 읽기 전용이면 입력·버튼을 모두 막는다. 단계 이동 버튼은 이 밖에 있다 */}
            <fieldset disabled={readOnly} className="min-w-0 space-y-6">
            {step === 0 && (
              <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
              <section className="space-y-5 rounded-2xl border border-stone-200 bg-white p-5 sm:p-6" aria-label="행사 기본정보">
                <Field label="행사명"><input required maxLength={200} value={title} onChange={e => setTitle(e.target.value)}
                  placeholder="행사명을 입력하세요" className={inputClass} /></Field>
                <div className="grid gap-5 sm:grid-cols-2">
                  <Field label="카테고리"><select value={category} onChange={e => setCategory(e.target.value as Category)} className={inputClass}>
                    {(Object.entries(categories) as [Category, string][]).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                  </select></Field>
                  {!isTicketing && <Field label="가격 (원)"><input type="number" required min="0" max={SEAT_PRICE_MAX} step="1" value={price} onChange={e => setPrice(e.target.value)}
                    placeholder="무료 행사는 0" className={inputClass} /></Field>}
                  <Field label="행사 시작일"><input type="date" required value={startDate} onChange={e => {
                    if (!edit) setRounds(followStartDate(rounds, startDate, e.target.value));
                    setStartDate(e.target.value);
                  }} className={inputClass} /></Field>
                  <Field label="행사 종료일"><input type="date" required min={startDate} value={endDate} onChange={e => setEndDate(e.target.value)} className={inputClass} /></Field>
                  <Field label="장소명"><input required maxLength={100} value={venue} onChange={e => setVenue(e.target.value)} placeholder="행사가 열리는 장소" className={inputClass} /></Field>
                  {/* [P] 카카오 우편번호 서비스로 주소 검색. 장소명이 비어 있으면 건물명으로 채운다 */}
                  <AddressSearchField label="주소" value={address} onChange={setAddress} inputClassName={inputClass} className="sm:col-span-2"
                    onPicked={data => { if (!venue.trim() && data.buildingName) setVenue(data.buildingName.slice(0, 100)); }} />
                </div>
                <ImageUploadField label="포스터 이미지" value={poster} onChange={setPoster} preview={false}
                  hint="포스터 영역에서 미리 볼 수 있어요." inputClassName={inputClass}
                  labelClassName="block text-sm font-bold text-stone-700" />
                <Field label="행사 설명"><textarea required maxLength={10000} rows={5} value={description} onChange={e => setDescription(e.target.value)}
                  placeholder="행사 내용을 입력하세요" className={inputClass} /></Field>
                <div className="space-y-2 text-sm font-bold text-stone-700">
                  <span>소개 태그 <span className="font-normal text-stone-500">(선택)</span></span>
                  <TagInput tags={tags} onChange={setTags} inputClassName={inputClass} />
                </div>
                <Field label="행사 공지 (선택)"><textarea maxLength={NOTICE_MAX_LENGTH} rows={4} value={notice} onChange={e => setNotice(e.target.value)}
                  placeholder="입장 시간, 지연 입장, 주차, 반입 금지 물품 등 관람객이 꼭 알아야 할 내용" className={inputClass} /></Field>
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
                      <input type="datetime-local" required min={opensAt} value={closesAt} onChange={e => setClosesAtInput(e.target.value)} className={inputClass} />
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

                {usesSeatMap && <ReservationSlotsEditor kind="round" slots={rounds} onChange={setRounds} newSlot={previous => nextRound(previous, startDate, endDate)}
                  problemOf={round => roundProblem(round, rounds, startDate, endDate, opensAt)}
                  lockFirst={edit !== null} maxCount={SEAT_MAX_ROUNDS} />}

                {usesSeatMap ? (
                  <section className="space-y-5 rounded-2xl border border-stone-200 bg-white p-5 sm:p-6">
                    <h2 className="text-lg font-bold">좌석 배치</h2>
                    {seatEditor.isOpen ? <>
                      <p role="status" className="rounded-xl border border-stone-200 bg-stone-50 px-4 py-3 text-sm leading-6 text-stone-700">
                        새 창에서 좌석 배치를 편집하고 있어요. 그 창에서 ‘배치 적용’을 누르면 여기에 반영돼요.
                      </p>
                      <button type="button" onClick={openSeatEditor}
                        className="cursor-pointer rounded-xl border border-stone-300 px-4 py-2 text-sm font-bold">편집 창으로 가기</button>
                    </>
                      : <>
                        {savedLayout &&<p role="note" className="rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm leading-6 text-stone-700">
                          {edit?.view.editorDraft ? '저장한 배치 편집 정보를 읽지 못했어요.' : '편집기가 생기기 전에 만든 배치라 여기서 바로 고칠 수 없어요.'}{' '}
                          좌석을 바꾸려면 배치를 새로 만들어 주세요. ‘이미지로 자동 생성’으로 배치도 사진에서 빠르게 만들 수 있어요.
                          새 배치를 적용하지 않으면 지금 좌석 {savedLayout.seatCount.toLocaleString('ko-KR')}석이 그대로 남아요.
                        </p>}
                        {layout && <p className="text-sm text-stone-700">{layoutSummary(layout)}</p>}
                        <button type="button" onClick={openSeatEditor}
                          className="cursor-pointer rounded-xl border border-stone-300 px-4 py-2 text-sm font-bold">
                          {layout ? '좌석 배치 수정' : savedLayout ? '좌석 배치 새로 만들기' : '좌석 배치 만들기'} (새 창)
                        </button>
                      </>}
                  </section>
                ) : (
                  <ReservationSlotsEditor kind="visit" slots={slots} onChange={setSlots}
                    newSlot={() => ({ id: newId(), date: '', startsAt: '', endsAt: '', capacity: '' })}
                    problemOf={slot => isValidReservationSlot(slot) ? null
                      : '날짜·시각·정원을 입력하세요. 종료는 시작보다 늦게, 정원은 1명 이상으로 설정하세요.'} />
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
                  {tags.length > 0 && <p className="mt-3 flex flex-wrap gap-1.5">{tags.map(tag =>
                    <span key={tag} className="rounded-full bg-stone-100 px-2.5 py-1 text-xs font-bold text-stone-700">#{tag}</span>)}</p>}
                  {notice.trim() && <div className="mt-3 rounded-xl border border-amber-200 bg-amber-50 p-3 text-sm">
                    <p className="font-bold">행사 공지</p><p className="mt-1 whitespace-pre-wrap text-stone-700">{notice}</p></div>}
                </div>
                <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-4 text-sm">
                  <dt className="text-stone-500">행사 기간</dt><dd>{startDate} ~ {endDate}</dd>
                  <dt className="text-stone-500">장소</dt><dd>{venue}<br />{address}</dd>
                  {!usesSeatMap && <><dt className="text-stone-500">가격</dt><dd>{Number(price).toLocaleString('ko-KR')}원</dd></>}
                  <dt className="text-stone-500">접수 기간</dt><dd>{opensAt.replace('T', ' ')} ~ {closesAt.replace('T', ' ')}</dd>
                  <dt className="text-stone-500">예약 단위</dt><dd>{unit === 'seat' ? '좌석 지정' : '인원 예약'}</dd>
                  <dt className="text-stone-500">1인 한도</dt><dd>{maxPerMember}{unit === 'seat' ? '매' : '명'}</dd>
                  {usesSeatMap && layout && <><dt className="text-stone-500">좌석 배치</dt><dd>{layoutSummary(layout)}</dd></>}
                  {usesSeatMap && savedLayout && <><dt className="text-stone-500">좌석 배치</dt>
                    <dd>지금 좌석 {savedLayout.seatCount.toLocaleString('ko-KR')}석 그대로</dd></>}
                </dl>
                {usesSeatMap && <div className="overflow-x-auto">
                  <table className="w-full text-left text-sm">
                    <caption className="mb-3 text-left font-bold">공연 회차 {rounds.length}개</caption>
                    <thead className="border-b border-stone-200 text-stone-500"><tr><th className="py-2 font-medium">회차</th><th className="py-2 font-medium">날짜</th><th className="py-2 font-medium">시간</th><th className="py-2 font-medium">출연진</th></tr></thead>
                    <tbody>{rounds.map((round, index) => <tr key={round.id} className="border-b border-stone-100">
                      <td className="py-3">{index + 1}회차</td><td className="py-3">{round.date}</td><td className="py-3">{round.startsAt} ~ {round.endsAt}</td><td className="py-3 break-words">{round.cast?.trim() || '-'}</td>
                    </tr>)}</tbody>
                  </table>
                </div>}
                {unit === 'quantity' && <div className="overflow-x-auto">
                  <table className="w-full text-left text-sm">
                    <caption className="mb-3 text-left font-bold">방문 시간대</caption>
                    <thead className="border-b border-stone-200 text-stone-500"><tr><th className="py-2 font-medium">날짜</th><th className="py-2 font-medium">시간</th><th className="py-2 font-medium">정원</th><th className="py-2 font-medium">출연진</th></tr></thead>
                    <tbody>{slots.map(slot => <tr key={slot.id} className="border-b border-stone-100">
                      <td className="py-3">{slot.date}</td><td className="py-3">{slot.startsAt} ~ {slot.endsAt}</td><td className="py-3">{slot.capacity}명</td><td className="py-3 break-words">{slot.cast?.trim() || '-'}</td>
                    </tr>)}</tbody>
                  </table>
                </div>}
              </section>
            )}
            </fieldset>
            {message && <p role="status" className="rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-stone-700">{message}</p>}
            {registeredId !== undefined && !edit && (onOpenMyEvents || onRestart) && <div className="flex flex-wrap gap-2">
              {onOpenMyEvents && <button type="button" onClick={onOpenMyEvents}
                className="cursor-pointer rounded-xl bg-stone-900 px-4 py-2.5 text-sm font-bold text-white hover:bg-stone-700 focus-visible:outline-2 focus-visible:outline-amber-600">
                내 행사 보기
              </button>}
              {onRestart && <button type="button" onClick={onRestart}
                className="cursor-pointer rounded-xl border border-stone-300 bg-white px-4 py-2.5 text-sm font-bold focus-visible:outline-2 focus-visible:outline-amber-600">
                새 행사 등록
              </button>}
            </div>}
            {conflict && <div role="alert" className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-rose-300 bg-rose-50 px-4 py-3 text-sm text-rose-900">
              <span>다른 곳에서 먼저 수정했어요. 다시 불러와 주세요. 지금 화면에서 고친 내용은 사라져요.</span>
              <button type="button" onClick={() => { setEdit(null); setReloadKey(value => value + 1); }}
                className="flex cursor-pointer items-center gap-1.5 rounded-lg border-2 border-stone-900 bg-white px-3 py-1.5 text-xs font-black text-stone-900">
                <RefreshCw size={14} />다시 불러오기
              </button>
            </div>}
            <div className="flex flex-wrap items-center justify-between gap-3">
              <button type="button" onClick={() => { setStep(value => Math.max(0, value - 1)); setMessage(''); }}
                disabled={step === 0 || submitting || Boolean(registeredId)} className="flex cursor-pointer items-center gap-1.5 rounded-xl border border-stone-300 px-4 py-2.5 text-sm font-bold disabled:cursor-default disabled:opacity-40">
                <ArrowLeft size={16} />이전
              </button>
              <div className="flex flex-wrap items-center justify-end gap-2">
                {step === 2 && !registeredId && !edit && (
                  <button type="button" onClick={saveDraft} disabled={submitting}
                    className="cursor-pointer rounded-xl border border-stone-300 px-4 py-2.5 text-sm font-bold disabled:opacity-50">
                    이 브라우저에 임시저장
                  </button>
                )}
                <button type="submit" disabled={submitting || Boolean(registeredId) || (step === 2 && edit !== null && !edit.view.editable)}
                  className="flex cursor-pointer items-center gap-1.5 rounded-xl bg-stone-900 px-5 py-2.5 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:opacity-50">
                  {edit
                    ? (submitting ? '저장 중…' : registeredId ? '저장 완료' : step < 2 ? '다음' : '수정 저장 · 다시 심사')
                    : (submitting ? '등록 중…' : registeredId ? '등록 완료' : step < 2 ? '다음' : isTicketing ? '티켓팅 등록' : '일반예매 등록')}
                  <ArrowRight size={16} />
                </button>
              </div>
            </div>
          </form>
        </>
      )}
      {shortPeriodOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4" onClick={() => setShortPeriodOpen(false)}>
          <div role="alertdialog" aria-modal="true" aria-labelledby="short-period-text"
            className="w-full max-w-sm space-y-5 rounded-2xl bg-white p-5" onClick={e => e.stopPropagation()}>
            <p id="short-period-text" className="text-sm font-semibold leading-6 text-stone-900">{SHORT_PERIOD_MESSAGE}</p>
            <button type="button" autoFocus onClick={() => setShortPeriodOpen(false)}
              className="w-full cursor-pointer rounded-lg bg-stone-900 py-2.5 text-sm font-bold text-white hover:bg-stone-800">확인</button>
          </div>
        </div>
      )}
    </div>
  );
}

/** [P-03] 수정 화면 위 안내: 지금 상태, 저장하면 다시 심사받는다는 것, 막힌 이유 */
function EditNotice({ edit }: { edit: EditSession }) {
  const { view } = edit;
  return (
    <div className="space-y-2">
      <p role="note" className="rounded-xl border border-stone-200 bg-white px-4 py-3 text-sm leading-6 text-stone-700">
        <span className="mr-2 rounded-full border border-stone-300 bg-stone-100 px-2 py-0.5 text-xs font-black">
          {EDIT_STATUS[view.status] ?? view.status}
        </span>{' '}
        {view.editable
          ? '저장하면 다시 심사 대기가 돼요. 관리자가 승인할 때까지 예매 목록에 보이지 않아요.'
          : '등록한 내용을 읽기 전용으로 보여 드려요.'}
      </p>
      {view.status === 'REJECTED' && view.rejectReason && (
        <p className="break-words rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-900">반려 사유: {view.rejectReason}</p>
      )}
      {!view.editable && (
        <p role="alert" className="rounded-xl border border-rose-300 bg-rose-50 px-4 py-3 text-sm font-bold text-rose-900">
          {view.blockedReason ?? '이 티켓팅은 수정할 수 없어요.'} 내용은 볼 수 있지만 저장할 수 없어요.
        </p>
      )}
    </div>
  );
}
