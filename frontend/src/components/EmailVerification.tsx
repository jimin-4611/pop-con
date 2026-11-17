import React, { useEffect, useRef, useState } from 'react';
import { MailCheck, MailWarning, X, Loader2 } from 'lucide-react';
import { VerifyResult, resendVerification, verifyEmail } from '../api/auth';

/**
 * [M-10] 메일 링크로 들어왔을 때(?verifyToken=...) 인증을 실행하고 결과를 보여주는 창.
 * 메일 링크(GET /verify-email)는 이 화면으로 넘기기만 하고, 실제 인증은 여기서 POST로 한다.
 */
export const VerifyEmailResultDialog: React.FC<{
  token: string;
  isLoggedIn: boolean;
  onDone: (verified: boolean) => void;
  onOpenLogin: () => void;
}> = ({ token, isLoggedIn, onDone, onOpenLogin }) => {
  const [result, setResult] = useState<VerifyResult | 'ERROR' | null>(null);
  const started = useRef(false);

  useEffect(() => {
    // React StrictMode에서 두 번 실행되지 않게 (토큰은 1회용)
    if (started.current) return;
    started.current = true;
    verifyEmail(token)
      .then(setResult)
      .catch(() => setResult('ERROR'));
  }, [token]);

  const verified = result === 'VERIFIED' || result === 'ALREADY_VERIFIED';
  const content: Record<string, { title: string; body: string }> = {
    VERIFIED: { title: '이메일 인증이 끝났어요 🎉', body: '이제 예매와 추첨 응모를 할 수 있습니다.' },
    ALREADY_VERIFIED: { title: '이미 인증된 계정이에요', body: '따로 할 일은 없습니다.' },
    EXPIRED: { title: '링크 유효 시간이 지났어요', body: '로그인한 뒤 인증 메일을 다시 받아 주세요.' },
    INVALID: {
      title: '쓸 수 없는 링크예요',
      body: '이미 사용했거나, 메일을 다시 받아서 무효가 된 링크입니다. 가장 최근에 받은 메일의 링크를 눌러 주세요.',
    },
    ERROR: { title: '인증하지 못했어요', body: '잠시 후 메일의 링크를 다시 눌러 주세요.' },
  };
  const view = result ? content[result] : null;

  return (
    <div className="fixed inset-0 z-50 bg-stone-950/60 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="bg-white border-2 border-stone-900 rounded-3xl max-w-sm w-full p-6 space-y-4 text-center relative">
        <button onClick={() => onDone(verified)} className="absolute top-3 right-3 p-1.5 rounded-xl hover:bg-stone-100" title="닫기">
          <X className="w-4 h-4" />
        </button>
        {!view ? (
          <div className="py-6 flex flex-col items-center gap-2 text-sm font-bold text-stone-600">
            <Loader2 className="w-6 h-6 animate-spin" /> 이메일 인증 중…
          </div>
        ) : (
          <>
            <div
              className={`w-14 h-14 mx-auto rounded-full flex items-center justify-center border-2 border-stone-900 ${
                verified ? 'bg-emerald-100 text-emerald-700' : 'bg-amber-100 text-amber-700'
              }`}
            >
              {verified ? <MailCheck className="w-7 h-7" /> : <MailWarning className="w-7 h-7" />}
            </div>
            <h2 className="text-lg font-black text-stone-900">{view.title}</h2>
            <p className="text-sm text-stone-600">{view.body}</p>
            {!verified && !isLoggedIn ? (
              <button onClick={onOpenLogin} className="w-full py-2.5 rounded-xl bg-stone-900 text-white font-black text-sm">
                로그인하기
              </button>
            ) : (
              <button onClick={() => onDone(verified)} className="w-full py-2.5 rounded-xl bg-stone-900 text-white font-black text-sm">
                확인
              </button>
            )}
          </>
        )}
      </div>
    </div>
  );
};

/** [M-10] 로그인했지만 이메일 인증 전이면 상단에 보이는 안내 + 다시 받기 */
export const EmailVerifyBanner: React.FC = () => {
  const [message, setMessage] = useState<string | null>(null);
  const [sending, setSending] = useState(false);

  const resend = async () => {
    setSending(true);
    try {
      setMessage(await resendVerification());
    } catch (e) {
      setMessage(e instanceof Error ? e.message : '메일을 보내지 못했어요.');
    } finally {
      setSending(false);
    }
  };

  return (
    <div className="max-w-5xl w-full mx-auto px-5 sm:px-8 lg:px-10 pt-4">
      <div className="p-3 rounded-2xl bg-[#fff8e6] border-2 border-[#ffd98a] flex flex-col sm:flex-row sm:items-center gap-2 text-xs font-bold text-[#7a5a00]">
        <span className="flex items-center gap-1.5 flex-1">
          <MailWarning className="w-4 h-4 flex-shrink-0" />
          {message ?? '이메일 인증을 마쳐야 예매할 수 있어요. 가입할 때 받은 메일의 링크를 눌러 주세요.'}
        </span>
        <button
          onClick={resend}
          disabled={sending}
          className="px-3 py-1.5 rounded-lg bg-white border-2 border-stone-900 text-stone-900 font-black disabled:opacity-60 whitespace-nowrap"
        >
          {sending ? '보내는 중…' : '인증 메일 다시 받기'}
        </button>
      </div>
    </div>
  );
};
