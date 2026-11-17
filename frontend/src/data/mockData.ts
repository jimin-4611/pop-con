import { WrappedRecipe } from '../types';

// 가짜 행사(mockEvents)와 배너(heroBanners)는 지웠다. 행사는 서버 /api/events 를 쓴다 (api/events.ts).
// TODO(확인 필요): 아래 결산(H-04) 샘플은 티켓북·결산 API가 생기면 지운다.
export const sampleRecipe: WrappedRecipe = {
  userName: '김민우',
  title: '성수 팝업 & 미디어아트 탐험가',
  totalVisits: 14,
  topPercent: 8,
  savedEarlyBird: 48000,
  stampsCollected: 9,
  topHotspots: [
    { name: '성수동', percent: 58 },
    { name: '더현대 서울', percent: 24 },
    { name: '홍대/상수', percent: 18 }
  ],
  tasteComposition: [
    { name: '브랜드 팝업', percent: 50, color: '#fbcfe8' },
    { name: '미디어아트 전시', percent: 30, color: '#bbf7d0' },
    { name: '뮤지컬 & 공연', percent: 20, color: '#ddd6fe' }
  ]
};

export const userWrappedData = sampleRecipe;

