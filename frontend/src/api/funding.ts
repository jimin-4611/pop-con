import type { Page } from './admin';
import { apiFetch } from './http';

/**
 * [F] 펀딩 API. 공개 조회는 /api/fundings/**, 후원·찜·댓글은 /api/my/** (로그인),
 * 관계자 관리는 /api/partner/fundings, 관리자 심사는 /api/admin/fundings.
 * 금액은 서버가 리워드 가격 × 수량으로 다시 계산한다 (화면 금액을 보내지 않는다).
 */

export type { Page };

/** 화면 표시 단계. OPEN은 UPCOMING / ONGOING / CLOSING(마감, 정산 대기)으로 나뉜다 */
export type FundingPhase = 'UPCOMING' | 'ONGOING' | 'CLOSING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED'
  | 'DRAFT' | 'PENDING' | 'REJECTED';
export type FundingStatus = 'DRAFT' | 'PENDING' | 'OPEN' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED' | 'REJECTED';
export type PledgeStatus = 'PENDING' | 'PLEDGED' | 'EXPIRED' | 'CANCELLED' | 'REFUNDED';
export type FundingListState = 'ALL' | 'ONGOING' | 'UPCOMING' | 'CLOSED';
export type FundingSort = 'ENDING' | 'LATEST' | 'POPULAR';

export interface FundingType { typeCode: string; name: string; description: string | null }

export interface FundingCard {
  fundingId: number;
  typeCode: string;
  typeName: string;
  title: string;
  summary: string | null;
  imageUrl: string | null;
  goalAmount: number;
  pledgedAmount: number;
  backerCount: number;
  wishCount: number;
  startsAt: string;
  endsAt: string;
  status: FundingStatus;
  phase: FundingPhase;
  eventId: number | null;
  eventTitle: string | null;
  creatorNickname: string;
}

export interface FundingReward {
  rewardId: number; name: string; description: string | null; price: number;
  totalQty: number; soldQty: number; maxPerMember: number;
}

export interface FundingBus {
  busId: number; routeName: string; departurePlace: string; departureAt: string; returnAt: string | null;
  totalSeats: number; soldSeats: number; minPassengers: number; status: 'OPEN' | 'CONFIRMED' | 'CANCELLED';
}

export interface FundingAd {
  adPlace: string; adStartsOn: string; adEndsOn: string; designUrl: string | null;
  status: 'PLANNED' | 'RUNNING' | 'DONE' | 'CANCELLED';
}

export interface FundingDetail {
  funding: FundingCard;
  description: string | null;
  rewards: FundingReward[];
  buses: FundingBus[];
  ad: FundingAd | null;
  wished: boolean;
  mine: boolean;
  serverNow: string;
}

export interface FundingPost {
  postId: number; postType: 'NOTICE' | 'COMMENT'; authorNickname: string; content: string; createdAt: string;
  mine: boolean;
}

export interface PledgeView {
  pledgeId: number;
  fundingId: number;
  fundingTitle: string;
  imageUrl: string | null;
  fundingPhase: FundingPhase;
  fundingEndsAt: string;
  rewardName: string;
  busRouteName: string | null;
  qty: number;
  amount: number;
  status: PledgeStatus;
  holdExpiresAt: string | null;
  pledgedAt: string | null;
  createdAt: string;
  cancelledAt: string | null;
  /** 응답을 만든 서버 시각. holdExpiresAt과의 차이로 결제 남은 시간을 센다 */
  serverNow: string;
}

// ---------- 관계자 ----------

export interface RewardForm { name: string; description: string | null; price: number; totalQty: number; maxPerMember: number }
export interface BusForm {
  routeName: string; departurePlace: string; departureAt: string | null; returnAt: string | null;
  totalSeats: number; minPassengers: number;
}
export interface AdForm { adPlace: string; adStartsOn: string | null; adEndsOn: string | null; designUrl: string | null }

export interface FundingForm {
  typeCode: string;
  eventId: number | null;
  title: string;
  summary: string | null;
  description: string | null;
  imageUrl: string | null;
  goalAmount: number;
  startsAt: string | null;
  endsAt: string | null;
  rewards: RewardForm[];
  buses: BusForm[];
  ad: AdForm | null;
  version: number | null;
}

export interface PartnerFundingRow {
  fundingId: number; typeCode: string; typeName: string; title: string; status: FundingStatus; phase: FundingPhase;
  goalAmount: number; pledgedAmount: number; backerCount: number; startsAt: string; endsAt: string;
  rejectReason: string | null; createdAt: string;
}

export interface FundingEditView {
  fundingId: number; typeCode: string; eventId: number | null; eventTitle: string | null; title: string;
  summary: string | null; description: string | null; imageUrl: string | null; goalAmount: number;
  pledgedAmount: number; backerCount: number; startsAt: string; endsAt: string; status: FundingStatus;
  phase: FundingPhase; rejectReason: string | null; version: number; creatorNickname: string;
  rewards: FundingReward[]; buses: FundingBus[]; ad: FundingAd | null;
}

export interface SavedFunding { fundingId: number; version: number; status: FundingStatus }

export interface BackerRow {
  pledgeId: number; nickname: string; rewardName: string; busRouteName: string | null; qty: number; amount: number;
  status: PledgeStatus; pledgedAt: string | null; createdAt: string;
}

export interface AdminFundingRow {
  fundingId: number; typeName: string; title: string; summary: string | null; creatorNickname: string;
  eventTitle: string | null; goalAmount: number; startsAt: string; endsAt: string; status: FundingStatus;
  rejectReason: string | null; createdAt: string; rewardCount: number; busCount: number;
}

// ---------- 공개 조회 ----------

export function fetchFundingTypes(signal?: AbortSignal) {
  return apiFetch<FundingType[]>('/api/funding-types', { signal });
}

export function fetchFundings(params: {
  state?: FundingListState; sort?: FundingSort; typeCode?: string; eventId?: number; page?: number; size?: number;
}, signal?: AbortSignal) {
  const query = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== '') query.set(key, String(value));
  });
  return apiFetch<Page<FundingCard>>(`/api/fundings?${query}`, { signal });
}

export function fetchFunding(fundingId: number, signal?: AbortSignal) {
  return apiFetch<FundingDetail>(`/api/fundings/${fundingId}`, { signal });
}

export function fetchFundingPosts(fundingId: number, type: 'NOTICE' | 'COMMENT', page: number, signal?: AbortSignal) {
  return apiFetch<Page<FundingPost>>(`/api/fundings/${fundingId}/posts?${new URLSearchParams({ type, page: String(page), size: '10' })}`, { signal });
}

// ---------- 후원·찜·댓글 (로그인) ----------

export function createPledge(fundingId: number, rewardId: number, busId: number | null, qty: number) {
  return apiFetch<PledgeView>(`/api/my/fundings/${fundingId}/pledges`, {
    method: 'POST', body: JSON.stringify({ rewardId, busId, qty }),
  });
}

export function cancelPledge(pledgeId: number) {
  return apiFetch<PledgeView>(`/api/my/funding-pledges/${pledgeId}/cancel`, { method: 'POST' });
}

export function fetchMyPledges(page: number, signal?: AbortSignal) {
  return apiFetch<Page<PledgeView>>(`/api/my/funding-pledges?page=${page}&size=10`, { signal });
}

export function fetchMyFundingWishes(page: number, signal?: AbortSignal) {
  return apiFetch<Page<FundingCard>>(`/api/my/funding-wishes?page=${page}&size=12`, { signal });
}

export function setFundingWish(fundingId: number, wished: boolean) {
  return apiFetch<{ wished: boolean }>(`/api/my/funding-wishes/${fundingId}`, { method: wished ? 'PUT' : 'DELETE' });
}

export function postFundingComment(fundingId: number, content: string) {
  return apiFetch<void>(`/api/my/fundings/${fundingId}/comments`, { method: 'POST', body: JSON.stringify({ content }) });
}

export function deleteFundingPost(postId: number) {
  return apiFetch<void>(`/api/my/funding-posts/${postId}`, { method: 'DELETE' });
}

// ---------- 관계자 ----------

const partnerBase = '/api/partner/fundings';

export function fetchPartnerFundings(page: number, signal?: AbortSignal) {
  return apiFetch<Page<PartnerFundingRow>>(`${partnerBase}?page=${page}&size=10`, { signal });
}

export function fetchPartnerFunding(fundingId: number, signal?: AbortSignal) {
  return apiFetch<FundingEditView>(`${partnerBase}/${fundingId}`, { signal });
}

export function savePartnerFunding(fundingId: number | null, form: FundingForm) {
  return apiFetch<SavedFunding>(fundingId === null ? partnerBase : `${partnerBase}/${fundingId}`, {
    method: fundingId === null ? 'POST' : 'PUT', body: JSON.stringify(form),
  });
}

export function submitPartnerFunding(fundingId: number, version: number) {
  return apiFetch<SavedFunding>(`${partnerBase}/${fundingId}/submit`, { method: 'POST', body: JSON.stringify({ version }) });
}

export function cancelPartnerFunding(fundingId: number) {
  return apiFetch<SavedFunding>(`${partnerBase}/${fundingId}/cancel`, { method: 'POST' });
}

export function postFundingNotice(fundingId: number, content: string) {
  return apiFetch<void>(`${partnerBase}/${fundingId}/notices`, { method: 'POST', body: JSON.stringify({ content }) });
}

export function fetchFundingBackers(fundingId: number, page: number, signal?: AbortSignal) {
  return apiFetch<Page<BackerRow>>(`${partnerBase}/${fundingId}/backers?page=${page}&size=10`, { signal });
}

// ---------- 관리자 ----------

export function fetchAdminFundings(status: string, page: number, signal?: AbortSignal) {
  return apiFetch<Page<AdminFundingRow>>(`/api/admin/fundings?${new URLSearchParams({ status, page: String(page) })}`, { signal });
}

export function fetchAdminFunding(fundingId: number, signal?: AbortSignal) {
  return apiFetch<FundingEditView>(`/api/admin/fundings/${fundingId}`, { signal });
}

export function approveFunding(fundingId: number) {
  return apiFetch<void>(`/api/admin/fundings/${fundingId}/approve`, { method: 'POST' });
}

export function rejectFunding(fundingId: number, reason: string) {
  return apiFetch<void>(`/api/admin/fundings/${fundingId}/reject`, { method: 'POST', body: JSON.stringify({ reason }) });
}

// ---------- 표시 ----------

/** 서버 LocalDateTime은 한국 시간이다. 시간대 표시가 없으면 +09:00으로 읽는다 */
export function parseServerTime(value: string): number {
  return Date.parse(/(Z|[+-]\d\d:?\d\d)$/.test(value) ? value : `${value}+09:00`);
}

/**
 * 펀딩 화면의 날짜는 한 가지 모양으로 쓴다: "12월 10일 (목)" / "12월 10일 (목) 04:21".
 * 올해가 아니면 앞에 연도를 붙인다 ("2027년 1월 5일 (화)"). 시각은 한국 시간 기준
 */
const yearFormat = new Intl.DateTimeFormat('ko-KR', { year: 'numeric', timeZone: 'Asia/Seoul' });
const fundingFormats = new Map<string, Intl.DateTimeFormat>();

function fundingFormat(value: string, withTime: boolean): string {
  // 날짜만 온 값(LocalDate, 예: 2026-12-02)은 그날 0시로 읽는다
  const date = new Date(parseServerTime(/^\d{4}-\d{2}-\d{2}$/.test(value) ? `${value}T00:00:00` : value));
  if (Number.isNaN(date.getTime())) return '-';
  const withYear = yearFormat.format(date) !== yearFormat.format(new Date());
  const key = `${withYear}-${withTime}`;
  let format = fundingFormats.get(key);
  if (!format) {
    const options: Intl.DateTimeFormatOptions = { month: 'long', day: 'numeric', weekday: 'short', timeZone: 'Asia/Seoul' };
    if (withYear) options.year = 'numeric';
    if (withTime) Object.assign(options, { hour: '2-digit', minute: '2-digit', hour12: false });
    format = new Intl.DateTimeFormat('ko-KR', options);
    fundingFormats.set(key, format);
  }
  return format.format(date);
}

export const fundingTime = (value: string | null) => (value ? fundingFormat(value, true) : '-');
export const fundingDate = (value: string | null) => (value ? fundingFormat(value, false) : '-');
/** 모집 기간처럼 시각이 있는 기간: 양쪽 모두 같은 모양 */
export const fundingPeriod = (start: string | null, end: string | null) => `${fundingTime(start)} ~ ${fundingTime(end)}`;
export const won = (value: number) => `${value.toLocaleString('ko-KR')}원`;

export function fundingPercent(pledged: number, goal: number) {
  return goal > 0 ? Math.floor((pledged / goal) * 100) : 0;
}

export const PHASE_LABEL: Record<FundingPhase, { label: string; tone: string }> = {
  UPCOMING: { label: '오픈 예정', tone: 'bg-sky-100 text-sky-900 border-sky-300' },
  ONGOING: { label: '모집 중', tone: 'bg-amber-100 text-amber-950 border-amber-400' },
  CLOSING: { label: '마감 · 정산 중', tone: 'bg-stone-100 text-stone-700 border-stone-300' },
  SUCCEEDED: { label: '펀딩 성공', tone: 'bg-emerald-100 text-emerald-900 border-emerald-300' },
  FAILED: { label: '목표 미달', tone: 'bg-stone-100 text-stone-600 border-stone-300' },
  CANCELLED: { label: '취소됨', tone: 'bg-stone-100 text-stone-600 border-stone-300' },
  DRAFT: { label: '작성 중', tone: 'bg-white text-stone-700 border-stone-300' },
  PENDING: { label: '심사 중', tone: 'bg-purple-100 text-purple-900 border-purple-300' },
  REJECTED: { label: '반려', tone: 'bg-rose-100 text-rose-900 border-rose-300' },
};

export const PLEDGE_LABEL: Record<PledgeStatus, { label: string; tone: string }> = {
  PENDING: { label: '결제 대기', tone: 'bg-amber-100 text-amber-950' },
  PLEDGED: { label: '후원 완료', tone: 'bg-emerald-100 text-emerald-900' },
  EXPIRED: { label: '결제 시간 지남', tone: 'bg-stone-100 text-stone-600' },
  CANCELLED: { label: '취소함', tone: 'bg-stone-100 text-stone-600' },
  REFUNDED: { label: '환불', tone: 'bg-sky-100 text-sky-900' },
};

/** 마감까지 남은 날 (D-n / 오늘 마감) */
export function dDay(endsAt: string, now: number) {
  const left = parseServerTime(endsAt) - now;
  if (left <= 0) return '마감';
  const days = Math.floor(left / 86_400_000);
  return days === 0 ? '오늘 마감' : `D-${days}`;
}
