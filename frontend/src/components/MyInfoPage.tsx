import React, { useCallback, useEffect, useState } from 'react';
import { AlertCircle, CheckCircle2, KeyRound, Link2, Loader2, Mail, ShieldAlert, Unlink, UserRound } from 'lucide-react';
import { ApiError } from '../api/http';
import { fetchSocialProviders, resendVerification, type SocialProvider } from '../api/auth';
import {
  changeMyEmail, changeMyPassword, fetchMyProfile, SOCIAL_LABEL, startSocialLink, unlinkSocial, updateMyProfile,
  withdrawMe, type LinkedSocial, type MyProfile,
} from '../api/account';
import { formatPhone, phoneDigits } from '../utils/phone';
import { isStrongPassword } from './AccountRecovery';
import type { CurrentUser } from '../types';

/**
 * [M-05] 내 정보 (화면 05 /my/profile): 닉네임·휴대폰·이메일 변경, 비밀번호 변경, 탈퇴.
 * [M-09] 소셜 계정 연결·해제. 연결은 소셜 동의 화면에 다녀오며, 로그인 상태는 바뀌지 않는다.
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

/** 소셜 연결에서 돌아온 결과 (?socialLinked= / ?socialLinkError=). 앱이 곧 주소를 바꾸므로 처음에 읽어 둔다 */
const INITIAL_LINK_RESULT: { ok: boolean; text: string } | null = (() => {
  try {
    const params = new URLSearchParams(window.location.search);
    const linked = params.get('socialLinked');
    const failed = params.get('socialLinkError');
    if (linked) {
      const label = SOCIAL_LABEL[linked as LinkedSocial['provider']] ?? linked;
      return { ok: true, text: `${label} 계정을 연결했어요. 이제 ${label} 로그인으로도 들어올 수 있어요.` };
    }
    if (failed) return { ok: false, text: failed };
  } catch {
    // 주소를 못 읽으면 안내 없이 연다
  }
  return null;
})();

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

export function MyInfoPage({ user, onProfileChanged, onWithdrawn }: {
  user: CurrentUser;
  /** 닉네임·이메일이 바뀌면 헤더의 로그인 정보도 다시 읽는다 */
  onProfileChanged: () => void;
  onWithdrawn: (message: string) => void;
}) {
  const [profile, setProfile] = useState<MyProfile | null>(null);
  const [loadError, setLoadError] = useState('');
  const [providers, setProviders] = useState<SocialProvider[]>([]);
  const [linkResult, setLinkResult] = useState(INITIAL_LINK_RESULT);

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
    if (!nickname.trim()) {
      setErrors({ nickname: '닉네임을 입력하세요.' });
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
      setErrors(fieldErrorsOf(err));
      setResult({ ok: false, text: errorText(err) });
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
      setErrors(fieldErrorsOf(err));
      setResult({ ok: false, text: errorText(err) });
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
    if (!isStrongPassword(next)) errs.newPassword = '비밀번호는 8자 이상, 영문·숫자·특수문자 중 2종 이상이어야 합니다.';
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
      setErrors(fieldErrorsOf(err));
      setResult({ ok: false, text: errorText(err) });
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
