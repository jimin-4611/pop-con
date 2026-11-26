/**
 * [M-10] 가입 인증 메일 본문.
 * 메일 앱은 JS·외부 CSS를 쓰지 못하므로, 빌드할 때 정적 HTML로 바꿔 src/main/resources/mail/ 에 저장한다
 * (npm run build:mail). {{이름}} 자리는 Spring MailTemplateRenderer가 HTML 이스케이프해서 채운다.
 * 스타일은 인라인으로만 쓴다.
 */
import { slot } from './slot';

export const signupVerifyVars = ['nickname', 'link', 'minutes'] as const;

export function SignupVerifyMail() {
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
                <p style={{ margin: '0 0 20px', fontSize: 16 }}>
                  <b>{slot('nickname')}</b> 님, 가입해 주셔서 고마워요.
                </p>
                <p style={{ margin: '0 0 24px', fontSize: 15, lineHeight: 1.6 }}>
                  아래 버튼을 눌러 이메일 인증을 마쳐 주세요.<br />
                  인증을 마쳐야 예매와 추첨 응모를 할 수 있어요.
                </p>
                <p style={{ margin: '0 0 24px' }}>
                  <a href={slot('link')}
                     style={{ display: 'inline-block', padding: '12px 22px', background: '#ff3d6e', color: '#ffffff', textDecoration: 'none', borderRadius: 12, fontWeight: 700 }}>
                    이메일 인증하기
                  </a>
                </p>
                <p style={{ margin: '0 0 6px', fontSize: 13, color: '#666' }}>
                  링크는 {slot('minutes')}분 동안만 쓸 수 있어요. 버튼이 안 눌리면 아래 주소를 복사해 열어 주세요.
                </p>
                <p style={{ margin: '0 0 20px', fontSize: 12, color: '#888', wordBreak: 'break-all' }}>{slot('link')}</p>
                <p style={{ margin: 0, fontSize: 12, color: '#999' }}>직접 가입하지 않았다면 이 메일은 무시해 주세요.</p>
              </td>
            </tr>
          </tbody>
        </table>
      </body>
    </html>
  );
}
