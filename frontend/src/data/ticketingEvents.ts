export interface TicketingEvent {
  id: string;
  title: string;
  category: string;
  venue: string;
  opensAt: string;
  closesAt: string;
  imageUrl: string;
  price: string;
}

// T-18 화면 확인용 일정. 실제 행사·예매 API 연결 시 교체한다.
export function createTicketingExamples(): TicketingEvent[] {
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());
  function time(dayOffset: number, hour: number) {
    const date = new Date(today + 'T00:00:00+09:00');
    date.setTime(date.getTime() + dayOffset * 86_400_000 + hour * 3_600_000);
    return date.toISOString();
  }
  return [
    { id: 'musical', title: '뮤지컬 데스노트 스페셜', category: '뮤지컬', venue: '디큐브 링크아트센터',
      opensAt: time(-1, 14), closesAt: time(1, 23),
      imageUrl: 'https://images.unsplash.com/photo-1507676184212-d03ab07a01bf?auto=format&fit=crop&w=700&q=80', price: '90,000원부터' },
    { id: 'concert', title: '한겨울의 라이브 콘서트', category: '콘서트', venue: '올림픽공원 올림픽홀',
      opensAt: time(-1, 18), closesAt: time(2, 23),
      imageUrl: 'https://images.unsplash.com/photo-1533174072545-7a4b6ad7a6c3?auto=format&fit=crop&w=700&q=80', price: '88,000원부터' },
    { id: 'monet', title: '모네 인사이드 특별 야간전', category: '전시', venue: '그라운드시소 명동',
      opensAt: time(0, 23), closesAt: time(7, 23),
      imageUrl: './images/monet_exhibit.jpg', price: '25,000원' },
    { id: 'loopy', title: '잔망루피 윈터 팝업스토어', category: '팝업스토어', venue: '성수 에스팩토리',
      opensAt: time(1, 13), closesAt: time(5, 23),
      imageUrl: './images/loopy_winter.jpg', price: '무료' },
    { id: 'ghibli', title: '지브리의 세계 특별 관람회', category: '전시', venue: '용산 아이파크몰',
      opensAt: time(2, 14), closesAt: time(9, 23),
      imageUrl: './images/ghibli_exhibit.jpg', price: '30,000원' },
    { id: 'theatre', title: '겨울 소극장 페스티벌', category: '연극', venue: '대학로 아트센터',
      opensAt: time(4, 18), closesAt: time(12, 23),
      imageUrl: 'https://images.unsplash.com/photo-1460723237483-7a6dc9d0b212?auto=format&fit=crop&w=700&q=80', price: '40,000원부터' },
  ];
}
