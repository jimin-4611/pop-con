import React, { useEffect, useState } from 'react';
import { Check, Loader2, MapPin, PencilLine, QrCode, Share2, Sparkles, Star, Ticket } from 'lucide-react';
import {
  CATEGORY_COLOR, CATEGORY_LABEL, fetchRecap, fetchTicketbook, saveViewingRecord,
  type RecapStats, type TicketbookEntry, type TicketbookPage,
} from '../api/ticketbook';
import { showTimeLabel } from '../api/myTicketing';

/**
 * [H-01] 티켓북 (화면 15 /my/ticketbook), [H-02] 관람 메모·별점, [H-04] 연말 결산 (화면 16 /my/recap/{year}).
 * 회원이 가진 확정 티켓을 행사별로 모아 보여 주고, 본 행사로 한 해 결산 카드를 만든다 (서버 /api/my/ticketbook, /api/my/recap).
 * 모바일 QR 티켓·양도는 "내 티켓"(T-16, T-21)에서 한다.
 */

const errorText = (e: unknown) => (e instanceof Error ? e.message : '요청을 처리하지 못했어요.');
const won = (n: number) => `${n.toLocaleString('ko-KR')}원`;
const WEEK = ['일', '월', '화', '수', '목', '금', '토'];

/** 서버 LocalDateTime 문자열 → "2026. 11. 15 (토) 14:00" */
function formatShow(value: string): string {
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  const time = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
  return `${d.getFullYear()}. ${d.getMonth() + 1}. ${d.getDate()} (${WEEK[d.getDay()]}) ${time}`;
}

export const CultureRecipe: React.FC<{
  signedIn: boolean;
  onLogin: () => void;
  onOpenMyTickets: () => void;
}> = ({ signedIn, onLogin, onOpenMyTickets }) => {
  const thisYear = new Date().getFullYear();
  const [year, setYear] = useState(thisYear);
  const [book, setBook] = useState<TicketbookPage | null>(null);
  const [recap, setRecap] = useState<RecapStats | null>(null);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);

  useEffect(() => {
    if (!signedIn) return;
    const controller = new AbortController();
    setError('');
    setBook(null);
    setRecap(null);
    Promise.all([fetchTicketbook(year, controller.signal), fetchRecap(year, controller.signal)])
      .then(([b, r]) => { setBook(b); setRecap(r); })
      .catch((e) => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [signedIn, year, reload]);

  if (!signedIn) {
    return (
      <section className="max-w-xl mx-auto bg-white border-2 border-stone-900 rounded-3xl p-8 text-center space-y-3">
        <h1 className="text-lg font-black text-stone-900">나의 티켓북 &amp; 연말 결산</h1>
        <p className="text-sm text-stone-600">로그인하면 예매한 티켓으로 만든 티켓북과 한 해 결산을 볼 수 있어요.</p>
        <button type="button" onClick={onLogin}
                className="px-4 py-2 rounded-xl bg-stone-900 text-white text-sm font-bold hover:bg-stone-800">
          로그인
        </button>
      </section>
    );
  }

  const years = Array.from(new Set([thisYear, ...(book?.years ?? []), year])).sort((a, b) => b - a);

  return (
    <div className="space-y-6 pb-10">
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl font-black">나의 티켓북</h1>
          <p className="mt-1 text-sm text-stone-600">예매한 티켓이 모여 티켓북이 되고, 본 행사로 한 해 결산을 만들어요.</p>
        </div>
        <label className="flex items-center gap-2 text-xs font-bold text-stone-600">
          연도
          <select value={year} onChange={(e) => setYear(Number(e.target.value))}
                  className="px-2.5 py-1.5 rounded-lg border border-stone-300 bg-white text-stone-900 font-black text-xs">
            {years.map((y) => <option key={y} value={y}>{y}년</option>)}
          </select>
        </label>
      </div>

      {error && (
        <div role="alert" className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800 flex flex-wrap items-center gap-3">
          <span>{error}</span>
          <button type="button" onClick={() => setReload((v) => v + 1)} className="underline font-bold">다시 불러오기</button>
        </div>
      )}

      {!error && (!book || !recap) ? (
        <p role="status" className="flex items-center gap-2 text-sm text-stone-600"><Loader2 className="w-4 h-4 animate-spin" /> 불러오는 중…</p>
      ) : book && recap && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 lg:gap-8 items-start">
          <RecapCard recap={recap} />
          <TicketbookList book={book} onOpenMyTickets={onOpenMyTickets}
                          onSaved={(entry) => {
                            setBook((prev) => prev && { ...prev, entries: prev.entries.map((e) => (e.eventId === entry.eventId ? entry : e)) });
                            // 별점이 바뀌면 결산도 다시 계산된다
                            fetchRecap(year).then(setRecap).catch(() => undefined);
                          }} />
        </div>
      )}
    </div>
  );
};

/** [H-04] 연말 결산 카드 (파스텔 단색 카드) */
function RecapCard({ recap }: { recap: RecapStats }) {
  const [copied, setCopied] = useState(false);
  const maxMonth = Math.max(1, ...recap.monthly);

  const share = async () => {
    const lines = [
      `🍿 ${recap.year} 나의 컬처 레시피`,
      `"${recap.persona}"`,
      `본 행사 ${recap.viewCount}개 · 티켓 ${recap.ticketCount}장`,
      ...recap.categories.map((c) => `${CATEGORY_LABEL[c.name] ?? c.name} ${c.percent}%`),
      recap.topVenues[0] ? `가장 자주 간 곳: ${recap.topVenues[0].name}` : '',
      '#팝콘 #POPCON',
    ].filter(Boolean);
    try {
      await navigator.clipboard.writeText(lines.join('\n'));
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      setCopied(false);
    }
  };

  return (
    <section aria-labelledby="recap-title" className="bg-[#f9f7f5] rounded-3xl p-4 sm:p-8 text-stone-900 border border-stone-200 space-y-6">
      <div className="flex items-center justify-between gap-2">
        <span className="px-3.5 py-1 rounded-full bg-rose-100 text-rose-800 border border-rose-200 text-xs font-bold flex items-center gap-1.5">
          <Sparkles className="w-3.5 h-3.5 text-rose-600" />
          {recap.year} 나의 컬처 레시피
        </span>
        <span className="hidden sm:inline text-xs font-mono text-stone-400">POPCORN YEARBOOK</span>
      </div>

      <div>
        <div className="text-xs text-rose-700 font-semibold mb-1">{recap.year}년 나의 문화 성향</div>
        <h2 id="recap-title" className="text-2xl sm:text-3xl font-extrabold tracking-tight leading-tight">
          &ldquo;<span className="text-rose-600">{recap.persona}</span>&rdquo;
        </h2>
        {recap.firstView && recap.lastView && (
          <p className="mt-2 text-xs text-stone-500">
            첫 관람 {recap.firstView.title} ({recap.firstView.date}) · 마지막 관람 {recap.lastView.title} ({recap.lastView.date})
          </p>
        )}
      </div>

      <div className="grid grid-cols-3 gap-2 sm:gap-3">
        <div className="bg-amber-100/70 border border-amber-200 rounded-2xl px-1.5 py-3 sm:p-3.5 text-center">
          <div className="text-[11px] sm:text-xs text-amber-900 font-medium whitespace-nowrap">본 행사</div>
          <div className="text-xl sm:text-2xl font-black text-amber-950 mt-1">{recap.viewCount}개</div>
          <div className="text-[11px] sm:text-[12px] text-amber-800 mt-0.5 font-semibold">티켓 {recap.ticketCount}장</div>
        </div>
        <div className="bg-emerald-100/70 border border-emerald-200 rounded-2xl px-1.5 py-3 sm:p-3.5 text-center">
          <div className="text-[11px] sm:text-xs text-emerald-900 font-medium whitespace-nowrap">문화생활비</div>
          <div className="text-xl sm:text-2xl font-black text-emerald-950 mt-1">
            {recap.totalSpent >= 10000 ? `${(recap.totalSpent / 10000).toFixed(1)}만` : recap.totalSpent.toLocaleString('ko-KR')}
          </div>
          <div className="text-[11px] sm:text-[12px] text-emerald-800 mt-0.5 font-semibold">원</div>
        </div>
        <div className="bg-purple-100/70 border border-purple-200 rounded-2xl px-1.5 py-3 sm:p-3.5 text-center">
          <div className="text-[11px] sm:text-xs text-purple-900 font-medium whitespace-nowrap">내 별점 평균</div>
          <div className="text-xl sm:text-2xl font-black text-purple-950 mt-1">{recap.averageRating ?? '-'}</div>
          <div className="text-[11px] sm:text-[12px] text-purple-800 mt-0.5 font-semibold">{recap.ratedCount}개 평가</div>
        </div>
      </div>

      <div className="bg-white rounded-2xl p-4 border border-stone-200 space-y-2.5">
        <div className="text-xs font-bold text-stone-700">🧁 한 해 레시피 구성비</div>
        {recap.categories.length === 0 ? (
          <p className="text-xs text-stone-500">본 행사가 생기면 카테고리 비율을 보여 드려요.</p>
        ) : (
          <>
            <div className="w-full bg-stone-100 h-3 rounded-full flex overflow-hidden">
              {recap.categories.map((c) => (
                <div key={c.name} style={{ width: `${c.percent}%`, backgroundColor: CATEGORY_COLOR[c.name] ?? '#e7e5e4' }}
                     className="h-full" title={`${CATEGORY_LABEL[c.name] ?? c.name} ${c.percent}%`} />
              ))}
            </div>
            <div className="flex flex-wrap gap-2.5 text-[12px] text-stone-600 pt-1">
              {recap.categories.map((c) => (
                <span key={c.name} className="flex items-center gap-1.5">
                  <span className="w-2.5 h-2.5 rounded-full" style={{ backgroundColor: CATEGORY_COLOR[c.name] ?? '#e7e5e4' }} />
                  <span>{CATEGORY_LABEL[c.name] ?? c.name} {c.percent}% ({c.count})</span>
                </span>
              ))}
            </div>
          </>
        )}
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <div className="bg-white rounded-2xl p-4 border border-stone-200 space-y-2">
          <div className="text-xs font-bold text-stone-700 flex items-center gap-1.5"><MapPin className="w-3.5 h-3.5" /> 자주 간 곳</div>
          {recap.topVenues.length === 0 ? <p className="text-xs text-stone-500">아직 없어요.</p> : (
            <ol className="space-y-1 text-xs">
              {recap.topVenues.map((p, i) => (
                <li key={p.name} className="flex justify-between gap-2">
                  <span className="truncate"><b className="text-rose-600 mr-1">{i + 1}</b>{p.name}</span>
                  <span className="text-stone-500 flex-shrink-0">{p.count}회</span>
                </li>
              ))}
            </ol>
          )}
        </div>
        <div className="bg-white rounded-2xl p-4 border border-stone-200 space-y-2">
          <div className="text-xs font-bold text-stone-700">
            월별 관람{recap.busiestMonth ? ` · ${recap.busiestMonth}월에 가장 많이` : ''}
          </div>
          <div className="flex items-end gap-1 h-16" aria-label="월별 관람 수">
            {recap.monthly.map((n, i) => (
              <div key={i} className="flex-1 flex flex-col items-center gap-0.5">
                <div className="w-full rounded-sm bg-rose-200" style={{ height: `${(n / maxMonth) * 48 + (n > 0 ? 4 : 1)}px` }}
                     title={`${i + 1}월 ${n}개`} />
                <span className="text-[9px] text-stone-400">{i + 1}</span>
              </div>
            ))}
          </div>
        </div>
      </div>

      <button type="button" onClick={share} disabled={recap.viewCount === 0}
              className="w-full py-3 rounded-2xl bg-stone-900 hover:bg-stone-800 disabled:opacity-40 text-white font-bold text-xs sm:text-sm flex items-center justify-center gap-2">
        {copied ? <Check className="w-4 h-4 text-emerald-400" /> : <Share2 className="w-4 h-4" />}
        <span>{copied ? '결산 내용을 복사했어요!' : '결산 내용 복사해서 공유하기'}</span>
      </button>
    </section>
  );
}

/** [H-01] 티켓북 목록 + [H-02] 메모·별점 */
function TicketbookList({ book, onSaved, onOpenMyTickets }: {
  book: TicketbookPage;
  onSaved: (entry: TicketbookEntry) => void;
  onOpenMyTickets: () => void;
}) {
  return (
    <section aria-labelledby="ticketbook-title" className="bg-white border border-stone-200 rounded-3xl p-4 sm:p-6 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-stone-100 pb-3">
        <div>
          <h2 id="ticketbook-title" className="text-lg font-bold flex items-center gap-1.5"><Ticket className="w-4 h-4 text-rose-600" /> {book.year}년 티켓 스탬프</h2>
          <p className="text-xs text-stone-500">본 행사 {book.viewedCount}개 · 관람 예정 {book.upcomingCount}개</p>
        </div>
        <button type="button" onClick={onOpenMyTickets}
                className="px-3 py-2 rounded-xl border border-stone-200 hover:border-rose-300 hover:bg-rose-50 text-xs font-bold flex items-center gap-1.5 text-stone-700">
          <QrCode className="w-3.5 h-3.5 text-rose-600" /> 모바일 QR 티켓 보기
        </button>
      </div>
      {book.entries.length === 0 ? (
        <p className="rounded-xl bg-stone-50 p-6 text-center text-sm text-stone-600">이 해에 예매한 티켓이 없어요.</p>
      ) : (
        <ul className="space-y-3">
          {book.entries.map((entry) => <EntryCard key={entry.eventId} entry={entry} onSaved={onSaved} />)}
        </ul>
      )}
    </section>
  );
}

function EntryCard({ entry, onSaved }: { entry: TicketbookEntry; onSaved: (entry: TicketbookEntry) => void }) {
  const [editing, setEditing] = useState(false);
  const [rating, setRating] = useState<number | null>(entry.rating);
  const [memo, setMemo] = useState(entry.memo ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const save = async () => {
    setBusy(true);
    setError('');
    try {
      onSaved(await saveViewingRecord(entry.eventId, rating, memo.trim() || null));
      setEditing(false);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  const viewed = entry.status === 'VIEWED';
  return (
    <li className="rounded-2xl border border-stone-200 p-3 sm:p-4 space-y-3">
      <div className="flex gap-3">
        <div className="w-14 h-20 sm:w-16 sm:h-22 flex-shrink-0 rounded-xl overflow-hidden border border-stone-200"
             style={{ backgroundColor: CATEGORY_COLOR[entry.category] ?? '#f5f5f4' }}>
          {entry.posterUrl
            ? <img src={entry.posterUrl} alt="" loading="lazy" className="w-full h-full object-cover" />
            : <div className="w-full h-full flex items-center justify-center text-[10px] font-bold text-stone-600 text-center px-1">{CATEGORY_LABEL[entry.category] ?? '행사'}</div>}
        </div>
        <div className="min-w-0 flex-1 space-y-1">
          <div className="flex flex-wrap items-center gap-1.5">
            <span className={`px-2 py-0.5 rounded-full text-[11px] font-bold ${viewed ? 'bg-sky-100 text-sky-900' : 'bg-emerald-100 text-emerald-900'}`}>
              {viewed ? (entry.checkedIn ? '입장 완료' : '관람 완료') : '관람 예정'}
            </span>
            <span className="text-[11px] text-stone-500">{CATEGORY_LABEL[entry.category] ?? entry.category}{entry.genreName ? ` · ${entry.genreName}` : ''}</span>
          </div>
          <h3 className="text-sm font-bold text-stone-900 break-keep">
            {entry.title}
            {entry.roundNo != null && (
              <span className="ml-1.5 inline-block rounded-full bg-stone-100 px-2 py-0.5 align-middle text-[11px] font-semibold text-stone-700">
                {showTimeLabel(entry.showStartsAt, entry.roundNo)}
              </span>
            )}
          </h3>
          <p className="text-xs text-stone-600">{formatShow(entry.showStartsAt)}</p>
          <p className="text-xs text-stone-500 break-all">
            {[entry.venueName, entry.seatNames && `좌석 ${entry.seatNames}`, `${entry.ticketCount}매`, entry.totalPrice > 0 && won(entry.totalPrice)]
              .filter(Boolean).join(' · ')}
          </p>
        </div>
      </div>

      {(entry.rating || entry.memo) && !editing && (
        <div className="rounded-xl bg-stone-50 p-3 text-xs space-y-1">
          {entry.rating && <Stars value={entry.rating} />}
          {entry.memo && <p className="whitespace-pre-wrap text-stone-700">{entry.memo}</p>}
        </div>
      )}

      {editing ? (
        <div className="space-y-2">
          <div className="flex items-center gap-2 text-xs">
            <span className="font-bold text-stone-700">별점</span>
            <Stars value={rating ?? 0} onChange={setRating} />
            {rating && <button type="button" onClick={() => setRating(null)} className="text-[11px] text-stone-500 underline">지우기</button>}
          </div>
          <textarea value={memo} onChange={(e) => setMemo(e.target.value)} maxLength={1000} rows={3}
                    placeholder="나만 보는 관람 메모 (1000자까지)"
                    className="w-full bg-stone-50 border border-stone-300 rounded-xl px-3 py-2 text-sm sm:text-xs focus:ring-2 focus:ring-amber-400 outline-none" />
          {error && <p role="alert" className="text-xs font-bold text-rose-700">{error}</p>}
          <div className="flex gap-2">
            <button type="button" onClick={save} disabled={busy}
                    className="px-3 py-2 rounded-xl bg-stone-900 text-white text-xs font-bold disabled:opacity-50 inline-flex items-center gap-1">
              {busy && <Loader2 className="w-3.5 h-3.5 animate-spin" />} 저장
            </button>
            <button type="button" onClick={() => { setEditing(false); setRating(entry.rating); setMemo(entry.memo ?? ''); setError(''); }}
                    className="px-3 py-2 rounded-xl border border-stone-300 text-xs font-bold text-stone-700">
              취소
            </button>
          </div>
        </div>
      ) : entry.recordEditable && (
        <button type="button" onClick={() => setEditing(true)}
                className="text-xs font-bold text-stone-600 hover:text-stone-900 inline-flex items-center gap-1">
          <PencilLine className="w-3.5 h-3.5" /> {entry.rating || entry.memo ? '메모·별점 고치기' : '메모·별점 남기기'}
        </button>
      )}
    </li>
  );
}

function Stars({ value, onChange }: { value: number; onChange?: (v: number) => void }) {
  return (
    <span className="inline-flex items-center gap-0.5" aria-label={`별점 ${value}점`}>
      {[1, 2, 3, 4, 5].map((n) => {
        const icon = <Star className={`w-4 h-4 ${n <= value ? 'fill-amber-400 text-amber-400' : 'text-stone-300'}`} />;
        return onChange ? (
          <button key={n} type="button" onClick={() => onChange(n)} aria-label={`${n}점`} className="p-0.5">{icon}</button>
        ) : <span key={n}>{icon}</span>;
      })}
    </span>
  );
}
