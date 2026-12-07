import { useCallback, useEffect, useRef, useState } from 'react';
import { ArrowLeft, ScanLine, Ticket, Users } from 'lucide-react';
import { COMING_SOON, FEATURES } from '../featureFlags';
import { fetchTicketingDetail, type TicketingRound } from '../api/ticketing';
import { fetchTicketingWaitingStatus } from '../api/ticketingWaitingRoom';
import { categoryName, priceLabel } from './ticketingDisplay';
import { useEventMascot } from './mascotIcon';
import { TicketingLayoutInfo } from './TicketingLayoutInfo';
import { TicketingBookingFlow } from './TicketingBookingFlow';
import { TicketingWaitingRoomDialog } from './TicketingWaitingRoomDialog';
import { TicketingGroupBooking } from './TicketingGroupBooking';
// [W-01][L-02] 취소표 대기·추첨 응모
import { fetchLotteryInfo, type LotteryInfo } from '../api/lottery';
import { TicketingLotteryPanel } from './TicketingLotteryPanel';
import { TicketingWaitlistPanel } from './TicketingWaitlistPanel';

/** [T-18] 대기실은 오픈 10분 전부터 줄을 받는다 (서버 Policy.WAITING_ROOM_ENTRY_BEFORE_MINUTES와 같은 값). 입장은 오픈 시각부터 */
const WAITING_ROOM_ENTRY_BEFORE_MS = 10 * 60_000;

const dateTime = new Intl.DateTimeFormat('ko-KR', {
  year: 'numeric', month: 'long', day: 'numeric', weekday: 'short',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: 'Asia/Seoul',
});

const roundTime = new Intl.DateTimeFormat('ko-KR', {
  month: 'numeric', day: 'numeric', weekday: 'short',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: 'Asia/Seoul',
});

type Detail = Awaited<ReturnType<typeof fetchTicketingDetail>>;

/** [P][T] "2회 · 12/1(월) 19:00 · 잔여 12석 · 결제 진행 중 2석" (매진 판정은 공통 규칙 3) */
function roundChipLabel(round: TicketingRound) {
  const part = Object.fromEntries(roundTime.formatToParts(new Date(round.startsAt)).map(p => [p.type, p.value]));
  const status = !round.open ? '판매 종료'
    : round.available > 0 ? `잔여 ${round.available}석${round.holding > 0 ? ` · 결제 진행 중 ${round.holding}석` : ''}`
      : round.holding > 0 ? `결제 진행 중 ${round.holding}석` : '매진';
  return `${round.roundNo}회 · ${part.month}/${part.day}(${part.weekday}) ${part.hour}:${part.minute} · ${status}`;
}

interface Props {
  ticketingId: string;
  signedIn: boolean;
  onLogin: () => void;
  onBack: () => void;
  /** 목록으로 돌아가는 버튼 글자 (기본 '티켓팅 목록') */
  backLabel?: string;
  /** [T-16] 관계자에게만 검표 화면 바로가기 (행사 소유자 확인은 서버가 한다) */
  onOpenCheckin?: () => void;
  /** [T-20] 그룹 예매 화면으로 열기: 'open'이면 그룹 예매 화면, 그 밖의 값은 초대 코드 (?group=) */
  initialGroup?: string | null;
  /** [T-20] 그룹 예매 화면을 열고 닫을 때 (주소의 group= 동기화) */
  onGroupChange?: (group: string | null) => void;
  /** [P][T] 다른 회차의 티켓팅으로 이동. replace면 방문 기록을 남기지 않는다 (자동 이동) */
  onSelectRound?: (ticketingId: number, replace: boolean) => void;
  /** [T-18] 행사 상세의 예매 버튼으로 들어왔으면 예매하기를 다시 누르지 않아도 바로 대기실에 입장을 요청한다 */
  enterBooking?: boolean;
  /** enterBooking을 처리했을 때 (주소의 enter= 정리) */
  onEnterHandled?: () => void;
}

export function TicketingDetailPage({ ticketingId, signedIn, onLogin, onBack, backLabel = '티켓팅 목록', onOpenCheckin, initialGroup = null, onGroupChange, onSelectRound, enterBooking = false, onEnterHandled }: Props) {
  const [detail, setDetail] = useState<Detail>();
  const [now, setNow] = useState<number>();
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const [waitingRoomOpen, setWaitingRoomOpen] = useState(false);
  const [admitted, setAdmitted] = useState(false);
  const [checkingAdmission, setCheckingAdmission] = useState(false);
  // [T-06][T-07] 좌석 화면에 선점·확정 대기·결과가 떠 있는지. 판매 마감 뒤에도 결제는 이어 가야 해서 화면을 유지한다
  const [bookingActive, setBookingActive] = useState(false);
  // [T-20] 그룹 예매 화면. 초대 링크로 들어왔으면 처음부터 연다
  // 그룹 예매가 준비 중(FEATURES.groupBooking = false)이면 초대 링크로 들어와도 열지 않는다
  const [groupMode, setGroupMode] = useState<boolean>(FEATURES.groupBooking && Boolean(initialGroup));
  const inviteCode = FEATURES.groupBooking && initialGroup && initialGroup !== 'open' ? initialGroup : null;
  useEffect(() => {
    if (FEATURES.groupBooking && initialGroup) setGroupMode(true);
  }, [initialGroup]);
  const openGroup = () => {
    if (!FEATURES.groupBooking) return;
    if (!signedIn) { onLogin(); return; }
    setGroupMode(true);
    onGroupChange?.(inviteCode ?? 'open');
    window.scrollTo({ top: 0, behavior: 'instant' });
  };
  const closeGroup = useCallback(() => {
    setGroupMode(false);
    setAdmitted(false);
    onGroupChange?.(null);
  }, [onGroupChange]);
  const requestAdmission = useCallback(() => {
    setAdmitted(false);
    setWaitingRoomOpen(true);
  }, []);
  // undefined: 아직 추첨 회차인지 확인 중
  const [lottery, setLottery] = useState<LotteryInfo | null>();
  const [lotteryVersion, setLotteryVersion] = useState(0);
  const handleAdmitted = useCallback(() => {
    setWaitingRoomOpen(false);
    setAdmitted(true);
    window.scrollTo({ top: 0, behavior: 'instant' });
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    let updateTime: (() => void) | undefined;
    setError('');

    fetchTicketingDetail(ticketingId, controller.signal).then(result => {
      if (controller.signal.aborted) return;
      const serverTime = Date.parse(result.serverNow);
      const receivedAt = performance.now();
      const opensAt = Date.parse(result.event.opensAt);
      const closesAt = Date.parse(result.event.closesAt);

      function syncTime() {
        clearTimeout(timer);
        const current = serverTime + performance.now() - receivedAt;
        setNow(current);
        if (result.event.ended || current >= closesAt) return;
        const entryStartsAt = opensAt - WAITING_ROOM_ENTRY_BEFORE_MS;
        const nextBoundary = current < entryStartsAt ? entryStartsAt : current < opensAt ? opensAt : closesAt;
        timer = setTimeout(syncTime, Math.min(30_000, Math.ceil(nextBoundary - current)));
      }
      updateTime = syncTime;
      setDetail(result);
      updateTime();
      document.addEventListener('visibilitychange', updateTime);
    }).catch(cause => {
      if (!controller.signal.aborted) {
        setError(cause instanceof Error ? cause.message : '티켓팅 정보를 불러오지 못했어요.');
      }
    });

    return () => {
      controller.abort();
      clearTimeout(timer);
      if (updateTime) document.removeEventListener('visibilitychange', updateTime);
    };
  }, [ticketingId, retry]);

  // [L-01] 추첨 판매 회차면 대기실·선착순 예매 대신 추첨 응모를 보여 준다 (공통 규칙 6)
  const bookingEnabled = detail?.bookingEnabled ?? false;
  // [T-18][P] 일반예매(useWaitingRoom = false)는 대기실 없이 바로 좌석 선택 화면으로 간다
  const useWaitingRoom = detail?.useWaitingRoom ?? true;
  const openBooking = () => (useWaitingRoom ? setWaitingRoomOpen(true) : handleAdmitted());
  useEffect(() => {
    if (!bookingEnabled) return;
    const controller = new AbortController();
    fetchLotteryInfo(ticketingId, controller.signal)
      .then(info => { if (!controller.signal.aborted) setLottery(info); })
      .catch(() => { if (!controller.signal.aborted) setLottery(null); });
    return () => controller.abort();
  }, [ticketingId, bookingEnabled, signedIn, lotteryVersion]);
  const isLottery = lottery?.lottery === true;
  const lotteryDrawn = isLottery && (lottery?.phase === 'DRAWN' || lottery?.phase === 'COMPLETED');

  const event = detail?.event;
  useEventMascot(event?.category);
  const rounds = detail?.rounds ?? [];
  // [P][T] 판매가 끝난 회차로 들어오면 판매 중·오픈 예정인 첫 회차로 옮긴다 (초대 링크는 그 회차 그대로)
  const current = rounds.find(round => round.ticketingId === event?.id);
  const redirectTo = current && !current.open && !initialGroup && onSelectRound
    ? rounds.find(round => round.open)?.ticketingId ?? null
    : null;
  useEffect(() => {
    if (redirectTo !== null) onSelectRound?.(redirectTo, true);
  }, [redirectTo, onSelectRound]);
  const state = event && now !== undefined
    ? event.ended || now >= Date.parse(event.closesAt) ? 'closed'
      : now < Date.parse(event.opensAt) ? 'upcoming' : 'open'
    : null;

  // [T-18] 바로 예매로 들어온 경우: 판매 중인 선착순 회차면 대기실 입장을 요청한다. 대기실·입장 권한 규칙은 그대로 서버가 판단한다
  const loginAsked = useRef(false);
  const enterReady = enterBooking && event !== undefined && state !== null && redirectTo === null;
  const enterSkipped = state !== 'open' || !bookingEnabled || isLottery;
  useEffect(() => {
    if (!enterReady) return;
    if (enterSkipped) { onEnterHandled?.(); return; }
    if (lottery === undefined) return;
    if (!signedIn) {
      if (!loginAsked.current) { loginAsked.current = true; onLogin(); }
      return;
    }
    onEnterHandled?.();
    if (!admitted) {
      if (useWaitingRoom) setWaitingRoomOpen(true);
      else handleAdmitted();
    }
  }, [enterReady, enterSkipped, lottery, signedIn, admitted, onLogin, onEnterHandled, useWaitingRoom, handleAdmitted]);

  const keepBooking = bookingActive && state === 'closed';
  // [T-18] 오픈 전 10분: 대기실이 있는 선착순 회차만 미리 줄을 설 수 있다 (좌석 화면은 오픈 뒤 입장해야 열린다)
  const earlyEntry = state === 'upcoming' && useWaitingRoom && bookingEnabled && !isLottery && event !== undefined
    && now !== undefined && now >= Date.parse(event.opensAt) - WAITING_ROOM_ENTRY_BEFORE_MS;

  // [T-18] 새로고침 후에도 서버가 보관한 입장 권한으로 좌석 화면을 복구한다.
  useEffect(() => {
    if (keepBooking && signedIn) return;
    if (!signedIn || state !== 'open') {
      setAdmitted(false);
      setCheckingAdmission(false);
      if (!signedIn) setWaitingRoomOpen(false);
      return;
    }
    // 일반예매는 입장 권한이 없다 (예매하기를 누르면 바로 좌석 선택)
    if (!useWaitingRoom) {
      setCheckingAdmission(false);
      return;
    }

    const controller = new AbortController();
    setCheckingAdmission(true);
    fetchTicketingWaitingStatus(ticketingId, controller.signal)
      .then(status => {
        if (!controller.signal.aborted && status.state === 'ADMITTED') handleAdmitted();
      })
      .catch(() => {
        // 자동 확인에 실패하면 예매 버튼으로 대기실에 다시 요청할 수 있다.
      })
      .finally(() => {
        if (!controller.signal.aborted) setCheckingAdmission(false);
      });
    return () => controller.abort();
  }, [ticketingId, signedIn, state, keepBooking, handleAdmitted, useWaitingRoom]);

  if (groupMode && !isLottery && signedIn && event && state === 'open') {
    return (
      <article className="space-y-5 pb-8">
        <button type="button" onClick={closeGroup}
          className="inline-flex cursor-pointer items-center gap-1.5 text-sm font-semibold text-stone-600">
          <ArrowLeft size={16} /> 티켓팅 상세
        </button>
        <div>
          <h1 className="text-2xl font-black">그룹 예매</h1>
          <p className="mt-1 break-words text-sm text-stone-600">{event.title}</p>
        </div>
        {detail?.bookingEnabled
          ? <TicketingGroupBooking ticketingId={ticketingId} layout={detail.layout} inviteCode={inviteCode}
              admitted={admitted} onRequestAdmission={requestAdmission} onExit={closeGroup} />
          : <p className="text-sm text-stone-600">이 환경에서는 그룹 예매를 할 수 없어요.</p>}
        {waitingRoomOpen && <TicketingWaitingRoomDialog ticketingId={ticketingId} title={event.title}
          onClose={() => setWaitingRoomOpen(false)} onAdmitted={handleAdmitted} />}
      </article>
    );
  }

  // [L-01] 추첨 회차는 예전에 받아 둔 입장 권한이 남아 있어도 좌석 화면을 열지 않는다 (서버도 직접 선점을 막는다)
  if (admitted && !isLottery && signedIn && event && (state === 'open' || keepBooking)) {
    return (
      <article className="space-y-5 pb-8">
        <button type="button" onClick={() => { setAdmitted(false); setRetry(v => v + 1); }}
          className="inline-flex cursor-pointer items-center gap-1.5 text-sm font-semibold text-stone-600">
          <ArrowLeft size={16} /> 티켓팅 상세
        </button>
        <div>
          <h1 className="text-2xl font-black">{detail?.bookingEnabled ? '좌석 지정' : '좌석 배치도'}</h1>
          <p className="mt-1 break-words text-sm text-stone-600">{event.title} · 1인 {event.maxPerMember}매</p>
        </div>
        {detail?.bookingEnabled
          ? <TicketingBookingFlow ticketingId={ticketingId} layout={detail.layout} maxPerMember={event.maxPerMember}
              onReenter={() => { setAdmitted(false); if (useWaitingRoom) setWaitingRoomOpen(true); }}
              salesClosed={state !== 'open'} onActiveChange={setBookingActive} />
          : <>
              <p className="text-sm text-stone-600">이 환경에서는 좌석 배치도를 볼 수 있어요.</p>
              <TicketingLayoutInfo layout={detail?.layout ?? null} />
            </>}
      </article>
    );
  }

  return (
    <article className="space-y-5 pb-8">
      <button type="button" onClick={onBack}
        className="inline-flex cursor-pointer items-center gap-1.5 text-sm font-semibold text-stone-600 hover:text-stone-950">
        <ArrowLeft size={16} /> {backLabel}
      </button>
      {error ? <p role="alert" className="rounded-lg border border-stone-200 bg-white p-4 text-sm">
        {error} <button type="button" className="ml-2 cursor-pointer underline" onClick={() => setRetry(value => value + 1)}>다시 시도</button>
      </p> : !event || !state || redirectTo !== null ? <p role="status" className="text-sm text-stone-600">티켓팅 정보를 불러오는 중…</p> : <>
        <div className="grid items-start gap-5 sm:grid-cols-[minmax(10rem,1fr)_minmax(0,2fr)]">
          {event.imageUrl && <img src={event.imageUrl} alt={`${event.title} 포스터`} referrerPolicy="no-referrer"
            className="mx-auto max-h-96 w-full rounded-xl border border-stone-200 bg-white object-contain" />}
          <section className={`space-y-5 rounded-xl border border-stone-200 bg-white p-5 sm:p-6 ${event.imageUrl ? '' : 'sm:col-span-2'}`}>
            <div>
              <p className="mb-1 text-xs font-semibold text-stone-500">{categoryName(event.category)} · 지정석 · {useWaitingRoom ? '티켓팅 (대기실)' : '일반예매 (바로 좌석 선택)'}</p>
              <h1 className="break-words text-2xl font-black tracking-tight">{event.title}</h1>
            </div>
            {rounds.length > 0 && (
              <div role="group" aria-label="회차 선택" className="flex flex-wrap gap-2">
                {rounds.map(round => {
                  const selected = round.ticketingId === event.id;
                  return (
                    <button key={round.ticketingId} type="button" aria-pressed={selected}
                      disabled={!round.open || !onSelectRound}
                      onClick={() => { if (!selected) onSelectRound?.(round.ticketingId, false); }}
                      className={`cursor-pointer rounded-lg border px-3 py-2 text-left text-xs font-bold disabled:cursor-default ${selected
                        ? 'border-stone-900 bg-stone-900 text-white'
                        : 'border-stone-300 bg-white text-stone-800 hover:border-stone-900 disabled:border-stone-200 disabled:text-stone-400 disabled:hover:border-stone-200'}`}>
                      {roundChipLabel(round)}
                    </button>
                  );
                })}
              </div>
            )}
            <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2.5 text-sm">
              <dt className="text-stone-500">행사 날짜</dt>
              <dd>{event.startDate}{event.endDate !== event.startDate && ` ~ ${event.endDate}`}</dd>
              <dt className="text-stone-500">장소</dt>
              <dd>{event.venue ?? '미정'}{event.address && <p className="text-stone-500">{event.address}</p>}</dd>
              <dt className="text-stone-500">가격</dt><dd className="font-semibold">{priceLabel(event)}</dd>
              <dt className="text-stone-500">예매 한도</dt><dd>1인 {event.maxPerMember}매</dd>
              <dt className="text-stone-500">오픈 시각</dt>
              <dd><time dateTime={event.opensAt}>{dateTime.format(new Date(event.opensAt))}</time></dd>
              <dt className="text-stone-500">마감 시각</dt>
              <dd><time dateTime={event.closesAt}>{dateTime.format(new Date(event.closesAt))}</time></dd>
            </dl>
            <div className="space-y-2 border-t border-stone-100 pt-4">
              {isLottery && lottery ? (
                <TicketingLotteryPanel ticketingId={ticketingId} info={lottery} signedIn={signedIn} onLogin={onLogin}
                  onChanged={() => setLotteryVersion(value => value + 1)} />
              ) : <>{/* 기준은 지금 고른 회차(이 티켓팅): 판매 종료면 막고, 로그인하지 않았으면 막는다 */}
              <button type="button" disabled={!signedIn || !(state === 'open' || earlyEntry) || checkingAdmission} onClick={openBooking}
                className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-3 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-100 disabled:text-stone-500">
                <Ticket size={16} />
                {state === 'closed' ? '판매 종료' : state === 'upcoming' && !earlyEntry ? '오픈 예정'
                  : !signedIn ? '로그인 후 예매할 수 있어요' : earlyEntry ? '대기실 입장 (오픈 전 대기)'
                  : checkingAdmission ? '입장 확인 중…' : '예매하기'}
              </button>
              {!signedIn && state !== 'closed' && (
                <button type="button" onClick={onLogin}
                  className="w-full cursor-pointer text-center text-xs font-bold text-stone-500 underline hover:text-stone-900">
                  로그인하기
                </button>
              )}
              {/* [T-20] 그룹 예매: 선착순 지정석 판매 중일 때만 (추첨 회차는 버튼을 숨기고 서버도 막는다) */}
              <button type="button" disabled={!FEATURES.groupBooking || state !== 'open'} onClick={openGroup}
                title={FEATURES.groupBooking ? undefined : `그룹 예매는 ${COMING_SOON}이에요`}
                className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg border border-stone-300 px-4 py-2.5 text-sm font-semibold text-stone-700 hover:bg-stone-50 disabled:cursor-default disabled:text-stone-400">
                <Users size={16} /> 친구와 함께 예매 (그룹 예매){FEATURES.groupBooking ? '' : ` · ${COMING_SOON}`}
              </button>
              {inviteCode && !signedIn && (
                <p role="status" className="text-xs text-stone-600">그룹 예매 초대를 받았어요. 로그인하면 참여할 수 있어요.</p>
              )}
              {inviteCode && signedIn && state !== 'open' && (
                <p role="status" className="text-xs text-stone-600">판매 중일 때만 그룹 예매에 참여할 수 있어요.</p>
              )}
              </>}
              {/* 검표 API는 예매 기능(cluster 프로필)이 켜진 서버에만 있다 */}
              {bookingEnabled && onOpenCheckin && (
                <button type="button" onClick={onOpenCheckin}
                  className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg border border-stone-300 px-4 py-2.5 text-sm font-semibold text-stone-700 hover:bg-stone-50">
                  <ScanLine size={16} /> 검표 화면 (관계자)
                </button>
              )}
            </div>
          </section>
        </div>
        {FEATURES.waitlist && bookingEnabled && state === 'open' && (!isLottery || lotteryDrawn) && (
          <TicketingWaitlistPanel ticketingId={ticketingId} signedIn={signedIn} onLogin={onLogin} />
        )}
        {event.description && <section className="rounded-xl border border-stone-200 bg-white p-5">
          <h2 className="mb-2 text-base font-bold">행사 소개</h2>
          <p className="whitespace-pre-wrap break-words text-sm leading-6 text-stone-700">{event.description}</p>
        </section>}
        <TicketingLayoutInfo layout={detail?.layout ?? null} />
        {waitingRoomOpen && signedIn && <TicketingWaitingRoomDialog ticketingId={ticketingId} title={event.title}
          onClose={() => setWaitingRoomOpen(false)} onAdmitted={handleAdmitted} />}
      </>}
    </article>
  );
}
