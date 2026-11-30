// [T-02] 좌석 배치도 편집기. 구역(열·좌석 묶음)과 시설로 배치도를 만들고, 좌석 이름·가격은 자동으로 붙는다.
import { useCallback, useEffect, useLayoutEffect, useMemo, useReducer, useRef, useState, type KeyboardEvent } from 'react';
import { Eraser, Maximize2, Minus, MousePointer2, Paintbrush, Plus, Redo2, Sparkles, Square, SquareX, Undo2 } from 'lucide-react';
import { fetchSeatMapAiEnabled } from '../../api/seatMap';
import { AiImportDialog } from './AiImportDialog';
import { SeatMapCanvas, type Selection, type Tool } from './SeatMapCanvas';
import { FacilityPanel, GradePanel, GridPanel, SectionPanel, SummaryPanel } from './SeatMapPanels';
import {
  FACILITY_LABELS, FACILITY_TYPES, deriveSeats, emptyDraft, historyReducer, sectionRect, startHistory, summarizeGrades, toTicketingPayload,
  type FacilityType, type ProblemTarget, type SeatMapAction, type SeatMapDraft,
} from './model';
import { cardClass, ghostButton, iconButton, inputClass, primaryButton } from './styles';

interface Props {
  initial?: SeatMapDraft;
  onApply(draft: SeatMapDraft): void;
  onCancel(): void;
}

const tools: { id: Tool; label: string; icon: typeof MousePointer2 }[] = [
  { id: 'select', label: '선택·이동', icon: MousePointer2 },
  { id: 'paint', label: '등급 칠하기', icon: Paintbrush },
  { id: 'remove', label: '좌석 빼기/되살리기', icon: SquareX },
  { id: 'facility', label: '시설 그리기', icon: Square },
  { id: 'erase', label: '시설 지우개', icon: Eraser },
];
const MIN_CELL = 4;
const MAX_CELL = 32;

export function SeatMapEditor({ initial, onApply, onCancel }: Props) {
  const [history, dispatch] = useReducer(historyReducer, initial ?? emptyDraft(), startHistory);
  const draft = history.present;
  const [tool, setTool] = useState<Tool>('select');
  const [paintGradeId, setPaintGradeId] = useState(draft.grades[0]?.id ?? '');
  const [facilityType, setFacilityType] = useState<FacilityType>('ENTRANCE');
  const [rawSelection, setSelection] = useState<Selection>(null);
  const [cell, setCell] = useState(16);
  const [aiEnabled, setAiEnabled] = useState(false);
  const [aiOpen, setAiOpen] = useState(false);
  const [applyError, setApplyError] = useState('');
  const scrollRef = useRef<HTMLDivElement>(null);

  const derivation = useMemo(() => deriveSeats(draft), [draft]);
  const summaries = useMemo(() => summarizeGrades(draft, derivation.seats), [draft, derivation]);
  const seatCounts = useMemo(() => {
    const counts = new Map<string, number>();
    for (const seat of derivation.seats) counts.set(seat.sectionId, (counts.get(seat.sectionId) ?? 0) + 1);
    return counts;
  }, [derivation]);
  const selection: Selection = rawSelection && (rawSelection.kind === 'section'
    ? draft.sections.some(section => section.id === rawSelection.id)
    : draft.facilities.some(facility => facility.id === rawSelection.id)) ? rawSelection : null;
  const activePaintGrade = draft.grades.some(grade => grade.id === paintGradeId) ? paintGradeId : draft.grades[0]?.id ?? '';
  const errors = derivation.problems.filter(problem => problem.severity === 'error');

  const act = useCallback((action: SeatMapAction, group?: string) => {
    setApplyError('');
    dispatch({ type: 'do', action, group });
  }, []);
  const endGroup = useCallback(() => dispatch({ type: 'endGroup' }), []);

  const fitCell = useCallback((columns: number, rows: number) => {
    const scroller = scrollRef.current;
    if (!scroller) return;
    const width = scroller.clientWidth - 16;
    const height = Math.min(window.innerHeight * 0.7, 640) - 16;
    setCell(Math.max(MIN_CELL, Math.min(MAX_CELL, Math.floor(Math.min(width / columns, height / rows)))));
  }, []);

  useLayoutEffect(() => fitCell(draft.columns, draft.rows), [draft.columns, draft.rows, fitCell]);

  useEffect(() => {
    const controller = new AbortController();
    fetchSeatMapAiEnabled(controller.signal).then(setAiEnabled, () => setAiEnabled(false));
    return () => controller.abort();
  }, []);

  function jump(target: ProblemTarget) {
    if (target.kind === 'grade') {
      document.getElementById(`seatmap-grade-price-${target.id}`)?.focus();
      return;
    }
    setTool('select');
    setSelection({ kind: target.kind, id: target.id });
    const rect = target.kind === 'section'
      ? (() => { const section = draft.sections.find(item => item.id === target.id); return section && sectionRect(section); })()
      : draft.facilities.find(item => item.id === target.id);
    const scroller = scrollRef.current;
    if (rect && scroller) {
      scroller.scrollTo({ left: (rect.x - 1) * cell - 24, top: (rect.y - 1) * cell - 24, behavior: 'smooth' });
      scroller.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
    }
  }

  function apply() {
    try {
      toTicketingPayload(draft);
      onApply(draft);
    } catch (error) {
      setApplyError(error instanceof Error ? error.message : '좌석 배치를 확인해 주세요.');
      const target = errors[0]?.target;
      if (target) jump(target);
    }
  }

  function keyDown(event: KeyboardEvent<HTMLDivElement>) {
    const target = event.target as HTMLElement;
    // 바깥 행사등록 폼이 Enter로 제출되지 않게 막는다
    if (event.key === 'Enter' && target instanceof HTMLInputElement) {
      event.preventDefault();
      return;
    }
    if (target.closest('input, textarea, select')) return;
    const key = event.key.toLowerCase();
    if ((event.ctrlKey || event.metaKey) && (key === 'z' || key === 'y')) {
      event.preventDefault();
      dispatch({ type: key === 'y' || event.shiftKey ? 'redo' : 'undo' });
    }
  }

  const zoomBy = (factor: number) => setCell(value => {
    const next = Math.round(value * factor);
    return Math.max(MIN_CELL, Math.min(MAX_CELL, next === value ? value + Math.sign(factor - 1) : next));
  });

  return (
    <div className="space-y-4" onKeyDown={keyDown}>
      <div className={`${cardClass} space-y-3`}>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 className="font-bold">좌석 배치 편집</h3>
            <p className="text-xs text-stone-500">구역을 추가하면 열·좌석 번호가 자동으로 붙어요.</p>
          </div>
          <div className="flex flex-wrap items-center gap-1.5">
            {aiEnabled && (
              <button type="button" onClick={() => setAiOpen(true)} className={`${ghostButton} border-amber-300 bg-amber-50 hover:bg-amber-100`}>
                <Sparkles size={15} className="text-amber-600" />이미지로 자동 생성
              </button>
            )}
            <button type="button" aria-label="되돌리기 (Ctrl+Z)" title="되돌리기 (Ctrl+Z)" disabled={!history.past.length}
              onClick={() => dispatch({ type: 'undo' })} className={iconButton}><Undo2 size={15} /></button>
            <button type="button" aria-label="다시 하기 (Ctrl+Shift+Z)" title="다시 하기 (Ctrl+Shift+Z)" disabled={!history.future.length}
              onClick={() => dispatch({ type: 'redo' })} className={iconButton}><Redo2 size={15} /></button>
          </div>
        </div>

        <div role="toolbar" aria-label="편집 도구" className="flex flex-wrap gap-1.5">
          {tools.map(({ id, label, icon: Icon }) => (
            <button key={id} type="button" aria-pressed={tool === id} onClick={() => setTool(id)}
              className={`inline-flex cursor-pointer items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-sm font-bold focus-visible:outline-2 focus-visible:outline-amber-600 ${tool === id
                ? 'border-stone-900 bg-stone-900 text-white' : 'border-stone-300 bg-white text-stone-700 hover:bg-stone-100'}`}>
              <Icon size={15} />{label}
            </button>
          ))}
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex min-w-0 flex-wrap items-center gap-2">
            {tool === 'paint' && (
              <div role="radiogroup" aria-label="칠할 등급" className="flex flex-wrap gap-1.5">
                {draft.grades.map(grade => (
                  <button key={grade.id} type="button" role="radio" aria-checked={activePaintGrade === grade.id} onClick={() => setPaintGradeId(grade.id)}
                    className={`inline-flex cursor-pointer items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-bold ${activePaintGrade === grade.id ? 'border-stone-900 ring-2 ring-stone-900/15' : 'border-stone-300'}`}>
                    <span className="size-3 rounded-full" style={{ backgroundColor: grade.color }} />{grade.name || '이름 없는 등급'}
                  </button>
                ))}
              </div>
            )}
            {tool === 'facility' && (
              <label className="flex items-center gap-2 text-xs font-bold text-stone-600">
                <span className="shrink-0">그릴 시설</span>
                <select value={facilityType} onChange={e => setFacilityType(e.target.value as FacilityType)} className={inputClass}>
                  {FACILITY_TYPES.map(type => <option key={type} value={type}>{FACILITY_LABELS[type]}</option>)}
                </select>
              </label>
            )}
          </div>
          <div className="flex items-center gap-1.5">
            <button type="button" aria-label="축소" onClick={() => zoomBy(0.8)} disabled={cell <= MIN_CELL} className={iconButton}><Minus size={15} /></button>
            <span className="w-12 text-center text-xs tabular-nums text-stone-500" aria-label="칸 크기">{cell}px</span>
            <button type="button" aria-label="확대" onClick={() => zoomBy(1.25)} disabled={cell >= MAX_CELL} className={iconButton}><Plus size={15} /></button>
            <button type="button" aria-label="화면에 맞추기" onClick={() => fitCell(draft.columns, draft.rows)} className={iconButton}><Maximize2 size={14} /></button>
          </div>
        </div>
      </div>

      <div className="grid items-start gap-4 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <div className={`${cardClass} p-3`}>
          <SeatMapCanvas draft={draft} derivation={derivation} tool={tool} paintGradeId={activePaintGrade} facilityType={facilityType}
            cell={cell} selection={selection} scrollRef={scrollRef} onSelect={setSelection} onAction={act} onEndGroup={endGroup} />
          <p className="mt-2 text-xs text-stone-500">
            가로 {draft.columns}칸 × 세로 {draft.rows}칸 · 방향키로 칸을 옮기고 Enter로 적용해요. Delete로 고른 구역·시설을 지워요.
          </p>
        </div>
        <aside aria-label="배치 설정" className="min-w-0 space-y-4">
          <SummaryPanel summaries={summaries} problems={derivation.problems} onJump={jump} />
          <GradePanel draft={draft} summaries={summaries} act={act} endGroup={endGroup} />
          <SectionPanel draft={draft} seatCounts={seatCounts} selection={selection} onSelect={setSelection} act={act} />
          <FacilityPanel draft={draft} selection={selection} onSelect={setSelection} act={act} endGroup={endGroup} />
          <GridPanel draft={draft} act={act} />
        </aside>
      </div>

      <div className="sticky bottom-0 z-10 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-stone-200 bg-white/95 px-4 py-3 backdrop-blur">
        <p className="min-w-0 text-sm" aria-live="polite">
          {applyError
            ? <span className="text-rose-700">{applyError}</span>
            : <>
              <strong className="tabular-nums">{derivation.seats.length.toLocaleString('ko-KR')}석</strong>
              <span className="text-stone-500"> · 구역 {draft.sections.length}개 · {errors.length ? `고칠 것 ${errors.length}개` : '적용할 수 있어요'}</span>
            </>}
        </p>
        <div className="flex gap-2">
          <button type="button" onClick={onCancel} className={ghostButton}>취소</button>
          <button type="button" onClick={apply} className={primaryButton}>배치 적용</button>
        </div>
      </div>

      {aiOpen && (
        <AiImportDialog onClose={() => setAiOpen(false)}
          onApply={next => {
            setAiOpen(false);
            act({ type: 'replace', draft: next });
            setSelection(null);
            setTool('select');
            const missing = next.grades.find(grade => grade.price === 0);
            if (missing) requestAnimationFrame(() => document.getElementById(`seatmap-grade-price-${missing.id}`)?.focus());
          }} />
      )}
    </div>
  );
}
