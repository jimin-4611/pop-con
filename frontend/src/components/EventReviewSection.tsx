import React, { useCallback, useEffect, useState } from 'react';
import { BadgeCheck, Flag, MessageSquare, Pencil, Star, Trash2, X } from 'lucide-react';
import {
  REPORT_REASONS, ReportReason, ReviewEligibility, ReviewItem, ReviewPage, deleteReview, fetchReviewEligibility, fetchReviews,
  reportTarget, updateReview, writeReview,
} from '../api/reviews';

/**
 * [C] 행사 상세 하단 리뷰 영역: 평균 별점, 리뷰 목록, 작성·수정·삭제, 리뷰·행사 신고.
 * 쓸 수 있는지는 서버(/reviews/eligibility)가 판단한다 (관람 후 또는 행사 종료 후).
 */

const MAX_LENGTH = 2000;

function Stars({ value, size = 'w-3.5 h-3.5' }: { value: number; size?: string }) {
  return (
    <span className="inline-flex items-center" aria-label={`별점 ${value}점`}>
      {[1, 2, 3, 4, 5].map((n) => (
        <Star key={n} className={`${size} ${n <= Math.round(value) ? 'fill-amber-400 text-amber-400' : 'text-stone-300'}`} />
      ))}
    </span>
  );
}

function StarPicker({ value, onChange }: { value: number; onChange: (n: number) => void }) {
  return (
    <div role="radiogroup" aria-label="별점" className="flex items-center gap-0.5">
      {[1, 2, 3, 4, 5].map((n) => (
        <button
          key={n}
          type="button"
          role="radio"
          aria-checked={value === n}
          aria-label={`${n}점`}
          onClick={() => onChange(n)}
          className="p-0.5 cursor-pointer"
        >
          <Star className={`w-6 h-6 ${n <= value ? 'fill-amber-400 text-amber-400' : 'text-stone-300'}`} />
        </button>
      ))}
    </div>
  );
}

function ReportForm({ onSubmit, onCancel }: { onSubmit: (reason: ReportReason, detail: string) => Promise<void>; onCancel: () => void }) {
  const [reason, setReason] = useState<ReportReason>('SPAM');
  const [detail, setDetail] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  return (
    <form
      className="mt-2 p-2.5 rounded-lg bg-rose-50 border border-rose-200 space-y-2"
      onSubmit={async (e) => {
        e.preventDefault();
        setBusy(true);
        setError('');
        try {
          await onSubmit(reason, detail);
        } catch (err) {
          setError(err instanceof Error ? err.message : '신고하지 못했어요.');
        } finally {
          setBusy(false);
        }
      }}
    >
      <div className="flex flex-wrap gap-1.5">
        {REPORT_REASONS.map((r) => (
          <label key={r.id} className={`px-2 py-1 rounded-md border text-[11px] font-bold cursor-pointer ${reason === r.id ? 'bg-rose-700 text-white border-rose-700' : 'bg-white border-rose-200 text-rose-900'}`}>
            <input type="radio" name="report-reason" value={r.id} checked={reason === r.id} onChange={() => setReason(r.id)} className="sr-only" />
            {r.label}
          </label>
        ))}
      </div>
      <input
        value={detail}
        maxLength={500}
        onChange={(e) => setDetail(e.target.value)}
        placeholder={reason === 'ETC' ? '신고 사유를 적어 주세요 (필수)' : '추가 설명 (선택)'}
        className="block w-full min-w-0 rounded-md border border-rose-200 bg-white px-2 py-1.5 text-xs outline-none focus:border-rose-700"
      />
      {error && <p className="text-[11px] font-bold text-rose-700">{error}</p>}
      <div className="flex justify-end gap-1.5">
        <button type="button" onClick={onCancel} className="px-2.5 py-1 rounded-md border border-stone-300 bg-white text-[11px] font-bold cursor-pointer">취소</button>
        <button type="submit" disabled={busy} className="px-2.5 py-1 rounded-md bg-rose-700 text-white text-[11px] font-black cursor-pointer disabled:opacity-50">신고하기</button>
      </div>
    </form>
  );
}

export const EventReviewSection: React.FC<{ eventId: number }> = ({ eventId }) => {
  const [data, setData] = useState<ReviewPage | null>(null);
  const [eligibility, setEligibility] = useState<ReviewEligibility | null>(null);
  const [page, setPage] = useState(1);
  const [error, setError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const [rating, setRating] = useState(5);
  const [content, setContent] = useState('');
  const [editing, setEditing] = useState<ReviewItem | null>(null);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [reporting, setReporting] = useState<string | null>(null);

  const reload = useCallback(() => setReloadKey((k) => k + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    setError(null);
    Promise.all([fetchReviews(eventId, page, controller.signal), fetchReviewEligibility(eventId, controller.signal)])
      .then(([reviews, elig]) => {
        setData(reviews);
        setEligibility(elig);
      })
      .catch((e: unknown) => {
        if (controller.signal.aborted) return;
        setError(e instanceof Error ? e.message : '리뷰를 불러오지 못했어요.');
      });
    return () => controller.abort();
  }, [eventId, page, reloadKey]);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(''), 3000);
    return () => clearTimeout(timer);
  }, [notice]);

  const submit = async () => {
    if (busy) return;
    setBusy(true);
    setNotice('');
    try {
      if (editing) {
        await updateReview(eventId, editing.reviewId, rating, content);
        setNotice('리뷰를 고쳤어요.');
      } else {
        await writeReview(eventId, rating, content);
        setNotice('리뷰를 남겼어요. 고마워요!');
      }
      setEditing(null);
      setContent('');
      setRating(5);
      setPage(1);
      reload();
    } catch (e) {
      setNotice(e instanceof Error ? e.message : '리뷰를 저장하지 못했어요.');
    } finally {
      setBusy(false);
    }
  };

  const remove = async (review: ReviewItem) => {
    if (busy || !window.confirm('리뷰를 지울까요?')) return;
    setBusy(true);
    try {
      await deleteReview(eventId, review.reviewId);
      setNotice('리뷰를 지웠어요.');
      setEditing(null);
      reload();
    } catch (e) {
      setNotice(e instanceof Error ? e.message : '리뷰를 지우지 못했어요.');
    } finally {
      setBusy(false);
    }
  };

  const showForm = Boolean(editing) || Boolean(eligibility?.canWrite);
  const reviews = data?.page.content ?? [];

  return (
    <section aria-labelledby="event-reviews-title" className="space-y-2.5 pt-2 border-t border-stone-200/80">
      <div className="flex items-center justify-between gap-2">
        <h2 id="event-reviews-title" className="text-base font-black text-stone-900 flex items-center gap-1.5">
          <MessageSquare className="w-4 h-4" />
          <span>관람 리뷰</span>
          {data && data.reviewCount > 0 && (
            <span className="flex items-center gap-1 text-xs font-bold text-stone-600">
              <Stars value={data.averageRating ?? 0} />
              <span className="font-mono">{data.averageRating?.toFixed(1)}</span>
              <span className="text-stone-400">({data.reviewCount})</span>
            </span>
          )}
        </h2>
        <button
          type="button"
          onClick={() => setReporting(reporting === 'event' ? null : 'event')}
          className="flex items-center gap-1 text-[11px] font-bold text-stone-400 hover:text-rose-700 cursor-pointer"
        >
          <Flag className="w-3 h-3" />
          행사 신고
        </button>
      </div>
      {reporting === 'event' && (
        <ReportForm
          onCancel={() => setReporting(null)}
          onSubmit={async (reason, detail) => {
            await reportTarget('EVENT', eventId, reason, detail);
            setReporting(null);
            setNotice('신고를 접수했어요. 관리자가 확인할게요.');
          }}
        />
      )}

      {notice && <p role="status" className="px-3 py-2 rounded-lg bg-amber-50 border border-amber-200 text-xs font-bold text-stone-700">{notice}</p>}
      {error && <p className="text-xs font-bold text-rose-700">{error}</p>}

      {/* 작성·수정 */}
      {showForm ? (
        <form
          className="p-3 rounded-xl bg-stone-50 border border-stone-200 space-y-2"
          onSubmit={(e) => {
            e.preventDefault();
            void submit();
          }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <StarPicker value={rating} onChange={setRating} />
            {editing ? (
              <button type="button" onClick={() => { setEditing(null); setContent(''); setRating(5); }} className="text-[11px] font-bold text-stone-500 flex items-center gap-0.5 cursor-pointer">
                <X className="w-3 h-3" /> 수정 취소
              </button>
            ) : eligibility?.verified ? (
              <span className="text-[11px] font-bold text-emerald-700 flex items-center gap-1">
                <BadgeCheck className="w-3.5 h-3.5" /> 관람 인증 리뷰
              </span>
            ) : null}
          </div>
          <textarea
            required
            rows={3}
            maxLength={MAX_LENGTH}
            value={content}
            onChange={(e) => setContent(e.target.value)}
            placeholder="관람한 후기를 남겨 주세요. 다른 관객에게 큰 도움이 돼요."
            className="block w-full min-w-0 rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm outline-none focus:border-stone-900"
          />
          <div className="flex items-center justify-between text-[11px] text-stone-400">
            <span className="font-mono">{content.length}/{MAX_LENGTH}</span>
            <button type="submit" disabled={busy || !content.trim()} className="px-4 py-2 rounded-lg bg-stone-900 text-white text-xs font-black cursor-pointer disabled:opacity-40">
              {editing ? '수정하기' : '리뷰 남기기'}
            </button>
          </div>
        </form>
      ) : eligibility?.reason ? (
        <p className="px-3 py-2.5 rounded-xl bg-stone-100 text-[11.5px] text-stone-500 font-medium">{eligibility.reason}</p>
      ) : null}

      {/* 목록 */}
      {data === null && !error ? (
        <p className="text-[11.5px] text-stone-400 font-medium">불러오는 중…</p>
      ) : reviews.length === 0 ? (
        <p className="text-[11.5px] text-stone-400 font-medium">아직 등록된 리뷰가 없어요.</p>
      ) : (
        <ul className="divide-y divide-stone-100">
          {reviews.map((review) => (
            <li key={review.reviewId} className="py-2.5 space-y-1">
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <div className="flex items-center gap-1.5 min-w-0">
                  <Stars value={review.rating} />
                  <span className="font-bold text-stone-800 truncate">{review.nickname}</span>
                  {review.verified && (
                    <span className="flex items-center gap-0.5 text-[10px] font-bold text-emerald-700">
                      <BadgeCheck className="w-3 h-3" /> 관람 인증
                    </span>
                  )}
                </div>
                <div className="flex items-center gap-2 text-[11px] text-stone-400">
                  <span className="font-mono">{review.createdAt?.slice(0, 10).replaceAll('-', '.')}{review.edited ? ' (수정됨)' : ''}</span>
                  {review.mine ? (
                    <>
                      <button type="button" aria-label="리뷰 수정" onClick={() => { setEditing(review); setRating(review.rating); setContent(review.content); }} className="hover:text-stone-800 cursor-pointer">
                        <Pencil className="w-3.5 h-3.5" />
                      </button>
                      <button type="button" aria-label="리뷰 삭제" onClick={() => void remove(review)} className="hover:text-rose-700 cursor-pointer">
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </>
                  ) : (
                    <button type="button" onClick={() => setReporting(reporting === `r${review.reviewId}` ? null : `r${review.reviewId}`)} className="flex items-center gap-0.5 hover:text-rose-700 cursor-pointer">
                      <Flag className="w-3 h-3" /> 신고
                    </button>
                  )}
                </div>
              </div>
              <p className="text-xs sm:text-sm text-stone-700 whitespace-pre-line break-words">{review.content}</p>
              {reporting === `r${review.reviewId}` && (
                <ReportForm
                  onCancel={() => setReporting(null)}
                  onSubmit={async (reason, detail) => {
                    await reportTarget('REVIEW', review.reviewId, reason, detail);
                    setReporting(null);
                    setNotice('신고를 접수했어요. 관리자가 확인할게요.');
                  }}
                />
              )}
            </li>
          ))}
        </ul>
      )}

      {data && data.page.totalPages > 1 && (
        <div className="flex items-center justify-center gap-2 text-xs font-bold text-stone-600">
          <button type="button" disabled={!data.page.hasPrev} onClick={() => setPage((p) => p - 1)} className="px-2.5 py-1 rounded-lg border border-stone-300 disabled:opacity-30 cursor-pointer">이전</button>
          <span className="font-mono">{data.page.page} / {data.page.totalPages}</span>
          <button type="button" disabled={!data.page.hasNext} onClick={() => setPage((p) => p + 1)} className="px-2.5 py-1 rounded-lg border border-stone-300 disabled:opacity-30 cursor-pointer">다음</button>
        </div>
      )}
    </section>
  );
};
