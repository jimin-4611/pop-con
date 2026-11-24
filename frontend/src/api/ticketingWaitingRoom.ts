import { apiFetch } from './http';

export interface TicketingWaitingStatus {
  state: 'WAITING' | 'ADMITTED' | 'IDLE' | 'NOT_OPEN' | 'CLOSED';
  rank: number | null;
  pollAfterSeconds: number | null;
  estimatedWaitSeconds: number | null;
}

function endpoint(ticketingId: string, action: 'join' | 'status') {
  return `/api/ticketing/${encodeURIComponent(ticketingId)}/waiting-room/${action}`;
}

export function joinTicketingWaitingRoom(ticketingId: string, signal: AbortSignal) {
  return apiFetch<TicketingWaitingStatus>(endpoint(ticketingId, 'join'), { method: 'POST', signal });
}

export function fetchTicketingWaitingStatus(ticketingId: string, signal: AbortSignal) {
  return apiFetch<TicketingWaitingStatus>(endpoint(ticketingId, 'status'), { signal });
}
