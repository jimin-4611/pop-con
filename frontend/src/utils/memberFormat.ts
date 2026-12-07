/**
 * [M-01][M-03][M-05] 아이디·이메일 형식 규칙. 서버 MemberFormat과 같은 규칙·문구 (최종 판단은 서버).
 */

export const LOGIN_ID_RULE = /^[A-Za-z0-9]{4,20}$/;
export const LOGIN_ID_MESSAGE = '아이디는 영문·숫자 4~20자입니다.';

const EMAIL_RULE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
export const EMAIL_MAX = 100;

/** 이메일 형식 오류 문구. 맞으면 null. 길이를 먼저 본다 */
export function emailError(raw: string): string | null {
  const email = raw.trim();
  if (!email) return '이메일을 입력하세요.';
  if (email.length > EMAIL_MAX) return `이메일은 ${EMAIL_MAX}자 이내입니다.`;
  return EMAIL_RULE.test(email) ? null : '이메일 형식이 아닙니다.';
}
