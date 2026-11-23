import { useEffect, useState, type ReactNode } from 'react';
import { BadgeCheck, Building2, CalendarPlus, Clock, IdCard, Pencil, Plus, RefreshCw, Store, Trash2, XCircle } from 'lucide-react';
import { ApiError } from '../api/http';
import { PartnerProfile, PartnerType, fetchPartnerProfile } from '../api/partner';
import { CurrentUser } from '../types';
import { formatPhone } from '../utils/phone';
import { PartnerEventEditor } from './partner/PartnerEventEditor';
import {
  CATEGORY_LABEL, EventDraft, SALE_TYPE_INFO, capacityPerSchedule, loadDrafts, newDraft, priceRange, saveDrafts,
} from './partner/eventDraft';

/**
 * 관계자 센터 ([M-08] 파트 1). 승인받은 관계자 유형과 소속 정보는 /api/partner/me 에서 온다.
 * 내 행사(등록 초안)는 서버 등록 API가 생기기 전까지 이 브라우저에만 저장한다.
 */

type SectionId = 'profile' | 'events';

const SECTIONS: { id: SectionId; label: string; icon: typeof Store }[] = [
  { id: 'events', label: '내 행사', icon: CalendarPlus },
  { id: 'profile', label: '내 관계자 정보', icon: IdCard },
];

const TYPE_INFO: Record<PartnerType, { label: string; opens: string; ready: boolean }> = {
  ORGANIZER: { label: '행사 주최', opens: '행사 등록', ready: true },
  STAY: { label: '숙소', opens: '숙소 등록 (준비 중)', ready: false },
  SELLER: { label: '판매처', opens: '판매 링크 등록 (준비 중)', ready: false },
};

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

export function PartnerConsole({ user }: { user: CurrentUser | null }) {
  const isPartner = user?.role === 'organizer';
  const memberId = user?.memberId ?? 0;
  const [section, setSection] = useState<SectionId>('events');
  const [profile, setProfile] = useState<PartnerProfile | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [drafts, setDrafts] = useState<EventDraft[]>([]);
  const [editing, setEditing] = useState<EventDraft | null>(null);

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
    setDrafts(loadDrafts(memberId));
  }, [isPartner, memberId]);

  const saveDraft = (draft: EventDraft): boolean => {
    const next = [draft, ...drafts.filter((d) => d.id !== draft.id)];
    if (!saveDrafts(memberId, next)) return false;
    setDrafts(next);
    return true;
  };

  const removeDraft = (draft: EventDraft) => {
    if (!confirm(`'${draft.title || '제목 없는 행사'}' 초안을 지울까요? 되돌릴 수 없어요.`)) return;
    const next = drafts.filter((d) => d.id !== draft.id);
    if (saveDrafts(memberId, next)) setDrafts(next);
  };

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
        <p>관계자 계정에서만 쓸 수 있어요. 회원가입할 때 '행사 주최사'를 고르면 관계자 신청이 함께 접수됩니다.</p>
      </Notice>
    );
  }

  const canRegister = profile?.types.some((t) => t.partnerType === 'ORGANIZER') ?? false;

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
        {!editing && (
          <button
            type="button"
            onClick={() => void load()}
            className="flex items-center gap-1.5 px-3 py-2 rounded-xl bg-stone-800 hover:bg-stone-700 border border-stone-700 text-xs font-bold cursor-pointer"
          >
            <RefreshCw className="w-3.5 h-3.5 text-purple-300" />
            새로고침
          </button>
        )}
      </div>

      {editing ? (
        <PartnerEventEditor key={editing.id} initial={editing} onSave={saveDraft} onClose={() => setEditing(null)} />
      ) : (
        <>
          <nav aria-label="관계자 메뉴" className="flex gap-1.5 overflow-x-auto bg-white border-2 border-stone-900 rounded-2xl p-1.5">
            {SECTIONS.map(({ id, label, icon: Icon }) => (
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
                {id === 'events' && drafts.length > 0 && (
                  <span className="px-1.5 rounded-full bg-amber-400 text-stone-950 text-[11px] font-mono">{drafts.length}</span>
                )}
              </button>
            ))}
          </nav>

          {loadError && (
            <div role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">
              {loadError}
            </div>
          )}

          {section === 'events' && (
            <div className="space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-3 bg-white border-2 border-stone-900 rounded-2xl p-4">
                <div className="min-w-0">
                  <h2 className="text-sm font-black text-stone-900">내 행사</h2>
                  <p className="text-xs text-stone-500">
                    행사 등록 서버가 열리기 전이라 작성한 내용은 이 브라우저에만 저장됩니다. 다른 기기에서는 보이지 않아요.
                  </p>
                </div>
                <button
                  type="button"
                  disabled={!canRegister}
                  onClick={() => setEditing(newDraft(profile?.organization ?? ''))}
                  className="flex items-center gap-1.5 px-4 py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-sm font-black text-stone-950 cursor-pointer disabled:opacity-40 disabled:cursor-default"
                >
                  <Plus className="w-4 h-4" />
                  새 행사 등록
                </button>
              </div>
              {profile && !canRegister && (
                <p className="text-xs font-bold text-stone-600 px-1">'행사 주최' 유형을 승인받은 계정만 행사를 등록할 수 있어요.</p>
              )}

              {drafts.length === 0 ? (
                <div className="bg-white border-2 border-dashed border-stone-300 rounded-2xl p-10 text-center text-sm text-stone-500">
                  아직 작성한 행사가 없어요. '새 행사 등록'으로 시작해 보세요.
                </div>
              ) : (
                <ul className="space-y-2">
                  {drafts.map((draft) => (
                    <li key={draft.id} className="bg-white border-2 border-stone-900 rounded-2xl p-4 flex flex-wrap items-center justify-between gap-3">
                      <div className="min-w-0">
                        <div className="flex flex-wrap items-center gap-1.5">
                          <span className={`px-2 py-0.5 rounded-full border text-[11px] font-black ${
                            draft.status === 'READY' ? 'bg-emerald-100 text-emerald-900 border-emerald-300' : 'bg-stone-100 text-stone-700 border-stone-300'
                          }`}>
                            {draft.status === 'READY' ? '작성 완료' : '작성 중'}
                          </span>
                          <span className="text-[11px] font-bold text-stone-500">
                            {draft.category ? CATEGORY_LABEL[draft.category] : '카테고리 미정'} · {SALE_TYPE_INFO[draft.saleType].label}
                          </span>
                        </div>
                        <div className="text-sm font-black text-stone-900 mt-1 break-words">{draft.title || '제목 없는 행사'}</div>
                        <div className="text-xs text-stone-500 mt-0.5">
                          {draft.startDate ? `${draft.startDate} ~ ${draft.endDate}` : '기간 미정'}
                          {draft.saleType !== 'INFO' && ` · ${draft.schedules.length}회차 · 회차당 ${capacityPerSchedule(draft).toLocaleString()}${draft.saleType === 'SEAT' ? '석' : '매'}`}
                          {` · ${priceRange(draft)}`}
                        </div>
                        <div className="text-[11px] font-mono text-stone-400 mt-0.5">마지막 저장 {formatDate(new Date(draft.updatedAt).toLocaleString('sv-SE'))}</div>
                      </div>
                      <div className="flex items-center gap-1.5">
                        <button type="button" onClick={() => setEditing(draft)}
                          className="flex items-center gap-1 px-3 py-1.5 rounded-xl border-2 border-stone-900 bg-white hover:bg-stone-100 text-xs font-black cursor-pointer">
                          <Pencil className="w-3.5 h-3.5" />
                          {draft.status === 'READY' ? '수정' : '이어서 작성'}
                        </button>
                        <button type="button" onClick={() => removeDraft(draft)} aria-label={`${draft.title || '제목 없는 행사'} 삭제`}
                          className="p-2 rounded-xl text-stone-500 hover:bg-rose-50 hover:text-rose-700 cursor-pointer">
                          <Trash2 className="w-4 h-4" />
                        </button>
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}

          {section === 'profile' && (
            <div className="space-y-4">
              <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3">
                <h2 className="text-sm font-black text-stone-900 flex items-center gap-1.5 pb-2 border-b-2 border-stone-900">
                  <BadgeCheck className="w-4 h-4" />
                  승인받은 관계자 유형
                </h2>
                {profile === null && !loadError && <p className="text-sm text-stone-400 py-3">불러오는 중…</p>}
                {profile && profile.types.length === 0 && <p className="text-sm text-stone-500 py-3">승인받은 유형이 없습니다.</p>}
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                  {profile?.types.map((type) => {
                    const info = TYPE_INFO[type.partnerType] ?? { label: type.partnerType, opens: '-', ready: false };
                    return (
                      <div key={type.partnerType} className="p-3.5 rounded-2xl border-2 border-purple-800 bg-purple-50 text-purple-950">
                        <div className="text-base font-black">{info.label}</div>
                        <div className="text-[11px] font-mono mt-0.5">승인 {formatDate(type.approvedAt)}</div>
                        {info.ready ? (
                          <button type="button" onClick={() => setSection('events')} className="mt-2 text-xs font-black underline cursor-pointer">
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
        </>
      )}
    </section>
  );
}
