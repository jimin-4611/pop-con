import { apiFetch } from './http';
import { toCultureEvent, type EventSummaryDto } from './events';
import { CultureEvent } from '../types';

// ===== [R-02] 관심사 =====

export interface PreferenceOption {
  code: string;
  label: string;
}

export interface Preferences {
  categories: string[];
  regions: string[];
  /** false면 아직 한 번도 고르지 않음 (가입 직후 안내 창) */
  configured: boolean;
  categoryOptions: PreferenceOption[];
  regionOptions: PreferenceOption[];
  maxCategories: number;
  maxRegions: number;
}

export function fetchPreferences(signal?: AbortSignal): Promise<Preferences> {
  return apiFetch<Preferences>('/api/my/preferences', { signal });
}

export function savePreferences(categories: string[], regions: string[]): Promise<Preferences> {
  return apiFetch<Preferences>('/api/my/preferences', {
    method: 'PUT',
    body: JSON.stringify({ categories, regions }),
  });
}

// ===== [R-01] 추천 =====

export type RecommendSlot = 'TASTE' | 'POPULAR' | 'DISCOVERY';

export interface RecommendedEvent {
  event: CultureEvent;
  slot: RecommendSlot;
  reason: string;
}

export interface Recommendations {
  items: RecommendedEvent[];
  personalized: boolean;
  from: string;
  until: string;
}

export async function fetchRecommendations(signal?: AbortSignal): Promise<Recommendations> {
  const res = await apiFetch<{
    items: { event: EventSummaryDto; slot: RecommendSlot; reason: string }[];
    personalized: boolean;
    from: string;
    until: string;
  }>('/api/my/recommendations?size=20', { signal });
  return { ...res, items: res.items.map((i) => ({ ...i, event: toCultureEvent(i.event) })) };
}

// ===== [R-06] 코스 추천 =====

export interface CourseStop {
  order: number;
  event: CultureEvent;
  legMeters: number;
  walkMinutes: number;
}

export interface Course {
  eventId: number;
  baseTitle: string;
  baseVenueName: string | null;
  available: boolean;
  radiusMeters: number;
  stops: CourseStop[];
}

export async function fetchCourse(eventId: number, signal?: AbortSignal): Promise<Course> {
  const res = await apiFetch<Omit<Course, 'stops'> & { stops: (Omit<CourseStop, 'event'> & { event: EventSummaryDto })[] }>(
    `/api/events/${eventId}/course`,
    { signal },
  );
  return { ...res, stops: res.stops.map((s) => ({ ...s, event: toCultureEvent(s.event) })) };
}

// ===== [R-08][R-09] 취향 월드컵 =====

export interface TasteScore {
  code: string;
  label: string;
  score: number;
}

export interface Tournament {
  tournamentId: number;
  status: 'IN_PROGRESS' | 'COMPLETED' | 'ABANDONED';
  startSize: number;
  roundSize: number;
  matchNo: number;
  totalMatches: number;
  roundLabel: string;
  pickedCount: number;
  totalPicks: number;
  leftEventId: number | null;
  rightEventId: number | null;
  left: CultureEvent | null;
  right: CultureEvent | null;
  winner: CultureEvent | null;
  topCategories: TasteScore[];
}

type TournamentDto = Omit<Tournament, 'left' | 'right' | 'winner'> & {
  left: EventSummaryDto | null;
  right: EventSummaryDto | null;
  winner: EventSummaryDto | null;
};

function toTournament(dto: TournamentDto): Tournament {
  return {
    ...dto,
    left: dto.left ? toCultureEvent(dto.left) : null,
    right: dto.right ? toCultureEvent(dto.right) : null,
    winner: dto.winner ? toCultureEvent(dto.winner) : null,
  };
}

/** 진행 중인 판. 없으면 null (서버 204) */
export async function fetchCurrentTournament(signal?: AbortSignal): Promise<Tournament | null> {
  const dto = await apiFetch<TournamentDto | undefined>('/api/my/taste-worldcup/current', { signal });
  return dto ? toTournament(dto) : null;
}

export async function startTournament(size: 8 | 16 = 8): Promise<Tournament> {
  return toTournament(await apiFetch<TournamentDto>('/api/my/taste-worldcup', {
    method: 'POST',
    body: JSON.stringify({ size }),
  }));
}

export async function pickTournament(t: Tournament, pickedEventId: number): Promise<Tournament> {
  return toTournament(await apiFetch<TournamentDto>(`/api/my/taste-worldcup/${t.tournamentId}/picks`, {
    method: 'POST',
    body: JSON.stringify({ roundSize: t.roundSize, matchNo: t.matchNo, pickedEventId }),
  }));
}
