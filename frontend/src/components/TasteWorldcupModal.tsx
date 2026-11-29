import React, { useCallback, useEffect, useState } from 'react';
import { X, Trophy, RotateCcw, Loader2 } from 'lucide-react';
import { CultureEvent } from '../types';
import { ApiError } from '../api/http';
import { Tournament, fetchCurrentTournament, pickTournament, startTournament } from '../api/recommend';

interface TasteWorldcupModalProps {
  isOpen: boolean;
  onClose: () => void;
  /** 예전 화면 호환용. 후보는 서버가 실제 행사에서 고르므로 쓰지 않는다 */
  events?: CultureEvent[];
  onOpenEvent: (event: CultureEvent) => void;
  onLogin?: () => void;
}

/** 한 후보 카드 (행사가 숨김 처리되면 event가 null) */
const Contender: React.FC<{
  event: CultureEvent | null;
  tone: 'rose' | 'emerald';
  disabled: boolean;
  onPick: () => void;
}> = ({ event, tone, disabled, onPick }) => (
  <button
    type="button"
    onClick={onPick}
    disabled={disabled}
    className={`p-2 sm:p-4 rounded-xl border-2 border-stone-900 text-left cursor-pointer transition-all flex flex-col justify-between group disabled:opacity-60 disabled:cursor-wait ${
      tone === 'rose' ? 'bg-[#fff5f5] hover:bg-[#ffe4e6]' : 'bg-[#f0fdf4] hover:bg-[#dcfce7]'
    }`}
  >
    <div>
      <div className="aspect-[4/3] rounded-lg overflow-hidden border border-stone-900 bg-stone-100 mb-2 sm:mb-3 flex items-center justify-center">
        {event?.imageUrl ? (
          <img src={event.imageUrl} alt={event.title} className="w-full h-full object-cover group-hover:scale-105 transition-transform" />
        ) : (
          <span className="text-stone-400 font-black text-xs">{event?.categoryName || '이미지 없음'}</span>
        )}
      </div>
      <span className="text-[10px] font-bold text-stone-600 bg-white px-1.5 sm:px-2 py-0.5 rounded border border-stone-300 inline-block max-w-full truncate">
        {event ? [event.categoryName, event.location].filter(Boolean).join(' · ') : '볼 수 없는 행사'}
      </span>
      <h3 className="font-black text-xs sm:text-sm text-stone-900 mt-1 line-clamp-2">{event?.title ?? '비공개된 행사예요'}</h3>
      {event && <p className="hidden sm:block text-xs text-stone-600 mt-1 line-clamp-1">{event.spot || event.date}</p>}
    </div>
    <span
      className={`mt-3 sm:mt-4 w-full py-2 sm:py-2.5 rounded-lg bg-stone-900 text-white text-[11px] sm:text-xs font-black text-center transition-colors ${
        tone === 'rose' ? 'group-hover:bg-rose-600' : 'group-hover:bg-emerald-600'
      }`}
    >
      이 행사 선택
    </span>
  </button>
);

/**
 * [R-08] 취향 월드컵, [R-09] 결과.
 * 대진·진행은 서버가 관리한다 (실제 진행 중·예정 행사 8강). 결과는 내 취향 점수(member_taste)에 더해져 추천에 반영된다.
 * 열 때마다 서버에서 진행 중인 판을 받아 오므로, ?tab=taste 로 바로 들어와도 대진이 비지 않는다.
 */
export const TasteWorldcupModal: React.FC<TasteWorldcupModalProps> = ({ isOpen, onClose, onOpenEvent, onLogin }) => {
  const [tournament, setTournament] = useState<Tournament | null>(null);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [needsLogin, setNeedsLogin] = useState(false);

  const handleError = (e: unknown) => {
    if (e instanceof ApiError && e.status === 401) {
      setNeedsLogin(true);
      return;
    }
    setError(e instanceof Error ? e.message : '월드컵을 불러오지 못했어요.');
  };

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    setNeedsLogin(false);
    try {
      const current = await fetchCurrentTournament();
      setTournament(current ?? (await startTournament(8)));
    } catch (e) {
      handleError(e);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (isOpen) void load();
  }, [isOpen, load]);

  if (!isOpen) return null;

  const pick = async (eventId: number | null) => {
    if (!tournament || eventId == null || busy) return;
    setBusy(true);
    setError(null);
    try {
      setTournament(await pickTournament(tournament, eventId));
    } catch (e) {
      handleError(e);
      // 다른 탭에서 진행했거나 이미 끝난 판이면 서버 상태로 다시 맞춘다
      if (e instanceof ApiError && e.status === 409) void load();
    } finally {
      setBusy(false);
    }
  };

  const restart = async (size: 8 | 16) => {
    setBusy(true);
    setError(null);
    try {
      setTournament(await startTournament(size));
    } catch (e) {
      handleError(e);
    } finally {
      setBusy(false);
    }
  };

  const winner = tournament?.status === 'COMPLETED' ? tournament.winner : null;
  const finished = tournament?.status === 'COMPLETED';
  const progress = tournament && tournament.totalPicks > 0 ? Math.round((tournament.pickedCount / tournament.totalPicks) * 100) : 0;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 backdrop-blur-xs p-3 sm:p-4 select-none">
      <div className="w-full max-w-2xl bg-white border-2 border-stone-900 rounded-2xl overflow-hidden flex flex-col max-h-[90vh]">
        {/* Header */}
        <div className="p-4 sm:p-5 border-b-2 border-stone-900 bg-[#faf8f5] flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0">
            <div className="w-8 h-8 rounded-lg bg-amber-400 text-stone-900 flex items-center justify-center font-bold border border-stone-900 flex-shrink-0">
              <Trophy className="w-4 h-4" />
            </div>
            <div className="min-w-0">
              <h2 className="font-black text-stone-900 text-base leading-tight">팝콘 취향 월드컵</h2>
              <p className="text-[11px] text-stone-500 font-medium truncate">
                {finished
                  ? '최종 우승작 선정 완료!'
                  : tournament
                    ? `${tournament.startSize}강 토너먼트 · ${tournament.roundLabel} ${tournament.matchNo} / ${tournament.totalMatches} 경기`
                    : '실제 진행 중인 행사로 취향을 찾아요'}
              </p>
            </div>
          </div>
          <button type="button" onClick={onClose} aria-label="닫기" className="p-1.5 rounded-lg hover:bg-stone-200 text-stone-500 hover:text-stone-900 cursor-pointer">
            <X className="w-5 h-5" />
          </button>
        </div>

        {tournament && !finished && (
          <div className="h-1.5 bg-stone-100" role="progressbar" aria-valuenow={progress} aria-valuemin={0} aria-valuemax={100}>
            <div className="h-full bg-amber-400 transition-all" style={{ width: `${progress}%` }} />
          </div>
        )}

        {/* Body */}
        <div className="p-4 sm:p-6 flex-1 overflow-y-auto">
          {error && (
            <p role="alert" className="mb-4 p-3 rounded-xl bg-rose-50 border border-rose-200 text-xs font-bold text-rose-700 text-center">
              {error}
            </p>
          )}

          {needsLogin ? (
            <div className="py-10 text-center space-y-3">
              <p className="text-sm font-bold text-stone-700">로그인하면 취향 월드컵에 참여할 수 있어요.</p>
              <p className="text-xs text-stone-500">고른 결과는 내 맞춤 추천에 반영돼요.</p>
              {onLogin && (
                <button type="button" onClick={onLogin} className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black cursor-pointer">
                  로그인
                </button>
              )}
            </div>
          ) : loading && !tournament ? (
            <div className="py-16 flex flex-col items-center gap-2 text-stone-400 text-xs font-bold">
              <Loader2 className="w-6 h-6 animate-spin" /> 대진표를 만드는 중…
            </div>
          ) : tournament && !finished ? (
            <div className="space-y-4 sm:space-y-6">
              <div className="text-center">
                <span className="px-3 py-1 rounded-full bg-stone-100 text-stone-700 text-xs font-bold border border-stone-300">
                  더 끌리는 문화 행사를 선택해주세요
                </span>
              </div>
              <div className="grid grid-cols-2 gap-2 sm:gap-4">
                <Contender event={tournament.left} tone="rose" disabled={busy} onPick={() => void pick(tournament.leftEventId)} />
                <Contender event={tournament.right} tone="emerald" disabled={busy} onPick={() => void pick(tournament.rightEventId)} />
              </div>
            </div>
          ) : finished ? (
            /* [R-09] 결과 */
            <div className="text-center py-4 sm:py-6 space-y-4">
              <div className="inline-block p-3 rounded-full bg-amber-100 text-amber-900 border border-amber-300 text-2xl animate-bounce">👑</div>
              <h3 className="text-xl sm:text-2xl font-black text-stone-900">나의 원픽 문화 행사!</h3>
              {tournament.topCategories.length > 0 && (
                <p className="text-xs text-stone-500 max-w-md mx-auto">
                  취향 분석 결과 <strong>{tournament.topCategories.map((t) => t.label).join(' · ')}</strong> 순으로 점수가 높아요.
                  내 맞춤 추천에 반영했어요.
                </p>
              )}

              {winner ? (
                <div className="max-w-sm mx-auto p-4 rounded-xl border-2 border-stone-900 bg-stone-50 text-left">
                  {winner.imageUrl ? (
                    <img src={winner.imageUrl} alt={winner.title} className="w-full aspect-[16/9] object-cover rounded-lg border border-stone-900" />
                  ) : (
                    <div className="w-full aspect-[16/9] rounded-lg border border-stone-900 bg-stone-100 flex items-center justify-center text-stone-400 font-black text-sm">
                      {winner.categoryName}
                    </div>
                  )}
                  <div className="mt-3 space-y-1">
                    <span className="text-xs font-bold text-rose-700 bg-rose-50 px-2 py-0.5 rounded border border-rose-200">{winner.categoryName}</span>
                    <h4 className="font-black text-base text-stone-900">{winner.title}</h4>
                    <p className="text-xs text-stone-600">{[winner.spot, winner.date].filter(Boolean).join(' · ')}</p>
                  </div>
                </div>
              ) : (
                <p className="text-xs text-stone-400">우승 행사가 지금은 공개되어 있지 않아요.</p>
              )}

              <div className="flex flex-wrap items-center justify-center gap-2 sm:gap-3 pt-3">
                {winner && (
                  <button
                    type="button"
                    onClick={() => {
                      onClose();
                      onOpenEvent(winner);
                    }}
                    className="px-5 py-2.5 rounded-xl bg-stone-900 text-white text-xs font-black hover:bg-stone-800 cursor-pointer"
                  >
                    우승 행사 보러 가기
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => void restart(8)}
                  disabled={busy}
                  className="px-4 py-2.5 rounded-xl border border-stone-300 text-xs font-bold hover:bg-stone-100 flex items-center gap-1 cursor-pointer disabled:opacity-50"
                >
                  <RotateCcw className="w-3.5 h-3.5" /> 다시 하기
                </button>
                <button
                  type="button"
                  onClick={() => void restart(16)}
                  disabled={busy}
                  className="px-4 py-2.5 rounded-xl border border-stone-300 text-xs font-bold hover:bg-stone-100 cursor-pointer disabled:opacity-50"
                >
                  16강 도전
                </button>
              </div>
            </div>
          ) : !error ? null : (
            <div className="text-center">
              <button type="button" onClick={() => void load()} className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black cursor-pointer">
                다시 불러오기
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
