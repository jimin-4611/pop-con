import React, { useState, useRef, useEffect } from 'react';
import { 
  Search, 
  Compass, 
  Calendar, 
  MapPin, 
  Ticket, 
  Trophy, 
  Clock, 
  Heart, 
  Bell, 
  User, 
  ChevronDown, 
  ChevronRight,
  LogOut,
  Settings,
  X,
  Sparkles,
  Shield,
  ExternalLink,
  Menu,
  UserCog,
  HandCoins,
  BedDouble
} from 'lucide-react';
import { PopcornLogo } from './PopcornLogo';
import { HEADER_ICON_BUTTON, NotificationBell } from './NotificationBell';
import { FEATURES } from '../featureFlags';

export type MainNavTab = 'explore' | 'calendar' | 'map' | 'ticketing' | 'general-booking' | 'event-registration' | 'gatherings' | 'ticketbook' | 'taste' | 'waitlist' | 'wishlist' | 'search' | 'aisearch' | 'admin' | 'partner' | 'my-tickets' | 'checkin'
  // [M-05] 내 정보
  | 'my'
  // [F] 펀딩 목록·상세, 내 펀딩 후원
  | 'funding' | 'my-fundings'
  // [B-04][E-04] 내 숙소 예약 · 찜한 상품
  | 'my-stays';

// [N-01] 알림 링크(/popspot/?tab=...)로 옮겨 갈 수 있는 탭
const NOTIFICATION_TABS: readonly MainNavTab[] = ['explore', 'calendar', 'map', 'ticketing', 'general-booking', 'gatherings', 'ticketbook', 'taste', 'waitlist', 'wishlist', 'partner', 'my-tickets', 'admin', 'funding', 'my-fundings', 'my-stays'];

interface NavbarProps {
  activeTab: MainNavTab;
  setActiveTab: (tab: MainNavTab) => void;
  searchQuery: string;
  setSearchQuery: (query: string) => void;
  wishlistCount: number;
  currentUser: { name: string; email: string; role: 'user' | 'organizer' | 'admin' } | null;
  onOpenAuth: (mode?: 'login' | 'signup') => void;
  onLogout: () => void;
  onOpenOrganizerStudio: () => void;
  onOpenTicketPocket: () => void;
  onOpenSpecDrawer?: () => void;
  onSelectEventById: (id: number) => void;
  /** [R-02] 내 관심사 설정 창 */
  onOpenPreferences?: () => void;
  /** [N-01] 알림 링크 중 상세 화면(티켓팅 회차·펀딩)으로 가는 링크를 열었으면 true */
  onOpenLink?: (params: URLSearchParams) => boolean;
}

export const Navbar: React.FC<NavbarProps> = ({
  activeTab,
  setActiveTab,
  searchQuery,
  setSearchQuery,
  wishlistCount,
  currentUser,
  onOpenAuth,
  onLogout,
  onOpenOrganizerStudio,
  onOpenTicketPocket,
  onSelectEventById,
  onOpenPreferences,
  onOpenLink,
}) => {
  const [isMegaMenuOpen, setIsMegaMenuOpen] = useState(false);
  const hoverTimeoutRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const [userMenuOpen, setUserMenuOpen] = useState(false);

  const userMenuRef = useRef<HTMLDivElement>(null);
  const navContainerRef = useRef<HTMLDivElement>(null);

  // Mouse hover handlers for mega-menu expansion
  const handleMouseEnter = () => {
    if (hoverTimeoutRef.current) clearTimeout(hoverTimeoutRef.current);
    setIsMegaMenuOpen(true);
  };

  const handleMouseLeave = () => {
    hoverTimeoutRef.current = setTimeout(() => {
      setIsMegaMenuOpen(false);
    }, 180);
  };

  const handleNavigate = (tab: MainNavTab) => {
    setActiveTab(tab);
    setIsMegaMenuOpen(false);
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  // Global hotkey Ctrl+K / Cmd+K to navigate to search screen
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key === 'k') {
        e.preventDefault();
        handleNavigate('search');
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, []);

  useEffect(() => {
    const handleClickOutside = (e: MouseEvent) => {
      if (userMenuRef.current && !userMenuRef.current.contains(e.target as Node)) {
        setUserMenuOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  return (
    <div
      ref={navContainerRef}
      className="sticky top-0 z-40 bg-white border-b-2 border-stone-900 select-none"
      onMouseLeave={handleMouseLeave}
    >
      {/* 1. Main Clean Top Bar */}
      <header className="px-4 max-[380px]:px-3 lg:px-8 py-3 bg-white relative z-30">
        <div className="max-w-6xl mx-auto flex items-center justify-between xl:justify-center gap-3 max-[380px]:gap-2 sm:gap-6 xl:gap-8">
          
          {/* Left: Brand Logo & Interactive Top Navigation (글자 줄바꿈 방지: whitespace-nowrap) */}
          <div className="flex items-center gap-4 sm:gap-7 xl:gap-8 min-w-0 flex-shrink-0">
            <button
              type="button"
              onClick={() => handleNavigate('explore')}
              className="cursor-pointer flex-shrink-0 group flex items-center"
              title="팝콘 홈으로 이동"
              aria-label="팝콘 홈으로 이동"
            >
              <PopcornLogo size="md" />
            </button>

            {/* Top Primary Navigation Links with Expand Trigger on Hover (항상 한 줄 고정) */}
            <nav 
              onMouseEnter={handleMouseEnter}
              className="hidden xl:flex items-center gap-2 whitespace-nowrap flex-shrink-0 text-sm font-bold"
            >
              <button
                onClick={() => handleNavigate('calendar')}
                className={`px-3 py-1.5 rounded-xl transition-all flex items-center gap-1 cursor-pointer whitespace-nowrap flex-shrink-0 ${
                  activeTab === 'calendar'
                    ? 'bg-stone-900 text-white'
                    : 'text-stone-700 hover:text-stone-950 hover:bg-stone-100'
                }`}
              >
                <span className="whitespace-nowrap">일정 캘린더</span>
              </button>

              <button
                onClick={() => handleNavigate('map')}
                className={`px-3 py-1.5 rounded-xl transition-all flex items-center gap-1 cursor-pointer whitespace-nowrap flex-shrink-0 ${
                  activeTab === 'map'
                    ? 'bg-stone-900 text-white'
                    : 'text-stone-700 hover:text-stone-950 hover:bg-stone-100'
                }`}
              >
                <span className="whitespace-nowrap">지도 탐색</span>
              </button>

              <button
                type="button"
                onClick={() => handleNavigate('ticketing')}
                aria-current={activeTab === 'ticketing' ? 'page' : undefined}
                className={`px-3 py-1.5 rounded-xl transition-all flex items-center gap-1 cursor-pointer whitespace-nowrap flex-shrink-0 ${
                  activeTab === 'ticketing' ? 'bg-stone-900 text-white' : 'text-stone-700 hover:text-stone-950 hover:bg-stone-100'
                }`}
              >
                <span className="whitespace-nowrap">티켓팅</span>
              </button>

              {/* [F] 팬 펀딩 */}
              <button
                type="button"
                onClick={() => handleNavigate('funding')}
                aria-current={activeTab === 'funding' ? 'page' : undefined}
                className={`px-3 py-1.5 rounded-xl transition-all flex items-center gap-1 cursor-pointer whitespace-nowrap flex-shrink-0 ${
                  activeTab === 'funding' ? 'bg-stone-900 text-white' : 'text-stone-700 hover:text-stone-950 hover:bg-stone-100'
                }`}
              >
                <span className="whitespace-nowrap">펀딩</span>
              </button>
            </nav>
          </div>

          {/* Right: Search Button (검색 버튼을 누르면 검색창으로 전환) + 찜 + 알림 + 내 티켓 + 프로필 */}
          <div className="flex items-center gap-1.5 max-[380px]:gap-1 sm:gap-3 flex-shrink-0">
            <button type="button"
              onClick={() => setIsMegaMenuOpen((open) => !open)}
              aria-expanded={isMegaMenuOpen}
              aria-haspopup="true"
              className="hidden md:inline-flex xl:hidden cursor-pointer items-center gap-1 rounded-xl px-2 py-2 text-xs font-bold">
              전체 서비스 <ChevronDown className="size-3.5" />
            </button>
            
            {/* 돋보기 버튼만 제공 (클릭 시 중앙 화면이 검색창으로 전환) */}
            <button
              onClick={() => handleNavigate('search')}
              className={`${HEADER_ICON_BUTTON} ${
                activeTab === 'search'
                  ? 'bg-stone-900 text-white border-stone-900'
                  : 'bg-white border-stone-300 hover:border-stone-900 text-stone-700 hover:bg-stone-50'
              }`}
              aria-label="통합 검색"
              title="통합 검색으로 이동"
            >
              <Search className="w-4 h-4 text-current" />
            </button>

            {/* Wishlist Button */}
            <button
              onClick={() => handleNavigate('wishlist')}
              className={`max-sm:hidden ${HEADER_ICON_BUTTON} ${
                activeTab === 'wishlist'
                  ? 'bg-rose-50 border-rose-300 text-rose-700'
                  : 'bg-white border-stone-300 hover:border-stone-900 text-stone-700 hover:bg-stone-50'
              }`}
              aria-label="찜목록"
              title="찜목록"
            >
              <Heart className={`w-4 h-4 ${wishlistCount > 0 ? 'text-rose-500 fill-rose-500' : 'text-stone-400'}`} />
            </button>

            {/* [N-01][N-05] 알림 종: 알림함 드롭다운 + 안 읽은 수 배지 (SSE) */}
            <NotificationBell
              signedIn={Boolean(currentUser)}
              onLogin={() => onOpenAuth('login')}
              onNavigateLink={(params) => {
                if (onOpenLink?.(params)) return true;
                // 탭 말고 다른 값이 든 링크는 페이지를 새로 열어 App이 주소 전체를 읽게 한다
                if ([...params.keys()].some((key) => key !== 'tab')) return false;
                const target = NOTIFICATION_TABS.find((t) => t === params.get('tab'));
                if (!target) return false;
                handleNavigate(target);
                return true;
              }}
            />

            {/* My Ticket Button */}
            <button
              onClick={onOpenTicketPocket}
              className="hidden sm:flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-stone-900 hover:bg-stone-800 text-white text-xs font-bold transition-all cursor-pointer whitespace-nowrap"
              title="모바일 QR 티켓 지갑 열기"
              aria-label="내 티켓"
            >
              <Ticket className="w-3.5 h-3.5 text-amber-300" aria-hidden="true" />
              <span className="hidden lg:inline">내 티켓</span>
            </button>

            {/* User Profile / Auth Action Buttons */}
            {!currentUser ? (
              <div className="flex items-center gap-1.5 flex-shrink-0">
                <button
                  onClick={() => onOpenAuth('login')}
                  className="px-2.5 max-[380px]:px-1.5 sm:px-3 py-1.5 rounded-xl text-stone-700 hover:text-stone-950 hover:bg-stone-100 text-xs font-bold transition-all cursor-pointer whitespace-nowrap"
                >
                  로그인
                </button>
              </div>
            ) : (
              <div ref={userMenuRef} className="relative flex-shrink-0">
                <button
                  type="button"
                  onClick={() => setUserMenuOpen(!userMenuOpen)}
                  aria-haspopup="menu"
                  aria-expanded={userMenuOpen}
                  aria-label={`${currentUser.name} 님 메뉴`}
                  className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl bg-stone-100 hover:bg-stone-200 border border-stone-300 text-stone-800 text-xs font-bold transition-all cursor-pointer whitespace-nowrap"
                >
                  <div className="w-5 h-5 rounded-full bg-amber-400 text-stone-900 flex items-center justify-center font-black text-[11px]">
                    {currentUser.name?.[0] || '유'}
                  </div>
                  <span className="hidden lg:inline">{currentUser.name} 님</span>
                  <ChevronDown className="w-3 h-3 text-stone-500" />
                </button>

                {userMenuOpen && (
                  <div className="absolute right-0 top-full mt-2 w-52 bg-white border-2 border-stone-900 rounded-2xl p-2 z-50 text-xs">
                    <div className="p-2 border-b border-stone-100">
                      <p className="font-black text-stone-900">{currentUser.name}</p>
                      <p className="text-[11px] text-stone-500 truncate">{currentUser.email}</p>
                    </div>
                    <div className="py-1 space-y-0.5">
                      {/* [M-05] 내 정보 */}
                      <button
                        onClick={() => {
                          handleNavigate('my');
                          setUserMenuOpen(false);
                        }}
                        className="w-full text-left px-2.5 py-2 rounded-lg hover:bg-stone-100 flex items-center gap-2 font-bold text-stone-700 cursor-pointer"
                      >
                        <UserCog className="w-3.5 h-3.5 text-stone-500" />
                        <span>내 정보 · 계정 관리</span>
                      </button>
                      <button
                        onClick={() => {
                          handleNavigate('ticketbook');
                          setUserMenuOpen(false);
                        }}
                        className="w-full text-left px-2.5 py-2 rounded-lg hover:bg-stone-100 flex items-center gap-2 font-bold text-stone-700 cursor-pointer"
                      >
                        <Ticket className="w-3.5 h-3.5 text-stone-500" />
                        <span>모바일 티켓북 &amp; 결산</span>
                      </button>
                      <button
                        onClick={() => {
                          handleNavigate('wishlist');
                          setUserMenuOpen(false);
                        }}
                        className="w-full text-left px-2.5 py-2 rounded-lg hover:bg-stone-100 flex items-center gap-2 font-bold text-stone-700 cursor-pointer"
                      >
                        <Heart className="w-3.5 h-3.5 text-rose-500" />
                        <span>찜목록 ({wishlistCount})</span>
                      </button>
                      {/* [L-04][L-05] 내 추첨 응모 · 당첨 결제 ([W] 취소표 대기가 열리면 함께) */}
                      <button
                        type="button"
                        onClick={() => {
                          handleNavigate('waitlist');
                          setUserMenuOpen(false);
                        }}
                        className="w-full text-left px-2.5 py-2 rounded-lg hover:bg-stone-100 flex items-center gap-2 font-bold text-stone-700 cursor-pointer"
                      >
                        <Clock className="w-3.5 h-3.5 text-purple-600" />
                        <span>{FEATURES.waitlist ? '취소표 대기 · 추첨 응모' : '내 추첨 응모'}</span>
                      </button>
                      {onOpenPreferences && (
                        <button
                          type="button"
                          onClick={() => {
                            setUserMenuOpen(false);
                            onOpenPreferences();
                          }}
                          className="w-full text-left px-2.5 py-2 rounded-lg hover:bg-stone-100 flex items-center gap-2 font-bold text-stone-700 cursor-pointer"
                        >
                          <Settings className="w-3.5 h-3.5 text-stone-500" />
                          <span>관심사 설정</span>
                        </button>
                      )}
                      {/* [F] 내 펀딩 후원 */}
                      <button
                        type="button"
                        onClick={() => {
                          handleNavigate('my-fundings');
                          setUserMenuOpen(false);
                        }}
                        className="w-full text-left px-2.5 py-2 rounded-lg hover:bg-stone-100 flex items-center gap-2 font-bold text-stone-700 cursor-pointer"
                      >
                        <HandCoins className="w-3.5 h-3.5 text-amber-600" />
                        <span>내 펀딩 후원</span>
                      </button>
                      {/* [B-04][E-04] 내 숙소 예약 · 찜한 상품 */}
                      <button
                        type="button"
                        onClick={() => {
                          handleNavigate('my-stays');
                          setUserMenuOpen(false);
                        }}
                        className="w-full text-left px-2.5 py-2 rounded-lg hover:bg-stone-100 flex items-center gap-2 font-bold text-stone-700 cursor-pointer"
                      >
                        <BedDouble className="w-3.5 h-3.5 text-sky-600" />
                        <span>내 숙소 예약 · 찜한 상품</span>
                      </button>
                    </div>
                    <div className="pt-1 border-t border-stone-100">
                      <button
                        onClick={() => {
                          setUserMenuOpen(false);
                          onLogout();
                        }}
                        className="w-full text-left px-2.5 py-1.5 rounded-lg hover:bg-rose-50 text-rose-600 font-bold flex items-center gap-2 cursor-pointer"
                      >
                        <LogOut className="w-3.5 h-3.5" />
                        <span>로그아웃</span>
                      </button>
                    </div>
                  </div>
                )}
              </div>
            )}

            <button
              type="button"
              onClick={() => setIsMegaMenuOpen((open) => !open)}
              aria-expanded={isMegaMenuOpen}
              aria-label="전체 메뉴"
              className="md:hidden p-2 rounded-xl border border-stone-300 text-stone-800 cursor-pointer"
            >
              {isMegaMenuOpen ? <X className="w-4 h-4" /> : <Menu className="w-4 h-4" />}
            </button>
          </div>
        </div>
      </header>

      {/* 2. Expanded Mega-Menu Dropdown (마우스 갖다대면 헤더가 아래로 확장되면서 메뉴 선택) */}
      <div
        onMouseEnter={handleMouseEnter}
        onMouseLeave={handleMouseLeave}
        className={`absolute left-0 right-0 top-full bg-white border-b-2 border-stone-900 transition-all duration-300 ease-out overflow-hidden z-20 ${
          isMegaMenuOpen
            ? 'max-h-[calc(100dvh-66px)] overflow-y-auto overscroll-contain sm:max-h-[500px] sm:overflow-hidden opacity-100 py-6'
            : 'max-h-0 opacity-0 py-0 pointer-events-none'
        }`}
      >
        <div className="max-w-5xl mx-auto px-4 sm:px-6">
          <div className="sm:hidden grid grid-cols-2 gap-2 pb-5 mb-5 border-b border-stone-200 text-xs font-bold">
            <button
              type="button"
              onClick={() => {
                setIsMegaMenuOpen(false);
                onOpenTicketPocket();
              }}
              className="py-2.5 rounded-xl bg-stone-900 text-white flex items-center justify-center gap-1 cursor-pointer"
            >
              <Ticket className="w-3.5 h-3.5 text-amber-300" />
              내 티켓
            </button>
            {currentUser ? (
              <button
                type="button"
                onClick={() => handleNavigate('wishlist')}
                className="py-2.5 rounded-xl border border-stone-300 flex items-center justify-center gap-1 cursor-pointer"
              >
                <Heart className="w-3.5 h-3.5 text-rose-500" />
                찜 {wishlistCount}
              </button>
            ) : (
              <button
                type="button"
                onClick={() => {
                  setIsMegaMenuOpen(false);
                  onOpenAuth('signup');
                }}
                className="py-2.5 rounded-xl bg-amber-400 text-stone-950 font-black flex items-center justify-center gap-1 cursor-pointer"
              >
                <Sparkles className="w-3.5 h-3.5" />
                회원가입
              </button>
            )}
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-6 sm:gap-8">
            
            {/* Column 1: 탐색 & 둘러보기 */}
            <div className="space-y-3">
              <div className="flex items-center gap-2 pb-2 border-b-2 border-stone-900">
                <Compass className="w-4 h-4 text-stone-900" />
                <h4 className="text-xs font-black tracking-wider uppercase text-stone-900">탐색 &amp; 둘러보기</h4>
              </div>
              <ul className="space-y-1.5 text-xs">
                <li>
                  <button
                    onClick={() => handleNavigate('explore')}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'explore'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      전체 피드 둘러보기
                      <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                    </span>
                    <span className={`text-[11px] ${activeTab === 'explore' ? 'text-stone-300' : 'text-stone-500'}`}>
                      공연 · 전시 · 팝업 실시간 큐레이션
                    </span>
                  </button>
                </li>
                <li>
                  <button
                    onClick={() => handleNavigate('map')}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'map'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      내 주변 지도 탐색
                      <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                    </span>
                    <span className={`text-[11px] ${activeTab === 'map' ? 'text-stone-300' : 'text-stone-500'}`}>
                      성수 · 잠실 · 홍대 핫스팟 지도
                    </span>
                  </button>
                </li>
                {/* [S] AI 도우미: 행사 찾기 + 이용 안내. 처음 온 비회원도 쓴다 */}
                <li>
                  <button
                    onClick={() => handleNavigate('aisearch')}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'aisearch'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      <span className="flex items-center gap-1.5">
                        AI 도우미
                      </span>
                      <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                    </span>
                    <span className={`text-[11px] ${activeTab === 'aisearch' ? 'text-stone-300' : 'text-stone-500'}`}>
                      행사 찾기 · 예매 방법 · 이용 안내를 물어보기
                    </span>
                  </button>
                </li>
              </ul>
            </div>

            {/* Column 2: 일정 & 예매 */}
            <div className="space-y-3">
              <div className="flex items-center gap-2 pb-2 border-b-2 border-stone-900">
                <Calendar className="w-4 h-4 text-stone-900" />
                <h4 className="text-xs font-black tracking-wider uppercase text-stone-900">일정 &amp; 예매</h4>
              </div>
              <ul className="space-y-1.5 text-xs">
                {/* [P] 행사등록은 관리자 승인이 끝난 관계자(ROLE_PARTNER)에게만 보인다 */}
                {currentUser?.role === 'organizer' && (
                <li>
                  <button type="button" onClick={() => handleNavigate('event-registration')}
                    aria-current={activeTab === 'event-registration' ? 'page' : undefined}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-colors flex items-center justify-between cursor-pointer font-bold ${activeTab === 'event-registration' ? 'bg-stone-900 text-white' : 'hover:bg-stone-100 text-stone-800'}`}>
                    행사등록
                    <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                  </button>
                </li>
                )}
                <li>
                  <button
                    onClick={() => handleNavigate('ticketing')}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'ticketing'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      티켓팅
                      <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                    </span>
                    <span className={`text-[11px] ${activeTab === 'ticketing' ? 'text-stone-300' : 'text-stone-500'}`}>
                      진행 중 · 오픈 예정 · 날짜별 티켓팅 검색
                    </span>
                  </button>
                </li>
                {/* [P] 일반예매: 대기실 없이 바로 예매하는 행사 (좌석 지정 · 인원 예약) */}
                <li>
                  <button
                    onClick={() => handleNavigate('general-booking')}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'general-booking'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      일반예매
                      <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                    </span>
                    <span className={`text-[11px] ${activeTab === 'general-booking' ? 'text-stone-300' : 'text-stone-500'}`}>
                      대기실 없이 바로 예매 · 좌석 지정 · 인원 예약
                    </span>
                  </button>
                </li>
                {/* [F] 팬 펀딩 */}
                <li>
                  <button
                    type="button"
                    onClick={() => handleNavigate('funding')}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'funding'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      <span className="flex items-center gap-1.5">
                        팬 펀딩
                      </span>
                      <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                    </span>
                    <span className={`text-[11px] ${activeTab === 'funding' ? 'text-stone-300' : 'text-stone-500'}`}>
                      팬 버스 · 응원 광고 · 굿즈 함께 모으기
                    </span>
                  </button>
                </li>
              </ul>
            </div>

            {/* Column 3: 마이 컬처 */}
            <div className="space-y-3">
              <div className="flex items-center gap-2 pb-2 border-b-2 border-stone-900">
                <Ticket className="w-4 h-4 text-stone-900" />
                <h4 className="text-xs font-black tracking-wider uppercase text-stone-900">마이 컬처</h4>
              </div>
              <ul className="space-y-1.5 text-xs">
                <li>
                  <button
                    onClick={() => {
                      setIsMegaMenuOpen(false);
                      onOpenTicketPocket();
                    }}
                    className="w-full text-left px-3 py-2 rounded-xl hover:bg-stone-100 text-stone-800 transition-all flex flex-col cursor-pointer"
                  >
                    <span className="font-bold flex items-center justify-between text-rose-600">
                      모바일 QR 티켓 지갑
                      <ChevronRight className="w-3.5 h-3.5 text-stone-400" />
                    </span>
                    <span className="text-[11px] text-stone-500">
                      30초 안심 캡처방지 입장 QR
                    </span>
                  </button>
                </li>
                <li>
                  <button
                    onClick={() => handleNavigate('wishlist')}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'wishlist'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      찜목록
                      <span className="font-mono text-rose-500 font-bold">{wishlistCount}개</span>
                    </span>
                    <span className={`text-[11px] ${activeTab === 'wishlist' ? 'text-stone-300' : 'text-stone-500'}`}>
                      알림 신청 및 빠른 예매
                    </span>
                  </button>
                </li>
                {/* [M-05] 내 정보 */}
                {currentUser && (
                <li>
                  <button
                    onClick={() => handleNavigate('my')}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'my'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      내 정보 · 계정 관리
                      <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                    </span>
                    <span className={`text-[11px] ${activeTab === 'my' ? 'text-stone-300' : 'text-stone-500'}`}>
                      정보 수정 · 비밀번호 · 소셜 연결 · 탈퇴
                    </span>
                  </button>
                </li>
                )}
                {/* [B-04][E-04] 내 숙소 예약 · 찜한 상품 */}
                {currentUser && (
                <li>
                  <button
                    type="button"
                    onClick={() => handleNavigate('my-stays')}
                    aria-current={activeTab === 'my-stays' ? 'page' : undefined}
                    className={`w-full text-left px-3 py-2 rounded-xl transition-all flex flex-col cursor-pointer ${
                      activeTab === 'my-stays'
                        ? 'bg-stone-900 text-white font-bold'
                        : 'hover:bg-stone-100 text-stone-800'
                    }`}
                  >
                    <span className="font-bold flex items-center justify-between">
                      내 숙소 예약 · 찜한 상품
                      <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                    </span>
                    <span className={`text-[11px] ${activeTab === 'my-stays' ? 'text-stone-300' : 'text-stone-500'}`}>
                      숙소 예약 내역 · 관련 상품 찜
                    </span>
                  </button>
                </li>
                )}
                {currentUser?.role === 'organizer' && (
                <li className="pt-2 border-t border-stone-200">
                  <button
                    type="button"
                    onClick={() => handleNavigate('partner')}
                    className="w-full text-left px-3 py-2.5 rounded-xl bg-purple-50 hover:bg-purple-100 border-2 border-purple-400 text-stone-900 transition-all flex flex-col cursor-pointer"
                  >
                    <span className="font-black flex items-center justify-between text-purple-950">
                      <span>관계자 센터</span>
                      <span className="text-[9px] px-1.5 py-0.5 rounded bg-purple-300 text-purple-950 font-black">PARTNER</span>
                    </span>
                    <span className="text-[11px] text-purple-800 mt-0.5">
                      행사 등록 · 내 관계자 정보
                    </span>
                  </button>
                </li>
                )}
                {currentUser?.role === 'admin' && (
                <li className="pt-2 border-t border-stone-200">
                  <button
                    onClick={() => {
                      setIsMegaMenuOpen(false);
                      onOpenOrganizerStudio();
                    }}
                    className="w-full text-left px-3 py-2.5 rounded-xl bg-amber-50 hover:bg-amber-100 border-2 border-amber-400 text-stone-900 transition-all flex flex-col cursor-pointer"
                  >
                    <span className="font-black flex items-center justify-between text-amber-950">
                      <span className="flex items-center gap-1.5">
                        <Shield className="w-3.5 h-3.5 text-rose-600" />
                        <span>관리자 콘솔</span>
                      </span>
                      <span className="text-[9px] px-1.5 py-0.5 rounded bg-amber-300 text-amber-950 font-black">ADMIN</span>
                    </span>
                    <span className="text-[11px] text-amber-800 mt-0.5">
                      회원 관리 · 관계자 신청 · 처리 이력
                    </span>
                  </button>
                </li>
                )}
              </ul>
            </div>

          </div>
        </div>
      </div>

      {/* Dimmed backdrop when mega menu is expanded */}
      {isMegaMenuOpen && (
        <div 
          className="fixed inset-0 top-[65px] bg-black/20 backdrop-blur-[1px] -z-10 transition-opacity duration-200 pointer-events-none" 
        />
      )}
    </div>
  );
};
