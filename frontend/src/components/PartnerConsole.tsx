import { useEffect, useState, type ReactNode } from 'react';
import { ArrowRight, BadgeCheck, BedDouble, Building2, CalendarDays, CalendarPlus, Clock, HandCoins, IdCard, RefreshCw, ShoppingBag, Store, Ticket, XCircle } from 'lucide-react';
import { ApiError } from '../api/http';
import { PartnerProfile, PartnerType, fetchPartnerProfile } from '../api/partner';
import { CurrentUser } from '../types';
import { formatPhone } from '../utils/phone';
import { PartnerEventsPanel } from './PartnerEventsPanel';
import { REGISTRATION_MODES, type RegistrationMode } from './registrationModel';

import { LotteryManagePanel } from './LotteryManagePanel';
import { PartnerFundingPanel } from './PartnerFundingPanel';
import { SellerPartnerPanel } from './SellerPartnerPanel';
import { StayPartnerPanel } from './StayPartnerPanel';

/**
 * 관계자 센터 ([M-08] 파트 1). 승인받은 관계자 유형과 소속 정보는 /api/partner/me 에서 온다.
 * 행사 등록은 '행사등록' 화면(EventRegistrationPage, /api/partner/ticketing)으로 보낸다.
 */

export type SectionId = 'profile' | 'events' | 'my-events' | 'fundings' | 'lottery' | 'seller' | 'stay';

// [E-01][B-01] 판매 링크·숙소 메뉴는 그 유형을 승인받은 관계자에게만 보인다 (partnerType)
const SECTIONS: { id: SectionId; label: string; icon: typeof Store; partnerType?: PartnerType }[] = [
  { id: 'events', label: '행사 등록', icon: CalendarPlus },
  { id: 'my-events', label: '내 행사', icon: CalendarDays }, // [P] 내가 등록한 행사와 심사 상태
  // [L-01] 추첨 판매 설정
  { id: 'lottery', label: '추첨 판매', icon: Clock },
  { id: 'fundings', label: '펀딩 관리', icon: HandCoins }, // [F]
  { id: 'seller', label: '판매 링크', icon: ShoppingBag, partnerType: 'SELLER' },
  { id: 'stay', label: '숙소', icon: BedDouble, partnerType: 'STAY' },
  { id: 'profile', label: '내 관계자 정보', icon: IdCard },
];

const TYPE_INFO: Record<PartnerType, { label: string; opens: string; ready: boolean; section: SectionId }> = {
  ORGANIZER: { label: '행사 주최', opens: '행사 등록', ready: true, section: 'events' },
  STAY: { label: '숙소', opens: '숙소 등록', ready: true, section: 'stay' },
  SELLER: { label: '판매처', opens: '판매 링크 등록', ready: true, section: 'seller' },
};

const MODE_ICONS = { ticketing: Ticket, general: CalendarDays };

function formatDate(value: string | null): string {
  return value ? value.replace('T', ' ').slice(0, 16) : '-';
}

function Notice({ icon: Icon, title, children }: { icon: typeof Store; title: string; children: ReactNode }) {
  return (
    <section className="max-w-xl mx-auto bg-white border-2 border-stone-900 rounded-3xl p-8 text-center space-y-2">
      <Icon className="w-8 h-8 text-stone-400 mx-auto" />
      <h1 className="text-lg font-black text-stone-900">{title}</h1>
      <div className="text-sm text-stone-600 space-y-1">{children}</div>
    </section>
  );
}

export function PartnerConsole({ user, onOpenRegistration, onOpenEvent, onEditTicketing, initialSection = 'events' }: {
  user: CurrentUser | null;
  /** [P] 예매 방식을 고르면 행사등록 화면의 첫 단계로 바로 연다. 없으면 방식 선택부터 */
  onOpenRegistration: (mode?: RegistrationMode) => void;
  /** [P-03] 등록한 지정석 티켓팅 수정 화면 열기 */
  onEditTicketing?: (ticketingId: number) => void;
  /** [P] 내 행사 → 행사 상세. 화면 목록에 없으면 false */
  onOpenEvent?: (eventId: number) => boolean;
  initialSection?: SectionId;
}) {
  const isPartner = user?.role === 'organizer';
  const [section, setSection] = useState<SectionId>(initialSection);
  const [profile, setProfile] = useState<PartnerProfile | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [notice, setNotice] = useState('');

  const load = async () => {
    try {
      setProfile(await fetchPartnerProfile());
      setLoadError(null);
    } catch (error) {
      setLoadError(error instanceof ApiError ? error.message : '불러오지 못했어요. 잠시 후 다시 시도해 주세요.');
    }
  };

  useEffect(() => {
    if (!isPartner) return;
    void load();
  }, [isPartner]);

  if (!user) {
    return (
      <Notice icon={Store} title="관계자 센터">
        <p>관계자 계정으로 로그인하면 볼 수 있어요.</p>
      </Notice>
    );
  }

  if (!isPartner) {
    const request = user.partnerRequest;
    if (request?.status === 'PENDING') {
      return (
        <Notice icon={Clock} title="관계자 신청을 심사하고 있어요">
          <p>관리자가 승인하면 관계자 센터가 열립니다. 승인 전까지는 일반 회원 기능을 쓸 수 있어요.</p>
        </Notice>
      );
    }
    if (request?.status === 'REJECTED') {
      return (
        <Notice icon={XCircle} title="관계자 신청이 반려됐어요">
          {request.rejectReason && <p className="font-bold text-rose-700 break-words">사유: {request.rejectReason}</p>}
          <p>내 정보의 '관계자 신청'에서 다시 신청할 수 있어요.</p>
        </Notice>
      );
    }
    if (request?.status === 'APPROVED') {
      return (
        <Notice icon={BadgeCheck} title="관계자 신청이 승인됐어요">
          <p>로그아웃한 뒤 다시 로그인하면 관계자 센터가 열립니다.</p>
        </Notice>
      );
    }
    return (
      <Notice icon={Store} title="관계자 센터">
        <p>관계자 계정에서만 쓸 수 있어요. 내 정보의 '관계자 신청'에서 행사 주최·숙소·판매처 유형을 신청할 수 있어요.</p>
      </Notice>
    );
  }

  const canRegister = profile?.types.some((t) => t.partnerType === 'ORGANIZER') ?? false;
  const hasType = (type: PartnerType) => profile?.types.some((t) => t.partnerType === type) ?? false;

  return (
    <section className="w-full space-y-4">
      <div className="bg-stone-900 text-white rounded-3xl border-2 border-stone-900 px-5 sm:px-7 py-4 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3 min-w-0">
          <div className="w-10 h-10 rounded-2xl bg-purple-300 text-stone-900 flex items-center justify-center flex-shrink-0">
            <Store className="w-5 h-5" />
          </div>
          <div className="min-w-0">
            <h1 className="text-lg sm:text-xl font-black tracking-tight">관계자 센터</h1>
            <p className="text-xs text-stone-300 truncate">{profile?.organization ?? user.nickname} · 행사 등록 · 내 관계자 정보</p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => void load()}
          className="flex items-center gap-1.5 px-3 py-2 rounded-xl bg-stone-800 hover:bg-stone-700 border border-stone-700 text-xs font-bold cursor-pointer"
        >
          <RefreshCw className="w-3.5 h-3.5 text-purple-300" />
          새로고침
        </button>
      </div>

          <nav aria-label="관계자 메뉴" className="flex gap-1.5 overflow-x-auto bg-white border-2 border-stone-900 rounded-2xl p-1.5">
            {SECTIONS.filter((s) => !s.partnerType || hasType(s.partnerType)).map(({ id, label, icon: Icon }) => (
              <button
                key={id}
                type="button"
                aria-current={section === id ? 'page' : undefined}
                onClick={() => setSection(id)}
                className={`flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs sm:text-sm font-black whitespace-nowrap cursor-pointer transition-colors ${
                  section === id ? 'bg-stone-900 text-white' : 'text-stone-700 hover:bg-stone-100'
                }`}
              >
                <Icon className="w-4 h-4" />
                {label}
              </button>
            ))}
          </nav>

          {loadError && (
            <div role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">
              {loadError}
            </div>
          )}

          {notice && (
            <div role="status" className="flex items-start justify-between gap-2 px-4 py-3 rounded-2xl bg-emerald-50 border-2 border-emerald-300 text-sm font-bold text-emerald-900">
              <span>{notice}</span>
              <button type="button" onClick={() => setNotice('')} aria-label="알림 닫기" className="cursor-pointer"><XCircle className="w-4 h-4" /></button>
            </div>
          )}

          {/* [E-01][E-02] 판매 링크, [B-01][B-02] 숙소 */}
          {section === 'seller' && hasType('SELLER') && <SellerPartnerPanel onMessage={setNotice} />}
          {section === 'stay' && hasType('STAY') && <StayPartnerPanel onMessage={setNotice} />}

          {section === 'events' && (
            <div className="space-y-3">
              <div className="space-y-3 bg-white border-2 border-stone-900 rounded-2xl p-4">
                <div className="min-w-0">
                  <h2 id="partner-registration-title" className="text-sm font-black text-stone-900">행사 등록</h2>
                  <p className="text-xs text-stone-500">
                    예매 방식을 고르면 바로 입력을 시작해요. 관리자 심사 후 공개됩니다.
                  </p>
                </div>
                <div role="group" aria-labelledby="partner-registration-title" className="grid gap-3 sm:grid-cols-2">
                  {REGISTRATION_MODES.map(({ mode, label, hint }) => {
                    const Icon = MODE_ICONS[mode];
                    return (
                      <button
                        key={mode}
                        type="button"
                        disabled={!canRegister}
                        onClick={() => onOpenRegistration(mode)}
                        className="min-w-0 text-left rounded-2xl border-2 border-stone-200 bg-white p-4 enabled:hover:border-stone-900 cursor-pointer disabled:opacity-40 disabled:cursor-default focus-visible:outline-2 focus-visible:outline-amber-600"
                      >
                        <Icon className="mb-3 w-5 h-5 text-stone-500" />
                        <span className="flex items-center justify-between gap-2 text-base font-black text-stone-900">
                          {label}
                          <ArrowRight className="w-4 h-4 flex-shrink-0" />
                        </span>
                        <span className="mt-1 block text-xs text-stone-500">{hint}</span>
                      </button>
                    );
                  })}
                </div>
              </div>
              {profile && !canRegister && (
                <p className="text-xs font-bold text-stone-600 px-1">'행사 주최' 유형을 승인받은 계정만 행사를 등록할 수 있어요. 내 정보의 '관계자 신청'에서 유형을 더 신청할 수 있어요.</p>
              )}
            </div>
          )}

          {section === 'my-events' && (
            <PartnerEventsPanel onOpenRegistration={() => onOpenRegistration()} onOpenEvent={onOpenEvent}
              onEditTicketing={onEditTicketing} />
          )}

          {section === 'lottery' && <LotteryManagePanel scope="partner" />}
          {/* [F] 펀딩 관리 */}
          {section === 'fundings' && <PartnerFundingPanel canManage={canRegister} />}

          {section === 'profile' && (
            <div className="space-y-4">
              <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3">
                <h2 className="text-sm font-black text-stone-900 flex items-center gap-1.5 pb-2 border-b-2 border-stone-900">
                  <BadgeCheck className="w-4 h-4" />
                  승인받은 관계자 유형
                </h2>
                {profile === null && !loadError && <p className="text-sm text-stone-400 py-3">불러오는 중…</p>}
                {profile && profile.types.length === 0 && <p className="text-sm text-stone-500 py-3">승인받은 유형이 없습니다.</p>}
                {profile && profile.types.length < 3 && (
                  <p className="text-xs text-stone-500">다른 유형(행사 주최·숙소·판매처)은 내 정보의 '관계자 신청'에서 더 신청할 수 있어요.</p>
                )}
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                  {profile?.types.map((type) => {
                    const info = TYPE_INFO[type.partnerType] ?? { label: type.partnerType, opens: '-', ready: false, section: 'profile' as SectionId };
                    return (
                      <div key={type.partnerType} className="p-3.5 rounded-2xl border-2 border-purple-800 bg-purple-50 text-purple-950">
                        <div className="text-base font-black">{info.label}</div>
                        <div className="text-[11px] font-mono mt-0.5">승인 {formatDate(type.approvedAt)}</div>
                        {info.ready ? (
                          <button type="button" onClick={() => setSection(info.section)} className="mt-2 text-xs font-black underline cursor-pointer">
                            {info.opens} 하러 가기
                          </button>
                        ) : (
                          <div className="mt-2 text-xs text-purple-800">{info.opens}</div>
                        )}
                      </div>
                    );
                  })}
                </div>
              </div>

              <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5">
                <h2 className="text-sm font-black text-stone-900 flex items-center gap-1.5 pb-2 border-b-2 border-stone-900">
                  <Building2 className="w-4 h-4" />
                  소속 정보
                  <span className="font-normal text-stone-500 text-xs">· 승인된 신청 내용</span>
                </h2>
                {profile && !profile.organization ? (
                  <p className="text-sm text-stone-500 py-4">승인된 신청 내용이 없습니다.</p>
                ) : (
                  <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 text-sm">
                    {[
                      ['소속(단체명)', profile?.organization],
                      ['담당자', profile?.managerName],
                      ['연락처', profile?.contact ? formatPhone(profile.contact) : null],
                      ['답변 받을 이메일', profile?.contactEmail],
                      ['사업자등록번호', profile?.bizNo],
                      ['계획 중인 행사', profile?.plannedEventName],
                      ['신청일', profile ? formatDate(profile.requestedAt) : null],
                      ['승인일', profile ? formatDate(profile.approvedAt) : null],
                    ].map(([label, value]) => (
                      <div key={label} className="flex justify-between gap-3 py-2 border-b border-stone-200">
                        <dt className="text-stone-500 flex-shrink-0">{label}</dt>
                        <dd className="font-bold text-stone-900 text-right break-words min-w-0">{value || '-'}</dd>
                      </div>
                    ))}
                    {profile?.introduction && (
                      <div className="sm:col-span-2 py-2">
                        <dt className="text-stone-500">소개</dt>
                        <dd className="text-stone-800 mt-1 whitespace-pre-wrap break-words">{profile.introduction}</dd>
                      </div>
                    )}
                  </dl>
                )}
              </div>
            </div>
          )}
    </section>
  );
}
