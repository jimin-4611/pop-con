import { apiFetch } from './http';
import { toCultureEvent, type EventSummaryDto } from './events';

interface WishlistPage {
  content: EventSummaryDto[];
  totalPages: number;
}

export async function fetchWishlist(signal: AbortSignal) {
  const fetchPage = (page: number) => apiFetch<WishlistPage>(`/api/my/wishlist?page=${page}&size=60`, { signal });
  const first = await fetchPage(1);
  const rest = await Promise.all(Array.from({ length: first.totalPages - 1 }, (_, index) => fetchPage(index + 2)));
  return [first, ...rest].flatMap(page => page.content.map(event => toCultureEvent(event)));
}

export async function saveWishlistEvent(eventId: number) {
  const event = await apiFetch<EventSummaryDto>(`/api/my/wishlist/${eventId}`, { method: 'PUT' });
  return toCultureEvent(event);
}

export function removeWishlistEvent(eventId: number) {
  return apiFetch<void>(`/api/my/wishlist/${eventId}`, { method: 'DELETE' });
}
