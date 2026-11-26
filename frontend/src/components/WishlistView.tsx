import React from 'react';
import { CultureEvent } from '../types';
import { EventCard } from './EventCard';
import { Heart, Compass } from 'lucide-react';

interface WishlistViewProps {
  events: CultureEvent[];
  onToggleWishlist: (id: number) => void;
  onOpenEvent: (event: CultureEvent) => void;
  onGoToGroupBooking: (event: CultureEvent) => void;
  onGoToExplore: () => void;
}

export const WishlistView: React.FC<WishlistViewProps> = ({
  events,
  onToggleWishlist,
  onOpenEvent,
  onGoToGroupBooking,
  onGoToExplore,
}) => {
  return (
    <div className="space-y-6 animate-in fade-in duration-300">
      
      {/* Header Banner */}
      <div className="bg-white border border-stone-200/90 rounded-3xl p-6 sm:p-7 space-y-2">
        <div className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-purple-50 text-purple-800 border border-purple-200 text-xs font-bold">
          <Heart className="w-3.5 h-3.5 text-purple-600 fill-purple-600" />
          <span>내 관심 목록</span>
        </div>
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div>
            <h2 className="text-xl sm:text-2xl font-black text-stone-900 tracking-tight">
              내가 찜한 행사
            </h2>
          </div>
          <div className="px-3.5 py-1.5 rounded-2xl bg-purple-100 text-purple-950 font-bold text-xs self-start sm:self-auto border border-purple-300 font-mono">
            총 {events.length}개 보관 중
          </div>
        </div>
      </div>

      {/* Events Grid or Empty State */}
      {events.length > 0 ? (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-6">
          {events.map((ev) => (
            <div key={ev.id} className="relative group">
              <EventCard
                event={ev}
                onOpenDetail={onOpenEvent}
                isLiked={true}
                onToggleLike={() => onToggleWishlist(ev.id)}
                onBookGroup={() => onGoToGroupBooking(ev)}
              />
            </div>
          ))}
        </div>
      ) : (
        <div className="p-16 text-center rounded-3xl bg-white border border-stone-200 text-stone-400 space-y-4">
          <div className="w-16 h-16 rounded-full bg-rose-50 text-rose-400 flex items-center justify-center mx-auto text-2xl">
            💔
          </div>
          <div className="space-y-1">
            <p className="text-base font-bold text-stone-700">아직 찜한 행사가 없어요.</p>
            <p className="text-xs text-stone-400">
              관심 있는 행사 카드의 하트를 눌러 저장해 보세요.
            </p>
          </div>
          <button
            onClick={onGoToExplore}
            className="inline-flex items-center gap-1.5 px-5 py-2.5 rounded-2xl bg-stone-900 hover:bg-stone-800 text-white font-bold text-xs transition-all hover:scale-105 active:scale-95"
          >
            <Compass className="w-4 h-4" />
            <span>행사 둘러보기</span>
          </button>
        </div>
      )}

    </div>
  );
};
