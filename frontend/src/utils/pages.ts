/**
 * 여러 페이지를 나눠 받기. 한꺼번에 다 보내지 않고 동시에 concurrency개까지만 보내며(브라우저 연결 수를 다 쓰지 않게),
 * 실패한 페이지는 한 번 더 받아 보고 그래도 안 되면 그 페이지만 빼고 나머지를 돌려준다 (한 페이지 때문에 목록 전체가 비지 않게).
 */

export const PAGE_FETCH_CONCURRENCY = 4;

export interface PagesResult<T> {
  /** 페이지 순서대로 이어 붙인 항목 */
  items: T[];
  /** 끝내 받지 못한 페이지 번호 */
  failedPages: number[];
}

/** fromPage부터 toPage까지(포함). 중간에 signal이 끊기면 부분 결과 대신 그 오류를 던진다 */
export async function fetchPages<T>(
  fromPage: number, toPage: number, fetchPage: (page: number) => Promise<T[]>,
  options: { concurrency?: number; signal?: AbortSignal } = {},
): Promise<PagesResult<T>> {
  const pages = Array.from({ length: Math.max(0, toPage - fromPage + 1) }, (_, index) => fromPage + index);
  const results = new Map<number, T[]>();
  const failedPages: number[] = [];
  let cursor = 0;

  const fetchWithRetry = async (page: number) => {
    try {
      return await fetchPage(page);
    } catch (error) {
      if (options.signal?.aborted) throw error;
      return await fetchPage(page);
    }
  };

  const worker = async () => {
    while (cursor < pages.length) {
      const page = pages[cursor++];
      try {
        results.set(page, await fetchWithRetry(page));
      } catch (error) {
        if (options.signal?.aborted) throw error;
        failedPages.push(page);
      }
    }
  };

  const workers = Math.min(pages.length, Math.max(1, options.concurrency ?? PAGE_FETCH_CONCURRENCY));
  await Promise.all(Array.from({ length: workers }, worker));
  options.signal?.throwIfAborted();
  return {
    items: pages.flatMap(page => results.get(page) ?? []),
    failedPages: failedPages.sort((left, right) => left - right),
  };
}
