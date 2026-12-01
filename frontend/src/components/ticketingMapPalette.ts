const palette: Record<string, string> = {
  ENTRANCE: 'bg-emerald-500 border-emerald-700 text-white',
  EXIT: 'bg-red-500 border-red-700 text-white',
  PATH: 'bg-stone-200 border-stone-300 text-stone-600',
  STAIRS: 'bg-slate-300 border-slate-500 text-slate-800',
  PATH_ARROW_R: 'bg-amber-200 border-amber-400 text-amber-900',
  PATH_ARROW_D: 'bg-amber-200 border-amber-400 text-amber-900',
  PATH_ARROW_L: 'bg-amber-200 border-amber-400 text-amber-900',
  PATH_ARROW_U: 'bg-amber-200 border-amber-400 text-amber-900',
  QUEUE: 'bg-orange-300 border-orange-500 text-orange-950',
  WALL: 'bg-stone-900 border-black text-stone-200',
  SEAT_VIP: 'bg-amber-400 border-amber-600 text-amber-950',
  SEAT_R: 'bg-purple-300 border-purple-500 text-purple-950',
  SEAT_S: 'bg-emerald-300 border-emerald-500 text-emerald-950',
  SEAT_STD: 'bg-blue-200 border-blue-400 text-blue-950',
  SEAT_WHEELCHAIR: 'bg-cyan-200 border-cyan-500 text-cyan-950',
  BOOTH_MERCH: 'bg-rose-400 border-rose-600 text-white',
  BOOTH_PHOTO: 'bg-yellow-400 border-yellow-600 text-stone-950',
  BOOTH_KIOSK: 'bg-indigo-300 border-indigo-600 text-indigo-950',
  CAFE_TABLE: 'bg-amber-300 border-amber-600 text-amber-950',
  STAGE: 'bg-purple-950 border-amber-400 text-amber-300',
  BOOTH_GACHA: 'bg-pink-300 border-pink-500 text-pink-950',
  RESTROOM: 'bg-slate-300 border-slate-500 text-slate-800',
  CONSOLE: 'bg-indigo-200 border-indigo-500 text-indigo-950',
  STANDING: 'bg-amber-100 border-amber-400 text-amber-950',
};

export const tilePalette = (type: string) => palette[type.toUpperCase()];

/** [T-02] 큰 배치도에서 가격대별 좌석 색. 비싼 가격대부터 차례로 쓴다 */
const priceTierPalette = [
  'bg-amber-400 border-amber-600 text-amber-950',
  'bg-purple-300 border-purple-500 text-purple-950',
  'bg-emerald-300 border-emerald-500 text-emerald-950',
  'bg-blue-200 border-blue-400 text-blue-950',
  'bg-rose-300 border-rose-500 text-rose-950',
  'bg-cyan-200 border-cyan-500 text-cyan-950',
  'bg-lime-200 border-lime-500 text-lime-950',
  'bg-orange-200 border-orange-400 text-orange-950',
];
export const priceTierClass = (tier: number) => priceTierPalette[tier] ?? 'bg-stone-100 border-stone-400 text-stone-800';

/** 이전 저장본은 좌석의 종류를 저장하지 않으므로 기존 좌석명의 등급 표기를 이용한다. */
export function seatPalette(name: string) {
  const label = name.trim().toUpperCase();
  if (/^휠체어|^WHEELCHAIR(?:\b|_)/u.test(label)) return palette.SEAT_WHEELCHAIR;
  if (/^일반|^STD(?:\b|_)/u.test(label)) return palette.SEAT_STD;
  if (/^V?VIP(?:\b|_|석)/u.test(label)) return palette.SEAT_VIP;
  if (/^R(?:[\s_(-]|석|$)/u.test(label)) return palette.SEAT_R;
  if (/^S(?:[\s_(-]|석|$)/u.test(label)) return palette.SEAT_S;
  return 'bg-amber-100 border-amber-300 text-amber-950';
}
