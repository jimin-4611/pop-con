/**
 * [M-03] 아이디 찾기·비밀번호 재설정 메일, [M-05] 이메일 변경 인증 메일 본문.
 * SignupVerifyMail과 같은 모양이다. 빌드할 때 정적 HTML로 바꿔 src/main/resources/mail/ 에 저장한다
 * (npm run build:mail). {{이름}} 자리는 Spring MailTemplateRenderer가 HTML 이스케이프해서 채운다.
 */
import type { ReactNode } from 'react';
import { slot } from './slot';

export const findIdVars = ['nickname', 'loginId', 'guide', 'link'] as const;
export const passwordResetVars = ['nickname', 'link', 'minutes'] as const;
export const emailChangeVerifyVars = ['nickname', 'link', 'minutes'] as const;

function MailFrame({ children }: { children: ReactNode }) {
  return (
    <html lang="ko">
      <head>
        <meta charSet="utf-8" />
      </head>
      <body style={{ margin: 0, padding: 24, background: '#f6f6f8', fontFamily: "'Apple SD Gothic Neo','Malgun Gothic',sans-serif", color: '#1a1a1a' }}>
        <table role="presentation" width="100%" cellPadding={0} cellSpacing={0}
               style={{ maxWidth: 520, margin: '0 auto', background: '#ffffff', borderRadius: 16 }}>
          <tbody>
            <tr>
              <td style={{ padding: '32px 28px' }}>
                <p style={{ margin: '0 0 8px', fontSize: 22, fontWeight: 800 }}>🍿 팝콘 POP-CON</p>
                {children}
              </td>
            </tr>
          </tbody>
        </table>
      </body>
    </html>
  );
}

function ActionButton({ label }: { label: string }) {
  return (
    <p style={{ margin: '0 0 24px' }}>
      <a href={slot('link')}
         style={{ display: 'inline-block', padding: '12px 22px', background: '#ff3d6e', color: '#ffffff', textDecoration: 'none', borderRadius: 12, fontWeight: 700 }}>
        {label}
      </a>
    </p>
  );
}

function LinkFallback({ withMinutes }: { withMinutes: boolean }) {
  return (
    <>
      <p style={{ margin: '0 0 6px', fontSize: 13, color: '#666' }}>
        {withMinutes ? <>링크는 {slot('minutes')}분 동안만 쓸 수 있어요. </> : null}
        버튼이 안 눌리면 아래 주소를 복사해 열어 주세요.
      </p>
      <p style={{ margin: '0 0 20px', fontSize: 12, color: '#888', wordBreak: 'break-all' }}>{slot('link')}</p>
    </>
  );
}

/** [M-03] 아이디 찾기 */
export function FindIdMail() {
  return (
    <MailFrame>
      <p style={{ margin: '0 0 20px', fontSize: 16 }}>
        <b>{slot('nickname')}</b> 님, 요청하신 아이디를 알려 드려요.
      </p>
      <p style={{ margin: '0 0 12px', fontSize: 15 }}>
        아이디: <b style={{ fontSize: 18, letterSpacing: 1 }}>{slot('loginId')}</b>
      </p>
      <p style={{ margin: '0 0 24px', fontSize: 14, lineHeight: 1.6, color: '#444' }}>{slot('guide')}</p>
      <ActionButton label="팝콘 로그인하기" />
      <LinkFallback withMinutes={false} />
      <p style={{ margin: 0, fontSize: 12, color: '#999' }}>직접 요청하지 않았다면 이 메일은 무시해 주세요. 계정 정보는 바뀌지 않아요.</p>
    </MailFrame>
  );
}

/** [M-03] 비밀번호 재설정 */
export function PasswordResetMail() {
  return (
    <MailFrame>
      <p style={{ margin: '0 0 20px', fontSize: 16 }}>
        <b>{slot('nickname')}</b> 님, 비밀번호 재설정을 요청하셨어요.
      </p>
      <p style={{ margin: '0 0 24px', fontSize: 15, lineHeight: 1.6 }}>
        아래 버튼을 눌러 새 비밀번호를 정해 주세요.<br />
        링크는 한 번만 쓸 수 있어요.
      </p>
      <ActionButton label="비밀번호 재설정하기" />
      <LinkFallback withMinutes />
      <p style={{ margin: 0, fontSize: 12, color: '#999' }}>직접 요청하지 않았다면 이 메일은 무시해 주세요. 비밀번호는 바뀌지 않아요.</p>
    </MailFrame>
  );
}

/** [M-05] 이메일 변경 후 새 주소 인증 */
export function EmailChangeVerifyMail() {
  return (
    <MailFrame>
      <p style={{ margin: '0 0 20px', fontSize: 16 }}>
        <b>{slot('nickname')}</b> 님, 이메일 주소를 바꾸셨어요.
      </p>
      <p style={{ margin: '0 0 24px', fontSize: 15, lineHeight: 1.6 }}>
        아래 버튼을 눌러 새 이메일 주소를 인증해 주세요.<br />
        인증을 마쳐야 다시 예매와 추첨 응모를 할 수 있어요.
      </p>
      <ActionButton label="이메일 인증하기" />
      <LinkFallback withMinutes />
      <p style={{ margin: 0, fontSize: 12, color: '#999' }}>직접 바꾸지 않았다면 바로 비밀번호를 바꾸고 팝콘에 알려 주세요.</p>
    </MailFrame>
  );
}
