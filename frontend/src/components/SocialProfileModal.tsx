import React, { useState } from 'react';
import { AlertCircle, Check, LogOut, UserCheck } from 'lucide-react';
import { PopcornLogo } from './PopcornLogo';
import { CurrentUser } from '../types';
import { ApiError } from '../api/http';
import { completeSocialProfile } from '../api/auth';
import { formatPhone, phoneDigits } from '../utils/phone';
import { TERMS, toBirthDate } from './AuthModal';

/**
 * [M-09] 소셜 가입 회원의 추가 정보 입력.
 * 소셜 로그인으로는 받을 수 없는 항목(약관 동의, 이름, 휴대폰, 생년월일, 성별, 이메일)을
 * 일반 가입(M-01)과 같은 규칙으로 받는다. 입력을 마치기 전에는 닫을 수 없고, 로그아웃만 할 수 있다.
 * 소셜 서비스가 인증한 이메일은 바꿀 수 없게 보여 주기만 한다.
 */
interface SocialProfileModalProps {
  user: CurrentUser;
  onDone: (user: CurrentUser) => void;
  onLogout: () => void;
}

type TermKey = (typeof TERMS)[number]['key'];
type FieldErrors = Record<string, string | undefined>;

export const SocialProfileModal: React.FC<SocialProfileModalProps> = ({ user, onDone, onLogout }) => {
  const emailLocked = Boolean(user.emailVerified && user.email);
  const [name, setName] = useState(user.name ?? '');
  const [nickname, setNickname] = useState(user.nickname ?? '');
  const [email, setEmail] = useState(user.email ?? '');
  const [phone, setPhone] = useState('');
  const [birth, setBirth] = useState('');
  const [gender, setGender] = useState<'M' | 'F' | ''>('');
  const [terms, setTerms] = useState<Record<TermKey, boolean>>({
    agreeAge: false, agreeTerms: false, agreePrivacy: false, agreeIdentity: false, agreeMarketing: false,
  });
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const allAgreed = TERMS.every((t) => terms[t.key]);
  const toggleAll = () => {
    const next = !allAgreed;
    setTerms({ agreeAge: next, agreeTerms: next, agreePrivacy: next, agreeIdentity: next, agreeMarketing: next });
  };

  /** 서버에 보내기 전 화면에서 먼저 확인 (서버도 같은 규칙으로 다시 검사) */
  const validate = (birthDate: string | null): FieldErrors => {
    const errs: FieldErrors = {};
    if (!name.trim()) errs.name = '이름을 입력하세요.';
    if (!nickname.trim()) errs.nickname = '닉네임을 입력하세요.';
    if (!emailLocked && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) errs.email = '이메일을 정확히 입력하세요.';
    if (!/^01[016789][0-9]{7,8}$/.test(phoneDigits(phone))) errs.phone = '휴대폰 번호를 정확히 입력하세요. (예: 010-1234-5678)';
    if (!birthDate) errs.birthDate = '생년월일 6자리를 정확히 입력하세요. (예: 000101)';
    if (!gender) errs.gender = '성별을 선택하세요.';
    if (TERMS.some((t) => t.required && !terms[t.key])) errs.terms = '필수 약관에 모두 동의해 주세요.';
    return errs;
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);
    const birthDate = toBirthDate(birth);
    const errs = validate(birthDate);
    setFieldErrors(errs);
    if (Object.values(errs).some(Boolean)) return;

    setSubmitting(true);
    try {
      const updated = await completeSocialProfile({
        name: name.trim(),
        nickname: nickname.trim(),
        email: email.trim(),
        phone: phoneDigits(phone),
        birthDate,
        gender,
        ...terms,
      });
      onDone(updated);
    } catch (err) {
      if (err instanceof ApiError && err.body && typeof err.body === 'object' && 'fieldErrors' in err.body) {
        setFieldErrors((err.body as { fieldErrors: FieldErrors }).fieldErrors);
      }
      setFormError(err instanceof Error ? err.message : '저장하지 못했어요. 다시 시도해 주세요.');
    } finally {
      setSubmitting(false);
    }
  };

  const input =
    'w-full bg-stone-50 border border-stone-300 rounded-xl px-3.5 py-2.5 text-xs font-medium focus:ring-2 focus:ring-amber-400 focus:bg-white outline-none text-stone-900 transition-all';
  const locked =
    'w-full bg-stone-100 border border-stone-200 rounded-xl px-3.5 py-2.5 text-xs text-stone-500 cursor-not-allowed outline-none';
  const label = 'text-[11px] font-black text-stone-700 block mb-1';
  const required = <span className="text-rose-500 ml-0.5">*</span>;
  const errorText = (key: string) =>
    fieldErrors[key] ? <p className="mt-1 text-[11px] font-bold text-rose-600">{fieldErrors[key]}</p> : null;

  return (
    <div className="fixed inset-0 z-[60] bg-stone-950/70 backdrop-blur-md flex items-center justify-center p-3 sm:p-4 overflow-y-auto">
      <div className="bg-white border-2 border-stone-900 rounded-3xl max-w-lg w-full overflow-hidden my-6 max-h-[92vh] flex flex-col">
        <div className="px-6 py-4 border-b-2 border-stone-900 bg-stone-50 flex items-center justify-between flex-shrink-0">
          <div className="flex items-center gap-2">
            <PopcornLogo size="sm" />
            <span className="px-2 py-0.5 rounded-md bg-stone-900 text-amber-300 font-mono text-[10px] font-black">
              WELCOME
            </span>
          </div>
          <button
            type="button"
            onClick={onLogout}
            className="flex items-center gap-1 px-2.5 py-1.5 rounded-xl text-[11px] font-bold text-stone-500 hover:bg-stone-200 hover:text-stone-900"
          >
            <LogOut className="w-3.5 h-3.5" /> 로그아웃
          </button>
        </div>

        <form onSubmit={handleSubmit} className="p-6 overflow-y-auto space-y-4" noValidate>
          <div className="space-y-1.5">
            <h2 className="text-2xl font-black text-stone-950 tracking-tight flex items-center gap-2">
              <UserCheck className="w-6 h-6 text-amber-500" /> 추가 정보 입력
            </h2>
            <p className="text-xs text-stone-600 font-medium">
              SNS 계정으로 가입했어요. 예매와 모바일 티켓에 필요한 정보를 입력하고 약관에 동의하면 가입이 끝나요.
            </p>
            <p className="text-[11px] text-stone-500 font-medium">
              아이디: <span className="font-mono font-bold text-stone-700">{user.loginId}</span> (자동으로 만들었어요)
            </p>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={label}>이름{required}</label>
              <input className={input} value={name} maxLength={50} onChange={(e) => setName(e.target.value)} />
              {errorText('name')}
            </div>
            <div>
              <label className={label}>닉네임{required}</label>
              <input className={input} value={nickname} maxLength={30} onChange={(e) => setNickname(e.target.value)} />
              {errorText('nickname')}
            </div>
          </div>

          <div>
            <label className={label}>이메일{required}</label>
            {emailLocked ? (
              <>
                <input className={locked} value={email} disabled />
                <p className="mt-1 text-[11px] text-emerald-700 font-bold">SNS에서 인증된 이메일이에요.</p>
              </>
            ) : (
              <>
                <input
                  className={input}
                  type="email"
                  value={email}
                  maxLength={100}
                  placeholder="you@example.com"
                  onChange={(e) => setEmail(e.target.value)}
                />
                <p className="mt-1 text-[11px] text-stone-500 font-medium">
                  저장하면 이 주소로 인증 메일을 보내요. 인증을 마쳐야 예매할 수 있어요.
                </p>
              </>
            )}
            {errorText('email')}
          </div>

          <div>
            <label className={label}>휴대폰 번호{required}</label>
            <input
              className={input}
              inputMode="numeric"
              value={formatPhone(phone)}
              placeholder="010-1234-5678"
              onChange={(e) => setPhone(phoneDigits(e.target.value))}
            />
            {errorText('phone')}
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={label}>생년월일 (6자리){required}</label>
              <input
                className={input}
                inputMode="numeric"
                maxLength={6}
                value={birth}
                placeholder="000101"
                onChange={(e) => setBirth(e.target.value.replace(/[^0-9]/g, '').slice(0, 6))}
              />
              {errorText('birthDate')}
            </div>
            <div>
              <label className={label}>성별{required}</label>
              <div className="grid grid-cols-2 gap-2">
                {(['M', 'F'] as const).map((g) => (
                  <button
                    key={g}
                    type="button"
                    onClick={() => setGender(g)}
                    className={`py-2.5 rounded-xl text-xs font-black border ${
                      gender === g ? 'bg-stone-900 text-amber-300 border-stone-900' : 'bg-stone-50 text-stone-600 border-stone-300'
                    }`}
                  >
                    {g === 'M' ? '남' : '여'}
                  </button>
                ))}
              </div>
              {errorText('gender')}
            </div>
          </div>

          <div className="rounded-2xl border-2 border-stone-200 p-3.5 space-y-2">
            <button type="button" onClick={toggleAll} className="w-full flex items-center gap-2 text-xs font-black text-stone-900">
              <span className={`w-4 h-4 rounded flex items-center justify-center border ${allAgreed ? 'bg-amber-400 border-amber-500' : 'border-stone-400'}`}>
                {allAgreed && <Check className="w-3 h-3" />}
              </span>
              약관 전체 동의
            </button>
            <div className="h-px bg-stone-200" />
            {TERMS.map((t) => (
              <label key={t.key} className="flex items-center gap-2 text-[11.5px] font-medium text-stone-700 cursor-pointer">
                <input
                  type="checkbox"
                  className="accent-amber-500"
                  checked={terms[t.key]}
                  onChange={(e) => setTerms((prev) => ({ ...prev, [t.key]: e.target.checked }))}
                />
                <span>
                  {t.required ? <span className="text-rose-500 font-bold">[필수]</span> : <span className="text-stone-400 font-bold">[선택]</span>}{' '}
                  {t.label}
                </span>
              </label>
            ))}
            {errorText('terms')}
            {['agreeAge', 'agreeTerms', 'agreePrivacy', 'agreeIdentity'].map((k) => (
              <React.Fragment key={k}>{errorText(k)}</React.Fragment>
            ))}
          </div>

          {formError && (
            <div className="flex items-start gap-2 p-3 rounded-xl bg-rose-50 border border-rose-200 text-xs font-bold text-rose-700">
              <AlertCircle className="w-4 h-4 flex-shrink-0 mt-0.5" />
              <span>{formError}</span>
            </div>
          )}

          <button
            type="submit"
            disabled={submitting}
            className="w-full py-3 rounded-2xl bg-stone-900 text-amber-300 font-black text-sm hover:bg-stone-800 disabled:opacity-50"
          >
            {submitting ? '저장하는 중...' : '입력 완료하고 시작하기'}
          </button>
        </form>
      </div>
    </div>
  );
};
