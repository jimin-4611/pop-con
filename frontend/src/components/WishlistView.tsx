import React, { useEffect, useState } from 'react';
import { CultureEvent } from '../types';
import { EventCard } from './EventCard';
import { Heart, Compass, CalendarHeart, HandCoins } from 'lucide-react';
import { FundingWishList } from './MyFundingPledgesPage';
import { Pagination } from './Pagination';

/** 찜목록 한 페이지 카드 수 (메인 행사 목록 기본값과 같다) */
const WISH_PAGE_SIZE = 12;

interface WishlistViewProps {
  events: CultureEvent[];
  onToggleWishlist: (id: number) => void;
  onOpenEvent: (event: CultureEvent) => void;
  onGoToGroupBooking: (event: CultureEvent) => void;
  onGoToExplore: () => void;
  /** [F] 펀딩 찜목록에서 카드를 누르면 펀딩 상세로 간다 */
  onOpenFunding: (fundingId: number) => void;
}

type WishTab = 'events' | 'fundings';

const TABS: readonly (readonly [WishTab, string, typeof Heart])[] = [
  ['events', '행사 찜목록', CalendarHeart],
  ['fundings', '펀딩 찜목록', HandCoins],
];

/** 찜목록: 행사 찜과 [F] 펀딩 찜을 탭으로 나눠 보여준다 */
export const WishlistView: React.FC<WishlistViewProps> = ({
  events,
  onToggleWishlist,
  onOpenEvent,
  onGoToGroupBooking,
  onGoToExplore,
  onOpenFunding,
}) => {
  const [tab, setTab] = useState<WishTab>('events');
  const [page, setPage] = useState(1);
  const totalPages = Math.max(1, Math.ceil(events.length / WISH_PAGE_SIZE));
  const currentPage = Math.min(page, totalPages);
  const pagedEvents = events.slice((currentPage - 1) * WISH_PAGE_SIZE, currentPage * WISH_PAGE_SIZE);

  // 찜을 풀어 마지막 페이지가 사라지면 남은 마지막 페이지로 맞춘다
  useEffect(() => { if (page > totalPages) setPage(totalPages); }, [page, totalPages]);

  const changePage = (next: number) => {
    setPage(next);
    window.scrollTo({ top: 0, behavior: 'smooth' });
  };

  return (
    <div className="space-y-6 animate-in fade-in duration-300">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <h1 className="text-2xl font-black tracking-tight text-stone-900 flex items-center gap-2">
          <Heart className="w-6 h-6 text-rose-500 fill-rose-500" />
          찜목록
        </h1>
        <nav aria-label="찜목록 종류" className="flex gap-1.5 bg-white border-2 border-stone-900 rounded-2xl p-1.5 w-fit max-w-full overflow-x-auto">
          {TABS.map(([id, label, Icon]) => (
            <button key={id} type="button" aria-current={tab === id ? 'page' : undefined} onClick={() => setTab(id)}
              className={`flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs sm:text-sm font-black whitespace-nowrap cursor-pointer ${
                tab === id ? 'bg-stone-900 text-white' : 'text-stone-700 hover:bg-stone-100'}`}>
              <Icon className="w-4 h-4" /> {label}
              {id === 'events' && <span className="font-mono text-[11px] opacity-80">{events.length}</span>}
            </button>
          ))}
        </nav>
      </div>

      {tab === 'fundings' ? (
        <FundingWishList onOpenFunding={onOpenFunding} />
      ) : events.length > 0 ? (
        <div className="space-y-6">
          {/* 메인 행사 목록과 같은 칸 크기 */}
          <div className="grid grid-cols-2 lg:grid-cols-3 gap-3 sm:gap-5">
            {pagedEvents.map((ev) => (
              <EventCard
                key={ev.id}
                event={ev}
                uniform
                onOpenDetail={onOpenEvent}
                isLiked={true}
                onToggleLike={() => onToggleWishlist(ev.id)}
                onBookGroup={() => onGoToGroupBooking(ev)}
              />
            ))}
          </div>
          <Pagination page={currentPage} totalPages={totalPages} onChange={changePage} />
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
