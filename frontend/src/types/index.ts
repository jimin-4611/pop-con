export type EventCategory = 
  | 'all' 
  | 'performance' // 공연 (뮤지컬, 콘서트, 연극)
  | 'movie'       // 영화 (독립영화, GV, 기획전)
  | 'exhibition'  // 전시 (미디어아트, 미술, 사진전)
  | 'popup'       // 팝업스토어 (브랜드, 캐릭터 팝업)
  | 'collab_cafe' // 콜라보카페 (애니, 게임 테마 카페)
  | 'festival';   // 축제 (페스티벌, 야외 축제)

/**
 * 행사 한 건. 서버(/api/events) 데이터를 화면용으로 바꾼 모양 (api/events.ts의 toCultureEvent).
 * 수집 데이터에 없는 항목은 optional이고, 값이 없으면 화면에서 그 항목을 숨긴다.
 */
export interface CultureEvent {
  id: number;
  ranking?: number;
  title: string;
  category: EventCategory;
  categoryName: string;
  /** 장르 (예: 뮤지컬, 무용). 없으면 숨김 */
  genreName?: string;
  /** 시·군·구 (없으면 시·도, 둘 다 없으면 빈 문자열) */
  location: string;
  /** 장소 이름 (없으면 빈 문자열) */
  spot: string;
  /** 장소 도로명 주소. 없으면 undefined */
  venueAddress?: string;
  /** 장소 위도·경도 (venue.lat/lng). 좌표가 없는 장소는 둘 다 undefined */
  lat?: number;
  lng?: number;
  /** 표시용 기간 "2026.11.14 - 2026.11.28" */
  date: string;
  /** yyyy-MM-dd */
  startDate: string;
  endDate: string;
  /** 가격 표시. 수집 데이터에 가격이 없으면 undefined (숨김) */
  price?: string;
  priceNum?: number;
  /** 서버 날짜 기준 상태: D-n / 진행 중 / 마감 D-n / 오늘 마감 */
  dDay: string;
  dDayBg: string;
  dDayText: string;
  badge?: string;
  badgeBg?: string;
  badgeText?: string;
  desc?: string;
  /** 포스터. 없으면 카테고리 색 대체 화면 */
  imageUrl?: string;
  waitingCount?: number;
  /** info = 외부 예매처 안내(수집 행사), seat = 지정석, slot = 입장권 */
  bookingType: 'seat' | 'slot' | 'raffle' | 'free' | 'info';
  likes: string;
  viewCount: string;
  tags: string[];
  cast?: string;
  runningTime?: string;
  hasSeating?: boolean;
  isTicketingImminent?: boolean;
  ticketingTime?: string;
  openCountdownSeconds?: number;
}

/** 홈 상단 회전 배너 한 장 (인기 행사로 만든다) */
export interface HeroBannerItem {
  id: number;
  category: 'performance' | 'movie' | 'exhibition' | 'popup' | 'collab_cafe' | 'festival';
  tag: string;
  title: string;
  spot: string;
  period: string;
  dDay: string;
  imageUrl?: string;
}

/** 로그인한 회원 (/api/auth/me) */
export interface CurrentUser {
  memberId: number;
  loginId: string;
  name: string;
  nickname: string;
  email: string;
  role: 'user' | 'organizer' | 'admin';
  emailVerified: boolean;
  suspended: boolean;
}

export type SeatGrade = 'vip' | 'r' | 's' | 'empty';

export type UserStatus = 'active' | 'suspended' | 'banned' | 'pending';
export type UserRole = 'user' | 'organizer' | 'admin';

export interface AdminMember {
  id: string;
  name: string;
  nickname: string;
  email: string;
  phone: string;
  role: UserRole;
  status: UserStatus;
  suspensionUntil?: string;
  banReason?: string;
  warningCount: number;
  createdAt: string;
  lastLoginAt: string;
  lastLoginIp: string;
  totalBookings: number;
  totalSpent: number;
  points: number;
  passVerified: boolean;
  memo?: string;
  recentActionLog?: { date: string; action: string; adminName: string }[];
}

export interface SeatInfo {
  id: string;
  row: string;
  col: number;
  grade: SeatGrade;
  price: number;
  selectedBy?: 'host' | 'guest' | null;
  isSold?: boolean;
}

export interface PopCourse {
  title: string;
  region: string;
  totalTime: string;
  spots: {
    step: number;
    title: string;
    category: string;
    sub: string;
    image: string;
  }[];
}

export interface WrappedRecipe {
  userName: string;
  title: string;
  totalVisits: number;
  topPercent: number;
  savedEarlyBird: number;
  stampsCollected: number;
  topHotspots: { name: string; percent: number }[];
  tasteComposition: { name: string; percent: number; color: string }[];
}

export interface SpecScreenItem {
  part: string;
  no: string;
  name: string;
  url: string;
  role: string;
  kind: 'core' | 'ext' | 'mix' | 'add';
  feats: [string, string][];
  note?: string;
}
