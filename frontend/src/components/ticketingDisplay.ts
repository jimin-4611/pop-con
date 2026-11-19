import type { TicketingEvent } from '../api/ticketing';

const categories: Record<string, string> = {
  PERFORMANCE: '공연', MOVIE: '영화', EXHIBITION: '전시', POPUP: '팝업스토어', COLLAB_CAFE: '콜라보카페', FESTIVAL: '축제',
};

export const categoryName = (category: string) => categories[category] ?? category;

export function priceLabel({ minPrice, maxPrice }: TicketingEvent) {
  if (minPrice === null) return '가격 미정';
  if (maxPrice !== null && maxPrice > minPrice) {
    return `${minPrice.toLocaleString('ko-KR')}원 ~ ${maxPrice.toLocaleString('ko-KR')}원`;
  }
  return minPrice === 0 ? '무료' : `${minPrice.toLocaleString('ko-KR')}원`;
}
