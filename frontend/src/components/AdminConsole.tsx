import { useCallback, useEffect, useState } from 'react';
import {
  Ban, BedDouble, CalendarDays, ChevronLeft, ChevronRight, ClipboardCheck, Flag, History, LayoutDashboard,
  RefreshCw, Shield, Store, UserCheck, UserPlus, Users, X, HandCoins, Activity, LineChart, ArrowUp, SlidersHorizontal,
} from 'lucide-react';
import { ApiError } from '../api/http';
import {
  AdminActivityRow, AdminActivityType, AdminSummary, Page, fetchAdminActivity, fetchAdminSummary,
} from '../api/admin';
import { AdminMemberPanel } from './AdminMemberPanel';
import { TicketingReviewPanel } from './TicketingReviewPanel';
import { EntryReviewPanel } from './EntryReviewPanel';
import { AdminReportPanel } from './AdminReportPanel';
import { LotteryManagePanel } from './LotteryManagePanel';
import { AdminFundingPanel } from './AdminFundingPanel';
import { AdminStayReviewPanel } from './AdminStayReviewPanel';
import { AdminSystemPanel } from './AdminSystemPanel';
import { AdminGraphPanel } from './AdminGraphPanel';

/**
 * 관리자 콘솔 ([A] 파트 1). 모든 숫자와 목록은 /api/admin/** 에서 온다.
 * 대시보드(지금 상태) · 회원 관리(A-02) · 관계자 신청(A-03) · 처리 이력.
 */

type SectionId = 'dashboard' | 'events' | 'fundings' | 'members' | 'requests' | 'activity' | 'reports' | 'lottery' | 'stays' | 'system' | 'graphs';

/** 메뉴 묶음. tone: 메인 화면 카테고리 리모콘처럼 묶음마다 다른 바탕색 */
const GROUPS: { label: string; tone: string; sections: { id: SectionId; label: string; icon: typeof Users }[] }[] = [
  {
    label: '운영', tone: '#f5f5f4',
    sections: [
      { id: 'dashboard', label: '대시보드', icon: LayoutDashboard },
      { id: 'activity', label: '처리 이력', icon: History },
    ],
  },
  {
    label: '심사', tone: '#f3e8ff',
    sections: [
      { id: 'events', label: '행사 심사', icon: CalendarDays },
      { id: 'fundings', label: '펀딩 심사', icon: HandCoins }, // [F]
      { id: 'stays', label: '숙소 심사', icon: BedDouble }, // [B-01]
      { id: 'requests', label: '관계자 신청', icon: ClipboardCheck },
    ],
  },
  {
    label: '관리', tone: '#dcfce7',
    sections: [
      { id: 'members', label: '회원 관리', icon: Users },
      { id: 'reports', label: '신고 관리', icon: Flag }, // [C] 행사·리뷰 신고
      { id: 'lottery', label: '추첨 판매', icon: CalendarDays }, // [L-01] 추첨 판매 설정
    ],
  },
  {
    label: '시스템', tone: '#e0f2fe',
    sections: [
      { id: 'system', label: '시스템 상태', icon: Activity }, // [A] 서버·외부 연동 상태
      { id: 'graphs', label: '그래프', icon: LineChart }, // [A] 부하·서버 그래프
    ],
  },
];

const SECTIONS = GROUPS.flatMap(group => group.sections);

const ACTIVITY_PAGE_SIZE = 20;
const DASHBOARD_ACTIVITY_COUNT = 5;

const ACTIVITY_LABEL: Record<AdminActivityType, { label: string; style: string }> = {
  SUSPEND: { label: '계정 정지', style: 'bg-rose-100 text-rose-900 border-rose-300' },
  RELEASE: { label: '정지 해제', style: 'bg-emerald-100 text-emerald-900 border-emerald-300' },
  PARTNER_APPROVED: { label: '관계자 승인', style: 'bg-purple-100 text-purple-900 border-purple-300' },
  PARTNER_REJECTED: { label: '관계자 반려', style: 'bg-stone-100 text-stone-700 border-stone-300' },
};

function errorMessage(error: unknown): string {
  return error instanceof ApiError ? error.message : '불러오지 못했어요. 잠시 후 다시 시도해 주세요.';
}

function formatDateTime(value: string): string {
  return value.replace('T', ' ').slice(0, 16);
}

function ActivityList({ rows }: { rows: AdminActivityRow[] }) {
  if (rows.length === 0) {
    return <p className="text-sm text-stone-400 py-6 text-center">아직 처리한 내역이 없습니다.</p>;
  }
  return (
    <ul className="divide-y divide-stone-200">
      {rows.map((row, index) => {
        const meta = ACTIVITY_LABEL[row.type] ?? { label: row.type, style: 'bg-stone-100 text-stone-700 border-stone-300' };
        return (
          <li key={`${row.type}-${row.targetMemberId}-${row.actedAt}-${index}`} className="py-3 flex flex-col sm:flex-row sm:items-start gap-1.5 sm:gap-3">
            <span className={`self-start flex-shrink-0 px-2 py-0.5 rounded-full border text-[11px] font-black ${meta.style}`}>
              {meta.label}
            </span>
            <div className="min-w-0 flex-1">
              <div className="text-sm font-bold text-stone-900 break-words">
                {row.targetNickname}
                <span className="font-mono font-normal text-stone-400 text-xs"> #{row.targetMemberId}</span>
                {row.organization && <span className="font-normal text-stone-600"> · {row.organization}</span>}
              </div>
              {row.reason && <p className="text-xs text-stone-600 mt-0.5 whitespace-pre-wrap break-words">{row.reason}</p>}
            </div>
            <div className="flex-shrink-0 text-[11px] font-mono text-stone-500 sm:text-right">
              <div>{formatDateTime(row.actedAt)}</div>
              <div>처리: {row.adminNickname}</div>
            </div>
          </li>
        );
      })}
    </ul>
  );
}

interface StatProps {
  icon: typeof Users;
  label: string;
  value: number | undefined;
  unit: string;
  tone: string;
  onClick?: () => void;
}

function Stat({ icon: Icon, label, value, unit, tone, onClick }: StatProps) {
  const body = (
    <>
      <div className="flex items-center gap-1.5 text-[11px] font-bold">
        <Icon className="w-3.5 h-3.5" />
        <span>{label}</span>
      </div>
      <div className="text-2xl font-black font-mono mt-1">
        {value === undefined ? '-' : value.toLocaleString()}
        <span className="text-xs font-bold ml-0.5">{unit}</span>
      </div>
    </>
  );
  const className = `p-3.5 rounded-2xl border-2 text-left ${tone}`;
  return onClick ? (
    <button type="button" onClick={onClick} className={`${className} cursor-pointer hover:brightness-95 transition-all`}>
      {body}
    </button>
  ) : (
    <div className={className}>{body}</div>
  );
}

export function AdminConsole({ isAdmin }: { isAdmin: boolean }) {
  const [section, setSection] = useState<SectionId>('dashboard');
  const [message, setMessage] = useState('');
  const [summary, setSummary] = useState<AdminSummary | null>(null);
  const [recent, setRecent] = useState<AdminActivityRow[] | null>(null);
  const [activity, setActivity] = useState<Page<AdminActivityRow> | null>(null);
  const [activityPage, setActivityPage] = useState(1);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [menuFolded, setMenuFolded] = useState(false);

  const loadDashboard = useCallback(async () => {
    try {
      const [nextSummary, nextRecent] = await Promise.all([
        fetchAdminSummary(),
        fetchAdminActivity(1, DASHBOARD_ACTIVITY_COUNT),
      ]);
      setSummary(nextSummary);
      setRecent(nextRecent.content);
      setLoadError(null);
    } catch (error) {
      setLoadError(errorMessage(error));
    }
  }, []);

  const loadActivity = useCallback(async () => {
    try {
      setActivity(await fetchAdminActivity(activityPage, ACTIVITY_PAGE_SIZE));
      setLoadError(null);
    } catch (error) {
      setLoadError(errorMessage(error));
    }
  }, [activityPage]);

  useEffect(() => {
    if (isAdmin) void loadDashboard();
  }, [isAdmin, loadDashboard]);

  useEffect(() => {
    if (isAdmin && section === 'activity') void loadActivity();
  }, [isAdmin, section, loadActivity]);

  useEffect(() => {
    if (!message) return;
    const timer = setTimeout(() => setMessage(''), 4000);
    return () => clearTimeout(timer);
  }, [message]);

  const go = (next: SectionId) => {
    setSection(next);
    if (next === 'dashboard') void loadDashboard();
  };

  // 회원 패널에서 정지·승인 등을 처리하면 알림이 온다. 그때 대시보드 숫자도 다시 맞춘다
  const onPanelToast = (text: string) => {
    setMessage(text);
    void loadDashboard();
  };

  if (!isAdmin) {
    return (
      <section className="max-w-xl mx-auto bg-white border-2 border-stone-900 rounded-3xl p-8 text-center space-y-2">
        <Shield className="w-8 h-8 text-stone-400 mx-auto" />
        <h1 className="text-lg font-black text-stone-900">관리자 콘솔</h1>
        <p className="text-sm text-stone-600">관리자 계정으로 로그인하면 볼 수 있어요.</p>
      </section>
    );
  }

  const pending = summary?.pendingPartnerRequests ?? 0;

  return (
    <section className="w-full space-y-4">
      <div className="bg-stone-900 text-white rounded-3xl border-2 border-stone-900 px-5 sm:px-7 py-4 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3 min-w-0">
          <div className="w-10 h-10 rounded-2xl bg-amber-400 text-stone-900 flex items-center justify-center flex-shrink-0">
            <Shield className="w-5 h-5" />
          </div>
          <div className="min-w-0">
            <h1 className="text-lg sm:text-xl font-black tracking-tight">관리자 콘솔</h1>
            <p className="text-xs text-stone-300">행사 심사 · 회원 관리 · 관계자 신청 · 처리 이력</p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => void (section === 'activity' ? loadActivity() : loadDashboard())}
          className="flex items-center gap-1.5 px-3 py-2 rounded-xl bg-stone-800 hover:bg-stone-700 border border-stone-700 text-xs font-bold cursor-pointer"
        >
          <RefreshCw className="w-3.5 h-3.5 text-amber-400" />
          새로고침
        </button>
      </div>

      <div className="lg:flex lg:items-start lg:gap-4">
      {/* 넓은 화면: 메인 화면의 카테고리 리모콘과 같은 모양의 세로 메뉴 */}
      <aside aria-label="관리자 메뉴" className="hidden lg:block sticky top-28 flex-shrink-0 select-none">
        {menuFolded ? (
          <button type="button" onClick={() => setMenuFolded(false)} title="메뉴 펼치기"
            className="flex items-center gap-1.5 px-3 py-2 rounded-2xl bg-white border-2 border-stone-900 hover:bg-stone-50 cursor-pointer">
            <span className="w-2.5 h-2.5 rounded-full bg-emerald-500 border border-stone-900" />
            <SlidersHorizontal className="w-3.5 h-3.5 text-stone-900" />
            <span className="text-xs font-black text-stone-900">메뉴</span>
          </button>
        ) : (
          <div className="w-[150px] bg-[#fffdf9] border-2 border-stone-900 rounded-2xl p-2.5 flex flex-col gap-2">
            <div className="flex items-center justify-between pb-1.5 border-b-2 border-stone-900">
              <div className="flex items-center gap-1.5">
                <span className="w-2 h-2 rounded-full bg-emerald-500 border border-stone-900" />
                <span className="text-[11px] font-black tracking-tight text-stone-900">ADMIN</span>
              </div>
              <button type="button" onClick={() => setMenuFolded(true)} title="메뉴 접기"
                className="text-[10px] text-stone-400 hover:text-stone-900 font-bold px-1 rounded hover:bg-stone-200 cursor-pointer">
                접기
              </button>
            </div>
            {GROUPS.map((group, index) => (
              <div key={group.label} className={`space-y-1 ${index > 0 ? 'pt-1.5 border-t border-stone-200' : ''}`}>
                <span className="text-[9.5px] font-black text-stone-400 tracking-wider block px-1">{group.label}</span>
                <div className="flex flex-col gap-1">
                  {group.sections.map(({ id, label, icon: Icon }) => {
                    const active = section === id;
                    return (
                      <button key={id} type="button" aria-current={active ? 'page' : undefined} onClick={() => go(id)}
                        className={`w-full text-left px-2.5 py-1.5 rounded-xl text-xs font-black transition-all border flex items-center gap-1.5 cursor-pointer ${
                          active ? 'bg-stone-900 text-white border-stone-900 translate-x-0.5' : 'border-stone-200 text-stone-800 hover:border-stone-900 hover:bg-white'
                        }`}
                        style={active ? undefined : { backgroundColor: group.tone }}>
                        <Icon className="w-3.5 h-3.5 flex-shrink-0" />
                        <span className="flex-1 min-w-0 truncate">{label}</span>
                        {id === 'requests' && pending > 0 && (
                          <span className="px-1.5 rounded-full bg-amber-400 text-stone-950 text-[10px] font-mono">{pending}</span>
                        )}
                        {active && <span className="w-1.5 h-1.5 rounded-full bg-amber-400 flex-shrink-0" />}
                      </button>
                    );
                  })}
                </div>
              </div>
            ))}
            <div className="pt-1.5 border-t border-stone-200">
              <button type="button" onClick={() => window.scrollTo({ top: 0, behavior: 'smooth' })} title="화면 맨 위로 이동"
                className="w-full py-1.5 rounded-xl bg-stone-100 hover:bg-stone-200 border border-stone-300 text-stone-700 hover:text-stone-900 font-bold text-[10.5px] flex items-center justify-center gap-1 cursor-pointer">
                <ArrowUp className="w-3 h-3 text-stone-600" />
                <span>맨 위로</span>
              </button>
            </div>
          </div>
        )}
      </aside>

      <div className="flex-1 min-w-0 space-y-4">
      {/* 좁은 화면: 가로로 넘기는 메뉴 */}
      <nav aria-label="관리자 메뉴" className="lg:hidden flex gap-1.5 overflow-x-auto bg-white border-2 border-stone-900 rounded-2xl p-1.5">
        {SECTIONS.map(({ id, label, icon: Icon }) => (
          <button
            key={id}
            type="button"
            aria-current={section === id ? 'page' : undefined}
            onClick={() => go(id)}
            className={`flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs sm:text-sm font-black whitespace-nowrap cursor-pointer transition-colors ${
              section === id ? 'bg-stone-900 text-white' : 'text-stone-700 hover:bg-stone-100'
            }`}
          >
            <Icon className="w-4 h-4" />
            {label}
            {id === 'requests' && pending > 0 && (
              <span className="px-1.5 rounded-full bg-amber-400 text-stone-950 text-[11px] font-mono">{pending}</span>
            )}
          </button>
        ))}
      </nav>

      {message && (
        <div role="status" className="flex items-center justify-between gap-3 px-4 py-2.5 rounded-2xl bg-emerald-50 border-2 border-emerald-300 text-sm font-bold text-emerald-900">
          <span>{message}</span>
          <button type="button" onClick={() => setMessage('')} aria-label="알림 닫기" className="cursor-pointer">
            <X className="w-4 h-4" />
          </button>
        </div>
      )}
      {loadError && (
        <div role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">
          {loadError}
        </div>
      )}

      {section === 'dashboard' && (
        <div className="space-y-4">
          {pending > 0 && (
            <div className="flex flex-wrap items-center justify-between gap-3 p-4 rounded-2xl bg-amber-50 border-2 border-amber-400">
              <div className="flex items-center gap-2.5 text-sm font-bold text-amber-950">
                <ClipboardCheck className="w-5 h-5 text-amber-600 flex-shrink-0" />
                <span>검토를 기다리는 관계자 신청이 {pending}건 있어요.</span>
              </div>
              <button
                type="button"
                onClick={() => go('requests')}
                className="px-3.5 py-2 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-xs font-black text-stone-950 cursor-pointer"
              >
                검토하기
              </button>
            </div>
          )}

          <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
            <Stat icon={Users} label="전체 회원" value={summary?.members.total} unit="명"
              tone="bg-white border-stone-900 text-stone-900" onClick={() => go('members')} />
            <Stat icon={UserCheck} label="정상" value={summary?.members.active} unit="명"
              tone="bg-emerald-50 border-emerald-800 text-emerald-900" />
            <Stat icon={Ban} label="정지" value={summary?.members.suspended} unit="명"
              tone="bg-rose-50 border-rose-800 text-rose-900" />
            <Stat icon={Store} label="관계자" value={summary?.members.partners} unit="명"
              tone="bg-purple-50 border-purple-800 text-purple-900" />
            <Stat icon={UserPlus} label={`최근 ${summary?.recentJoinDays ?? 7}일 가입`} value={summary?.members.joinedRecently} unit="명"
              tone="bg-sky-50 border-sky-800 text-sky-900" />
            <Stat icon={CalendarDays} label="진행 중·예정 행사" value={summary?.ongoingEvents} unit="건"
              tone="bg-amber-50 border-amber-700 text-amber-950" />
          </div>

          <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5">
            <div className="flex items-center justify-between pb-2 border-b-2 border-stone-900">
              <h2 className="text-sm font-black text-stone-900 flex items-center gap-1.5">
                <History className="w-4 h-4" />
                최근 처리 이력
              </h2>
              <button type="button" onClick={() => go('activity')} className="text-xs font-bold text-stone-600 hover:text-stone-900 underline cursor-pointer">
                전체 보기
              </button>
            </div>
            {recent === null ? <p className="text-sm text-stone-400 py-6 text-center">불러오는 중…</p> : <ActivityList rows={recent} />}
          </div>
        </div>
      )}

      {section === 'events' && (
        <div className="bg-white border-2 border-stone-900 rounded-2xl p-3 sm:p-4">
          <TicketingReviewPanel onMessage={setMessage} />
          {/* [P] 일반예매(입장권) 행사 심사 */}
          <EntryReviewPanel onMessage={setMessage} />
        </div>
      )}

      {section === 'reports' && (
        <div className="bg-white border-2 border-stone-900 rounded-2xl p-3 sm:p-4">
          <AdminReportPanel onMessage={setMessage} />
        </div>
      )}

      {section === 'lottery' && <LotteryManagePanel scope="admin" />}

      {/* [A] 서버·외부 연동 상태 */}
      {section === 'system' && <AdminSystemPanel />}

      {/* [A] 부하·서버 그래프 */}
      {section === 'graphs' && <AdminGraphPanel />}

      {/* [F] 펀딩 심사 */}
      {section === 'fundings' && (
        <div className="bg-white border-2 border-stone-900 rounded-2xl p-3 sm:p-4">
          <AdminFundingPanel onMessage={setMessage} />
        </div>
      )}

      {/* [B-01] 숙소 심사 */}
      {section === 'stays' && (
        <div className="bg-white border-2 border-stone-900 rounded-2xl p-3 sm:p-4">
          <AdminStayReviewPanel onMessage={setMessage} />
        </div>
      )}

      {(section === 'members' || section === 'requests') && (
        <div className="bg-white border-2 border-stone-900 rounded-2xl p-3 sm:p-4">
          <AdminMemberPanel key={section} view={section} onToast={onPanelToast} />
        </div>
      )}

      {section === 'activity' && (
        <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5">
          <h2 className="text-sm font-black text-stone-900 pb-2 border-b-2 border-stone-900">
            처리 이력
            <span className="font-normal text-stone-500 text-xs"> · 계정 정지·해제, 관계자 승인·반려</span>
          </h2>
          {activity === null ? (
            <p className="text-sm text-stone-400 py-6 text-center">불러오는 중…</p>
          ) : (
            <>
              <ActivityList rows={activity.content} />
              <div className="flex items-center justify-between pt-3 border-t-2 border-stone-200 text-xs font-bold text-stone-600">
                <span>총 {activity.totalCount.toLocaleString()}건</span>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    disabled={!activity.hasPrev}
                    onClick={() => setActivityPage(activity.page - 1)}
                    aria-label="이전 페이지"
                    className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 hover:bg-stone-100 cursor-pointer disabled:cursor-default"
                  >
                    <ChevronLeft className="w-3.5 h-3.5" />
                  </button>
                  <span className="font-mono">{activity.page} / {activity.totalPages}</span>
                  <button
                    type="button"
                    disabled={!activity.hasNext}
                    onClick={() => setActivityPage(activity.page + 1)}
                    aria-label="다음 페이지"
                    className="p-1.5 rounded-lg border border-stone-300 disabled:opacity-30 hover:bg-stone-100 cursor-pointer disabled:cursor-default"
                  >
                    <ChevronRight className="w-3.5 h-3.5" />
                  </button>
                </div>
              </div>
            </>
          )}
        </div>
      )}
      </div>
      </div>
    </section>
  );
}
