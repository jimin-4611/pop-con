import { useCallback, useEffect, useState } from 'react';
import { Bell, Clock, Gift, Loader2, RefreshCw, Ticket } from 'lucide-react';
import {
  cancelWaitlist, declineOffer, fetchMyWaitlists, purchaseOffer, type MyWaitlist, type WaitlistState,
} from '../api/waitlist';
import {
  cancelLotteryEntry, fetchMyLotteryEntries, forfeitLotteryWin, purchaseLotteryWin, type EntryState,
  type MyLotteryEntry,
} from '../api/lottery';
import type { HoldResponse } from '../api/ticketingBooking';
import { formatServerTime, showTimeLabel } from '../api/myTicketing';
import { formatSeatPrice } from './ticketingSeat';
import { OfferPaymentPanel } from './OfferPaymentPanel';
import { startPolling } from '../utils/poll';
import { COMING_SOON } from '../featureFlags';

/**
 * [W-01~W-07] 내 취소표 대기·구매권, [L-04][L-05] 내 추첨 응모·당첨 결제.
 * 대기 신청과 추첨 응모는 티켓팅 상세 화면에서 한다. 남은 시간은 서버가 준 시각 기준으로 센다.
 */

const REFRESH_MS = 30_000;

const WAITLIST_LABEL: Record<WaitlistState, { text: string; tone: string }> = {
  WAITING: { text: '대기 중', tone: 'bg-amber-100 text-amber-900 border-amber-300' },
  OFFERED: { text: '구매권 도착', tone: 'bg-rose-100 text-rose-900 border-rose-300' },
  COMPLETED: { text: '구매 완료', tone: 'bg-emerald-100 text-emerald-900 border-emerald-300' },
  CANCELLED: { text: '취소', tone: 'bg-stone-100 text-stone-600 border-stone-300' },
  EXPIRED: { text: '구매권 만료', tone: 'bg-stone-100 text-stone-600 border-stone-300' },
  CLOSED: { text: '판매 종료로 마감', tone: 'bg-stone-100 text-stone-600 border-stone-300' },
};

const ENTRY_LABEL: Record<EntryState, { text: string; tone: string }> = {
  APPLIED: { text: '응모 완료', tone: 'bg-amber-100 text-amber-900 border-amber-300' },
  CANCELLED: { text: '응모 취소', tone: 'bg-stone-100 text-stone-600 border-stone-300' },
  WON: { text: '당첨 · 결제 대기', tone: 'bg-rose-100 text-rose-900 border-rose-300' },
  LOST: { text: '낙첨', tone: 'bg-stone-100 text-stone-600 border-stone-300' },
  PAID: { text: '당첨 · 결제 완료', tone: 'bg-emerald-100 text-emerald-900 border-emerald-300' },
  FORFEITED: { text: '당첨 취소 (기한 초과·포기)', tone: 'bg-stone-100 text-stone-600 border-stone-300' },
};

const errorText = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';

function pricesLabel(prices: number[]) {
  return prices.length === 0 ? '모든 등급' : prices.map(formatSeatPrice).join(' · ');
}

function formatRemaining(ms: number) {
  const seconds = Math.max(0, Math.ceil(ms / 1000));
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  const rest = String(seconds % 60).padStart(2, '0');
  return hours > 0 ? `${hours}시간 ${String(minutes).padStart(2, '0')}분` : `${String(minutes).padStart(2, '0')}:${rest}`;
}

type Paying = { key: string; hold: HoldResponse; title: string; seatLabel: string };

interface Props {
  signedIn: boolean;
  onLogin: () => void;
  onOpenTicketing: (ticketingId: number) => void;
  /** false면 취소표 대기(W)는 "준비 중"으로 막고 추첨 응모·당첨 결제만 보여 준다 (FEATURES.waitlist) */
  showWaitlist?: boolean;
}

export function WaitlistView({ signedIn, onLogin, onOpenTicketing, showWaitlist = true }: Props) {
  const [waitlists, setWaitlists] = useState<MyWaitlist[]>();
  const [entries, setEntries] = useState<MyLotteryEntry[]>();
  const [clock, setClock] = useState<{ serverNow: number; receivedAt: number }>();
  const [now, setNow] = useState(Date.now());
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState<string>();
  const [paying, setPaying] = useState<Paying>();

  const load = useCallback(async (signal?: AbortSignal) => {
    const [mine, lottery] = await Promise.all([
      showWaitlist ? fetchMyWaitlists(signal) : Promise.resolve(undefined),
      fetchMyLotteryEntries(signal),
    ]);
    setWaitlists(mine?.waitlists ?? []);
    setEntries(lottery.entries);
    setClock({ serverNow: Date.parse(lottery.serverNow), receivedAt: Date.now() });
    setError('');
  }, [showWaitlist]);

  useEffect(() => {
    if (!signedIn) return;
    // 앞 요청이 끝난 뒤 다음 요청, 숨긴 탭은 쉬고 돌아오면 바로 다시 읽는다
    return startPolling({
      delayMs: REFRESH_MS,
      run: signal => load(signal).catch(cause => {
        if (!signal.aborted) setError(errorText(cause));
      }),
    });
  }, [signedIn, load]);

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);

  /** 서버 시각(LocalDateTime 문자열)까지 남은 시간. 이 브라우저 시계가 틀려도 서버 기준으로 센다 */
  const remainingUntil = (value: string | null) => {
    if (!value || !clock) return null;
    return Date.parse(value) - (clock.serverNow + (now - clock.receivedAt));
  };

  async function act(key: string, action: () => Promise<string | void>) {
    setBusy(key);
    setMessage('');
    try {
      const result = await action();
      if (result) setMessage(result);
      await load();
    } catch (cause) {
      setMessage(errorText(cause));
      load().catch(() => undefined);
    } finally {
      setBusy(undefined);
    }
  }

  async function startPayment(key: string, title: string, seatLabel: string, create: () => Promise<HoldResponse>) {
    setBusy(key);
    setMessage('');
    try {
      setPaying({ key, hold: await create(), title, seatLabel });
    } catch (cause) {
      setMessage(errorText(cause));
      load().catch(() => undefined);
    } finally {
      setBusy(undefined);
    }
  }

  const badge = showWaitlist ? '취소표 대기 · 추첨' : '추첨 응모';

  if (!signedIn) {
    return (
      <section className="mx-auto max-w-xl space-y-3 rounded-3xl border-2 border-stone-900 bg-white p-8 text-center">
        <Clock className="mx-auto h-8 w-8 text-stone-400" />
        <h1 className="text-lg font-black text-stone-900">{badge}</h1>
        <p className="text-sm text-stone-600">
          {showWaitlist ? '로그인하면 내가 신청한 취소표 대기와 추첨 응모를 볼 수 있어요.' : '로그인하면 내 추첨 응모와 당첨 좌석을 볼 수 있어요.'}
        </p>
        <button type="button" onClick={onLogin}
          className="cursor-pointer rounded-xl bg-stone-900 px-4 py-2.5 text-sm font-bold text-white hover:bg-stone-700">
          로그인
        </button>
      </section>
    );
  }

  const offered = (waitlists ?? []).filter(w => w.status === 'OFFERED');
  const won = (entries ?? []).filter(e => e.status === 'WON');

  return (
    <div className="mx-auto max-w-5xl space-y-6 py-2">
      <div className="rounded-2xl border-2 border-stone-900 bg-white p-5 sm:p-6">
        <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
          <div className="min-w-0">
            <div className="inline-flex items-center gap-1.5 rounded-full border border-amber-300 bg-amber-100 px-3 py-1 text-xs font-bold text-amber-900">
              <Clock className="h-3.5 w-3.5" />
              <span>{badge}</span>
            </div>
            <h2 className="mt-1.5 text-xl font-black tracking-tight text-stone-900 sm:text-2xl">
              {showWaitlist ? '내 대기 · 응모 현황' : '내 추첨 응모 현황'}
            </h2>
            <p className="mt-0.5 text-xs text-stone-500 sm:text-sm">
              {showWaitlist && '매진된 행사에 취소표가 나오면 신청 순서대로 30분 동안 살 수 있는 구매권을 드려요. '}
              추첨 당첨 좌석은 24시간 안에 결제해 주세요.
            </p>
          </div>
          <button type="button" onClick={() => act('refresh', () => Promise.resolve())} disabled={busy !== undefined}
            className="flex shrink-0 cursor-pointer items-center gap-1.5 self-start rounded-xl border-2 border-stone-900 px-3 py-2 text-xs font-bold hover:bg-stone-50 disabled:opacity-50 sm:self-auto">
            <RefreshCw className="h-3.5 w-3.5" /> 새로고침
          </button>
        </div>
      </div>

      {error && <p role="alert" className="rounded-2xl border-2 border-rose-300 bg-rose-50 px-4 py-3 text-sm font-bold text-rose-800">{error}</p>}
      {message && <p role="status" className="rounded-2xl border border-stone-300 bg-white px-4 py-3 text-sm text-stone-800">{message}</p>}
      {(waitlists === undefined || entries === undefined) && !error && (
        <p role="status" className="text-sm text-stone-500"><Loader2 className="mr-1 inline h-4 w-4 animate-spin" />불러오는 중…</p>
      )}

      {/* [W-03] 구매권 */}
      {offered.map(waitlist => {
        const active = waitlist.offers.filter(o => o.status === 'OFFERED');
        const expiresAt = active.map(o => o.expiresAt).sort()[0] ?? null;
        const remaining = remainingUntil(expiresAt);
        const key = `w-${waitlist.waitlistId}`;
        const seatLabel = active.map(o => `${o.seatName} (${formatSeatPrice(o.price)})`).join(', ');
        return (
          <section key={key} className="space-y-4 rounded-2xl border-2 border-amber-500 bg-[#fffbeb] p-5 sm:p-6">
            <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
              <div className="min-w-0 space-y-1">
                <div className="inline-flex items-center gap-1.5 rounded-full bg-amber-400 px-2.5 py-0.5 text-xs font-black text-stone-900">
                  <Bell className="h-3.5 w-3.5" /> 취소표 구매권 도착
                </div>
                <h3 className="break-words text-lg font-black text-stone-900 sm:text-xl">{waitlist.title} — {active.length}매</h3>
                <p className="break-words text-xs text-stone-600">{showTimeLabel(waitlist.showStartsAt, waitlist.roundNo)} · {seatLabel}</p>
              </div>
              <div className="min-w-[140px] rounded-xl border-2 border-stone-900 bg-white p-3 text-center">
                <span className="block text-[10px] font-bold tracking-widest text-stone-400">남은 구매 시간</span>
                <span className="font-mono text-2xl font-black tracking-wider text-rose-600">
                  {remaining === null ? '-' : formatRemaining(remaining)}
                </span>
                <span className="mt-0.5 block text-[10px] text-stone-400">지나면 다음 대기자에게 넘어가요</span>
              </div>
            </div>
            {paying?.key === key ? (
              <OfferPaymentPanel hold={paying.hold} title={paying.title} seatLabel={paying.seatLabel}
                onFinished={() => { setPaying(undefined); load().catch(() => undefined); }} />
            ) : (
              <div className="flex flex-wrap items-center gap-2 border-t border-amber-200 pt-3">
                <button type="button" disabled={busy !== undefined || (remaining !== null && remaining <= 0)}
                  onClick={() => startPayment(key, waitlist.title, seatLabel, () => purchaseOffer(waitlist.waitlistId))}
                  className="flex cursor-pointer items-center gap-2 rounded-xl bg-stone-900 px-5 py-3 text-xs font-black text-white hover:bg-stone-800 disabled:cursor-default disabled:opacity-50">
                  {busy === key ? <Loader2 className="h-4 w-4 animate-spin" /> : <Ticket className="h-4 w-4" />}
                  구매권으로 결제하기
                </button>
                <button type="button" disabled={busy !== undefined}
                  onClick={() => {
                    if (!window.confirm('구매권을 포기할까요? 좌석은 다음 대기자에게 넘어가고 되돌릴 수 없어요.')) return;
                    act(key, async () => { await declineOffer(waitlist.waitlistId); return '구매권을 포기했어요.'; });
                  }}
                  className="cursor-pointer rounded-xl border border-stone-300 bg-white px-4 py-3 text-xs font-bold text-stone-700 hover:bg-stone-100 disabled:opacity-50">
                  다음 대기자에게 양보하기
                </button>
              </div>
            )}
          </section>
        );
      })}

      {/* [L-04] 당첨 좌석 결제 */}
      {won.map(entry => {
        const active = entry.seats.filter(s => s.status === 'OFFERED');
        const remaining = remainingUntil(entry.payDeadlineAt);
        const key = `l-${entry.entryId}`;
        const seatLabel = active.map(s => `${s.seatName} (${formatSeatPrice(s.price)})`).join(', ');
        return (
          <section key={key} className="space-y-4 rounded-2xl border-2 border-purple-700 bg-purple-50 p-5 sm:p-6">
            <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
              <div className="min-w-0 space-y-1">
                <div className="inline-flex items-center gap-1.5 rounded-full bg-purple-300 px-2.5 py-0.5 text-xs font-black text-stone-900">
                  <Gift className="h-3.5 w-3.5" /> 추첨 당첨
                </div>
                <h3 className="break-words text-lg font-black text-stone-900 sm:text-xl">{entry.title} — {active.length}매</h3>
                <p className="break-words text-xs text-stone-600">{showTimeLabel(entry.showStartsAt, entry.roundNo)} · {seatLabel}</p>
              </div>
              <div className="min-w-[140px] rounded-xl border-2 border-stone-900 bg-white p-3 text-center">
                <span className="block text-[10px] font-bold tracking-widest text-stone-400">결제 기한까지</span>
                <span className="font-mono text-xl font-black text-rose-600">{remaining === null ? '-' : formatRemaining(remaining)}</span>
                <span className="mt-0.5 block text-[10px] text-stone-400">{formatServerTime(entry.payDeadlineAt)}</span>
              </div>
            </div>
            {paying?.key === key ? (
              <OfferPaymentPanel hold={paying.hold} title={paying.title} seatLabel={paying.seatLabel}
                onFinished={() => { setPaying(undefined); load().catch(() => undefined); }} />
            ) : (
              <div className="flex flex-wrap items-center gap-2 border-t border-purple-200 pt-3">
                <button type="button" disabled={busy !== undefined || (remaining !== null && remaining <= 0)}
                  onClick={() => startPayment(key, entry.title, seatLabel, () => purchaseLotteryWin(entry.entryId))}
                  className="flex cursor-pointer items-center gap-2 rounded-xl bg-stone-900 px-5 py-3 text-xs font-black text-white hover:bg-stone-800 disabled:cursor-default disabled:opacity-50">
                  {busy === key ? <Loader2 className="h-4 w-4 animate-spin" /> : <Ticket className="h-4 w-4" />}
                  당첨 좌석 결제하기
                </button>
                <button type="button" disabled={busy !== undefined}
                  onClick={() => {
                    if (!window.confirm('당첨을 포기할까요? 좌석이 반환되고 되돌릴 수 없어요.')) return;
                    act(key, async () => { await forfeitLotteryWin(entry.entryId); return '당첨을 포기했어요.'; });
                  }}
                  className="cursor-pointer rounded-xl border border-stone-300 bg-white px-4 py-3 text-xs font-bold text-stone-700 hover:bg-stone-100 disabled:opacity-50">
                  당첨 포기
                </button>
              </div>
            )}
          </section>
        );
      })}

      {/* [W-01] 내 대기 목록 */}
      {showWaitlist && waitlists && (
        <section className="space-y-3 rounded-2xl border-2 border-stone-900 bg-white p-5 sm:p-6">
          <h3 className="border-b border-stone-200 pb-2 text-base font-black text-stone-900">내가 신청한 취소표 대기</h3>
          {waitlists.length === 0 ? (
            <p className="py-4 text-center text-sm text-stone-500">신청한 대기가 없어요. 매진된 행사의 티켓팅 화면에서 대기 신청할 수 있어요.</p>
          ) : (
            <ul className="space-y-3">
              {waitlists.map(waitlist => {
                const label = WAITLIST_LABEL[waitlist.status];
                const key = `wc-${waitlist.waitlistId}`;
                return (
                  <li key={waitlist.waitlistId}
                    className={`flex flex-col justify-between gap-3 rounded-xl border p-4 sm:flex-row sm:items-center ${waitlist.status === 'WAITING' || waitlist.status === 'OFFERED' ? 'border-stone-300 bg-stone-50' : 'border-stone-200 bg-white'}`}>
                    <div className="min-w-0 space-y-1">
                      <span className={`inline-block rounded border px-2 py-0.5 text-[10px] font-bold ${label.tone}`}>{label.text}</span>
                      <button type="button" onClick={() => onOpenTicketing(waitlist.ticketingId)}
                        className="block cursor-pointer break-words text-left text-sm font-black text-stone-900 hover:underline">
                        {waitlist.title}
                      </button>
                      <p className="break-words text-xs text-stone-500">
                        {showTimeLabel(waitlist.showStartsAt, waitlist.roundNo)} · 희망 등급 {pricesLabel(waitlist.prices)} · {waitlist.qty}매
                      </p>
                      <p className="text-[11px] text-stone-400">신청 {formatServerTime(waitlist.createdAt)}</p>
                    </div>
                    <div className="flex shrink-0 items-center gap-3">
                      {waitlist.status === 'WAITING' && waitlist.rank !== null && (
                        <div className="text-right">
                          <span className="block text-[10px] text-stone-400">내 대기 순번</span>
                          <span className="font-mono text-base font-black text-stone-900">{waitlist.rank}번째</span>
                        </div>
                      )}
                      {waitlist.status === 'WAITING' && (
                        <button type="button" disabled={busy !== undefined}
                          onClick={() => {
                            if (!window.confirm('대기 신청을 취소할까요? 다시 신청하면 맨 뒤에 서요.')) return;
                            act(key, async () => { await cancelWaitlist(waitlist.waitlistId); return '대기 신청을 취소했어요.'; });
                          }}
                          className="cursor-pointer rounded-lg border border-stone-300 px-3 py-1.5 text-xs text-stone-600 hover:bg-stone-100 disabled:opacity-50">
                          {busy === key ? <Loader2 className="inline h-3.5 w-3.5 animate-spin" /> : '신청 취소'}
                        </button>
                      )}
                    </div>
                  </li>
                );
              })}
            </ul>
          )}
        </section>
      )}

      {/* [L-05] 내 추첨 응모 */}
      {entries && (
        <section className="space-y-3 rounded-2xl border-2 border-stone-900 bg-white p-5 sm:p-6">
          <h3 className="border-b border-stone-200 pb-2 text-base font-black text-stone-900">내 추첨 응모</h3>
          {entries.length === 0 ? (
            <p className="py-4 text-center text-sm text-stone-500">응모한 추첨이 없어요.</p>
          ) : (
            <ul className="space-y-3">
              {entries.map(entry => {
                const label = ENTRY_LABEL[entry.status];
                const key = `lc-${entry.entryId}`;
                return (
                  <li key={entry.entryId}
                    className="flex flex-col justify-between gap-3 rounded-xl border border-stone-200 p-4 sm:flex-row sm:items-center">
                    <div className="min-w-0 space-y-1">
                      <span className={`inline-block rounded border px-2 py-0.5 text-[10px] font-bold ${label.tone}`}>{label.text}</span>
                      <button type="button" onClick={() => onOpenTicketing(entry.ticketingId)}
                        className="block cursor-pointer break-words text-left text-sm font-black text-stone-900 hover:underline">
                        {entry.title}
                      </button>
                      <p className="break-words text-xs text-stone-500">
                        {showTimeLabel(entry.showStartsAt, entry.roundNo)} · 희망 등급 {entry.prices.map((p, i) => `${i + 1}순위 ${formatSeatPrice(p)}`).join(' · ')} · {entry.qty}매
                      </p>
                      <p className="text-[11px] text-stone-400">추첨 {formatServerTime(entry.drawAt)}</p>
                      {entry.seats.length > 0 && (
                        <p className="break-words text-xs text-stone-600">
                          배정 좌석 {entry.seats.map(s => s.seatName).join(', ')}
                        </p>
                      )}
                    </div>
                    {entry.status === 'APPLIED' && (
                      <button type="button" disabled={busy !== undefined}
                        onClick={() => {
                          if (!window.confirm('응모를 취소할까요? 응모 기간 안에는 다시 응모할 수 있어요.')) return;
                          act(key, async () => { await cancelLotteryEntry(entry.entryId); return '응모를 취소했어요.'; });
                        }}
                        className="shrink-0 cursor-pointer self-start rounded-lg border border-stone-300 px-3 py-1.5 text-xs text-stone-600 hover:bg-stone-100 disabled:opacity-50 sm:self-auto">
                        {busy === key ? <Loader2 className="inline h-3.5 w-3.5 animate-spin" /> : '응모 취소'}
                      </button>
                    )}
                  </li>
                );
              })}
            </ul>
          )}
        </section>
      )}

      {!showWaitlist && (
        <p className="rounded-2xl border border-stone-300 bg-white px-4 py-3 text-center text-sm text-stone-500">
          취소표 대기 신청은 {COMING_SOON}이에요.
        </p>
      )}
    </div>
  );
}
