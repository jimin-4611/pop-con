import React from 'react';
import { CultureEvent } from '../types';
import { Heart, Users, MapPin, Ticket, Clock } from 'lucide-react';
import { COMING_SOON, FEATURES } from '../featureFlags';
import { formatBookingPeriod } from '../api/events';

interface EventCardProps {
  event: CultureEvent;
  onOpenDetail: (event: CultureEvent) => void;
  isLiked?: boolean;
  onToggleLike?: (e: React.MouseEvent) => void;
  onBookGroup?: (e: React.MouseEvent) => void;
  walkingDistance?: string;
  /** [S] 통합 검색: 검색어 부분을 강조한 제목. 없으면 event.title */
  titleNode?: React.ReactNode;
  /** 찜목록: 빈 줄도 자리를 잡아 카드 높이를 맞춘다 */
  uniform?: boolean;
}

export const EventCard: React.FC<EventCardProps> = ({
  event,
  onOpenDetail,
  isLiked = false,
  onToggleLike,
  onBookGroup,
  walkingDistance,
  titleNode,
  uniform = false,
}) => {
  const bookingPeriod = formatBookingPeriod(event.bookingOpensAt, event.bookingClosesAt);
  return (
    <div
      onClick={() => onOpenDetail(event)}
      className="group bg-white border-2 border-stone-900 rounded-2xl overflow-hidden cursor-pointer hover:-translate-y-0.5 transition-all duration-200 flex flex-col justify-between relative select-none"
    >
      <div>
        {/* Poster Container */}
        <div className="aspect-[4/3] w-full overflow-hidden bg-stone-100 relative border-b-2 border-stone-900">
          {event.imageUrl ? (
            <img
              src={event.imageUrl}
              alt={event.title}
              loading="lazy"
              className="w-full h-full object-cover group-hover:scale-105 transition-transform duration-300 ease-out"
            />
          ) : (
            <div className="w-full h-full flex items-center justify-center text-stone-400 font-black text-sm">
              {event.categoryName}
            </div>
          )}

          {/* Solid Pastel Badges */}
          <div className="absolute top-2.5 left-2.5 flex items-center gap-1.5 z-20">
            {event.dDay && (
              <span
                className="px-2 py-0.5 rounded-md text-[10px] font-black border border-stone-900"
                style={{ backgroundColor: event.dDayBg, color: event.dDayText }}
              >
                {event.dDay}
              </span>
            )}
            {event.badge && (
              <span
                className="px-2 py-0.5 rounded-md text-[10px] font-bold border border-stone-900"
                style={{ backgroundColor: event.badgeBg, color: event.badgeText }}
              >
                {event.badge}
              </span>
            )}
          </div>

          {/* Wishlist Button */}
          <button
            onClick={(e) => {
              e.stopPropagation();
              onToggleLike?.(e);
            }}
            title={isLiked ? '찜 목록에서 해제' : '찜 목록에 추가'}
            className="absolute top-2.5 right-2.5 z-20 w-7 h-7 rounded-full bg-white text-stone-700 border border-stone-900 flex items-center justify-center transition-all hover:scale-110 active:scale-90"
          >
            <Heart
              className={`w-3.5 h-3.5 transition-colors ${
                isLiked ? 'fill-rose-500 text-rose-500' : 'text-stone-400 hover:text-rose-500'
              }`}
            />
          </button>

          {/* Ranking if present */}
          {event.ranking && (
            <div className="absolute bottom-2 left-2.5 font-black text-xl text-white font-mono z-10 leading-none drop-shadow">
              {String(event.ranking).padStart(2, '0')}
            </div>
          )}

          {walkingDistance && (
            <div className="absolute bottom-2 right-2.5 px-2 py-0.5 rounded-md bg-stone-900 text-white text-[10px] font-bold flex items-center gap-1 z-10">
              <MapPin className="w-2.5 h-2.5 text-emerald-400" />
              <span>{walkingDistance}</span>
            </div>
          )}
        </div>

        {/* Card Body */}
        <div className="p-3 sm:p-4 space-y-1.5 sm:space-y-2 text-left">
          <div className="flex items-center justify-between gap-1.5 text-xs min-w-0">
            <span className="min-w-0 font-bold text-stone-600 bg-stone-100 px-1.5 sm:px-2 py-0.5 rounded border border-stone-200 text-[10px] sm:text-[11px] truncate">
              {[event.genreName ?? event.categoryName, event.location].filter(Boolean).join(' · ')}
            </span>
            {event.price && (
              <span className="font-black text-stone-900 text-[11px] sm:text-xs flex-shrink-0">
                {event.price}
              </span>
            )}
          </div>

          <h3 className="font-black text-sm sm:text-base text-stone-900 leading-snug group-hover:text-stone-700 transition-colors line-clamp-1">
            {titleNode ?? event.title}
          </h3>

          {(event.date || uniform) && (
            <p className="text-xs text-stone-500 line-clamp-1" aria-hidden={!event.date || undefined}>
              {event.date || ' '}
            </p>
          )}

          {/* [P][T] 예매 시작·종료 (예매가 없는 행사는 숨김) */}
          {bookingPeriod ? (
            <p className="text-[10px] sm:text-[11px] font-bold text-amber-800 line-clamp-1 tabular-nums" title={`예매 ${bookingPeriod}`}>
              🎟 예매 {bookingPeriod}
            </p>
          ) : uniform && (
            <p className="text-[10px] sm:text-[11px] font-bold line-clamp-1" aria-hidden>{' '}</p>
          )}

          <div className="flex items-center justify-between gap-1 pt-1 text-[10px] sm:text-[11px] text-stone-500 min-w-0">
            {event.spot ? <span className="truncate min-w-0">📍 {event.spot}</span> : uniform && <span aria-hidden>{' '}</span>}
            {event.waitingCount !== undefined && event.waitingCount > 0 && (
              <span className="flex items-center gap-0.5 text-rose-600 font-bold flex-shrink-0">
                <Clock className="w-3 h-3" /> 대기 {event.waitingCount}팀
              </span>
            )}
          </div>
        </div>
      </div>

      {/* Perforated Action Footer */}
      <div className="px-3 sm:px-4 pb-3 pt-2 border-t border-dashed border-stone-200 flex items-center gap-1.5 sm:gap-2">
        <button
          onClick={(e) => {
            e.stopPropagation();
            onOpenDetail(event);
          }}
          className="flex-1 min-w-0 py-2 px-2 sm:px-3 rounded-lg bg-stone-900 hover:bg-stone-800 text-white text-[11px] sm:text-xs font-black flex items-center justify-center gap-1 sm:gap-1.5 transition-all active:translate-x-0.5 active:translate-y-0.5"
        >
          <Ticket className="w-3.5 h-3.5 flex-shrink-0" />
          <span className="truncate">{event.bookingType === 'info' ? '상세·예매처 보기' : event.hasSeating ? '좌석예매' : '예약·신청'}</span>
        </button>

        {/* 그룹 예매(T-20)는 선착순 지정석 회차에서만 (AGENTS.md 5-6) */}
        {event.bookingType === 'seat' && onBookGroup && (
          <button
            onClick={(e) => {
              e.stopPropagation();
              if (FEATURES.groupBooking) onBookGroup(e);
            }}
            disabled={!FEATURES.groupBooking}
            title={FEATURES.groupBooking ? '친구와 함께 좌석을 고르고 각자 결제' : `동행(그룹 예매)은 ${COMING_SOON}이에요`}
            className="flex-shrink-0 py-2 px-2 sm:px-2.5 rounded-lg bg-white hover:bg-stone-100 disabled:hover:bg-white disabled:text-stone-400 disabled:border-stone-300 disabled:cursor-not-allowed text-stone-800 border border-stone-900 text-[11px] sm:text-xs font-bold flex items-center gap-1 transition-all active:translate-x-0.5 active:translate-y-0.5"
          >
            <Users className={`w-3.5 h-3.5 ${FEATURES.groupBooking ? 'text-purple-600' : 'text-stone-400'}`} />
            <span>{FEATURES.groupBooking ? '동행' : `동행 · ${COMING_SOON}`}</span>
          </button>
        )}
      </div>
    </div>
  );
};
