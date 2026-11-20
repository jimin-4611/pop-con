import React from 'react';
import { ChevronLeft, ChevronRight, ChevronsLeft, ChevronsRight } from 'lucide-react';

/** 한 번에 보여 줄 페이지 번호 개수 (서버 PageResponse.PAGE_BLOCK과 같은 값) */
export const PAGE_BLOCK = 5;

/**
 * 페이지 번호: << < 1 2 3 4 5 > >>
 * 번호는 5개 단위 블록으로 고정된다. 4페이지를 눌러도 1~5가 그대로 보이고, 6페이지부터 6~10이 보인다.
 *  - <<, >> : 첫 페이지 / 마지막 페이지
 *  - <, >   : 이전 페이지 / 다음 페이지
 */
interface PaginationProps {
  page: number;
  totalPages: number;
  onChange: (page: number) => void;
}

export const Pagination: React.FC<PaginationProps> = ({ page, totalPages, onChange }) => {
  if (totalPages <= 1) return null;

  const blockStart = Math.floor((page - 1) / PAGE_BLOCK) * PAGE_BLOCK + 1;
  const blockEnd = Math.min(blockStart + PAGE_BLOCK - 1, totalPages);
  const pages = Array.from({ length: blockEnd - blockStart + 1 }, (_, i) => blockStart + i);

  const go = (p: number) => {
    const next = Math.min(Math.max(1, p), totalPages);
    if (next !== page) onChange(next);
  };

  const arrow =
    'w-8 h-8 rounded-lg border border-stone-300 bg-white text-stone-700 flex items-center justify-center ' +
    'hover:border-stone-900 disabled:opacity-30 disabled:cursor-not-allowed disabled:hover:border-stone-300';

  return (
    <nav className="flex items-center justify-center gap-1.5 pt-2 select-none" aria-label="페이지 이동">
      <button type="button" className={arrow} onClick={() => go(1)} disabled={page === 1} title="첫 페이지" aria-label="첫 페이지">
        <ChevronsLeft className="w-4 h-4" />
      </button>
      <button type="button" className={arrow} onClick={() => go(page - 1)} disabled={page === 1} title="이전 페이지" aria-label="이전 페이지">
        <ChevronLeft className="w-4 h-4" />
      </button>

      {pages.map((p) => (
        <button
          key={p}
          type="button"
          onClick={() => go(p)}
          aria-current={p === page ? 'page' : undefined}
          className={`min-w-8 h-8 px-2 rounded-lg text-xs font-black font-mono border transition-colors ${
            p === page
              ? 'bg-stone-900 text-white border-stone-900'
              : 'bg-white text-stone-700 border-stone-300 hover:border-stone-900'
          }`}
        >
          {p}
        </button>
      ))}

      <button type="button" className={arrow} onClick={() => go(page + 1)} disabled={page === totalPages} title="다음 페이지" aria-label="다음 페이지">
        <ChevronRight className="w-4 h-4" />
      </button>
      <button type="button" className={arrow} onClick={() => go(totalPages)} disabled={page === totalPages} title="마지막 페이지" aria-label="마지막 페이지">
        <ChevronsRight className="w-4 h-4" />
      </button>
    </nav>
  );
};
