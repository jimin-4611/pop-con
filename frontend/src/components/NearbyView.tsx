import React, { useState, useMemo, useEffect, useRef, useCallback } from 'react';
import { CultureEvent, EventCategory } from '../types';
import {
  CalendarDays,
  ChevronDown,
  Compass,
  ExternalLink,
  Loader2,
  MapPin,
  RotateCcw,
  Search,
  Sparkles,
  Ticket,
  X,
} from 'lucide-react';
import { EventCard } from './EventCard';
import { Pagination } from './Pagination';

interface NearbyViewProps {
  events: CultureEvent[];
  eventsLoading: boolean;
  eventsError: string | null;
  onRetryEvents: () => void;
  onOpenEvent: (event: CultureEvent) => void;
  wishlist: number[];
  onToggleWishlist: (id: number) => void;
  onGoToGroupBooking: (event: CultureEvent) => void;
}

/** 장소 좌표가 있는 행사. 좌표가 없는 행사는 지도에 올리지 않는다 (위치를 추측하지 않음). */
type LocatedEvent = CultureEvent & { lat: number; lng: number };

function matchesEventSearch(event: CultureEvent, query: string): boolean {
  return [event.title, event.spot, ...event.tags].some((text) => text.toLowerCase().includes(query));
}

const RESULTS_PER_PAGE = 12;

function hasCoords(ev: CultureEvent): ev is LocatedEvent {
  return ev.lat != null && ev.lng != null;
}

// Haversine distance (km)
function getDistanceKm(lat1: number, lng1: number, lat2: number, lng2: number): number {
  const R = 6371;
  const dLat = ((lat2 - lat1) * Math.PI) / 180;
  const dLng = ((lng2 - lng1) * Math.PI) / 180;
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos((lat1 * Math.PI) / 180) *
      Math.cos((lat2 * Math.PI) / 180) *
      Math.sin(dLng / 2) *
      Math.sin(dLng / 2);
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function formatShortDistance(km: number): string {
  if (km < 1) return `${Math.max(50, Math.round(km * 1000))}m`;
  return `${km.toFixed(1)}km`;
}

function formatWalkOrTransit(km: number): string {
  if (km < 1.2) {
    const mins = Math.max(1, Math.round((km * 1000) / 70));
    return `도보 ${mins}분 (${Math.max(50, Math.round(km * 1000))}m)`;
  }
  if (km < 25) {
    const mins = Math.max(8, Math.round(km * 2.5 + 4));
    return `대중교통 ${mins}분 (${km.toFixed(1)}km)`;
  }
  return `${km.toFixed(0)}km (광역)`;
}

const HOTSPOT_PRESETS = [
  { id: 'all_seoul', name: '서울 전역', lat: 37.5425, lng: 127.0573, defaultRadius: 0 },
  { id: '성수', name: '성수 · 서울숲', lat: 37.5425, lng: 127.0573, defaultRadius: 3000 },
  { id: '더현대', name: '더현대 여의도', lat: 37.5258, lng: 126.9284, defaultRadius: 3000 },
  { id: '홍대', name: '홍대 · 연남', lat: 37.5546, lng: 126.9235, defaultRadius: 3000 },
  { id: '잠실', name: '잠실 · 샤롯데', lat: 37.5113, lng: 127.0998, defaultRadius: 3000 },
  { id: '신도림', name: '신도림 디큐브', lat: 37.5089, lng: 126.8891, defaultRadius: 5000 },
  { id: '광화문', name: '광화문 · 대학로', lat: 37.5758, lng: 126.9825, defaultRadius: 3000 },
  { id: '한남', name: '한남 · 도산', lat: 37.5254, lng: 127.0355, defaultRadius: 3000 },
  { id: '서초', name: '서초 · 예술의전당', lat: 37.4789, lng: 127.0125, defaultRadius: 5000 },
  { id: '부산', name: '부산 광안리', lat: 35.1532, lng: 129.1186, defaultRadius: 5000 },
];

const EXTRA_PLACE_KEYWORDS: { keywords: string[]; name: string; lat: number; lng: number }[] = [
  { keywords: ['코엑스', '삼성역', '강남역'], name: '삼성역 · 코엑스', lat: 37.5126, lng: 127.0588 },
  { keywords: ['ddp', '동대문'], name: '동대문 DDP', lat: 37.5668, lng: 127.0096 },
  { keywords: ['용산', '아이파크'], name: '용산 아이파크몰', lat: 37.5298, lng: 126.9647 },
  { keywords: ['올림픽공원', 'kspo'], name: '올림픽공원 KSPO', lat: 37.5194, lng: 127.1275 },
  { keywords: ['블루스퀘어', '한강진'], name: '한강진 블루스퀘어', lat: 37.5408, lng: 127.0026 },
  { keywords: ['명동', '을지로', '서울역'], name: '을지로 · 명동', lat: 37.5665, lng: 126.9780 },
];

const CATEGORY_FILTERS: { id: EventCategory; label: string; dotColor?: string }[] = [
  { id: 'all', label: '전체' },
  { id: 'popup', label: '팝업스토어', dotColor: '#e11d48' },
  { id: 'performance', label: '공연·뮤지컬', dotColor: '#7e22ce' },
  { id: 'exhibition', label: '전시', dotColor: '#059669' },
  { id: 'collab_cafe', label: '콜라보카페', dotColor: '#ea580c' },
  { id: 'movie', label: '영화', dotColor: '#0284c7' },
  { id: 'festival', label: '축제', dotColor: '#d97706' },
];

const RADIUS_OPTIONS = [
  { label: '전체', meters: 0 },
  { label: '500m', meters: 500 },
  { label: '1km', meters: 1000 },
  { label: '3km', meters: 3000 },
  { label: '5km', meters: 5000 },
];

export const NearbyView: React.FC<NearbyViewProps> = ({
  events,
  eventsLoading,
  eventsError,
  onRetryEvents,
  onOpenEvent,
  wishlist,
  onToggleWishlist,
  onGoToGroupBooking,
}) => {
  const iframeRef = useRef<HTMLIFrameElement>(null);
  const resultsRef = useRef<HTMLElement>(null);

  const [activeSpotId, setActiveSpotId] = useState<string>('성수');
  const [myLocation, setMyLocation] = useState<{ lat: number; lng: number; label: string }>({
    lat: 37.5425,
    lng: 127.0573,
    label: '성수 · 서울숲',
  });
  const [mapCenter, setMapCenter] = useState<{ lat: number; lng: number; focusEvent?: boolean }>({
    lat: 37.5425,
    lng: 127.0573,
  });
  const [radiusMeters, setRadiusMeters] = useState<number>(3000);
  const [categoryFilter, setCategoryFilter] = useState<EventCategory>('all');
  const [sortBy, setSortBy] = useState<'distance' | 'popular'>('distance');
  const [selectedEventId, setSelectedEventId] = useState<number | null>(null);

  const [searchQuery, setSearchQuery] = useState('');
  const [eventSearch, setEventSearch] = useState('');
  const [eventDate, setEventDate] = useState('');
  const [page, setPage] = useState(1);
  const [isLocating, setIsLocating] = useState(false);
  const [isSearchingMap, setIsSearchingMap] = useState(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [mapReady, setMapReady] = useState(false);
  // 지도 주소는 처음 위치로 한 번만 정한다. 이후 이동은 POPCON_EXPLORE_UPDATE 메시지로 보낸다 (주소가 바뀌면 지도·타일을 처음부터 다시 받는다)
  const [mapSrc] = useState(() => `${import.meta.env.BASE_URL}explore-map.html?lat=${myLocation.lat}&lng=${myLocation.lng}&zoom=14`);

  // 각 행사에 좌표 및 현재 기준점으로부터 거리 부여
  const locatedEvents = useMemo(() => events.filter(hasCoords), [events]);

  const eventsWithDistance = useMemo(() => {
    return locatedEvents.map((ev) => {
      const distanceKm = getDistanceKm(myLocation.lat, myLocation.lng, ev.lat, ev.lng);
      return {
        event: ev,
        distanceKm,
        distanceShort: formatShortDistance(distanceKm),
        distanceWalk: formatWalkOrTransit(distanceKm),
      };
    });
  }, [locatedEvents, myLocation]);

  // 반경 · 카테고리 · 정렬 적용
  const filteredItems = useMemo(() => {
    const list = eventsWithDistance.filter((item) => {
      if (eventSearch && !matchesEventSearch(item.event, eventSearch)) return false;
      if (
        eventDate &&
        (!item.event.startDate ||
          !item.event.endDate ||
          eventDate < item.event.startDate ||
          eventDate > item.event.endDate)
      ) {
        return false;
      }
      if (categoryFilter !== 'all' && item.event.category !== categoryFilter) return false;
      if (radiusMeters > 0 && item.distanceKm * 1000 > radiusMeters) return false;
      return true;
    });

    list.sort((a, b) => {
      if (sortBy === 'distance') return a.distanceKm - b.distanceKm;
      return (a.event.ranking || 99) - (b.event.ranking || 99);
    });

    return list;
  }, [eventsWithDistance, categoryFilter, eventDate, eventSearch, radiusMeters, sortBy]);

  useEffect(() => setPage(1), [filteredItems]);
  const totalPages = Math.max(1, Math.ceil(filteredItems.length / RESULTS_PER_PAGE));
  const currentPage = Math.min(page, totalPages);
  const pageItems = filteredItems.slice((currentPage - 1) * RESULTS_PER_PAGE, currentPage * RESULTS_PER_PAGE);

  const selectedItem = filteredItems.find((item) => item.event.id === selectedEventId);
  const selectedEvent = selectedItem?.event;
  const activePresetId = HOTSPOT_PRESETS.some((spot) => spot.id === activeSpotId) ? activeSpotId : '';

  const hasActiveFilters = Boolean(
    eventSearch || eventDate || categoryFilter !== 'all' || radiusMeters !== 3000 || activeSpotId !== '성수'
  );

  const activeRadiusLabel =
    RADIUS_OPTIONS.find((opt) => opt.meters === radiusMeters)?.label ?? '전체';

  const sendMapUpdate = useCallback(
    (flyTo: boolean, overrideCenter?: { lat: number; lng: number; focusEvent?: boolean }) => {
      const win = iframeRef.current?.contentWindow;
      if (!win) return;
      const center = overrideCenter || mapCenter;

      win.postMessage(
        {
          type: 'POPCON_EXPLORE_UPDATE',
          flyTo,
          payload: {
            centerLat: center.lat,
            centerLng: center.lng,
            focusEvent: !!center.focusEvent,

            myLat: myLocation.lat,
            myLng: myLocation.lng,
            myLabel: myLocation.label,
            radiusMeters,
            selectedEventId: selectedItem?.event.id ?? null,
            events: filteredItems.map((item) => ({
              id: item.event.id,
              title: item.event.title,
              category: item.event.category,
              categoryName: item.event.categoryName,
              lat: item.event.lat,
              lng: item.event.lng,
              spot: item.event.spot,
              dDay: item.event.dDay,
              distanceText: item.distanceShort,
            })),
          },
        },
        window.location.origin
      );
    },
    [filteredItems, mapCenter, myLocation, radiusMeters, selectedItem]
  );

  // 지도 iframe 준비 또는 필터 변경 시 마커 동기화
  const shouldFlyNextRef = useRef(true);
  const pinRequestSeqRef = useRef(0);
  useEffect(() => {
    if (!mapReady) return;
    sendMapUpdate(shouldFlyNextRef.current);
    shouldFlyNextRef.current = false;
  }, [mapReady, filteredItems, myLocation, radiusMeters, selectedEventId, mapCenter, sendMapUpdate]);

  // 브라우저 GPS 내 주변 찾기
  const handleFindMyLocation = useCallback(() => {
    if (typeof window === 'undefined' || !navigator.geolocation) {
      setStatusMessage('이 브라우저에서는 GPS를 지원하지 않아 성수역 기준으로 탐색합니다.');
      return;
    }

    setIsLocating(true);
    setStatusMessage('현재 GPS 위치를 확인하는 중...');

    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const lat = parseFloat(pos.coords.latitude.toFixed(5));
        const lng = parseFloat(pos.coords.longitude.toFixed(5));
        setIsLocating(false);
        setActiveSpotId('gps');
        setEventSearch('');
        setSelectedEventId(null);
        setMyLocation({ lat, lng, label: '내 현재 위치' });
        setMapCenter({ lat, lng });

        const nearbyCount = locatedEvents.filter((ev) => getDistanceKm(lat, lng, ev.lat, ev.lng) <= 5).length;

        shouldFlyNextRef.current = true;
        if (nearbyCount === 0) {
          setRadiusMeters(0);
          setStatusMessage('5km 안에 행사가 없어 전체 거리로 넓혔어요.');
        } else {
          setRadiusMeters(5000);
          setStatusMessage(null);
        }
      },
      () => {
        setIsLocating(false);
        shouldFlyNextRef.current = true;
        setMapCenter({ lat: myLocation.lat, lng: myLocation.lng });
        sendMapUpdate(true, { lat: myLocation.lat, lng: myLocation.lng });
        setStatusMessage('현재 위치를 확인하지 못했어요. 지역을 선택해서 탐색할 수 있어요.');
      },
      { enableHighAccuracy: true, timeout: 6000, maximumAge: 60000 }
    );
  }, [locatedEvents, myLocation, sendMapUpdate]);

  // iframe으로부터 오는 이벤트 수신
  useEffect(() => {
    const onMsg = (e: MessageEvent) => {
      if (e.origin !== window.location.origin || e.source !== iframeRef.current?.contentWindow) return;
      if (!e.data || !e.data.type) return;

      if (e.data.type === 'POPCON_EXPLORE_READY') {
        shouldFlyNextRef.current = true;
        setMapReady(true);
      } else if (e.data.type === 'POPCON_EXPLORE_SELECT_EVENT') {
        const id = Number(e.data.eventId);
        const index = filteredItems.findIndex((item) => item.event.id === id);
        if (index >= 0) {
          shouldFlyNextRef.current = false;
          setSelectedEventId(id);
          setPage(Math.floor(index / RESULTS_PER_PAGE) + 1);
          setStatusMessage(null);
        }
      } else if (e.data.type === 'POPCON_EXPLORE_MAP_CLICKED') {
        const { lat, lng, label } = e.data;
        const seq = ++pinRequestSeqRef.current;
        setActiveSpotId('custom_pin');
        setEventSearch('');
        setSelectedEventId(null);
        setMyLocation({ lat, lng, label: label || '선택한 위치' });
        shouldFlyNextRef.current = false;
        setMapCenter({ lat, lng });
        setStatusMessage(null);

        fetch(
          `https://nominatim.openstreetmap.org/reverse?format=json&lat=${lat}&lon=${lng}&zoom=16&accept-language=ko`
        )
          .then((res) => (res.ok ? res.json() : null))
          .then((data) => {
            if (!data || pinRequestSeqRef.current !== seq) return;
            const addr = data.address || {};
            const shortName =
              addr.quarter ||
              addr.neighbourhood ||
              addr.suburb ||
              addr.borough ||
              addr.city_district ||
              addr.road ||
              (typeof data.display_name === 'string' ? data.display_name.split(',')[0] : '');
            if (shortName) {
              setMyLocation((prev) =>
                prev.lat === lat && prev.lng === lng ? { ...prev, label: shortName } : prev
              );
            }
          })
          .catch(() => {
            // 역지오코딩 실패 시 기본 라벨('선택한 위치') 유지
          });
      } else if (e.data.type === 'POPCON_EXPLORE_MAP_MOVED') {
        const { lat, lng, label } = e.data;
        setActiveSpotId('custom_map');
        setEventSearch('');
        setSelectedEventId(null);
        setMyLocation({ lat, lng, label: label || '지도 선택 중심' });
        shouldFlyNextRef.current = true;
        setMapCenter({ lat, lng });
        setStatusMessage(null);
      } else if (e.data.type === 'POPCON_EXPLORE_REQUEST_MY_LOCATION') {
        handleFindMyLocation();
      }
    };

    window.addEventListener('message', onMsg);
    return () => window.removeEventListener('message', onMsg);
  }, [filteredItems, handleFindMyLocation]);

  // 핫스팟 거점 클릭
  const handleSelectHotspot = (spot: (typeof HOTSPOT_PRESETS)[number]) => {
    setActiveSpotId(spot.id);
    setEventSearch('');
    setSelectedEventId(null);
    setMyLocation({ lat: spot.lat, lng: spot.lng, label: spot.name });
    shouldFlyNextRef.current = true;
    setMapCenter({ lat: spot.lat, lng: spot.lng });
    setRadiusMeters(spot.defaultRadius);
    setStatusMessage(null);
  };

  // 필터 초기화
  const handleResetFilters = () => {
    const defaultSpot = HOTSPOT_PRESETS[1]; // 성수 · 서울숲
    setSearchQuery('');
    setEventSearch('');
    setEventDate('');
    setCategoryFilter('all');
    setSelectedEventId(null);
    setStatusMessage(null);
    handleSelectHotspot(defaultSpot);
  };

  // 리스트/카드에서 행사 선택 시 지도로 이동
  const handleFocusEventOnMap = (ev: LocatedEvent) => {
    setSelectedEventId(ev.id);
    shouldFlyNextRef.current = true;
    setMapCenter({ lat: ev.lat, lng: ev.lng, focusEvent: true });
    setStatusMessage(null);
  };

  // 지도 찾기 통합 검색 (행사명 -> 내장 지역 -> OpenStreetMap 지오코딩)
  const handleMapSearch = async (e: React.FormEvent) => {
    e.preventDefault();
    const q = searchQuery.trim().toLowerCase();
    if (!q) return;

    // 1. 행사명 / 장소명 / 태그 매칭
    const matchedEvent = locatedEvents.find((event) => matchesEventSearch(event, q));
    if (matchedEvent) {
      setEventSearch(q);
      setRadiusMeters(0);
      setCategoryFilter('all');
      setSelectedEventId(matchedEvent.id);
      shouldFlyNextRef.current = true;
      setMapCenter({ lat: matchedEvent.lat, lng: matchedEvent.lng, focusEvent: true });
      setStatusMessage(null);
      return;
    }

    // 2. 핫스팟 및 주요 역 사전 매칭
    const presetHit = HOTSPOT_PRESETS.find(
      (s) => s.id !== 'all_seoul' && (s.name.toLowerCase().includes(q) || s.id.toLowerCase().includes(q))
    );
    if (presetHit) {
      handleSelectHotspot(presetHit);
      return;
    }

    const extraHit = EXTRA_PLACE_KEYWORDS.find(
      (p) => p.keywords.some((k) => q.includes(k)) || p.name.toLowerCase().includes(q)
    );
    if (extraHit) {
      setActiveSpotId('search');
      setEventSearch('');
      setSelectedEventId(null);
      setMyLocation({ lat: extraHit.lat, lng: extraHit.lng, label: extraHit.name });
      shouldFlyNextRef.current = true;
      setMapCenter({ lat: extraHit.lat, lng: extraHit.lng });
      setRadiusMeters(5000);
      setStatusMessage(null);
      return;
    }

    // 3. OpenStreetMap Nominatim 지오코딩
    setIsSearchingMap(true);
    try {
      const res = await fetch(
        `https://nominatim.openstreetmap.org/search?format=json&q=${encodeURIComponent(searchQuery.trim())}&countrycodes=kr&limit=1`
      );
      const data = await res.json();
      if (data && data.length > 0) {
        const lat = parseFloat(data[0].lat);
        const lng = parseFloat(data[0].lon);
        const label = data[0].display_name.split(',')[0];
        setActiveSpotId('search');
        setEventSearch('');
        setSelectedEventId(null);
        setMyLocation({ lat, lng, label });

        const nearbyCount = locatedEvents.filter((ev) => getDistanceKm(lat, lng, ev.lat, ev.lng) <= 5).length;

        shouldFlyNextRef.current = true;
        setMapCenter({ lat, lng });
        setRadiusMeters(nearbyCount > 0 ? 5000 : 0);
        setStatusMessage(nearbyCount > 0 ? null : '5km 안에 행사가 없어 전체 거리로 넓혔어요.');
      } else {
        setStatusMessage(`‘${searchQuery.trim()}’ 검색 결과가 없어요.`);
      }
    } catch {
      setStatusMessage('장소를 검색하지 못했어요. 다른 지역을 선택하거나 다시 검색해 주세요.');
    } finally {
      setIsSearchingMap(false);
    }
  };

  return (
    <div className="space-y-7 pb-10">
      {/* Header Row */}
      <header className="flex items-center gap-2">
        <h1 className="text-2xl font-black tracking-tight text-stone-950 sm:text-[1.7rem]">
          지도 탐색
        </h1>
        {!eventsLoading && !eventsError && (
          <span className="inline-flex items-center rounded-full bg-amber-100 px-2.5 py-0.5 text-xs font-extrabold text-amber-900">
            {filteredItems.length}개 스팟
          </span>
        )}
      </header>

      {/* Main Map & Integrated Filter Card */}
      <section
        aria-label="지도에서 행사 탐색"
        className="overflow-hidden rounded-3xl border border-stone-200/90 bg-white shadow-[0_12px_36px_-18px_rgba(28,25,23,0.16)]"
      >
        {/* Interactive Map Canvas */}
        <div className="relative h-[clamp(22rem,56svh,35rem)] bg-stone-100">
          <iframe
            ref={iframeRef}
            src={mapSrc}
            className="absolute inset-0 h-full w-full border-0"
            title="POP-CON 실시간 지도 탐색"
            onLoad={() => {
              shouldFlyNextRef.current = true;
              setMapReady(true);
              sendMapUpdate(true);
            }}
          />

          {/* Floating Glassmorphic Search Bar */}
          <form
            onSubmit={handleMapSearch}
            className="absolute left-3.5 right-3.5 top-3.5 z-10 flex items-center gap-1.5 rounded-2xl border border-stone-200/80 bg-white/92 p-1.5 shadow-[0_8px_24px_-6px_rgba(28,25,23,0.16)] backdrop-blur-md transition-shadow focus-within:border-amber-400 focus-within:ring-2 focus-within:ring-amber-300/60 sm:right-auto sm:w-[min(26rem,calc(100%-14rem))]"
          >
            <Search className="ml-2.5 size-4 shrink-0 text-stone-400" aria-hidden="true" />
            <input
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              aria-label="지역, 장소, 행사명 검색"
              placeholder="지역, 장소, 행사명 검색"
              className="min-w-0 flex-1 bg-transparent py-1.5 text-sm font-medium text-stone-900 outline-none placeholder:text-stone-400 [&::-webkit-search-cancel-button]:hidden"
            />
            {searchQuery && (
              <button
                type="button"
                aria-label="검색어 지우기"
                onClick={() => {
                  setSearchQuery('');
                  setEventSearch('');
                  setSelectedEventId(null);
                  setStatusMessage(null);
                }}
                className="grid size-7 shrink-0 cursor-pointer place-items-center rounded-full text-stone-400 transition-colors hover:bg-stone-100 hover:text-stone-700"
              >
                <X className="size-3.5" />
              </button>
            )}
            <button
              type="submit"
              disabled={isSearchingMap}
              className="inline-flex shrink-0 cursor-pointer items-center gap-1.5 rounded-xl bg-amber-300 px-3.5 py-2 text-xs font-extrabold text-stone-950 transition-colors hover:bg-amber-400 active:scale-[0.98] disabled:opacity-60"
            >
              {isSearchingMap && <Loader2 className="size-3.5 animate-spin" />}
              {isSearchingMap ? '검색 중' : '검색'}
            </button>
          </form>
        </div>

        {/* Clean Two-Row Filter Toolbar */}
        <div className="space-y-3 border-t border-stone-100 bg-white px-4 py-3.5 sm:px-5 sm:py-4">
          {/* Category Pills */}
          <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5">
            {CATEGORY_FILTERS.map((cat) => {
              const isSelected = categoryFilter === cat.id;
              return (
                <button
                  key={cat.id}
                  type="button"
                  onClick={() => setCategoryFilter(cat.id)}
                  className={`inline-flex shrink-0 cursor-pointer items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-bold transition-all ${
                    isSelected
                      ? 'bg-stone-900 text-white'
                      : 'bg-stone-100/80 text-stone-600 hover:bg-stone-200/70 hover:text-stone-900'
                  }`}
                >
                  {cat.dotColor && (
                    <span
                      className="size-2 rounded-full"
                      style={{ backgroundColor: isSelected ? '#fcd34d' : cat.dotColor }}
                      aria-hidden="true"
                    />
                  )}
                  {cat.label}
                </button>
              );
            })}
          </div>

          {/* Secondary Controls: Region Select + Radius Segmented + Date Picker + Reset */}
          <div className="flex flex-wrap items-center justify-between gap-2.5 border-t border-stone-100 pt-3">
            <div className="flex flex-wrap items-center gap-2.5">
              {/* Custom Styled Region Select */}
              <div className="relative inline-flex items-center">
                <MapPin
                  className="pointer-events-none absolute left-2.5 size-3.5 text-emerald-600"
                  aria-hidden="true"
                />
                <select
                  aria-label="주요 지역"
                  value={activePresetId}
                  onChange={(e) => {
                    const spot = HOTSPOT_PRESETS.find((preset) => preset.id === e.target.value);
                    if (spot) handleSelectHotspot(spot);
                  }}
                  style={{ appearance: 'none', WebkitAppearance: 'none', MozAppearance: 'none' }}
                  className="cursor-pointer appearance-none rounded-xl border border-stone-200 bg-stone-50/70 py-1.5 pl-8 pr-8 text-xs font-bold text-stone-800 outline-none transition-colors hover:border-stone-300 focus:border-amber-400 focus:bg-white"
                >
                  <option value="" disabled>
                    지역 선택
                  </option>
                  {HOTSPOT_PRESETS.map((spot) => (
                    <option key={spot.id} value={spot.id}>
                      {spot.name}
                    </option>
                  ))}
                </select>
                <ChevronDown
                  className="pointer-events-none absolute right-2.5 size-3.5 text-stone-400"
                  aria-hidden="true"
                />
              </div>

              {/* Radius Segmented Pill */}
              <div
                role="group"
                aria-label="검색 반경"
                className="inline-flex items-center rounded-xl bg-stone-100/90 p-0.5"
              >
                {RADIUS_OPTIONS.map((opt) => {
                  const isActive = radiusMeters === opt.meters;
                  return (
                    <button
                      key={opt.meters}
                      type="button"
                      onClick={() => {
                        shouldFlyNextRef.current = true;
                        setRadiusMeters(opt.meters);
                      }}
                      className={`cursor-pointer rounded-[10px] px-2.5 py-1.5 text-xs font-bold transition-all ${
                        isActive
                          ? 'bg-white text-stone-950 shadow-[0_1px_3px_rgba(28,25,23,0.1)]'
                          : 'text-stone-500 hover:text-stone-800'
                      }`}
                    >
                      {opt.label}
                    </button>
                  );
                })}
              </div>

              {/* Date Picker Pill */}
              <div className="inline-flex items-center gap-1">
                <label className="inline-flex cursor-pointer items-center gap-1.5 rounded-xl border border-stone-200 bg-stone-50/70 px-3 py-1.5 text-xs font-semibold text-stone-700 transition-colors focus-within:border-amber-400 focus-within:bg-white hover:border-stone-300">
                  <CalendarDays className="size-3.5 shrink-0 text-stone-400" aria-hidden="true" />
                  <input
                    type="date"
                    aria-label="행사 날짜"
                    value={eventDate}
                    onChange={(e) => setEventDate(e.target.value)}
                    className="bg-transparent text-xs font-semibold text-stone-800 outline-none"
                  />
                </label>
                {eventDate && (
                  <button
                    type="button"
                    aria-label="날짜 지우기"
                    onClick={() => setEventDate('')}
                    className="grid size-7 shrink-0 cursor-pointer place-items-center rounded-lg text-stone-400 hover:bg-stone-100 hover:text-stone-700"
                  >
                    <X className="size-3.5" />
                  </button>
                )}
              </div>
            </div>

            {hasActiveFilters && (
              <button
                type="button"
                onClick={handleResetFilters}
                className="inline-flex cursor-pointer items-center gap-1 rounded-lg px-2.5 py-1.5 text-xs font-bold text-stone-500 transition-colors hover:bg-stone-100 hover:text-stone-900"
              >
                <RotateCcw className="size-3.5" />
                필터 초기화
              </button>
            )}
          </div>

          {statusMessage && (
            <p
              role="status"
              className="flex items-center gap-1.5 rounded-xl bg-amber-50/90 px-3 py-2 text-xs font-medium text-amber-900"
            >
              <Sparkles className="size-3.5 shrink-0 text-amber-600" aria-hidden="true" />
              {statusMessage}
            </p>
          )}
        </div>
      </section>

      {/* Selected Event Spotlight Card */}
      {selectedItem && selectedEvent && (
        <div className="flex flex-col gap-3 rounded-2xl border border-amber-300/80 bg-gradient-to-r from-amber-50/90 via-white to-white p-3.5 shadow-[0_6px_20px_-10px_rgba(217,119,6,0.25)] sm:flex-row sm:items-center sm:justify-between sm:p-4">
          <div className="flex min-w-0 items-center gap-3">
            {selectedEvent.imageUrl ? (
              <img
                src={selectedEvent.imageUrl}
                alt={selectedEvent.title}
                className="size-12 shrink-0 rounded-xl border border-stone-200 object-cover"
              />
            ) : (
              <div className="grid size-12 shrink-0 place-items-center rounded-xl bg-amber-100 text-amber-800">
                <MapPin className="size-5" />
              </div>
            )}
            <div className="min-w-0 space-y-0.5">
              <div className="flex items-center gap-1.5 text-[11px] font-bold">
                <span className="rounded-md bg-stone-900 px-1.5 py-0.5 text-white">
                  {selectedEvent.categoryName}
                </span>
                <span className="text-emerald-700">{selectedItem.distanceWalk}</span>
              </div>
              <p className="truncate text-sm font-black text-stone-950" title={selectedEvent.title}>
                {selectedEvent.title}
              </p>
              {selectedEvent.spot && (
                <p className="truncate text-xs text-stone-500">{selectedEvent.spot}</p>
              )}
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-1.5 sm:shrink-0">
            <button
              type="button"
              onClick={() => onOpenEvent(selectedEvent)}
              className="inline-flex cursor-pointer items-center gap-1.5 rounded-xl bg-stone-900 px-3.5 py-2 text-xs font-bold text-white transition-colors hover:bg-stone-800"
            >
              <Ticket className="size-3.5 text-amber-300" />
              상세 보기
            </button>
            <a
              href={
                'https://map.kakao.com/link/to/' +
                encodeURIComponent(selectedEvent.spot) +
                ',' +
                selectedEvent.lat +
                ',' +
                selectedEvent.lng
              }
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1 rounded-xl border border-stone-200 bg-white px-3 py-2 text-xs font-bold text-stone-700 transition-colors hover:border-stone-300 hover:bg-stone-50"
            >
              카카오맵 <ExternalLink className="size-3 text-stone-400" />
            </a>
            <a
              href={'https://map.naver.com/p/search/' + encodeURIComponent(selectedEvent.spot)}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1 rounded-xl border border-stone-200 bg-white px-3 py-2 text-xs font-bold text-stone-700 transition-colors hover:border-stone-300 hover:bg-stone-50"
            >
              네이버 지도 <ExternalLink className="size-3 text-stone-400" />
            </a>
            <button
              type="button"
              aria-label="선택 닫기"
              onClick={() => setSelectedEventId(null)}
              className="grid size-8 shrink-0 cursor-pointer place-items-center rounded-xl text-stone-400 transition-colors hover:bg-stone-100 hover:text-stone-700"
            >
              <X className="size-4" />
            </button>
          </div>
        </div>
      )}

      {/* Results Section */}
      <section ref={resultsRef} aria-labelledby="nearby-results" className="scroll-mt-24 space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-stone-200/80 pb-3.5">
          <div className="space-y-1">
            <div className="flex items-center gap-2">
              <h2 id="nearby-results" className="text-xl font-black tracking-tight text-stone-950">
                {eventSearch ? `‘${eventSearch}’ 검색 결과` : '주변 행사'}
              </h2>
              {!eventsLoading && !eventsError && (
                <span className="rounded-full bg-stone-200/70 px-2.5 py-0.5 text-xs font-extrabold text-stone-700">
                  {filteredItems.length}건
                </span>
              )}
            </div>
            <p className="flex items-center gap-1.5 text-xs font-medium text-stone-500">
              <MapPin className="size-3.5 text-emerald-600" />
              <span>{myLocation.label} 기준</span>
              {radiusMeters > 0 && <span className="text-stone-400">· 반경 {activeRadiusLabel}</span>}
            </p>
          </div>

          {/* Segmented Sort Toggle (clean, no native select) */}
          <div
            role="group"
            aria-label="결과 정렬"
            className="inline-flex items-center rounded-xl border border-stone-200/80 bg-white p-0.5 shadow-[0_1px_2px_rgba(28,25,23,0.04)]"
          >
            <button
              type="button"
              onClick={() => setSortBy('distance')}
              className={`cursor-pointer rounded-[10px] px-3 py-1.5 text-xs font-bold transition-all ${
                sortBy === 'distance'
                  ? 'bg-stone-900 text-white'
                  : 'text-stone-500 hover:text-stone-900'
              }`}
            >
              가까운 순
            </button>
            <button
              type="button"
              onClick={() => setSortBy('popular')}
              className={`cursor-pointer rounded-[10px] px-3 py-1.5 text-xs font-bold transition-all ${
                sortBy === 'popular'
                  ? 'bg-stone-900 text-white'
                  : 'text-stone-500 hover:text-stone-900'
              }`}
            >
              인기 순
            </button>
          </div>
        </div>

        {eventsError ? (
          <div className="flex flex-col items-center justify-center gap-3 rounded-3xl border border-stone-200/90 bg-white px-6 py-12 text-center shadow-[0_4px_16px_-10px_rgba(28,25,23,0.08)]">
            <div className="grid size-11 place-items-center rounded-2xl bg-stone-100 text-stone-500">
              <MapPin className="size-5" />
            </div>
            <div className="space-y-1">
              <p role="status" className="text-sm font-bold text-stone-800">
                행사 목록을 불러오지 못했어요
              </p>
              <p className="text-xs text-stone-500">
                잠시 후 다시 시도하면 주변 행사를 확인할 수 있어요.
              </p>
            </div>
            <button
              type="button"
              onClick={onRetryEvents}
              className="mt-1 inline-flex cursor-pointer items-center gap-1.5 rounded-full bg-stone-900 px-4 py-2 text-xs font-bold text-white transition-colors hover:bg-stone-800"
            >
              <RotateCcw className="size-3.5" />
              다시 불러오기
            </button>
          </div>
        ) : eventsLoading ? (
          <div role="status" aria-label="행사 목록을 불러오는 중" className="grid grid-cols-2 gap-3 sm:gap-5 lg:grid-cols-3">
            {[0, 1, 2].map((n) => (
              <div
                key={n}
                className="overflow-hidden rounded-2xl border border-stone-200 bg-white p-3 animate-pulse"
              >
                <div className="aspect-[4/3] rounded-xl bg-stone-100" />
                <div className="mt-3 space-y-2">
                  <div className="h-3 w-1/3 rounded bg-stone-100" />
                  <div className="h-4 w-4/5 rounded bg-stone-100" />
                  <div className="h-3 w-2/3 rounded bg-stone-100" />
                </div>
              </div>
            ))}
          </div>
        ) : pageItems.length > 0 ? (
          <>
            <ul className="grid grid-cols-2 gap-3.5 sm:gap-5 lg:grid-cols-3" aria-label="행사 카드 목록">
              {pageItems.map((item) => {
                const isSelected = selectedEventId === item.event.id;
                return (
                  <li key={item.event.id} className="flex min-w-0 flex-col">
                    <EventCard
                      event={item.event}
                      onOpenDetail={onOpenEvent}
                      isLiked={wishlist.includes(item.event.id)}
                      onToggleLike={() => onToggleWishlist(item.event.id)}
                      onBookGroup={() => onGoToGroupBooking(item.event)}
                      walkingDistance={item.distanceWalk}
                      uniform
                    />
                    <button
                      type="button"
                      aria-label={item.event.title + ' 지도에서 보기'}
                      aria-pressed={isSelected}
                      onClick={() => {
                        handleFocusEventOnMap(item.event);
                        iframeRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
                      }}
                      className={`mt-2 inline-flex w-full cursor-pointer items-center justify-center gap-1.5 rounded-xl border px-3 py-2 text-xs font-bold transition-all ${
                        isSelected
                          ? 'border-amber-400 bg-amber-100/90 text-stone-950'
                          : 'border-stone-200/80 bg-white text-stone-600 hover:border-stone-300 hover:bg-stone-50 hover:text-stone-950'
                      }`}
                    >
                      <MapPin className={`size-3.5 ${isSelected ? 'text-amber-700' : 'text-stone-400'}`} />
                      {isSelected ? '지도에서 보는 중' : '지도에서 위치 보기'}
                    </button>
                  </li>
                );
              })}
            </ul>
            <Pagination
              page={currentPage}
              totalPages={totalPages}
              onChange={(next) => {
                setPage(next);
                resultsRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
              }}
            />
          </>
        ) : (
          <div className="flex flex-col items-center justify-center gap-3 rounded-3xl border border-stone-200/90 bg-white px-6 py-12 text-center">
            <div className="grid size-11 place-items-center rounded-2xl bg-stone-100 text-stone-400">
              <Compass className="size-5" />
            </div>
            <div className="space-y-1">
              <p className="text-sm font-bold text-stone-800">조건에 맞는 행사가 없어요</p>
              <p className="text-xs text-stone-500">
                검색 반경을 넓히거나 다른 지역을 선택해 보세요.
              </p>
            </div>
            {radiusMeters > 0 && (
              <button
                type="button"
                onClick={() => {
                  shouldFlyNextRef.current = true;
                  setRadiusMeters(0);
                }}
                className="mt-1 inline-flex cursor-pointer items-center gap-1.5 rounded-full bg-amber-300 px-4 py-2 text-xs font-extrabold text-stone-950 transition-colors hover:bg-amber-400"
              >
                전체 거리로 넓혀서 보기
              </button>
            )}
          </div>
        )}
      </section>
    </div>
  );
};
