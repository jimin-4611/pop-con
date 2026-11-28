import React, { useState } from 'react';
import { AlertCircle, UserPlus, LogIn } from 'lucide-react';
import { CurrentUser } from '../types';
import { cancelSocialPending, confirmSocialPending, SocialPending } from '../api/auth';

/**
 * [M-09] 소셜 가입·로그인 구분 확인.
 *  - 회원가입에서 눌렀는데 이미 가입된 계정: "이미 가입된 계정이에요. 로그인할까요?"
 *  - 로그인에서 눌렀는데 가입 안 된 계정: "가입되지 않은 계정이에요. 가입할까요?"
 */
interface SocialPendingDialogProps {
  pending: SocialPending;
  onConfirmed: (user: CurrentUser) => void;
  onClose: () => void;
}

const PROVIDER_LABEL: Record<SocialPending['provider'], string> = {
  KAKAO: '카카오',
  NAVER: '네이버',
  GOOGLE: 'Google',
};

export const SocialPendingDialog: React.FC<SocialPendingDialogProps> = ({ pending, onConfirmed, onClose }) => {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const provider = PROVIDER_LABEL[pending.provider];
  const already = pending.type === 'ALREADY_REGISTERED';
  const who = pending.nickname ? `${pending.nickname} 님의 ` : '';

  const confirm = async () => {
    setBusy(true);
    setError(null);
    try {
      onConfirmed(await confirmSocialPending());
    } catch (e) {
      setError(e instanceof Error ? e.message : '처리하지 못했어요. 다시 시도해 주세요.');
      setBusy(false);
    }
  };

  const cancel = () => {
    cancelSocialPending().catch(() => undefined);
    onClose();
  };

  return (
    <div className="fixed inset-0 z-[70] bg-stone-950/70 backdrop-blur-md flex items-center justify-center p-4">
      <div className="bg-white border-2 border-stone-900 rounded-3xl max-w-sm w-full p-6 space-y-4" role="dialog" aria-modal="true">
        <div className="w-12 h-12 rounded-2xl bg-amber-100 flex items-center justify-center">
          {already ? <LogIn className="w-6 h-6 text-amber-600" /> : <UserPlus className="w-6 h-6 text-amber-600" />}
        </div>
        <div className="space-y-1.5">
          <h2 className="text-lg font-black text-stone-950">
            {already ? '이미 가입된 계정이에요' : '가입되지 않은 계정이에요'}
          </h2>
          <p className="text-xs text-stone-600 font-medium leading-relaxed">
            {already
              ? `${who}${provider} 계정은 이미 팝콘에 가입되어 있어요. 이 계정으로 로그인할까요?`
              : `${who}${provider} 계정으로 가입한 적이 없어요. 이 계정으로 새로 가입할까요?`}
          </p>
        </div>

        {error && (
          <div className="flex items-start gap-2 p-3 rounded-xl bg-rose-50 border border-rose-200 text-xs font-bold text-rose-700">
            <AlertCircle className="w-4 h-4 flex-shrink-0 mt-0.5" />
            <span>{error}</span>
          </div>
        )}

        <div className="grid grid-cols-2 gap-2">
          <button
            type="button"
            onClick={cancel}
            disabled={busy}
            className="py-2.5 rounded-xl border-2 border-stone-300 text-xs font-black text-stone-600 hover:bg-stone-100 disabled:opacity-50"
          >
            {already ? '로그인 안 함' : '가입 안 함'}
          </button>
          <button
            type="button"
            onClick={confirm}
            disabled={busy}
            className="py-2.5 rounded-xl bg-stone-900 text-amber-300 text-xs font-black hover:bg-stone-800 disabled:opacity-50"
          >
            {busy ? '처리 중...' : already ? '로그인하기' : '가입하기'}
          </button>
        </div>
      </div>
    </div>
  );
};
