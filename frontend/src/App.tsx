import React, { useState, useMemo } from 'react';
import { Navbar, MainNavTab } from './components/Navbar';
import { TicketingView } from './components/TicketingView';
import { CategoryPills } from './components/CategoryPills';
import { Pagination } from './components/Pagination';
import { CategoryRemote } from './components/CategoryRemote';
import { HeroBanner } from './components/HeroBanner';
import { EventCard } from './components/EventCard';
import { PasswordResetDialog } from './components/AccountRecovery';
import { PaymentReturnDialog } from './components/PaymentReturnDialog';
import { WishlistView } from './components/WishlistView';
import { GatheringsView } from './components/GatheringsView';
import { RecommendationRow } from './components/RecommendationRow';
import { VerifyEmailResultDialog, EmailVerifyBanner } from './components/EmailVerification';
import { ChunkBoundary, pageFallback } from './components/ChunkBoundary';
import { lazyNamed } from './utils/lazyNamed';
import { AssistantLauncher } from './components/assistant/AssistantLauncher';
import { assistantLinkTarget } from './components/assistant/assistantLinks';
import { fetchAllEvents, fetchEventForOpen, fetchEventPage, PAGE_SIZE, toHeroBanner, type EventPage, type EventSort } from './api/events';
import { ApiError } from './api/http';
import { fetchMe, fetchSocialPending, logout, rememberLoginMember, takeLoginReturn, SocialPending, type LoginReturn } from './api/auth';
import { fetchTicketing, type TicketingEvent } from './api/ticketing';
import { fetchWishlist, removeWishlistEvent, saveWishlistEvent } from './api/wishlist';
import { fetchPreferences } from './api/recommend';
import { CultureEvent, CurrentUser, SpecScreenItem } from './types';
import { X, ChevronDown, Loader2 } from 'lucide-react';
import { COMING_SOON, FEATURES } from './featureFlags';
import { socialErrorText, socialLinkResultFrom, type SocialLinkResult } from './utils/socialResult';
import { useBackgroundBlocked } from './utils/modalBackground';
import { confirmLeave } from './utils/leaveGuard';

/** 준비 중인 기능 화면 자리 */
function ComingSoonNotice({ title }: { title: string }) {
  return (
    <section className="rounded-2xl border-2 border-stone-900 bg-white p-8 text-center">
      <h1 className="text-lg font-black text-stone-900">{title}</h1>
      <p className="mt-2 text-sm text-stone-600">{COMING_SOON}인 기능이에요. 조금만 기다려 주세요.</p>
    </section>
  );
}
import type { SectionId } from './components/PartnerConsole';
import type { RegistrationMode } from './components/registrationModel';

// 첫 화면(둘러보기)에 없는 화면·창은 열 때 받는다
const AdminConsole = lazyNamed(() => import('./components/AdminConsole'), 'AdminConsole');
const EventRegistrationPage = lazyNamed(() => import('./components/EventRegistrationPage'), 'EventRegistrationPage');
const EventDetailPage = lazyNamed(() => import('./components/EventDetailPage'), 'EventDetailPage');
const TicketingDetailPage = lazyNamed(() => import('./components/TicketingDetailPage'), 'TicketingDetailPage');
const TicketCheckinPage = lazyNamed(() => import('./components/TicketCheckinPage'), 'TicketCheckinPage');
const PartnerConsole = lazyNamed(() => import('./components/PartnerConsole'), 'PartnerConsole');

const partnerSections: readonly SectionId[] = ['profile', 'events', 'my-events', 'fundings', 'lottery', 'seller', 'stay'];
const partnerSectionFrom = (value: string | null) =>
  partnerSections.find(section => section === value) ?? null;
const registrationModeFrom = (value: string | null): RegistrationMode | null =>
  value === 'ticketing' || value === 'general' ? value : null;
const scheduleFromParam = (eventId: string, value: string | null) =>
  value && /^\d+$/.test(value) ? { eventId, scheduleId: Number(value) } : null;
const FundingView = lazyNamed(() => import('./components/FundingView'), 'FundingView');
const MyFundingPledgesPage = lazyNamed(() => import('./components/MyFundingPledgesPage'), 'MyFundingPledgesPage');
const NearbyView = lazyNamed(() => import('./components/NearbyView'), 'NearbyView');
const AssistantChatView = lazyNamed(() => import('./components/AssistantChatView'), 'AssistantChatView');
const SearchView = lazyNamed(() => import('./components/SearchView'), 'SearchView');
const MyTicketsPage = lazyNamed(() => import('./components/MyTicketsPage'), 'MyTicketsPage');
const MyTicketsLoginPrompt = lazyNamed(() => import('./components/MyTicketsPage'), 'MyTicketsLoginPrompt');
const MyStaysPage = lazyNamed(() => import('./components/MyStaysPage'), 'MyStaysPage');
const MyInfoPage = lazyNamed(() => import('./components/MyInfoPage'), 'MyInfoPage');
const CultureRecipe = lazyNamed(() => import('./components/CultureRecipe'), 'CultureRecipe');
const WaitlistView = lazyNamed(() => import('./components/WaitlistView'), 'WaitlistView');
const CalendarView = lazyNamed(() => import('./components/CalendarView'), 'CalendarView');
const AuthModal = lazyNamed(() => import('./components/AuthModal'), 'AuthModal');
const BookingFlowModal = lazyNamed(() => import('./components/BookingFlowModal'), 'BookingFlowModal');
const MobileTicketModal = lazyNamed(() => import('./components/MobileTicketModal'), 'MobileTicketModal');
const TasteWorldcupModal = lazyNamed(() => import('./components/TasteWorldcupModal'), 'TasteWorldcupModal');
const PreferencePicker = lazyNamed(() => import('./components/PreferencePicker'), 'PreferencePicker');
const SpecNavDrawer = lazyNamed(() => import('./components/SpecNavDrawer'), 'SpecNavDrawer');
const SocialProfileModal = lazyNamed(() => import('./components/SocialProfileModal'), 'SocialProfileModal');
const SocialPendingDialog = lazyNamed(() => import('./components/SocialPendingDialog'), 'SocialPendingDialog');

/**
 * App이 여는 창을 감싼다. 열려 있는 동안 보조기기에 대화상자(aria-modal)로 알린다.
 * 뒤쪽 화면은 appModalOpen일 때 inert로 막는다 (아래 PageShell)
 */
function ModalLayer({ open, label, children }: { open: boolean; label: string; children: React.ReactNode }) {
  return (
    <div role={open ? 'dialog' : undefined} aria-modal={open ? true : undefined} aria-label={open ? label : undefined}>
      {children}
    </div>
  );
}

/** 상단 메뉴·본문·바닥글. 창이 열려 있으면 inert로 포커스·클릭·보조기기 읽기를 막는다 (배치에는 영향 없는 display: contents) */
function PageShell({ blocked, children }: { blocked: boolean; children: React.ReactNode }) {
  return <div className="contents" inert={blocked}>{children}</div>;
}

/** 처음 열릴 때까지는 그리지 않고(조각도 받지 않음), 한 번 열린 뒤에는 예전처럼 계속 붙여 둔다 (닫았다 열어도 입력 상태 유지) */
function useOpenedOnce(open: boolean) {
  const [opened, setOpened] = useState(open);
  if (open && !opened) setOpened(true);
  return opened || open;
}

export default function Home() {
  // 다른 화면 안·App 바깥 줄에서 스스로 열리는 창이 떠 있는지 (뒤쪽 화면 inert)
  const selfModalOpen = useBackgroundBlocked();
  // Global Tab Navigation
  const [activeTab, setActiveTab] = useState<MainNavTab>('explore');
  const [ticketingId, setTicketingId] = useState<string | null>(null);
  // [T-20] 티켓팅 상세의 그룹 예매 화면 ('open' 또는 초대 코드, 주소의 group=)
  const [ticketingGroup, setTicketingGroup] = useState<string | null>(null);
  // [P-03] 등록한 티켓팅 수정 (행사등록 화면, URL edit=)
  const [editTicketingId, setEditTicketingId] = useState<string | null>(null);
  // [T-18] 행사 상세의 예매 버튼으로 들어와 대기실 입장을 바로 요청할 티켓팅 (URL enter=1, 처리하면 지운다)
  const [ticketingEnter, setTicketingEnter] = useState(false);
  const clearTicketingEnter = React.useCallback(() => setTicketingEnter(false), []);
  // [T-05] 행사 상세에서 마지막으로 고른 회차 (URL schedule=). 다른 행사로 가면 쓰지 않는다
  const [eventSchedule, setEventSchedule] = useState<{ eventId: string; scheduleId: number } | null>(null);
  // [P] 관계자 센터에서 고른 예매 방식 (URL mode=), 관계자 센터 첫 메뉴 (URL section=)
  const [registrationMode, setRegistrationMode] = useState<RegistrationMode | null>(null);
  const [registrationKey, setRegistrationKey] = useState(0);
  const [partnerSection, setPartnerSection] = useState<SectionId | null>(null);
  const [groupNotice, setGroupNotice] = useState<string | null>(null);
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [selectedCategory, setSelectedCategory] = useState<string>('all');
  const [selectedLocation, setSelectedLocation] = useState<string>('');
  
  // 행사 데이터 (서버 /api/events, 크롤링·공공 API 수집 결과). 화면마다 필요한 만큼만 받는다 (전체 목록을 미리 받지 않음)
  const [sortKey, setSortKey] = useState<EventSort>('popular');
  // 메인 행사 목록 페이징: 기본 3열 × 4행 = 12개
  const [pageSize, setPageSize] = useState<number>(12);
  const [page, setPage] = useState<number>(1);

  // 둘러보기 목록: 지금 보이는 페이지만 서버에서 받는다 (카테고리·지역·정렬·페이지를 서버 조건으로)
  const [feed, setFeed] = useState<EventPage | null>(null);
  const [feedLoading, setFeedLoading] = useState<boolean>(true);
  const [feedError, setFeedError] = useState<string | null>(null);
  const [feedReload, setFeedReload] = useState(0);
  const reloadFeed = React.useCallback(() => setFeedReload((n) => n + 1), []);

  // 홈 배너·인기 행사 (인기순 첫 페이지 한 번). 동행 모임·화면 안내 서랍도 이 목록을 쓴다
  const [homeEvents, setHomeEvents] = useState<CultureEvent[]>([]);
  const [homeLoading, setHomeLoading] = useState<boolean>(true);
  const homeRequested = React.useRef(false);

  // 이미 받아 둔 행사 (id로 상세를 열 때 서버에 다시 묻지 않게). 목록을 받을 때마다 채운다
  const knownEvents = React.useRef(new Map<number, CultureEvent>());
  const rememberEvents = React.useCallback((list: CultureEvent[]) => {
    list.forEach((ev) => knownEvents.current.set(ev.id, ev));
    return list;
  }, []);

  // 지도 탐색: 반경 검색을 브라우저에서 하므로 전체 목록이 필요하다. 지도 탭을 처음 열 때 한 번만 받는다
  const [mapEvents, setMapEvents] = useState<CultureEvent[]>([]);
  const [mapEventsLoading, setMapEventsLoading] = useState<boolean>(false);
  const [mapEventsError, setMapEventsError] = useState<string | null>(null);
  const mapRequested = React.useRef(false);
  const loadMapEvents = React.useCallback(() => {
    mapRequested.current = true;
    setMapEventsLoading(true);
    setMapEventsError(null);
    fetchAllEvents()
      .then((list) => setMapEvents(rememberEvents(list)))
      .catch((e: unknown) => setMapEventsError(e instanceof Error ? e.message : '행사 목록을 불러오지 못했어요.'))
      .finally(() => setMapEventsLoading(false));
  }, [rememberEvents]);

  // id로 여는 요청의 순번: 받는 사이 다른 화면으로 가면 늦게 온 응답으로 상세를 열지 않는다
  const openSeq = React.useRef(0);

  // [M-10] 메일 링크(?verifyToken=)로 들어온 경우
  const [verifyToken, setVerifyToken] = useState<string | null>(null);

  // 새로고침 직후 URL의 행사(event=)는 주소를 읽은 뒤 그 행사 상세만 받아 연다
  const pendingEventRef = React.useRef<{ id: string; booking: boolean } | null>(null);

  // Modals & Overlays
  const [selectedEvent, setSelectedEvent] = useState<CultureEvent | null>(null);
  const [bookingFlowEvent, setBookingFlowEvent] = useState<CultureEvent | null>(null);
  const [mobileTicketEvent, setMobileTicketEvent] = useState<CultureEvent | null>(null);
  const [mobileTicketOpen, setMobileTicketOpen] = useState<boolean>(false);
  const [recipeOpen, setRecipeOpen] = useState<boolean>(false);
  const [authModalOpen, setAuthModalOpen] = useState<boolean>(false);
  const [authModalTab, setAuthModalTab] = useState<'login' | 'signup'>('signup');
  const [authModalError, setAuthModalError] = useState<string | null>(null);
  const [socialPending, setSocialPending] = useState<SocialPending | null>(null);
  // [M-05] 소셜 계정 연결 결과 (?socialLinked= / ?socialLinkError=). 아래 주소 동기화가 지우기 전에 읽어 내 정보 화면에 넘긴다
  const [socialLinkResult, setSocialLinkResult] = useState<SocialLinkResult | null>(null);
  const clearSocialLinkResult = React.useCallback(() => setSocialLinkResult(null), []);
  // [F] 펀딩 화면을 다시 그려 주소의 fundingId를 새로 읽게 한다 (이미 펀딩 탭일 때 다른 펀딩 상세로 가는 경우)
  const [fundingViewKey, setFundingViewKey] = useState(0);
  const [tasteWorldcupOpen, setTasteWorldcupOpen] = useState<boolean>(false);
  // [R-01][R-02] 관심사 창(가입 직후 안내 포함)과 추천 다시 받기
  const [preferenceOpen, setPreferenceOpen] = useState<'onboarding' | 'settings' | null>(null);
  const [recommendRefresh, setRecommendRefresh] = useState(0);
  const [specDrawerOpen, setSpecDrawerOpen] = useState<boolean>(false);
  const mobileTicketMounted = useOpenedOnce(mobileTicketOpen);
  const tasteWorldcupMounted = useOpenedOnce(tasteWorldcupOpen);
  const preferenceMounted = useOpenedOnce(preferenceOpen !== null);
  const specDrawerMounted = useOpenedOnce(specDrawerOpen);
  const authModalMounted = useOpenedOnce(authModalOpen);

  // 유저 요청: "티켓팅 예매 여기선 새로고침해도 그페이지에 머물게해줘"
  // 1) 새로고침 시에도 현재 보고 있던 행사 상세 및 티켓팅 예매 상태 유지 (URL 쿼리 & localStorage 동기화)
  const [isHydrated, setIsHydrated] = useState<boolean>(false);
  // 소셜 로그인으로 떠났다 돌아온 경우: 떠나기 전 화면과 그때 로그인해 있던 회원 (계정이 바뀌었는지 비교용)
  const loginReturnRef = React.useRef<LoginReturn | null>(null);

  React.useEffect(() => {
    if (typeof window === 'undefined') return;

    try {
      // 소셜 로그인에서 돌아오면 로그인 전에 보던 화면 주소로 되돌린다. 돌아온 표시(social 등)는 아래에서 처리하도록 붙여 둔다
      const returned = new URLSearchParams(window.location.search);
      const socialFlags = ['social', 'socialPending', 'socialError'];
      if (socialFlags.some(flag => returned.has(flag))) {
        const back = takeLoginReturn();
        if (back) {
          loginReturnRef.current = back;
          const url = new URL(back.path, window.location.origin);
          socialFlags.forEach(flag => url.searchParams.delete(flag));
          socialFlags.forEach(flag => { const v = returned.get(flag); if (v !== null) url.searchParams.set(flag, v); });
          window.history.replaceState(null, '', url.pathname + url.search + window.location.hash);
        }
      }

      const params = new URLSearchParams(window.location.search);
      const eventParam = params.get('event');
      const bookingParam = params.get('booking');
      const tabParam = params.get('tab') as MainNavTab | null;

      // URL 파라미터 우선. tab이 있는 링크(알림·결제 복귀 등)는 그 화면을 열어야 하므로 마지막 행사는 tab이 없을 때만 복원한다
      const savedEventId = eventParam || (!tabParam && localStorage.getItem('popcon_last_event_id'));
      const savedBooking =
        bookingParam === '1' ||
        bookingParam === 'true' ||
        (!tabParam && localStorage.getItem('popcon_booking_flow') === 'true');

      const catParam = params.get('category');
      if (catParam) {
        setSelectedCategory(catParam);
      }

      setSocialLinkResult(socialLinkResultFrom(params));

      // [M-09] 소셜 로그인에서 돌아온 경우. 성공은 아래 /api/auth/me 가 세션을 읽는다
      const socialError = params.get('socialError');
      // 가입하려는데 이미 가입된 계정 / 로그인하려는데 가입 안 된 계정 → 서버 세션의 대기 정보를 읽어 묻는다
      if (params.has('socialPending')) {
        fetchSocialPending()
          .then(setSocialPending)
          .catch(() => setSocialPending(null));
      }
      if (params.has('social') || socialError || params.has('socialPending')) {
        params.delete('social');
        params.delete('socialError');
        params.delete('socialPending');
        const rest = params.toString();
        window.history.replaceState(null, '', window.location.pathname + (rest ? `?${rest}` : '') + window.location.hash);
      }

      const authParam = params.get('auth');
      const signupParam = params.get('signup');
      if (socialError) {
        setAuthModalError(socialErrorText(socialError));
        setAuthModalTab('login');
        setAuthModalOpen(true);
      } else if (signupParam === '1' || authParam === 'signup') {
        setAuthModalTab('signup');
        setAuthModalOpen(true);
      } else if (authParam === 'login' || params.get('login') === '1') {
        setAuthModalTab('login');
        setAuthModalOpen(true);
      }

      const tokenParam = params.get('verifyToken');
      if (tokenParam) {
        setVerifyToken(tokenParam);
      }

      if (savedEventId) {
        pendingEventRef.current = { id: String(savedEventId), booking: savedBooking };
        setEventSchedule(scheduleFromParam(String(savedEventId), params.get('schedule')));
      } else if (
        tabParam &&
        ['explore', 'calendar', 'map', 'ticketing', 'general-booking', 'event-registration', 'gatherings', 'ticketbook', 'waitlist', 'wishlist', 'taste', 'search', 'aisearch', 'admin', 'partner', 'my-tickets', 'checkin', 'my', 'funding', 'my-fundings', 'my-stays'].includes(tabParam)
      ) {
        setActiveTab(tabParam);
        if (tabParam === 'ticketing' || tabParam === 'checkin') setTicketingId(params.get('ticketingId'));
        if (tabParam === 'ticketing' && params.get('ticketingId')) setTicketingGroup(params.get('group'));
        if (tabParam === 'ticketing' && params.get('ticketingId')) setTicketingEnter(params.get('enter') === '1');
        if (tabParam === 'event-registration') setEditTicketingId(params.get('edit'));
        if (tabParam === 'event-registration') setRegistrationMode(registrationModeFrom(params.get('mode')));
        if (tabParam === 'partner') setPartnerSection(partnerSectionFrom(params.get('section')));
      }
    } catch (e) {
      console.error('URL 또는 상태 복원 중 오류:', e);
    } finally {
      setIsHydrated(true);
    }

    // 브라우저 뒤로가기 / 앞으로가기(popstate) 동기화
    const handlePopState = () => {
      const p = new URLSearchParams(window.location.search);
      const evId = p.get('event');
      const tb = p.get('tab') as MainNavTab | null;
      setTicketingId(tb === 'ticketing' || tb === 'checkin' ? p.get('ticketingId') : null);
      setTicketingGroup(tb === 'ticketing' && p.get('ticketingId') ? p.get('group') : null);
      setEditTicketingId(tb === 'event-registration' ? p.get('edit') : null);
      setTicketingEnter(tb === 'ticketing' && Boolean(p.get('ticketingId')) && p.get('enter') === '1');
      setRegistrationMode(tb === 'event-registration' ? registrationModeFrom(p.get('mode')) : null);
      setPartnerSection(tb === 'partner' ? partnerSectionFrom(p.get('section')) : null);

      if (evId && /^\d+$/.test(evId)) {
        setEventSchedule(scheduleFromParam(String(evId), p.get('schedule')));
        // 주소의 booking=1로 데모 예매 창을 다시 열지 않는다 (서버와 연결되지 않은 화면)
        setBookingFlowEvent(null);
        void openEventByIdRef.current(Number(evId), { fromAddress: true });
        return;
      }
      setSelectedEvent(null);
      setBookingFlowEvent(null);
      if (!tb) {
        setActiveTab('explore');
      } else if (['explore', 'calendar', 'map', 'ticketing', 'general-booking', 'admin', 'event-registration', 'gatherings', 'ticketbook', 'waitlist', 'wishlist', 'my-tickets', 'checkin', 'my', 'funding', 'my-fundings', 'my-stays'].includes(tb)) {
        setActiveTab(tb);
      }
    };

    window.addEventListener('popstate', handlePopState);
    return () => window.removeEventListener('popstate', handlePopState);
  }, []);

  // 주소(event=)의 행사: 목록을 기다리지 않고 그 행사 상세만 받아 연다.
  // 예전에 열어 둔 데모 예매 창(localStorage·booking=1)은 복원하지 않고 행사 상세만 연다
  React.useEffect(() => {
    if (!isHydrated) return;
    const pending = pendingEventRef.current;
    pendingEventRef.current = null;
    if (pending && /^\d+$/.test(pending.id)) void openEventById(Number(pending.id), { fromAddress: true });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isHydrated]);

  // 2) 행사 선택 / 예매 모달 / 탭 변경 시 실시간으로 URL과 localStorage에 반영
  React.useEffect(() => {
    if (!isHydrated || typeof window === 'undefined') return;

    try {
      const params = new URLSearchParams();

      if (selectedEvent) {
        params.set('event', String(selectedEvent.id));
        localStorage.setItem('popcon_last_event_id', String(selectedEvent.id));
        if (eventSchedule && eventSchedule.eventId === String(selectedEvent.id)) {
          params.set('schedule', String(eventSchedule.scheduleId));
        }

        if (bookingFlowEvent) {
          params.set('booking', '1');
          localStorage.setItem('popcon_booking_flow', 'true');
        } else {
          localStorage.removeItem('popcon_booking_flow');
        }
      } else {
        localStorage.removeItem('popcon_last_event_id');
        localStorage.removeItem('popcon_booking_flow');

        if (activeTab !== 'explore') {
          params.set('tab', activeTab);
        }
        if ((activeTab === 'ticketing' || activeTab === 'checkin') && ticketingId) {
          params.set('ticketingId', ticketingId);
        }
        if (activeTab === 'ticketing' && ticketingId && ticketingGroup) {
          params.set('group', ticketingGroup);
        }
        if (activeTab === 'ticketing' && ticketingId && ticketingEnter) {
          params.set('enter', '1');
        }
        if (activeTab === 'event-registration' && editTicketingId) {
          params.set('edit', editTicketingId);
        }
        if (activeTab === 'event-registration' && !editTicketingId && registrationMode) {
          params.set('mode', registrationMode);
        }
        if (activeTab === 'partner' && partnerSection) {
          params.set('section', partnerSection);
        }
        // [F] 펀딩 상세(fundingId)는 FundingView가 URL에 두므로 지우지 않는다
        const fundingParam = new URLSearchParams(window.location.search).get('fundingId');
        if (activeTab === 'funding' && fundingParam) params.set('fundingId', fundingParam);
      }

      const queryString = params.toString();
      const newUrl = queryString ? `${window.location.pathname}?${queryString}` : window.location.pathname;
      window.history.replaceState(
        { eventId: selectedEvent?.id, isBooking: Boolean(bookingFlowEvent), tab: activeTab },
        '',
        newUrl
      );
    } catch (e) {
      console.error('URL 동기화 중 오류:', e);
    }
  }, [selectedEvent, bookingFlowEvent, activeTab, ticketingId, ticketingGroup, ticketingEnter, editTicketingId,
    eventSchedule, registrationMode, partnerSection, isHydrated]);

  // Left Wing Remote Control (유저 요청: 저 영역은 내리면 왼쪽에 리모콘처럼 붙게해보자)
  const [isRemoteVisible, setIsRemoteVisible] = useState<boolean>(false);

  React.useEffect(() => {
    const handleScroll = () => {
      if (typeof window !== 'undefined') {
        setIsRemoteVisible(window.scrollY > 300);
      }
    };
    window.addEventListener('scroll', handleScroll, { passive: true });
    return () => window.removeEventListener('scroll', handleScroll);
  }, []);

  // User State
  // [M-02] 로그인 상태는 서버 세션 기준 (/api/auth/me)
  const [currentUser, setCurrentUser] = useState<CurrentUser | null>(null);
  const refreshMe = React.useCallback(() => {
    fetchMe()
      .then(setCurrentUser)
      .catch(() => setCurrentUser(null));
  }, []);
  React.useEffect(() => refreshMe(), [refreshMe]);

  // 로그인 뒤 화면 규칙: 로그인 안 된 상태에서 로그인하면 보던 화면 유지, 다른 계정으로 바뀌면 메인으로 (로그아웃은 onLogout에서 메인으로)
  const goHome = () => handleTabChange('explore');
  const goHomeRef = React.useRef(goHome);
  goHomeRef.current = goHome;
  React.useEffect(() => {
    rememberLoginMember(currentUser?.memberId ?? null);
    const back = loginReturnRef.current;
    if (!currentUser || !back) return;
    loginReturnRef.current = null;
    if (back.prevMemberId !== null && back.prevMemberId !== currentUser.memberId) goHomeRef.current();
  }, [currentUser]);
  const logoutToHome = () => {
    if (!confirmLeave()) return;
    logout()
      .catch(() => undefined)
      .finally(() => {
        setCurrentUser(null);
        goHomeRef.current();
      });
  };

  // [R-02] 관심사를 한 번도 고르지 않은 회원에게 한 번 안내한다 ("나중에 할게요"는 이 브라우저에 기억)
  const onboardingMemberId = currentUser && !currentUser.suspended && !currentUser.profileRequired ? currentUser.memberId : undefined;
  React.useEffect(() => {
    if (onboardingMemberId === undefined) return;
    let dismissed = false;
    try {
      dismissed = localStorage.getItem(`popcon_pref_onboarding_${onboardingMemberId}`) === 'done';
    } catch {
      dismissed = false;
    }
    if (dismissed) return;
    const controller = new AbortController();
    fetchPreferences(controller.signal)
      .then((p) => {
        if (!p.configured) setPreferenceOpen((open) => open ?? 'onboarding');
      })
      .catch(() => undefined);
    return () => controller.abort();
  }, [onboardingMemberId]);
  const closePreferences = () => {
    if (preferenceOpen === 'onboarding' && onboardingMemberId !== undefined) {
      try {
        localStorage.setItem(`popcon_pref_onboarding_${onboardingMemberId}`, 'done');
      } catch {
        // 저장소를 못 쓰면 다음 접속 때 다시 안내한다
      }
    }
    setPreferenceOpen(null);
  };

  // [C-07] 찜은 현재 로그인한 회원의 DB 상태를 읽는다.
  const wishlistMemberId = currentUser?.suspended ? undefined : currentUser?.memberId;
  const [savedWishlist, setSavedWishlist] = useState<{ memberId: number; events: CultureEvent[] }>();
  const [wishlistError, setWishlistError] = useState('');
  const [wishlistRetry, setWishlistRetry] = useState(0);
  const pendingWishes = React.useRef(new Set<string>());
  const wishlistReady = savedWishlist !== undefined && savedWishlist.memberId === wishlistMemberId;
  const wishlistEvents = wishlistReady ? savedWishlist.events : [];
  const wishlist = wishlistEvents.map(event => event.id);

  React.useEffect(() => {
    setSavedWishlist(undefined);
    setWishlistError('');
    if (wishlistMemberId === undefined) return;

    const controller = new AbortController();
    fetchWishlist(controller.signal).then(events => {
      if (!controller.signal.aborted) setSavedWishlist({ memberId: wishlistMemberId, events });
    }).catch(() => {
      if (!controller.signal.aborted) setWishlistError('찜 목록을 불러오지 못했어요.');
    });
    return () => controller.abort();
  }, [wishlistMemberId, wishlistRetry]);

  async function toggleWishlist(id: number) {
    if (!currentUser) {
      setAuthModalTab('login');
      setAuthModalOpen(true);
      return;
    }
    if (currentUser.suspended) {
      setWishlistError('이용이 제한된 계정에서는 찜을 변경할 수 없어요.');
      return;
    }
    if (!wishlistReady) return;

    const memberId = currentUser.memberId;
    const pendingKey = `${memberId}:${id}`;
    if (pendingWishes.current.has(pendingKey)) return;
    pendingWishes.current.add(pendingKey);
    setWishlistError('');

    try {
      const event = wishlist.includes(id) ? await removeWishlistEvent(id) : await saveWishlistEvent(id);
      setSavedWishlist(previous => {
        if (previous?.memberId !== memberId) return previous;
        const remaining = previous.events.filter(item => item.id !== id);
        return { memberId, events: event ? [event, ...remaining] : remaining };
      });
    } catch {
      setWishlistError('찜 변경을 저장하지 못했어요. 다시 시도해 주세요.');
    } finally {
      pendingWishes.current.delete(pendingKey);
    }
  }

  // [P] 행사 등록 화면에 저장하지 않은 입력이 있으면 나가기 전에 묻는다 (utils/leaveGuard)
  const handleTabChange = (tab: MainNavTab) => {
    if (confirmLeave()) changeTab(tab);
  };

  const changeTab = (tab: MainNavTab) => {
    openSeq.current += 1;
    if (tab !== activeTab || selectedEvent || ticketingId || editTicketingId) {
      const url = new URL(window.location.href);
      url.search = '';
      if (tab !== 'explore') url.searchParams.set('tab', tab);
      window.history.pushState(null, '', url);
    }
    setSelectedEvent(null);
    setTicketingId(null);
    setTicketingGroup(null);
    setTicketingEnter(false);
    setEditTicketingId(null);
    setRegistrationMode(null);
    setPartnerSection(null);
    setActiveTab(tab);
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  // [S] AI 도우미의 이동 버튼: 로그인이 필요한 화면은 비회원에게 로그인 창을 먼저 연다
  const openAssistantLink = (key: string) => {
    const target = assistantLinkTarget(key);
    if (!target) return;
    if ('auth' in target) {
      setAuthModalTab(target.auth);
      setAuthModalOpen(true);
    } else if (target.loginRequired && !currentUser) {
      setAuthModalTab('login');
      setAuthModalOpen(true);
    } else {
      handleTabChange(target.tab);
    }
  };

  const openEventFromAssistant = (target: CultureEvent) => {
    setSelectedEvent(target);
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  // [P] 관계자 센터에서 예매 방식을 고르면 행사등록 화면이 그 방식의 첫 단계로 열린다
  const openRegistration = (mode?: RegistrationMode) => {
    handleTabChange('event-registration');
    setRegistrationMode(mode ?? null);
    setRegistrationKey(key => key + 1);
  };

  // [P] 등록을 마친 뒤 "내 행사 보기"
  const openMyEvents = () => {
    handleTabChange('partner');
    setPartnerSection('my-events');
  };

  // [P-03] 내 행사 → 등록한 티켓팅 수정
  const openTicketingEdit = (id: number) => {
    const url = new URL(window.location.href);
    url.search = '';
    url.searchParams.set('tab', 'event-registration');
    url.searchParams.set('edit', String(id));
    window.history.pushState(null, '', url);
    setSelectedEvent(null);
    setTicketingId(null);
    setTicketingGroup(null);
    setEditTicketingId(String(id));
    setActiveTab('event-registration');
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  // [T-16] 관계자 검표 화면
  const openCheckin = (id: string) => {
    const url = new URL(window.location.href);
    url.search = '';
    url.searchParams.set('tab', 'checkin');
    url.searchParams.set('ticketingId', id);
    window.history.pushState(null, '', url);
    setSelectedEvent(null);
    setTicketingId(id);
    setActiveTab('checkin');
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  // [P] 일반예매 목록에서 좌석 행사를 열었는지 (상세의 '목록으로'가 일반예매로 돌아가게)
  const ticketingFromGeneral = React.useRef(false);
  // [P] 일반예매의 인원 예약 행사·관계자 내 행사·주소(event=): id로 행사 상세를 연다.
  // 받아 둔 목록에 없으면 그 행사 상세만 받는다. 없거나 공개되지 않은 행사면 안내하고 지금 화면(홈)에 둔다
  const openEventById = async (eventId: number, options: { fromAddress?: boolean } = {}) => {
    const seq = ++openSeq.current;
    const known = knownEvents.current.get(eventId);
    if (known) {
      setSelectedEvent(known);
      window.scrollTo({ top: 0, behavior: 'instant' });
      return;
    }
    try {
      const found = await fetchEventForOpen(eventId);
      if (seq !== openSeq.current) return;
      knownEvents.current.set(found.id, found);
      setSelectedEvent(found);
      window.scrollTo({ top: 0, behavior: 'instant' });
    } catch (e) {
      if (seq !== openSeq.current) return;
      if (options.fromAddress) setSelectedEvent(null);
      setGroupNotice(e instanceof ApiError && e.status === 404
        ? '행사를 찾을 수 없어요. 끝났거나 공개되지 않은 행사예요.'
        : '행사 정보를 불러오지 못했어요. 잠시 후 다시 시도해 주세요.');
    }
  };
  const openEventByIdRef = React.useRef(openEventById);
  openEventByIdRef.current = openEventById;

  const navigateTicketing = (id: string | null, group: string | null = null, replace = false, enter = false) => {
    const url = new URL(window.location.href);
    url.search = '';
    url.searchParams.set('tab', 'ticketing');
    if (id) url.searchParams.set('ticketingId', id);
    if (id && group) url.searchParams.set('group', group);
    if (id && enter) url.searchParams.set('enter', '1');
    if (replace) window.history.replaceState(null, '', url);
    else window.history.pushState(null, '', url);
    setTicketingId(id);
    setTicketingGroup(id ? group : null);
    setTicketingEnter(Boolean(id) && enter);
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  // [T-20] 그룹 예매 버튼: 이 행사의 선착순 지정석 티켓팅 페이지에서 그룹 예매 화면을 연다
  const openGroupBookingFor = async (ev: CultureEvent) => {
    let ticketing: TicketingEvent | undefined;
    try {
      const { events: list } = await fetchTicketing(new AbortController().signal);
      ticketing = list.find((t) => String(t.headEventId) === String(ev.id));
    } catch {
      ticketing = undefined;
    }
    if (!ticketing) {
      setGroupNotice('이 행사는 그룹 예매를 할 수 없어요. 팝콘에서 판매하는 지정석 행사만 그룹 예매가 돼요.');
      return;
    }
    setSelectedEvent(null);
    setActiveTab('ticketing');
    navigateTicketing(String(ticketing.id), 'open');
  };

  // [F] 펀딩 상세 열기 (행사 상세·내 펀딩에서)
  const openFunding = (fundingId: number) => {
    const url = new URL(window.location.href);
    url.search = '';
    url.searchParams.set('tab', 'funding');
    url.searchParams.set('fundingId', String(fundingId));
    window.history.pushState(null, '', url);
    setSelectedEvent(null);
    setActiveTab('funding');
    setFundingViewKey(key => key + 1);
    window.scrollTo({ top: 0, behavior: 'instant' });
  };

  // [N-01] 알림 링크: tab만 보지 않고 쿼리 전체를 본다. 티켓팅 회차·펀딩 상세는 전용 이동 함수로 연다 (탭만 있는 링크는 Navbar가 처리)
  const openLinkedScreen = (params: URLSearchParams): boolean => {
    const tab = params.get('tab');
    const ticketingParam = params.get('ticketingId');
    const fundingParam = params.get('fundingId');
    if (tab === 'ticketing' && ticketingParam && /^\d+$/.test(ticketingParam)) {
      if (!confirmLeave()) return true;
      ticketingFromGeneral.current = false;
      setSelectedEvent(null);
      setActiveTab('ticketing');
      navigateTicketing(ticketingParam);
      return true;
    }
    if (tab === 'funding' && fundingParam && /^\d+$/.test(fundingParam)) {
      if (!confirmLeave()) return true;
      openFunding(Number(fundingParam));
      return true;
    }
    return false;
  };

  // [T-05] 행사 상세의 예매 버튼: 이 행사에 연결된 티켓팅(판매 중·오픈 예정)이 있으면 새 티켓팅 페이지로 보낸다.
  // 회차를 골랐으면(ticketingId) 그 회차 티켓팅을 바로 연다. 연결된 티켓팅이 없으면 기존 예매 창을 연다
  const openTicketingFor = async (ev: CultureEvent, ticketingId?: number, options: { scheduleId?: number; enter?: boolean } = {}) => {
    // 로그인하지 않으면 예매 화면으로 가지 않는다 (상세의 예매 버튼도 막혀 있다)
    if (!currentUser) {
      setAuthModalTab('login');
      setAuthModalOpen(true);
      return;
    }
    // [T-05] 고른 회차를 지금 방문 기록(행사 상세)에 남겨 뒤로 가기로 돌아와도 그 회차가 선택돼 있게 한다
    if (options.scheduleId !== undefined) {
      const url = new URL(window.location.href);
      url.searchParams.set('schedule', String(options.scheduleId));
      window.history.replaceState(window.history.state, '', url);
      setEventSchedule({ eventId: String(ev.id), scheduleId: options.scheduleId });
    }
    let id = ticketingId;
    if (id === undefined) {
      try {
        // 티켓팅(대기실)과 일반예매(대기실 없음) 목록 둘 다에서 이 행사의 티켓팅을 찾는다
        const signal = new AbortController().signal;
        const [ticketing, general] = await Promise.all([fetchTicketing(signal), fetchTicketing(signal, 'general')]);
        id = [...ticketing.events, ...general.events].find((t) => String(t.headEventId) === String(ev.id))?.id;
      } catch {
        id = undefined;
      }
    }
    if (id === undefined) {
      // 예전에는 서버와 연결되지 않은 데모 예매 창을 열었다. 이제는 안내만 한다
      setGroupNotice('지금 예매할 수 있는 회차가 없어요.');
      return;
    }
    setSelectedEvent(null);
    setActiveTab('ticketing');
    navigateTicketing(String(id), null, false, options.enter ?? false);
  };

  // 지역/공간 칩: 장소 이름(서버 keyword: 제목·주최·장소 이름)으로 찾는다. 상단 검색어가 있으면 그것을 쓴다
  const feedKeyword = selectedLocation || searchQuery.trim();
  const exploreActive = activeTab === 'explore';

  // 조건(검색·카테고리·지역·정렬·표시 개수)이 바뀌면 1페이지로
  React.useEffect(() => {
    setPage(1);
  }, [feedKeyword, selectedCategory, sortKey, pageSize]);

  React.useEffect(() => {
    if (!exploreActive) return;
    const controller = new AbortController();
    setFeedLoading(true);
    setFeedError(null);
    fetchEventPage({ category: selectedCategory, keyword: feedKeyword, sort: sortKey, page, size: pageSize }, controller.signal)
      .then((result) => {
        rememberEvents(result.events);
        setFeed(result);
        // 보던 페이지가 사라졌으면(행사가 줄었으면) 마지막 페이지로
        if (result.totalPages < page) setPage(result.totalPages);
      })
      .catch((e: unknown) => {
        if (!controller.signal.aborted) setFeedError(e instanceof Error ? e.message : '행사 목록을 불러오지 못했어요.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setFeedLoading(false);
      });
    return () => controller.abort();
  }, [exploreActive, selectedCategory, feedKeyword, sortKey, page, pageSize, feedReload, rememberEvents]);

  // 홈 배너(인기 상위)와 지도 목록은 그 화면을 처음 열 때 받는다
  const needsHomeEvents = exploreActive || activeTab === 'gatherings' || specDrawerOpen;
  React.useEffect(() => {
    if (!needsHomeEvents || homeRequested.current) return;
    homeRequested.current = true;
    setHomeLoading(true);
    fetchEventPage({ sort: 'popular', page: 1, size: PAGE_SIZE })
      .then((result) => setHomeEvents(rememberEvents(result.events)))
      .catch(() => {
        // 배너를 못 받으면 다음에 홈을 열 때 다시 받는다 (아래 목록은 따로 받는다)
        homeRequested.current = false;
      })
      .finally(() => setHomeLoading(false));
  }, [needsHomeEvents, rememberEvents]);

  React.useEffect(() => {
    if (activeTab === 'map' && !mapRequested.current) loadMapEvents();
  }, [activeTab, loadMapEvents]);

  const feedEvents = feed?.events ?? [];
  const totalPages = feed?.totalPages ?? 1;
  const currentPage = Math.min(page, totalPages);

  const changePage = (next: number) => {
    setPage(next);
    document.getElementById('explore-feed-section')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };

  // 홈 배너: 인기 행사 상위 7개 (포스터 있는 것 우선)
  const heroBanners = useMemo(
    () => [...homeEvents.filter((e) => e.imageUrl), ...homeEvents.filter((e) => !e.imageUrl)].slice(0, 7).map(toHeroBanner),
    [homeEvents]
  );
  const firstEvent = homeEvents[0] ?? null;

  // Handle Spec Drawer Navigation (Deep links from 75 screens in v1.6 Spec)
  const handleSpecScreenNavigate = (screen: SpecScreenItem) => {
    const url = screen.url.toLowerCase();

    if (url.includes('calendar')) {
      setActiveTab('calendar');
    } else if (url.includes('map')) {
      setActiveTab('map');
    } else if (url.includes('gathering')) {
      setActiveTab('gatherings');
    } else if (url.includes('ticketbook') || url.includes('recap')) {
      setActiveTab('ticketbook');
    } else if (url.includes('worldcup') || url.includes('taste')) {
      setTasteWorldcupOpen(true);
    } else if (url.includes('waitlist')) {
      setActiveTab('waitlist');
    } else if (url.includes('wishlist')) {
      setActiveTab('wishlist');
    } else if (url.includes('layouts') || url.includes('grades') || url.includes('partner/events')) {
      handleTabChange('partner');
    } else if (url.includes('group')) {
      const target = homeEvents.find((e) => e.bookingType === 'seat');
      if (target) void openGroupBookingFor(target);
    } else if (url.includes('seats') || url.includes('booking') || url.includes('queue') || url.includes('pay')) {
      const target = homeEvents.find((e) => e.bookingType === 'seat' || e.bookingType === 'slot');
      if (target) setBookingFlowEvent(target);
    } else if (url.includes('ticket') || url.includes('transfer') || url.includes('checkin')) {
      alert('예매한 티켓이 없어요.');
    } else if (url.includes('events/')) {
      if (firstEvent) setSelectedEvent(firstEvent);
    } else {
      setActiveTab('explore');
    }
  };

  // App이 연 창(로그인·관심사·취향 월드컵·안내 서랍·티켓·예매·소셜 추가 정보·메일 인증 결과)이 떠 있는지
  // + 스스로 열리는 창(결제 결과, 비밀번호 재설정, 내 티켓 QR. utils/modalBackground)
  const bookingFlowOpen = Boolean(bookingFlowEvent) && Boolean(currentUser);
  const appModalOpen = authModalOpen || preferenceOpen !== null || tasteWorldcupOpen || specDrawerOpen || mobileTicketOpen
    || bookingFlowOpen || socialPending !== null || Boolean(currentUser?.profileRequired) || verifyToken !== null
    || selfModalOpen;

  return (
    <div className="min-h-screen bg-[#faf9f6] text-stone-900 flex flex-col font-sans selection:bg-stone-200">
      <PageShell blocked={appModalOpen}>
      {/* Top Navbar (Common Header with S-04 Autocomplete, N-05 SSE Badge, M-10 Banner, Role switcher) */}
      <Navbar
        activeTab={activeTab}
        setActiveTab={handleTabChange}
        searchQuery={searchQuery}
        setSearchQuery={setSearchQuery}
        wishlistCount={wishlist.length}
        currentUser={currentUser}
        onOpenAuth={(mode = 'signup') => {
          setAuthModalTab(mode);
          setAuthModalOpen(true);
        }}
        onLogout={logoutToHome}
        onOpenOrganizerStudio={() => handleTabChange('admin')}
        onOpenTicketPocket={() => {
          // [T-09][T-16] 내 예매·모바일 티켓
          if (currentUser) handleTabChange('my-tickets');
          else { setAuthModalTab('login'); setAuthModalOpen(true); }
        }}
        onOpenSpecDrawer={() => setSpecDrawerOpen(true)}
        onOpenPreferences={() => setPreferenceOpen('settings')}
        onSelectEventById={(id) => void openEventById(id)}
        onOpenLink={openLinkedScreen}
      />

      {/* [M-10] 이메일 미인증 안내 */}
      {currentUser && !currentUser.emailVerified && <EmailVerifyBanner />}
      {currentUser && wishlistError && (
        <p role="alert" className="mx-auto my-2 px-4 text-sm text-rose-700">
          {wishlistError}
          {!wishlistReady && !currentUser.suspended && (
            <button type="button" className="ml-2 underline" onClick={() => setWishlistRetry(value => value + 1)}>다시 시도</button>
          )}
        </p>
      )}


      {/* Left Wing Remote: 유저 요청 - 두번째사진은 저 영역은 내리면 왼쪽에 리모콘처럼 붙게해보자 */}
      <CategoryRemote
        selectedCategory={selectedCategory}
        onSelectCategory={setSelectedCategory}
        selectedLocation={selectedLocation}
        onSelectLocation={setSelectedLocation}
        isVisible={activeTab === 'explore' && isRemoteVisible && !selectedEvent}
      />

      {/* Main Container (전체 여백을 살짝 더 넓혀 시원하게 배치) */}
      <main className={`w-full mx-auto flex-1 ${activeTab === 'event-registration' ? 'max-w-5xl' : 'max-w-5xl px-5 sm:px-8 lg:px-10 py-7 sm:py-9'}`}>
        {/* 나눠 받는 화면의 로딩·오류는 이 안에서만 보인다 (상단 메뉴는 그대로) */}
        <ChunkBoundary fallback={pageFallback} resetKey={`${activeTab}|${selectedEvent?.id ?? ''}|${ticketingId ?? ''}`}>

        {/* Dedicated Event Detail Page (C-05, C-10, T-05: 모달이 아닌 독립 상세 페이지) */}
        {activeTab === 'event-registration' ? (
          <EventRegistrationPage key={editTicketingId ?? `new-${registrationKey}`}
            editTicketingId={editTicketingId && /^\d+$/.test(editTicketingId) ? Number(editTicketingId) : undefined}
            initialMode={registrationMode ?? undefined}
            onOpenMyEvents={openMyEvents}
            onRestart={() => openRegistration(registrationMode ?? undefined)}
            onBack={() => changeTab('partner')} />
        ) : selectedEvent ? (
          <EventDetailPage
            event={selectedEvent}
            onBack={() => {
              setSelectedEvent(null);
              window.scrollTo({ top: 0, behavior: 'instant' });
            }}
            onBookTickets={(ev, ticketingId, options) => void openTicketingFor(ev, ticketingId, options)}
            scheduleId={eventSchedule?.eventId === String(selectedEvent.id) ? eventSchedule.scheduleId : null}
            onScheduleChange={(scheduleId) => setEventSchedule(scheduleId === null ? null
              : { eventId: String(selectedEvent.id), scheduleId })}
            onGroupBooking={(ev) => void openGroupBookingFor(ev)}
            onWaitlistApply={(ev) => {
              setSelectedEvent(null);
              setActiveTab('waitlist');
            }}
            isLiked={wishlist.includes(selectedEvent.id)}
            onToggleLike={() => toggleWishlist(selectedEvent.id)}
            onOpenEvent={(ev) => {
              setSelectedEvent(ev);
              window.scrollTo({ top: 0, behavior: 'instant' });
            }}
            onOpenFunding={openFunding}
            signedIn={Boolean(currentUser)}
            onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }}
          />
        ) : (
          <>
            {/* ================= VIEW 1: 둘러보기 (EXPLORE / FEED) ================= */}
            {activeTab === 'explore' && (
              <div className="space-y-10">

                {/* [Fold 1] 첫 화면: 오직 회전하는 카드 배너만 화면 가득 노출 (100vh 뷰포트 분리) */}
                <section className="min-h-[calc(100vh-100px)] flex flex-col justify-between items-center py-2 sm:py-4">
                  <div className="w-full my-auto flex flex-col items-center">
                    {heroBanners.length > 0 ? (
                      <HeroBanner
                        banners={heroBanners}
                        selectedCategory="all"
                        onSelectEvent={(id) => void openEventById(id)}
                      />
                    ) : (
                      <div className="w-full py-24 flex flex-col items-center gap-2 text-stone-400 text-sm font-bold">
                        {homeLoading ? (
                          <>
                            <Loader2 className="w-6 h-6 animate-spin" /> 행사를 불러오는 중…
                          </>
                        ) : (
                          '표시할 행사가 없어요.'
                        )}
                      </div>
                    )}
                  </div>

                  {/* 아래로 스크롤 유도 인디케이터 (드래그나 스크롤 시 둘러보기 목록으로 부드럽게 이동) */}
                  <div 
                    onClick={() => {
                      const feedEl = document.getElementById('explore-feed-section');
                      if (feedEl) {
                        feedEl.scrollIntoView({ behavior: 'smooth' });
                      } else {
                        window.scrollBy({ top: window.innerHeight * 0.85, behavior: 'smooth' });
                      }
                    }}
                    className="pt-2 pb-1 flex flex-col items-center gap-1.5 text-stone-400 hover:text-stone-700 cursor-pointer transition-colors group select-none"
                    title="전체 문화 행사 목록 둘러보기"
                  >
                    <span className="text-[11px] font-bold tracking-tight">아래로 스크롤하여 전체 행사 둘러보기</span>
                    <ChevronDown className="w-4 h-4 text-stone-400 group-hover:text-stone-700 animate-bounce transition-transform" />
                  </div>
                </section>

                {/* [Fold 2] 첫 화면 아래로 스크롤/드래그 시 나타나는 전체 행사 목록 & 필터 피드 */}
                <section id="explore-feed-section" className="space-y-6 pt-10 border-t-2 border-stone-200 scroll-mt-20">
                  {/* [R-01] 로그인 회원 맞춤 추천 줄 */}
                  {currentUser && !currentUser.suspended && (
                    <RecommendationRow
                      memberId={currentUser.memberId}
                      refreshKey={recommendRefresh}
                      onOpenEvent={(ev) => {
                        setSelectedEvent(ev);
                        window.scrollTo({ top: 0, behavior: 'instant' });
                      }}
                      onOpenPreferences={() => setPreferenceOpen('settings')}
                      onOpenTaste={() => setTasteWorldcupOpen(true)}
                    />
                  )}

                  {/* 2. C-08: Category & Location Filter Bar (회전 카드 아래 배치되어 아래 피드와 연동) */}
                  <CategoryPills
                    selectedCategory={selectedCategory}
                    onSelectCategory={setSelectedCategory}
                    selectedLocation={selectedLocation}
                    onSelectLocation={setSelectedLocation}
                  />

                  {/* Section Header & Sorter */}
                  <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 pt-2">
                    <div>
                      <h2 className="text-xl sm:text-2xl font-black tracking-tight text-stone-900">
                        {selectedCategory === 'all'
                          ? '전체 문화 행사'
                          : selectedCategory === 'performance'
                          ? '공연 (뮤지컬 · 콘서트 · 연극)'
                          : selectedCategory === 'movie'
                          ? '영화 (독립영화 · GV · 기획전)'
                          : selectedCategory === 'exhibition'
                          ? '전시 (미디어아트 · 미술 · 사진)'
                          : selectedCategory === 'popup'
                          ? '팝업스토어 (브랜드 · 캐릭터)'
                          : selectedCategory === 'collab_cafe'
                          ? '콜라보카페 (테마 · 애니)'
                          : '축제 (페스티벌 · 야외축제)'}
                      </h2>
                      <p className="text-xs sm:text-sm text-stone-500 mt-0.5 font-medium">
                        {feedLoading && !feed ? '불러오는 중…' : `진행 중·예정 행사 ${feed?.totalCount ?? 0}개`}
                      </p>
                    </div>

                    <div className="flex items-center gap-1.5 text-xs">
                      {/* 한 페이지 표시 개수 (정렬 버튼 왼쪽) */}
                      <label className="flex items-center gap-1.5 text-xs font-bold text-stone-600 whitespace-nowrap mr-1">
                        <span>표시</span>
                        <select
                          value={pageSize}
                          onChange={(e) => setPageSize(Number(e.target.value))}
                          className="px-2 py-1 rounded-lg border border-stone-300 bg-white text-stone-900 font-black text-xs cursor-pointer focus:outline-none focus:border-stone-900"
                          aria-label="한 페이지에 보여 줄 행사 수"
                        >
                          {[12, 15, 18, 21].map((n) => (
                            <option key={n} value={n}>
                              {n}개
                            </option>
                          ))}
                        </select>
                      </label>
                      {([
                        ['popular', '인기순'],
                        ['ending', '마감임박순'],
                        ['latest', '최신순'],
                      ] as const).map(([key, label]) => (
                        <button
                          key={key}
                          onClick={() => setSortKey(key)}
                          className={
                            sortKey === key
                              ? 'px-3 py-1.5 rounded-lg bg-stone-900 font-bold text-white border border-stone-900'
                              : 'px-3 py-1.5 rounded-lg bg-white border border-stone-200 text-stone-700 hover:border-stone-400 font-medium'
                          }
                        >
                          {label}
                        </button>
                      ))}
                    </div>
                  </div>

                  {/* Event Cards Grid */}
                  {feedError ? (
                    <div className="p-10 text-center rounded-2xl bg-white border-2 border-rose-300 space-y-3">
                      <p className="text-sm font-bold text-rose-700">{feedError}</p>
                      <button onClick={reloadFeed} className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black">
                        다시 불러오기
                      </button>
                    </div>
                  ) : feedLoading && !feed ? (
                    <div className="p-16 flex justify-center text-stone-400">
                      <Loader2 className="w-6 h-6 animate-spin" />
                    </div>
                  ) : feedEvents.length > 0 ? (
                    <div aria-busy={feedLoading}
                      className={`grid grid-cols-2 lg:grid-cols-3 gap-3 sm:gap-5 transition-opacity ${feedLoading ? 'opacity-50' : ''}`}>
                      {feedEvents.map((ev) => (
                        <EventCard
                          key={ev.id}
                          event={ev}
                          onOpenDetail={(target) => setSelectedEvent(target)}
                          isLiked={wishlist.includes(ev.id)}
                          onToggleLike={() => toggleWishlist(ev.id)}
                          onBookGroup={() => void openGroupBookingFor(ev)}
                        />
                      ))}
                    </div>
                  ) : (
                    <div className="p-16 text-center rounded-2xl bg-white border-2 border-stone-900 text-stone-400">
                      <p className="text-base font-semibold">선택한 조건의 행사가 없습니다.</p>
                      <p className="text-xs mt-1">다른 카테고리나 지역을 선택해보세요.</p>
                    </div>
                  )}

                  {feed && !feedError && (
                    <Pagination page={currentPage} totalPages={totalPages} onChange={changePage} />
                  )}
                </section>
              </div>
            )}

        {/* ================= VIEW 2: 일정 캘린더 (CALENDAR) ================= */}
        {activeTab === 'calendar' && (
          <CalendarView
            onOpenEvent={(ev) => setSelectedEvent(ev)}
          />
        )}

        {/* ================= VIEW 3: 지도 탐색 (MAP / NEARBY) ================= */}
        {activeTab === 'map' && (
          <NearbyView
            events={mapEvents}
            eventsLoading={mapEventsLoading || (!mapRequested.current && mapEvents.length === 0)}
            eventsError={mapEventsError}
            onRetryEvents={loadMapEvents}
            onOpenEvent={(ev) => setSelectedEvent(ev)}
            wishlist={wishlist}
            onToggleWishlist={toggleWishlist}
            onGoToGroupBooking={(ev) => void openGroupBookingFor(ev)}
          />
        )}

        {/* [P] 일반예매: 티켓팅과 같은 모양의 목록. 좌석 지정은 티켓팅 상세(대기실 없음), 인원 예약은 행사 상세로 */}
        {activeTab === 'general-booking' && !selectedEvent && (
          <TicketingView kind="general" onOpen={id => { ticketingFromGeneral.current = true; setActiveTab('ticketing'); navigateTicketing(String(id)); }}
            onOpenEntry={openEventById} wishlistEventIds={wishlist}
            signedIn={Boolean(currentUser)} onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }} />
        )}

        {activeTab === 'ticketing' && !selectedEvent && (ticketingId
          ? <TicketingDetailPage key={ticketingId} ticketingId={ticketingId} signedIn={Boolean(currentUser)}
            onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }}
            backLabel={ticketingFromGeneral.current ? '일반예매 목록' : '티켓팅 목록'}
            onBack={() => {
              if (ticketingFromGeneral.current) { ticketingFromGeneral.current = false; handleTabChange('general-booking'); }
              else navigateTicketing(null);
            }}
            onOpenCheckin={currentUser?.role === 'organizer' ? () => openCheckin(ticketingId) : undefined}
            initialGroup={ticketingGroup} onGroupChange={setTicketingGroup}
            onSelectRound={(id, replace) => navigateTicketing(String(id), null, replace, replace && ticketingEnter)}
            enterBooking={ticketingEnter} onEnterHandled={clearTicketingEnter} />
          : <TicketingView onOpen={id => { ticketingFromGeneral.current = false; navigateTicketing(String(id)); }} wishlistEventIds={wishlist}
            signedIn={Boolean(currentUser)} onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }} />)}

        {/* [T-09][T-10][T-16][T-21] 내 티켓 */}
        {activeTab === 'my-tickets' && !selectedEvent && (currentUser
          ? <MyTicketsPage />
          : <MyTicketsLoginPrompt onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }} />)}

        {/* [F] 팬 펀딩 목록·상세, 내 펀딩 후원 */}
        {activeTab === 'funding' && !selectedEvent && (
          <FundingView key={fundingViewKey} signedIn={Boolean(currentUser)} onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }} />
        )}
        {activeTab === 'my-fundings' && !selectedEvent && (currentUser
          ? <MyFundingPledgesPage onOpenFunding={openFunding} />
          : <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">로그인하면 후원한 펀딩을 볼 수 있어요.</p>)}
        {/* [B-04][E-04] 내 숙소 예약 · 찜한 상품 */}
        {activeTab === 'my-stays' && !selectedEvent && (currentUser
          ? <MyStaysPage />
          : <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">로그인하면 숙소 예약과 찜한 상품을 볼 수 있어요.</p>)}

        {/* [T-16] 관계자 검표 */}
        {activeTab === 'checkin' && !selectedEvent && ticketingId && (
          <TicketCheckinPage key={ticketingId} ticketingId={ticketingId} onBack={() => navigateTicketing(ticketingId)} />
        )}

        {/* ================= VIEW 4: 모임 방 (GATHERINGS / 언제 볼래) ================= */}
        {/* 준비 중인 기능은 주소(?tab=)로 직접 들어와도 안내만 보여 준다 (featureFlags.ts) */}
        {activeTab === 'gatherings' && !FEATURES.gatherings && <ComingSoonNotice title="동행 모임" />}
        {activeTab === 'gatherings' && FEATURES.gatherings && (
          <GatheringsView
            events={homeEvents}
            onOpenEvent={(ev) => setSelectedEvent(ev)}
          />
        )}

        {/* ================= VIEW 5: 내 티켓북 & 결산 (TICKETBOOK / RECAP) ================= */}
        {activeTab === 'ticketbook' && (
          <CultureRecipe
            signedIn={Boolean(currentUser)}
            onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }}
            onOpenMyTickets={() => handleTabChange('my-tickets')}
          />
        )}

        {/* [M-05] 내 정보 · 비밀번호 변경 · 소셜 연결 · 탈퇴 */}
        {activeTab === 'my' && !selectedEvent && (currentUser
          ? <MyInfoPage
              user={currentUser}
              initialLinkResult={socialLinkResult}
              onLinkResultShown={clearSocialLinkResult}
              onProfileChanged={refreshMe}
              onWithdrawn={(message) => {
                setCurrentUser(null);
                handleTabChange('explore');
                alert(message);
              }}
            />
          : <p className="rounded-xl border border-stone-200 bg-white p-6 text-center text-sm text-stone-600">로그인하면 내 정보를 볼 수 있어요.</p>)}

        {/* ================= VIEW 6: 취향 월드컵 (TASTE WORLDCUP) ================= */}
        {activeTab === 'taste' && (
          <div className="py-4">
            <TasteWorldcupModal
              isOpen={true}
              onClose={() => {
                setRecommendRefresh((n) => n + 1);
                setActiveTab('explore');
              }}
              onOpenEvent={(ev) => setSelectedEvent(ev)}
              onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }}
            />
          </div>
        )}

        {/* ================= VIEW 7: 취소표 대기 · 추첨 응모 (WAITLIST) ================= */}
        {/* 추첨 당첨 결제·포기·응모 취소는 이 화면에만 있어서, 취소표 대기가 준비 중이어도 추첨 부분은 연다 */}
        {activeTab === 'waitlist' && (
          <WaitlistView
            showWaitlist={FEATURES.waitlist}
            signedIn={Boolean(currentUser)}
            onLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }}
            onOpenTicketing={(id) => { setActiveTab('ticketing'); navigateTicketing(String(id)); }}
          />
        )}

        {/* ================= VIEW 8: 관심 목록 (WISHLIST) ================= */}
        {activeTab === 'wishlist' && (wishlistReady ? (
          <WishlistView
            events={wishlistEvents}
            onToggleWishlist={toggleWishlist}
            onOpenEvent={(ev) => setSelectedEvent(ev)}
            onGoToGroupBooking={(ev) => void openGroupBookingFor(ev)}
            onGoToExplore={() => handleTabChange('explore')}
            onOpenFunding={openFunding}
          />
        ) : !currentUser ? (
          <button type="button" className="underline" onClick={() => { setAuthModalTab('login'); setAuthModalOpen(true); }}>
            로그인하고 찜 목록 보기
          </button>
        ) : currentUser.suspended ? (
          <p>이용이 제한된 계정에서는 찜 목록을 볼 수 없어요.</p>
        ) : !wishlistError && <p role="status">찜 목록을 불러오는 중…</p>)}

        {/* ================= VIEW 9: 통합 검색 (SEARCH - 화면 중앙 전환) ================= */}
        {activeTab === 'search' && (
          <SearchView
            onOpenDetail={(target) => {
              setSelectedEvent(target);
              window.scrollTo({ top: 0, behavior: 'instant' });
            }}
            onBackToExplore={() => setActiveTab('explore')}
            wishlist={wishlist}
            onToggleWishlist={toggleWishlist}
            initialQuery={searchQuery}
            signedIn={Boolean(currentUser)}
          />
        )}

        {/* ================= VIEW 11: 관리자 콘솔 ([A] 파트 1) ================= */}
        {activeTab === 'admin' && <AdminConsole isAdmin={currentUser?.role === 'admin'} />}

        {/* ================= VIEW 12: 관계자 센터 ([M-08] 파트 1) ================= */}
        {activeTab === 'partner' && <PartnerConsole key={partnerSection ?? 'events'} user={currentUser} onOpenRegistration={openRegistration}
          initialSection={partnerSection ?? undefined}
          onEditTicketing={openTicketingEdit}
          onOpenEvent={(id) => {
            // [P] 내 행사 → 상세. 공개되지 않은 행사면 openEventById가 안내한다
            void openEventById(id);
            return true;
          }} />}

        {/* ================= VIEW 10: AI 도우미 ([S] 행사 찾기 + 이용 안내, 비회원도 쓴다) ================= */}
        {activeTab === 'aisearch' && (
          <AssistantChatView
            onOpenDetail={openEventFromAssistant}
            wishlist={wishlist}
            onToggleWishlist={toggleWishlist}
            onLink={openAssistantLink}
          />
        )}

          </>
        )}

        </ChunkBoundary>
      </main>
      </PageShell>

      {/* [M-10] 메일 링크로 들어온 경우 인증 결과 */}
      {verifyToken && (
        <ModalLayer open label="이메일 인증 결과">
        <VerifyEmailResultDialog
          token={verifyToken}
          isLoggedIn={Boolean(currentUser)}
          onDone={() => {
            setVerifyToken(null);
            refreshMe();
          }}
          onOpenLogin={() => {
            setVerifyToken(null);
            setAuthModalTab('login');
            setAuthModalOpen(true);
          }}
        />
        </ModalLayer>
      )}

      {/* ================= FULL INTERACTIVE MODALS ================= */}

      {/* 1. End-User Booking Flow: Queue (T-18) -> Seats (T-06) -> Pay (T-07) -> Complete (T-08) */}
      {/* 닫혀 있을 때도 붙어 있어야 새로고침 뒤 단계 정리(sessionStorage)가 예전과 같다. 조각만 늦게 받는다 */}
      <ModalLayer open={bookingFlowOpen} label="예매">
      <ChunkBoundary variant="overlay">
      <BookingFlowModal
        isOpen={bookingFlowOpen}
        onClose={() => setBookingFlowEvent(null)}
        event={bookingFlowEvent}
        onViewMobileTicket={() => {
          setBookingFlowEvent(null);
          setMobileTicketEvent(bookingFlowEvent);
          setMobileTicketOpen(true);
        }}
      />
      </ChunkBoundary>
      </ModalLayer>

      {/* 3. [T-20] 그룹 예매는 티켓팅 상세의 그룹 예매 화면(TicketingGroupBooking)에서 한다. 연결된 티켓팅이 없으면 안내만 */}
      {groupNotice && (
        <div role="alert" className="fixed inset-x-4 bottom-4 z-50 mx-auto flex max-w-md items-start gap-3 rounded-xl border border-stone-300 bg-white p-4 text-sm text-stone-800 shadow-lg">
          <p className="min-w-0 flex-1 break-words">{groupNotice}</p>
          <button type="button" aria-label="닫기" onClick={() => setGroupNotice(null)}
            className="shrink-0 cursor-pointer rounded-full p-1 text-stone-500 hover:bg-stone-100">
            <X className="w-4 h-4" />
          </button>
        </div>
      )}

      {/* 4. Mobile Ticket Modal with 30s rotating QR (T-16, T-21) */}
      {mobileTicketMounted && (
        <ModalLayer open={mobileTicketOpen} label="모바일 티켓">
        <ChunkBoundary variant="overlay">
          <MobileTicketModal
            isOpen={mobileTicketOpen}
            onClose={() => setMobileTicketOpen(false)}
            event={mobileTicketEvent}
          />
        </ChunkBoundary>
        </ModalLayer>
      )}

      {/* 6. Taste Worldcup Modal (R-08) */}
      {tasteWorldcupMounted && <ModalLayer open={tasteWorldcupOpen} label="취향 월드컵"><ChunkBoundary variant="overlay">
      <TasteWorldcupModal
        isOpen={tasteWorldcupOpen}
        onClose={() => {
          setTasteWorldcupOpen(false);
          setRecommendRefresh((n) => n + 1);
        }}
        onOpenEvent={(ev) => {
          setTasteWorldcupOpen(false);
          setSelectedEvent(ev);
        }}
        onLogin={() => {
          setTasteWorldcupOpen(false);
          setAuthModalTab('login');
          setAuthModalOpen(true);
        }}
      />
      </ChunkBoundary></ModalLayer>}

      {/* [R-02] 관심사 고르기 (가입 직후 안내 / 내 메뉴) */}
      {currentUser && preferenceMounted && (
        <ChunkBoundary variant="overlay">
        <PreferencePicker
          isOpen={preferenceOpen !== null}
          onboarding={preferenceOpen === 'onboarding'}
          onClose={closePreferences}
          onSaved={() => {
            closePreferences();
            setRecommendRefresh((n) => n + 1);
          }}
        />
        </ChunkBoundary>
      )}

      {/* 7. Specification Screen Navigator Drawer (All 75 screens in v1.6 spec) */}
      {specDrawerMounted && (
        <ModalLayer open={specDrawerOpen} label="화면 안내">
        <ChunkBoundary variant="overlay">
          <SpecNavDrawer
            isOpen={specDrawerOpen}
            onClose={() => setSpecDrawerOpen(false)}
            onNavigateToScreen={handleSpecScreenNavigate}
          />
        </ChunkBoundary>
        </ModalLayer>
      )}

      {/* [T-07][T-21] 토스 결제창에서 돌아왔을 때 승인·결과 표시 */}
      <PaymentReturnDialog />

      {/* [M-03] 비밀번호 재설정 메일 링크(?resetToken=)로 들어온 경우 */}
      <PasswordResetDialog onOpenLogin={() => { setAuthModalTab('login'); setAuthModalOpen(true); }} />

      {/* 8. Auth Modal (회원가입 & 로그인) */}
      {/* [M-09] 소셜 가입·로그인 구분 확인 */}
      {socialPending && (
        <ChunkBoundary variant="overlay">
        <SocialPendingDialog
          pending={socialPending}
          onConfirmed={(user) => {
            setSocialPending(null);
            setCurrentUser(user);
          }}
          onClose={() => setSocialPending(null)}
        />
        </ChunkBoundary>
      )}

      {/* [M-09] 소셜 가입 직후: 약관·휴대폰 등 추가 정보를 받을 때까지 이 창을 띄운다 */}
      {currentUser?.profileRequired && (
        <ModalLayer open label="추가 정보 입력">
        <ChunkBoundary variant="overlay">
        <SocialProfileModal
          user={currentUser}
          onDone={(user) => setCurrentUser(user)}
          onLogout={logoutToHome}
        />
        </ChunkBoundary>
        </ModalLayer>
      )}

      {authModalMounted && <ModalLayer open={authModalOpen} label="로그인 · 회원가입"><ChunkBoundary variant="overlay">
      <AuthModal
        isOpen={authModalOpen}
        onClose={() => {
          setAuthModalOpen(false);
          setAuthModalError(null);
        }}
        initialTab={authModalTab}
        initialError={authModalError}
        onLoginSuccess={(user) => {
          // 다른 계정으로 바꿔 로그인하면 메인으로, 로그인 안 된 상태였거나 같은 계정이면 보던 화면 그대로
          const switched = currentUser !== null && currentUser.memberId !== user.memberId;
          setCurrentUser(user);
          setAuthModalOpen(false);
          if (switched) goHome();
        }}
      />
      </ChunkBoundary></ModalLayer>}

      <PageShell blocked={appModalOpen}>
      {/* [S] 모든 화면의 AI 도우미 버튼 (도우미 전체 화면에서는 감춘다) */}
      <AssistantLauncher
        hidden={activeTab === 'aisearch'}
        onOpenDetail={openEventFromAssistant}
        wishlist={wishlist}
        onToggleWishlist={toggleWishlist}
        onLink={openAssistantLink}
      />

      {/* Footer */}
      <footer className="mt-auto border-t border-stone-200 bg-white py-6 px-4 text-center text-xs text-stone-500 space-y-1">
        <p className="font-bold text-stone-800">
          팝콘 (POP-CON: Pop &amp; Connect)
        </p>
        <p className="text-[11px] text-stone-400">
          공연 · 영화 · 전시 · 팝업스토어 · 콜라보카페 · 축제 통합 예매 &amp; 실시간 동행
        </p>
      </footer>
      </PageShell>

    </div>
  );
}
