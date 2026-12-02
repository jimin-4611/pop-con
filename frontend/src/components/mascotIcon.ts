import { useEffect, useSyncExternalStore } from 'react';
import spring from '../assets/mascot/spring.png';
import summer from '../assets/mascot/summer.png';
import autumn from '../assets/mascot/autumn.png';
import winter from '../assets/mascot/winter.png';
import performance from '../assets/mascot/performance.png';
import movie from '../assets/mascot/movie.png';
import exhibition from '../assets/mascot/exhibition.png';
import popup from '../assets/mascot/popup.png';
import collabCafe from '../assets/mascot/collab_cafe.png';
import festival from '../assets/mascot/festival.png';

export interface MascotIcon { src: string; label: string }

// 3~5월 봄, 6~8월 여름, 9~11월 가을, 12~2월 겨울. 인덱스 = 월(1~12)
const SEASON_BY_MONTH: MascotIcon[] = (() => {
  const seasons: MascotIcon[] = [
    { src: winter, label: '겨울 팝콘' }, { src: spring, label: '봄 팝콘' },
    { src: summer, label: '여름 팝콘' }, { src: autumn, label: '가을 팝콘' },
  ];
  return Array.from({ length: 13 }, (_, month) => seasons[Math.floor((month % 12) / 3)]);
})();

// 행사 카테고리(7장) → 마스코트. 키는 소문자
const CATEGORY_ICONS: Record<string, MascotIcon> = {
  performance: { src: performance, label: '공연 팝콘' },
  movie: { src: movie, label: '영화 팝콘' },
  exhibition: { src: exhibition, label: '전시 팝콘' },
  popup: { src: popup, label: '팝업스토어 팝콘' },
  collab_cafe: { src: collabCafe, label: '콜라보카페 팝콘' },
  festival: { src: festival, label: '축제 팝콘' },
};

/** 계절 마스코트. 달은 서울 시각 기준이다 (5장 1번: 화면에는 서버 시각이 없어 표시용으로만 쓴다) */
export function seasonIcon(date = new Date()): MascotIcon {
  const month = Number(new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Seoul', month: 'numeric' }).format(date));
  return SEASON_BY_MONTH[month];
}

// 지금 보고 있는 행사의 카테고리. 행사 상세 화면이 열려 있는 동안만 값이 있다
let current: string | null = null;
const listeners = new Set<() => void>();

function setCurrent(next: string | null) {
  if (current === next) return;
  current = next;
  listeners.forEach(listener => listener());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => { listeners.delete(listener); };
}

/** 행사 상세 화면에서 부른다. 화면을 보는 동안 로고가 그 카테고리 마스코트로 바뀌고, 나가면 계절 마스코트로 돌아온다 */
export function useEventMascot(category: string | null | undefined) {
  const key = category ? category.toLowerCase() : null;
  useEffect(() => {
    if (!key || !CATEGORY_ICONS[key]) return;
    setCurrent(key);
    return () => { if (current === key) setCurrent(null); };
  }, [key]);
}

/** 로고에 쓸 마스코트: 행사를 보는 중이면 카테고리, 아니면 계절 */
export function useMascotIcon(): MascotIcon {
  const category = useSyncExternalStore(subscribe, () => current);
  return (category && CATEGORY_ICONS[category]) || seasonIcon();
}
