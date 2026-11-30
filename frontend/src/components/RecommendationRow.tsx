import React, { useEffect, useState } from 'react';
import { Sparkles, Compass, Loader2, SlidersHorizontal, Trophy } from 'lucide-react';
import { CultureEvent } from '../types';
import { Recommendations, fetchRecommendations } from '../api/recommend';

/** 추천 카드 포스터 해상도 (CSS px, 3:4). 카드 너비 w-48(192px)에 맞춘다 */
const POSTER_WIDTH = 192;
const POSTER_HEIGHT = 256;

interface RecommendationRowProps {
  /** 회원이 바뀌면 다시 받는다 */
  memberId: number;
  /** 관심사·월드컵을 바꾼 뒤 다시 받도록 올려 주는 값 */
  refreshKey?: number;
  onOpenEvent: (event: CultureEvent) => void;
  onOpenPreferences: () => void;
  onOpenTaste: () => void;
}

/**
 * [R-01] 둘러보기 화면의 "추천" 줄 (로그인 회원만). [R-05] 발견 슬롯은 "새로운 발견" 표시를 붙인다.
 * 오늘부터 14일 안에 열리는 행사만 서버가 골라 준다.
 */
export const RecommendationRow: React.FC<RecommendationRowProps> = ({
  memberId,
  refreshKey = 0,
  onOpenEvent,
  onOpenPreferences,
  onOpenTaste,
}) => {
  const [data, setData] = useState<Recommendations | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    setError(null);
    fetchRecommendations(controller.signal)
      .then(setData)
      .catch((e: unknown) => {
        if (!controller.signal.aborted) setError(e instanceof Error ? e.message : '추천을 불러오지 못했어요.');
      });
    return () => controller.abort();
  }, [memberId, refreshKey]);

  return (
    <section aria-labelledby="recommend-title" className="space-y-3">
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-2">
        <div>
          <h2 id="recommend-title" className="text-xl sm:text-2xl font-black tracking-tight text-stone-900 flex items-center gap-1.5">
            <Sparkles className="w-5 h-5 text-amber-500" /> 추천
          </h2>
          <p className="text-xs sm:text-sm text-stone-500 mt-0.5 font-medium">
            {data ? `${data.from.replaceAll('-', '.')} ~ ${data.until.replaceAll('-', '.')} 사이에 열리는 행사 중에서 골랐어요` : '내 취향에 맞는 행사를 고르는 중…'}
          </p>
        </div>
        <div className="flex items-center gap-1.5 text-xs">
          <button
            type="button"
            onClick={onOpenPreferences}
            className="px-3 py-1.5 rounded-lg bg-white border border-stone-300 hover:border-stone-900 font-bold text-stone-700 flex items-center gap-1 cursor-pointer"
          >
            <SlidersHorizontal className="w-3.5 h-3.5" /> 관심사
          </button>
          <button
            type="button"
            onClick={onOpenTaste}
            className="px-3 py-1.5 rounded-lg bg-white border border-stone-300 hover:border-stone-900 font-bold text-stone-700 flex items-center gap-1 cursor-pointer"
          >
            <Trophy className="w-3.5 h-3.5 text-amber-500" /> 취향 월드컵
          </button>
        </div>
      </div>

      {data && !data.personalized && (
        <p className="p-3 rounded-xl bg-amber-50 border border-amber-200 text-xs text-amber-900 font-medium">
          아직 취향 정보가 없어 인기 행사로 채웠어요. 관심사를 고르거나 취향 월드컵을 하면 더 잘 맞는 행사를 보여 드려요.
        </p>
      )}

      {error ? (
        <p role="alert" className="p-4 rounded-xl bg-white border border-rose-200 text-xs text-rose-700 font-bold text-center">
          {error}
        </p>
      ) : !data ? (
        <div className="p-8 flex justify-center text-stone-400">
          <Loader2 className="w-5 h-5 animate-spin" />
        </div>
      ) : data.items.length === 0 ? (
        <p className="p-6 rounded-2xl bg-white border-2 border-stone-200 text-center text-xs text-stone-500">
          앞으로 14일 안에 열리는 추천 행사가 아직 없어요.
        </p>
      ) : (
        <ul className="flex gap-3 overflow-x-auto snap-x snap-mandatory pb-2" aria-label="추천 행사">
          {data.items.map(({ event, slot, reason }) => (
            <li key={event.id} className="snap-start flex-shrink-0 w-[42vw] max-w-48 sm:w-48">
              <button
                type="button"
                onClick={() => onOpenEvent(event)}
                className="w-full h-full text-left bg-white border-2 border-stone-900 rounded-2xl overflow-hidden cursor-pointer hover:-translate-y-0.5 transition-transform flex flex-col"
              >
                {/* 포스터 칸 크기 고정 (3:4). 포스터 비율이 달라도 자르지 않고 가운데 두고, 남는 여백은 검은색 */}
                <div className="aspect-[3/4] w-full flex-shrink-0 overflow-hidden bg-black border-b-2 border-stone-900 relative flex items-center justify-center">
                  {event.imageUrl ? (
                    <img src={event.imageUrl} alt={event.title} loading="lazy" decoding="async"
                      width={POSTER_WIDTH} height={POSTER_HEIGHT}
                      className="absolute inset-0 w-full h-full object-contain" />
                  ) : (
                    <span className="text-stone-400 font-black text-xs">{event.categoryName}</span>
                  )}
                  {slot === 'DISCOVERY' && (
                    <span className="absolute top-1.5 left-1.5 px-1.5 py-0.5 rounded-md bg-sky-100 text-sky-900 border border-sky-300 text-[10px] font-black flex items-center gap-0.5">
                      <Compass className="w-3 h-3" /> 새로운 발견
                    </span>
                  )}
                  {event.dDay && (
                    <span
                      className="absolute top-1.5 right-1.5 px-1.5 py-0.5 rounded-md text-[10px] font-black"
                      style={{ background: event.dDayBg, color: event.dDayText }}
                    >
                      {event.dDay}
                    </span>
                  )}
                </div>
                {/* 정보 칸 높이 고정: 제목이 1줄이든 2줄이든 카드 아래 흰 칸 크기가 같다 */}
                <div className="p-2.5 space-y-1 h-[5.75rem] flex-shrink-0 overflow-hidden">
                  <p className="text-[10px] font-bold text-stone-500 truncate">
                    {[event.categoryName, event.location].filter(Boolean).join(' · ')}
                  </p>
                  <p className="text-xs font-black text-stone-900 line-clamp-2 leading-snug">{event.title}</p>
                  <p className={`text-[10px] font-bold ${slot === 'DISCOVERY' ? 'text-sky-700' : 'text-amber-700'}`}>{reason}</p>
                </div>
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
};
