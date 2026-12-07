import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Check, ChevronLeft, ChevronRight, History, RefreshCw, Search, X } from 'lucide-react';
import { ApiError } from '../api/http';
import { formatPhone } from '../utils/phone';
import {
  AdminMemberRow,
  MemberRole,
  MemberStatus,
  Page,
  PartnerRequestRow,
  PartnerRequestStatus,
  SuspensionHistoryRow,
  approvePartnerRequest,
  fetchAdminMembers,
  fetchPartnerRequests,
  fetchSuspensionHistory,
  rejectPartnerRequest,
  releaseMember,
  suspendMember,
} from '../api/admin';

/** [A-02] 회원 정지·해제, [A-03] 관계자 신청 승인·반려. 모든 데이터는 /api/admin/** 에서 온다 */

const PAGE_SIZE = 20;
const REASON_MAX_LENGTH = 500;

const ROLE_LABEL: Record<MemberRole, string> = {
  ROLE_USER: '일반회원',
  ROLE_PARTNER: '관계자',
  ROLE_ADMIN: '관리자',
};

const PARTNER_TYPE_LABEL: Record<string, string> = {
  ORGANIZER: '행사 주최',
  STAY: '숙소',
  SELLER: '판매처',
};

type MemberFilter = 'ALL' | MemberStatus | 'ROLE_PARTNER';

const MEMBER_FILTERS: { key: MemberFilter; label: string }[] = [
  { key: 'ALL', label: '전체' },
  { key: 'ACTIVE', label: '정상' },
  { key: 'SUSPENDED', label: '정지' },
  { key: 'WITHDRAWN', label: '탈퇴' },
  { key: 'ROLE_PARTNER', label: '관계자' },
];

const REQUEST_FILTERS: { key: PartnerRequestStatus | 'ALL'; label: string }[] = [
  { key: 'PENDING', label: '대기 중' },
  { key: 'APPROVED', label: '승인' },
  { key: 'REJECTED', label: '반려' },
  { key: 'ALL', label: '전체' },
];

type ReasonAction =
  | { kind: 'suspend'; member: AdminMemberRow }
  | { kind: 'release'; member: AdminMemberRow }
  | { kind: 'reject'; request: PartnerRequestRow };

const REASON_COPY: Record<ReasonAction['kind'], { title: string; label: string; confirm: string }> = {
  suspend: { title: '계정 정지', label: '정지 사유', confirm: '정지하기' },
  release: { title: '정지 해제', label: '해제 사유', confirm: '해제하기' },
  reject: { title: '관계자 신청 반려', label: '반려 사유', confirm: '반려하기' },
};

function formatDateTime(value: string | null): string {
  return value ? value.replace('T', ' ').slice(0, 16) : '-';
}

function partnerTypeLabels(types: string | null): string[] {
  return types ? types.split(',').map((t) => PARTNER_TYPE_LABEL[t] ?? t) : [];
}

function errorMessage(error: unknown): string {
  return error instanceof ApiError ? error.message : '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.';
}

function filterButtonClass(active: boolean): string {
  return `px-3 py-1.5 rounded-xl text-xs font-bold transition-all cursor-pointer ${
    active ? 'bg-stone-900 text-white' : 'bg-white border border-stone-300 text-stone-700 hover:bg-stone-100'
  }`;
}

function StatusBadge({ status }: { status: MemberStatus }) {
  const style =
    status === 'ACTIVE'
      ? 'bg-emerald-100 text-emerald-800 border-emerald-300'
      : status === 'SUSPENDED'
        ? 'bg-amber-100 text-amber-900 border-amber-400'
        : 'bg-stone-100 text-stone-500 border-stone-300';
  const label = status === 'ACTIVE' ? '정상' : status === 'SUSPENDED' ? '정지' : '탈퇴';
  return <span className={`inline-flex px-2.5 py-1 rounded-full text-[11px] font-bold border whitespace-nowrap ${style}`}>{label}</span>;
}

function Pager<T>({ page, onMove }: { page: Page<T>; onMove: (next: number) => void }) {
  return (
    <div className="flex items-center justify-between px-4 py-3 border-t-2 border-stone-200 text-xs font-bold text-stone-600">
      <span>총 {page.totalCount.toLocaleString()}건</span>
      <div className="flex items-center gap-2">
        <button
          type="button"
          disabled={!page.hasPrev}
          onClick={() => onMove(page.page - 1)}
          className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 hover:bg-stone-100 cursor-pointer disabled:cursor-default"
          aria-label="이전 페이지"
        >
          <ChevronLeft className="w-3.5 h-3.5" />
        </button>
        <span className="font-mono">
          {page.page} / {page.totalPages}
        </span>
        <button
          type="button"
          disabled={!page.hasNext}
          onClick={() => onMove(page.page + 1)}
          className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 hover:bg-stone-100 cursor-pointer disabled:cursor-default"
          aria-label="다음 페이지"
        >
          <ChevronRight className="w-3.5 h-3.5" />
        </button>
      </div>
    </div>
  );
}

interface AdminMemberPanelProps {
  view: 'members' | 'requests';
  onToast: (message: string) => void;
}

export const AdminMemberPanel: React.FC<AdminMemberPanelProps> = ({ view, onToast }) => {
  const [memberFilter, setMemberFilter] = useState<MemberFilter>('ALL');
  const [keywordDraft, setKeywordDraft] = useState('');
  const [keyword, setKeyword] = useState('');
  const [memberPageNo, setMemberPageNo] = useState(1);
  const [members, setMembers] = useState<Page<AdminMemberRow> | null>(null);

  const [requestFilter, setRequestFilter] = useState<PartnerRequestStatus | 'ALL'>('PENDING');
  const [requestPageNo, setRequestPageNo] = useState(1);
  const [requests, setRequests] = useState<Page<PartnerRequestRow> | null>(null);

  const [loadError, setLoadError] = useState<string | null>(null);
  const [reasonAction, setReasonAction] = useState<ReasonAction | null>(null);
  const [reason, setReason] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  const [historyMember, setHistoryMember] = useState<AdminMemberRow | null>(null);
  const [history, setHistory] = useState<SuspensionHistoryRow[] | null>(null);

  // 필터를 빨리 바꾸면 늦게 온 이전 응답이 지금 목록을 덮지 않게 마지막 요청의 응답만 반영한다
  const memberRequestNo = useRef(0);
  const partnerRequestNo = useRef(0);

  const loadMembers = useCallback(async (signal?: AbortSignal) => {
    const requestNo = ++memberRequestNo.current;
    try {
      const page = await fetchAdminMembers({
        status: memberFilter === 'ALL' || memberFilter === 'ROLE_PARTNER' ? undefined : memberFilter,
        role: memberFilter === 'ROLE_PARTNER' ? 'ROLE_PARTNER' : undefined,
        keyword,
        page: memberPageNo,
        size: PAGE_SIZE,
      }, signal);
      if (requestNo !== memberRequestNo.current) return;
      setMembers(page);
      setLoadError(null);
    } catch (error) {
      if (signal?.aborted || requestNo !== memberRequestNo.current) return;
      setLoadError(errorMessage(error));
    }
  }, [memberFilter, keyword, memberPageNo]);

  const loadRequests = useCallback(async (signal?: AbortSignal) => {
    const requestNo = ++partnerRequestNo.current;
    try {
      const page = await fetchPartnerRequests({
        status: requestFilter === 'ALL' ? undefined : requestFilter,
        page: requestPageNo,
        size: PAGE_SIZE,
      }, signal);
      if (requestNo !== partnerRequestNo.current) return;
      setRequests(page);
      setLoadError(null);
    } catch (error) {
      if (signal?.aborted || requestNo !== partnerRequestNo.current) return;
      setLoadError(errorMessage(error));
    }
  }, [requestFilter, requestPageNo]);

  useEffect(() => {
    const controller = new AbortController();
    void loadMembers(controller.signal);
    return () => controller.abort();
  }, [loadMembers]);

  useEffect(() => {
    const controller = new AbortController();
    void loadRequests(controller.signal);
    return () => controller.abort();
  }, [loadRequests]);

  const openReason = (action: ReasonAction) => {
    setReasonAction(action);
    setReason('');
    setActionError(null);
  };

  const submitReason = async () => {
    if (!reasonAction || !reason.trim()) return;
    setSubmitting(true);
    setActionError(null);
    try {
      if (reasonAction.kind === 'suspend') {
        await suspendMember(reasonAction.member.memberId, reason);
        onToast(`${reasonAction.member.nickname} 회원을 정지했습니다.`);
        await loadMembers();
      } else if (reasonAction.kind === 'release') {
        await releaseMember(reasonAction.member.memberId, reason);
        onToast(`${reasonAction.member.nickname} 회원의 정지를 해제했습니다.`);
        await loadMembers();
      } else {
        await rejectPartnerRequest(reasonAction.request.requestId, reason);
        onToast(`${reasonAction.request.organization} 신청을 반려했습니다.`);
        await loadRequests();
      }
      setReasonAction(null);
    } catch (error) {
      setActionError(errorMessage(error));
    } finally {
      setSubmitting(false);
    }
  };

  const approve = async (request: PartnerRequestRow) => {
    const types = partnerTypeLabels(request.partnerTypes).join(', ');
    if (!confirm(`${request.organization} (${request.nickname}) 신청을 승인할까요?\n승인 유형: ${types}`)) return;
    try {
      await approvePartnerRequest(request.requestId);
      onToast(`${request.organization} 신청을 승인했습니다.`);
    } catch (error) {
      onToast(errorMessage(error));
    }
    await Promise.all([loadRequests(), loadMembers()]);
  };

  const openHistory = async (member: AdminMemberRow) => {
    setHistoryMember(member);
    setHistory(null);
    try {
      setHistory(await fetchSuspensionHistory(member.memberId));
    } catch (error) {
      onToast(errorMessage(error));
      setHistoryMember(null);
    }
  };

  const searchMembers = (event: React.FormEvent) => {
    event.preventDefault();
    setMemberPageNo(1);
    setKeyword(keywordDraft.trim());
  };

  return (
    <div className="space-y-3">
      <div className="flex justify-end">
        <button
          type="button"
          onClick={() => void (view === 'members' ? loadMembers() : loadRequests())}
          className="flex items-center gap-1.5 px-3 py-1.5 rounded-xl border border-stone-300 text-xs font-bold text-stone-700 hover:bg-stone-100 cursor-pointer"
        >
          <RefreshCw className="w-3.5 h-3.5" />
          새로고침
        </button>
      </div>

      {loadError && (
        <div role="alert" className="p-4 bg-rose-50 border-2 border-rose-300 rounded-2xl text-sm font-bold text-rose-800">
          {loadError}
        </div>
      )}

      {view === 'members' && (
        <>
          <div className="flex flex-col md:flex-row md:items-center justify-between gap-2 bg-stone-50 p-2 rounded-lg border border-stone-200">
            <div className="flex flex-wrap items-center gap-1.5">
              {MEMBER_FILTERS.map((f) => (
                <button
                  key={f.key}
                  type="button"
                  onClick={() => {
                    setMemberFilter(f.key);
                    setMemberPageNo(1);
                  }}
                  className={filterButtonClass(memberFilter === f.key)}
                >
                  {f.label}
                </button>
              ))}
            </div>
            <form onSubmit={searchMembers} className="relative min-w-[260px]">
              <Search className="w-4 h-4 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
              <input
                type="search"
                value={keywordDraft}
                onChange={(e) => setKeywordDraft(e.target.value)}
                placeholder="아이디, 이름, 닉네임, 이메일 (Enter)"
                aria-label="회원 검색"
                className="w-full pl-9 pr-4 py-2 bg-white border-2 border-stone-900 rounded-xl text-xs font-bold placeholder:text-stone-400 focus:outline-hidden focus:ring-2 focus:ring-amber-400"
              />
            </form>
          </div>

          <div className="border-2 border-stone-900 rounded-2xl overflow-hidden bg-white">
            <div className="overflow-x-auto">
              {/* 좁은 화면에서는 칸을 줄여 글자가 끊기지 않게, 표 전체를 옆으로 넘긴다 */}
              <table className="w-full min-w-[760px] text-left text-xs">
                <thead className="bg-stone-900 text-white font-bold text-[11px]">
                  <tr>
                    <th className="px-3 py-2">회원</th>
                    <th className="px-3 py-2">이메일</th>
                    <th className="px-3 py-2 whitespace-nowrap">상태</th>
                    <th className="px-3 py-2">권한</th>
                    <th className="px-3 py-2">가입 / 최근 로그인</th>
                    <th className="px-3 py-2 text-center">조치</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-stone-200">
                  {members && members.content.length === 0 && (
                    <tr>
                      <td colSpan={6} className="text-center py-6 text-stone-500 font-bold">
                        조건에 맞는 회원이 없습니다.
                      </td>
                    </tr>
                  )}
                  {members?.content.map((m) => (
                    <tr
                      key={m.memberId}
                      className={m.status === 'SUSPENDED' ? 'bg-amber-50/40' : m.status === 'WITHDRAWN' ? 'bg-stone-50' : ''}
                    >
                      <td className="px-3 py-2">
                        <div className="font-bold text-stone-900">
                          {m.name ?? '-'} <span className="font-normal text-stone-500">({m.nickname})</span>
                        </div>
                        {/* 탈퇴하면 아이디·이메일을 지운다(NULL). 아이디가 없다고 소셜 계정으로 보이지 않게 탈퇴를 먼저 본다 */}
                        <div className="text-[10px] text-stone-400 font-mono mt-0.5">
                          #{m.memberId} · {m.status === 'WITHDRAWN' ? '탈퇴 회원' : (m.loginId ?? '소셜 계정')}
                        </div>
                      </td>
                      <td className="px-3 py-2">
                        <div className="font-mono text-[11px] text-stone-700">{m.email ?? '-'}</div>
                        {m.status !== 'WITHDRAWN' && !m.emailVerified && (
                          <div className="text-[10px] text-orange-700 font-bold">이메일 미인증</div>
                        )}
                      </td>
                      <td className="px-3 py-2 whitespace-nowrap">
                        <StatusBadge status={m.status} />
                      </td>
                      <td className="px-3 py-2">
                        <div className="font-bold text-stone-800">{ROLE_LABEL[m.role] ?? m.role}</div>
                        {m.partnerTypes && (
                          <div className="text-[10px] text-purple-800 mt-0.5">{partnerTypeLabels(m.partnerTypes).join(' · ')}</div>
                        )}
                      </td>
                      <td className="px-3 py-2 font-mono text-[11px] text-stone-600">
                        <div>{formatDateTime(m.createdAt)}</div>
                        <div className="text-stone-400">{formatDateTime(m.lastLoginAt)}</div>
                      </td>
                      <td className="px-3 py-2">
                        <div className="flex items-center justify-center gap-1.5">
                          <button
                            type="button"
                            onClick={() => void openHistory(m)}
                            className="p-1.5 rounded-lg border border-stone-300 text-stone-700 hover:bg-stone-100 cursor-pointer"
                            title="정지·해제 이력"
                            aria-label={`${m.nickname} 정지·해제 이력`}
                          >
                            <History className="w-3.5 h-3.5" />
                          </button>
                          {m.status === 'ACTIVE' && m.role !== 'ROLE_ADMIN' && (
                            <button
                              type="button"
                              onClick={() => openReason({ kind: 'suspend', member: m })}
                              className="px-2.5 py-1 rounded-lg bg-rose-100 hover:bg-rose-200 text-rose-900 border border-rose-300 text-[11px] font-black cursor-pointer"
                            >
                              정지
                            </button>
                          )}
                          {m.status === 'SUSPENDED' && (
                            <button
                              type="button"
                              onClick={() => openReason({ kind: 'release', member: m })}
                              className="px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-[11px] font-black cursor-pointer"
                            >
                              정지 해제
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {members && <Pager page={members} onMove={setMemberPageNo} />}
          </div>
        </>
      )}

      {view === 'requests' && (
        <>
          <div className="flex flex-wrap items-center gap-1.5 bg-stone-50 p-4 rounded-2xl border-2 border-stone-200">
            {REQUEST_FILTERS.map((f) => (
              <button
                key={f.key}
                type="button"
                onClick={() => {
                  setRequestFilter(f.key);
                  setRequestPageNo(1);
                }}
                className={filterButtonClass(requestFilter === f.key)}
              >
                {f.label}
              </button>
            ))}
          </div>

          <div className="border-2 border-stone-900 rounded-2xl overflow-hidden bg-white">
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="bg-stone-900 text-white font-bold text-[11px]">
                  <tr>
                    <th className="px-3 py-2">신청 회원</th>
                    <th className="px-3 py-2">소속 / 연락처</th>
                    <th className="px-3 py-2">신청 유형</th>
                    <th className="px-3 py-2">소개</th>
                    <th className="px-3 py-2">신청일</th>
                    <th className="px-3 py-2 text-center">처리</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-stone-200">
                  {requests && requests.content.length === 0 && (
                    <tr>
                      <td colSpan={6} className="text-center py-6 text-stone-500 font-bold">
                        해당하는 관계자 신청이 없습니다.
                      </td>
                    </tr>
                  )}
                  {requests?.content.map((r) => (
                    <tr key={r.requestId}>
                      <td className="px-3 py-2">
                        <div className="font-bold text-stone-900">
                          {r.name ?? '-'} <span className="font-normal text-stone-500">({r.nickname})</span>
                        </div>
                        <div className="text-[10px] text-stone-400 font-mono mt-0.5">
                          #{r.memberId} · {r.email ?? '-'}
                        </div>
                        {r.memberStatus !== 'ACTIVE' && (
                          <div className="mt-1">
                            <StatusBadge status={r.memberStatus} />
                          </div>
                        )}
                      </td>
                      <td className="px-3 py-2">
                        <div className="font-bold text-stone-900">{r.organization}</div>
                        {r.managerName && <div className="text-[11px] text-stone-700">담당 {r.managerName}</div>}
                        <div className="font-mono text-[11px] text-stone-600">{formatPhone(r.contact)}</div>
                        {r.contactEmail && <div className="font-mono text-[11px] text-stone-600 break-all">{r.contactEmail}</div>}
                        {r.bizNo && <div className="font-mono text-[10px] text-stone-400">사업자 {r.bizNo}</div>}
                      </td>
                      <td className="px-3 py-2 font-bold text-purple-900">{partnerTypeLabels(r.partnerTypes).join(' · ') || '-'}</td>
                      <td className="px-3 py-2 max-w-[260px] text-stone-600 whitespace-pre-wrap break-words">
                        {(r.plannedEventName || r.expectedDailyVisitors != null) && (
                          <div className="text-[11px] font-bold text-stone-800 mb-1">
                            {[r.plannedEventName && `팝업: ${r.plannedEventName}`, r.expectedDailyVisitors != null && `일 방문 ${r.expectedDailyVisitors.toLocaleString()}명`]
                              .filter(Boolean)
                              .join(' · ')}
                          </div>
                        )}
                        {r.introduction ?? '-'}
                      </td>
                      <td className="px-3 py-2 font-mono text-[11px] text-stone-600">{formatDateTime(r.createdAt)}</td>
                      <td className="px-3 py-2">
                        {r.status === 'PENDING' ? (
                          <div className="flex items-center justify-center gap-1.5">
                            <button
                              type="button"
                              onClick={() => void approve(r)}
                              className="px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-[11px] font-black flex items-center gap-1 cursor-pointer"
                            >
                              <Check className="w-3 h-3" />
                              승인
                            </button>
                            <button
                              type="button"
                              onClick={() => openReason({ kind: 'reject', request: r })}
                              className="px-2.5 py-1 rounded-lg bg-rose-100 hover:bg-rose-200 text-rose-900 border border-rose-300 text-[11px] font-black cursor-pointer"
                            >
                              반려
                            </button>
                          </div>
                        ) : (
                          <div className="text-center">
                            <div className={`font-black ${r.status === 'APPROVED' ? 'text-emerald-700' : 'text-rose-700'}`}>
                              {r.status === 'APPROVED' ? '승인됨' : '반려됨'}
                            </div>
                            <div className="text-[10px] text-stone-400 font-mono">
                              {r.reviewerNickname ?? '-'} · {formatDateTime(r.reviewedAt)}
                            </div>
                            {r.rejectReason && (
                              <div className="text-[10px] text-rose-700 mt-0.5 max-w-[200px] mx-auto break-words">{r.rejectReason}</div>
                            )}
                          </div>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {requests && <Pager page={requests} onMove={setRequestPageNo} />}
          </div>
        </>
      )}

      {reasonAction && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-xs flex items-center justify-center p-4">
          <div role="dialog" aria-modal="true" className="bg-white border-2 border-stone-900 rounded-3xl max-w-lg w-full p-6 space-y-4">
            <div className="flex items-center justify-between pb-3 border-b-2 border-stone-900">
              <h3 className="text-base font-black text-stone-900">{REASON_COPY[reasonAction.kind].title}</h3>
              <button type="button" onClick={() => setReasonAction(null)} aria-label="닫기" className="cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>
            <p className="text-sm text-stone-700">
              대상:{' '}
              <b>
                {reasonAction.kind === 'reject'
                  ? `${reasonAction.request.organization} (${reasonAction.request.nickname})`
                  : `${reasonAction.member.nickname} (#${reasonAction.member.memberId})`}
              </b>
            </p>
            {reasonAction.kind === 'suspend' && (
              <p className="text-xs text-stone-500">정지된 회원은 로그인은 되지만 기존 예매 조회·티켓 표시·취소만 할 수 있습니다.</p>
            )}
            <label className="block space-y-1.5">
              <span className="text-xs font-bold text-stone-700">{REASON_COPY[reasonAction.kind].label} (필수)</span>
              <textarea
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                maxLength={REASON_MAX_LENGTH}
                rows={4}
                autoFocus
                className="w-full p-3 border-2 border-stone-900 rounded-xl text-sm focus:outline-hidden focus:ring-2 focus:ring-amber-400"
              />
              <span className="block text-right text-[10px] font-mono text-stone-400">
                {reason.length} / {REASON_MAX_LENGTH}
              </span>
            </label>
            {actionError && (
              <div role="alert" className="text-xs font-bold text-rose-700">
                {actionError}
              </div>
            )}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setReasonAction(null)}
                className="px-4 py-2 rounded-xl border border-stone-300 text-xs font-bold text-stone-700 hover:bg-stone-100 cursor-pointer"
              >
                취소
              </button>
              <button
                type="button"
                disabled={submitting || !reason.trim()}
                onClick={() => void submitReason()}
                className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black disabled:opacity-40 cursor-pointer disabled:cursor-default"
              >
                {REASON_COPY[reasonAction.kind].confirm}
              </button>
            </div>
          </div>
        </div>
      )}

      {historyMember && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-xs flex items-center justify-center p-4">
          <div role="dialog" aria-modal="true" className="bg-white border-2 border-stone-900 rounded-3xl max-w-lg w-full p-6 space-y-4 max-h-[85vh] overflow-y-auto">
            <div className="flex items-center justify-between pb-3 border-b-2 border-stone-900">
              <h3 className="text-base font-black text-stone-900">
                {historyMember.nickname} 정지·해제 이력
              </h3>
              <button type="button" onClick={() => setHistoryMember(null)} aria-label="닫기" className="cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>
            {history === null && <p className="text-sm text-stone-400">불러오는 중…</p>}
            {history && history.length === 0 && <p className="text-sm text-stone-400">정지·해제 이력이 없습니다.</p>}
            <ul className="space-y-3">
              {history?.map((h) => (
                <li key={h.suspensionId} className="p-3 rounded-xl border border-stone-200 bg-stone-50">
                  <div className="flex items-center justify-between text-xs">
                    <span className={`font-black ${h.action === 'SUSPEND' ? 'text-rose-700' : 'text-emerald-700'}`}>
                      {h.action === 'SUSPEND' ? '정지' : '정지 해제'}
                    </span>
                    <span className="font-mono text-stone-400">
                      {h.adminNickname} · {formatDateTime(h.createdAt)}
                    </span>
                  </div>
                  <p className="text-sm text-stone-700 mt-1.5 whitespace-pre-wrap break-words">{h.reason}</p>
                </li>
              ))}
            </ul>
          </div>
        </div>
      )}
    </div>
  );
};
