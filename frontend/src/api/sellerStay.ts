import { apiFetch } from './http';

/**
 * [E] 판매처·상품 링크, [B] 숙소 API. 시각은 서버(Asia/Seoul) LocalDateTime 문자열, 날짜는 yyyy-MM-dd.
 * 관계자 API는 /api/partner/**, 관리자 API는 /api/admin/**, 로그인 회원 API는 /api/my/** 이다.
 */

export interface Page<T> {
  content: T[];
  totalCount: number;
  page: number;
  size: number;
  totalPages: number;
}

const json = (body: unknown): RequestInit => ({ body: JSON.stringify(body) });

export const won = (value: number) => `${value.toLocaleString('ko-KR')}원`;
export const dateTime = (value: string | null | undefined) => (value ? value.replace('T', ' ').slice(0, 16) : '-');
/** "2026-12-03" → "12.3" */
export const shortDate = (value: string) => {
  const [, month, day] = value.split('-');
  return `${Number(month)}.${Number(day)}`;
};
export const errorText = (e: unknown) => (e instanceof Error ? e.message : '요청을 처리하지 못했어요.');

/** 서울 기준 오늘 yyyy-MM-dd (화면 기본값용. 판정은 서버가 한다) */
export function seoulToday(offsetDays = 0): string {
  const now = new Date(Date.now() + offsetDays * 86_400_000);
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Seoul' }).format(now);
}

export function addDays(date: string, days: number): string {
  const [y, m, d] = date.split('-').map(Number);
  const next = new Date(Date.UTC(y, m - 1, d + days));
  return next.toISOString().slice(0, 10);
}

// ===================== [E] 판매처 =====================

export interface SellerProfile {
  sellerId: number;
  name: string;
  description: string | null;
  logoUrl: string | null;
  homepageUrl: string | null;
  status: 'ACTIVE' | 'HIDDEN';
  createdAt: string;
}

export interface SellerProfileInput {
  name: string;
  description: string;
  logoUrl: string;
  homepageUrl: string;
}

export interface EventOption {
  eventId: number;
  title: string;
  startDate: string;
  endDate: string;
}

export interface SellerProduct {
  linkId: number;
  title: string;
  imageUrl: string | null;
  price: number | null;
  externalUrl: string;
  status: 'VISIBLE' | 'HIDDEN';
  clickCount: number;
  recentClickCount: number;
  wishCount: number;
  events: EventOption[];
  createdAt: string;
}

export interface SellerProductInput {
  title: string;
  imageUrl: string;
  price: number | null;
  externalUrl: string;
  visible: boolean;
  eventIds: number[];
}

export interface DailyClick {
  statDate: string;
  clickCount: number;
}

export interface PublicProduct {
  linkId: number;
  title: string;
  imageUrl: string | null;
  price: number | null;
  sellerName: string;
  wishCount: number;
  wished: boolean;
}

/** 판매처를 아직 만들지 않았으면 null (서버 204) */
export async function fetchMySeller(): Promise<SellerProfile | null> {
  return (await apiFetch<SellerProfile | undefined>('/api/partner/seller')) ?? null;
}

export function saveMySeller(input: SellerProfileInput) {
  return apiFetch<SellerProfile>('/api/partner/seller', { method: 'PUT', ...json(input) });
}

export function fetchSellerProducts() {
  return apiFetch<SellerProduct[]>('/api/partner/seller/products');
}

export function createSellerProduct(input: SellerProductInput) {
  return apiFetch<SellerProduct>('/api/partner/seller/products', { method: 'POST', ...json(input) });
}

export function updateSellerProduct(linkId: number, input: SellerProductInput) {
  return apiFetch<SellerProduct>(`/api/partner/seller/products/${linkId}`, { method: 'PUT', ...json(input) });
}

export function fetchProductClicks(linkId: number) {
  return apiFetch<DailyClick[]>(`/api/partner/seller/products/${linkId}/clicks`);
}

export function searchLinkableEvents(keyword: string, signal?: AbortSignal) {
  return apiFetch<EventOption[]>(`/api/partner/seller/events?q=${encodeURIComponent(keyword)}`, { signal });
}

export function fetchEventProducts(eventId: number, signal?: AbortSignal) {
  return apiFetch<PublicProduct[]>(`/api/events/${eventId}/products`, { signal });
}

/** 상품 카드 링크. 서버가 클릭을 센 뒤 외부 구매 페이지로 보낸다 */
export const productGoUrl = (linkId: number) => `/api/products/${linkId}/go`;

export function wishProduct(linkId: number) {
  return apiFetch<void>(`/api/my/products/wishes/${linkId}`, { method: 'PUT' });
}

export function unwishProduct(linkId: number) {
  return apiFetch<void>(`/api/my/products/wishes/${linkId}`, { method: 'DELETE' });
}

export function fetchProductWishes(page: number, signal?: AbortSignal) {
  return apiFetch<Page<PublicProduct>>(`/api/my/products/wishes?page=${page}&size=12`, { signal });
}

// ===================== [B] 숙소 =====================

export type StayType = 'HOTEL' | 'MOTEL' | 'GUESTHOUSE' | 'PENSION' | 'ETC';
export type StayStatus = 'DRAFT' | 'PENDING' | 'APPROVED' | 'REJECTED' | 'HIDDEN';
export type StayReservationStatus = 'PENDING' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED';

export const STAY_TYPE_LABEL: Record<StayType, string> = {
  HOTEL: '호텔',
  MOTEL: '모텔',
  GUESTHOUSE: '게스트하우스',
  PENSION: '펜션',
  ETC: '기타',
};

export const STAY_STATUS_LABEL: Record<StayStatus, string> = {
  DRAFT: '작성 중',
  PENDING: '심사 중',
  APPROVED: '공개 중',
  REJECTED: '반려',
  HIDDEN: '숨김',
};

export const RESERVATION_STATUS_LABEL: Record<StayReservationStatus, string> = {
  PENDING: '결제 대기',
  CONFIRMED: '예약 확정',
  CANCELLED: '취소됨',
  EXPIRED: '결제 시간 만료',
};

export interface RoomTypeView {
  roomTypeId: number;
  name: string;
  description: string | null;
  capacity: number;
  basePrice: number;
  roomCount: number;
  status: 'ACTIVE' | 'HIDDEN';
  sortOrder: number;
}

export interface StayDetail {
  stayId: number;
  name: string;
  stayType: StayType;
  description: string | null;
  address: string;
  sidoCode: string | null;
  sigunguCode: string | null;
  lat: number | null;
  lng: number | null;
  phone: string | null;
  checkInTime: string;
  checkOutTime: string;
  status: StayStatus;
  rejectReason: string | null;
  ratingAvg: number | null;
  reviewCount: number;
  version: number;
  imageUrls: string[];
  rooms: RoomTypeView[];
}

export interface StayInput {
  name: string;
  stayType: StayType;
  description: string;
  address: string;
  sidoCode: string | null;
  sigunguCode: string | null;
  lat: number | null;
  lng: number | null;
  phone: string;
  checkInTime: string;
  checkOutTime: string;
  imageUrls: string[];
  version?: number;
}

export interface RoomTypeInput {
  name: string;
  description: string;
  capacity: number;
  basePrice: number;
  roomCount: number;
  visible: boolean;
  sortOrder: number;
}

export interface PartnerStayRow {
  stayId: number;
  name: string;
  stayType: StayType;
  address: string;
  status: StayStatus;
  rejectReason: string | null;
  imageUrl: string | null;
  roomTypeCount: number;
  reviewCount: number;
  ratingAvg: number | null;
  updatedAt: string;
}

export interface InventoryRow {
  stayDate: string;
  totalQty: number;
  soldQty: number;
  price: number;
}

export interface InventoryResult {
  days: number;
  applied: number;
  skipped: number;
}

export interface PartnerReservationRow {
  stayReservationId: number;
  roomTypeName: string | null;
  qty: number | null;
  checkInDate: string;
  checkOutDate: string;
  guestCount: number;
  guestName: string;
  guestPhone: string;
  totalAmount: number;
  status: StayReservationStatus;
  createdAt: string;
}

export function fetchMyStays() {
  return apiFetch<PartnerStayRow[]>('/api/partner/stays');
}

export function fetchPartnerStay(stayId: number) {
  return apiFetch<StayDetail>(`/api/partner/stays/${stayId}`);
}

export function createStay(input: StayInput) {
  return apiFetch<StayDetail>('/api/partner/stays', { method: 'POST', ...json(input) });
}

export function updateStay(stayId: number, input: StayInput) {
  return apiFetch<StayDetail>(`/api/partner/stays/${stayId}`, { method: 'PUT', ...json(input) });
}

export function submitStay(stayId: number) {
  return apiFetch<StayDetail>(`/api/partner/stays/${stayId}/submit`, { method: 'POST' });
}

export function createRoomType(stayId: number, input: RoomTypeInput) {
  return apiFetch<RoomTypeView>(`/api/partner/stays/${stayId}/rooms`, { method: 'POST', ...json(input) });
}

export function updateRoomType(stayId: number, roomTypeId: number, input: RoomTypeInput) {
  return apiFetch<RoomTypeView>(`/api/partner/stays/${stayId}/rooms/${roomTypeId}`, { method: 'PUT', ...json(input) });
}

export function fetchInventory(stayId: number, roomTypeId: number, from: string, to: string) {
  return apiFetch<InventoryRow[]>(`/api/partner/stays/${stayId}/rooms/${roomTypeId}/inventory?from=${from}&to=${to}`);
}

export function openInventory(stayId: number, roomTypeId: number,
  input: { from: string; to: string; totalQty: number | null; price: number | null }) {
  return apiFetch<InventoryResult>(`/api/partner/stays/${stayId}/rooms/${roomTypeId}/inventory`, { method: 'PUT', ...json(input) });
}

export function fetchStayReservations(stayId: number, page: number) {
  return apiFetch<Page<PartnerReservationRow>>(`/api/partner/stays/${stayId}/reservations?page=${page}&size=10`);
}

// ----- 관리자 심사 -----

export interface AdminStayRow {
  stayId: number;
  name: string;
  stayType: StayType;
  address: string;
  ownerNickname: string;
  status: StayStatus;
  rejectReason: string | null;
  roomTypeCount: number;
  createdAt: string;
  updatedAt: string;
}

export function fetchAdminStays(status: StayStatus, page: number, signal?: AbortSignal) {
  return apiFetch<Page<AdminStayRow>>(`/api/admin/stays?status=${status}&page=${page}&size=20`, { signal });
}

export function adminStayAction(stayId: number, action: 'approve' | 'reject' | 'hide', reason?: string) {
  return apiFetch<void>(`/api/admin/stays/${stayId}/${action}`, {
    method: 'POST',
    ...(action === 'approve' ? {} : json({ reason })),
  });
}

// ----- 공개: 근처 숙소·상세·빈방·리뷰 -----

export interface NearbyStay {
  stayId: number;
  name: string;
  stayType: StayType;
  address: string;
  imageUrl: string | null;
  ratingAvg: number | null;
  reviewCount: number;
  minPrice: number | null;
  distanceKm: number | null;
}

export interface NearbyResponse {
  eventId: number;
  basis: 'DISTANCE' | 'REGION' | 'NONE';
  radiusKm: number;
  stays: NearbyStay[];
}

export interface RoomAvailability {
  roomTypeId: number;
  name: string;
  description: string | null;
  capacity: number;
  basePrice: number;
  available: number;
  totalPrice: number;
  bookable: boolean;
}

export interface AvailabilityResponse {
  stayId: number;
  checkIn: string;
  checkOut: string;
  nights: number;
  rooms: RoomAvailability[];
}

export interface StayReview {
  stayReviewId: number;
  nickname: string;
  rating: number;
  content: string;
  createdAt: string;
}

export interface RegionOption {
  regionCode: string;
  name: string;
}

/** parent가 없으면 시·도, 있으면 그 시·도의 시·군·구 */
export function fetchStayRegions(parent?: string | null) {
  return apiFetch<RegionOption[]>(`/api/stays/regions${parent ? `?parent=${encodeURIComponent(parent)}` : ''}`);
}

export function fetchNearbyStays(eventId: number, signal?: AbortSignal) {
  return apiFetch<NearbyResponse>(`/api/events/${eventId}/stays`, { signal });
}

export function fetchStay(stayId: number, signal?: AbortSignal) {
  return apiFetch<StayDetail>(`/api/stays/${stayId}`, { signal });
}

export function fetchAvailability(stayId: number, checkIn: string, checkOut: string, signal?: AbortSignal) {
  return apiFetch<AvailabilityResponse>(`/api/stays/${stayId}/availability?checkIn=${checkIn}&checkOut=${checkOut}`, { signal });
}

export function fetchStayReviews(stayId: number, page: number, signal?: AbortSignal) {
  return apiFetch<Page<StayReview>>(`/api/stays/${stayId}/reviews?page=${page}&size=5`, { signal });
}

// ----- 로그인 회원: 예약·결제·취소·리뷰 -----

export interface ReserveInput {
  stayId: number;
  roomTypeId: number;
  qty: number;
  checkIn: string;
  checkOut: string;
  guestCount: number;
  guestName: string;
  guestPhone: string;
  eventId: number | null;
}

export interface ReservationResult {
  stayReservationId: number;
  status: StayReservationStatus;
  totalAmount: number;
  expiresAt: string | null;
  serverNow: string;
}

export interface MyStayReservation {
  stayReservationId: number;
  stayId: number;
  stayName: string;
  imageUrl: string | null;
  roomTypeName: string | null;
  qty: number;
  checkInDate: string;
  checkOutDate: string;
  nights: number;
  guestCount: number;
  guestName: string;
  totalAmount: number;
  status: StayReservationStatus;
  expiresAt: string | null;
  createdAt: string;
  canPay: boolean;
  canCancel: boolean;
  canReview: boolean;
  reviewed: boolean;
  eventId: number | null;
}

export function reserveStay(input: ReserveInput) {
  return apiFetch<ReservationResult>('/api/my/stays/reservations', { method: 'POST', ...json(input) });
}

/** 테스트 결제 확정 (결제 서버 연동 전) */
export function payStayReservation(id: number) {
  return apiFetch<ReservationResult>(`/api/my/stays/reservations/${id}/pay`, { method: 'POST' });
}

export function cancelStayReservation(id: number) {
  return apiFetch<ReservationResult>(`/api/my/stays/reservations/${id}/cancel`, { method: 'POST' });
}

export function reviewStayReservation(id: number, rating: number, content: string) {
  return apiFetch<void>(`/api/my/stays/reservations/${id}/review`, { method: 'POST', ...json({ rating, content }) });
}

export function fetchMyStayReservations(page: number, signal?: AbortSignal) {
  return apiFetch<Page<MyStayReservation>>(`/api/my/stays/reservations?page=${page}&size=10`, { signal });
}

/** 서버 시각 기준 남은 초. 브라우저 시계가 틀려도 serverNow와의 차이로 센다 (공통 규칙 1) */
export function secondsLeft(expiresAt: string, serverNow: string, receivedAt: number): number {
  const parse = (value: string) => Date.parse(value.length <= 19 ? `${value}+09:00` : value);
  const remainingMs = parse(expiresAt) - parse(serverNow) - (Date.now() - receivedAt);
  return Math.max(0, Math.floor(remainingMs / 1000));
}
