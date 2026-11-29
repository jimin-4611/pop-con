import React, { useEffect, useState } from 'react';
import { Footprints, Loader2, MapPin } from 'lucide-react';
import { CultureEvent } from '../types';
import { Course, fetchCourse } from '../api/recommend';

interface NearbyCourseProps {
  eventId: number;
  onOpenEvent?: (event: CultureEvent) => void;
}

function meters(m: number): string {
  return m >= 1000 ? `${(m / 1000).toFixed(1)}km` : `${m}m`;
}

/**
 * [R-06] 행사 상세 "오시는 길" 아래 코스 추천: 이 장소 반경 2km 안에서 14일 안에 열리는 다른 행사를
 * 가까운 곳부터 이어 걷는 순서로 보여 준다 (직선 거리 기준 도보 시간).
 */
export const NearbyCourse: React.FC<NearbyCourseProps> = ({ eventId, onOpenEvent }) => {
  const [course, setCourse] = useState<Course | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    setCourse(null);
    setError(null);
    fetchCourse(eventId, controller.signal)
      .then(setCourse)
      .catch((e: unknown) => {
        if (!controller.signal.aborted) setError(e instanceof Error ? e.message : '코스를 불러오지 못했어요.');
      });
    return () => controller.abort();
  }, [eventId]);

  const radius = course ? meters(course.radiusMeters) : '2km';

  return (
    <div className="p-3.5 rounded-2xl bg-white border border-stone-200 space-y-2.5">
      <div className="flex items-center justify-between gap-2">
        <div className="font-black text-stone-900 text-sm flex items-center gap-1.5">
          <Footprints className="w-4 h-4 text-emerald-600" />
          <span>함께 들르기 좋은 주변 코스</span>
        </div>
        <span className="text-[10px] font-bold text-stone-400 whitespace-nowrap">반경 {radius} · 14일 안</span>
      </div>

      {error ? (
        <p className="text-[11.5px] text-rose-600 font-medium">{error}</p>
      ) : !course ? (
        <div className="py-3 flex justify-center text-stone-400">
          <Loader2 className="w-4 h-4 animate-spin" />
        </div>
      ) : !course.available ? (
        <p className="text-[11.5px] text-stone-400 font-medium">장소 좌표가 없어 주변 코스를 만들 수 없어요.</p>
      ) : course.stops.length === 0 ? (
        <p className="text-[11.5px] text-stone-400 font-medium">반경 {radius} 안에 함께 볼 만한 행사가 아직 없어요.</p>
      ) : (
        <ol className="space-y-1.5">
          <li className="flex items-center gap-2 text-[11px] text-stone-500 font-bold">
            <MapPin className="w-3.5 h-3.5 text-red-600 flex-shrink-0" />
            <span className="truncate">출발: {course.baseVenueName || course.baseTitle}</span>
          </li>
          {course.stops.map((stop) => (
            <li key={stop.event.id}>
              <button
                type="button"
                onClick={() => onOpenEvent?.(stop.event)}
                disabled={!onOpenEvent}
                className="w-full text-left p-2 rounded-xl bg-stone-50 hover:bg-stone-100 border border-stone-200 flex items-center gap-2.5 cursor-pointer disabled:cursor-default"
              >
                <span className="w-6 h-6 rounded-full bg-stone-900 text-white text-[11px] font-black flex items-center justify-center flex-shrink-0">
                  {stop.order}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block text-xs font-black text-stone-900 truncate">{stop.event.title}</span>
                  <span className="block text-[10.5px] text-stone-500 truncate">
                    {[stop.event.categoryName, stop.event.spot].filter(Boolean).join(' · ')}
                  </span>
                </span>
                <span className="text-[10.5px] font-bold text-emerald-700 whitespace-nowrap text-right">
                  도보 {stop.walkMinutes}분
                  <span className="block text-[10px] text-stone-400 font-medium">{meters(stop.legMeters)}</span>
                </span>
              </button>
            </li>
          ))}
        </ol>
      )}
    </div>
  );
};
