import { useCallback, useEffect, useState } from 'react';
import { ArrowLeft, BedDouble, CalendarRange, ClipboardList, Pencil, Plus, Save, Send, Star } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  InventoryRow, Page, PartnerReservationRow, PartnerStayRow, RESERVATION_STATUS_LABEL, RegionOption, RoomTypeInput,
  RoomTypeView, STAY_STATUS_LABEL, STAY_TYPE_LABEL, StayDetail, StayInput, StayStatus, StayType, addDays,
  createRoomType, createStay, dateTime, errorText, fetchInventory, fetchMyStays, fetchPartnerStay,
  fetchStayRegions, fetchStayReservations, openInventory, seoulToday, shortDate, submitStay, updateRoomType,
  updateStay, won,
} from '../api/sellerStay';
import { formatPhone } from '../utils/phone';
import { Pagination } from './Pagination';
import { ImageListUploadField } from './upload/ImageListUploadField';

/**
 * [B-01] 숙소 등록(사진·객실 유형)·심사 요청, [B-02] 날짜별 객실 재고, 들어온 예약 보기 (관계자 유형 STAY).
 * 숙소는 관리자 승인 후 행사 상세 "근처 숙소"에 보인다. 수정은 version으로 동시 수정을 막는다 (409면 다시 불러오기).
 */

const input = 'w-full rounded-xl border-2 border-stone-300 focus:border-stone-900 outline-none px-3 py-2 text-sm bg-white';
const label = 'block text-xs font-bold text-stone-700 space-y-1';
const primary = 'flex items-center justify-center gap-1.5 px-4 py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-sm font-black cursor-pointer disabled:opacity-40 disabled:cursor-default';
const ghost = 'inline-flex items-center gap-1 rounded-lg border border-stone-300 px-3 py-1.5 text-xs font-bold hover:bg-stone-100 cursor-pointer disabled:opacity-40 disabled:cursor-default';
const card = 'bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5';
const INVENTORY_VIEW_DAYS = 31;
const STAY_IMAGE_MAX = 10; // 서버 Policy.STAY_IMAGE_MAX

const STATUS_TONE: Record<StayStatus, string> = {
  DRAFT: 'bg-stone-100 text-stone-700',
  PENDING: 'bg-sky-100 text-sky-900',
  APPROVED: 'bg-emerald-100 text-emerald-900',
  REJECTED: 'bg-rose-100 text-rose-900',
  HIDDEN: 'bg-stone-200 text-stone-700',
};

export function StayPartnerPanel({ onMessage }: { onMessage: (text: string) => void }) {
  const [stays, setStays] = useState<PartnerStayRow[] | null>(null);
  const [selected, setSelected] = useState<number | 'new' | null>(null);
  const [error, setError] = useState('');
  const load = useCallback(() => {
    fetchMyStays().then(list => { setStays(list); setError(''); }).catch(e => setError(errorText(e)));
  }, []);

  useEffect(() => { load(); }, [load]);

  if (selected === 'new') {
    return (
      <div className="space-y-3">
        <BackButton onClick={() => setSelected(null)} />
        <StayForm initial={null} onSaved={detail => { onMessage('숙소를 만들었어요. 객실 유형을 넣고 심사를 요청해 주세요.'); load(); setSelected(detail.stayId); }} />
      </div>
    );
  }
  if (typeof selected === 'number') {
    return <StayManager stayId={selected} onBack={() => { setSelected(null); load(); }} onMessage={onMessage} />;
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-3 bg-white border-2 border-stone-900 rounded-2xl p-4">
        <div className="min-w-0">
          <h2 className="text-sm font-black text-stone-900">숙소 등록</h2>
          <p className="text-xs text-stone-500">숙소·객실을 등록하고 심사를 받으면, 근처 행사 상세에 "근처 숙소"로 보여요.</p>
        </div>
        <button type="button" onClick={() => setSelected('new')} className={primary}><Plus className="w-4 h-4" />새 숙소 등록</button>
      </div>
      {error && <p role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">{error}</p>}
      {stays === null && !error && <p role="status" className="text-sm text-stone-400 py-3">불러오는 중…</p>}
      {stays?.length === 0 && (
        <p className="text-sm text-stone-500 bg-white border-2 border-dashed border-stone-300 rounded-2xl p-6 text-center">아직 등록한 숙소가 없어요.</p>
      )}
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        {stays?.map(stay => (
          <button key={stay.stayId} type="button" onClick={() => setSelected(stay.stayId)}
            className="text-left bg-white border-2 border-stone-900 rounded-2xl overflow-hidden cursor-pointer hover:-translate-y-0.5 transition-transform">
            {stay.imageUrl
              ? <img src={stay.imageUrl} alt="" referrerPolicy="no-referrer" className="w-full h-28 object-cover bg-stone-100" />
              : <div className="w-full h-28 bg-sky-50 flex items-center justify-center"><BedDouble className="w-8 h-8 text-sky-300" /></div>}
            <div className="p-3 space-y-1">
              <div className="flex items-center gap-1.5">
                <span className={`rounded-md px-2 py-0.5 text-[11px] font-bold ${STATUS_TONE[stay.status]}`}>{STAY_STATUS_LABEL[stay.status]}</span>
                <span className="text-[11px] text-stone-500">{STAY_TYPE_LABEL[stay.stayType]} · 객실 {stay.roomTypeCount}종</span>
              </div>
              <div className="text-sm font-black text-stone-900 truncate">{stay.name}</div>
              <div className="text-xs text-stone-500 truncate">{stay.address}</div>
              {stay.rejectReason && <div className="text-xs font-bold text-rose-700 break-words">사유: {stay.rejectReason}</div>}
            </div>
          </button>
        ))}
      </div>
    </div>
  );
}

function BackButton({ onClick }: { onClick: () => void }) {
  return (
    <button type="button" onClick={onClick} className={ghost}><ArrowLeft className="w-3.5 h-3.5" />숙소 목록</button>
  );
}

function StayManager({ stayId, onBack, onMessage }: { stayId: number; onBack: () => void; onMessage: (text: string) => void }) {
  const [detail, setDetail] = useState<StayDetail | null>(null);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState(false);
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    fetchPartnerStay(stayId).then(data => { setDetail(data); setError(''); }).catch(e => setError(errorText(e)));
  }, [stayId]);
  useEffect(() => { load(); }, [load]);

  async function submit() {
    if (busy) return;
    setBusy(true);
    try {
      setDetail(await submitStay(stayId));
      onMessage('심사를 요청했어요. 관리자가 승인하면 공개돼요.');
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-4">
      <BackButton onClick={onBack} />
      {error && <p role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">{error}</p>}
      {!detail ? <p role="status" className="text-sm text-stone-400">불러오는 중…</p> : (
        <>
          <section className={`${card} space-y-2`}>
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div className="min-w-0">
                <div className="flex items-center gap-1.5">
                  <span className={`rounded-md px-2 py-0.5 text-[11px] font-bold ${STATUS_TONE[detail.status]}`}>{STAY_STATUS_LABEL[detail.status]}</span>
                  <span className="text-[11px] text-stone-500 flex items-center gap-0.5">
                    <Star className="w-3 h-3 fill-amber-400 text-amber-400" />{detail.ratingAvg != null ? Number(detail.ratingAvg).toFixed(1) : '-'} ({detail.reviewCount})
                  </span>
                </div>
                <h2 className="text-lg font-black text-stone-900 break-words">{detail.name}</h2>
                <p className="text-xs text-stone-500 break-words">{detail.address}</p>
                {detail.rejectReason && <p className="text-xs font-bold text-rose-700 break-words">사유: {detail.rejectReason}</p>}
                {detail.status === 'PENDING' && (
                  <p role="status" className="text-xs font-bold text-sky-800 break-words">
                    관리자 심사 중이에요. 승인될 때까지 손님에게 보이지 않고 새 예약도 받지 않아요. 이미 받은 예약은 그대로예요.
                  </p>
                )}
              </div>
              <div className="flex flex-wrap gap-2">
                <button type="button" className={ghost} onClick={() => setEditing(!editing)} disabled={detail.status === 'HIDDEN'}>
                  <Pencil className="w-3.5 h-3.5" />{editing ? '고치기 닫기' : '숙소 정보 고치기'}
                </button>
                {(detail.status === 'DRAFT' || detail.status === 'REJECTED') && (
                  <button type="button" className={primary} onClick={() => void submit()} disabled={busy}>
                    <Send className="w-4 h-4" />심사 요청
                  </button>
                )}
              </div>
            </div>
          </section>

          {editing && (
            <StayForm initial={detail} onConflict={load} onSaved={saved => {
              const backToReview = detail.status === 'APPROVED' && saved.status === 'PENDING';
              setDetail(saved);
              setEditing(false);
              onMessage(backToReview
                ? '숙소 정보를 저장하고 다시 심사를 요청했어요. 관리자가 승인하면 다시 공개돼요.'
                : '숙소 정보를 저장했어요.');
            }} />
          )}

          <RoomsSection stayId={stayId} rooms={detail.rooms} onChanged={load} onMessage={onMessage} />
          {detail.rooms.length > 0 && <InventorySection stayId={stayId} rooms={detail.rooms} onMessage={onMessage} />}
          <ReservationsSection stayId={stayId} />
        </>
      )}
    </div>
  );
}

function toInput(detail: StayDetail | null): StayInput {
  return {
    name: detail?.name ?? '',
    stayType: detail?.stayType ?? 'HOTEL',
    description: detail?.description ?? '',
    address: detail?.address ?? '',
    sidoCode: detail?.sidoCode ?? null,
    sigunguCode: detail?.sigunguCode ?? null,
    lat: detail?.lat ?? null,
    lng: detail?.lng ?? null,
    phone: detail?.phone ? formatPhone(detail.phone) : '',
    checkInTime: detail?.checkInTime.slice(0, 5) ?? '15:00',
    checkOutTime: detail?.checkOutTime.slice(0, 5) ?? '11:00',
    imageUrls: detail?.imageUrls ?? [],
    version: detail?.version,
  };
}

/**
 * [B-01] 승인된 숙소에서 바뀌면 다시 심사받는 항목인지 (서버 StayPartnerService.ReviewedFields와 같은 목록).
 * 서버처럼 앞뒤 공백을 지우고 연락처는 숫자만 본다. 애매하면 바뀐 것으로 보고 먼저 묻는다
 */
function reviewedFieldsChanged(before: StayDetail, after: StayInput): boolean {
  const text = (value: string | null | undefined) => (value ?? '').trim();
  const digits = (value: string | null | undefined) => (value ?? '').replace(/[^0-9]/g, '');
  return text(before.name) !== text(after.name)
    || before.stayType !== after.stayType
    || text(before.description) !== text(after.description)
    || text(before.address) !== text(after.address)
    || (before.sidoCode ?? null) !== (after.sidoCode ?? null)
    || (before.sigunguCode ?? null) !== (after.sigunguCode ?? null)
    || (before.lat ?? null) !== (after.lat ?? null)
    || (before.lng ?? null) !== (after.lng ?? null)
    || digits(before.phone) !== digits(after.phone)
    || before.imageUrls.length !== after.imageUrls.length
    || before.imageUrls.some((url, index) => url !== after.imageUrls[index]);
}

function StayForm({ initial, onSaved, onConflict }: {
  initial: StayDetail | null;
  onSaved: (detail: StayDetail) => void;
  onConflict?: () => void;
}) {
  const [form, setForm] = useState<StayInput>(() => toInput(initial));
  const [images, setImages] = useState<string[]>(() => initial?.imageUrls ?? []);
  const [lat, setLat] = useState(initial?.lat != null ? String(initial.lat) : '');
  const [lng, setLng] = useState(initial?.lng != null ? String(initial.lng) : '');
  const [sidoList, setSidoList] = useState<RegionOption[]>([]);
  const [sigunguList, setSigunguList] = useState<RegionOption[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => { fetchStayRegions().then(setSidoList).catch(() => undefined); }, []);
  useEffect(() => {
    if (!form.sidoCode) { setSigunguList([]); return; }
    fetchStayRegions(form.sidoCode).then(setSigunguList).catch(() => undefined);
  }, [form.sidoCode]);

  const set = (patch: Partial<StayInput>) => setForm(value => ({ ...value, ...patch }));

  async function save() {
    if (busy) return;
    const toNumber = (text: string) => (text.trim() === '' ? null : Number(text));
    const body: StayInput = {
      ...form,
      lat: toNumber(lat),
      lng: toNumber(lng),
      imageUrls: images.map(url => url.trim()).filter(Boolean),
    };
    if ((body.lat != null && Number.isNaN(body.lat)) || (body.lng != null && Number.isNaN(body.lng))) {
      setError('위도·경도는 숫자로 입력해 주세요.');
      return;
    }
    if (initial?.status === 'APPROVED' && reviewedFieldsChanged(initial, body)
      && !window.confirm('공개 중인 숙소예요. 이름·유형·소개·주소·지역·위치·연락처·사진을 바꾸면 다시 심사를 받아야 해요.\n'
        + '승인될 때까지 숙소가 손님에게 보이지 않고 새 예약도 받지 않아요. 이미 받은 예약은 그대로예요.\n저장할까요?')) {
      return;
    }
    setBusy(true);
    setError('');
    try {
      onSaved(initial ? await updateStay(initial.stayId, body) : await createStay(body));
    } catch (e) {
      setError(errorText(e));
      if (e instanceof ApiError && e.status === 409) onConflict?.();
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className={`${card} space-y-3`} aria-label={initial ? '숙소 정보 고치기' : '새 숙소 등록'}>
      <h3 className="text-sm font-black text-stone-900 pb-2 border-b-2 border-stone-900">{initial ? '숙소 정보 고치기' : '새 숙소 등록'}</h3>
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <label className={label}><span>숙소 이름 *</span>
          <input className={input} value={form.name} maxLength={100} onChange={e => set({ name: e.target.value })} />
        </label>
        <label className={label}><span>숙소 유형 *</span>
          <select className={input} value={form.stayType} onChange={e => set({ stayType: e.target.value as StayType })}>
            {(Object.keys(STAY_TYPE_LABEL) as StayType[]).map(type => <option key={type} value={type}>{STAY_TYPE_LABEL[type]}</option>)}
          </select>
        </label>
        <label className={`${label} sm:col-span-2`}><span>주소 *</span>
          <input className={input} value={form.address} maxLength={200} onChange={e => set({ address: e.target.value })} />
        </label>
        <label className={label}><span>시·도</span>
          <select className={input} value={form.sidoCode ?? ''} onChange={e => set({ sidoCode: e.target.value || null, sigunguCode: null })}>
            <option value="">선택 안 함</option>
            {sidoList.map(r => <option key={r.regionCode} value={r.regionCode}>{r.name}</option>)}
          </select>
        </label>
        <label className={label}><span>시·군·구</span>
          <select className={input} value={form.sigunguCode ?? ''} disabled={!form.sidoCode} onChange={e => set({ sigunguCode: e.target.value || null })}>
            <option value="">선택 안 함</option>
            {sigunguList.map(r => <option key={r.regionCode} value={r.regionCode}>{r.name}</option>)}
          </select>
        </label>
        <label className={label}><span>위도 (행사장 거리 계산용)</span>
          <input className={input} value={lat} inputMode="decimal" placeholder="37.5153" onChange={e => setLat(e.target.value)} />
        </label>
        <label className={label}><span>경도</span>
          <input className={input} value={lng} inputMode="decimal" placeholder="127.1028" onChange={e => setLng(e.target.value)} />
        </label>
        <label className={label}><span>연락처</span>
          <input className={input} value={form.phone} maxLength={20} inputMode="tel" onChange={e => set({ phone: e.target.value })} />
        </label>
        <div className="grid grid-cols-2 gap-2">
          <label className={label}><span>체크인</span>
            <input type="time" className={input} value={form.checkInTime} onChange={e => set({ checkInTime: e.target.value })} />
          </label>
          <label className={label}><span>체크아웃</span>
            <input type="time" className={input} value={form.checkOutTime} onChange={e => set({ checkOutTime: e.target.value })} />
          </label>
        </div>
        <label className={`${label} sm:col-span-2`}><span>숙소 소개</span>
          <textarea className={input} rows={3} value={form.description} maxLength={5000} onChange={e => set({ description: e.target.value })} />
        </label>
        <div className="sm:col-span-2">
          <ImageListUploadField label="사진" values={images} onChange={setImages} max={STAY_IMAGE_MAX}
            hint="첫 번째 사진이 대표 사진이에요. 화살표 버튼으로 순서를 바꿀 수 있어요."
            labelClassName="block text-xs font-bold text-stone-700" inputClassName={input} />
        </div>
      </div>
      {initial?.status === 'APPROVED' && (
        <p className="text-xs text-stone-600">
          공개 중인 숙소예요. 이름·유형·소개·주소·지역·위치·연락처·사진을 바꿔 저장하면 다시 심사를 받아요. 체크인·체크아웃 시각만 바꾸면 바로 반영돼요.
        </p>
      )}
      {error && <p role="alert" className="text-sm font-bold text-rose-700">{error}</p>}
      <div className="flex justify-end">
        <button type="button" className={primary} onClick={() => void save()} disabled={busy || !form.name.trim() || !form.address.trim()}>
          <Save className="w-4 h-4" />{initial ? '저장' : '숙소 만들기'}
        </button>
      </div>
    </section>
  );
}

const emptyRoom: RoomTypeInput = { name: '', description: '', capacity: 2, basePrice: 80000, roomCount: 5, visible: true, sortOrder: 0 };

function RoomsSection({ stayId, rooms, onChanged, onMessage }: {
  stayId: number;
  rooms: RoomTypeView[];
  onChanged: () => void;
  onMessage: (text: string) => void;
}) {
  const [editing, setEditing] = useState<{ id: number | null; form: RoomTypeInput } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function save() {
    if (!editing || busy) return;
    setBusy(true);
    setError('');
    try {
      if (editing.id == null) await createRoomType(stayId, editing.form);
      else await updateRoomType(stayId, editing.id, editing.form);
      onMessage(editing.id == null ? '객실 유형을 추가했어요.' : '객실 유형을 고쳤어요.');
      setEditing(null);
      onChanged();
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  const set = (patch: Partial<RoomTypeInput>) => editing && setEditing({ ...editing, form: { ...editing.form, ...patch } });
  const num = (text: string) => (text === '' ? 0 : Math.max(0, Math.floor(Number(text))));

  return (
    <section className={`${card} space-y-3`} aria-labelledby="rooms-title">
      <div className="flex flex-wrap items-center justify-between gap-2 pb-2 border-b-2 border-stone-900">
        <h3 id="rooms-title" className="text-sm font-black text-stone-900 flex items-center gap-1.5"><BedDouble className="w-4 h-4" />객실 유형</h3>
        <button type="button" className={ghost} disabled={editing !== null} onClick={() => setEditing({ id: null, form: emptyRoom })}>
          <Plus className="w-3.5 h-3.5" />객실 유형 추가
        </button>
      </div>
      {rooms.length === 0 && !editing && <p className="text-sm text-stone-500">객실 유형을 하나 이상 넣어야 심사를 요청할 수 있어요.</p>}
      <ul className="divide-y divide-stone-200">
        {rooms.map(room => (
          <li key={room.roomTypeId} className="py-2 flex flex-wrap items-center justify-between gap-2">
            <div className="min-w-0">
              <div className="text-sm font-black text-stone-900">
                {room.name} {room.status === 'HIDDEN' && <span className="text-[11px] font-bold text-stone-500">(판매 중지)</span>}
              </div>
              <div className="text-xs text-stone-600">최대 {room.capacity}명 · 기본 {won(room.basePrice)} · 객실 {room.roomCount}개</div>
            </div>
            <button type="button" className={ghost} disabled={editing !== null} onClick={() => setEditing({
              id: room.roomTypeId,
              form: { name: room.name, description: room.description ?? '', capacity: room.capacity, basePrice: room.basePrice,
                roomCount: room.roomCount, visible: room.status === 'ACTIVE', sortOrder: room.sortOrder },
            })}><Pencil className="w-3.5 h-3.5" />고치기</button>
          </li>
        ))}
      </ul>
      {editing && (
        <div className="rounded-2xl border-2 border-stone-300 p-3 space-y-3">
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
            <label className={`${label} col-span-2`}><span>객실 이름 *</span>
              <input className={input} value={editing.form.name} maxLength={100} onChange={e => set({ name: e.target.value })} />
            </label>
            <label className={label}><span>최대 인원</span>
              <input className={input} type="number" min={1} max={20} value={editing.form.capacity} onChange={e => set({ capacity: num(e.target.value) })} />
            </label>
            <label className={label}><span>객실 수</span>
              <input className={input} type="number" min={0} value={editing.form.roomCount} onChange={e => set({ roomCount: num(e.target.value) })} />
            </label>
            <label className={`${label} col-span-2`}><span>1박 기본 가격 (원)</span>
              <input className={input} type="number" min={0} step={1000} value={editing.form.basePrice} onChange={e => set({ basePrice: num(e.target.value) })} />
            </label>
            <label className={label}><span>표시 순서</span>
              <input className={input} type="number" min={0} value={editing.form.sortOrder} onChange={e => set({ sortOrder: num(e.target.value) })} />
            </label>
            <label className="flex items-end gap-2 text-sm font-bold text-stone-800 pb-2 cursor-pointer">
              <input type="checkbox" checked={editing.form.visible} onChange={e => set({ visible: e.target.checked })} />판매 중
            </label>
            <label className={`${label} col-span-2 sm:col-span-4`}><span>객실 설명</span>
              <input className={input} value={editing.form.description} maxLength={1000} onChange={e => set({ description: e.target.value })} />
            </label>
          </div>
          {error && <p role="alert" className="text-sm font-bold text-rose-700">{error}</p>}
          <div className="flex justify-end gap-2">
            <button type="button" className={ghost} onClick={() => setEditing(null)}>닫기</button>
            <button type="button" className={primary} disabled={busy || !editing.form.name.trim()} onClick={() => void save()}><Save className="w-4 h-4" />저장</button>
          </div>
        </div>
      )}
    </section>
  );
}

function InventorySection({ stayId, rooms, onMessage }: { stayId: number; rooms: RoomTypeView[]; onMessage: (text: string) => void }) {
  const [roomTypeId, setRoomTypeId] = useState(rooms[0].roomTypeId);
  const [from, setFrom] = useState(() => seoulToday());
  const [to, setTo] = useState(() => addDays(seoulToday(), 29));
  const [qty, setQty] = useState('');
  const [price, setPrice] = useState('');
  const [rows, setRows] = useState<InventoryRow[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const room = rooms.find(r => r.roomTypeId === roomTypeId) ?? rooms[0];

  const loadRows = useCallback(() => {
    const start = seoulToday();
    fetchInventory(stayId, room.roomTypeId, start, addDays(start, INVENTORY_VIEW_DAYS - 1))
      .then(setRows).catch(e => setError(errorText(e)));
  }, [stayId, room.roomTypeId]);
  useEffect(() => { setRows(null); loadRows(); }, [loadRows]);

  async function open() {
    if (busy) return;
    setBusy(true);
    setError('');
    try {
      const result = await openInventory(stayId, room.roomTypeId, {
        from, to, totalQty: qty === '' ? null : Number(qty), price: price === '' ? null : Number(price),
      });
      onMessage(result.skipped > 0
        ? `${result.applied}일 반영했어요. ${result.skipped}일은 이미 예약된 객실이 더 많아 그대로 뒀어요.`
        : `${result.applied}일 재고를 열었어요.`);
      loadRows();
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className={`${card} space-y-3`} aria-labelledby="inventory-title">
      <h3 id="inventory-title" className="text-sm font-black text-stone-900 flex items-center gap-1.5 pb-2 border-b-2 border-stone-900">
        <CalendarRange className="w-4 h-4" />날짜별 재고
        <span className="font-normal text-stone-500 text-xs">· 재고를 연 날짜만 예약을 받아요</span>
      </h3>
      <div className="grid grid-cols-2 sm:grid-cols-5 gap-2 items-end">
        <label className={`${label} col-span-2 sm:col-span-1`}><span>객실</span>
          <select className={input} value={room.roomTypeId} onChange={e => setRoomTypeId(Number(e.target.value))}>
            {rooms.map(r => <option key={r.roomTypeId} value={r.roomTypeId}>{r.name}</option>)}
          </select>
        </label>
        <label className={label}><span>시작</span>
          <input type="date" className={input} value={from} min={seoulToday()} onChange={e => { setFrom(e.target.value); if (to < e.target.value) setTo(e.target.value); }} />
        </label>
        <label className={label}><span>끝 (포함)</span>
          <input type="date" className={input} value={to} min={from} onChange={e => setTo(e.target.value)} />
        </label>
        <label className={label}><span>판매 객실 수</span>
          <input className={input} type="number" min={0} max={room.roomCount} value={qty} placeholder={String(room.roomCount)} onChange={e => setQty(e.target.value)} />
        </label>
        <label className={label}><span>1박 가격</span>
          <input className={input} type="number" min={0} step={1000} value={price} placeholder={String(room.basePrice)} onChange={e => setPrice(e.target.value)} />
        </label>
      </div>
      <div className="flex justify-end">
        <button type="button" className={primary} disabled={busy || !from || !to} onClick={() => void open()}>
          <CalendarRange className="w-4 h-4" />재고 열기·고치기
        </button>
      </div>
      {error && <p role="alert" className="text-sm font-bold text-rose-700">{error}</p>}
      {rows && (rows.length === 0
        ? <p className="text-sm text-stone-500">앞으로 {INVENTORY_VIEW_DAYS}일 동안 연 재고가 없어요.</p>
        : (
          <div className="grid grid-cols-3 sm:grid-cols-6 gap-1.5" aria-label={`앞으로 ${INVENTORY_VIEW_DAYS}일 재고`}>
            {rows.map(row => (
              <div key={row.stayDate} className={`rounded-lg border p-1.5 text-[11px] ${row.soldQty >= row.totalQty ? 'border-rose-300 bg-rose-50' : 'border-stone-200 bg-stone-50'}`}>
                <div className="font-black text-stone-900">{shortDate(row.stayDate)}</div>
                <div className="text-stone-600">{row.soldQty}/{row.totalQty}실</div>
                <div className="text-stone-500">{won(row.price)}</div>
              </div>
            ))}
          </div>
        ))}
    </section>
  );
}

function ReservationsSection({ stayId }: { stayId: number }) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<PartnerReservationRow> | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    fetchStayReservations(stayId, page).then(setData).catch(e => setError(errorText(e)));
  }, [stayId, page]);

  return (
    <section className={`${card} space-y-3`} aria-labelledby="stay-reservations-title">
      <h3 id="stay-reservations-title" className="text-sm font-black text-stone-900 flex items-center gap-1.5 pb-2 border-b-2 border-stone-900">
        <ClipboardList className="w-4 h-4" />들어온 예약
      </h3>
      {error && <p role="alert" className="text-sm font-bold text-rose-700">{error}</p>}
      {data && data.content.length === 0 && <p className="text-sm text-stone-500">아직 예약이 없어요.</p>}
      <ul className="divide-y divide-stone-200">
        {data?.content.map(row => (
          <li key={row.stayReservationId} className="py-2 text-xs space-y-0.5">
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="font-black text-stone-900">{shortDate(row.checkInDate)} ~ {shortDate(row.checkOutDate)}</span>
              <span className="rounded-md bg-stone-100 px-1.5 py-0.5 font-bold">{RESERVATION_STATUS_LABEL[row.status]}</span>
              <span className="text-stone-500">{row.roomTypeName ?? '-'} {row.qty ?? '-'}실 · {row.guestCount}명</span>
            </div>
            <div className="text-stone-700">{row.guestName} · {formatPhone(row.guestPhone)} · {won(row.totalAmount)}</div>
            <div className="text-stone-400">예약 {dateTime(row.createdAt)}</div>
          </li>
        ))}
      </ul>
      {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
    </section>
  );
}
