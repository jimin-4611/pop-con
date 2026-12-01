import type { MainNavTab } from '../Navbar';

/**
 * [S] AI 어시스턴트 이동 버튼의 키 → 갈 곳. 키는 서버 AssistantLink 이름과 같다.
 * 서버에 키를 더하면 여기에도 더한다. 여기 없는 키의 버튼은 보이지 않는다.
 * loginRequired: 비회원이 누르면 화면 대신 로그인 창을 연다.
 */
export type AssistantLinkTarget = { tab: MainNavTab; loginRequired?: boolean } | { auth: 'login' | 'signup' };

const TARGETS: Record<string, AssistantLinkTarget> = {
  EXPLORE: { tab: 'explore' },
  CALENDAR: { tab: 'calendar' },
  MAP: { tab: 'map' },
  TICKETING: { tab: 'ticketing' },
  GENERAL_BOOKING: { tab: 'general-booking' },
  MY_TICKETS: { tab: 'my-tickets', loginRequired: true },
  WISHLIST: { tab: 'wishlist', loginRequired: true },
  MY_INFO: { tab: 'my', loginRequired: true },
  TICKETBOOK: { tab: 'ticketbook', loginRequired: true },
  TASTE: { tab: 'taste', loginRequired: true },
  FUNDING: { tab: 'funding' },
  MY_FUNDINGS: { tab: 'my-fundings', loginRequired: true },
  MY_STAYS: { tab: 'my-stays', loginRequired: true },
  PARTNER_CENTER: { tab: 'partner', loginRequired: true },
  EVENT_REGISTRATION: { tab: 'event-registration', loginRequired: true },
  LOGIN: { auth: 'login' },
  SIGNUP: { auth: 'signup' },
};

export function assistantLinkTarget(key: string): AssistantLinkTarget | null {
  return TARGETS[key] ?? null;
}
