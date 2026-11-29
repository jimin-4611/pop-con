/**
 * 메일 템플릿 목록. 키는 Spring MailService.enqueue(..., template, ...)에 넘기는 이름이고,
 * 결과 파일은 src/main/resources/<키>.html 이다.
 * 새 메일을 추가하면 여기에 등록하고 npm run build:mail 을 실행한다.
 */
import type { ReactElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { SignupVerifyMail, signupVerifyVars } from './SignupVerifyMail';
import {
  EmailChangeVerifyMail, emailChangeVerifyVars, FindIdMail, findIdVars, PasswordResetMail, passwordResetVars,
} from './AccountMails';

interface MailTemplate {
  element: ReactElement;
  vars: readonly string[];
}

const templates: Record<string, MailTemplate> = {
  'mail/signup-verify': { element: <SignupVerifyMail />, vars: signupVerifyVars },
  // [M-03] 아이디 찾기·비밀번호 재설정, [M-05] 이메일 변경 인증
  'mail/find-id': { element: <FindIdMail />, vars: findIdVars },
  'mail/password-reset': { element: <PasswordResetMail />, vars: passwordResetVars },
  'mail/email-change-verify': { element: <EmailChangeVerifyMail />, vars: emailChangeVerifyVars },
};

const HEADER = '<!-- 자동 생성 파일입니다. 직접 고치지 말고 frontend/src/mail/ 를 고친 뒤 npm run build:mail 을 실행하세요. -->';

export function renderMailTemplates(): { name: string; html: string }[] {
  return Object.entries(templates).map(([name, { element, vars }]) => {
    const html = `<!DOCTYPE html>\n${HEADER}\n${renderToStaticMarkup(element)}\n`;
    for (const v of vars) {
      if (!html.includes(`{{${v}}}`)) throw new Error(`${name}: {{${v}}} 자리가 없습니다.`);
    }
    return { name, html };
  });
}
