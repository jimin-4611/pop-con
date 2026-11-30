import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { CheckCircle2, Clock, Copy, CreditCard, Crown, Loader2, LogOut, Share2, Users, XCircle } from 'lucide-react';
import type { TicketingLayout } from '../api/ticketing';
import { ApiError } from '../api/http';
import {
  createGroupBooking, disbandGroupBooking, fetchGroupBooking, fetchGroupInvite, fetchMyGroupBooking, groupInviteUrl,
  joinGroupBooking, leaveGroupBooking, selectGroupSeats, type GroupInvitePreview, type GroupView,
} from '../api/groupBooking';
import {
  checkoutPayment, fetchSeatStatuses, localDeadline, requestPayment, skipPayment,
} from '../api/ticketingBooking';
import { isPaymentWindowClosed, openTossPayment } from '../api/payment';
import { formatSeatPrice } from './ticketingSeat';
import { TicketingLayoutInfo } from './TicketingLayoutInfo';
import { POLL_REQUEST_TIMEOUT_MS, startPolling } from '../utils/poll';
import { nextUnavailable } from '../utils/seatStatus';

/**
 * [T-20] 그룹 예매 방. 방장이 만들고 초대 링크로 모인 뒤(최대 4명), 방장이 대기실(T-18)을 거쳐 인원수만큼 붙은 좌석을 고르면
 * 각자 자기 좌석을 결제한다(T-07). 제한 시간(8분) 안에 모두 결제하지 못하면 그룹 전체가 취소되고 결제한 금액은 환불된다.
 * 남은 시간은 서버가 준 만료 시각 기준 (공통 규칙 1).
 */

const ROOM_POLL_MS = 2000;
const SEAT_REFRESH_MS = 3000;
const activeStatuses = ['OPEN', 'PAYING'];

const errorMessage = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했어요.';
const requiresReentry = (error: unknown) => error instanceof ApiError && error.status === 403 && error.message.includes('대기실');

function formatRemaining(ms: number) {
  const seconds = Math.max(0, Math.ceil(ms / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}

const primaryButton = 'flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-3 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:bg-stone-200 disabled:text-stone-500';
const secondaryButton = 'flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg border border-stone-300 px-4 py-2.5 text-sm font-semibold text-stone-700 hover:bg-stone-50 disabled:cursor-default disabled:opacity-50';

interface Props {
  ticketingId: string;
  layout: TicketingLayout | null;
  /** 초대 링크(?group=코드)로 들어왔으면 그 코드 */
  inviteCode: string | null;
  /** [T-18] 방장이 좌석을 고르려면 대기실 입장이 필요하다 */
  admitted: boolean;
  onRequestAdmission: () => void;
  onExit: () => void;
}

export function TicketingGroupBooking({ ticketingId, layout, inviteCode, admitted, onRequestAdmission, onExit }: Props) {
  const [group, setGroup] = useState<GroupView | null>();
  const [invite, setInvite] = useState<GroupInvitePreview | null>(null);
  const [codeInput, setCodeInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [loadError, setLoadError] = useState('');
  const [deadline, setDeadline] = useState<number | null>(null);

  const applyGroup = useCallback((next: GroupView | null | undefined) => {
    setGroup(next ?? null);
    setDeadline(next ? localDeadline(next.expiresAt, next.serverNow) : null);
  }, []);

  // 처음: 초대 링크면 초대 요약, 아니면 이 회차의 내 그룹
  useEffect(() => {
    const controller = new AbortController();
    setLoadError('');
    const load = async () => {
      if (inviteCode) {
        const preview = await fetchGroupInvite(inviteCode, controller.signal);
        if (controller.signal.aborted) return;
        if (!preview.joined) {
          setInvite(preview);
          setGroup(null);
          return;
        }
      }
      const mine = await fetchMyGroupBooking(ticketingId, controller.signal);
      if (!controller.signal.aborted) applyGroup(mine);
    };
    load().catch(error => {
      if (controller.signal.aborted) return;
      setLoadError(errorMessage(error));
      setGroup(null);
    });
    return () => controller.abort();
  }, [ticketingId, inviteCode, applyGroup]);

  // 진행 중인 방은 주기적으로 다시 읽는다 (다른 멤버의 참여·결제 반영)
  const groupId = group?.groupBookingId;
  const live = group ? activeStatuses.includes(group.status) && group.myStatus !== 'LEFT' : false;
  useEffect(() => {
    if (!groupId || !live) return;
    return startPolling({
      immediate: false,
      delayMs: ROOM_POLL_MS,
      timeoutMs: POLL_REQUEST_TIMEOUT_MS,
      run: signal => fetchGroupBooking(groupId, signal).then(applyGroup),
    });
  }, [groupId, live, applyGroup]);

  const run = useCallback(async (action: () => Promise<GroupView | null>) => {
    setBusy(true);
    setMessage('');
    try {
      applyGroup(await action());
    } catch (error) {
      setMessage(errorMessage(error));
      if (requiresReentry(error)) onRequestAdmission();
    } finally {
      setBusy(false);
    }
  }, [applyGroup, onRequestAdmission]);

  // 좌석 배치도(memo)에 넘기는 함수는 방 정보를 다시 받아도 그대로 둔다
  const selectSeats = useCallback((seatIds: number[]) => {
    if (groupId) void run(() => selectGroupSeats(groupId, seatIds));
  }, [groupId, run]);

  if (group === undefined) {
    return <p role="status" className="text-sm text-stone-600">그룹 예매 정보를 불러오는 중…</p>;
  }

  // ---------- 아직 그룹이 없음(또는 나감): 초대 받은 그룹 참여 / 새로 만들기 ----------
  if (!group || group.myStatus === 'LEFT') {
    return (
      <section className="space-y-4">
        {loadError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{loadError}</p>}
        {invite && (
          <div className="space-y-3 rounded-xl border border-stone-200 bg-white p-5">
            <p className="text-xs font-semibold text-stone-500">그룹 예매 초대</p>
            <h2 className="break-words text-base font-bold">{invite.leaderNickname}님이 함께 예매하자고 초대했어요</h2>
            <p className="break-words text-sm text-stone-600">{invite.eventTitle} · {invite.memberCount}/{invite.maxMembers}명</p>
            {invite.status === 'OPEN' && Date.parse(invite.expiresAt) > Date.parse(invite.serverNow) ? (
              <button type="button" disabled={busy} className={primaryButton}
                onClick={() => run(async () => { const joined = await joinGroupBooking(inviteCode!); setInvite(null); return joined; })}>
                {busy ? <Loader2 size={16} className="animate-spin" /> : <Users size={16} />} 참여하기
              </button>
            ) : <p className="text-sm font-semibold text-rose-700">모집이 끝난 그룹이에요.</p>}
          </div>
        )}
        <StartCard busy={busy} codeInput={codeInput} setCodeInput={setCodeInput}
          onCreate={() => run(() => createGroupBooking(ticketingId))}
          onJoin={() => run(() => joinGroupBooking(codeInput.trim().toUpperCase()))} />
        {message && <p role="alert" className="text-sm text-rose-800">{message}</p>}
        <button type="button" onClick={onExit} className={secondaryButton}>혼자 예매하기</button>
      </section>
    );
  }

  const finished = !activeStatuses.includes(group.status);
  const joinedCount = group.members.filter(member => member.status === 'JOINED' || member.status === 'PAID').length;

  return (
    <section className="space-y-4">
      <div className="space-y-4 rounded-xl border border-stone-200 bg-white p-5">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h2 className="flex items-center gap-2 text-base font-bold"><Users size={18} /> 그룹 예매 {joinedCount}/{group.maxMembers}명</h2>
          {live && deadline !== null && <Countdown deadline={deadline} />}
        </div>
        <StatusLine group={group} />
        <MemberList group={group} />
        {group.status === 'OPEN' && <InviteBox group={group} />}
      </div>

      {group.status === 'OPEN' && group.leader && (
        <LeaderSeatPicker group={group} ticketingId={ticketingId} layout={layout} admitted={admitted} busy={busy}
          joinedCount={joinedCount} onRequestAdmission={onRequestAdmission} onSelect={selectSeats} />
      )}
      {group.status === 'OPEN' && !group.leader && (
        <p className="rounded-xl border border-stone-200 bg-white p-4 text-sm text-stone-600">
          방장이 좌석을 고르면 내 좌석이 정해져요. 이 화면을 열어 두세요.
        </p>
      )}

      {group.status === 'PAYING' && group.mySeat && (
        <MyPayment group={group} busy={busy} setBusy={setBusy} setMessage={setMessage}
          refresh={() => fetchGroupBooking(group.groupBookingId).then(applyGroup).catch(() => undefined)} />
      )}

      {group.status === 'COMPLETED' && (
        <a href="?tab=my-tickets" className={`${primaryButton} text-center`}>내 티켓에서 QR 보기</a>
      )}

      {message && <p role="alert" className="text-sm text-rose-800">{message}</p>}

      {group.status === 'OPEN' && !group.leader && (
        <button type="button" disabled={busy} className={secondaryButton}
          onClick={() => run(async () => { await leaveGroupBooking(group.groupBookingId); return null; })}>
          <LogOut size={16} /> 그룹 나가기
        </button>
      )}
      {/* 결제한 멤버가 있으면 서버가 해산을 막는다 (제한 시간 만료로 정리·환불) */}
      {live && group.leader && !group.members.some(member => member.paid) && (
        <button type="button" disabled={busy} className={secondaryButton}
          onClick={() => {
            if (window.confirm('그룹을 해산할까요? 잡아 둔 좌석은 반환돼요.')) void run(() => disbandGroupBooking(group.groupBookingId));
          }}>
          그룹 해산하기
        </button>
      )}
      {/* 완료된 그룹은 회차당 그룹 1개 규칙(공통 규칙 5)으로 새로 만들 수 없다 */}
      {finished && group.status !== 'COMPLETED' && (
        <button type="button" disabled={busy} className={secondaryButton} onClick={() => { setMessage(''); applyGroup(null); }}>
          새 그룹 만들기
        </button>
      )}
      <button type="button" onClick={onExit} className="w-full cursor-pointer text-center text-sm font-semibold text-stone-500 underline">
        티켓팅 상세로
      </button>
    </section>
  );
}

/** 남은 시간. 이 작은 부분만 자주 다시 그린다 (그룹 화면 전체·좌석 배치도는 다시 그리지 않게) */
function Countdown({ deadline }: { deadline: number }) {
  const [now, setNow] = useState(Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 250);
    return () => clearInterval(timer);
  }, []);
  const remaining = deadline - now;
  return (
    <p className={`flex items-center gap-1 text-sm font-semibold tabular-nums ${remaining < 60_000 ? 'text-rose-700' : 'text-stone-700'}`}>
      <Clock size={14} /> 남은 시간 {formatRemaining(remaining)}
    </p>
  );
}

function StartCard({ busy, codeInput, setCodeInput, onCreate, onJoin }: {
  busy: boolean; codeInput: string; setCodeInput: (value: string) => void; onCreate: () => void; onJoin: () => void;
}) {
  return (
    <div className="space-y-4 rounded-xl border border-stone-200 bg-white p-5">
      <div>
        <h2 className="flex items-center gap-2 text-base font-bold"><Users size={18} /> 친구와 함께 예매</h2>
        <ul className="mt-2 list-disc space-y-1 pl-5 text-sm text-stone-600">
          <li>방장 포함 최대 4명, 1인 1석이에요.</li>
          <li>방장이 같은 줄에 붙은 좌석을 한 번에 골라요.</li>
          <li>각자 자기 좌석을 결제하고, 8분 안에 모두 결제해야 예매돼요.</li>
          <li>한 명이라도 결제하지 못하면 그룹 전체가 취소되고 결제한 금액은 환불돼요.</li>
        </ul>
      </div>
      <button type="button" disabled={busy} onClick={onCreate} className={primaryButton}>
        {busy ? <Loader2 size={16} className="animate-spin" /> : <Crown size={16} />} 그룹 만들기 (방장)
      </button>
      <form className="flex gap-2" onSubmit={event => { event.preventDefault(); if (codeInput.trim()) onJoin(); }}>
        <label htmlFor="group-invite-code" className="sr-only">초대 코드</label>
        <input id="group-invite-code" value={codeInput} onChange={event => setCodeInput(event.target.value)}
          placeholder="초대 코드 12자리" maxLength={12} autoComplete="off"
          className="min-w-0 flex-1 rounded-lg border border-stone-300 px-3 py-2 font-mono text-sm uppercase" />
        <button type="submit" disabled={busy || codeInput.trim().length !== 12}
          className="shrink-0 cursor-pointer rounded-lg border border-stone-300 px-3 py-2 text-sm font-semibold disabled:cursor-default disabled:opacity-50">
          참여
        </button>
      </form>
    </div>
  );
}

function StatusLine({ group }: { group: GroupView }) {
  if (group.myStatus === 'LEFT') return <p className="text-sm text-stone-600">이 그룹에서 나갔어요.</p>;
  const text: Record<GroupView['status'], string> = {
    OPEN: group.leader ? '친구를 초대하고, 모두 모이면 좌석을 골라 주세요.' : '방장이 좌석을 고르는 중이에요.',
    PAYING: '좌석이 정해졌어요. 모두 제한 시간 안에 각자 결제해 주세요.',
    COMPLETED: '모두 결제를 마쳐 예매가 확정됐어요.',
    FAILED: '제한 시간 안에 모두 결제하지 못해 그룹 예매가 취소됐어요. 결제한 금액은 전액 환불돼요.',
    CANCELLED: '방장이 그룹을 해산했어요.',
  };
  const done = group.status === 'COMPLETED';
  const failed = group.status === 'FAILED' || group.status === 'CANCELLED';
  return (
    <p className={`flex items-start gap-2 text-sm ${failed ? 'text-rose-800' : done ? 'text-emerald-800' : 'text-stone-700'}`}>
      {done && <CheckCircle2 size={18} className="shrink-0 text-emerald-600" />}
      {failed && <XCircle size={18} className="shrink-0 text-rose-600" />}
      <span>{text[group.status]}</span>
    </p>
  );
}

function MemberList({ group }: { group: GroupView }) {
  const members = group.members.filter(member => member.status !== 'LEFT');
  const empty = group.status === 'OPEN' ? Math.max(0, group.maxMembers - members.length) : 0;
  return (
    <ul aria-label="참여자" className="grid gap-2 sm:grid-cols-2">
      {members.map((member, index) => (
        <li key={`${member.nickname}-${index}`}
          className={`flex min-w-0 items-center justify-between gap-2 rounded-lg border px-3 py-2 text-sm ${member.me ? 'border-stone-900' : 'border-stone-200'}`}>
          <span className="flex min-w-0 items-center gap-1.5">
            {member.role === 'LEADER' && <Crown size={14} className="shrink-0 text-amber-600" aria-label="방장" />}
            <span className="truncate font-semibold">{member.nickname}</span>
            {member.me && <span className="shrink-0 text-xs text-stone-500">(나)</span>}
          </span>
          <span className="shrink-0 text-xs">
            {member.seatName && <span className="mr-1.5 font-semibold">{member.seatName}</span>}
            {member.paid ? <span className="font-bold text-emerald-700">결제 완료</span>
              : group.status === 'PAYING' ? <span className="text-amber-700">결제 전</span> : null}
          </span>
        </li>
      ))}
      {Array.from({ length: empty }, (_, index) => (
        <li key={`empty-${index}`} className="rounded-lg border border-dashed border-stone-300 px-3 py-2 text-sm text-stone-400">빈 자리</li>
      ))}
    </ul>
  );
}

function InviteBox({ group }: { group: GroupView }) {
  const [copied, setCopied] = useState(false);
  const link = groupInviteUrl(group.ticketingId, group.inviteCode);
  const canShare = typeof navigator !== 'undefined' && typeof navigator.share === 'function';
  async function copy() {
    try {
      await navigator.clipboard.writeText(link);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      window.prompt('초대 링크를 복사해 친구에게 보내 주세요.', link);
    }
  }
  return (
    <div className="space-y-2 rounded-lg bg-stone-50 p-3">
      <p className="text-xs text-stone-500">초대 코드</p>
      <p className="break-all font-mono text-lg font-black tracking-widest">{group.inviteCode}</p>
      <div className="grid grid-cols-2 gap-2">
        <button type="button" onClick={copy}
          className="flex cursor-pointer items-center justify-center gap-1.5 rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm font-semibold hover:bg-stone-100">
          <Copy size={14} /> {copied ? '복사했어요' : '링크 복사'}
        </button>
        <button type="button" disabled={!canShare}
          onClick={() => navigator.share({ title: '그룹 예매 초대', text: `${group.eventTitle} 같이 예매해요`, url: link }).catch(() => undefined)}
          className="flex cursor-pointer items-center justify-center gap-1.5 rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm font-semibold hover:bg-stone-100 disabled:cursor-default disabled:opacity-50">
          <Share2 size={14} /> 공유하기
        </button>
      </div>
    </div>
  );
}

function LeaderSeatPicker({ group, ticketingId, layout, admitted, busy, joinedCount, onRequestAdmission, onSelect }: {
  group: GroupView; ticketingId: string; layout: TicketingLayout | null; admitted: boolean; busy: boolean;
  joinedCount: number; onRequestAdmission: () => void; onSelect: (seatIds: number[]) => void;
}) {
  const [unavailable, setUnavailable] = useState<ReadonlySet<number>>(new Set());
  const [seatError, setSeatError] = useState('');
  const enough = joinedCount >= group.minMembers;

  useEffect(() => {
    if (!admitted || !enough) return;
    return startPolling({
      delayMs: SEAT_REFRESH_MS,
      timeoutMs: POLL_REQUEST_TIMEOUT_MS,
      run: signal => fetchSeatStatuses(ticketingId, signal).then(result => {
        setSeatError('');
        setUnavailable(previous => nextUnavailable(previous, result));
      }).catch(error => {
        if (signal.aborted) return;
        setSeatError(errorMessage(error));
        if (requiresReentry(error)) onRequestAdmission();
      }),
    });
  }, [admitted, enough, ticketingId, onRequestAdmission]);

  const selectionAction = useCallback((seats: { id: number }[]): ReactNode => (
    <button type="button" disabled={busy || seats.length !== joinedCount} onClick={() => onSelect(seats.map(seat => seat.id))}
      className={primaryButton}>
      {busy && <Loader2 size={16} className="animate-spin" />}
      {seats.length === joinedCount ? `${joinedCount}석 함께 선점하기` : `${joinedCount}석을 골라 주세요 (${seats.length}/${joinedCount})`}
    </button>
  ), [busy, joinedCount, onSelect]);

  if (!enough) {
    return <p className="rounded-xl border border-stone-200 bg-white p-4 text-sm text-stone-600">
      {group.minMembers}명 이상 모이면 좌석을 고를 수 있어요.
    </p>;
  }
  if (!admitted) {
    return (
      <div className="space-y-2 rounded-xl border border-stone-200 bg-white p-4">
        <p className="text-sm text-stone-600">좌석은 대기실을 거쳐 입장한 뒤에 고를 수 있어요.</p>
        <button type="button" onClick={onRequestAdmission} className={primaryButton}>대기실 들어가서 좌석 고르기</button>
      </div>
    );
  }
  if (!layout || layout.seats.length === 0) return <p className="text-sm text-stone-600">좌석 배치도를 불러오지 못했어요.</p>;
  return (
    <div className="space-y-2">
      <p className="text-sm text-stone-700">
        같은 줄에 붙어 있는 좌석 <strong>{joinedCount}석</strong>을 골라 주세요. 왼쪽 좌석부터 방장 → 참여 순서대로 배정돼요.
      </p>
      {seatError && <p role="alert" className="text-sm text-rose-800">{seatError}</p>}
      <TicketingLayoutInfo layout={layout} selectionLimit={joinedCount} unavailableSeatIds={unavailable}
        selectionAction={selectionAction} />
    </div>
  );
}

function MyPayment({ group, busy, setBusy, setMessage, refresh }: {
  group: GroupView; busy: boolean; setBusy: (value: boolean) => void; setMessage: (value: string) => void;
  refresh: () => void;
}) {
  const seat = group.mySeat!;
  const [agreeNoCancel, setAgreeNoCancel] = useState(false);
  const noCancel = group.cancelDeadline !== null && Date.parse(group.cancelDeadline) <= Date.parse(group.serverNow);
  const confirmed = seat.reservationStatus === 'CONFIRMED';
  const paying = seat.reservationStatus === 'PENDING' && seat.paymentStatus !== null && seat.paymentStatus !== 'FAILED';
  const released = seat.reservationStatus === 'CANCELLED' || seat.reservationStatus === 'EXPIRED';

  async function pay(skip = false) {
    setBusy(true);
    setMessage('');
    try {
      if (skip) {
        await skipPayment(seat.reservationId, agreeNoCancel);
      } else {
        // [T-07] 결제 준비 → 토스면 결제창으로 이동(돌아오면 PaymentReturnDialog가 승인), 모의 PG면 바로 승인
        const checkout = await checkoutPayment(seat.reservationId, agreeNoCancel);
        if (!checkout.paymentStatus && checkout.provider === 'TOSS') {
          await openTossPayment(checkout, 'reservation', seat.reservationId, agreeNoCancel);
          return;
        }
        if (!checkout.paymentStatus) await requestPayment(seat.reservationId, agreeNoCancel);
      }
    } catch (error) {
      setMessage(isPaymentWindowClosed(error) ? '결제를 취소했어요. 남은 시간 안에 다시 결제할 수 있어요.' : errorMessage(error));
    } finally {
      setBusy(false);
      refresh();
    }
  }

  return (
    <div className="space-y-3 rounded-xl border border-stone-200 bg-white p-5">
      <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2 text-sm">
        <dt className="text-stone-500">내 좌석</dt><dd className="break-words font-semibold">{seat.seatName}</dd>
        <dt className="text-stone-500">결제 금액</dt><dd className="font-semibold">{formatSeatPrice(seat.price)}</dd>
        <dt className="text-stone-500">예매 번호</dt><dd className="tabular-nums">{seat.reservationId}</dd>
      </dl>
      {confirmed ? (
        <p className="flex items-center gap-2 text-sm font-bold text-emerald-700"><CheckCircle2 size={18} /> 결제 완료. 다른 멤버를 기다리고 있어요.</p>
      ) : paying ? (
        <p role="status" className="flex items-center gap-2 text-sm font-semibold"><Loader2 size={16} className="animate-spin" /> 결제 승인을 확인하고 있어요.</p>
      ) : released ? (
        <p className="text-sm text-rose-800">결제가 승인되지 않아 좌석이 반환됐어요. 그룹 예매가 곧 취소돼요.</p>
      ) : (
        <>
          {noCancel && (
            <label className="flex cursor-pointer items-start gap-2 rounded-lg border border-amber-300 bg-amber-50 p-3 text-sm">
              <input type="checkbox" checked={agreeNoCancel} onChange={event => setAgreeNoCancel(event.target.checked)}
                className="mt-0.5 size-4 cursor-pointer accent-stone-900" />
              <span>공연 시작 24시간 전이 지나 <strong>예매 후 취소할 수 없어요.</strong> 양도만 가능하다는 데 동의해요.</span>
            </label>
          )}
          <button type="button" disabled={busy || (noCancel && !agreeNoCancel)} onClick={() => pay()} className={primaryButton}>
            {busy ? <Loader2 size={16} className="animate-spin" /> : <CreditCard size={16} />}
            내 좌석 {formatSeatPrice(seat.price)} 결제하기
          </button>
          <p className="text-center text-xs text-stone-500">테스트 결제예요. 실제로 돈이 나가지 않아요.</p>
          {group.paymentSkipAllowed && (
            <div className="text-center">
              <button type="button" disabled={busy || (noCancel && !agreeNoCancel)} onClick={() => pay(true)}
                className="cursor-pointer rounded-md border border-dashed border-stone-300 px-2.5 py-1 text-[11px] font-semibold text-stone-500 hover:border-stone-500 hover:text-stone-800 disabled:cursor-default disabled:opacity-50">
                결제 건너뛰기 (테스트)
              </button>
            </div>
          )}
        </>
      )}
    </div>
  );
}
