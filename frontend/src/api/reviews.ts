import { apiFetch } from './http';
import type { Page } from './admin';

/** [C] 행사 리뷰·신고 API. 목록은 비회원 공개, 쓰기·신고는 로그인 회원 */

export interface ReviewItem {
  reviewId: number;
  nickname: string | null;
  rating: number;
  content: string;
  /** 입장 확인된 티켓으로 쓴 리뷰 */
  verified: boolean;
  mine: boolean;
  createdAt: string | null;
  edited: boolean;
}

export interface ReviewPage {
  reviewCount: number;
  averageRating: number | null;
  page: Page<ReviewItem>;
}

export interface ReviewEligibility {
  canWrite: boolean;
  verified: boolean;
  /** 쓸 수 없을 때 안내 문구 */
  reason: string | null;
  myReview: ReviewItem | null;
}

export type ReportReason = 'SPAM' | 'ABUSE' | 'FALSE_INFO' | 'COPYRIGHT' | 'ETC';

export const REPORT_REASONS: { id: ReportReason; label: string }[] = [
  { id: 'SPAM', label: '광고·도배' },
  { id: 'ABUSE', label: '욕설·비방' },
  { id: 'FALSE_INFO', label: '잘못된 정보' },
  { id: 'COPYRIGHT', label: '저작권 침해' },
  { id: 'ETC', label: '기타' },
];

export function fetchReviews(eventId: number, page: number, signal?: AbortSignal): Promise<ReviewPage> {
  return apiFetch<ReviewPage>(`/api/events/${eventId}/reviews?page=${page}&size=10`, { signal });
}

export function fetchReviewEligibility(eventId: number, signal?: AbortSignal): Promise<ReviewEligibility> {
  return apiFetch<ReviewEligibility>(`/api/events/${eventId}/reviews/eligibility`, { signal });
}

export function writeReview(eventId: number, rating: number, content: string): Promise<ReviewItem> {
  return apiFetch<ReviewItem>(`/api/events/${eventId}/reviews`, {
    method: 'POST',
    body: JSON.stringify({ rating, content }),
  });
}

export function updateReview(eventId: number, reviewId: number, rating: number, content: string): Promise<void> {
  return apiFetch<void>(`/api/events/${eventId}/reviews/${reviewId}`, {
    method: 'PUT',
    body: JSON.stringify({ rating, content }),
  });
}

export function deleteReview(eventId: number, reviewId: number): Promise<void> {
  return apiFetch<void>(`/api/events/${eventId}/reviews/${reviewId}`, { method: 'DELETE' });
}

export function reportTarget(targetType: 'EVENT' | 'REVIEW', targetId: number, reasonCode: ReportReason, detail: string): Promise<void> {
  return apiFetch<void>('/api/reports', {
    method: 'POST',
    body: JSON.stringify({ targetType, targetId, reasonCode, detail: detail.trim() || null }),
  });
}

/** 관리자 신고 목록 한 줄 */
export interface AdminReport {
  reportId: number;
  targetType: 'EVENT' | 'REVIEW';
  targetId: number;
  reasonCode: ReportReason;
  detail: string | null;
  status: 'PENDING' | 'ACCEPTED' | 'REJECTED';
  reporterNickname: string;
  createdAt: string;
  handledAt: string | null;
  handledByNickname: string | null;
  targetEventId: number | null;
  eventTitle: string | null;
  targetText: string | null;
  targetStatus: string | null;
  targetAuthorNickname: string | null;
  pendingCount: number;
}

export function fetchAdminReports(status: AdminReport['status'], page: number, signal?: AbortSignal): Promise<Page<AdminReport>> {
  return apiFetch<Page<AdminReport>>(`/api/admin/reports?${new URLSearchParams({ status, page: String(page) })}`, { signal });
}

export function hideReportedTarget(reportId: number): Promise<{ closedReports: number }> {
  return apiFetch<{ closedReports: number }>(`/api/admin/reports/${reportId}/hide`, { method: 'POST' });
}

export function dismissReport(reportId: number): Promise<void> {
  return apiFetch<void>(`/api/admin/reports/${reportId}/dismiss`, { method: 'POST' });
}
