import type { TimeSlot } from './ReservationSlotsEditor';
import { newId } from '../utils/newId';

/** [P] 행사 등록 예매 방식과 새 티켓팅 폼의 기본값. React 없이 테스트할 수 있게 순수 함수로 둔다 */
export type RegistrationMode = 'ticketing' | 'general';

export const REGISTRATION_MODES: { mode: RegistrationMode; label: string; hint: string }[] = [
  { mode: 'ticketing', label: '티켓팅', hint: '티켓 오픈 시각과 좌석 배치 설정' },
  { mode: 'general', label: '일반예매', hint: '방문 시간대와 정원 설정' },
];

// 서버 시각 기준(Asia/Seoul)과 맞춘다. 서울은 서머타임이 없어 UTC+9 고정
const SEOUL_OFFSET_MS = 9 * 60 * 60 * 1000;
const HOUR_MS = 60 * 60 * 1000;
const DAY_MS = 24 * HOUR_MS;
const DEFAULT_ROUND_TIME = { startsAt: '19:00', endsAt: '21:00' };

/** 티켓 오픈 기본값: 서울 시각으로 다음 정각 (datetime-local 값 YYYY-MM-DDTHH:mm) */
export function nextFullHourInSeoul(now: Date): string {
  const seoul = Math.floor((now.getTime() + SEOUL_OFFSET_MS) / HOUR_MS) * HOUR_MS + HOUR_MS;
  return new Date(seoul).toISOString().slice(0, 16);
}

/** 판매 종료 기본값: 가장 늦은 회차의 시작. 날짜·시작이 다 찬 회차가 없으면 '' */
export function lastRoundStart(rounds: TimeSlot[]): string {
  return rounds.reduce((latest, round) => {
    if (!round.date || !round.startsAt) return latest;
    const startsAt = `${round.date}T${round.startsAt}`;
    return startsAt > latest ? startsAt : latest;
  }, '');
}

function nextDay(date: string) {
  return new Date(Date.parse(`${date}T00:00:00Z`) + DAY_MS).toISOString().slice(0, 10);
}

/**
 * 새 회차 한 줄. 첫 줄은 행사 시작일 19:00~21:00, 그다음은 직전 회차 시각을 다음 날로 옮긴다.
 * 다음 날이 행사 기간 밖이면 날짜를 비워 두어 회차 검사 문구가 고칠 곳을 알려 준다.
 */
export function nextRound(previous: TimeSlot | undefined, startDate: string, endDate: string): TimeSlot {
  if (!previous) return { id: newId(), date: startDate, ...DEFAULT_ROUND_TIME };
  const date = previous.date ? nextDay(previous.date) : '';
  const inPeriod = Boolean(date && startDate && endDate && date >= startDate && date <= endDate);
  return { id: newId(), date: inPeriod ? date : '', startsAt: previous.startsAt, endsAt: previous.endsAt };
}

/**
 * 행사 시작일을 바꾸면, 첫 회차 날짜가 비었거나 예전 시작일 그대로일 때만 따라 바꾼다.
 * 날짜 칸은 연도를 칠 때마다 값이 바뀌므로 "비었을 때만" 채우면 중간 값에 멈춘다.
 */
export function followStartDate(rounds: TimeSlot[], previousStart: string, startDate: string): TimeSlot[] {
  const [first, ...rest] = rounds;
  if (!first || (first.date && first.date !== previousStart)) return rounds;
  return [{ ...first, date: startDate }, ...rest];
}
