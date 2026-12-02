import React, { useEffect, useRef, useState } from 'react';
import {
  X, Check, Mail, Lock, User, Phone, Building2, ShieldCheck, Eye, EyeOff,
  AlertCircle, CheckCircle2, Gift, ArrowRight, MailCheck, IdCard,
} from 'lucide-react';
import { PopcornLogo } from './PopcornLogo';
import { CurrentUser } from '../types';
import { ApiError } from '../api/http';
import {
  fetchSocialProviders, isEmailAvailable, isLoginIdAvailable, login, signup, startSocialLogin, SocialProvider,
} from '../api/auth';
import { formatPhone, phoneDigits } from '../utils/phone';
import { AccountRecoveryDialog, type RecoveryMode } from './AccountRecovery';

/**
 * [M-01] 회원가입, [M-02] 로그인 모달. 서버 /api/auth 를 호출한다.
 *
 * 저장하는 항목: 아이디, 비밀번호, 이름, 닉네임, 이메일, 휴대폰, 생년월일, 성별, 약관 동의 (member)
 * 행사 주최사를 고르면 관계자 신청(M-08, partner_request)도 함께 저장한다. 승인(A-03) 전까지는 일반 회원이다.
 *
 * [M-09] 소셜 로그인: 카카오·네이버·구글 중 서버에 키가 설정된 것만 켠다. Apple은 준비 중
 *
 * 비활성(준비 중)으로 남긴 항목
 *  - 휴대폰 "인증요청": 본인인증은 범위 밖 (AGENTS.md 12장). 번호는 형식만 검사한다
 *  - 가입 혜택 배너(포인트): 포인트 기능 없음
 *  - 사업자등록번호: 화면만 두고 입력은 막음
 */
export interface AuthModalProps {
  isOpen: boolean;
  onClose: () => void;
  onLoginSuccess: (user: CurrentUser) => void;
  initialTab?: 'login' | 'signup';
  /** [M-09] 소셜 로그인 실패 문구 (서버가 ?socialError= 로 돌려준 것) */
  initialError?: string | null;
}

type MemberType = 'USER' | 'ORGANIZER';
type FieldErrors = Record<string, string | undefined>;

const LOGIN_ID_RULE = /^[A-Za-z0-9]{4,20}$/;

/** 비활성 항목 옆에 붙는 표시 */
const Soon: React.FC<{ text?: string }> = ({ text = '준비 중' }) => (
  <span className="ml-1 px-1.5 py-0.5 rounded-md bg-stone-200 text-stone-500 text-[9.5px] font-black align-middle">
    {text}
  </span>
);

const disabledInput =
  'w-full bg-stone-100 border border-stone-200 rounded-xl px-3.5 py-2.5 text-xs text-stone-400 cursor-not-allowed outline-none';

/** YYMMDD → yyyy-MM-dd. 올해 연도 뒤 두 자리보다 크면 1900년대로 본다. 잘못된 날짜면 null */
export function toBirthDate(yymmdd: string): string | null {
  if (!/^\d{6}$/.test(yymmdd)) return null;
  const yy = Number(yymmdd.slice(0, 2));
  const mm = Number(yymmdd.slice(2, 4));
  const dd = Number(yymmdd.slice(4, 6));
  const thisYY = new Date().getFullYear() % 100;
  const yyyy = (yy <= thisYY ? 2000 : 1900) + yy;
  const d = new Date(yyyy, mm - 1, dd);
  if (d.getFullYear() !== yyyy || d.getMonth() !== mm - 1 || d.getDate() !== dd) return null;
  return `${yyyy}-${String(mm).padStart(2, '0')}-${String(dd).padStart(2, '0')}`;
}

/** 오류가 난 칸 중 화면에서 가장 위에 있는 칸으로 커서를 보내기 위한 순서 */
const FIELD_ORDER = [
  'loginId', 'name', 'nickname', 'phone', 'email', 'password', 'passwordConfirm', 'birthDate', 'gender',
  'organizer.organization', 'organizer.managerName', 'organizer.contactEmail', 'organizer.contact',
  'organizer.plannedEventName', 'organizer.expectedDailyVisitors', 'organizer.introduction', 'organizer.privacyAgreed',
  'agreeAge', 'agreeTerms', 'agreePrivacy', 'agreeIdentity',
];

export const TERMS = [
  { key: 'agreeAge', label: '만 14세 이상 이용 동의', required: true },
  { key: 'agreeTerms', label: 'POP-CON 서비스 이용약관', required: true, doc: true },
  { key: 'agreePrivacy', label: '개인정보 수집 및 이용 동의', required: true, doc: true },
  { key: 'agreeIdentity', label: '모바일 티켓 본인확인 서비스 동의', required: true, doc: true },
  { key: 'agreeMarketing', label: '티켓팅 오픈 D-1 및 취소표 알림톡/SMS 수신', required: false },
] as const;
type TermKey = (typeof TERMS)[number]['key'];

// 아이디 저장: 비밀번호는 저장하지 않는다. 저장소가 막힌 브라우저에서는 조용히 넘어간다
const SAVED_LOGIN_ID_KEY = 'popcon_saved_login_id';

function readSavedLoginId(): string | null {
  try {
    return localStorage.getItem(SAVED_LOGIN_ID_KEY);
  } catch {
    return null;
  }
}

function writeSavedLoginId(id: string | null) {
  try {
    if (id) localStorage.setItem(SAVED_LOGIN_ID_KEY, id);
    else localStorage.removeItem(SAVED_LOGIN_ID_KEY);
  } catch {
    // 저장 실패는 로그인 결과에 영향을 주지 않는다
  }
}

export const AuthModal: React.FC<AuthModalProps> = ({
  isOpen, onClose, onLoginSuccess, initialTab = 'signup', initialError = null,
}) => {
  const [socialProviders, setSocialProviders] = useState<SocialProvider[]>([]);
  const [tab, setTab] = useState<'login' | 'signup'>(initialTab);
  const [memberType, setMemberType] = useState<MemberType>('USER');
  const [loginId, setLoginId] = useState('');
  const [password, setPassword] = useState('');
  const [passwordConfirm, setPasswordConfirm] = useState('');
  const [name, setName] = useState('');
  const [nickname, setNickname] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [birth, setBirth] = useState('');
  const [gender, setGender] = useState<'M' | 'F' | ''>('');
  const [showPassword, setShowPassword] = useState(false);
  const [rememberId, setRememberId] = useState(false);
  const [terms, setTerms] = useState<Record<TermKey, boolean>>({
    agreeAge: false, agreeTerms: false, agreePrivacy: false, agreeIdentity: false, agreeMarketing: false,
  });

  // 행사 주최사 신청 정보 (M-08)
  const [org, setOrg] = useState({
    organization: '',
    managerName: '',
    contactEmail: '',
    contact: '',
    plannedEventName: '',
    expectedDailyVisitors: '',
    introduction: '',
    privacyAgreed: false,
  });

  const [loginIdChecked, setLoginIdChecked] = useState<boolean | null>(null);
  const [emailChecked, setEmailChecked] = useState<boolean | null>(null);
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  // [M-03] 아이디 찾기 / 비밀번호 재설정 창
  const [recovery, setRecovery] = useState<RecoveryMode | null>(null);

  // 칸 이름 → 입력 요소. 빠진 칸으로 커서를 보낼 때 쓴다
  const fieldRefs = useRef<Record<string, HTMLElement | null>>({});
  const reg = (key: string) => (el: HTMLElement | null) => {
    fieldRefs.current[key] = el;
  };
  const focusFirstError = (errs: FieldErrors) => {
    const keys = Object.keys(errs).filter((k) => errs[k]);
    // 약관 오류는 체크하지 않은 첫 필수 약관으로
    if (keys.includes('terms')) {
      const firstUnchecked = TERMS.find((t) => t.required && !terms[t.key]);
      if (firstUnchecked) keys.push(firstUnchecked.key);
    }
    const target = FIELD_ORDER.find((k) => keys.includes(k) && fieldRefs.current[k]);
    const el = target ? fieldRefs.current[target] : null;
    if (el) {
      // 오류 문구가 그려진 뒤에 이동
      requestAnimationFrame(() => {
        el.scrollIntoView({ behavior: 'smooth', block: 'center' });
        el.focus({ preventScroll: true });
      });
    }
  };

  useEffect(() => {
    if (isOpen) {
      setTab(initialTab);
      setFormError(initialError);
      setFieldErrors({});
      fetchSocialProviders()
        .then(setSocialProviders)
        .catch(() => setSocialProviders([]));
      const savedId = readSavedLoginId();
      if (savedId) {
        setRememberId(true);
        setLoginId((current) => current || savedId);
      }
    }
  }, [isOpen, initialTab, initialError]);

  // 로그인 창이 떠 있는 동안 뒤 화면이 스크롤되지 않게 막는다 (스크롤바가 사라져 화면이 밀리지 않게 그 폭만큼 여백을 준다)
  useEffect(() => {
    if (!isOpen) return;
    const html = document.documentElement;
    const body = document.body;
    const scrollbar = window.innerWidth - html.clientWidth;
    const prev = { htmlOverflow: html.style.overflow, bodyOverflow: body.style.overflow, bodyPadding: body.style.paddingRight };
    html.style.overflow = 'hidden';
    body.style.overflow = 'hidden';
    if (scrollbar > 0) body.style.paddingRight = `${scrollbar}px`;
    return () => {
      html.style.overflow = prev.htmlOverflow;
      body.style.overflow = prev.bodyOverflow;
      body.style.paddingRight = prev.bodyPadding;
    };
  }, [isOpen]);

  if (!isOpen) return null;

  const isOrganizer = memberType === 'ORGANIZER';
  const allAgreed = TERMS.every((t) => terms[t.key]);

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

  /** 서버에 보내기 전 화면에서 먼저 확인 (서버도 같은 규칙으로 다시 검사) */
  const validateSignup = (birthDate: string | null): FieldErrors => {
    const errs: FieldErrors = {};
    if (!LOGIN_ID_RULE.test(loginId.trim())) errs.loginId = '아이디는 영문·숫자 4~20자입니다.';
    // 중복확인: 확인을 안 했거나(입력을 바꾸면 다시 해야 함) 이미 쓰는 값이면 막는다
    else if (loginIdChecked === false) errs.loginId = '이미 사용 중인 아이디입니다.';
    else if (loginIdChecked !== true) errs.loginId = '아이디 중복확인을 해 주세요.';
    if (!name.trim()) errs.name = '이름을 입력하세요.';
    if (!nickname.trim()) errs.nickname = '닉네임을 입력하세요.';
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) errs.email = '이메일을 정확히 입력하세요.';
    else if (emailChecked === false) errs.email = '이미 가입된 이메일입니다.';
    else if (emailChecked !== true) errs.email = '이메일 중복확인을 해 주세요.';
    if (password.length < 8 || [/[A-Za-z]/, /[0-9]/, /[^A-Za-z0-9]/].filter((r) => r.test(password)).length < 2) {
      errs.password = '비밀번호는 8자 이상, 영문·숫자·특수문자 중 2종 이상이어야 합니다.';
    }
    if (!passwordConfirm) errs.passwordConfirm = '비밀번호 확인을 입력하세요.';
    else if (password !== passwordConfirm) errs.passwordConfirm = '비밀번호가 서로 다릅니다.';
    if (!/^01[016789]\d{7,8}$/.test(phone)) errs.phone = '휴대폰 번호를 정확히 입력하세요. (예: 010-1234-5678)';
    if (!birthDate) errs.birthDate = '생년월일 6자리를 정확히 입력하세요. (예: 981225)';
    if (!gender) errs.gender = '성별을 선택하세요.';
    const missing = TERMS.filter((t) => t.required && !terms[t.key]);
    if (missing.length > 0) errs.terms = '필수 약관에 모두 동의해 주세요.';
    if (isOrganizer) {
      if (!org.organization.trim()) errs['organizer.organization'] = '회사명을 입력하세요.';
      if (!org.managerName.trim()) errs['organizer.managerName'] = '담당자명을 입력하세요.';
      if (!org.contactEmail.includes('@')) errs['organizer.contactEmail'] = '답변을 받을 이메일을 입력하세요.';
      if (!/^\d{8,11}$/.test(org.contact)) errs['organizer.contact'] = '연락처를 확인하세요. (예: 010-0000-0000, 02-123-4567)';
      if (!org.introduction.trim()) errs['organizer.introduction'] = '문의 내용을 입력하세요.';
      if (!org.privacyAgreed) errs['organizer.privacyAgreed'] = '개인정보처리방침에 동의해 주세요.';
    }
    return errs;
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);
    setFieldErrors({});

    if (tab === 'login') {
      const errs: FieldErrors = {};
      if (!loginId.trim()) errs.loginId = '아이디를 입력하세요.';
      if (!password) errs.password = '비밀번호를 입력하세요.';
      if (Object.keys(errs).length > 0) {
        setFieldErrors(errs);
        focusFirstError(errs);
        return;
      }
    }

    if (tab === 'signup') {
      const birthDate = toBirthDate(birth);
      const errs = validateSignup(birthDate);
      if (Object.keys(errs).length > 0) {
        setFieldErrors(errs);
        setFormError('입력값을 확인해 주세요.');
        focusFirstError(errs);
        return;
      }
    }

    setSubmitting(true);
    try {
      if (tab === 'login') {
        const user = await login(loginId.trim(), password);
        writeSavedLoginId(rememberId ? loginId.trim() : null);
        setPassword('');
        onLoginSuccess(user);
        onClose();
      } else {
        const result = await signup({
          memberType,
          loginId: loginId.trim(),
          password,
          passwordConfirm,
          name,
          nickname,
          email,
          phone,
          birthDate: toBirthDate(birth),
          gender,
          ...terms,
          organizer: isOrganizer
            ? {
                organization: org.organization,
                managerName: org.managerName,
                contactEmail: org.contactEmail,
                contact: org.contact,
                plannedEventName: org.plannedEventName,
                expectedDailyVisitors: org.expectedDailyVisitors ? Number(org.expectedDailyVisitors) : null,
                introduction: org.introduction,
                privacyAgreed: org.privacyAgreed,
              }
            : null,
        });
        setNotice(result.message);
        setPassword('');
        setPasswordConfirm('');
        setTab('login');
      }
    } catch (err) {
      if (err instanceof ApiError && err.body && typeof err.body === 'object' && 'fieldErrors' in err.body) {
        const fe = (err.body as { fieldErrors: FieldErrors }).fieldErrors;
        // 약관 오류는 약관 영역 한 곳에 모아서 보여준다
        const termErr = TERMS.map((t) => fe[t.key]).find(Boolean);
        const merged = termErr ? { ...fe, terms: termErr } : fe;
        setFieldErrors(merged);
        focusFirstError(merged);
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
  const plainInput =
    'w-full bg-stone-50 border border-stone-300 rounded-xl px-3.5 py-2.5 text-xs font-medium focus:ring-2 focus:ring-amber-400 focus:bg-white outline-none text-stone-900 transition-all';
  const errorText = (key: string) =>
    fieldErrors[key] ? <p className="text-[11px] font-bold text-rose-600">{fieldErrors[key]}</p> : null;
  const required = <span className="text-rose-500 ml-0.5">*</span>;

  const socialButtons: { key: SocialProvider | 'apple'; label: string; cls: string }[] = [
    { key: 'kakao', label: '카카오로 시작', cls: 'bg-[#fee500] text-[#191919]' },
    { key: 'naver', label: '네이버로 시작', cls: 'bg-[#03c75a] text-white' },
    { key: 'apple', label: 'Apple', cls: 'bg-stone-900 text-white' },
    { key: 'google', label: 'Google', cls: 'bg-stone-100 text-stone-800 border border-stone-300' },
  ];
  const isSocialEnabled = (key: SocialProvider | 'apple'): key is SocialProvider =>
    key !== 'apple' && socialProviders.includes(key);

  return (
    <div className="fixed inset-0 z-50 bg-stone-950/70 backdrop-blur-md flex items-center justify-center p-3 sm:p-4 overflow-y-auto overscroll-contain">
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

          {/* 4. SNS 간편 가입·로그인 버튼 (M-09). 서버에 키가 없는 서비스는 꺼 둔다 */}
          <div className="space-y-2">
            <span className="text-[11px] font-bold text-stone-500 block">
              {tab === 'signup' ? 'SNS 계정으로 1초 만에 가입' : 'SNS 계정으로 간편 로그인'}
              {socialProviders.length === 0 && <Soon />}
            </span>
            <div className="grid grid-cols-2 gap-2">
              {socialButtons.map((b) => {
                const enabled = isSocialEnabled(b.key);
                return (
                  <button
                    key={b.key}
                    type="button"
                    disabled={!enabled}
                    onClick={() => { if (isSocialEnabled(b.key)) startSocialLogin(b.key, tab); }}
                    title={enabled ? `${b.label}` : '준비 중이에요'}
                    className={`py-2.5 px-3 rounded-xl font-black text-xs flex items-center justify-center gap-1.5 ${
                      enabled ? 'hover:brightness-95' : 'opacity-40 cursor-not-allowed'
                    } ${b.cls}`}
                  >
                    {b.label}
                  </button>
                );
              })}
            </div>
            {socialProviders.length > 0 && (
              <p className="text-[10.5px] text-stone-500 font-medium leading-relaxed">
                {tab === 'signup'
                  ? '가입 후 약관 동의와 추가 정보(이름·휴대폰·생년월일 등)를 입력해요. 이미 가입한 계정이면 로그인할지 물어봐요.'
                  : '가입하지 않은 SNS 계정이면 가입할지 물어봐요.'}
              </p>
            )}
          </div>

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
            {/* 회원 유형 선택 */}
            {tab === 'signup' && (
              <div className="space-y-1.5">
                <label className="text-[11px] font-bold text-stone-600 block">가입 회원 유형</label>
                <div className="grid grid-cols-2 gap-2">
                  <button
                    type="button"
                    onClick={() => setMemberType('USER')}
                    className={`p-3 rounded-xl border-2 text-xs font-bold flex items-center justify-center gap-2 transition-all ${
                      !isOrganizer ? 'border-amber-400 bg-amber-50 text-amber-950' : 'border-stone-200 text-stone-600 hover:bg-stone-50'
                    }`}
                  >
                    <User className="w-4 h-4 text-amber-600" />
                    <div className="text-left">
                      <p className="font-black text-xs">일반 관람객</p>
                      <p className="text-[10px] text-stone-500">예매 &amp; 동행 모임</p>
                    </div>
                  </button>
                  <button
                    type="button"
                    onClick={() => setMemberType('ORGANIZER')}
                    className={`p-3 rounded-xl border-2 text-xs font-bold flex items-center justify-center gap-2 transition-all ${
                      isOrganizer ? 'border-purple-400 bg-purple-50 text-purple-950' : 'border-stone-200 text-stone-600 hover:bg-stone-50'
                    }`}
                  >
                    <Building2 className="w-4 h-4 text-purple-600" />
                    <div className="text-left">
                      <p className="font-black text-xs">행사 주최사</p>
                      <p className="text-[10px] text-stone-500">관리자 승인 후 적용</p>
                    </div>
                  </button>
                </div>
                {isOrganizer && (
                  <p className="text-[11px] text-purple-800 font-bold">
                    관리자 승인 전까지는 일반 회원 기능만 쓸 수 있어요. 아래에 주최사 정보를 함께 입력해 주세요.
                  </p>
                )}
              </div>
            )}

            {/* 아이디 */}
            <div className="space-y-1">
              <div className="flex items-center justify-between text-[11px]">
                <label className="font-bold text-stone-700">아이디{required}</label>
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
                    ref={reg('loginId')}
                    autoComplete="username"
                    maxLength={20}
                    placeholder={tab === 'signup' ? '영문·숫자 4~20자' : '아이디'}
                    className={inputClass}
                  />
                  <User className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                </div>
                {tab === 'signup' && (
                  <button type="button" onClick={checkLoginId} className="px-3 py-2.5 rounded-xl bg-stone-100 hover:bg-stone-200 text-stone-700 font-bold text-xs flex-shrink-0 border border-stone-300">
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
                  <label className="text-[11px] font-bold text-stone-700">이름{required}</label>
                  <div className="relative">
                    <input ref={reg('name')} type="text" value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" maxLength={50} placeholder="예: 홍길동" className={inputClass} />
                    <IdCard className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                  </div>
                  {errorText('name')}
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] font-bold text-stone-700">닉네임{required}</label>
                  <div className="relative">
                    <input ref={reg('nickname')} type="text" value={nickname} onChange={(e) => setNickname(e.target.value)} maxLength={30} placeholder="리뷰·결산에 표시" className={inputClass} />
                    <User className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                  </div>
                  {errorText('nickname')}
                </div>
              </div>
            )}

            {/* 휴대폰 번호 (필수). 인증요청은 범위 밖이라 비활성 */}
            {tab === 'signup' && (
              <div className="space-y-1">
                <label className="text-[11px] font-bold text-stone-700">휴대폰 번호 (모바일 티켓팅 본인확인용){required}</label>
                <div className="flex gap-2">
                  <div className="relative flex-1">
                    <input
                      ref={reg('phone')}
                      type="tel"
                      value={formatPhone(phone)}
                      onChange={(e) => setPhone(phoneDigits(e.target.value))}
                      autoComplete="tel"
                      placeholder="010-1234-5678 (숫자만 입력하면 - 자동)"
                      className={inputClass + ' font-mono'}
                    />
                    <Phone className="w-4 h-4 absolute left-3 top-2.5 text-stone-400" />
                  </div>
                  <button
                    type="button"
                    disabled
                    title="휴대폰 본인인증은 준비 중이에요"
                    className="px-3 py-2.5 rounded-xl bg-stone-200 text-stone-400 font-bold text-xs flex-shrink-0 cursor-not-allowed"
                  >
                    인증요청
                  </button>
                </div>
                {errorText('phone')}
              </div>
            )}

            {/* 이메일 */}
            {tab === 'signup' && (
              <div className="space-y-1">
                <div className="flex items-center justify-between text-[11px]">
                  <label className="font-bold text-stone-700">이메일 주소 (인증 메일을 받을 주소){required}</label>
                  {emailChecked && (
                    <span className="text-emerald-600 font-bold flex items-center gap-0.5 text-[10.5px]">
                      <CheckCircle2 className="w-3 h-3" /> 확인완료
                    </span>
                  )}
                </div>
                <div className="flex gap-2">
                  <div className="relative flex-1">
                    <input
                      ref={reg('email')}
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
                  <button type="button" onClick={checkEmail} className="px-3 py-2.5 rounded-xl bg-stone-100 hover:bg-stone-200 text-stone-700 font-bold text-xs flex-shrink-0 border border-stone-300">
                    중복확인
                  </button>
                </div>
                {errorText('email')}
              </div>
            )}

            {/* 비밀번호 */}
            <div className="space-y-1">
              <div className="flex items-center justify-between text-[11px]">
                <label className="font-bold text-stone-700">비밀번호{required}</label>
                {tab === 'signup' && password && (
                  <span className={`text-[10px] font-bold ${strength.level === 3 ? 'text-emerald-600' : strength.level === 2 ? 'text-amber-600' : 'text-red-500'}`}>
                    보안: {strength.text}
                  </span>
                )}
              </div>
              <div className="relative">
                <input
                  ref={reg('password')}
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

            {/* 아이디 저장 (로그인 성공 시 이 브라우저에 아이디만 기억) + [M-03] 아이디 찾기 / 비밀번호 재설정 */}
            {tab === 'login' && (
              <div className="flex flex-wrap items-center justify-between gap-2">
                <label className="flex items-center gap-2 text-xs font-bold text-stone-700 cursor-pointer select-none w-fit">
                  <input
                    type="checkbox"
                    checked={rememberId}
                    onChange={(e) => setRememberId(e.target.checked)}
                    className="w-4 h-4 accent-stone-900 cursor-pointer"
                  />
                  아이디 저장
                </label>
                <span className="flex items-center gap-1.5 text-xs font-bold text-stone-500">
                  <button type="button" onClick={() => setRecovery('find-id')} className="hover:text-stone-900 hover:underline">
                    아이디 찾기
                  </button>
                  <span aria-hidden="true" className="text-stone-300">/</span>
                  <button type="button" onClick={() => setRecovery('reset')} className="hover:text-stone-900 hover:underline">
                    비밀번호 재설정
                  </button>
                </span>
              </div>
            )}

            {/* 비밀번호 확인 */}
            {tab === 'signup' && (
              <div className="space-y-1">
                <div className="flex items-center justify-between text-[11px]">
                  <label className="font-bold text-stone-700">비밀번호 확인{required}</label>
                  {isPasswordMatch && (
                    <span className="text-emerald-600 font-bold flex items-center gap-0.5 text-[10.5px]">
                      <Check className="w-3 h-3" /> 일치합니다
                    </span>
                  )}
                  {isPasswordMismatch && <span className="text-red-500 font-bold text-[10.5px]">일치하지 않습니다</span>}
                </div>
                <div className="relative">
                  <input
                    ref={reg('passwordConfirm')}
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

            {/* 생년월일 & 성별 (필수) */}
            {tab === 'signup' && (
              <div className="grid grid-cols-2 gap-2 text-[11px]">
                <div className="space-y-1">
                  <label className="font-bold text-stone-700">생년월일 6자리{required}</label>
                  <input
                    ref={reg('birthDate')}
                    type="text"
                    inputMode="numeric"
                    value={birth}
                    onChange={(e) => setBirth(e.target.value.replace(/[^0-9]/g, '').slice(0, 6))}
                    placeholder="YYMMDD (예: 981225)"
                    className="w-full bg-stone-50 border border-stone-300 rounded-xl px-3 py-2 text-xs font-mono text-stone-900 outline-none focus:ring-2 focus:ring-amber-400"
                  />
                  {errorText('birthDate')}
                </div>
                <div className="space-y-1">
                  <label className="font-bold text-stone-700">성별{required}</label>
                  <div className="grid grid-cols-2 gap-1">
                    {([
                      ['M', '남성'],
                      ['F', '여성'],
                    ] as const).map(([value, label]) => (
                      <button
                        key={value}
                        ref={value === 'M' ? reg('gender') : undefined}
                        type="button"
                        onClick={() => setGender(value)}
                        className={`py-2 rounded-xl border text-xs font-bold transition-all ${
                          gender === value ? 'border-amber-400 bg-amber-50 text-amber-950 font-black' : 'border-stone-200 text-stone-600'
                        }`}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                  {errorText('gender')}
                </div>
              </div>
            )}

            {/* 행사 주최사 신청 정보 (M-08) */}
            {tab === 'signup' && isOrganizer && (
              <div className="p-3.5 rounded-2xl bg-purple-50/60 border-2 border-purple-200 space-y-3">
                <div className="flex items-center gap-1.5 text-xs font-black text-purple-950">
                  <Building2 className="w-4 h-4 text-purple-600" /> 행사 주최사 신청 정보
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div className="space-y-1">
                    <label className="text-[11px] font-bold text-stone-700">회사명{required}</label>
                    <input ref={reg('organizer.organization')} value={org.organization} onChange={(e) => setOrg({ ...org, organization: e.target.value })} maxLength={100} placeholder="회사명을 입력해주세요" className={plainInput} />
                    {errorText('organizer.organization')}
                  </div>
                  <div className="space-y-1">
                    <label className="text-[11px] font-bold text-stone-700">담당자명{required}</label>
                    <input ref={reg('organizer.managerName')} value={org.managerName} onChange={(e) => setOrg({ ...org, managerName: e.target.value })} maxLength={50} placeholder="담당자명을 입력해주세요" className={plainInput} />
                    {errorText('organizer.managerName')}
                  </div>
                  <div className="space-y-1">
                    <label className="text-[11px] font-bold text-stone-700">이메일{required}</label>
                    <input ref={reg('organizer.contactEmail')} type="email" value={org.contactEmail} onChange={(e) => setOrg({ ...org, contactEmail: e.target.value })} maxLength={100} placeholder="답변을 받을 이메일을 입력해주세요" className={plainInput} />
                    {errorText('organizer.contactEmail')}
                  </div>
                  <div className="space-y-1">
                    <label className="text-[11px] font-bold text-stone-700">연락처{required}</label>
                    <input ref={reg('organizer.contact')} type="tel" value={formatPhone(org.contact)} onChange={(e) => setOrg({ ...org, contact: phoneDigits(e.target.value) })} placeholder="010-0000-0000" className={plainInput + ' font-mono'} />
                    {errorText('organizer.contact')}
                  </div>
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] font-bold text-stone-700">팝업 이름</label>
                  <input ref={reg('organizer.plannedEventName')} value={org.plannedEventName} onChange={(e) => setOrg({ ...org, plannedEventName: e.target.value })} maxLength={100} placeholder="팝업 이름을 입력해주세요" className={plainInput} />
                  {errorText('organizer.plannedEventName')}
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] font-bold text-stone-700">예상 방문자 수</label>
                  <input
                    ref={reg('organizer.expectedDailyVisitors')}
                    inputMode="numeric"
                    value={org.expectedDailyVisitors}
                    onChange={(e) => setOrg({ ...org, expectedDailyVisitors: e.target.value.replace(/[^0-9]/g, '').slice(0, 8) })}
                    placeholder="일일 예상 방문자 수를 입력해주세요"
                    className={plainInput + ' font-mono'}
                  />
                  {errorText('organizer.expectedDailyVisitors')}
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] font-bold text-stone-400">
                    사업자등록번호 (선택)
                    <Soon />
                  </label>
                  <input disabled placeholder="사업자등록번호 입력은 준비 중이에요" className={disabledInput} />
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] font-bold text-stone-700">문의 내용{required}</label>
                  <textarea
                    ref={reg('organizer.introduction')}
                    value={org.introduction}
                    onChange={(e) => setOrg({ ...org, introduction: e.target.value })}
                    maxLength={1000}
                    rows={4}
                    placeholder="문의하실 내용을 입력해주세요"
                    className={plainInput + ' resize-none'}
                  />
                  <p className="text-right text-[10px] text-stone-400 font-mono">{org.introduction.length}/1000</p>
                  {errorText('organizer.introduction')}
                </div>
                <label className="flex items-center gap-2 text-[11.5px] font-bold text-stone-700 cursor-pointer">
                  <input
                    ref={reg('organizer.privacyAgreed')}
                    type="checkbox"
                    checked={org.privacyAgreed}
                    onChange={(e) => setOrg({ ...org, privacyAgreed: e.target.checked })}
                    className="w-4 h-4 rounded border-stone-300 accent-purple-600"
                  />
                  <span>
                    <strong className="text-purple-800">[필수]</strong> 주최사 신청 정보 개인정보처리방침에 동의합니다.
                  </span>
                </label>
                {errorText('organizer.privacyAgreed')}
              </div>
            )}

            {/* 약관 동의 (기존 양식) */}
            {tab === 'signup' && (
              <div className="p-3.5 rounded-2xl bg-stone-50 border border-stone-200/90 space-y-2.5 text-xs text-stone-700 mt-2">
                <label className="flex items-center gap-2 cursor-pointer font-black text-stone-900 pb-2 border-b border-stone-200">
                  <input
                    type="checkbox"
                    checked={allAgreed}
                    onChange={(e) =>
                      setTerms(Object.fromEntries(TERMS.map((t) => [t.key, e.target.checked])) as Record<TermKey, boolean>)
                    }
                    className="w-4 h-4 rounded border-stone-300 accent-amber-500"
                  />
                  <span>약관 전체 동의 (선택 항목 포함)</span>
                </label>
                <div className="space-y-1.5 pl-1 text-[11.5px] text-stone-600">
                  {TERMS.map((t) => (
                    <label
                      key={t.key}
                      className={`flex items-center justify-between cursor-pointer ${!t.required ? 'pt-1 border-t border-stone-200/60 text-stone-500' : ''}`}
                    >
                      <div className="flex items-center gap-2">
                        <input
                          ref={reg(t.key)}
                          type="checkbox"
                          checked={terms[t.key]}
                          onChange={(e) => setTerms({ ...terms, [t.key]: e.target.checked })}
                          className="w-3.5 h-3.5 rounded border-stone-300 accent-amber-500"
                        />
                        <span>
                          {t.required ? <strong className="text-amber-800">[필수]</strong> : '[선택]'} {t.label}
                        </span>
                      </div>
                      {'doc' in t && t.doc && (
                        <span className="text-[10px] text-stone-400" title="약관 전문은 준비 중이에요">
                          전문
                        </span>
                      )}
                    </label>
                  ))}
                </div>
                {errorText('terms')}
              </div>
            )}

            {/* Submit */}
            <div className="pt-2">
              <button
                type="submit"
                disabled={submitting}
                className="w-full py-3.5 px-4 rounded-2xl bg-stone-950 hover:bg-stone-800 disabled:opacity-60 text-white font-black text-sm flex items-center justify-center gap-2 transition-all"
              >
                <span>
                  {submitting ? '처리 중…' : tab === 'signup' ? (isOrganizer ? '가입하고 주최사 신청하기' : '가입 완료하기') : '팝콘 로그인하기'}
                </span>
                <ArrowRight className="w-4 h-4 text-amber-400" />
              </button>
            </div>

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
      {recovery && (
        <AccountRecoveryDialog
          initialMode={recovery}
          onClose={() => setRecovery(null)}
          onBackToLogin={() => {
            setRecovery(null);
            switchTab('login');
          }}
        />
      )}
    </div>
  );
};
