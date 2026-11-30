import type { FocusEvent } from 'react';
import { Plus, Trash2 } from 'lucide-react';

/** 날짜 하루 안의 시간대 한 줄 (일반예매 방문 시간대, 티켓팅 공연 회차) */
export interface TimeSlot {
  id: string;
  date: string;
  startsAt: string;
  endsAt: string;
  /** [P] 이 회차 출연진 (비워도 된다) */
  cast?: string;
}

/** 회차 출연진 최대 글자 수 (서버 Policy.SCHEDULE_CAST_MAX_LENGTH) */
export const CAST_MAX_LENGTH = 500;

export interface ReservationSlot extends TimeSlot {
  capacity: string;
}

export function isValidReservationSlot(slot: ReservationSlot) {
  return Boolean(slot.date && slot.startsAt && slot.endsAt
    && slot.startsAt < slot.endsAt && /^[1-9]\d*$/.test(slot.capacity)
    && Number.isSafeInteger(Number(slot.capacity)));
}

/** 날짜·시작 순. 날짜나 시작이 빈 줄은 입력한 순서대로 뒤에 둔다 */
export function sortSlots<T extends TimeSlot>(slots: T[]) {
  const key = (slot: T) => slot.date && slot.startsAt ? `${slot.date}T${slot.startsAt}` : '￿';
  return [...slots].sort((a, b) => key(a) < key(b) ? -1 : key(a) > key(b) ? 1 : 0);
}

const KINDS = {
  visit: {
    title: '방문 시간대와 정원', add: '시간대 추가', empty: '예약받을 날짜와 시간대를 추가하세요.',
    item: (n: number) => `시간대 ${n}`, date: '방문 날짜', sorted: false,
    grid: 'lg:grid-cols-[1.3fr_1fr_1fr_1fr_auto]',
  },
  round: {
    title: '공연 회차', add: '회차 추가', empty: '공연 날짜와 시각을 회차로 추가하세요.',
    item: (n: number) => `${n}회차`, date: '공연 날짜', sorted: true,
    grid: 'lg:grid-cols-[1.3fr_1fr_1fr_auto]',
  },
};

export function ReservationSlotsEditor<T extends TimeSlot>({
  kind, slots, onChange, newSlot, problemOf, lockFirst = false, maxCount,
}: {
  kind: keyof typeof KINDS;
  slots: T[];
  onChange: (slots: T[]) => void;
  /** 추가할 줄. previous는 지금 마지막 줄 (없으면 undefined) */
  newSlot: (previous?: T) => T;
  /** 이 줄에서 고쳐야 할 점. 없으면 null */
  problemOf: (slot: T) => string | null;
  /** 첫 줄은 지울 수 없다 (수정 화면의 1회차) */
  lockFirst?: boolean;
  maxCount?: number;
}) {
  const text = KINDS[kind];
  const full = maxCount !== undefined && slots.length >= maxCount;

  function update(id: string, field: keyof Omit<ReservationSlot, 'id'>, value: string) {
    onChange(slots.map(slot => slot.id === id ? { ...slot, [field]: value } : slot));
  }

  // 입력 중에 줄이 움직이지 않게, 포커스가 그 줄을 떠날 때 정렬한다
  function sortIfLeaving(event: FocusEvent<HTMLFieldSetElement>) {
    if (!text.sorted || event.currentTarget.contains(event.relatedTarget)) return;
    const sorted = sortSlots(slots);
    if (sorted.some((slot, index) => slot !== slots[index])) onChange(sorted);
  }

  return (
    <section className="space-y-5 rounded-2xl border border-stone-300 bg-white p-5 sm:p-6" aria-labelledby={`${kind}-slots-title`}>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h3 id={`${kind}-slots-title`} className="text-lg font-bold">{text.title}</h3>
        <button type="button" disabled={full} onClick={() => onChange([...slots, newSlot(slots[slots.length - 1])])}
          className="flex cursor-pointer items-center gap-1.5 rounded-lg bg-stone-900 px-3 py-2 text-sm font-bold text-white disabled:cursor-default disabled:opacity-40">
          <Plus size={16} /> {text.add}
        </button>
      </div>
      {full && <p className="text-xs text-stone-500">{maxCount}개까지 추가할 수 있어요.</p>}
      {!slots.length && <p className="rounded-xl border border-dashed border-stone-300 p-6 text-center text-sm text-stone-500">
        {text.empty}
      </p>}
      {slots.map((slot, index) => {
        const problem = problemOf(slot);
        return (
          <fieldset key={slot.id} onBlur={sortIfLeaving} className="rounded-xl border border-stone-200 p-4">
            <legend className="px-1 text-sm font-bold">{text.item(index + 1)}</legend>
            <div className={`grid grid-cols-1 gap-3 sm:grid-cols-2 ${text.grid}`}>
              <label className="space-y-1 text-xs font-bold">
                <span>{text.date}</span>
                <input type="date" value={slot.date} onChange={event => update(slot.id, 'date', event.target.value)}
                  className="block w-full min-w-0 rounded-lg border border-stone-300 p-2 text-sm" />
              </label>
              <label className="space-y-1 text-xs font-bold">
                <span>시작 시각</span>
                <input type="time" value={slot.startsAt} onChange={event => update(slot.id, 'startsAt', event.target.value)}
                  className="block w-full rounded-lg border border-stone-300 p-2 text-sm" />
              </label>
              <label className="space-y-1 text-xs font-bold">
                <span>종료 시각</span>
                <input type="time" value={slot.endsAt} onChange={event => update(slot.id, 'endsAt', event.target.value)}
                  className="block w-full rounded-lg border border-stone-300 p-2 text-sm" />
              </label>
              {'capacity' in slot && typeof slot.capacity === 'string' && <label className="space-y-1 text-xs font-bold">
                <span>예약 정원</span>
                <input type="number" min="1" step="1" value={slot.capacity}
                  onChange={event => update(slot.id, 'capacity', event.target.value)}
                  className="block w-full rounded-lg border border-stone-300 p-2 text-sm" />
              </label>}
              {!(lockFirst && index === 0) && <button type="button" aria-label={`${text.item(index + 1)} 삭제`}
                onClick={() => onChange(slots.filter(item => item.id !== slot.id))}
                className="self-end justify-self-start rounded-lg p-2 text-stone-500 hover:bg-stone-100">
                <Trash2 size={18} />
              </button>}
            </div>
            <label className="mt-3 block space-y-1 text-xs font-bold">
              <span>출연진 <span className="font-normal text-stone-500">(선택)</span></span>
              <input type="text" maxLength={CAST_MAX_LENGTH} value={slot.cast ?? ''} placeholder="예: 홍길동, 김철수"
                onChange={event => update(slot.id, 'cast', event.target.value)}
                className="block w-full rounded-lg border border-stone-300 p-2 text-sm" />
            </label>
            {problem && <p className="mt-3 text-xs text-stone-500">{problem}</p>}
          </fieldset>
        );
      })}
    </section>
  );
}
