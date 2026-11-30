// [T-02] 좌석 배치도 이미지 자동 생성(AI) API
import { apiFetch, apiUpload } from './http';
import { parseAnalysis, type SeatMapAnalysis } from '../components/seatmap/model';

export async function fetchSeatMapAiEnabled(signal?: AbortSignal) {
  const body = await apiFetch<{ enabled?: unknown }>('/api/partner/seat-map/ai-status', { signal });
  return body?.enabled === true;
}

export async function analyzeSeatMapImage(image: File, signal?: AbortSignal): Promise<SeatMapAnalysis> {
  const form = new FormData();
  form.append('image', image);
  return parseAnalysis(await apiUpload<unknown>('/api/partner/seat-map/analyze', form, { signal }));
}
