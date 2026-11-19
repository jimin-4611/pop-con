/**
 * 전화번호: DB에는 숫자만 저장하고, 화면에서만 '-'를 붙여 보여 준다.
 * (member.phone, partner_request.contact)
 */

/** 숫자만 남긴다 (최대 11자리) */
export function phoneDigits(value: string): string {
  return value.replace(/[^0-9]/g, '').slice(0, 11);
}

/**
 * 숫자를 '-' 붙인 모양으로. 입력 중인 일부 숫자도 자연스럽게 보이게 한다.
 *  - 휴대폰·일반 지역번호: 010-1234-5678, 031-123-4567
 *  - 서울: 02-123-4567, 02-1234-5678
 *  - 대표번호(15xx·16xx·18xx): 1588-1234
 */
export function formatPhone(value: string | null | undefined): string {
  const d = phoneDigits(value ?? '');
  if (!d) return '';

  // 대표번호 1588-1234
  if (/^1[5-9]/.test(d)) {
    return d.length <= 4 ? d : `${d.slice(0, 4)}-${d.slice(4, 8)}`;
  }

  // 서울 02
  if (d.startsWith('02')) {
    if (d.length <= 2) return d;
    if (d.length <= 5) return `${d.slice(0, 2)}-${d.slice(2)}`;
    if (d.length <= 9) return `${d.slice(0, 2)}-${d.slice(2, 5)}-${d.slice(5)}`;
    return `${d.slice(0, 2)}-${d.slice(2, 6)}-${d.slice(6, 10)}`;
  }

  // 그 외 (010, 031 등 3자리 앞번호)
  if (d.length <= 3) return d;
  if (d.length <= 6) return `${d.slice(0, 3)}-${d.slice(3)}`;
  if (d.length <= 10) return `${d.slice(0, 3)}-${d.slice(3, 6)}-${d.slice(6)}`;
  return `${d.slice(0, 3)}-${d.slice(3, 7)}-${d.slice(7, 11)}`;
}
