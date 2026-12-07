// [T-02] 좌석 배치 편집기 옆 패널: 요약·문제, 등급, 구역, 시설, 배치도 크기, 고른 구역·시설의 속성
import { useState } from 'react';
import { Check, ChevronLeft, ChevronRight, CircleAlert, Copy, Plus, Trash2, TriangleAlert } from 'lucide-react';
import { formatSeatPrice } from '../ticketingSeat';
import { SectionForm } from './SectionForm';
import {
  FACILITY_LABELS, FACILITY_NAME_MAX_LENGTH, FACILITY_TYPES, GRADE_NAME_MAX_LENGTH, SEAT_MAP_MAX_COLUMNS, SEAT_PRICE_MAX, SEAT_MAP_MAX_ROWS,
  SECTION_CURVE_MAX, SECTION_MAX_ROW_SEATS, SECTION_MAX_ROWS, SECTION_ROTATION_MAX, floorOf, floorOffset, floorRows,
  facilityLabel, formatWon, isGradeInUse, newId, sectionLabel, sectionSize,
  type FacilityType, type GradeSummary, type ProblemCode, type ProblemTarget, type SeatFacility, type SeatMapAction, type SeatMapDraft, type SeatMapProblem,
  type SeatSection,
} from './model';
import type { Selection } from './SeatMapCanvas';
import { cardClass, ghostButton, iconButton, inputClass, labelClass } from './styles';

type Act = (action: SeatMapAction, group?: string) => void;

/** 점검표 한 줄에 묶어 보여 줄 문제 종류. 문제가 하나도 없으면 통과로 표시한다 */
const checks: { label: string; codes: readonly ProblemCode[] }[] = [
  { label: '예매할 좌석이 있고 한도 안이에요', codes: ['NO_SEATS', 'TOO_MANY_SEATS', 'TOO_MANY_FACILITIES', 'GRID_SIZE'] },
  { label: '겹치거나 배치도 밖으로 나간 것이 없어요', codes: ['OVERLAP', 'OUTSIDE_GRID'] },
  { label: '좌석 이름이 모두 다르고 규칙에 맞아요', codes: ['DUPLICATE_SECTION', 'DUPLICATE_NAME', 'NAME_TOO_LONG', 'ROW_LABEL', 'SEAT_START'] },
  { label: '등급 이름과 가격이 들어 있어요', codes: ['GRADE_NAME', 'PRICE_INVALID', 'FREE_PRICE'] },
  { label: '모든 구역에 들어갈 길이 있어요', codes: ['BLOCKED_SECTION', 'NO_STAIRS'] },
];

/** 누르면 바로 반영되는 숫자 조절 (◀ 값 ▶) */
function Stepper({ label, value, onStep, canDown, canUp }: {
  label: string; value: string; onStep(delta: 1 | -1): void; canDown: boolean; canUp: boolean;
}) {
  return (
    <div className="flex items-center justify-between gap-2">
      <span className="text-xs font-bold text-stone-600">{label}</span>
      <span role="group" aria-label={label} className="flex shrink-0 items-center rounded-lg border border-stone-300 bg-white">
        <button type="button" aria-label={`${label} 줄이기`} disabled={!canDown} onClick={() => onStep(-1)}
          className="grid size-7 cursor-pointer place-items-center rounded-l-lg text-stone-700 hover:bg-stone-100 disabled:cursor-default disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-amber-600">
          <ChevronLeft size={14} />
        </button>
        <span className="min-w-12 px-1 text-center text-sm tabular-nums" aria-live="polite">{value}</span>
        <button type="button" aria-label={`${label} 늘리기`} disabled={!canUp} onClick={() => onStep(1)}
          className="grid size-7 cursor-pointer place-items-center rounded-r-lg text-stone-700 hover:bg-stone-100 disabled:cursor-default disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-amber-600">
          <ChevronRight size={14} />
        </button>
      </span>
    </div>
  );
}

export function SummaryPanel({ summaries, floors, problems, onJump }: {
  summaries: GradeSummary[];
  /** 층을 나눈 배치도일 때 층별 구역·좌석 수 (아래층부터) */
  floors?: { name: string; sections: number; seats: number }[];
  problems: SeatMapProblem[];
  onJump(target: ProblemTarget): void;
}) {
  const [showAll, setShowAll] = useState(false);
  const total = summaries.reduce((sum, item) => sum + item.count, 0);
  const revenue = summaries.reduce((sum, item) => sum + item.revenue, 0);
  const visible = showAll ? problems : problems.slice(0, 6);
  return (
    <section aria-labelledby="seatmap-summary" className={cardClass}>
      <div className="flex items-baseline justify-between gap-2">
        <h3 id="seatmap-summary" className="font-bold">요약</h3>
        <p className="text-sm font-bold tabular-nums">총 {total.toLocaleString('ko-KR')}석</p>
      </div>
      <table className="mt-3 w-full text-left text-sm">
        <thead className="text-xs text-stone-500">
          <tr><th className="pb-1 font-medium">등급</th><th className="pb-1 text-right font-medium">좌석</th><th className="pb-1 text-right font-medium">예상 매출</th></tr>
        </thead>
        <tbody className="tabular-nums">
          {summaries.map(({ grade, count, revenue: gradeRevenue }) => (
            <tr key={grade.id} className="border-t border-stone-100">
              <td className="py-1.5">
                <span className="flex min-w-0 items-center gap-1.5">
                  <span className="size-3 shrink-0 rounded" style={{ backgroundColor: grade.color }} />
                  <span className="truncate">{grade.name || '이름 없는 등급'}</span>
                </span>
                <span className="block pl-[18px] text-xs text-stone-500">{Number.isFinite(grade.price) ? formatSeatPrice(grade.price) : '가격 없음'}</span>
              </td>
              <td className="py-1.5 text-right">{count.toLocaleString('ko-KR')}석</td>
              <td className="py-1.5 text-right">{formatWon(gradeRevenue)}</td>
            </tr>
          ))}
          <tr className="border-t border-stone-200 font-bold">
            <td className="py-1.5">합계</td>
            <td className="py-1.5 text-right">{total.toLocaleString('ko-KR')}석</td>
            <td className="py-1.5 text-right">{formatWon(revenue)}</td>
          </tr>
        </tbody>
      </table>

      {floors && floors.length > 1 && (
        <table className="mt-3 w-full border-t border-stone-100 text-left text-sm">
          <thead className="text-xs text-stone-500">
            <tr><th className="pt-3 pb-1 font-medium">층</th><th className="pt-3 pb-1 text-right font-medium">구역</th><th className="pt-3 pb-1 text-right font-medium">좌석</th></tr>
          </thead>
          <tbody className="tabular-nums">
            {[...floors].reverse().map(floor => (
              <tr key={floor.name} className="border-t border-stone-100">
                <td className="py-1.5">{floor.name}</td>
                <td className="py-1.5 text-right">{floor.sections}개</td>
                <td className="py-1.5 text-right">{floor.seats.toLocaleString('ko-KR')}석</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      <ul aria-label="점검표" className="mt-3 space-y-1 border-t border-stone-100 pt-3 text-xs">
        {checks.map(check => {
          const found = problems.filter(problem => check.codes.includes(problem.code));
          const failed = found.some(problem => problem.severity === 'error');
          const Icon = !found.length ? Check : failed ? CircleAlert : TriangleAlert;
          return (
            <li key={check.label} className={`flex items-start gap-1.5 ${!found.length ? 'text-emerald-700' : failed ? 'text-rose-800' : 'text-amber-800'}`}>
              <Icon size={14} className="mt-px shrink-0" aria-hidden />
              <span className="min-w-0 flex-1">{check.label}</span>
              <span className="shrink-0 font-bold">{found.length ? `확인 ${found.length}` : '통과'}</span>
            </li>
          );
        })}
      </ul>

      {problems.length > 0 && (
        <div className="mt-3 space-y-1.5">
          <h4 className="text-xs font-bold text-stone-600">확인할 것 {problems.length}개</h4>
          <ul className="space-y-1.5">
            {visible.map((problem, index) => {
              const error = problem.severity === 'error';
              const Icon = error ? CircleAlert : TriangleAlert;
              return (
                <li key={`${problem.code}-${index}`}
                  className={`flex items-start gap-2 rounded-lg border px-2.5 py-2 text-xs ${error ? 'border-rose-200 bg-rose-50 text-rose-900' : 'border-amber-200 bg-amber-50 text-amber-950'}`}>
                  <Icon size={14} className="mt-0.5 shrink-0" aria-label={error ? '고쳐야 해요' : '확인해 주세요'} />
                  <span className="min-w-0 flex-1 break-words">{problem.message}</span>
                  {problem.target && (
                    <button type="button" onClick={() => onJump(problem.target!)}
                      className="shrink-0 cursor-pointer font-bold underline underline-offset-2">보기</button>
                  )}
                </li>
              );
            })}
          </ul>
          {problems.length > visible.length && (
            <button type="button" onClick={() => setShowAll(true)} className="cursor-pointer text-xs text-stone-600 underline underline-offset-2">
              {problems.length - visible.length}개 더 보기
            </button>
          )}
        </div>
      )}
    </section>
  );
}

export function GradePanel({ draft, summaries, act, endGroup }: {
  draft: SeatMapDraft; summaries: GradeSummary[]; act: Act; endGroup(): void;
}) {
  const [deleting, setDeleting] = useState<{ id: string; replaceWith: string } | null>(null);
  const counts = new Map(summaries.map(item => [item.grade.id, item.count]));
  return (
    <section aria-labelledby="seatmap-grades" className={cardClass}>
      <div className="flex items-center justify-between gap-2">
        <h3 id="seatmap-grades" className="font-bold">등급</h3>
        <button type="button" className={ghostButton} onClick={() => act({ type: 'addGrade', id: newId('g', draft.grades) })}>
          <Plus size={14} />등급 추가
        </button>
      </div>
      <ul className="mt-3 space-y-2">
        {draft.grades.map(grade => {
          const count = counts.get(grade.id) ?? 0;
          const needsPrice = count > 0 && grade.price === 0;
          const inUse = isGradeInUse(draft, grade.id);
          const others = draft.grades.filter(other => other.id !== grade.id);
          return (
            <li key={grade.id} className="space-y-2 rounded-xl border border-stone-200 p-2.5">
              <div className="flex items-center gap-2">
                <input type="color" value={grade.color} aria-label={`${grade.name} 색`}
                  onChange={e => act({ type: 'updateGrade', id: grade.id, patch: { color: e.target.value } }, `grade-color-${grade.id}`)}
                  onBlur={endGroup} className="size-8 shrink-0 cursor-pointer rounded border border-stone-300 bg-white p-0.5" />
                <input value={grade.name} maxLength={GRADE_NAME_MAX_LENGTH} aria-label="등급 이름" placeholder="VIP석"
                  onChange={e => act({ type: 'updateGrade', id: grade.id, patch: { name: e.target.value } }, `grade-name-${grade.id}`)}
                  onBlur={endGroup} className={inputClass} />
                <button type="button" aria-label={`${grade.name} 등급 삭제`} disabled={draft.grades.length <= 1} className={iconButton}
                  onClick={() => (inUse ? setDeleting({ id: grade.id, replaceWith: others[0]?.id ?? '' }) : act({ type: 'deleteGrade', id: grade.id }))}>
                  <Trash2 size={14} />
                </button>
              </div>
              <div className="flex items-center gap-2">
                <label className="flex min-w-0 flex-1 items-center gap-1.5 text-xs font-bold text-stone-600">
                  <span className="shrink-0">가격</span>
                  <input id={`seatmap-grade-price-${grade.id}`} type="number" inputMode="numeric" min={0} max={SEAT_PRICE_MAX} step="any"
                    value={Number.isFinite(grade.price) ? grade.price : ''}
                    onChange={e => act({ type: 'updateGrade', id: grade.id, patch: { price: e.target.value === '' ? Number.NaN : Number(e.target.value) } }, `grade-price-${grade.id}`)}
                    onBlur={endGroup}
                    className={`${inputClass} ${needsPrice ? 'border-amber-500 bg-amber-50 ring-2 ring-amber-200' : ''}`} />
                  <span className="shrink-0">원</span>
                </label>
                <span className="shrink-0 text-xs tabular-nums text-stone-500">{count.toLocaleString('ko-KR')}석</span>
              </div>
              {needsPrice && <p className="text-xs text-amber-800">가격을 넣어 주세요. 0원이면 무료로 팔려요.</p>}
              {deleting?.id === grade.id && (
                <div className="space-y-2 rounded-lg bg-stone-50 p-2 text-xs">
                  <p>이 등급을 쓰는 좌석이 있어요. 어느 등급으로 바꿀까요?</p>
                  <div className="flex gap-2">
                    <select aria-label="바꿀 등급" value={deleting.replaceWith} onChange={e => setDeleting({ id: grade.id, replaceWith: e.target.value })} className={inputClass}>
                      {others.map(other => <option key={other.id} value={other.id}>{other.name || '이름 없는 등급'}</option>)}
                    </select>
                    <button type="button" className={ghostButton}
                      onClick={() => { act({ type: 'deleteGrade', id: grade.id, replaceWith: deleting.replaceWith }); setDeleting(null); }}>
                      바꾸고 삭제
                    </button>
                    <button type="button" className={ghostButton} onClick={() => setDeleting(null)}>취소</button>
                  </div>
                </div>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}

export function SectionPanel({ draft, seatCounts, selection, onSelect, act }: {
  draft: SeatMapDraft;
  seatCounts: Map<string, number>;
  selection: Selection;
  onSelect(selection: Selection): void;
  act: Act;
}) {
  const [adding, setAdding] = useState(false);
  const grades = new Map(draft.grades.map(grade => [grade.id, grade]));
  return (
    <section aria-labelledby="seatmap-sections" className={cardClass}>
      <div className="flex items-center justify-between gap-2">
        <h3 id="seatmap-sections" className="font-bold">구역 <span className="text-sm font-normal text-stone-500">{draft.sections.length}개</span></h3>
        <button type="button" className={ghostButton} aria-expanded={adding} onClick={() => setAdding(value => !value)}>
          <Plus size={14} />구역 추가
        </button>
      </div>
      {adding && (
        <div className="mt-3">
          <SectionForm grades={draft.grades} submitLabel="구역 만들기" onCancel={() => setAdding(false)}
            onSubmit={shape => {
              const id = newId('s', draft.sections);
              act({ type: 'addSection', id, section: shape });
              onSelect({ kind: 'section', id });
              setAdding(false);
            }} />
        </div>
      )}
      {!draft.sections.length && !adding && (
        <p className="mt-3 rounded-lg bg-stone-50 px-3 py-2 text-sm text-stone-600">구역을 추가하면 열과 좌석이 한 번에 만들어져요.</p>
      )}
      <ul className="mt-3 space-y-1.5">
        {draft.sections.map(section => {
          const selected = selection?.kind === 'section' && selection.id === section.id;
          const grade = grades.get(section.gradeId);
          return (
            <li key={section.id}>
              <button type="button" aria-pressed={selected} onClick={() => onSelect(selected ? null : { kind: 'section', id: section.id })}
                className={`flex w-full min-w-0 cursor-pointer items-center gap-2 rounded-xl border px-2.5 py-2 text-left focus-visible:outline-2 focus-visible:outline-amber-600 ${selected
                  ? 'border-blue-600 bg-blue-50' : 'border-stone-200 hover:bg-stone-50'}`}>
                <span className="size-3 shrink-0 rounded" style={{ backgroundColor: grade?.color ?? '#a8a29e' }} />
                <span className="min-w-0">
                  <span className="block truncate text-sm font-bold">{sectionLabel(section)}</span>
                  <span className="block truncate text-xs text-stone-500">
                    {grade?.name} · {section.rowSeats.length}열 · {(seatCounts.get(section.id) ?? 0).toLocaleString('ko-KR')}석
                  </span>
                </span>
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

export function FacilityPanel({ draft, selection, onSelect, act }: {
  draft: SeatMapDraft; selection: Selection; onSelect(selection: Selection): void; act: Act;
}) {
  return (
    <section aria-labelledby="seatmap-facilities" className={cardClass}>
      <h3 id="seatmap-facilities" className="font-bold">시설 <span className="text-sm font-normal text-stone-500">{draft.facilities.length}개</span></h3>
      {!draft.facilities.length && <p className="mt-2 text-sm text-stone-600">‘시설 그리기’로 무대·입구·통로를 그려 보세요.</p>}
      <ul className="mt-3 space-y-1.5">
        {draft.facilities.map(facility => {
          const selected = selection?.kind === 'facility' && selection.id === facility.id;
          const label = facilityLabel(facility);
          return (
            <li key={facility.id} className={`flex items-center gap-1.5 rounded-xl border p-1.5 ${selected ? 'border-blue-600 bg-blue-50' : 'border-stone-200'}`}>
              <button type="button" aria-pressed={selected} onClick={() => onSelect(selected ? null : { kind: 'facility', id: facility.id })}
                className="min-w-0 flex-1 cursor-pointer truncate rounded-lg px-1.5 py-1 text-left text-sm focus-visible:outline-2 focus-visible:outline-amber-600">
                <span className="font-bold">{label}</span>
                <span className="ml-1.5 text-xs text-stone-500">{FACILITY_LABELS[facility.type]} · {facility.width}×{facility.height}칸</span>
              </button>
              <button type="button" aria-label={`${label} 삭제`} className={iconButton}
                onClick={() => { act({ type: 'deleteFacility', id: facility.id }); if (selected) onSelect(null); }}>
                <Trash2 size={14} />
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/** 고른 구역의 속성. 위치와 열 수·좌석 수(◀ ▶)는 바로 바뀌고, 나머지는 ‘수정 적용’을 눌러야 바뀐다 */
export function SectionInspector({ draft, section, seatCount, onSelect, act, endGroup }: {
  draft: SeatMapDraft; section: SeatSection; seatCount: number; onSelect(selection: Selection): void; act: Act; endGroup(): void;
}) {
  // 세로 위치는 그 층 도면 안에서의 줄로 보여 주고 받는다
  const rowOffset = floorOffset(draft, floorOf(draft, section.y));
  const label = sectionLabel(section);
  const size = sectionSize(section);
  // 되돌리기·이미지 생성으로 구역이 바뀌면 양식을 새 값으로 다시 연다
  const formKey = JSON.stringify([section.id, section.floor, section.name, section.rowSeats, section.seatStarts,
    section.firstRowLabel, section.frontEdge, section.numbering, section.align, section.gradeId, section.rowRise, section.rotation, section.curve, section.rowPitch, section.seatPitch]);
  const fewest = Math.min(...section.rowSeats);
  const most = Math.max(...section.rowSeats);
  const stepRows = (delta: 1 | -1) => {
    const rows = section.rowSeats.length + delta;
    act({
      type: 'updateSection', id: section.id,
      patch: delta > 0
        ? { rowSeats: [...section.rowSeats, section.rowSeats[rows - 2]], seatStarts: [...section.seatStarts, section.seatStarts[rows - 2] ?? 1] }
        : { rowSeats: section.rowSeats.slice(0, rows), seatStarts: section.seatStarts.slice(0, rows) },
    });
  };
  const stepSeats = (delta: 1 | -1) => act({
    type: 'updateSection', id: section.id, patch: { rowSeats: section.rowSeats.map(seats => seats + delta) },
  });
  const moveTo = (axis: 'x' | 'y', value: string) => {
    if (!value) return;
    const at = Math.max(1, Math.round(Number(value)));
    act({ type: 'updateSection', id: section.id, patch: { [axis]: axis === 'y' ? rowOffset + Math.min(at, floorRows(draft)) : at } }, `section-position-${section.id}`);
  };
  return (
    <section aria-labelledby="seatmap-inspector" className={cardClass}>
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <p className="text-xs font-bold text-blue-700">선택한 구역</p>
          <h3 id="seatmap-inspector" className="truncate font-bold">{label}</h3>
          <p className="text-xs text-stone-500">{seatCount.toLocaleString('ko-KR')}석 · {size.width}×{size.height}칸</p>
        </div>
        <div className="flex shrink-0 gap-1.5">
          <button type="button" aria-label={`${label} 복제`} title="복제" className={iconButton}
            onClick={() => {
              const id = newId('s', draft.sections);
              act({ type: 'duplicateSection', id: section.id, newId: id });
              onSelect({ kind: 'section', id });
            }}>
            <Copy size={14} />
          </button>
          <button type="button" aria-label={`${label} 삭제`} title="삭제" className={iconButton}
            onClick={() => { act({ type: 'deleteSection', id: section.id }); onSelect(null); }}>
            <Trash2 size={14} />
          </button>
        </div>
      </div>
      <div className="mt-3 grid grid-cols-2 gap-2">
        <label className={labelClass}><span>가로 위치 (칸)</span>
          <input type="number" inputMode="numeric" min={1} max={draft.columns} value={section.x} className={inputClass}
            onChange={e => moveTo('x', e.target.value)} onBlur={endGroup} />
        </label>
        <label className={labelClass}><span>세로 위치 (칸)</span>
          <input type="number" inputMode="numeric" min={1} max={floorRows(draft)} value={section.y - rowOffset} className={inputClass}
            onChange={e => moveTo('y', e.target.value)} onBlur={endGroup} />
        </label>
      </div>
      <div className="mt-3 space-y-2">
        <Stepper label="열 수" value={`${section.rowSeats.length}열`} onStep={stepRows}
          canDown={section.rowSeats.length > 1} canUp={section.rowSeats.length < SECTION_MAX_ROWS} />
        <Stepper label={fewest === most ? '열당 좌석 수' : '모든 열 좌석 수'} value={fewest === most ? `${most}석` : `${fewest}~${most}석`} onStep={stepSeats}
          canDown={fewest > 1} canUp={most < SECTION_MAX_ROW_SEATS} />
      </div>
      <div className="mt-3">
        <SectionForm key={formKey} grades={draft.grades} initial={section} submitLabel="수정 적용" onCancel={() => onSelect(null)}
          onSubmit={shape => act({ type: 'updateSection', id: section.id, patch: shape })} />
      </div>
    </section>
  );
}

export function FacilityInspector({ draft, facility, onSelect, act, endGroup }: {
  draft: SeatMapDraft; facility: SeatFacility; onSelect(selection: Selection): void; act: Act; endGroup(): void;
}) {
  const label = facilityLabel(facility);
  const resize = (side: 'width' | 'height', value: string) => {
    if (value) act({ type: 'updateFacility', id: facility.id, patch: { [side]: Number(value) } }, `facility-size-${facility.id}`);
  };
  return (
    <section aria-labelledby="seatmap-inspector" className={cardClass}>
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <p className="text-xs font-bold text-blue-700">선택한 시설</p>
          <h3 id="seatmap-inspector" className="truncate font-bold">{label}</h3>
        </div>
        <button type="button" aria-label={`${label} 삭제`} title="삭제" className={iconButton}
          onClick={() => { act({ type: 'deleteFacility', id: facility.id }); onSelect(null); }}>
          <Trash2 size={14} />
        </button>
      </div>
      <div className="mt-3 grid grid-cols-2 gap-2">
        <label className={labelClass}><span>종류</span>
          <select value={facility.type} className={inputClass}
            onChange={e => act({ type: 'updateFacility', id: facility.id, patch: { type: e.target.value as FacilityType } })}>
            {FACILITY_TYPES.map(type => <option key={type} value={type}>{FACILITY_LABELS[type]}</option>)}
          </select>
        </label>
        <label className={labelClass}><span>표시 이름</span>
          <input value={facility.name} maxLength={FACILITY_NAME_MAX_LENGTH} placeholder={FACILITY_LABELS[facility.type]} className={inputClass}
            onChange={e => act({ type: 'updateFacility', id: facility.id, patch: { name: e.target.value } }, `facility-name-${facility.id}`)}
            onBlur={endGroup} />
        </label>
        <label className={labelClass}><span>가로 칸</span>
          <input type="number" inputMode="numeric" min={1} max={draft.columns} value={facility.width} className={inputClass}
            onChange={e => resize('width', e.target.value)} onBlur={endGroup} />
        </label>
        <label className={labelClass}><span>세로 칸</span>
          <input type="number" inputMode="numeric" min={1} max={draft.rows} value={facility.height} className={inputClass}
            onChange={e => resize('height', e.target.value)} onBlur={endGroup} />
        </label>
        <label className={labelClass}><span>기울기 (도)</span>
          <input type="number" inputMode="numeric" min={-SECTION_ROTATION_MAX} max={SECTION_ROTATION_MAX} step={5} value={facility.rotation ?? 0} className={inputClass}
            onChange={e => act({ type: 'updateFacility', id: facility.id, patch: { rotation: Number(e.target.value) || 0 } }, `facility-turn-${facility.id}`)}
            onBlur={endGroup} />
        </label>
        <label className={labelClass}><span>굴곡 (도)</span>
          <input type="number" inputMode="numeric" min={-SECTION_CURVE_MAX} max={SECTION_CURVE_MAX} step={5} value={facility.curve ?? 0} className={inputClass}
            onChange={e => act({ type: 'updateFacility', id: facility.id, patch: { curve: Number(e.target.value) || 0 } }, `facility-bend-${facility.id}`)}
            onBlur={endGroup} />
        </label>
      </div>
      {facility.type === 'STAGE' && (
        <label className="mt-3 flex items-center gap-2 text-sm text-stone-700">
          <input type="checkbox" checked={facility.round === true}
            onChange={e => act({ type: 'updateFacility', id: facility.id, patch: { round: e.target.checked ? true : undefined } })} />
          <span>원형 무대 (차지한 칸에 꽉 차는 원으로 그려요)</span>
        </label>
      )}
      <p className="mt-2 text-xs text-stone-500">
        {facility.type === 'STAGE'
          ? '굴곡을 주면 무대의 객석 쪽 변(가로로 길면 아래, 세로로 길면 오른쪽)이 둥글게 나와요. 음수는 안으로 들어가요.'
          : '굴곡을 주면 긴 변을 따라 띠처럼 휘어요. 양수면 가운데가 아래(세로로 길면 오른쪽)로 볼록해요.'}
        {' '}저장은 반듯한 칸으로 되고 화면에서만 이렇게 보여요.
      </p>
    </section>
  );
}

export function GridPanel({ draft, act }: { draft: SeatMapDraft; act: Act }) {
  const [columns, setColumns] = useState(String(draft.columns));
  const [rows, setRows] = useState(String(draft.rows));
  const [synced, setSynced] = useState({ columns: draft.columns, rows: draft.rows });
  if (synced.columns !== draft.columns || synced.rows !== draft.rows) {
    setSynced({ columns: draft.columns, rows: draft.rows });
    setColumns(String(draft.columns));
    setRows(String(draft.rows));
  }
  const nextColumns = Number(columns);
  const nextRows = Number(rows);
  const valid = Number.isInteger(nextColumns) && nextColumns >= 1 && nextColumns <= SEAT_MAP_MAX_COLUMNS
    && Number.isInteger(nextRows) && nextRows >= 1 && nextRows <= SEAT_MAP_MAX_ROWS;
  const changed = nextColumns !== draft.columns || nextRows !== draft.rows;
  return (
    <section aria-labelledby="seatmap-grid" className={cardClass}>
      <h3 id="seatmap-grid" className="font-bold">배치도 크기</h3>
      <div className="mt-3 flex items-end gap-2">
        <label className={labelClass}><span>가로 (최대 {SEAT_MAP_MAX_COLUMNS})</span>
          <input type="number" inputMode="numeric" min={1} max={SEAT_MAP_MAX_COLUMNS} value={columns} onChange={e => setColumns(e.target.value)} className={inputClass} />
        </label>
        <label className={labelClass}><span>세로 (최대 {SEAT_MAP_MAX_ROWS})</span>
          <input type="number" inputMode="numeric" min={1} max={SEAT_MAP_MAX_ROWS} value={rows} onChange={e => setRows(e.target.value)} className={inputClass} />
        </label>
        <button type="button" disabled={!valid || !changed} className={`${ghostButton} shrink-0`}
          onClick={() => act({ type: 'resizeGrid', columns: nextColumns, rows: nextRows })}>바꾸기</button>
      </div>
      {!valid && <p className="mt-2 text-xs text-rose-700">가로 1~{SEAT_MAP_MAX_COLUMNS}칸, 세로 1~{SEAT_MAP_MAX_ROWS}칸으로 적어 주세요.</p>}
    </section>
  );
}
