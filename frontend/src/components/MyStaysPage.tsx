import { useCallback, useEffect, useState } from 'react';
import { BedDouble, ExternalLink, Heart, ShoppingBag, Star } from 'lucide-react';
import {
  MyStayReservation, Page, PublicProduct, RESERVATION_STATUS_LABEL, cancelStayReservation, dateTime, errorText,
  fetchMyStayReservations, fetchProductWishes, productGoUrl, reviewStayReservation, shortDate,
  unwishProduct, won,
} from '../api/sellerStay';
import type { OrderPaymentStatus } from '../api/orderPayment';
import { OrderPaymentPanel } from './OrderPaymentPanel';
import { Pagination } from './Pagination';

/** [B-04][B-05][B-06] 내 숙소 예약(결제·취소·리뷰), [E-04] 찜한 상품 */

const STATUS_TONE: Record<MyStayReservation['status'], string> = {
  PENDING: 'bg-amber-100 text-amber-900',
  CONFIRMED: 'bg-emerald-100 text-emerald-900',
  CANCELLED: 'bg-stone-100 text-stone-600',
  EXPIRED: 'bg-stone-100 text-stone-600',
};

export function MyStaysPage() {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<MyStayReservation> | null>(null);
  const [wishPage, setWishPage] = useState(1);
  const [wishes, setWishes] = useState<Page<PublicProduct> | null>(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [reload, setReload] = useState(0);
  const refresh = useCallback(() => setReload(value => value + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    fetchMyStayReservations(page, controller.signal)
      .then(result => { setData(result); setError(''); })
      .catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [page, reload]);

  useEffect(() => {
    const controller = new AbortController();
    fetchProductWishes(wishPage, controller.signal).then(setWishes).catch(() => undefined);
    return () => controller.abort();
  }, [wishPage, reload]);

  async function run(action: () => Promise<unknown>, done: string): Promise<boolean> {
    setError('');
    setNotice('');
    try {
      await action();
      setNotice(done);
      return true;
    } catch (e) {
      setError(errorText(e));
      return false;
    } finally {
      refresh();
    }
  }

  return (
    <article className="space-y-6 pb-10">
      <div>
        <h1 className="text-2xl font-black">내 숙소 예약 · 찜한 상품</h1>
        <p className="mt-1 text-sm text-stone-600">행사 상세의 "근처 숙소"에서 예약한 숙소와 찜한 굿즈를 모아 봐요.</p>
      </div>
      {error && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{error}</p>}
      {notice && <p role="status" className="rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-800">{notice}</p>}

      <section aria-labelledby="my-stays-title" className="space-y-3">
        <h2 id="my-stays-title" className="flex items-center gap-2 text-base font-bold"><BedDouble size={18} /> 숙소 예약</h2>
        {!data ? <p role="status" className="text-sm text-stone-600">불러오는 중…</p>
          : data.content.length === 0 ? <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">예약한 숙소가 없어요.</p>
          : data.content.map(reservation => (
            <StayReservationCard key={reservation.stayReservationId} reservation={reservation}
              onPaid={status => {
                setError('');
                setNotice(PAYMENT_RESULT_TEXT[status.displayStatus] ?? '');
                refresh();
              }}
              onCancel={() => {
                if (window.confirm('이 숙소 예약을 취소할까요?')) {
                  void run(() => cancelStayReservation(reservation.stayReservationId), '숙소 예약을 취소했어요.');
                }
              }}
              onReview={(rating, content) => run(() => reviewStayReservation(reservation.stayReservationId, rating, content), '리뷰를 남겼어요. 고마워요!')} />
          ))}
        {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
      </section>

      <section aria-labelledby="my-products-title" className="space-y-3">
        <h2 id="my-products-title" className="flex items-center gap-2 text-base font-bold"><Heart size={18} /> 찜한 상품</h2>
        {!wishes ? <p role="status" className="text-sm text-stone-600">불러오는 중…</p>
          : wishes.content.length === 0 ? <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">찜한 상품이 없어요.</p>
          : (
            <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
              {wishes.content.map(product => (
                <div key={product.linkId} className="bg-white border border-stone-300 rounded-2xl overflow-hidden">
                  <a href={productGoUrl(product.linkId)} target="_blank" rel="noopener noreferrer nofollow" className="block">
                    {product.imageUrl
                      ? <img src={product.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" className="w-full aspect-square object-cover bg-stone-100" />
                      : <div className="w-full aspect-square bg-amber-50 flex items-center justify-center"><ShoppingBag className="w-8 h-8 text-amber-400" /></div>}
                    <div className="p-2.5 space-y-0.5">
                      <div className="text-[10.5px] font-bold text-stone-500 truncate">{product.sellerName}</div>
                      <div className="text-xs font-black text-stone-900 line-clamp-2 break-words">{product.title}</div>
                      <div className="flex items-center justify-between text-xs font-black">
                        {product.price != null ? won(product.price) : '가격은 판매처에서'}
                        <ExternalLink className="w-3 h-3 text-stone-400" />
                      </div>
                    </div>
                  </a>
                  <button type="button" onClick={() => void run(() => unwishProduct(product.linkId), '찜을 풀었어요.')}
                    className="w-full border-t border-stone-200 py-2 text-[11px] font-bold text-stone-600 hover:bg-stone-50 cursor-pointer">
                    찜 풀기
                  </button>
                </div>
              ))}
            </div>
          )}
        {wishes && <Pagination page={wishes.page} totalPages={wishes.totalPages} onChange={setWishPage} />}
      </section>
    </article>
  );
}

/** 결제 결과(OrderPaymentStatus.displayStatus)별 안내 */
const PAYMENT_RESULT_TEXT: Record<string, string> = {
  CONFIRMED: '숙소 예약이 확정됐어요.',
  FAILED: '결제가 승인되지 않아 예약이 취소됐어요.',
  EXPIRED: '결제 시간이 지나 예약이 취소됐어요.',
  CANCELLED: '예약이 취소됐어요. 결제한 금액은 자동으로 환불돼요.',
};

function StayReservationCard({ reservation, onPaid, onCancel, onReview }: {
  reservation: MyStayReservation;
  onPaid: (status: OrderPaymentStatus) => void;
  onCancel: () => void;
  onReview: (rating: number, content: string) => Promise<boolean>;
}) {
  const [writing, setWriting] = useState(false);
  const [rating, setRating] = useState(5);
  const [content, setContent] = useState('');

  return (
    <div className="rounded-2xl border border-stone-300 bg-white p-4 space-y-3">
      <div className="flex gap-3">
        {reservation.imageUrl
          ? <img src={reservation.imageUrl} alt="" referrerPolicy="no-referrer" className="w-20 h-20 rounded-xl object-cover bg-stone-100 flex-shrink-0" />
          : <div className="w-20 h-20 rounded-xl bg-sky-50 flex items-center justify-center flex-shrink-0"><BedDouble className="w-7 h-7 text-sky-300" /></div>}
        <div className="min-w-0 flex-1 space-y-1">
          <div className="flex flex-wrap items-center gap-1.5">
            <span className={`rounded-md px-2 py-0.5 text-[11px] font-bold ${STATUS_TONE[reservation.status]}`}>
              {RESERVATION_STATUS_LABEL[reservation.status]}
            </span>
            <span className="text-[11px] text-stone-400">예약 {dateTime(reservation.createdAt)}</span>
          </div>
          <div className="text-sm font-black text-stone-900 truncate">{reservation.stayName}</div>
          <div className="text-xs text-stone-600">
            {shortDate(reservation.checkInDate)} ~ {shortDate(reservation.checkOutDate)} · {reservation.nights}박
            {' · '}{reservation.roomTypeName ?? '객실'} {reservation.qty}실 · {reservation.guestCount}명
          </div>
          <div className="text-sm font-black">{won(reservation.totalAmount)}</div>
          {reservation.status === 'PENDING' && reservation.expiresAt && (
            <div className="text-[11px] font-bold text-amber-800">{dateTime(reservation.expiresAt)}까지 결제하지 않으면 자동으로 취소돼요.</div>
          )}
        </div>
      </div>

      {reservation.canPay && (
        <div className="sm:max-w-xs">
          <OrderPaymentPanel kind="stay" orderId={reservation.stayReservationId} amount={reservation.totalAmount}
            onSettled={onPaid} />
        </div>
      )}
      {(reservation.canCancel || reservation.canReview || reservation.reviewed) && (
        <div className="flex flex-wrap gap-2">
          {reservation.canCancel && (
            <button type="button" onClick={onCancel} className="rounded-lg border border-stone-300 px-3 py-1.5 text-xs font-bold hover:bg-stone-100 cursor-pointer">
              예약 취소
            </button>
          )}
          {reservation.canReview && !writing && (
            <button type="button" onClick={() => setWriting(true)} className="rounded-lg border border-stone-900 px-3 py-1.5 text-xs font-bold hover:bg-stone-100 cursor-pointer">
              리뷰 쓰기
            </button>
          )}
          {reservation.reviewed && <span className="text-xs font-bold text-stone-500 py-1.5">리뷰를 남겼어요</span>}
        </div>
      )}

      {writing && (
        <form className="space-y-2 rounded-xl bg-stone-50 p-3" onSubmit={e => {
          e.preventDefault();
          void onReview(rating, content).then(ok => { if (ok) setWriting(false); });
        }}>
          <div role="radiogroup" aria-label="별점" className="flex gap-1">
            {[1, 2, 3, 4, 5].map(n => (
              <button key={n} type="button" role="radio" aria-checked={rating === n} aria-label={`${n}점`} onClick={() => setRating(n)} className="cursor-pointer">
                <Star className={`w-6 h-6 ${n <= rating ? 'fill-amber-400 text-amber-400' : 'text-stone-300'}`} />
              </button>
            ))}
          </div>
          <textarea value={content} onChange={e => setContent(e.target.value)} maxLength={2000} rows={3} required
            placeholder="숙소는 어땠나요? 행사장까지 가는 길, 청결, 소음 같은 이야기를 남겨 주세요."
            className="w-full rounded-lg border border-stone-300 p-2 text-sm bg-white" />
          <div className="flex justify-end gap-2">
            <button type="button" onClick={() => setWriting(false)} className="rounded-lg border border-stone-300 px-3 py-1.5 text-xs font-bold cursor-pointer">닫기</button>
            <button type="submit" disabled={!content.trim()} className="rounded-lg bg-stone-900 text-white px-3 py-1.5 text-xs font-black cursor-pointer disabled:opacity-40">리뷰 남기기</button>
          </div>
        </form>
      )}
    </div>
  );
}
