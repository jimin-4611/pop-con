/**
 * [T-07][T-21] 결제창 실패로 돌아온 주소(?payment=fail&code=&message=)의 안내 문구.
 * 주소의 message는 누구나 링크에 넣을 수 있어서(가짜 환불 전화번호 등) 그대로 보여 주지 않고, 알려진 오류 코드만 정해 둔 문구로 바꾼다.
 */

export const PAYMENT_FAIL_DEFAULT = '결제가 완료되지 않았어요.';

const knownFailures: Record<string, string> = {
  PAY_PROCESS_CANCELED: '결제를 취소했어요.',
  PAY_PROCESS_ABORTED: '결제가 중단됐어요.',
  REJECT_CARD_COMPANY: '카드사에서 결제를 거절했어요.',
};

export function paymentFailText(code: string | null): string {
  return (code && Object.hasOwn(knownFailures, code) ? knownFailures[code] : null) ?? PAYMENT_FAIL_DEFAULT;
}
