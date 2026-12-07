import React, { useEffect, useMemo, useState } from 'react';
import { CultureEvent } from '../types';
import {
  ArrowLeft, MapPin, Ticket, Users, Clock, Share2, Heart, ShieldCheck, Check, Sparkles, Navigation,
  Info, AlertCircle, ChevronRight, ChevronDown, ChevronUp, Bell, Copy, ExternalLink,
} from 'lucide-react';
import { COMING_SOON, FEATURES } from '../featureFlags';
import { EventDetailDto, badgeColors, fetchEventDetail, formatBookingPeriod } from '../api/events';
import { ScheduleBookingPanel, ScheduleTableRows, scheduleOpen, useEventScheduleData, useNow } from './EventSchedulePanel';
import { formatScheduleTime } from '../api/entryTickets';
import { EventReviewSection } from './EventReviewSection';
import { NearbyCourse } from './NearbyCourse';
import { useEventMascot } from './mascotIcon';
import { EventFundingStrip } from './EventFundingStrip';
import { EventExtrasSection } from './EventExtrasSection';

/**
 * [C-05] 행사 상세 페이지.
 * 원래 화면(포스터 → 타이틀 → 정보 그리드 → 상세/회차/오시는 길 탭 → 예매 영역)의 배치는 그대로 두고,
 * 서버 상세 API(/api/events/{id})에 있는 값만 채운다. 데이터가 없는 칸은 자리만 두고 내용을 비운다.
 *
 * 비어 있는 칸과 이유
 *  - 슬로건, 관람 유의사항, 교통·주차 안내: 저장하는 컬럼이 없음
 *  - 캐스팅·프로그램 칸: 저장하는 컬럼이 없음. 회차·관람일 선택은 event_schedule로 채운다 ([P] EventSchedulePanel)
 *  - 티켓팅 오픈 카운트다운 화면: 오픈 시각 데이터가 없어 이번에 넣지 않음
 */
interface EventDetailPageProps {
  event: CultureEvent;
  onBack: () => void;
  /**
   * ticketingId: 고른 지정석 회차의 티켓팅 (없으면 행사에 연결된 티켓팅을 찾는다).
   * [T-05][T-18] enter면 티켓팅 상세에서 예매하기를 다시 누르지 않고 바로 대기실 입장을 요청한다
   */
  onBookTickets: (event: CultureEvent, ticketingId?: number, options?: { scheduleId?: number; enter?: boolean }) => void;
  /** 고른 회차 (주소의 schedule=, 뒤로 가기로 돌아와도 유지) */
  scheduleId?: number | null;
  onScheduleChange?: (scheduleId: number | null) => void;
  onGroupBooking: (event: CultureEvent) => void;
  onWaitlistApply: (event: CultureEvent) => void;
  isLiked?: boolean;
  onToggleLike?: () => void;
  /** [R-06] 주변 코스의 다른 행사 열기 */
  onOpenEvent?: (event: CultureEvent) => void;
  /** [F] 연결된 펀딩 상세 열기 */
  onOpenFunding?: (fundingId: number) => void;
  /** 로그인하지 않았으면 예매 버튼을 막는다 */
  signedIn: boolean;
  onLogin: () => void;
}

/** 값이 없는 칸에 들어가는 표시 */
const EMPTY = '-';

const EmptyBox: React.FC<{ text?: string }> = ({ text = '등록된 정보가 없어요.' }) => (
  <p className="text-[11.5px] text-stone-400 font-medium">{text}</p>
);

export const EventDetailPage: React.FC<EventDetailPageProps> = ({
  event,
  onBack,
  onBookTickets,
  onGroupBooking,
  onWaitlistApply,
  isLiked = false,
  onToggleLike,
  onOpenEvent,
  onOpenFunding,
  scheduleId = null,
  onScheduleChange,
  signedIn,
  onLogin,
}) => {
  const [detail, setDetail] = useState<EventDetailDto | null>(null);
  useEventMascot(event.category);
  const [error, setError] = useState<string | null>(null);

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

  const [contentTab, setContentTab] = useState<'info' | 'schedule' | 'location'>(() => {
    if (typeof window !== 'undefined') {
      const tab = new URLSearchParams(window.location.search).get('tab');
      if (tab === 'schedule' || tab === 'location' || tab === 'info') return tab;
    }
    return 'info';
  });
  const [isPosterExpanded, setIsPosterExpanded] = useState<boolean>(false);
  const [copied, setCopied] = useState(false);
  const [addrCopied, setAddrCopied] = useState(false);

  const isPerformance = event.category === 'performance';
  const isMovie = event.category === 'movie';
  const isPopup = event.category === 'popup';
  const isOwnSale = event.bookingType === 'seat' || event.bookingType === 'slot';
  // 그룹 예매·취소표 대기는 지정석(SEAT) 행사에만 있다 (AGENTS.md 5-6, 5-3). 입장권·정보 안내 행사에는 보이지 않는다
  const isSeat = event.bookingType === 'seat';
  // [P] 회차·입장권: 입장권 행사는 아래 회차 패널에서 바로 예매한다
  const isEntry = event.bookingType === 'slot';
  const scheduleData = useEventScheduleData(event.id, isEntry);
  const now = useNow();
  // [T-05] 지정석 예매 버튼이 갈 회차: 고른 회차(그 회차가 예매 마감이면 막는다), 고르지 않았으면 예매할 수 있는 가장 빠른 회차
  const seatSchedules = scheduleData.schedules?.schedules ?? [];
  const chosenSchedule = seatSchedules.find(s => s.scheduleId === scheduleId) ?? null;
  const seatTarget = event.bookingType === 'seat'
    ? (chosenSchedule ? [chosenSchedule] : seatSchedules)
        .find(s => scheduleOpen(s, now) && s.ticketingId !== null) ?? null
    : null;
  // 회차가 하나도 없는 예전 지정석 행사만 행사에 연결된 티켓팅으로 간다
  const legacyTicketingId = seatSchedules.length === 0 ? scheduleData.schedules?.ticketingId ?? null : null;
  const mainDisabledReason = !signedIn ? '로그인 후 예매할 수 있어요'
    : scheduleData.loading ? '회차를 불러오는 중…'
    : seatTarget || legacyTicketingId !== null ? null
    : chosenSchedule ? '선택한 회차는 예매가 끝났어요'
    : '예매할 수 있는 회차가 없어요';
  const bookMain = () => {
    if (mainDisabledReason) return;
    if (seatTarget) onBookTickets(event, seatTarget.ticketingId ?? undefined, { scheduleId: seatTarget.scheduleId, enter: true });
    else if (legacyTicketingId !== null) onBookTickets(event, legacyTicketingId, { enter: true });
  };

  // 상세를 받기 전에는 목록 카드 정보로 먼저 그린다
  const title = detail?.title ?? event.title;
  const poster = detail?.posterUrl ?? event.imageUrl;
  const badge = detail?.badge ?? event.dDay;
  const badgeColor = badgeColors(badge);
  const categoryLabel = detail?.categoryLabel ?? event.categoryName;
  const genreName = detail?.genreName ?? event.genreName;
  const categoryText = [categoryLabel, genreName !== categoryLabel ? genreName : null]
    .filter(Boolean)
    .join(' · ');
  const period = detail?.periodLabel ?? event.date;
  const price = detail ? detail.priceLabel : event.price;
  const bookingPeriod = formatBookingPeriod(detail?.bookingOpensAt ?? event.bookingOpensAt,
    detail?.bookingClosesAt ?? event.bookingClosesAt);
  const saleTypeLabel = detail?.saleTypeLabel ??(event.bookingType === 'info' ? '외부 예매처 / 정보 안내' : '');

  // 러닝타임(공연) 또는 운영 시간(그 외): 서버 값이 있을 때만
  const hours = detail?.operatingHours ?? [];
  const hoursSummary = useMemo(() => {
    const open = hours.filter((h) => h.openTime && h.closeTime);
    if (open.length === 0) return null;
    const ranges = new Set(open.map((h) => `${h.openTime!.slice(0, 5)} - ${h.closeTime!.slice(0, 5)}`));
    return ranges.size === 1 ? [...ranges][0] : '요일별 상이';
  }, [hours]);
  const timeValue = detail?.runningMinutes ? `${detail.runningMinutes}분` : hoursSummary ?? EMPTY;

  const venue = detail?.venue ?? null;
  const venueName = venue?.name ?? event.spot;
  const venueAddress = venue?.address ?? null;
  const hasCoords = venue?.lat != null && venue?.lng != null;
  const mapQuery = encodeURIComponent([venueName, venueAddress].filter(Boolean).join(' '));
  const bookingLinks = detail?.links ?? [];
  const primaryLink = bookingLinks[0]?.url ?? detail?.sourceUrl ?? null;

  const handleShare = () => {
    navigator.clipboard?.writeText(window.location.href);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  const handleCopyAddr = () => {
    if (!venueAddress) return;
    navigator.clipboard?.writeText(venueAddress);
    setAddrCopied(true);
    setTimeout(() => setAddrCopied(false), 2000);
  };

  return (
    <div className="w-full max-w-2xl sm:max-w-3xl mx-auto py-1 space-y-3 select-none animate-in fade-in duration-200">
      {/* 1. 상단 미니멀 네비게이션 */}
      <div className="flex items-center justify-between pb-1.5 border-b border-stone-200/80">
        <button
          onClick={onBack}
          className="flex items-center gap-1.5 text-stone-700 hover:text-stone-950 text-xs sm:text-sm font-bold transition-colors cursor-pointer group"
        >
          <ArrowLeft className="w-4 h-4 transition-transform group-hover:-translate-x-1" />
          <span>둘러보기로 돌아가기</span>
        </button>

        <div className="flex items-center gap-2">
          <button
            onClick={handleShare}
            className="flex items-center gap-1 px-3 py-1.5 rounded-full bg-stone-100 hover:bg-stone-200 text-stone-700 text-xs font-bold transition-all cursor-pointer"
            title="행사 링크 복사"
          >
            {copied ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Share2 className="w-3.5 h-3.5" />}
            <span>{copied ? '복사됨' : '공유'}</span>
          </button>
          <button
            onClick={onToggleLike}
            className={`flex items-center gap-1 px-3 py-1.5 rounded-full text-xs font-bold transition-all cursor-pointer border ${
              isLiked ? 'bg-rose-50 text-rose-700 border-rose-200' : 'bg-stone-100 hover:bg-stone-200 text-stone-700 border-transparent'
            }`}
          >
            <Heart className={`w-3.5 h-3.5 ${isLiked ? 'fill-rose-500 text-rose-500' : 'text-stone-400'}`} />
            <span>{isLiked ? '찜 완료' : '찜'}</span>
          </button>
        </div>
      </div>

      {/* ================= 1단계: 대표 포스터 + 펼치기 토글 ================= */}
      <div
        className={`relative w-full rounded-2xl overflow-hidden bg-stone-950 border border-stone-200/80 select-none transition-[max-height] duration-700 ease-in-out ${
          isPosterExpanded ? 'max-h-[1100px] sm:max-h-[1350px]' : 'max-h-48 sm:max-h-56'
        }`}
      >
        {poster ? (
          <img src={poster} alt={title} className="w-full h-auto object-cover object-top block select-none pointer-events-none" />
        ) : (
          // 포스터가 없을 때의 자리 그림. 카테고리는 위 배지에 있으므로 보조기기에는 읽히지 않게 한다
          <div aria-hidden="true" className="w-full h-56 flex items-center justify-center text-stone-500 font-black">{event.categoryName}</div>
        )}

        <div className="absolute inset-x-0 top-0 h-20 bg-gradient-to-b from-black/75 to-transparent pointer-events-none" />
        <div className="absolute inset-x-0 bottom-0 h-24 bg-gradient-to-t from-black/90 via-black/40 to-transparent pointer-events-none" />

        {/* Top Badges */}
        <div className="absolute top-3 left-3.5 right-3.5 flex items-center justify-between z-10 pointer-events-none">
          <div className="flex items-center gap-2">
            {categoryText && (
              <span className="px-2.5 py-0.5 rounded-full text-xs font-black backdrop-blur-xs bg-white/85 text-stone-900">
                {categoryText}
              </span>
            )}
            {badge && (
              <span
                className="px-2 py-0.5 rounded-full font-mono text-xs font-bold backdrop-blur-xs"
                style={{ backgroundColor: badgeColor.bg, color: badgeColor.text }}
              >
                {badge}
              </span>
            )}
          </div>
          {venueName && (
            <span className="px-2 py-0.5 rounded-full bg-black/60 text-white text-xs font-mono font-medium backdrop-blur-xs truncate max-w-[50%]">
              📍 {venueName}
            </span>
          )}
        </div>

        {/* 실시간 현장 대기 (데이터가 있을 때만) */}
        {!isPosterExpanded && event.waitingCount !== undefined && event.waitingCount > 0 && (
          <div className="absolute bottom-3 left-3.5 z-10">
            <div className="px-3 py-1 rounded-full bg-black/75 backdrop-blur-md text-white text-xs font-bold flex items-center gap-1.5">
              <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse" />
              <span>실시간 현장 대기 <strong className="text-amber-300 font-black">{event.waitingCount}팀</strong></span>
            </div>
          </div>
        )}

        {isPosterExpanded && (
          <div className="absolute bottom-12 inset-x-4 z-10 flex flex-col items-center text-center space-y-1 text-white animate-in fade-in duration-300 pointer-events-none">
            <div className="px-3 py-1 rounded-full bg-black/70 backdrop-blur-md border border-white/20 text-[11px] font-mono font-bold text-amber-300 flex items-center gap-1.5">
              <Sparkles className="w-3.5 h-3.5" />
              <span>OFFICIAL POSTER · 공식 포스터</span>
            </div>
            <p className="text-xs text-white/80 font-medium">{[title, venueName].filter(Boolean).join(' · ')}</p>
          </div>
        )}

        {poster && (
          <div className="absolute inset-x-0 bottom-2.5 flex justify-center z-20 pointer-events-auto">
            <button
              onClick={() => setIsPosterExpanded(!isPosterExpanded)}
              className="group flex items-center gap-1.5 px-4 py-1.5 rounded-full bg-black/75 hover:bg-black/90 text-white/90 hover:text-white backdrop-blur-md border border-white/30 text-[11px] font-bold transition-all cursor-pointer active:scale-95"
              title={isPosterExpanded ? '포스터 접기' : '포스터 펼쳐보기'}
            >
              <span className="text-white/40 tracking-wider font-mono text-xs">──</span>
              {isPosterExpanded ? (
                <>
                  <ChevronUp className="w-3.5 h-3.5 text-amber-300" />
                  <span>포스터 접기</span>
                </>
              ) : (
                <>
                  <ChevronDown className="w-3.5 h-3.5 text-amber-300 animate-bounce" />
                  <span>공식 포스터 펼쳐보기</span>
                </>
              )}
              <span className="text-white/40 tracking-wider font-mono text-xs">──</span>
            </button>
          </div>
        )}
      </div>

      {/* ================= 2단계: 행사 타이틀 + 슬로건 ================= */}
      <div className="space-y-1 px-1">
        <div className="flex items-center gap-2 text-xs font-bold text-stone-500">
          <ShieldCheck className="w-4 h-4 text-emerald-600" />
          {/* [C-05] 판매 방식 */}
          <span>{saleTypeLabel || EMPTY}</span>
        </div>
        <h1 className="text-xl sm:text-2xl font-black text-stone-900 tracking-tight leading-tight">{title}</h1>
        {/* 슬로건: 저장 컬럼이 없어 비워 둠 */}
        <div className="relative pl-3 border-l-2 border-amber-500 py-0.5 min-h-[1.5rem]" />
      </div>

      {error && (
        <div className="p-3 rounded-xl bg-rose-50 border border-rose-200 text-xs font-bold text-rose-700 flex items-center gap-1.5">
          <AlertCircle className="w-4 h-4" /> {error}
        </div>
      )}

      {/* ================= 3단계: 관람 기간, 가격, 러닝타임, 예매방식 그리드 ================= */}
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
        <div className="p-2.5 rounded-xl bg-stone-100/90 border border-stone-200/80">
          <span className="text-[10px] text-stone-500 block font-medium">관람 기간</span>
          <span className="font-bold text-stone-900 text-xs sm:text-sm mt-0.5 block">{period || EMPTY}</span>
        </div>
        <div className="p-2.5 rounded-xl bg-stone-100/90 border border-stone-200/80">
          <span className="text-[10px] text-stone-500 block font-medium">티켓 가격</span>
          <span className="font-black text-stone-900 font-mono text-xs sm:text-sm mt-0.5 block">{price || EMPTY}</span>
        </div>
        <div className="p-2.5 rounded-xl bg-stone-100/90 border border-stone-200/80">
          <span className="text-[10px] text-stone-500 block font-medium">{isPerformance ? '러닝타임' : '운영 시간'}</span>
          <span className="font-bold text-stone-900 text-xs sm:text-sm mt-0.5 block">{timeValue}</span>
        </div>
        <div className="p-2.5 rounded-xl bg-stone-100/90 border border-stone-200/80">
          <span className="text-[10px] text-stone-500 block font-medium">예매 방식</span>
          <span className="font-bold text-stone-900 text-xs sm:text-sm mt-0.5 block">{saleTypeLabel || EMPTY}</span>
        </div>
        {/* [P][T] 예매 시작·종료 (지정석은 회차 중 가장 이른 오픈 ~ 가장 늦은 마감). 예매가 없는 행사는 숨김 */}
        {bookingPeriod && (
          <div className="col-span-2 sm:col-span-4 p-2.5 rounded-xl bg-amber-50 border border-amber-200">
            <span className="text-[10px] text-amber-800 block font-medium">예매 기간 (시작 ~ 종료)</span>
            <span className="font-bold text-stone-900 text-xs sm:text-sm mt-0.5 block tabular-nums">{bookingPeriod}</span>
          </div>
        )}
      </div>

      {/* ================= 4단계: 상세소개 / 회차 / 오시는 길 탭 ================= */}
      <div className="space-y-2 pt-0.5">
        <div className="flex items-center justify-between">
          <div className="w-full sm:w-auto grid grid-cols-3 sm:flex items-center gap-1 p-1 bg-stone-100 rounded-xl border border-stone-200/60">
            {([
              ['info', <Info key="i" className="w-3.5 h-3.5" />, '행사 상세소개', '상세소개'],
              ['schedule', <Clock key="c" className="w-3.5 h-3.5" />, isPerformance ? '캐스팅 & 스케줄표' : '회차·프로그램 안내', isPerformance ? '캐스팅·일정' : '회차 안내'],
              ['location', <MapPin key="m" className="w-3.5 h-3.5" />, '오시는 길', '오시는 길'],
            ] as const).map(([key, icon, label, shortLabel]) => (
              <button
                key={key}
                onClick={() => setContentTab(key)}
                className={`px-2 sm:px-3 py-1.5 rounded-lg text-xs font-bold whitespace-nowrap transition-all cursor-pointer flex items-center justify-center gap-1 sm:gap-1.5 ${
                  contentTab === key ? 'bg-stone-900 text-white' : 'text-stone-600 hover:text-stone-900 hover:bg-stone-200/50'
                }`}
              >
                {icon}
                <span className="sm:hidden">{shortLabel}</span>
                <span className="hidden sm:inline">{label}</span>
              </button>
            ))}
          </div>
          <span className="text-[11px] text-stone-400 font-mono hidden sm:inline">
            {contentTab === 'info' && '기획 의도 및 관람 상세'}
            {contentTab === 'schedule' && (isPerformance ? '캐스팅 스케줄' : '회차별 상세 스케줄')}
            {contentTab === 'location' && '오시는 길 및 주차'}
          </span>
        </div>

        <div className="p-3.5 sm:p-4 rounded-xl bg-stone-50/80 border border-stone-200/70 text-stone-800 animate-in fade-in duration-150">
          {/* TAB 1: 행사 상세소개 */}
          {contentTab === 'info' && (
            <div className="space-y-3">
              <div className="space-y-1.5 text-xs sm:text-sm text-stone-700 leading-relaxed">
                {detail?.description ? (
                  <p className="font-medium text-stone-900 whitespace-pre-line">{detail.description}</p>
                ) : (
                  <EmptyBox text={detail ? '등록된 소개글이 없어요.' : '불러오는 중…'} />
                )}
              </div>

              {event.cast && (
                <div className="p-3 rounded-xl bg-purple-50/80 border border-purple-200 text-xs space-y-1">
                  <span className="font-black text-purple-950 flex items-center gap-1.5">
                    <Sparkles className="w-3.5 h-3.5 text-purple-600" />
                    <span>대표 출연진 및 아티스트 라인업:</span>
                  </span>
                  <p className="text-purple-900 font-semibold leading-relaxed">{event.cast}</p>
                </div>
              )}

              {detail && detail.tags.length > 0 && (
                <div className="flex flex-wrap gap-1.5">
                  {detail.tags.map((tag) => (
                    <span key={tag} className="px-2 py-0.5 rounded-full bg-white border border-stone-200 text-[11px] font-bold text-stone-600">
                      #{tag}
                    </span>
                  ))}
                </div>
              )}

              {/* 관람 유의사항 [C-10]: 관계자가 등록 화면에서 입력한 행사 공지 */}
              <div className="p-3 rounded-xl bg-stone-100 text-xs text-stone-600 space-y-1.5 border border-stone-200/60">
                <div className="flex items-center gap-1.5 font-bold text-stone-900 text-xs">
                  <AlertCircle className="w-3.5 h-3.5 text-stone-700" />
                  <span>관람 및 입장 필수 유의사항</span>
                </div>
                {detail?.notice
                  ? <p className="text-xs sm:text-sm text-stone-800 whitespace-pre-line leading-relaxed">{detail.notice}</p>
                  : <EmptyBox />}
              </div>
            </div>
          )}

          {/* TAB 2: 회차 & 프로그램 안내 */}
          {contentTab === 'schedule' && (
            <div className="space-y-2 text-xs">
              {hours.length > 0 && (
                <div className="p-2.5 rounded-lg bg-stone-100 space-y-1.5">
                  <span className="font-bold text-stone-900 block">⏰ 운영 시간</span>
                  <ul className="grid grid-cols-2 sm:grid-cols-4 gap-1.5">
                    {hours.map((h) => (
                      <li key={h.dayOfWeek} className="px-2 py-1 rounded bg-white border border-stone-200 text-[11px]">
                        <span className="font-black mr-1.5">{h.dayLabel}</span>
                        <span className="text-stone-600">
                          {h.openTime && h.closeTime ? `${h.openTime.slice(0, 5)} - ${h.closeTime.slice(0, 5)}` : '휴무'}
                        </span>
                      </li>
                    ))}
                  </ul>
                </div>
              )}
              {/* 회차·캐스팅 표: 팝콘에서 파는 행사(지정석·입장권)만. 정보 안내 행사의 회차는 예매처에서 본다 */}
              {!isOwnSale ? (
                hours.length === 0 && <EmptyBox text="외부 예매처 행사예요. 회차와 일정은 예매처에서 확인해 주세요." />
              ) : (
              <div className="overflow-x-auto">
                <table className="w-full border-collapse border border-stone-200 text-left text-xs">
                  <thead>
                    <tr className="bg-stone-100 border-b border-stone-200 font-bold text-stone-800 text-[11px]">
                      <th className="p-1.5">일자</th>
                      <th className="p-1.5">회차</th>
                      <th className="p-1.5">{isPerformance ? '출연진' : '프로그램'}</th>
                      <th className="p-1.5">{isPerformance ? '잔여석' : '상태'}</th>
                    </tr>
                  </thead>
                  <tbody>
                    <ScheduleTableRows data={scheduleData} />
                  </tbody>
                </table>
              </div>
              )}
            </div>
          )}

          {/* TAB 3: 오시는 길 */}
          {contentTab === 'location' && (
            <div className="space-y-3.5 animate-in fade-in duration-300">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 pb-1 border-b border-stone-200/80">
                <div>
                  <div className="font-black text-stone-900 text-sm sm:text-base flex items-center gap-1.5">
                    <MapPin className="w-4.5 h-4.5 text-red-600 flex-shrink-0" />
                    <span>{venueName || EMPTY}</span>
                  </div>
                  <p className="text-xs text-stone-600 mt-0.5">{venueAddress || EMPTY}</p>
                  {detail?.regionLabel && <p className="text-[11px] text-stone-400">{detail.regionLabel}</p>}
                </div>
                <button
                  onClick={handleCopyAddr}
                  disabled={!venueAddress}
                  className="self-start sm:self-auto flex items-center gap-1 px-3 py-1.5 rounded-xl bg-stone-100 hover:bg-stone-200 disabled:opacity-40 disabled:cursor-not-allowed text-stone-800 text-xs font-bold transition-all cursor-pointer border border-stone-200"
                  title="도로명 주소 클립보드 복사"
                >
                  {addrCopied ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Copy className="w-3.5 h-3.5 text-stone-500" />}
                  <span>{addrCopied ? '주소 복사됨!' : '주소 복사'}</span>
                </button>
              </div>

              {/* 지도: 장소 좌표가 있을 때만 */}
              <div className="relative w-full h-72 sm:h-84 rounded-2xl overflow-hidden border border-stone-300 bg-stone-100 flex items-center justify-center">
                {hasCoords && venue ? (
                  <iframe
                    src={`${import.meta.env.BASE_URL}venue-map.html?readonly=1&lat=${venue.lat}&lng=${venue.lng}&name=${encodeURIComponent(
                      venue.name
                    )}&addr=${encodeURIComponent(venueAddress ?? '')}`}
                    className="w-full h-full border-0 block"
                    title={`${venue.name} 위치 지도`}
                    loading="lazy"
                  />
                ) : (
                  <EmptyBox text="지도 좌표가 없어요." />
                )}
              </div>

              {/* 교통·주차 안내: 데이터가 없어 비워 둠 */}
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-xs">
                <div className="p-3.5 rounded-2xl bg-stone-100/90 border border-stone-200/80 space-y-1.5">
                  <div className="font-black text-stone-900">🚇 지하철 대중교통 안내</div>
                  <EmptyBox />
                </div>
                <div className="p-3.5 rounded-2xl bg-stone-100/90 border border-stone-200/80 space-y-1.5">
                  <div className="font-black text-stone-900">🚗 주차 및 할인 정산 안내</div>
                  <EmptyBox />
                </div>
              </div>

              {/* 외부 지도 길찾기 */}
              <div className="p-3 rounded-2xl bg-stone-50 border border-stone-200/80 flex flex-wrap items-center justify-between gap-2 text-xs">
                <div className="flex items-center gap-1.5 text-stone-600 font-bold text-xs">
                  <Navigation className="w-3.5 h-3.5 text-stone-900" />
                  <span>실시간 길찾기 앱 바로가기:</span>
                </div>
                <div className="flex flex-wrap items-center gap-1.5 font-black">
                  <a
                    href={
                      hasCoords && venue
                        ? `https://map.kakao.com/link/map/${encodeURIComponent(venue.name)},${venue.lat},${venue.lng}`
                        : `https://map.kakao.com/link/search/${mapQuery}`
                    }
                    target="_blank"
                    rel="noopener noreferrer"
                    className="px-3 py-1.5 rounded-xl bg-[#fee500] hover:bg-[#fdd835] text-stone-950 flex items-center gap-1 border border-amber-300"
                  >
                    <span>🟡 카카오맵</span>
                    <ExternalLink className="w-3 h-3 opacity-60" />
                  </a>
                  <a
                    href={`https://map.naver.com/p/search/${mapQuery}`}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="px-3 py-1.5 rounded-xl bg-[#03c75a] hover:bg-[#02b350] text-white flex items-center gap-1"
                  >
                    <span>🟢 네이버 지도</span>
                    <ExternalLink className="w-3 h-3 opacity-60" />
                  </a>
                  <a
                    href={`https://www.google.com/maps/search/?api=1&query=${mapQuery}`}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="px-3 py-1.5 rounded-xl bg-white hover:bg-stone-100 text-stone-900 border border-stone-300 flex items-center gap-1"
                  >
                    <span>🔴 Google 지도</span>
                    <ExternalLink className="w-3 h-3 opacity-60" />
                  </a>
                  {hasCoords && venue && (
                    <a
                      href={`https://map.kakao.com/link/to/${encodeURIComponent(venue.name)},${venue.lat},${venue.lng}`}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="px-3 py-1.5 rounded-xl bg-sky-50 hover:bg-sky-100 text-sky-900 border border-sky-200 flex items-center gap-1"
                    >
                      <span>🚗 길찾기</span>
                      <ExternalLink className="w-3 h-3 opacity-60" />
                    </a>
                  )}
                </div>
              </div>

              {/* [R-06] 반경 2km 주변 코스 추천 */}
              <NearbyCourse eventId={event.id} onOpenEvent={onOpenEvent} />
            </div>
          )}
        </div>
      </div>

      {/* [F] 이 행사에 연결된 팬 펀딩 (없으면 안 보인다) */}
      {onOpenFunding && <EventFundingStrip eventId={event.id} onOpen={onOpenFunding} />}

      {/* ================= 5단계: 예매 영역 ================= */}
      <div className="space-y-2.5 pt-0.5">
        <div className="flex items-center justify-between pb-0.5">
          <h2 className="text-base font-black text-stone-900 flex items-center gap-1.5">
            <Ticket className="w-4 h-4 text-stone-900" />
            <span>
              {!isOwnSale
                ? '예매처 안내'
                : isPerformance
                ? '전석 지정 좌석 예매'
                : isPopup
                ? '회차별 사전예약 & 패스트트랙'
                : isMovie
                ? '상영관 & GV 회차 예매'
                : '티켓 예매'}
            </span>
          </h2>
        </div>

        {/* A. 관람 날짜 선택 / B. 회차 선택 ([P] event_schedule, 입장권은 여기서 바로 예매). 정보 안내 행사는 예매처 링크만 */}
        {isOwnSale && (
          <ScheduleBookingPanel data={scheduleData} isEntry={isEntry} scheduleId={scheduleId}
            onScheduleChange={(id) => onScheduleChange?.(id)}
            onBookSeat={(ticketingId, id, enter) => onBookTickets(event, ticketingId, { scheduleId: id, enter })}
            signedIn={signedIn} onLogin={onLogin} />
        )}

        {/* D. Action Buttons */}
        <div className="space-y-2 pt-1">
          {/* [P] 인원 예약(입장권)은 위 회차 칸에서 예매한다. 지정석만 이 버튼으로 고른 회차의 예매로 간다 */}
          {isOwnSale ? (isEntry ? null : (
            <button
              onClick={bookMain}
              disabled={mainDisabledReason !== null}
              className="w-full py-3.5 rounded-xl bg-stone-900 hover:bg-stone-800 text-white text-sm font-black flex items-center justify-center gap-2 transition-all active:scale-[0.99] cursor-pointer group disabled:cursor-not-allowed disabled:bg-stone-200 disabled:text-stone-500 disabled:active:scale-100"
            >
              <Ticket className="w-4 h-4" />
              <span className="min-w-0 text-left">
                <span className="block">{mainDisabledReason ?? '좌석 선택 예매하기'}</span>
                {(seatTarget ?? chosenSchedule) && <span className={`block text-[11px] font-bold ${mainDisabledReason ? 'text-stone-400' : 'text-stone-300'}`}>
                  {(seatTarget ?? chosenSchedule)!.roundNo}회 · {formatScheduleTime((seatTarget ?? chosenSchedule)!.startsAt)}
                </span>}
              </span>
              {!mainDisabledReason && <ChevronRight className="w-4 h-4 transition-transform group-hover:translate-x-1" />}
            </button>
          )) : primaryLink ? (
            <div className="space-y-2">
              {(bookingLinks.length > 0 ? bookingLinks : [{ provider: '원본 페이지', url: primaryLink }]).map((link) => (
                <a
                  key={link.url}
                  href={link.url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="w-full py-3.5 rounded-xl bg-stone-900 hover:bg-stone-800 text-white text-sm font-black flex items-center justify-center gap-2 transition-all group"
                >
                  <Ticket className="w-4 h-4" />
                  <span>{link.provider}에서 예매·예약하기</span>
                  <ExternalLink className="w-4 h-4" />
                </a>
              ))}
            </div>
          ) : (
            <button disabled className="w-full py-3.5 rounded-xl bg-stone-200 text-stone-400 text-sm font-black cursor-not-allowed">
              {detail ? '등록된 예매처가 없어요' : '예매처 정보를 불러오는 중…'}
            </button>
          )}

          {/* 그룹 예매(지정석만, AGENTS.md 5-6) / 취소표 대기(매진 회차만, 5-3): 지정석 행사에만 보인다. 좁은 화면에서도 글자가 잘리지 않게 줄을 바꾼다 */}
          {isSeat && (
          <div className="grid grid-cols-1 min-[400px]:grid-cols-2 gap-2">
            <button
              type="button"
              onClick={() => onGroupBooking(event)}
              disabled={!FEATURES.groupBooking}
              className="min-w-0 py-2.5 px-3 rounded-xl bg-stone-100 hover:bg-stone-200 disabled:hover:bg-stone-100 disabled:text-stone-400 disabled:cursor-not-allowed text-stone-800 text-xs font-bold flex items-center justify-center gap-1.5 transition-all cursor-pointer"
              title={FEATURES.groupBooking ? '선착순 지정석 회차에서만 쓸 수 있어요' : `그룹 예매는 ${COMING_SOON}이에요`}
            >
              <Users className="w-3.5 h-3.5 flex-shrink-0" aria-hidden="true" />
              <span className="min-w-0 text-center leading-snug break-keep">
                그룹 예매 (같이 고르기){FEATURES.groupBooking ? '' : <>{' '}<span className="block text-[11px]">{COMING_SOON}</span></>}
              </span>
            </button>
            <button
              type="button"
              onClick={() => onWaitlistApply(event)}
              disabled
              className="min-w-0 py-2.5 px-3 rounded-xl bg-stone-100 text-stone-400 text-xs font-bold flex items-center justify-center gap-1.5 cursor-not-allowed"
              title={FEATURES.waitlist ? '매진된 회차에서만 신청할 수 있어요' : `취소표 대기는 ${COMING_SOON}이에요`}
            >
              <Bell className="w-3.5 h-3.5 flex-shrink-0" aria-hidden="true" />
              <span className="min-w-0 text-center leading-snug break-keep">
                취소표 대기 신청{FEATURES.waitlist ? '' : <>{' '}<span className="block text-[11px]">{COMING_SOON}</span></>}
              </span>
            </button>
          </div>
          )}
        </div>
      </div>

      {/* [C] 관람 리뷰·신고 */}
      <EventReviewSection eventId={event.id} />
      {/* [E-03] 관련 상품 · [B-03] 근처 숙소 (데이터가 없으면 숨김) */}
      <EventExtrasSection eventId={event.id} />
    </div>
  );
};
