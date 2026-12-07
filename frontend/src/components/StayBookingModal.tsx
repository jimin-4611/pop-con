import { useEffect, useMemo, useState } from 'react';
import { BedDouble, CheckCircle2, Clock, Loader2, MapPin, Phone, Star, Users, X } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  AvailabilityResponse, Page, ReservationResult, STAY_TYPE_LABEL, StayDetail, StayReview, addDays,
  cancelStayReservation, dateTime, errorText, fetchAvailability, fetchStay, fetchStayReviews,
  reserveStay, secondsLeft, seoulToday, won,
} from '../api/sellerStay';
import type { OrderPaymentStatus } from '../api/orderPayment';
import { OrderPaymentPanel } from './OrderPaymentPanel';
import { formatPhone } from '../utils/phone';

/**
 * [B-03] 숙소 상세·빈방, [B-04] 예약 → 결제(결제 서버, 토스 테스트 모드 또는 모의 PG).
 * 금액·빈방·결제 시간은 모두 서버 값이다. 화면은 고른 값만 보내고, 남은 시간은 서버가 준 만료 시각으로 센다.
 */

/** 결제 결과(OrderPaymentStatus.displayStatus)별 안내. 확정은 완료 화면으로 바뀐다 */
const STAY_RESULT_TEXT: Record<string, string> = {
  FAILED: '결제가 승인되지 않아 예약이 취소됐어요. 객실은 반환됐어요.',
  EXPIRED: '결제 시간이 지나 예약이 취소됐어요. 다시 예약해 주세요.',
  CANCELLED: '예약이 취소됐어요. 결제한 금액은 자동으로 환불돼요.',
};

const MAX_ROOMS = 4; // 서버 Policy.STAY_MAX_ROOMS와 같은 값 (판정은 서버)
const input = 'w-full rounded-xl border-2 border-stone-300 focus:border-stone-900 outline-none px-3 py-2 text-sm bg-white';

type Step = 'select' | 'pay' | 'done';

export function StayBookingModal({ stayId, eventId, onClose }: { stayId: number; eventId: number | null; onClose: () => void }) {
  const [stay, setStay] = useState<StayDetail | null>(null);
  const [reviews, setReviews] = useState<Page<StayReview> | null>(null);
  const [loadError, setLoadError] = useState('');
  const [checkIn, setCheckIn] = useState(() => seoulToday(1));
  const [checkOut, setCheckOut] = useState(() => addDays(seoulToday(1), 1));
  const [availability, setAvailability] = useState<AvailabilityResponse | null>(null);
  const [availabilityError, setAvailabilityError] = useState('');
  const [roomTypeId, setRoomTypeId] = useState<number | null>(null);
  const [qty, setQty] = useState(1);
  const [guestCount, setGuestCount] = useState(2);
  const [guestName, setGuestName] = useState('');
  const [guestPhone, setGuestPhone] = useState('');
  const [step, setStep] = useState<Step>('select');
  const [result, setResult] = useState<ReservationResult | null>(null);
  const [receivedAt, setReceivedAt] = useState(0);
  const [left, setLeft] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    fetchStay(stayId, controller.signal).then(setStay).catch(e => { if (!controller.signal.aborted) setLoadError(errorText(e)); });
    fetchStayReviews(stayId, 1, controller.signal).then(setReviews).catch(() => undefined);
    return () => controller.abort();
  }, [stayId]);

  useEffect(() => {
    if (step !== 'select' || !checkIn || !checkOut || checkOut <= checkIn) return;
    const controller = new AbortController();
    setAvailabilityError('');
    fetchAvailability(stayId, checkIn, checkOut, controller.signal)
      .then(data => { setAvailability(data); setRoomTypeId(id => (data.rooms.some(r => r.roomTypeId === id && r.bookable) ? id : null)); })
      .catch(e => { if (!controller.signal.aborted) { setAvailability(null); setAvailabilityError(errorText(e)); } });
    return () => controller.abort();
  }, [stayId, checkIn, checkOut, step]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose(); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  // 결제 남은 시간 (서버 시각 기준)
  useEffect(() => {
    if (step !== 'pay' || !result?.expiresAt) return;
    const tick = () => setLeft(secondsLeft(result.expiresAt!, result.serverNow, receivedAt));
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [step, result, receivedAt]);

  // 서버(StayRules.nights)와 같은 규칙을 검색 전에 알려 준다. 틀린 날짜로는 빈방을 찾지 않는다
  const dateError = !checkIn || !checkOut ? '체크인·체크아웃 날짜를 골라 주세요.'
    : checkOut <= checkIn ? '체크아웃은 체크인 다음 날 이후로 골라 주세요.'
    : '';
  const shownAvailability = dateError ? null : availability;
  const room = shownAvailability?.rooms.find(r => r.roomTypeId === roomTypeId) ?? null;
  const maxQty = room ? Math.min(room.available, MAX_ROOMS) : 1;
  const maxGuests = room ? room.capacity * qty : 1;
  const estimate = room ? room.totalPrice * qty : 0;
  const photos = useMemo(() => stay?.imageUrls ?? [], [stay]);

  function changeCheckIn(value: string) {
    setCheckIn(value);
    if (!checkOut || checkOut <= value) setCheckOut(addDays(value, 1));
  }

  async function reserve() {
    if (!room || busy) return;
    setBusy(true);
    setMessage('');
    try {
      const created = await reserveStay({
        stayId, roomTypeId: room.roomTypeId, qty, checkIn, checkOut,
        guestCount: Math.min(guestCount, maxGuests), guestName, guestPhone, eventId,
      });
      setResult(created);
      setReceivedAt(Date.now());
      setStep('pay');
    } catch (e) {
      setMessage(e instanceof ApiError && e.status === 401 ? '로그인하면 숙소를 예약할 수 있어요.' : errorText(e));
    } finally {
      setBusy(false);
    }
  }

  function settled(status: OrderPaymentStatus) {
    if (status.displayStatus === 'CONFIRMED') {
      setStep('done');
      return;
    }
    setResult(null);
    setStep('select');
    setMessage(STAY_RESULT_TEXT[status.displayStatus] ?? '');
  }

  async function cancelPending() {
    if (!result || busy) return;
    setBusy(true);
    try {
      await cancelStayReservation(result.stayReservationId);
      setResult(null);
      setStep('select');
      setMessage('예약을 취소했어요. 객실은 다른 분이 예약할 수 있게 돌아갔어요.');
    } catch (e) {
      setMessage(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  const minutes = Math.floor(left / 60);
  const seconds = String(left % 60).padStart(2, '0');

  return (
    <div className="fixed inset-0 z-[80] bg-stone-950/60 flex items-end sm:items-center justify-center" role="dialog" aria-modal="true"
      aria-labelledby="stay-modal-title" onClick={onClose}>
      <div className="bg-[#fdfbf7] w-full sm:max-w-lg max-h-[92vh] overflow-y-auto rounded-t-3xl sm:rounded-3xl border-2 border-stone-900"
        onClick={e => e.stopPropagation()}>
        <div className="sticky top-0 z-10 flex items-center justify-between gap-2 px-4 py-3 bg-[#fdfbf7] border-b-2 border-stone-900">
          <h2 id="stay-modal-title" className="text-base font-black text-stone-900 truncate flex items-center gap-1.5">
            <BedDouble className="w-4 h-4 flex-shrink-0" />{stay?.name ?? '숙소'}
          </h2>
          <button type="button" onClick={onClose} aria-label="닫기" className="w-8 h-8 rounded-full hover:bg-stone-200 flex items-center justify-center cursor-pointer">
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-4 space-y-4">
          {loadError && <p role="alert" className="text-sm font-bold text-rose-700">{loadError}</p>}
          {!stay && !loadError && <p role="status" className="text-sm text-stone-500 flex items-center gap-1.5"><Loader2 className="w-4 h-4 animate-spin" />불러오는 중…</p>}

          {stay && (
            <>
              {photos.length > 0 && (
                <div className="flex gap-2 overflow-x-auto snap-x -mx-1 px-1">
                  {photos.map(url => (
                    <img key={url} src={url} alt="" referrerPolicy="no-referrer" className="snap-start h-40 w-64 flex-shrink-0 object-cover rounded-2xl border border-stone-300 bg-stone-100" />
                  ))}
                </div>
              )}
              <div className="space-y-1 text-xs text-stone-600">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="px-2 py-0.5 rounded-md bg-stone-900 text-white font-bold">{STAY_TYPE_LABEL[stay.stayType]}</span>
                  <span className="flex items-center gap-0.5 font-bold"><Star className="w-3.5 h-3.5 fill-amber-400 text-amber-400" />
                    {stay.ratingAvg != null ? Number(stay.ratingAvg).toFixed(1) : '-'} ({stay.reviewCount})</span>
                  <span>체크인 {stay.checkInTime.slice(0, 5)} · 체크아웃 {stay.checkOutTime.slice(0, 5)}</span>
                </div>
                <p className="flex items-start gap-1"><MapPin className="w-3.5 h-3.5 mt-0.5 flex-shrink-0" /><span className="break-words">{stay.address}</span></p>
                {stay.phone && <p className="flex items-center gap-1"><Phone className="w-3.5 h-3.5" />{formatPhone(stay.phone)}</p>}
                {stay.description && <p className="whitespace-pre-wrap break-words text-stone-700 pt-1">{stay.description}</p>}
              </div>
            </>
          )}

          {stay && step === 'select' && (
            <section aria-label="날짜와 객실 고르기" className="space-y-3">
              <div className="grid grid-cols-2 gap-2">
                <label className="text-xs font-bold text-stone-700 space-y-1">
                  <span>체크인</span>
                  <input type="date" className={input} value={checkIn} min={seoulToday()} onChange={e => changeCheckIn(e.target.value)} />
                </label>
                <label className="text-xs font-bold text-stone-700 space-y-1">
                  <span>체크아웃</span>
                  <input type="date" className={input} value={checkOut} min={addDays(checkIn, 1)} onChange={e => setCheckOut(e.target.value)} />
                </label>
              </div>
              {dateError && <p role="alert" className="text-xs font-bold text-rose-700">{dateError}</p>}
              {!dateError && availabilityError && <p role="alert" className="text-xs font-bold text-rose-700">{availabilityError}</p>}
              {shownAvailability && (
                <div className="space-y-2" role="radiogroup" aria-label="객실">
                  <div className="text-xs font-bold text-stone-500">{shownAvailability.nights}박 기준 · 객실 1개 가격</div>
                  {shownAvailability.rooms.length === 0 && <p className="text-sm text-stone-500">판매 중인 객실이 없어요.</p>}
                  {shownAvailability.rooms.length > 0 && shownAvailability.rooms.every(r => !r.bookable) && (
                    <p role="status" className="text-xs font-bold text-stone-600">이 날짜에는 남은 객실이 없어요. 다른 날짜를 골라 보세요.</p>
                  )}
                  {shownAvailability.rooms.map(r => (
                    <button key={r.roomTypeId} type="button" role="radio" aria-checked={roomTypeId === r.roomTypeId} disabled={!r.bookable}
                      onClick={() => { setRoomTypeId(r.roomTypeId); setQty(1); setGuestCount(Math.min(2, r.capacity)); }}
                      className={`w-full text-left rounded-2xl border-2 p-3 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 ${
                        roomTypeId === r.roomTypeId ? 'border-stone-900 bg-amber-50' : 'border-stone-300 bg-white'}`}>
                      <div className="flex items-start justify-between gap-2">
                        <div className="min-w-0">
                          <div className="text-sm font-black text-stone-900">{r.name}</div>
                          <div className="text-[11px] text-stone-500 flex items-center gap-1"><Users className="w-3 h-3" />최대 {r.capacity}명</div>
                          {r.description && <div className="text-[11px] text-stone-600 mt-0.5 break-words">{r.description}</div>}
                        </div>
                        <div className="text-right flex-shrink-0">
                          <div className="text-sm font-black">{r.bookable ? won(r.totalPrice) : '-'}</div>
                          <div className={`text-[11px] font-bold ${r.bookable ? 'text-emerald-700' : 'text-rose-600'}`}>
                            {r.bookable ? `${r.available}실 남음` : '예약 마감'}
                          </div>
                        </div>
                      </div>
                    </button>
                  ))}
                </div>
              )}

              {room && (
                <div className="space-y-2 rounded-2xl border-2 border-stone-900 bg-white p-3">
                  <div className="grid grid-cols-2 gap-2">
                    <label className="text-xs font-bold text-stone-700 space-y-1">
                      <span>객실 수</span>
                      <select className={input} value={qty} onChange={e => setQty(Number(e.target.value))}>
                        {Array.from({ length: maxQty }, (_, i) => i + 1).map(n => <option key={n} value={n}>{n}실</option>)}
                      </select>
                    </label>
                    <label className="text-xs font-bold text-stone-700 space-y-1">
                      <span>투숙 인원</span>
                      <select className={input} value={Math.min(guestCount, maxGuests)} onChange={e => setGuestCount(Number(e.target.value))}>
                        {Array.from({ length: maxGuests }, (_, i) => i + 1).map(n => <option key={n} value={n}>{n}명</option>)}
                      </select>
                    </label>
                  </div>
                  <label className="block text-xs font-bold text-stone-700 space-y-1">
                    <span>투숙자 이름</span>
                    <input className={input} value={guestName} maxLength={50} autoComplete="name" onChange={e => setGuestName(e.target.value)} />
                  </label>
                  <label className="block text-xs font-bold text-stone-700 space-y-1">
                    <span>투숙자 연락처</span>
                    <input className={input} value={guestPhone} maxLength={20} inputMode="tel" autoComplete="tel" placeholder="010-0000-0000"
                      onChange={e => setGuestPhone(e.target.value)} />
                  </label>
                  <div className="flex items-center justify-between pt-1">
                    <span className="text-xs font-bold text-stone-500">예상 금액 (결제 때 서버가 다시 계산해요)</span>
                    <span className="text-base font-black">{won(estimate)}</span>
                  </div>
                  <button type="button" onClick={() => void reserve()} disabled={busy || !guestName.trim() || !guestPhone.trim()}
                    className="w-full py-3 rounded-xl bg-stone-900 text-white text-sm font-black cursor-pointer disabled:opacity-40 disabled:cursor-default">
                    {busy ? '객실을 잡는 중…' : '이 객실 예약하기'}
                  </button>
                </div>
              )}
            </section>
          )}

          {step === 'pay' && result && (
            <section aria-label="결제" className="space-y-3 rounded-2xl border-2 border-stone-900 bg-white p-4">
              <div className="flex items-center gap-2 text-sm font-black text-stone-900">
                <Clock className="w-4 h-4 text-amber-600" />
                객실을 잡아 두었어요. {left > 0 ? `${minutes}:${seconds} 안에 결제해 주세요.` : '결제 시간이 지났어요.'}
              </div>
              <div className="flex justify-between text-sm"><span className="text-stone-500">결제 금액</span><span className="font-black">{won(result.totalAmount)}</span></div>
              <OrderPaymentPanel kind="stay" orderId={result.stayReservationId} amount={result.totalAmount}
                expired={left <= 0} onSettled={settled} />
              <button type="button" onClick={() => void cancelPending()} disabled={busy}
                className="w-full py-2 rounded-xl border-2 border-stone-300 text-sm font-bold cursor-pointer disabled:opacity-40">예약 취소</button>
            </section>
          )}

          {step === 'done' && result && (
            <section aria-label="예약 완료" className="space-y-2 rounded-2xl border-2 border-emerald-700 bg-emerald-50 p-4 text-center">
              <CheckCircle2 className="w-8 h-8 text-emerald-700 mx-auto" />
              <p className="text-sm font-black text-emerald-900">숙소 예약이 확정됐어요</p>
              <p className="text-xs text-emerald-800">내 숙소 예약에서 확인하고 취소할 수 있어요.</p>
            </section>
          )}

          {message && <p role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-bold text-rose-800">{message}</p>}

          {reviews && reviews.content.length > 0 && (
            <section aria-label="숙소 리뷰" className="space-y-2">
              <h3 className="text-sm font-black text-stone-900">리뷰 {reviews.totalCount}개</h3>
              {reviews.content.map(review => (
                <div key={review.stayReviewId} className="rounded-xl border border-stone-200 bg-white p-3 text-xs space-y-1">
                  <div className="flex items-center justify-between">
                    <span className="font-bold text-stone-800">{review.nickname}</span>
                    <span className="flex items-center gap-0.5 text-amber-500" aria-label={`별점 ${review.rating}점`}>
                      {Array.from({ length: review.rating }, (_, i) => <Star key={i} className="w-3 h-3 fill-amber-400" />)}
                    </span>
                  </div>
                  <p className="text-stone-700 whitespace-pre-wrap break-words">{review.content}</p>
                  <p className="text-[10.5px] text-stone-400">{dateTime(review.createdAt)}</p>
                </div>
              ))}
            </section>
          )}
        </div>
      </div>
    </div>
  );
}
