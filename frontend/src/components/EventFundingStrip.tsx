import { useEffect, useState } from 'react';
import { ChevronRight, HandCoins } from 'lucide-react';
import { fetchFundings, fundingPercent, PHASE_LABEL, won, type FundingCard } from '../api/funding';

/** [F] 행사 상세에 붙는 "이 행사 응원 펀딩". 연결된 펀딩이 없으면 아무것도 그리지 않는다 */
export function EventFundingStrip({ eventId, onOpen }: { eventId: number; onOpen: (fundingId: number) => void }) {
  const [cards, setCards] = useState<FundingCard[]>([]);

  useEffect(() => {
    const controller = new AbortController();
    fetchFundings({ eventId, state: 'ALL', sort: 'ENDING', size: 4 }, controller.signal)
      .then(page => { if (!controller.signal.aborted) setCards(page.content); })
      .catch(() => undefined);
    return () => controller.abort();
  }, [eventId]);

  if (cards.length === 0) return null;
  return (
    <section aria-labelledby="event-funding-title" className="bg-white border-2 border-stone-900 rounded-2xl p-4 space-y-2.5">
      <h2 id="event-funding-title" className="flex items-center gap-1.5 text-sm font-black text-stone-900">
        <HandCoins className="w-4 h-4 text-amber-600" /> 이 행사 응원 펀딩
      </h2>
      <ul className="space-y-2">
        {cards.map(card => {
          const phase = PHASE_LABEL[card.phase] ?? PHASE_LABEL.ONGOING;
          return (
            <li key={card.fundingId}>
              <button type="button" onClick={() => onOpen(card.fundingId)}
                className="w-full text-left flex items-center gap-3 p-2.5 rounded-xl border border-stone-200 hover:border-stone-900 cursor-pointer">
                <span className={`flex-shrink-0 rounded-full border px-2 py-0.5 text-[11px] font-black ${phase.tone}`}>{phase.label}</span>
                <span className="min-w-0 flex-1">
                  <span className="block text-sm font-bold truncate">{card.title}</span>
                  <span className="block text-[11px] text-stone-500">
                    {card.typeName} · {fundingPercent(card.pledgedAmount, card.goalAmount)}% · {won(card.pledgedAmount)}
                  </span>
                </span>
                <ChevronRight className="w-4 h-4 text-stone-400 flex-shrink-0" />
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
