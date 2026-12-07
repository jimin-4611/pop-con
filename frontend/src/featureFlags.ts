/**
 * 아직 열지 않은 기능. 화면의 버튼·메뉴는 남기고 "준비 중"으로 막는다 (서버 기능은 그대로).
 * true로 바꾸면 다시 켜진다.
 * - groupBooking: [T-20] 그룹 예매 (동행 버튼, 같이 고르기, 친구와 함께 예매, 초대 링크)
 * - gatherings: [G] 동행 모임 (언제 볼래?)
 * - waitlist: [W] 취소표 대기 신청 (꺼도 ?tab=waitlist 화면의 추첨 응모·당첨 결제는 열려 있다)
 */
export const FEATURES = {
  groupBooking: false,
  gatherings: false,
  waitlist: false,
} as const;

export const COMING_SOON = '준비 중';
