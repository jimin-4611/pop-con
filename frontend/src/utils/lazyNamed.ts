import { lazy, type ComponentType, type LazyExoticComponent } from 'react';

/** 이름 있는 export를 React.lazy로 나눠 받는다 (props 타입 유지) */
export function lazyNamed<M extends Record<K, ComponentType<any>>, K extends keyof M>(
  load: () => Promise<M>, name: K,
): LazyExoticComponent<M[K]> {
  return lazy(() => load().then(module => module
    ? { default: module[name] }
    // main.tsx가 새 버전을 받으려고 새로고침을 시작했으면(vite:preloadError) 모듈 없이 끝난다. 새로고침까지 로딩 표시로 둔다
    : new Promise<never>(() => undefined)));
}
