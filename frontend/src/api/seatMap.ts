// [T-02] 좌석 배치도 이미지 자동 생성·대화로 만들기(AI) API
import { apiFetch, apiUpload } from './http';
import {
  parseAnalysis, toAnalysis, type ChatGradePrice, type ChatRowRise, type ChatTilt, type SeatMapAnalysis, type SeatMapDraft,
} from '../components/seatmap/model';

export async function fetchSeatMapAiEnabled(signal?: AbortSignal) {
  const body = await apiFetch<{ enabled?: unknown }>('/api/partner/seat-map/ai-status', { signal });
  return body?.enabled === true;
}

export interface SeatMapChatTurn { role: 'user' | 'assistant'; text: string }
export interface SeatMapChatReply {
  reply: string; analysis: SeatMapAnalysis | null; prices: ChatGradePrice[]; rises: ChatRowRise[]; tilts: ChatTilt[];
}

/**
 * AI와 대화하며 배치도 만들기. 지금 배치도와 편집기가 찾은 문제(problems)를 함께 보내고,
 * 답과 (바뀌었으면) 바뀐 배치도 전체, 가격, 열 단차, 기울기·굴곡을 받는다.
 */
export async function chatSeatMap(messages: readonly SeatMapChatTurn[], draft: SeatMapDraft, problems: readonly string[],
  signal?: AbortSignal): Promise<SeatMapChatReply> {
  const { analysis, seatUnit } = toAnalysis(draft);
  const current = {
    seatMap: analysis.sections.length > 0,
    note: '',
    stage: analysis.stage ? { found: true, ...analysis.stage } : { found: false, left: 0, top: 0, right: 0, bottom: 0 },
    grades: analysis.grades.map(name => ({ name })),
    sections: analysis.sections.map(({ box, ...section }) => ({ ...section, rows: section.rowSeats.length, ...box })),
    facilities: analysis.facilities.map(({ box, ...facility }) => ({ ...facility, ...box })),
  };
  const currentRises = draft.sections.filter(section => (section.rowRise ?? 0) > 0)
    .map(section => ({ floor: section.floor, name: section.name, rowRise: section.rowRise }));
  const currentTilts = draft.sections.filter(section => section.rotation || section.curve)
    .map(section => ({ floor: section.floor, name: section.name, rotation: section.rotation ?? 0, curve: section.curve ?? 0 }));
  const body = await apiFetch<{ reply?: unknown; layout?: unknown; prices?: unknown; rises?: unknown; tilts?: unknown }>('/api/partner/seat-map/chat', {
    method: 'POST', body: JSON.stringify({ messages, current, seatUnit, rises: currentRises, tilts: currentTilts, problems }), signal,
  });
  const tilts: ChatTilt[] = [];
  for (const item of Array.isArray(body?.tilts) ? body.tilts : []) {
    const { floor, name, rotation, curve } = (item ?? {}) as { floor?: unknown; name?: unknown; rotation?: unknown; curve?: unknown };
    if (typeof name === 'string' && typeof rotation === 'number' && typeof curve === 'number' && Number.isFinite(rotation) && Number.isFinite(curve)) {
      tilts.push({ floor: typeof floor === 'string' ? floor : '', name, rotation, curve });
    }
  }
  const rises: ChatRowRise[] = [];
  for (const item of Array.isArray(body?.rises) ? body.rises : []) {
    const { floor, name, rowRise } = (item ?? {}) as { floor?: unknown; name?: unknown; rowRise?: unknown };
    if (typeof name === 'string' && typeof rowRise === 'number' && Number.isFinite(rowRise) && rowRise >= 0) {
      rises.push({ floor: typeof floor === 'string' ? floor : '', name, rowRise });
    }
  }
  const prices: ChatGradePrice[] = [];
  for (const item of Array.isArray(body?.prices) ? body.prices : []) {
    const { gradeName, price } = (item ?? {}) as { gradeName?: unknown; price?: unknown };
    if (typeof gradeName === 'string' && typeof price === 'number' && Number.isFinite(price) && price >= 0) prices.push({ gradeName, price });
  }
  return {
    reply: typeof body?.reply === 'string' ? body.reply : '',
    analysis: body?.layout ? parseAnalysis(body.layout) : null,
    prices,
    rises,
    tilts,
  };
}

export async function analyzeSeatMapImage(image: File, signal?: AbortSignal): Promise<SeatMapAnalysis> {
  const form = new FormData();
  form.append('image', image);
  return parseAnalysis(await apiUpload<unknown>('/api/partner/seat-map/analyze', form, { signal }));
}

/**
 * 구역 하나를 확대한 사진에서 열마다 좌석 수를 다시 센다 (사진 분석의 두 번째 단계).
 * rows는 전체 사진에서 읽은 열 수(참고용). 세지 못했으면 rowSeats가 빈 목록이다.
 */
export async function countSeatMapSection(image: Blob, rows: number, signal?: AbortSignal): Promise<{ rowSeats: number[]; counted: boolean }> {
  const form = new FormData();
  form.append('image', image, 'section.png');
  form.append('rows', String(rows));
  const body = await apiUpload<{ rowSeats?: unknown; counted?: unknown }>('/api/partner/seat-map/analyze-section', form, { signal });
  const rowSeats = (Array.isArray(body?.rowSeats) ? body.rowSeats : [])
    .filter((n): n is number => typeof n === 'number' && Number.isFinite(n) && n >= 1).map(Math.round);
  return { rowSeats, counted: body?.counted === true };
}
