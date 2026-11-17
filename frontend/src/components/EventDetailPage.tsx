import React, { useEffect, useState } from 'react';
import {
  ArrowLeft,
  Heart,
  Share2,
  Calendar,
  Ticket,
  Clock,
  MapPin,
  Copy,
  CheckCircle2,
  ExternalLink,
  Users,
  Eye,
  ShieldCheck,
  Building2,
} from 'lucide-react';
import { CultureEvent } from '../types';
import { EventDetailDto, badgeColors, fetchEventDetail } from '../api/events';

/**
 * [C-05] 행사 상세 페이지. 서버 상세 API(/api/events/{id}) 데이터만 보여준다.
 * 수집 데이터에 없는 항목(설명, 관람 시간, 운영 시간 등)은 섹션째 숨긴다.
 * 수집 행사(외부 예매처 안내)는 예매처 링크로 보내고, 자체 판매(지정석·입장권) 행사만 예매 흐름을 연다.
 */
interface EventDetailPageProps {
  event: CultureEvent;
  onBack: () => void;
  onBookTickets: (event: CultureEvent) => void;
  onGroupBooking: (event: CultureEvent) => void;
  onWaitlistApply: (event: CultureEvent) => void;
  isLiked: boolean;
  onToggleLike: () => void;
}

export const EventDetailPage: React.FC<EventDetailPageProps> = ({
  event,
  onBack,
  onBookTickets,
  onGroupBooking,
  isLiked,
  onToggleLike,
}) => {
  const [detail, setDetail] = useState<EventDetailDto | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState<'link' | 'addr' | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    setDetail(null);
    setError(null);
    fetchEventDetail(event.id, controller.signal)
      .then(setDetail)
      .catch((e: unknown) => {
        if (controller.signal.aborted) return;
        setError(e instanceof Error ? e.message : '행사 정보를 불러오지 못했어요.');
      });
    return () => controller.abort();
  }, [event.id]);

  const copy = async (text: string, kind: 'link' | 'addr') => {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(kind);
      setTimeout(() => setCopied(null), 1500);
    } catch {
      // 클립보드 권한이 없으면 조용히 무시
    }
  };

  // 상세를 받기 전에는 목록 카드 정보로 먼저 그린다
  const title = detail?.title ?? event.title;
  const poster = detail?.posterUrl ?? event.imageUrl;
  const badge = detail?.badge ?? event.dDay;
  const colors = badgeColors(badge);
  const categoryText = [detail?.categoryLabel ?? event.categoryName, detail?.genreName ?? event.genreName]
    .filter(Boolean)
    .join(' · ');

  const infoRows: { icon: React.ReactNode; label: string; value: string }[] = [];
  const period = detail?.periodLabel ?? event.date;
  if (period) infoRows.push({ icon: <Calendar className="w-4 h-4" />, label: '기간', value: period });
  const price = detail ? detail.priceLabel : event.price;
  if (price) infoRows.push({ icon: <Ticket className="w-4 h-4" />, label: '가격', value: price });
  if (detail?.runningMinutes) {
    infoRows.push({ icon: <Clock className="w-4 h-4" />, label: '관람 시간', value: `${detail.runningMinutes}분` });
  }
  if (detail?.ageRating) {
    infoRows.push({ icon: <ShieldCheck className="w-4 h-4" />, label: '관람 등급', value: detail.ageRating });
  }
  if (detail?.organizerName) {
    infoRows.push({ icon: <Building2 className="w-4 h-4" />, label: '주최', value: detail.organizerName });
  }
  if (detail?.saleTypeLabel) {
    infoRows.push({ icon: <Ticket className="w-4 h-4" />, label: '예매 방식', value: detail.saleTypeLabel });
  }

  const venue = detail?.venue;
  const venueName = venue?.name ?? event.spot;
  const mapQuery = encodeURIComponent(venue?.address ?? venueName ?? '');
  const kakaoMapUrl =
    venue?.lat != null && venue?.lng != null
      ? `https://map.kakao.com/link/map/${encodeURIComponent(venue.name)},${venue.lat},${venue.lng}`
      : `https://map.kakao.com/link/search/${mapQuery}`;
  const naverMapUrl = `https://map.naver.com/p/search/${mapQuery}`;

  const bookingLinks = detail?.links ?? [];
  const isOwnSale = event.bookingType === 'seat' || event.bookingType === 'slot';

  return (
    <div className="space-y-6 pb-10">
      {/* 상단 네비게이션 */}
      <div className="flex items-center justify-between">
        <button
          onClick={onBack}
          className="flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white border-2 border-stone-900 text-sm font-bold text-stone-800 hover:bg-stone-50"
        >
          <ArrowLeft className="w-4 h-4" /> 목록으로
        </button>
        <div className="flex items-center gap-2">
          <button
            onClick={() => copy(window.location.href, 'link')}
            className="flex items-center gap-1 px-3 py-1.5 rounded-xl bg-white border-2 border-stone-900 text-xs font-bold text-stone-700 hover:bg-stone-50"
          >
            {copied === 'link' ? <CheckCircle2 className="w-3.5 h-3.5 text-emerald-600" /> : <Share2 className="w-3.5 h-3.5" />}
            {copied === 'link' ? '복사됨' : '공유'}
          </button>
          <button
            onClick={onToggleLike}
            title={isLiked ? '찜 해제' : '찜하기'}
            className="flex items-center gap-1 px-3 py-1.5 rounded-xl bg-white border-2 border-stone-900 text-xs font-bold text-stone-700 hover:bg-stone-50"
          >
            <Heart className={`w-3.5 h-3.5 ${isLiked ? 'fill-rose-500 text-rose-500' : ''}`} />
            찜
          </button>
        </div>
      </div>

      {/* 포스터 + 핵심 정보 */}
      <section className="grid grid-cols-1 md:grid-cols-[280px_1fr] gap-6">
        <div className="rounded-2xl border-2 border-stone-900 overflow-hidden bg-stone-100 aspect-[3/4] flex items-center justify-center">
          {poster ? (
            <img src={poster} alt={title} className="w-full h-full object-cover" />
          ) : (
            <span className="text-stone-400 font-black">{event.categoryName}</span>
          )}
        </div>

        <div className="space-y-4">
          <div className="space-y-2">
            <div className="flex flex-wrap items-center gap-1.5">
              {categoryText && (
                <span className="px-2 py-0.5 rounded-md bg-stone-100 border border-stone-300 text-[11px] font-bold text-stone-700">
                  {categoryText}
                </span>
              )}
              {badge && (
                <span
                  className="px-2 py-0.5 rounded-md border border-stone-900 text-[11px] font-black"
                  style={{ backgroundColor: colors.bg, color: colors.text }}
                >
                  {badge}
                </span>
              )}
            </div>
            <h1 className="text-2xl sm:text-3xl font-black tracking-tight text-stone-900 leading-snug">{title}</h1>
            {venueName && (
              <p className="flex items-center gap-1 text-sm text-stone-600 font-medium">
                <MapPin className="w-4 h-4" /> {venueName}
              </p>
            )}
          </div>

          {infoRows.length > 0 && (
            <dl className="grid grid-cols-1 sm:grid-cols-2 gap-2">
              {infoRows.map((row) => (
                <div key={row.label} className="flex items-start gap-2 p-3 rounded-xl bg-white border-2 border-stone-900">
                  <span className="text-stone-500 mt-0.5">{row.icon}</span>
                  <div className="min-w-0">
                    <dt className="text-[11px] font-bold text-stone-500">{row.label}</dt>
                    <dd className="text-sm font-black text-stone-900 break-words">{row.value}</dd>
                  </div>
                </div>
              ))}
            </dl>
          )}

          {/* 예매 영역 */}
          <div className="p-4 rounded-2xl bg-[#fef9c3] border-2 border-stone-900 space-y-3">
            {isOwnSale ? (
              <div className="flex flex-col sm:flex-row gap-2">
                <button
                  onClick={() => onBookTickets(event)}
                  className="flex-1 py-3 rounded-xl bg-stone-900 hover:bg-stone-800 text-white font-black text-sm flex items-center justify-center gap-1.5"
                >
                  <Ticket className="w-4 h-4" /> 예매하기
                </button>
                {event.bookingType === 'seat' && (
                  <button
                    onClick={() => onGroupBooking(event)}
                    className="py-3 px-4 rounded-xl bg-white border-2 border-stone-900 font-bold text-sm flex items-center justify-center gap-1.5"
                  >
                    <Users className="w-4 h-4 text-purple-600" /> 동행 예매
                  </button>
                )}
              </div>
            ) : (
              <>
                <p className="text-xs font-bold text-amber-900">
                  외부 예매처에서 예매·예약하는 행사예요. 아래 링크로 이동합니다.
                </p>
                {!detail && !error && <p className="text-xs text-stone-500">예매처 정보를 불러오는 중…</p>}
                {detail && bookingLinks.length === 0 && !detail.sourceUrl && (
                  <p className="text-xs text-stone-500">등록된 예매처 링크가 없어요.</p>
                )}
                <div className="flex flex-wrap gap-2">
                  {bookingLinks.map((link) => (
                    <a
                      key={link.url}
                      href={link.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="px-4 py-2.5 rounded-xl bg-stone-900 hover:bg-stone-800 text-white font-black text-sm flex items-center gap-1.5"
                    >
                      {link.provider} 바로가기 <ExternalLink className="w-3.5 h-3.5" />
                    </a>
                  ))}
                  {detail?.sourceUrl && !bookingLinks.some((l) => l.url === detail.sourceUrl) && (
                    <a
                      href={detail.sourceUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="px-4 py-2.5 rounded-xl bg-white border-2 border-stone-900 font-bold text-sm flex items-center gap-1.5"
                    >
                      원본 정보 보기 <ExternalLink className="w-3.5 h-3.5" />
                    </a>
                  )}
                </div>
              </>
            )}
          </div>

          {detail && (
            <p className="flex items-center gap-1 text-[11px] text-stone-400 font-medium">
              <Eye className="w-3 h-3" /> 조회 {detail.viewCount.toLocaleString()}
              {detail.wishCount > 0 && <> · 찜 {detail.wishCount.toLocaleString()}</>}
            </p>
          )}
        </div>
      </section>

      {error && (
        <div className="p-4 rounded-xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-700">{error}</div>
      )}

      {/* 상세 소개 */}
      {detail?.description && (
        <section className="p-5 rounded-2xl bg-white border-2 border-stone-900 space-y-2">
          <h2 className="text-base font-black text-stone-900">행사 소개</h2>
          <p className="text-sm text-stone-700 leading-relaxed whitespace-pre-line">{detail.description}</p>
        </section>
      )}

      {/* 운영 시간 */}
      {detail && detail.operatingHours.length > 0 && (
        <section className="p-5 rounded-2xl bg-white border-2 border-stone-900 space-y-3">
          <h2 className="text-base font-black text-stone-900">운영 시간</h2>
          <ul className="grid grid-cols-2 sm:grid-cols-4 gap-2">
            {detail.operatingHours.map((h) => (
              <li key={h.dayOfWeek} className="p-2 rounded-lg bg-stone-50 border border-stone-200 text-xs">
                <span className="font-black text-stone-900 mr-1.5">{h.dayLabel}</span>
                <span className="text-stone-600">
                  {h.openTime && h.closeTime ? `${h.openTime.slice(0, 5)} - ${h.closeTime.slice(0, 5)}` : '휴무'}
                </span>
              </li>
            ))}
          </ul>
        </section>
      )}

      {/* 오시는 길 */}
      {venueName && (
        <section className="p-5 rounded-2xl bg-white border-2 border-stone-900 space-y-3">
          <h2 className="text-base font-black text-stone-900">오시는 길</h2>
          <div className="space-y-1">
            <p className="text-sm font-black text-stone-900">{venueName}</p>
            {venue?.address && (
              <p className="flex items-center gap-2 text-sm text-stone-600">
                {venue.address}
                <button
                  onClick={() => copy(venue.address ?? '', 'addr')}
                  className="flex items-center gap-1 px-2 py-0.5 rounded-md border border-stone-300 text-[11px] font-bold text-stone-600 hover:bg-stone-50"
                >
                  {copied === 'addr' ? <CheckCircle2 className="w-3 h-3 text-emerald-600" /> : <Copy className="w-3 h-3" />}
                  {copied === 'addr' ? '복사됨' : '주소 복사'}
                </button>
              </p>
            )}
            {detail?.regionLabel && <p className="text-xs text-stone-500">{detail.regionLabel}</p>}
          </div>
          <div className="flex flex-wrap gap-2">
            <a
              href={kakaoMapUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="px-3 py-2 rounded-xl bg-[#fee500] border-2 border-stone-900 text-xs font-black text-stone-900 flex items-center gap-1"
            >
              카카오맵에서 보기 <ExternalLink className="w-3 h-3" />
            </a>
            <a
              href={naverMapUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="px-3 py-2 rounded-xl bg-[#03c75a] border-2 border-stone-900 text-xs font-black text-white flex items-center gap-1"
            >
              네이버 지도에서 보기 <ExternalLink className="w-3 h-3" />
            </a>
          </div>
        </section>
      )}

      {/* 태그 */}
      {detail && detail.tags.length > 0 && (
        <section className="flex flex-wrap gap-1.5">
          {detail.tags.map((tag) => (
            <span key={tag} className="px-2.5 py-1 rounded-full bg-white border border-stone-300 text-xs font-bold text-stone-600">
              #{tag}
            </span>
          ))}
        </section>
      )}
    </div>
  );
};
