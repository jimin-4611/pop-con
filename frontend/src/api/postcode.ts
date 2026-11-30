/**
 * [P] 카카오(다음) 우편번호 서비스. 키 없이 쓰는 공개 스크립트를 처음 필요할 때 한 번만 불러온다.
 * https://postcode.map.kakao.com/guide
 */
// t1.daumcdn.net 주소는 2026-11-30에 종료 안내가 나와 카카오 도메인을 쓴다
const SCRIPT_URL = 'https://t1.kakaocdn.net/mapjsapi/bundle/postcode/prod/postcode.v2.js';

/** 우편번호 서비스가 돌려주는 값 중 쓰는 것만 */
export interface PostcodeResult {
  zonecode: string;
  address: string;
  roadAddress: string;
  jibunAddress: string;
  /** R: 도로명, J: 지번 (사용자가 고른 쪽) */
  userSelectedType: 'R' | 'J';
  buildingName: string;
  apartment: 'Y' | 'N';
  bname: string;
  sido: string;
  sigungu: string;
}

interface PostcodeInstance {
  embed(element: HTMLElement, options?: { q?: string; autoClose?: boolean }): void;
}

interface PostcodeConstructor {
  new (options: {
    oncomplete: (data: PostcodeResult) => void;
    onclose?: (state: 'FORCE_CLOSE' | 'COMPLETE_CLOSE') => void;
    width?: string | number;
    height?: string | number;
    animation?: boolean;
  }): PostcodeInstance;
}

declare global {
  interface Window {
    kakao?: { Postcode?: PostcodeConstructor };
    daum?: { Postcode?: PostcodeConstructor };
  }
}

let loading: Promise<PostcodeConstructor> | null = null;

export function loadPostcode(): Promise<PostcodeConstructor> {
  const ready = window.kakao?.Postcode ?? window.daum?.Postcode;
  if (ready) return Promise.resolve(ready);
  if (loading) return loading;
  loading = new Promise<PostcodeConstructor>((resolve, reject) => {
    const script = document.createElement('script');
    script.src = SCRIPT_URL;
    script.async = true;
    script.onload = () => {
      const loaded = window.kakao?.Postcode ?? window.daum?.Postcode;
      if (loaded) resolve(loaded);
      else reject(new Error('우편번호 서비스를 불러오지 못했어요.'));
    };
    script.onerror = () => reject(new Error('우편번호 서비스를 불러오지 못했어요. 네트워크를 확인하거나 주소를 직접 입력해 주세요.'));
    document.head.appendChild(script);
  }).catch(error => {
    // 다음에 다시 시도할 수 있게 실패한 약속은 버린다
    loading = null;
    throw error;
  });
  return loading;
}

/** 고른 주소를 칸에 넣을 한 줄로: 사용자가 고른 형식(도로명/지번) + 건물명 */
export function formatPostcodeAddress(data: PostcodeResult): string {
  const base = data.userSelectedType === 'J' ? (data.jibunAddress || data.address) : (data.roadAddress || data.address);
  // 도로명 주소에는 법정동·건물명을 괄호로 붙이는 게 일반적인 표기다
  const extras = data.userSelectedType === 'R'
    ? [data.bname && /[동로가]$/.test(data.bname) ? data.bname : '', data.buildingName && data.apartment === 'Y' ? data.buildingName : ''].filter(Boolean)
    : [];
  return extras.length ? `${base} (${extras.join(', ')})` : base;
}
