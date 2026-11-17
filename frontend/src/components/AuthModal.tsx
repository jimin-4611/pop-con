import React, { useEffect, useState } from 'react';
import {
  X, Check, Mail, Lock, User, Phone, Building2, ShieldCheck, Eye, EyeOff,
  AlertCircle, CheckCircle2, Gift, ArrowRight, MailCheck, IdCard,
} from 'lucide-react';
import { PopcornLogo } from './PopcornLogo';
import { CurrentUser } from '../types';
import { ApiError } from '../api/http';
import { isEmailAvailable, isLoginIdAvailable, login, signup } from '../api/auth';

/**
 * [M-01] 회원가입, [M-02] 로그인 모달. 서버 /api/auth 를 호출한다.
 *
 * 실제로 저장하는 항목: 아이디, 비밀번호, 이름, 닉네임, 이메일 (member 테이블).
 * 원래 화면에 있던 나머지 항목은 자리와 모양을 그대로 두되 비활성화했다 (입력·선택 불가, "준비 중" 표시).
 *  - 소셜 로그인: M-09 확장 기능, member_social 테이블 미사용
 *  - 회원 유형(행사 주최사): 가입 후 관계자 신청(M-08 → A-03)으로 바뀐다
 *  - 휴대폰 본인인증: 범위 밖 (AGENTS.md 12장, 이메일 인증만)
 *  - 생년월일·성별, 약관 동의, 포인트: 저장할 컬럼·기능 없음
 *  TODO(확인 필요): 약관 동의를 실제로 받으려면 저장 컬럼(동의 시각 등)이 필요하다. 스키마 담당자와 논의.
 */
export interface AuthModalProps {
  isOpen: boolean;
  onClose: () => void;
  onLoginSuccess: (user: CurrentUser) => void;
  initialTab?: 'login' | 'signup';
}

type FieldErrors = Partial<Record<'loginId' | 'password' | 'passwordConfirm' | 'name' | 'nickname' | 'email', string>>;

const LOGIN_ID_RULE = /^[A-Za-z0-9]{4,20}$/;

/** 비활성 항목 옆에 붙는 표시 */
const Soon: React.FC<{ text?: string }> = ({ text = '준비 중' }) => (
  <span className="ml-1 px-1.5 py-0.5 rounded-md bg-stone-200 text-stone-500 text-[9.5px] font-black align-middle">
    {text}
  </span>
);

const disabledInput =
  'w-full bg-stone-100 border border-stone-200 rounded-xl px-3.5 py-2.5 text-xs text-stone-400 cursor-not-allowed outline-none';

export const AuthModal: React.FC<AuthModalProps> = ({ isOpen, onClose, onLoginSuccess, initialTab = 'signup' }) => {
  const [tab, setTab] = useState<'login' | 'signup'>(initialTab);
  const [loginId, setLoginId] = useState('');
  const [password, setPassword] = useState('');
  const [passwordConfirm, setPasswordConfirm] = useState('');
  const [name, setName] = useState('');
  const [nickname, setNickname] = useState('');
  const [email, setEmail] = useState('');
  const [showPassword, setShowPassword] = useState(false);

  const [loginIdChecked, setLoginIdChecked] = useState<boolean | null>(null);
  const [emailChecked, setEmailChecked] = useState<boolean | null>(null);
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (isOpen) {
      setTab(initialTab);
      setFormError(null);
      setFieldErrors({});
    }
  }, [isOpen, initialTab]);

  if (!isOpen) return null;

  const switchTab = (next: 'login' | 'signup') => {
    setTab(next);
    setFormError(null);
    setFieldErrors({});
  };

  const checkLoginId = async () => {
    if (!LOGIN_ID_RULE.test(loginId)) {
      setFieldErrors((f) => ({ ...f, loginId: '아이디는 영문·숫자 4~20자입니다.' }));
      return;
    }
    try {
      const ok = await isLoginIdAvailable(loginId);
      setLoginIdChecked(ok);
      setFieldErrors((f) => ({ ...f, loginId: ok ? undefined : '이미 사용 중인 아이디입니다.' }));
    } catch (e) {
      setFormError(e instanceof Error ? e.message : '확인하지 못했어요.');
    }
  };

  const checkEmail = async () => {
    if (!email.includes('@')) {
      setFieldErrors((f) => ({ ...f, email: '이메일 형식이 아닙니다.' }));
      return;
    }
    try {
      const ok = await isEmailAvailable(email);
      setEmailChecked(ok);
      setFieldErrors((f) => ({ ...f, email: ok ? undefined : '이미 가입된 이메일입니다.' }));
    } catch (e) {
      setFormError(e instanceof Error ? e.message : '확인하지 못했어요.');
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);
    setFieldErrors({});
    setSubmitting(true);
    try {
      if (tab === 'login') {
        const user = await login(loginId.trim(), password);
        setPassword('');
        onLoginSuccess(user);
        onClose();
      } else {
        const result = await signup({ loginId: loginId.trim(), password, passwordConfirm, name, nickname, email });
        setNotice(result.message);
        setPassword('');
        setPasswordConfirm('');
        setTab('login');
      }
    } catch (err) {
      if (err instanceof ApiError && err.body && typeof err.body === 'object' && 'fieldErrors' in err.body) {
        setFieldErrors((err.body as { fieldErrors: FieldErrors }).fieldErrors);
      }
      setFormError(err instanceof Error ? err.message : '요청을 처리하지 못했어요.');
    } finally {
      setSubmitting(false);
    }
  };

  // 비밀번호 규칙 (M-01): 8자 이상, 영문·숫자·특수문자 중 2종 이상
  const kinds = [/[A-Za-z]/, /[0-9]/, /[^A-Za-z0-9]/].filter((r) => r.test(password)).length;
  const strength =
    !password ? { level: 0, text: '', color: 'bg-stone-200' }
    : password.length < 8 || kinds < 2 ? { level: 1, text: '8자 이상, 영문·숫자·특수문자 중 2종 이상', color: 'bg-red-500' }
    : kinds === 2 ? { level: 2, text: '사용 가능 (특수문자 포함 권장)', color: 'bg-amber-500' }
    : { level: 3, text: '안전', color: 'bg-emerald-500' };
  const isPasswordMatch = Boolean(password && passwordConfirm && password === passwordConfirm);
  const isPasswordMismatch = Boolean(passwordConfirm && password !== passwordConfirm);

  const inputClass =
    'w-full bg-stone-50 border border-stone-300 rounded-xl px-3.5 py-2.5 pl-9 text-xs font-medium focus:ring-2 focus:ring-amber-400 focus:bg-white outline-none text-stone-900 transition-all';
  const errorText = (key: keyof FieldErrors) =>
    fieldErrors[key] ? <p className="text-[11px] font-bold text-rose-600">{fieldErrors[key]}</p> : null;

  const socialButtons = [
    { key: 'kakao', label: '카카오로 시작', cls: 'bg-[#fee500] text-[#191919]' },
    { key: 'naver', label: '네이버로 시작', cls: 'bg-[#03c75a] text-white' },
    { key: 'apple', label: 'Apple', cls: 'bg-stone-900 text-white' },
    { key: 'google', label: 'Google', cls: 'bg-stone-100 text-stone-800 border border-stone-300' },
  ];

  return (
    <div className="fixed inset-0 z-50 bg-stone-950/70 backdrop-blur-md flex items-center justify-center p-3 sm:p-4 overflow-y-auto">
      <div className="bg-white border-2 border-stone-900 rounded-3xl max-w-lg w-full overflow-hidden my-6 relative max-h-[92vh] flex flex-col">
        {/* 1. Modal Header Bar */}
        <div className="px-6 py-4 border-b-2 border-stone-900 bg-stone-50 flex items-center justify-between flex-shrink-0">
          <div className="flex items-center gap-2">
            <PopcornLogo size="sm" />
            <span className="px-2 py-0.5 rounded-md bg-stone-900 text-amber-300 font-mono text-[10px] font-black">
              {tab === 'signup' ? 'SIGN UP' : 'LOGIN'}
            </span>
          </div>
          <button onClick={onClose} className="p-1.5 rounded-xl hover:bg-stone-200 text-stone-600 hover:text-stone-950 transition-colors" title="닫기">
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* 2. Scrollable Body Content */}
        <div className="p-6 overflow-y-auto space-y-5">
          <div className="space-y-1.5">
            <h2 className="text-2xl font-black text-stone-950 tracking-tight">{tab === 'signup' ? '회원가입' : '로그인'}</h2>
            <p className="text-xs text-stone-600 font-medium">
              {tab === 'signup'
                ? '가입 후 이메일 인증을 마치면 예매와 추첨 응모를 할 수 있어요.'
                : '문화 행사 통합 예매와 실시간 동행 플랫폼으로 로그인합니다.'}
            </p>

            {/* 신규 가입 혜택 배너 (포인트 기능이 없어 비활성) */}
            {tab === 'signup' && (
              <div className="mt-2.5 p-3 rounded-2xl bg-stone-100 border-2 border-stone-200 flex items-center gap-2.5 text-xs text-stone-400 font-bold" aria-disabled="true">
                <Gift className="w-4 h-4 flex-shrink-0" />
                <span>
                  가입 즉시 3,000P 적립 + 티켓팅 예매수수료 0원 쿠폰 증정
                  <Soon />
                </span>
              </div>
            )}
          </div>

          {/* 3. Tab Switcher */}
          <div className="grid grid-cols-2 p-1 bg-stone-100 rounded-2xl text-xs font-black border border-stone-200">
            {(['signup', 'login'] as const).map((t) => (
              <button
                key={t}
                type="button"
                onClick={() => switchTab(t)}
                className={`py-2 rounded-xl transition-all ${tab === t ? 'bg-stone-900 text-amber-300' : 'text-stone-600 hover:text-stone-950'}`}
              >
                {t === 'signup' ? '회원가입 (신규 가입)' : '로그인 (기존 회원)'}
              </button>
            ))}
          </div>

          {/* 4. SNS 간편 가입 버튼 (M-09 확장, 비활성) */}
          <div className="space-y-2">
            <span className="text-[11px] font-bold text-stone-500 block">
              {tab === 'signup' ? 'SNS 계정으로 1초 만에 가입' : 'SNS 계정으로 간편 로그인'}
              <Soon />
            </span>
            <div className="grid grid-cols-2 gap-2">
              {socialButtons.map((b) => (
                <button
                  key={b.key}
                  type="button"
                  disabled
                  title="소셜 로그인은 준비 중이에요"
                  className={`py-2.5 px-3 rounded-xl font-black text-xs flex items-center justify-center gap-1.5 opacity-40 cursor-not-allowed ${b.cls}`}
                >
                  {b.label}
                </button>
              ))}
            </div>
          </div>

          {/* Divider */}
          <div className="flex items-center gap-3">
            <div className="flex-1 h-px bg-stone-200" />
            <span className="text-[11px] font-bold text-stone-400">
              {tab === 'signup' ? '또는 직접 정보 입력 가입' : '또는 아이디 로그인'}
            </span>
            <div className="flex-1 h-px bg-stone-200" />
          </div>

          {notice && (
            <div className="p-3 rounded-2xl bg-emerald-50 border-2 border-emerald-300 flex gap-2 text-xs text-emerald-900 font-bold">
              <MailCheck className="w-4 h-4 flex-shrink-0 mt-0.5" />
              <span>{notice}</span>
            </div>
          )}
          {formError && (
            <div className="p-3 rounded-2xl bg-rose-50 border-2 border-rose-300 flex gap-2 text-xs text-rose-800 font-bold">
              <AlertCircle className="w-4 h-4 flex-shrink-0 mt-0.5" />
              <span>{formError}</span>
            </div>
          )}

          {/* 5. Main Form */}
          <form onSubmit={handleSubmit} className="space-y-3.5" noValidate>
            {/* 회원 유형 선택 (일반 관람객 고정, 주최사는 가입 후 관계자 신청) */}
            {tab === 'signup' && (
              <div className="space-y-1.5">
                <label className="text-[11px] font-bold text-stone-600 block">가입 회원 유형</label>
                <div className="grid grid-cols-2 gap-2">
                  <button
                    type="button"
                    disabled
                    className="p-3 rounded-xl border-2 border-amber-400 bg-amber-50 text-amber-950 text-xs font-bold flex items-center justify-center gap-2 cursor-default"
                  >
                    <User className="w-4 h-4 text-amber-600" />
                    <div className="text-left">
                      <p className="font-black text-xs">일반 관람객</p>
                      <p className="text-[10px] text-stone-500">예매 &amp; 동행 모임</p>
                    </div>
                  </button>
                  <button
                    type="button"
                    disabled
                    title="행사 주최사는 가입 후 관계자 신청으로 전환할 수 있어요"
                    className="p-3 rounded-xl border-2 border-stone-200 bg-stone-100 text-stone-400 text-xs font-bold flex items-center justify-center gap-2 cursor-not-allowed"
                  >
                    <Building2 className="w-4 h-4" />
                    <div className="text-left">
                      <p className="font-black text-xs">행사 주최사</p>
                      <p className="text-[10px]">가입 후 관계자 신청</p>
                    </div>
                  </button>
                </div>
              </div>
            )}

            {/* 아이디 */}
            <div className="space-y-1">
              <div className="flex items-center justify-between text-[11px]">
                <label className="font-bold text-stone-700">
                  아이디<span className="text-rose-500 ml-0.5">*</span>
                </label>
                {tab === 'signup' && loginIdChecked && (
                  <span className="text-emerald-600 font-bold flex items-center gap-0.5 text-[10.5px]">
                    <CheckCircle2 className="w-3 h-3" /> 확인완료
                  </span>
                )}
              </div>
              <div className="flex gap-2">
                <div className="relative flex-1">
                  <input
                    type="text"
                    value={loginId}
                    onChange={(e) => {
                      setLoginId(e.target.value);
                      setLoginIdChecked(null);
                    }}
                    autoComplete="username"
                    maxLength={20}
                    placeholder={tab === 'signup' ? '영문·숫자 4~20자' : '아이디'}
                    className={inputClass}
                  />
                  <User className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                </div>
                {tab === 'signup' && (
                  <button
                    type="button"
                    onClick={checkLoginId}
                    className="px-3 py-2.5 rounded-xl bg-stone-100 hover:bg-stone-200 text-stone-700 font-bold text-xs flex-shrink-0 border border-stone-300"
                  >
                    중복확인
                  </button>
                )}
              </div>
              {errorText('loginId')}
            </div>

            {/* 이름 · 닉네임 */}
            {tab === 'signup' && (
              <div className="grid grid-cols-2 gap-2">
                <div className="space-y-1">
                  <label className="text-[11px] font-bold text-stone-700">
                    이름<span className="text-rose-500 ml-0.5">*</span>
                  </label>
                  <div className="relative">
                    <input type="text" value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" maxLength={50} placeholder="예: 홍길동" className={inputClass} />
                    <IdCard className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                  </div>
                  {errorText('name')}
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] font-bold text-stone-700">
                    닉네임<span className="text-rose-500 ml-0.5">*</span>
                  </label>
                  <div className="relative">
                    <input type="text" value={nickname} onChange={(e) => setNickname(e.target.value)} maxLength={30} placeholder="리뷰·결산에 표시" className={inputClass} />
                    <User className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                  </div>
                  {errorText('nickname')}
                </div>
              </div>
            )}

            {/* 휴대폰 번호 & 본인인증 (범위 밖, 비활성) */}
            {tab === 'signup' && (
              <div className="space-y-1">
                <label className="text-[11px] font-bold text-stone-400">
                  휴대폰 번호 (모바일 티켓팅 본인확인용)
                  <Soon />
                </label>
                <div className="flex gap-2">
                  <div className="relative flex-1">
                    <input type="tel" disabled placeholder="휴대폰 본인인증은 준비 중이에요" className={disabledInput + ' pl-9'} />
                    <Phone className="w-4 h-4 absolute left-3 top-2.5 text-stone-300" />
                  </div>
                  <button type="button" disabled className="px-3 py-2.5 rounded-xl bg-stone-200 text-stone-400 font-bold text-xs flex-shrink-0 cursor-not-allowed">
                    인증요청
                  </button>
                </div>
              </div>
            )}

            {/* 이메일 */}
            {tab === 'signup' && (
              <div className="space-y-1">
                <div className="flex items-center justify-between text-[11px]">
                  <label className="font-bold text-stone-700">
                    이메일 주소 (인증 메일을 받을 주소)<span className="text-rose-500 ml-0.5">*</span>
                  </label>
                  {emailChecked && (
                    <span className="text-emerald-600 font-bold flex items-center gap-0.5 text-[10.5px]">
                      <CheckCircle2 className="w-3 h-3" /> 확인완료
                    </span>
                  )}
                </div>
                <div className="flex gap-2">
                  <div className="relative flex-1">
                    <input
                      type="email"
                      value={email}
                      onChange={(e) => {
                        setEmail(e.target.value);
                        setEmailChecked(null);
                      }}
                      autoComplete="email"
                      maxLength={100}
                      placeholder="user@example.com"
                      className={inputClass}
                    />
                    <Mail className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                  </div>
                  <button
                    type="button"
                    onClick={checkEmail}
                    className="px-3 py-2.5 rounded-xl bg-stone-100 hover:bg-stone-200 text-stone-700 font-bold text-xs flex-shrink-0 border border-stone-300"
                  >
                    중복확인
                  </button>
                </div>
                {errorText('email')}
              </div>
            )}

            {/* 비밀번호 */}
            <div className="space-y-1">
              <div className="flex items-center justify-between text-[11px]">
                <label className="font-bold text-stone-700">
                  비밀번호<span className="text-rose-500 ml-0.5">*</span>
                </label>
                {tab === 'signup' && password && (
                  <span className={`text-[10px] font-bold ${strength.level === 3 ? 'text-emerald-600' : strength.level === 2 ? 'text-amber-600' : 'text-red-500'}`}>
                    보안: {strength.text}
                  </span>
                )}
              </div>
              <div className="relative">
                <input
                  type={showPassword ? 'text' : 'password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  autoComplete={tab === 'signup' ? 'new-password' : 'current-password'}
                  maxLength={64}
                  placeholder={tab === 'signup' ? '8자 이상 영문, 숫자, 특수문자 조합' : '비밀번호'}
                  className={inputClass + ' pr-9 font-mono'}
                />
                <Lock className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                <button
                  type="button"
                  onClick={() => setShowPassword(!showPassword)}
                  className="absolute right-3 top-2.5 text-stone-400 hover:text-stone-700"
                  title={showPassword ? '숨기기' : '보기'}
                >
                  {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                </button>
              </div>
              {tab === 'signup' && password && (
                <div className="grid grid-cols-3 gap-1 pt-1">
                  {[1, 2, 3].map((lv) => (
                    <div key={lv} className={`h-1 rounded-full ${strength.level >= lv ? strength.color : 'bg-stone-200'}`} />
                  ))}
                </div>
              )}
              {errorText('password')}
            </div>

            {/* 비밀번호 확인 */}
            {tab === 'signup' && (
              <div className="space-y-1">
                <div className="flex items-center justify-between text-[11px]">
                  <label className="font-bold text-stone-700">
                    비밀번호 확인<span className="text-rose-500 ml-0.5">*</span>
                  </label>
                  {isPasswordMatch && (
                    <span className="text-emerald-600 font-bold flex items-center gap-0.5 text-[10.5px]">
                      <Check className="w-3 h-3" /> 일치합니다
                    </span>
                  )}
                  {isPasswordMismatch && <span className="text-red-500 font-bold text-[10.5px]">일치하지 않습니다</span>}
                </div>
                <div className="relative">
                  <input
                    type={showPassword ? 'text' : 'password'}
                    value={passwordConfirm}
                    onChange={(e) => setPasswordConfirm(e.target.value)}
                    autoComplete="new-password"
                    maxLength={64}
                    placeholder="비밀번호를 한 번 더 입력하세요"
                    className={`${inputClass} font-mono ${
                      isPasswordMismatch ? 'border-red-400 focus:ring-red-300' : isPasswordMatch ? 'border-emerald-400 focus:ring-emerald-300' : ''
                    }`}
                  />
                  <ShieldCheck className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                </div>
                {errorText('passwordConfirm')}
              </div>
            )}

            {/* 생년월일 & 성별 (저장 컬럼 없음, 비활성) */}
            {tab === 'signup' && (
              <div className="grid grid-cols-2 gap-2 text-[11px]">
                <div className="space-y-1">
                  <label className="font-bold text-stone-400">
                    생년월일 6자리 (선택)
                    <Soon />
                  </label>
                  <input type="text" disabled placeholder="YYMMDD" className={disabledInput + ' font-mono'} />
                </div>
                <div className="space-y-1">
                  <label className="font-bold text-stone-400">
                    성별 (선택)
                    <Soon />
                  </label>
                  <div className="grid grid-cols-2 gap-1">
                    {['남성', '여성'].map((g) => (
                      <button key={g} type="button" disabled className="py-2 rounded-xl border border-stone-200 bg-stone-100 text-xs font-bold text-stone-400 cursor-not-allowed">
                        {g}
                      </button>
                    ))}
                  </div>
                </div>
              </div>
            )}

            {/* 약관 동의 (저장 기능 없음, 비활성) */}
            {tab === 'signup' && (
              <fieldset disabled className="p-3.5 rounded-2xl bg-stone-50 border border-stone-200/90 space-y-2.5 text-xs text-stone-400 mt-2 cursor-not-allowed">
                <label className="flex items-center gap-2 font-black pb-2 border-b border-stone-200">
                  <input type="checkbox" className="w-4 h-4 rounded border-stone-300" />
                  <span>
                    약관 전체 동의 (선택 항목 포함)
                    <Soon />
                  </span>
                </label>
                <div className="space-y-1.5 pl-1 text-[11.5px]">
                  {[
                    '[필수] 만 14세 이상 이용 동의',
                    '[필수] POP-CON 서비스 이용약관',
                    '[필수] 개인정보 수집 및 이용 동의',
                    '[필수] 모바일 티켓 본인확인 서비스 동의',
                    '[선택] 티켓팅 오픈 D-1 및 취소표 알림톡/SMS 수신 (+500P 적립)',
                  ].map((label) => (
                    <label key={label} className="flex items-center gap-2">
                      <input type="checkbox" className="w-3.5 h-3.5 rounded border-stone-300" />
                      <span>{label}</span>
                    </label>
                  ))}
                </div>
              </fieldset>
            )}

            {/* Submit */}
            <div className="pt-2">
              <button
                type="submit"
                disabled={submitting}
                className="w-full py-3.5 px-4 rounded-2xl bg-stone-950 hover:bg-stone-800 disabled:opacity-60 text-white font-black text-sm flex items-center justify-center gap-2 transition-all"
              >
                <span>{submitting ? '처리 중…' : tab === 'signup' ? '가입 완료하기' : '팝콘 로그인하기'}</span>
                <ArrowRight className="w-4 h-4 text-amber-400" />
              </button>
            </div>

            {/* Footer switcher */}
            <div className="text-center pt-2 text-xs text-stone-500">
              {tab === 'signup' ? (
                <p>
                  이미 팝콘 계정이 있으신가요?
                  <button type="button" onClick={() => switchTab('login')} className="text-stone-900 font-black hover:underline ml-1">
                    로그인하기
                  </button>
                </p>
              ) : (
                <p>
                  아직 팝콘 회원이 아니신가요?
                  <button type="button" onClick={() => switchTab('signup')} className="text-amber-700 font-black hover:underline ml-1">
                    회원가입
                  </button>
                </p>
              )}
            </div>
          </form>
        </div>
      </div>
    </div>
  );
};
