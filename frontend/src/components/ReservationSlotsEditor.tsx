import { Plus, Trash2 } from 'lucide-react';

export interface ReservationSlot {
  id: string;
  date: string;
  startsAt: string;
  endsAt: string;
  capacity: string;
}

export function isValidReservationSlot(slot: ReservationSlot) {
  return Boolean(slot.date && slot.startsAt && slot.endsAt
    && slot.startsAt < slot.endsAt && /^[1-9]\d*$/.test(slot.capacity)
    && Number.isSafeInteger(Number(slot.capacity)));
}

export function ReservationSlotsEditor({ slots, onChange }: {
  slots: ReservationSlot[];
  onChange: (slots: ReservationSlot[]) => void;
}) {
  function update(id: string, field: keyof Omit<ReservationSlot, 'id'>, value: string) {
    onChange(slots.map(slot => slot.id === id ? { ...slot, [field]: value } : slot));
  }

  return (
    <section className="space-y-5 rounded-2xl border border-stone-300 bg-white p-5 sm:p-6" aria-labelledby="reservation-slots-title">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h3 id="reservation-slots-title" className="text-lg font-bold">방문 시간대와 정원</h3>
        <button type="button" onClick={() => onChange([...slots, {
          id: crypto.randomUUID(), date: '', startsAt: '', endsAt: '', capacity: '',
        }])} className="flex cursor-pointer items-center gap-1.5 rounded-lg bg-stone-900 px-3 py-2 text-sm font-bold text-white">
          <Plus size={16} /> 시간대 추가
        </button>
      </div>
      {!slots.length && <p className="rounded-xl border border-dashed border-stone-300 p-6 text-center text-sm text-stone-500">
        예약받을 날짜와 시간대를 추가하세요.
      </p>}
      {slots.map((slot, index) => (
        <fieldset key={slot.id} className="rounded-xl border border-stone-200 p-4">
          <legend className="px-1 text-sm font-bold">시간대 {index + 1}</legend>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-[1.3fr_1fr_1fr_1fr_auto]">
            <label className="space-y-1 text-xs font-bold">
              <span>방문 날짜</span>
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
            <label className="space-y-1 text-xs font-bold">
              <span>예약 정원</span>
              <input type="number" min="1" step="1" value={slot.capacity}
                onChange={event => update(slot.id, 'capacity', event.target.value)}
                className="block w-full rounded-lg border border-stone-300 p-2 text-sm" />
            </label>
            <button type="button" aria-label={`시간대 ${index + 1} 삭제`}
              onClick={() => onChange(slots.filter(item => item.id !== slot.id))}
              className="self-end justify-self-start rounded-lg p-2 text-stone-500 hover:bg-stone-100">
              <Trash2 size={18} />
            </button>
          </div>
          {!isValidReservationSlot(slot) && <p className="mt-3 text-xs text-stone-500">
            날짜·시각·정원을 입력하세요. 종료는 시작보다 늦게, 정원은 1명 이상으로 설정하세요.
          </p>}
        </fieldset>
      ))}
    </section>
  );
}
