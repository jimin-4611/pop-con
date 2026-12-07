/**
 * [M-09][M-05] 소셜 로그인·계정 연결에서 돌아온 주소(?socialError= / ?socialLinked= / ?socialLinkError=)의 안내 문구.
 * 주소의 문구는 누구나 링크에 넣을 수 있어서 그대로 보여 주지 않고, 서버가 보내는 문구(SocialLoginService 등)만
 * 정해 둔 문구로 바꾼다. 모르는 값은 기본 문구로 보여 준다 (paymentFail.ts와 같은 방식).
 */

import { SOCIAL_LABEL } from '../api/account';

const providerNames = Object.values(SOCIAL_LABEL);

export const SOCIAL_LOGIN_FAIL_DEFAULT = '소셜 로그인을 마치지 못했어요. 다시 시도해 주세요.';
export const SOCIAL_LINK_FAIL_DEFAULT = '소셜 계정을 연결하지 못했어요. 다시 시도해 주세요.';

const ALREADY_REGISTERED_EMAIL = /^이미 가입된 이메일\(.*\)입니다\. 아이디로 로그인한 뒤 내 정보에서 소셜 계정을 연결해 주세요\.$/;

const knownLoginErrors = new Set([
  SOCIAL_LOGIN_FAIL_DEFAULT,
  '소셜 계정 정보를 받지 못했어요. 다시 시도해 주세요.',
  '탈퇴했거나 사용할 수 없는 계정입니다.',
  '잠시 후 다시 시도해 주세요.',
]);

const knownLinkErrors = new Set([
  '연결하는 동안 로그인 상태가 바뀌었어요. 다시 로그인한 뒤 시도해 주세요.',
  '소셜 계정 정보를 받지 못했어요. 다시 시도해 주세요.',
  '탈퇴했거나 사용할 수 없는 계정입니다.',
  '이용이 제한된 계정은 소셜 계정을 연결할 수 없어요.',
  ...providerNames.flatMap(name => [
    `이미 다른 팝콘 계정에 연결된 ${name} 계정이에요. 그 계정에서 연결을 끊은 뒤 다시 시도해 주세요.`,
    `이미 다른 ${name} 계정이 연결돼 있어요. 연결을 끊은 뒤 다시 시도해 주세요.`,
    `이미 연결된 ${name} 계정이에요.`,
  ]),
]);

/** ?socialError= → 로그인 창 오류 문구. 이메일이 든 안내는 주소의 이메일을 빼고 보여 준다 */
export function socialErrorText(message: string | null): string {
  if (!message) return SOCIAL_LOGIN_FAIL_DEFAULT;
  if (ALREADY_REGISTERED_EMAIL.test(message)) {
    return '이미 가입된 이메일이에요. 아이디로 로그인한 뒤 내 정보에서 소셜 계정을 연결해 주세요.';
  }
  return knownLoginErrors.has(message) ? message : SOCIAL_LOGIN_FAIL_DEFAULT;
}

export interface SocialLinkResult {
  ok: boolean;
  text: string;
}

/** ?socialLinked=KAKAO / ?socialLinkError= → 내 정보 화면 안내. 연결 결과가 없거나 모르는 소셜 서비스면 null */
export function socialLinkResultFrom(params: URLSearchParams): SocialLinkResult | null {
  const linked = params.get('socialLinked');
  if (linked !== null) {
    if (!Object.hasOwn(SOCIAL_LABEL, linked)) return null;
    const label = SOCIAL_LABEL[linked as keyof typeof SOCIAL_LABEL];
    return { ok: true, text: `${label} 계정을 연결했어요. 이제 ${label} 로그인으로도 들어올 수 있어요.` };
  }
  const failed = params.get('socialLinkError');
  if (failed !== null) return { ok: false, text: knownLinkErrors.has(failed) ? failed : SOCIAL_LINK_FAIL_DEFAULT };
  return null;
}
