// [T-02] 좌석 배치 편집기 공통 스타일과 시설 색

import type { FacilityType } from './model';

export const inputClass = 'block w-full min-w-0 rounded-lg border border-stone-300 bg-white px-2.5 py-1.5 text-sm outline-none focus:border-stone-900 focus-visible:outline-2 focus-visible:outline-amber-600';
export const labelClass = 'block space-y-1 text-xs font-bold text-stone-600';
export const cardClass = 'min-w-0 rounded-2xl border border-stone-200 bg-white p-4';
export const ghostButton = 'inline-flex cursor-pointer items-center justify-center gap-1.5 rounded-lg border border-stone-300 bg-white px-2.5 py-1.5 text-sm font-bold text-stone-800 hover:bg-stone-100 disabled:cursor-default disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-amber-600';
export const primaryButton = 'inline-flex cursor-pointer items-center justify-center gap-1.5 rounded-xl bg-stone-900 px-4 py-2 text-sm font-bold text-white hover:bg-stone-700 disabled:cursor-default disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-amber-600';
export const iconButton = 'grid size-8 shrink-0 cursor-pointer place-items-center rounded-lg border border-stone-300 bg-white text-stone-700 hover:bg-stone-100 disabled:cursor-default disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-amber-600';

export const facilityColors: Record<FacilityType, { fill: string; stroke: string; text: string }> = {
  STAGE: { fill: '#3b0764', stroke: '#fbbf24', text: '#fcd34d' },
  ENTRANCE: { fill: '#10b981', stroke: '#047857', text: '#ffffff' },
  EXIT: { fill: '#ef4444', stroke: '#b91c1c', text: '#ffffff' },
  CONSOLE: { fill: '#a5b4fc', stroke: '#4f46e5', text: '#1e1b4b' },
  WALL: { fill: '#1c1917', stroke: '#000000', text: '#e7e5e4' },
  PATH: { fill: '#e7e5e4', stroke: '#d6d3d1', text: '#57534e' },
  STAIRS: { fill: '#cbd5e1', stroke: '#64748b', text: '#1e293b' },
  STANDING: { fill: '#fef3c7', stroke: '#f59e0b', text: '#78350f' },
};
