import React, { useCallback, useEffect, useState } from 'react';
import { AlertCircle, Briefcase, CheckCircle2, KeyRound, Link2, Loader2, Mail, ShieldAlert, Unlink, UserRound } from 'lucide-react';
import { ApiError } from '../api/http';
import { fetchSocialProviders, resendVerification, type SocialProvider } from '../api/auth';
import {
  applyPartner, changeMyEmail, changeMyPassword, fetchMyPartnerStatus, fetchMyProfile, PARTNER_TYPE_LABEL,
  SOCIAL_LABEL, startSocialLink, unlinkSocial, updateMyProfile, withdrawMe, type LinkedSocial, type MyPartnerStatus,
  type MyProfile, type PartnerType,
} from '../api/account';
import { formatPhone, phoneDigits } from '../utils/phone';
import { emailError } from '../utils/memberFormat';
import { isStrongPassword } from './AccountRecovery';
import type { CurrentUser } from '../types';
import type { SocialLinkResult } from '../utils/socialResult';

/**
 * [M-05] 내 정보 (화면 05 /my/profile): 닉네임·휴대폰·이메일 변경, 비밀번호 변경, 탈퇴.
 * [M-09] 소셜 계정 연결·해제. 연결은 소셜 동의 화면에 다녀오며, 로그인 상태는 바뀌지 않는다.
 * [M-08] 관계자 신청: 가입한 뒤에도 행사 주최·숙소·판매처 중 없는 유형을 신청하고, 심사 결과(반려 사유)를 본다.
 * 정지 계정은 보기만 된다 (AGENTS.md 7장).
 */

type FieldErrors = Record<string, string>;

const errorText = (e: unknown) => (e instanceof Error ? e.message : '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.');
const fieldErrorsOf = (e: unknown): FieldErrors => {
  if (e instanceof ApiError && e.body && typeof e.body === 'object' && 'fieldErrors' in e.body) {
    return (e.body as { fieldErrors: FieldErrors }).fieldErrors ?? {};
  }
  return {};
};

/** 서버 오류를 보여 준다. 칸 오류가 있으면 그 칸 아래에만 보여 주고(같은 문구를 두 번 띄우지 않게), 없으면 아래 안내로 */
const showError = (
  err: unknown,
  setErrors: (errors: FieldErrors) => void,
  setResult: (result: { ok: boolean; text: string }) => void,
) => {
  const fieldErrors = fieldErrorsOf(err);
  setErrors(fieldErrors);
  if (Object.keys(fieldErrors).length === 0) setResult({ ok: false, text: errorText(err) });
};

/** 휴대폰 번호 규칙 (가입·서버와 같다) */
const PHONE_RULE = /^01[016789]\d{7,8}$/;
const PHONE_MESSAGE = '휴대폰 번호를 정확히 입력하세요. (예: 010-1234-5678)';

const PROVIDERS: SocialProvider[] = ['kakao', 'naver', 'google'];
const WITHDRAW_CONFIRM_TEXT = '탈퇴합니다';

const card = 'rounded-2xl border border-stone-200 bg-white p-4 sm:p-6 space-y-4';
const input =
  'w-full bg-stone-50 border border-stone-300 rounded-xl px-3.5 py-2.5 text-sm sm:text-xs font-medium focus:ring-2 focus:ring-amber-400 focus:bg-white outline-none text-stone-900 disabled:bg-stone-100 disabled:text-stone-400';
const primaryButton =
  'px-4 py-2.5 rounded-xl bg-stone-900 hover:bg-stone-800 disabled:opacity-50 text-white text-xs font-black inline-flex items-center justify-center gap-1.5';

const Message: React.FC<{ ok: boolean; children: React.ReactNode }> = ({ ok, children }) => (
  <p role={ok ? 'status' : 'alert'}
     className={`flex gap-2 rounded-xl border p-3 text-xs font-bold ${ok ? 'border-emerald-200 bg-emerald-50 text-emerald-900' : 'border-rose-200 bg-rose-50 text-rose-800'}`}>
    {ok ? <CheckCircle2 className="w-4 h-4 flex-shrink-0" /> : <AlertCircle className="w-4 h-4 flex-shrink-0" />}
    <span>{children}</span>
  </p>
);

const Field: React.FC<{ label: string; error?: string; children: React.ReactNode }> = ({ label, error, children }) => (
  <label className="block space-y-1 text-xs">
    <span className="font-bold text-stone-700">{label}</span>
    {children}
    {error && <span className="block text-[11px] font-bold text-rose-600">{error}</span>}
  </label>
);

const ReadOnly: React.FC<{ label: string; value: string }> = ({ label, value }) => (
  <div className="flex justify-between gap-3 border-b border-stone-100 py-2 text-xs">
    <span className="text-stone-500 flex-shrink-0">{label}</span>
    <span className="font-semibold text-stone-800 text-right break-all">{value}</span>
  </div>
);

export function MyInfoPage({ user, onProfileChanged, onWithdrawn, initialLinkResult = null, onLinkResultShown }: {
  user: CurrentUser;
  /** 닉네임·이메일이 바뀌면 헤더의 로그인 정보도 다시 읽는다 */
  onProfileChanged: () => void;
  onWithdrawn: (message: string) => void;
  /** 소셜 연결에서 돌아온 결과. 주소는 App이 곧 바꾸므로 App이 처음에 읽어 넘긴다 */
  initialLinkResult?: SocialLinkResult | null;
  /** 연결 결과를 받아 보여 줬을 때 (App이 지워 다른 화면에 다녀와도 다시 뜨지 않게) */
  onLinkResultShown?: () => void;
}) {
  const [profile, setProfile] = useState<MyProfile | null>(null);
  const [loadError, setLoadError] = useState('');
  const [providers, setProviders] = useState<SocialProvider[]>([]);
  const [linkResult, setLinkResult] = useState(initialLinkResult);
  useEffect(() => {
    if (initialLinkResult) onLinkResultShown?.();
  }, [initialLinkResult, onLinkResultShown]);

  const load = useCallback((signal?: AbortSignal) => {
    fetchMyProfile(signal)
      .then((p) => { setProfile(p); setLoadError(''); })
      .catch((e) => { if (!signal?.aborted) setLoadError(errorText(e)); });
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal);
    fetchSocialProviders().then(setProviders).catch(() => setProviders([]));
    return () => controller.abort();
  }, [load, user.memberId]);

  const changed = (next: MyProfile) => {
    setProfile(next);
    onProfileChanged();
  };

  if (loadError) {
    return (
      <div className="rounded-xl border border-rose-200 bg-rose-50 p-6 text-center text-sm text-rose-800 space-y-3">
        <p>{loadError}</p>
        <button type="button" onClick={() => load()} className={primaryButton}>다시 불러오기</button>
      </div>
    );
  }
  if (!profile) {
    return <p role="status" className="flex items-center gap-2 text-sm text-stone-600"><Loader2 className="w-4 h-4 animate-spin" /> 불러오는 중…</p>;
  }

  const locked = profile.status !== 'ACTIVE';

  return (
    <article className="space-y-6 pb-10">
      <div>
        <h1 className="text-2xl font-black">내 정보</h1>
        <p className="mt-1 text-sm text-stone-600">닉네임·연락처·이메일을 바꾸고, 비밀번호와 소셜 로그인 연결을 관리해요.</p>
      </div>

      {linkResult && (
        <div className="space-y-1">
          <Message ok={linkResult.ok}>{linkResult.text}</Message>
          <button type="button" onClick={() => setLinkResult(null)} className="text-[11px] font-bold text-stone-500 underline">닫기</button>
        </div>
      )}
      {locked && (
        <p className="flex gap-2 rounded-xl border border-amber-300 bg-amber-50 p-3 text-xs font-bold text-amber-900">
          <ShieldAlert className="w-4 h-4 flex-shrink-0" />
          이용이 제한된 계정이에요. 정보를 볼 수만 있고, 기존 예매 조회·티켓 표시·취소만 할 수 있어요.
        </p>
      )}

      <BasicInfoSection profile={profile} locked={locked} onSaved={changed} />
      <EmailSection profile={profile} locked={locked} onSaved={changed} />
      {profile.hasPassword && <PasswordSection locked={locked} />}
      <SocialSection profile={profile} providers={providers} locked={locked} onChanged={setProfile} />
      {profile.role !== 'ROLE_ADMIN' && <PartnerRequestSection memberId={user.memberId} onApplied={onProfileChanged} />}
      <WithdrawSection profile={profile} locked={locked} onWithdrawn={onWithdrawn} />
    </article>
  );
}

function BasicInfoSection({ profile, locked, onSaved }: { profile: MyProfile; locked: boolean; onSaved: (p: MyProfile) => void }) {
  const [nickname, setNickname] = useState(profile.nickname);
  const [phone, setPhone] = useState(formatPhone(profile.phone ?? ''));
  const [marketing, setMarketing] = useState(profile.marketingAgreed);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);
  const [saving, setSaving] = useState(false);

  const save = async (e: React.FormEvent) => {
    e.preventDefault();
    setErrors({});
    setResult(null);
    const errs: FieldErrors = {};
    if (!nickname.trim()) errs.nickname = '닉네임을 입력하세요.';
    // 서버(MyInfoService)와 같은 규칙. 비워 두면 지금 번호를 그대로 둔다
    if (phone && !PHONE_RULE.test(phoneDigits(phone))) errs.phone = PHONE_MESSAGE;
    if (Object.keys(errs).length > 0) {
      setErrors(errs);
      return;
    }
    setSaving(true);
    try {
      const next = await updateMyProfile({
        nickname: nickname.trim(),
        phone: phone ? phoneDigits(phone) : undefined,
        marketingAgreed: marketing,
      });
      onSaved(next);
      setResult({ ok: true, text: '저장했어요.' });
    } catch (err) {
      showError(err, setErrors, setResult);
    } finally {
      setSaving(false);
    }
  };

  const genderText = profile.gender === 'M' ? '남성' : profile.gender === 'F' ? '여성' : '-';
  return (
    <section aria-labelledby="basic-title" className={card}>
      <h2 id="basic-title" className="flex items-center gap-2 text-base font-bold"><UserRound size={18} /> 기본 정보</h2>
      <div>
        <ReadOnly label="아이디" value={profile.loginId ?? '-'} />
        <ReadOnly label="이름" value={profile.name ?? '-'} />
        <ReadOnly label="생년월일 · 성별" value={`${profile.birthDate ?? '-'} · ${genderText}`} />
        <ReadOnly label="가입일" value={profile.createdAt.slice(0, 10)} />
      </div>
      <form onSubmit={save} className="space-y-3" noValidate>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <Field label="닉네임" error={errors.nickname}>
            <input value={nickname} maxLength={30} disabled={locked} onChange={(e) => setNickname(e.target.value)} className={input} />
          </Field>
          <Field label="휴대폰 번호" error={errors.phone}>
            <input value={phone} inputMode="numeric" disabled={locked} placeholder="010-1234-5678"
                   onChange={(e) => setPhone(formatPhone(e.target.value))} className={input} />
          </Field>
        </div>
        <label className="flex items-center gap-2 text-xs font-bold text-stone-700 w-fit cursor-pointer">
          <input type="checkbox" checked={marketing} disabled={locked} onChange={(e) => setMarketing(e.target.checked)}
                 className="w-4 h-4 accent-stone-900" />
          티켓팅 오픈·취소표 알림톡/SMS 받기 (선택)
        </label>
        {result && <Message ok={result.ok}>{result.text}</Message>}
        <button type="submit" disabled={locked || saving} className={primaryButton}>
          {saving && <Loader2 className="w-3.5 h-3.5 animate-spin" />} 저장
        </button>
      </form>
    </section>
  );
}

function EmailSection({ profile, locked, onSaved }: { profile: MyProfile; locked: boolean; onSaved: (p: MyProfile) => void }) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<FieldErrors>({});
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setErrors({});
    setResult(null);
    if (!email.trim()) {
      setErrors({ email: '새 이메일을 입력하세요.' });
      return;
    }
    const formatError = emailError(email);
    if (formatError) {
      setErrors({ email: formatError });
      return;
    }
    if (profile.hasPassword && !password) {
      setErrors({ currentPassword: '현재 비밀번호를 입력하세요.' });
      return;
    }
    setBusy(true);
    try {
      const next = await changeMyEmail(email.trim(), password);
      onSaved(next);
      setEmail('');
      setPassword('');
      setResult({ ok: true, text: `${next.email} 로 인증 메일을 보냈어요. 30분 안에 메일의 링크를 눌러 주세요. 인증 전에는 예매할 수 없어요.` });
    } catch (err) {
      showError(err, setErrors, setResult);
    } finally {
      setBusy(false);
    }
  };

  const resend = async () => {
    setResult(null);
    try {
      setResult({ ok: true, text: await resendVerification() });
    } catch (err) {
      setResult({ ok: false, text: errorText(err) });
    }
  };

  return (
    <section aria-labelledby="email-title" className={card}>
      <h2 id="email-title" className="flex items-center gap-2 text-base font-bold"><Mail size={18} /> 이메일</h2>
      <div className="flex flex-wrap items-center gap-2 text-sm">
        <span className="font-semibold break-all">{profile.email ?? '등록된 이메일이 없어요'}</span>
        {profile.email && (
          <span className={`px-2 py-0.5 rounded-full text-[11px] font-bold ${profile.emailVerified ? 'bg-emerald-100 text-emerald-900' : 'bg-amber-100 text-amber-900'}`}>
            {profile.emailVerified ? '인증 완료' : '인증 전'}
          </span>
        )}
        {profile.email && !profile.emailVerified && !locked && (
          <button type="button" onClick={resend} className="text-xs font-bold text-stone-600 underline">인증 메일 다시 받기</button>
        )}
      </div>
      <form onSubmit={submit} className="space-y-3" noValidate>
        <p className="text-xs text-stone-500">이메일을 바꾸면 새 주소로 인증을 다시 받아야 해요. 인증 전에는 예매와 응모를 할 수 없어요.</p>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <Field label="새 이메일" error={errors.email}>
            <input type="email" value={email} disabled={locked} autoComplete="email" placeholder="example@email.com"
                   onChange={(e) => setEmail(e.target.value)} className={input} />
          </Field>
          {profile.hasPassword && (
            <Field label="현재 비밀번호" error={errors.currentPassword}>
              <input type="password" value={password} disabled={locked} autoComplete="current-password"
                     onChange={(e) => setPassword(e.target.value)} className={input} />
            </Field>
          )}
        </div>
        {result && <Message ok={result.ok}>{result.text}</Message>}
        <button type="submit" disabled={locked || busy} className={primaryButton}>
          {busy && <Loader2 className="w-3.5 h-3.5 animate-spin" />} 이메일 바꾸기
        </button>
      </form>
    </section>
  );
}

function PasswordSection({ locked }: { locked: boolean }) {
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [confirm, setConfirm] = useState('');
  const [errors, setErrors] = useState<FieldErrors>({});
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setResult(null);
    const errs: FieldErrors = {};
    if (!current) errs.currentPassword = '현재 비밀번호를 입력하세요.';
    if (next.length > 64) errs.newPassword = '비밀번호는 8~64자입니다.';
    else if (!isStrongPassword(next)) errs.newPassword = '비밀번호는 8자 이상, 영문·숫자·특수문자 중 2종 이상이어야 합니다.';
    if (next !== confirm) errs.newPasswordConfirm = '새 비밀번호가 서로 다릅니다.';
    setErrors(errs);
    if (Object.keys(errs).length > 0) return;
    setBusy(true);
    try {
      setResult({ ok: true, text: await changeMyPassword(current, next, confirm) });
      setCurrent('');
      setNext('');
      setConfirm('');
    } catch (err) {
      showError(err, setErrors, setResult);
    } finally {
      setBusy(false);
    }
  };

  return (
    <section aria-labelledby="password-title" className={card}>
      <h2 id="password-title" className="flex items-center gap-2 text-base font-bold"><KeyRound size={18} /> 비밀번호 변경</h2>
      <form onSubmit={submit} className="space-y-3" noValidate>
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
          <Field label="현재 비밀번호" error={errors.currentPassword}>
            <input type="password" value={current} disabled={locked} autoComplete="current-password"
                   onChange={(e) => setCurrent(e.target.value)} className={input} />
          </Field>
          <Field label="새 비밀번호" error={errors.newPassword}>
            <input type="password" value={next} disabled={locked} autoComplete="new-password"
                   onChange={(e) => setNext(e.target.value)} className={input} />
          </Field>
          <Field label="새 비밀번호 확인" error={errors.newPasswordConfirm}>
            <input type="password" value={confirm} disabled={locked} autoComplete="new-password"
                   onChange={(e) => setConfirm(e.target.value)} className={input} />
          </Field>
        </div>
        {result && <Message ok={result.ok}>{result.text}</Message>}
        <button type="submit" disabled={locked || busy} className={primaryButton}>
          {busy && <Loader2 className="w-3.5 h-3.5 animate-spin" />} 비밀번호 바꾸기
        </button>
      </form>
    </section>
  );
}

function SocialSection({ profile, providers, locked, onChanged }: {
  profile: MyProfile; providers: SocialProvider[]; locked: boolean; onChanged: (p: MyProfile) => void;
}) {
  const [busy, setBusy] = useState<SocialProvider | null>(null);
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);

  const unlink = async (provider: SocialProvider) => {
    const label = SOCIAL_LABEL[provider.toUpperCase() as LinkedSocial['provider']];
    if (!window.confirm(`${label} 계정 연결을 끊을까요? 끊으면 ${label} 로그인으로 들어올 수 없어요.`)) return;
    setBusy(provider);
    setResult(null);
    try {
      onChanged(await unlinkSocial(provider));
      setResult({ ok: true, text: `${label} 계정 연결을 끊었어요.` });
    } catch (err) {
      setResult({ ok: false, text: errorText(err) });
    } finally {
      setBusy(null);
    }
  };

  return (
    <section aria-labelledby="social-title" className={card}>
      <h2 id="social-title" className="flex items-center gap-2 text-base font-bold"><Link2 size={18} /> 소셜 로그인 연결</h2>
      <p className="text-xs text-stone-500">연결해 두면 아이디·비밀번호 없이 소셜 계정으로 로그인할 수 있어요. 이미 다른 팝콘 계정에 연결된 소셜 계정은 연결할 수 없어요.</p>
      <ul className="divide-y divide-stone-100">
        {PROVIDERS.map((provider) => {
          const code = provider.toUpperCase() as LinkedSocial['provider'];
          const linked = profile.socialAccounts.find((s) => s.provider === code);
          const enabled = providers.includes(provider);
          return (
            <li key={provider} className="flex flex-wrap items-center justify-between gap-2 py-3">
              <div className="min-w-0">
                <p className="text-sm font-bold">{SOCIAL_LABEL[code]}</p>
                <p className="text-[11px] text-stone-500 break-all">
                  {linked
                    ? `연결됨${linked.providerEmail ? ` · ${linked.providerEmail}` : ''} · ${linked.connectedAt.slice(0, 10)}`
                    : enabled ? '연결 안 됨' : '준비 중이에요'}
                </p>
              </div>
              {linked ? (
                <button type="button" disabled={locked || busy !== null} onClick={() => unlink(provider)}
                        className="px-3 py-2 rounded-xl border border-stone-300 text-xs font-bold text-stone-700 hover:border-rose-300 hover:text-rose-700 disabled:opacity-50 inline-flex items-center gap-1">
                  {busy === provider ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Unlink className="w-3.5 h-3.5" />} 연결 끊기
                </button>
              ) : (
                <button type="button" disabled={locked || !enabled} onClick={() => startSocialLink(provider)}
                        className="px-3 py-2 rounded-xl bg-stone-900 text-white text-xs font-bold hover:bg-stone-800 disabled:opacity-40 inline-flex items-center gap-1">
                  <Link2 className="w-3.5 h-3.5" /> 연결하기
                </button>
              )}
            </li>
          );
        })}
      </ul>
      {!profile.hasPassword && (
        <p className="text-[11px] text-stone-500">소셜 계정으로 가입한 회원은 마지막 연결을 끊을 수 없어요 (로그인할 방법이 없어져요).</p>
      )}
      {result && <Message ok={result.ok}>{result.text}</Message>}
    </section>
  );
}

const REQUEST_STATUS: Record<'PENDING' | 'APPROVED' | 'REJECTED', { label: string; tone: string }> = {
  PENDING: { label: '심사 중', tone: 'bg-amber-100 text-amber-900' },
  APPROVED: { label: '승인', tone: 'bg-emerald-100 text-emerald-900' },
  REJECTED: { label: '반려', tone: 'bg-rose-100 text-rose-800' },
};

const typeNames = (types: PartnerType[]) => types.map((t) => PARTNER_TYPE_LABEL[t]).join(', ');

interface PartnerFormState {
  types: PartnerType[];
  organization: string;
  managerName: string;
  contactEmail: string;
  /** 숫자만 */
  contact: string;
  plannedEventName: string;
  expectedDailyVisitors: string;
  introduction: string;
  privacyAgreed: boolean;
}

/** [M-08] 관계자 신청 현황과 신청 양식. 입력 칸은 가입 때 행사 주최사 신청과 같다 */
function PartnerRequestSection({ memberId, onApplied }: { memberId: number; onApplied: () => void }) {
  const [status, setStatus] = useState<MyPartnerStatus | null>(null);
  const [loadError, setLoadError] = useState('');
  const [form, setForm] = useState<PartnerFormState | null>(null);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback((signal?: AbortSignal) => {
    fetchMyPartnerStatus(signal)
      .then((s) => { setStatus(s); setLoadError(''); })
      .catch((e) => { if (!signal?.aborted) setLoadError(errorText(e)); });
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal);
    return () => controller.abort();
  }, [load, memberId]);

  if (loadError) {
    return (
      <section aria-labelledby="partner-title" className={card}>
        <h2 id="partner-title" className="flex items-center gap-2 text-base font-bold"><Briefcase size={18} /> 관계자 신청</h2>
        <Message ok={false}>{loadError}</Message>
        <button type="button" onClick={() => load()} className={primaryButton}>다시 불러오기</button>
      </section>
    );
  }
  if (!status) return null;

  const latest = status.latest;
  const open = () => {
    // 반려된 뒤 다시 신청할 때는 지난 신청 내용을 채워 둔다
    setForm({
      types: [],
      organization: latest?.organization ?? '',
      managerName: latest?.managerName ?? '',
      contactEmail: latest?.contactEmail ?? '',
      contact: latest?.contact ?? '',
      plannedEventName: latest?.plannedEventName ?? '',
      expectedDailyVisitors: latest?.expectedDailyVisitors != null ? String(latest.expectedDailyVisitors) : '',
      introduction: latest?.introduction ?? '',
      privacyAgreed: false,
    });
    setErrors({});
    setResult(null);
  };
  const edit = <K extends keyof PartnerFormState>(key: K, value: PartnerFormState[K]) => {
    setForm((f) => (f ? { ...f, [key]: value } : f));
    setErrors((e) => {
      const { [key]: _removed, ...rest } = e;
      return rest;
    });
  };
  const toggleType = (type: PartnerType, checked: boolean) => {
    if (!form) return;
    edit('types', checked ? [...form.types, type] : form.types.filter((t) => t !== type));
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!form) return;
    setResult(null);
    // 가입 화면(AuthModal)·서버(SignupForm.OrganizerApplication)와 같은 규칙
    const errs: FieldErrors = {};
    if (form.types.length === 0) errs.types = '신청할 관계자 유형을 하나 이상 골라 주세요.';
    if (!form.organization.trim()) errs.organization = '회사명을 입력하세요.';
    if (!form.managerName.trim()) errs.managerName = '담당자명을 입력하세요.';
    if (!form.contactEmail.includes('@')) errs.contactEmail = '답변을 받을 이메일을 입력하세요.';
    if (!/^\d{8,11}$/.test(form.contact)) errs.contact = '연락처를 확인하세요. (예: 010-0000-0000, 02-123-4567)';
    if (!form.introduction.trim()) errs.introduction = '문의 내용을 입력하세요.';
    if (!form.privacyAgreed) errs.privacyAgreed = '개인정보처리방침에 동의해 주세요.';
    setErrors(errs);
    if (Object.keys(errs).length > 0) return;
    const organizer = form.types.includes('ORGANIZER');
    setBusy(true);
    try {
      const next = await applyPartner({
        types: form.types,
        organization: form.organization.trim(),
        managerName: form.managerName.trim(),
        contactEmail: form.contactEmail.trim(),
        contact: form.contact,
        // 팝업 이름·예상 방문자 수는 행사 주최 신청에만 쓴다
        plannedEventName: organizer ? form.plannedEventName.trim() : '',
        expectedDailyVisitors: organizer && form.expectedDailyVisitors ? Number(form.expectedDailyVisitors) : null,
        introduction: form.introduction.trim(),
        privacyAgreed: form.privacyAgreed,
      });
      setStatus(next);
      setForm(null);
      setResult({ ok: true, text: '관계자 신청을 보냈어요. 관리자 승인 후 다시 로그인하면 관계자 센터에서 쓸 수 있어요.' });
      onApplied();
    } catch (err) {
      showError(err, setErrors, setResult);
      load();
    } finally {
      setBusy(false);
    }
  };

  return (
    <section aria-labelledby="partner-title" className={card}>
      <h2 id="partner-title" className="flex items-center gap-2 text-base font-bold"><Briefcase size={18} /> 관계자 신청</h2>
      <p className="text-xs text-stone-500">행사 주최·숙소·판매처 관계자가 되려면 신청해 주세요. 관리자가 승인하면 다시 로그인한 뒤 관계자 센터에서 쓸 수 있어요.</p>

      <div>
        <ReadOnly label="승인받은 유형"
                  value={status.approvedTypes.length > 0
                    ? status.approvedTypes.map((t) => `${PARTNER_TYPE_LABEL[t.partnerType]} (${t.approvedAt.slice(0, 10)})`).join(', ')
                    : '없음'} />
        {latest && (
          <div className="flex justify-between gap-3 border-b border-stone-100 py-2 text-xs">
            <span className="text-stone-500 flex-shrink-0">최근 신청</span>
            <span className="text-right space-x-1.5">
              <span className="font-semibold text-stone-800">{typeNames(latest.types)} · {latest.requestedAt.slice(0, 10)}</span>
              <span className={`px-2 py-0.5 rounded-full text-[11px] font-bold ${REQUEST_STATUS[latest.status].tone}`}>
                {REQUEST_STATUS[latest.status].label}
              </span>
            </span>
          </div>
        )}
      </div>
      {latest?.status === 'REJECTED' && latest.rejectReason && (
        <p className="rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs text-rose-800">
          <strong className="font-bold">반려 사유</strong> {latest.rejectReason}
        </p>
      )}
      {result && <Message ok={result.ok}>{result.text}</Message>}

      {!status.canApply ? (
        status.applyBlockedReason && <p className="text-xs font-bold text-stone-600">{status.applyBlockedReason}</p>
      ) : !form ? (
        <button type="button" onClick={open} className={primaryButton}>
          {latest?.status === 'REJECTED' ? '다시 신청하기' : '관계자 신청하기'}
        </button>
      ) : (
        <form onSubmit={submit} className="space-y-3" noValidate>
          <fieldset className="space-y-1 text-xs">
            <legend className="font-bold text-stone-700">신청할 유형</legend>
            <div className="flex flex-wrap gap-3 pt-1">
              {status.requestableTypes.map((type) => (
                <label key={type} className="flex items-center gap-1.5 font-bold text-stone-700 cursor-pointer">
                  <input type="checkbox" checked={form.types.includes(type)} onChange={(e) => toggleType(type, e.target.checked)}
                         className="w-4 h-4 accent-stone-900" />
                  {PARTNER_TYPE_LABEL[type]}
                </label>
              ))}
            </div>
            {errors.types && <span className="block text-[11px] font-bold text-rose-600">{errors.types}</span>}
          </fieldset>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <Field label="회사명" error={errors.organization}>
              <input value={form.organization} maxLength={100} onChange={(e) => edit('organization', e.target.value)} className={input} />
            </Field>
            <Field label="담당자명" error={errors.managerName}>
              <input value={form.managerName} maxLength={50} onChange={(e) => edit('managerName', e.target.value)} className={input} />
            </Field>
            <Field label="답변 받을 이메일" error={errors.contactEmail}>
              <input type="email" value={form.contactEmail} maxLength={100} autoComplete="email"
                     onChange={(e) => edit('contactEmail', e.target.value)} className={input} />
            </Field>
            <Field label="연락처" error={errors.contact}>
              <input type="tel" value={formatPhone(form.contact)} placeholder="010-0000-0000"
                     onChange={(e) => edit('contact', phoneDigits(e.target.value))} className={input} />
            </Field>
            {form.types.includes('ORGANIZER') && (
              <>
                <Field label="팝업(행사) 이름 (선택)" error={errors.plannedEventName}>
                  <input value={form.plannedEventName} maxLength={100} onChange={(e) => edit('plannedEventName', e.target.value)} className={input} />
                </Field>
                <Field label="일일 예상 방문자 수 (선택)" error={errors.expectedDailyVisitors}>
                  <input inputMode="numeric" value={form.expectedDailyVisitors}
                         onChange={(e) => edit('expectedDailyVisitors', e.target.value.replace(/[^0-9]/g, '').slice(0, 8))}
                         className={input} />
                </Field>
              </>
            )}
          </div>
          <Field label="문의 내용" error={errors.introduction}>
            <textarea value={form.introduction} maxLength={1000} rows={4} onChange={(e) => edit('introduction', e.target.value)}
                      className={input + ' resize-none'} />
          </Field>
          <label className="flex items-center gap-2 text-xs font-bold text-stone-700 w-fit cursor-pointer">
            <input type="checkbox" checked={form.privacyAgreed} onChange={(e) => edit('privacyAgreed', e.target.checked)}
                   className="w-4 h-4 accent-stone-900" />
            [필수] 관계자 신청 정보 개인정보처리방침에 동의합니다.
          </label>
          {errors.privacyAgreed && <span className="block text-[11px] font-bold text-rose-600">{errors.privacyAgreed}</span>}
          <div className="flex flex-wrap gap-2">
            <button type="submit" disabled={busy} className={primaryButton}>
              {busy && <Loader2 className="w-3.5 h-3.5 animate-spin" />} 신청 보내기
            </button>
            <button type="button" onClick={() => { setForm(null); setErrors({}); }}
                    className="px-4 py-2.5 rounded-xl border border-stone-300 bg-white text-xs font-bold text-stone-700">
              그만두기
            </button>
          </div>
        </form>
      )}
    </section>
  );
}

function WithdrawSection({ profile, locked, onWithdrawn }: { profile: MyProfile; locked: boolean; onWithdrawn: (m: string) => void }) {
  const [open, setOpen] = useState(false);
  const [password, setPassword] = useState('');
  const [confirmText, setConfirmText] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (profile.hasPassword ? !password : confirmText.trim() !== WITHDRAW_CONFIRM_TEXT) {
      setError(profile.hasPassword ? '현재 비밀번호를 입력하세요.' : `'${WITHDRAW_CONFIRM_TEXT}'를 정확히 입력하세요.`);
      return;
    }
    if (!window.confirm('정말 탈퇴할까요? 탈퇴하면 되돌릴 수 없어요.')) return;
    setBusy(true);
    try {
      onWithdrawn(await withdrawMe(profile.hasPassword ? password : null, profile.hasPassword ? null : confirmText.trim()));
    } catch (err) {
      setError(errorText(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <section aria-labelledby="withdraw-title" className="rounded-2xl border border-rose-200 bg-rose-50/40 p-4 sm:p-6 space-y-3">
      <h2 id="withdraw-title" className="flex items-center gap-2 text-base font-bold text-rose-900"><ShieldAlert size={18} /> 회원 탈퇴</h2>
      <ul className="list-disc pl-5 text-xs text-stone-600 space-y-1">
        <li>아직 끝나지 않은 공연의 티켓이 있거나 받는 중인 양도가 있으면 탈퇴할 수 없어요. 예매를 취소하거나 공연이 끝난 뒤 탈퇴해 주세요.</li>
        <li>탈퇴하면 아이디·이름·연락처 같은 개인정보는 지워지고, 같은 아이디로 다시 로그인할 수 없어요.</li>
        <li>예매·결제 기록은 법령에 따라 일정 기간 보관돼요.</li>
      </ul>
      {!open ? (
        <button type="button" disabled={locked} onClick={() => setOpen(true)}
                className="px-4 py-2.5 rounded-xl border border-rose-300 bg-white text-xs font-black text-rose-700 hover:bg-rose-50 disabled:opacity-50">
          탈퇴하기
        </button>
      ) : (
        <form onSubmit={submit} className="space-y-3" noValidate>
          {profile.hasPassword ? (
            <Field label="현재 비밀번호">
              <input type="password" value={password} autoComplete="current-password"
                     onChange={(e) => setPassword(e.target.value)} className={input} />
            </Field>
          ) : (
            <Field label={`확인을 위해 '${WITHDRAW_CONFIRM_TEXT}'를 입력하세요`}>
              <input value={confirmText} onChange={(e) => setConfirmText(e.target.value)} className={input} />
            </Field>
          )}
          {error && <Message ok={false}>{error}</Message>}
          <div className="flex flex-wrap gap-2">
            <button type="submit" disabled={busy}
                    className="px-4 py-2.5 rounded-xl bg-rose-600 hover:bg-rose-700 disabled:opacity-50 text-white text-xs font-black inline-flex items-center gap-1.5">
              {busy && <Loader2 className="w-3.5 h-3.5 animate-spin" />} 탈퇴 확인
            </button>
            <button type="button" onClick={() => { setOpen(false); setError(null); }}
                    className="px-4 py-2.5 rounded-xl border border-stone-300 bg-white text-xs font-bold text-stone-700">
              그만두기
            </button>
          </div>
        </form>
      )}
    </section>
  );
}
