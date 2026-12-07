import { useEffect, useState } from 'react';
import { BedDouble, ExternalLink, Heart, MapPin, ShoppingBag, Star } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  NearbyResponse, PublicProduct, STAY_TYPE_LABEL, errorText, fetchEventProducts, fetchNearbyStays, productGoUrl,
  unwishProduct, wishProduct, won,
} from '../api/sellerStay';
import { StayBookingModal } from './StayBookingModal';

/**
 * 행사 상세 아래쪽: [E-03] 관련 상품(판매처 외부 링크) · [B-03] 근처 숙소.
 * 둘 다 데이터가 없으면 섹션째 숨긴다. 상품 카드는 /api/products/{id}/go 로 열어 서버가 클릭을 센다.
 */
export function EventExtrasSection({ eventId }: { eventId: number }) {
  const [products, setProducts] = useState<PublicProduct[]>([]);
  const [nearby, setNearby] = useState<NearbyResponse | null>(null);
  const [message, setMessage] = useState('');
  const [openStayId, setOpenStayId] = useState<number | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    setProducts([]);
    setNearby(null);
    fetchEventProducts(eventId, controller.signal).then(setProducts).catch(() => undefined);
    fetchNearbyStays(eventId, controller.signal).then(setNearby).catch(() => undefined);
    return () => controller.abort();
  }, [eventId]);

  async function toggleWish(product: PublicProduct) {
    setMessage('');
    try {
      if (product.wished) await unwishProduct(product.linkId);
      else await wishProduct(product.linkId);
      setProducts(list => list.map(p => p.linkId === product.linkId
        ? { ...p, wished: !p.wished, wishCount: Math.max(0, p.wishCount + (p.wished ? -1 : 1)) }
        : p));
    } catch (e) {
      setMessage(e instanceof ApiError && e.status === 401 ? '로그인하면 상품을 찜할 수 있어요.' : errorText(e));
    }
  }

  const stays = nearby?.stays ?? [];
  if (products.length === 0 && stays.length === 0) return null;

  return (
    <div className="space-y-5 pt-2">
      {message && (
        <p role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-bold text-rose-800">{message}</p>
      )}

      {products.length > 0 && (
        <section aria-labelledby="event-products-title" className="space-y-2.5">
          <h2 id="event-products-title" className="text-base font-black text-stone-900 flex items-center gap-1.5">
            <ShoppingBag className="w-4 h-4" />
            관련 상품
            <span className="text-[11px] font-bold text-stone-400">판매처 사이트로 이동해요</span>
          </h2>
          <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
            {products.map(product => (
              <div key={product.linkId} className="relative bg-white border-2 border-stone-900 rounded-2xl overflow-hidden">
                <a href={productGoUrl(product.linkId)} target="_blank" rel="noopener noreferrer nofollow" className="block">
                  {product.imageUrl ? (
                    <img src={product.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer"
                      className="w-full aspect-square object-cover bg-stone-100" />
                  ) : (
                    <div className="w-full aspect-square bg-amber-50 flex items-center justify-center">
                      <ShoppingBag className="w-8 h-8 text-amber-400" />
                    </div>
                  )}
                  <div className="p-2.5 space-y-0.5">
                    <div className="text-[10.5px] font-bold text-stone-500 truncate">{product.sellerName}</div>
                    <div className="text-xs font-black text-stone-900 line-clamp-2 break-words">{product.title}</div>
                    <div className="flex items-center justify-between gap-1 pt-0.5">
                      <span className="text-xs font-black text-stone-900">{product.price != null ? won(product.price) : '가격은 판매처에서'}</span>
                      <ExternalLink className="w-3 h-3 text-stone-400 flex-shrink-0" />
                    </div>
                  </div>
                </a>
                <button
                  type="button"
                  onClick={() => void toggleWish(product)}
                  aria-pressed={product.wished}
                  aria-label={product.wished ? '상품 찜 풀기' : '상품 찜하기'}
                  className="absolute top-2 right-2 w-8 h-8 rounded-full bg-white/90 border border-stone-300 flex items-center justify-center cursor-pointer"
                >
                  <Heart className={`w-4 h-4 ${product.wished ? 'fill-rose-500 text-rose-500' : 'text-stone-500'}`} />
                </button>
              </div>
            ))}
          </div>
        </section>
      )}

      {stays.length > 0 && (
        <section aria-labelledby="event-stays-title" className="space-y-2.5">
          <h2 id="event-stays-title" className="text-base font-black text-stone-900 flex items-center gap-1.5">
            <BedDouble className="w-4 h-4" />
            근처 숙소
            <span className="text-[11px] font-bold text-stone-400">
              {nearby?.basis === 'DISTANCE' ? `행사장 ${nearby.radiusKm}km 안` : '같은 지역'}
            </span>
          </h2>
          <div className="flex gap-2.5 overflow-x-auto pb-1 -mx-1 px-1 snap-x">
            {stays.map(stay => (
              <button
                key={stay.stayId}
                type="button"
                onClick={() => setOpenStayId(stay.stayId)}
                className="snap-start flex-shrink-0 w-56 text-left bg-white border-2 border-stone-900 rounded-2xl overflow-hidden cursor-pointer hover:-translate-y-0.5 transition-transform"
              >
                {stay.imageUrl ? (
                  <img src={stay.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" className="w-full h-28 object-cover bg-stone-100" />
                ) : (
                  <div className="w-full h-28 bg-sky-50 flex items-center justify-center"><BedDouble className="w-8 h-8 text-sky-300" /></div>
                )}
                <div className="p-3 space-y-1">
                  <div className="flex items-center gap-1.5 text-[10.5px] font-bold text-stone-500">
                    <span className="px-1.5 py-0.5 rounded-md bg-stone-100">{STAY_TYPE_LABEL[stay.stayType] ?? stay.stayType}</span>
                    {stay.distanceKm != null && <span className="flex items-center gap-0.5"><MapPin className="w-3 h-3" />{stay.distanceKm}km</span>}
                  </div>
                  <div className="text-sm font-black text-stone-900 truncate">{stay.name}</div>
                  <div className="flex items-center justify-between text-xs">
                    <span className="flex items-center gap-0.5 font-bold text-stone-600">
                      <Star className="w-3 h-3 fill-amber-400 text-amber-400" />
                      {stay.ratingAvg != null ? Number(stay.ratingAvg).toFixed(1) : '-'}
                      <span className="text-stone-400 font-medium">({stay.reviewCount})</span>
                    </span>
                    {stay.minPrice != null && (
                      <span className="font-black text-stone-900">1박 최저 {won(stay.minPrice)}~</span>
                    )}
                  </div>
                </div>
              </button>
            ))}
          </div>
        </section>
      )}

      {openStayId != null && (
        <StayBookingModal stayId={openStayId} eventId={eventId} onClose={() => setOpenStayId(null)} />
      )}
    </div>
  );
}
