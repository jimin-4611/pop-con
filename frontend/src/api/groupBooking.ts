import { apiFetch } from './http';

/**
 * [T-20] 그룹 예매 API. 방장이 만들고 초대 코드로 모인 뒤, 방장이 인원수만큼 붙은 좌석을 고르면
 * 각자 자기 좌석을 기존 결제 API(ticketingBooking.ts의 checkoutPayment 등)로 결제한다.
 * 시각은 서버 기준(Asia/Seoul) LocalDateTime 문자열. 남은 시간은 expiresAt - serverNow로 센다.
 */

export type GroupStatus = 'OPEN' | 'PAYING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';
export type GroupMemberStatus = 'JOINED' | 'PAID' | 'LEFT' | 'FAILED';

export interface GroupMember {
  nickname: string;
  role: 'LEADER' | 'MEMBER';
  status: GroupMemberStatus;
  seatId: number | null;
  seatName: string | null;
  paid: boolean;
  me: boolean;
}

export interface GroupMySeat {
  reservationId: number;
  seatId: number;
  seatName: string;
  price: number;
  reservationStatus: 'PENDING' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED';
  paymentStatus: string | null;
}

export interface GroupView {
  groupBookingId: number;
  ticketingId: number;
  eventTitle: string;
  inviteCode: string;
  status: GroupStatus;
  maxMembers: number;
  minMembers: number;
  expiresAt: string;
  serverNow: string;
  leader: boolean;
  myStatus: GroupMemberStatus;
  members: GroupMember[];
  mySeat: GroupMySeat | null;
  cancelDeadline: string | null;
  paymentSkipAllowed: boolean;
}

export interface GroupInvitePreview {
  ticketingId: number;
  eventTitle: string;
  leaderNickname: string;
  memberCount: number;
  maxMembers: number;
  status: GroupStatus;
  expiresAt: string;
  serverNow: string;
  joined: boolean;
}

export function createGroupBooking(ticketingId: string) {
  return apiFetch<GroupView>(`/api/ticketing/${encodeURIComponent(ticketingId)}/groups`, { method: 'POST' });
}

/** 이 회차에서 진행 중이거나 마지막으로 참여한 그룹. 없으면 undefined (204) */
export function fetchMyGroupBooking(ticketingId: string, signal?: AbortSignal) {
  return apiFetch<GroupView | undefined>(`/api/ticketing/${encodeURIComponent(ticketingId)}/groups/mine`, { signal });
}

export function fetchGroupBooking(groupId: number, signal?: AbortSignal) {
  return apiFetch<GroupView>(`/api/ticketing/groups/${groupId}`, { signal });
}

export function fetchGroupInvite(inviteCode: string, signal?: AbortSignal) {
  return apiFetch<GroupInvitePreview>(`/api/ticketing/groups/invite/${encodeURIComponent(inviteCode)}`, { signal });
}

export function joinGroupBooking(inviteCode: string) {
  return apiFetch<GroupView>(`/api/ticketing/groups/invite/${encodeURIComponent(inviteCode)}/join`, { method: 'POST' });
}

export function selectGroupSeats(groupId: number, seatIds: number[]) {
  return apiFetch<GroupView>(`/api/ticketing/groups/${groupId}/seats`, {
    method: 'POST', body: JSON.stringify({ seatIds }),
  });
}

export function leaveGroupBooking(groupId: number) {
  return apiFetch<void>(`/api/ticketing/groups/${groupId}/leave`, { method: 'POST' });
}

export function disbandGroupBooking(groupId: number) {
  return apiFetch<GroupView>(`/api/ticketing/groups/${groupId}/disband`, { method: 'POST' });
}

/** 친구에게 보낼 초대 링크. 받은 사람이 열면 티켓팅 페이지에서 바로 참여 화면이 뜬다 */
export function groupInviteUrl(ticketingId: number, inviteCode: string) {
  const url = new URL(window.location.href);
  url.search = '';
  url.hash = '';
  url.searchParams.set('tab', 'ticketing');
  url.searchParams.set('ticketingId', String(ticketingId));
  url.searchParams.set('group', inviteCode);
  return url.toString();
}
