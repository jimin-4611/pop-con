import React, { useEffect, useRef, useState } from 'react';
import { AlertCircle, CheckCircle2, KeyRound, Loader2, Mail, User, X } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  checkResetToken, confirmPasswordReset, requestLoginIdMail, requestPasswordReset, type ResetTokenStatus,
} from '../api/account';
import { emailError } from '../utils/memberFormat';
import { useBlockBackground, useEscapeToClose } from '../utils/modalBackground';

/**
 * [M-03] 아이디 찾기 · 비밀번호 재설정 (화면 03 /find-account).
 *  - 아이디 찾기: 가입한 이메일로 아이디를 메일로 받는다
 *  - 비밀번호 재설정: 아이디 + 가입 이메일로 재설정 링크(30분)를 받는다
 *  - 가입 여부가 드러나지 않게, 서버는 맞든 틀리든 같은 문구로 답한다
 */

export type RecoveryMode = 'find-id' | 'reset';

const PASSWORD_RULE_TEXT = '8자 이상, 영문·숫자·특수문자 중 2종 이상';

/** M-01과 같은 비밀번호 규칙 (최종 판단은 서버) */
export function isStrongPassword(pw: string): boolean {
  if (pw.length < 8 || pw.length > 64) return false;
  let kinds = 0;
  if (/[A-Za-z]/.test(pw)) kinds++;
  if (/[0-9]/.test(pw)) kinds++;
  if (/[^A-Za-z0-9]/.test(pw)) kinds++;
  return kinds >= 2;
}

const errorText = (e: unknown) => (e instanceof Error ? e.message : '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.');

const inputClass =
  'w-full bg-stone-50 border border-stone-300 rounded-xl px-3.5 py-2.5 pl-9 text-sm sm:text-xs font-medium focus:ring-2 focus:ring-amber-400 focus:bg-white outline-none text-stone-900 transition-all';

const Shell: React.FC<{ title: string; onClose: () => void; children: React.ReactNode; badge?: string }> = ({
  title, onClose, children, badge = 'ACCOUNT',
}) => (
  <div className="fixed inset-0 z-[60] bg-stone-950/70 backdrop-blur-md flex items-center justify-center p-3 sm:p-4 overflow-y-auto">
    <div role="dialog" aria-modal="true" aria-label={title}
         className="bg-white border-2 border-stone-900 rounded-3xl max-w-md w-full overflow-hidden my-6 relative">
      <div className="px-5 sm:px-6 py-4 border-b-2 border-stone-900 bg-stone-50 flex items-center justify-between">
        <span className="px-2 py-0.5 rounded-md bg-stone-900 text-amber-300 font-mono text-[10px] font-black">{badge}</span>
        <button type="button" onClick={onClose} className="p-1.5 rounded-xl hover:bg-stone-200 text-stone-600" title="닫기">
          <X className="w-5 h-5" />
        </button>
      </div>
      <div className="p-5 sm:p-6 space-y-4">
        <h2 className="text-xl font-black text-stone-950 tracking-tight">{title}</h2>
        {children}
      </div>
    </div>
  </div>
);

const Notice: React.FC<{ tone: 'ok' | 'error'; children: React.ReactNode }> = ({ tone, children }) => (
  <div role={tone === 'error' ? 'alert' : 'status'}
       className={`p-3 rounded-2xl border-2 flex gap-2 text-xs font-bold ${
         tone === 'ok' ? 'bg-emerald-50 border-emerald-300 text-emerald-900' : 'bg-rose-50 border-rose-300 text-rose-800'
       }`}>
    {tone === 'ok' ? <CheckCircle2 className="w-4 h-4 flex-shrink-0 mt-0.5" /> : <AlertCircle className="w-4 h-4 flex-shrink-0 mt-0.5" />}
    <span>{children}</span>
  </div>
);

/** 로그인 창의 "아이디 찾기 / 비밀번호 재설정" 링크가 여는 창 */
export const AccountRecoveryDialog: React.FC<{
  initialMode: RecoveryMode;
  onClose: () => void;
  onBackToLogin: () => void;
}> = ({ initialMode, onClose, onBackToLogin }) => {
  const [mode, setMode] = useState<RecoveryMode>(initialMode);
  const [email, setEmail] = useState('');
  const [loginId, setLoginId] = useState('');
  const [sent, setSent] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const switchMode = (next: RecoveryMode) => {
    setMode(next);
    setSent(null);
    setError(null);
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!email.trim() || (mode === 'reset' && !loginId.trim())) {
      setError(mode === 'reset' ? '아이디와 가입한 이메일을 입력하세요.' : '가입할 때 쓴 이메일을 입력하세요.');
      return;
    }
    const formatError = emailError(email);
    if (formatError) {
      setError(formatError);
      return;
    }
    setSubmitting(true);
    try {
      const message = mode === 'find-id'
        ? await requestLoginIdMail(email.trim())
        : await requestPasswordReset(loginId.trim(), email.trim());
      setSent(message);
    } catch (err) {
      setError(errorText(err));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Shell title={mode === 'find-id' ? '아이디 찾기' : '비밀번호 재설정'} onClose={onClose}>
      <div className="grid grid-cols-2 p-1 bg-stone-100 rounded-2xl text-xs font-black border border-stone-200">
        {(['find-id', 'reset'] as const).map((m) => (
          <button key={m} type="button" onClick={() => switchMode(m)}
                  className={`py-2 rounded-xl transition-all ${mode === m ? 'bg-stone-900 text-amber-300' : 'text-stone-600 hover:text-stone-950'}`}>
            {m === 'find-id' ? '아이디 찾기' : '비밀번호 재설정'}
          </button>
        ))}
      </div>
      <p className="text-xs text-stone-600 font-medium leading-relaxed">
        {mode === 'find-id'
          ? '가입할 때 쓴 이메일로 아이디를 보내 드려요. 소셜 계정으로 가입했다면 어떤 서비스로 가입했는지 알려 드려요.'
          : '아이디와 가입한 이메일이 맞으면 비밀번호를 새로 정하는 링크를 보내 드려요. 링크는 30분 동안 한 번만 쓸 수 있어요.'}
      </p>

      {sent ? (
        <div className="space-y-3">
          <Notice tone="ok">{sent}</Notice>
          <button type="button" onClick={onBackToLogin}
                  className="w-full py-3 rounded-2xl bg-stone-950 hover:bg-stone-800 text-white font-black text-sm">
            로그인 화면으로
          </button>
        </div>
      ) : (
        <form onSubmit={submit} className="space-y-3" noValidate>
          {error && <Notice tone="error">{error}</Notice>}
          {mode === 'reset' && (
            <label className="block space-y-1 text-xs">
              <span className="font-bold text-stone-700">아이디</span>
              <span className="relative block">
                <User className="w-4 h-4 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
                <input value={loginId} onChange={(e) => setLoginId(e.target.value)} autoComplete="username"
                       placeholder="아이디" className={inputClass} />
              </span>
            </label>
          )}
          <label className="block space-y-1 text-xs">
            <span className="font-bold text-stone-700">가입한 이메일</span>
            <span className="relative block">
              <Mail className="w-4 h-4 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
              <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email"
                     placeholder="example@email.com" className={inputClass} />
            </span>
          </label>
          <button type="submit" disabled={submitting}
                  className="w-full py-3 rounded-2xl bg-stone-950 hover:bg-stone-800 disabled:opacity-60 text-white font-black text-sm flex items-center justify-center gap-2">
            {submitting && <Loader2 className="w-4 h-4 animate-spin" />}
            {mode === 'find-id' ? '아이디 메일 받기' : '재설정 링크 받기'}
          </button>
          <button type="button" onClick={onBackToLogin} className="w-full text-center text-xs font-bold text-stone-500 hover:text-stone-900">
            로그인으로 돌아가기
          </button>
        </form>
      )}
    </Shell>
  );
};

/** 앱을 연 주소에 들어 있던 재설정 토큰 (?resetToken=). 앱이 곧 주소창에서 지우므로 처음 한 번 읽어 둔다 */
const INITIAL_RESET_TOKEN: string | null = (() => {
  try {
    return new URLSearchParams(window.location.search).get('resetToken');
  } catch {
    return null;
  }
})();

/**
 * [M-03] 메일 링크(?resetToken=)로 들어왔을 때 새 비밀번호를 정하는 창.
 * 링크를 열기만 해서는 토큰을 쓰지 않는다 (메일 보안 검사기가 미리 열어도 괜찮게). 저장 버튼을 눌러야 바뀐다.
 */
export const PasswordResetDialog: React.FC<{ onOpenLogin: () => void }> = ({ onOpenLogin }) => {
  const [token, setToken] = useState<string | null>(INITIAL_RESET_TOKEN);
  const [status, setStatus] = useState<ResetTokenStatus | 'ERROR' | null>(null);
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const checked = useRef(false);
  // App 바깥 줄에 그려지는 창: 떠 있는 동안 뒤쪽 화면을 막고 Esc로 닫는다
  useBlockBackground(token !== null);
  useEscapeToClose(token !== null, () => setToken(null));

  useEffect(() => {
    if (!token || checked.current) return;
    checked.current = true;
    checkResetToken(token).then(setStatus).catch(() => setStatus('ERROR'));
  }, [token]);

  if (!token) return null;
  const close = () => setToken(null);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!isStrongPassword(password)) {
      setError(`비밀번호는 ${PASSWORD_RULE_TEXT}이어야 합니다.`);
      return;
    }
    if (password !== confirm) {
      setError('비밀번호가 서로 다릅니다.');
      return;
    }
    setSubmitting(true);
    try {
      setDone(await confirmPasswordReset(token, password, confirm));
    } catch (err) {
      if (err instanceof ApiError && err.status === 410) setStatus('INVALID');
      setError(errorText(err));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Shell title="새 비밀번호 정하기" onClose={close} badge="RESET">
      {done ? (
        <div className="space-y-3">
          <Notice tone="ok">{done}</Notice>
          <button type="button" onClick={() => { close(); onOpenLogin(); }}
                  className="w-full py-3 rounded-2xl bg-stone-950 hover:bg-stone-800 text-white font-black text-sm">
            로그인하기
          </button>
        </div>
      ) : status === null ? (
        <p role="status" className="py-6 flex items-center justify-center gap-2 text-sm font-bold text-stone-500">
          <Loader2 className="w-5 h-5 animate-spin" /> 링크를 확인하는 중…
        </p>
      ) : status !== 'VALID' ? (
        <div className="space-y-3">
          <Notice tone="error">
            {status === 'EXPIRED'
              ? '링크 유효 시간(30분)이 지났어요. 재설정 메일을 다시 받아 주세요.'
              : status === 'ERROR'
                ? '링크를 확인하지 못했어요. 잠시 후 메일의 링크를 다시 눌러 주세요.'
                : (error ?? '이미 사용했거나 쓸 수 없는 링크예요. 가장 최근에 받은 메일의 링크를 눌러 주세요.')}
          </Notice>
          <button type="button" onClick={() => { close(); onOpenLogin(); }}
                  className="w-full py-3 rounded-2xl border-2 border-stone-900 font-black text-sm hover:bg-stone-50">
            로그인 화면으로
          </button>
        </div>
      ) : (
        <form onSubmit={submit} className="space-y-3" noValidate>
          <p className="text-xs text-stone-600 font-medium">새 비밀번호는 {PASSWORD_RULE_TEXT}으로 정해 주세요.</p>
          {error && <Notice tone="error">{error}</Notice>}
          <label className="block space-y-1 text-xs">
            <span className="font-bold text-stone-700">새 비밀번호</span>
            <span className="relative block">
              <KeyRound className="w-4 h-4 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
              <input type="password" value={password} onChange={(e) => setPassword(e.target.value)}
                     autoComplete="new-password" className={inputClass} />
            </span>
          </label>
          <label className="block space-y-1 text-xs">
            <span className="font-bold text-stone-700">새 비밀번호 확인</span>
            <span className="relative block">
              <KeyRound className="w-4 h-4 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
              <input type="password" value={confirm} onChange={(e) => setConfirm(e.target.value)}
                     autoComplete="new-password" className={inputClass} />
            </span>
          </label>
          <button type="submit" disabled={submitting}
                  className="w-full py-3 rounded-2xl bg-stone-950 hover:bg-stone-800 disabled:opacity-60 text-white font-black text-sm flex items-center justify-center gap-2">
            {submitting && <Loader2 className="w-4 h-4 animate-spin" />}
            비밀번호 바꾸기
          </button>
        </form>
      )}
    </Shell>
  );
};
