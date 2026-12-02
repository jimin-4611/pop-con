// [T-02] 좌석 배치도 편집기 (편집 창 한 화면). 왼쪽 목록 · 가운데 캔버스 · 오른쪽 속성.
// 구역(열·좌석 묶음)과 시설로 배치도를 만들고, 좌석 이름·가격은 자동으로 붙는다.
import { useCallback, useEffect, useLayoutEffect, useMemo, useReducer, useRef, useState } from 'react';
import { Eraser, Keyboard, Maximize2, MessagesSquare, Minus, MousePointer2, Paintbrush, Plus, Redo2, Sparkles, Square, SquareX, Trash2, Undo2, X } from 'lucide-react';
import { ApiError } from '../../api/http';
import { fetchSeatMapAiEnabled } from '../../api/seatMap';
import { AiChatPanel } from './AiChatPanel';
import { AiImportDialog } from './AiImportDialog';
import { SeatMap3DPreview } from './SeatMap3DPreview';
import { SeatMapCanvas, type Selection, type Tool } from './SeatMapCanvas';
import { FacilityInspector, FacilityPanel, GradePanel, GridPanel, SectionInspector, SectionPanel, SummaryPanel } from './SeatMapPanels';
import {
  FACILITY_LABELS, FACILITY_TYPES, FLOOR_MAX_COUNT, SEAT_MAP_MAX_ROWS, deriveSeats, emptyDraft, facilityLabel, floorCount, floorLabel, floorOf,
  floorOffset, floorRows, historyReducer, layerize, newId, sectionLabel, sectionRect, startHistory, summarizeGrades, toTicketingPayload,
  type FacilityType, type ProblemTarget, type SeatMapAction, type SeatMapDraft,
} from './model';
import { ghostButton, iconButton, inputClass, primaryButton } from './styles';

interface Props {
  initial?: SeatMapDraft;
  /** 받는 쪽에 넘기지 못하면 이유를 담아 던진다 */
  onApply(draft: SeatMapDraft): void;
  onCancel(): void;
  onDirtyChange?(dirty: boolean): void;
}

/** 순서가 곧 단축키 번호(1~5)다. hint는 아래 상태 줄에 보인다 */
const tools: { id: Tool; label: string; icon: typeof MousePointer2; hint: string }[] = [
  { id: 'select', label: '선택·이동', icon: MousePointer2, hint: '끌어서 옮기기 · 빈 곳을 끌면 화면 이동' },
  { id: 'paint', label: '등급 칠하기', icon: Paintbrush, hint: '좌석을 누르거나 끌어서 칠하기' },
  { id: 'remove', label: '좌석 빼기/되살리기', icon: SquareX, hint: '좌석을 눌러 빼기 · 다시 누르면 되살리기' },
  { id: 'facility', label: '시설 그리기', icon: Square, hint: '빈 곳을 끌어서 그리기' },
  { id: 'erase', label: '시설 지우개', icon: Eraser, hint: '시설을 눌러 지우기' },
];
/** 켜고 끄는 작은 버튼 (번호·격자). 켜진 쪽은 2D/3D 전환 버튼처럼 진하게 */
const toggleClass = (on: boolean) => `inline-flex h-8 cursor-pointer items-center rounded-lg border px-2 text-xs font-bold focus-visible:outline-2 focus-visible:outline-amber-600 ${on
  ? 'border-stone-900 bg-stone-900 text-white hover:bg-stone-700' : 'border-stone-300 bg-white text-stone-600 hover:bg-stone-100'}`;
/** 단축키 안내에 보여 줄 목록 */
const shortcuts: [string, string][] = [
  ['1 ~ 5', '도구 바꾸기'],
  ['PageUp / PageDown', '위층 / 아래층 편집'],
  ['Q', '2D 편집 ↔ 3D 미리보기'],
  ['마우스 휠', '확대 / 축소 (Shift + 휠은 가로 이동)'],
  ['휠 버튼 누르고 끌기', '화면 옮기기'],
  ['+ / −', '확대 / 축소'],
  ['0', '화면에 맞추기'],
  ['N', '좌석 번호 켜고 끄기'],
  ['G', '격자선 켜고 끄기'],
  ['방향키', '고른 구역·시설 옮기기'],
  ['Ctrl + D', '고른 구역 복제'],
  ['Delete', '고른 구역·시설 삭제'],
  ['Esc', '선택 풀기'],
  ['Ctrl + Z / Ctrl + Shift + Z', '되돌리기 / 다시 하기'],
  ['?', '이 안내 열고 닫기'],
];
const kbdClass = 'rounded border border-stone-300 bg-stone-50 px-1 font-sans text-[11px] font-bold text-stone-700';
const leftTabs = [['layers', '구역·시설'], ['grades', '등급']] as const;
type LeftTab = typeof leftTabs[number][0];
const rightTabs = [['inspect', '속성·요약'], ['chat', 'AI 대화']] as const;
type RightTab = typeof rightTabs[number][0];
const AI_STATUS_RETRY_MS = 5000;
const MIN_CELL = 4;
const MAX_CELL = 32;
/** 캔버스 여백(위·옆 24px, 아래는 떠 있는 도구 막대 자리 112px). SeatMapCanvas의 스크롤 영역 여백과 같다 */
const CANVAS_PAD_X = 48;
const CANVAS_PAD_Y = 136;

export function SeatMapEditor({ initial, onApply, onCancel, onDirtyChange }: Props) {
  const [history, dispatch] = useReducer(historyReducer, initial ?? emptyDraft(), startHistory);
  const draft = history.present;
  const [tool, setTool] = useState<Tool>('select');
  const [leftTab, setLeftTab] = useState<LeftTab>('layers');
  const [paintGradeId, setPaintGradeId] = useState(draft.grades[0]?.id ?? '');
  const [facilityType, setFacilityType] = useState<FacilityType>('PATH');
  const [rawSelection, setSelection] = useState<Selection>(null);
  const [cell, setCell] = useState(16);
  const [aiEnabled, setAiEnabled] = useState(false);
  // 로그인이 풀려 AI를 쓸 수 있는지 물어보지 못한 상태. AI 버튼을 말없이 숨기지 않고 이유를 알린다
  const [aiSignedOut, setAiSignedOut] = useState(false);
  const [aiOpen, setAiOpen] = useState(false);
  const [applyError, setApplyError] = useState('');
  const [view, setView] = useState<'2d' | '3d'>('2d');
  const [rightTab, setRightTab] = useState<RightTab>('inspect');
  const [showNumbers, setShowNumbers] = useState(true);
  const [showGrid, setShowGrid] = useState(true);
  const [floorPick, setFloorPick] = useState(0);
  /** 편집하지 않는 층의 진하기 (%) */
  const [dim, setDim] = useState(35);
  const [helpOpen, setHelpOpen] = useState(false);
  const scrollRef = useRef<HTMLDivElement>(null);

  const derivation = useMemo(() => deriveSeats(draft), [draft]);
  const summaries = useMemo(() => summarizeGrades(draft, derivation.seats), [draft, derivation]);
  const seatCounts = useMemo(() => {
    const counts = new Map<string, number>();
    for (const seat of derivation.seats) counts.set(seat.sectionId, (counts.get(seat.sectionId) ?? 0) + 1);
    return counts;
  }, [derivation]);
  const selectedSection = rawSelection?.kind === 'section' ? draft.sections.find(section => section.id === rawSelection.id) : undefined;
  const selectedFacility = rawSelection?.kind === 'facility' ? draft.facilities.find(facility => facility.id === rawSelection.id) : undefined;
  const selection: Selection = selectedSection || selectedFacility ? rawSelection : null;
  const activePaintGrade = draft.grades.some(grade => grade.id === paintGradeId) ? paintGradeId : draft.grades[0]?.id ?? '';
  const errors = derivation.problems.filter(problem => problem.severity === 'error');
  const activeTool = tools.find(item => item.id === tool) ?? tools[0];
  const problemMessages = useMemo(() => derivation.problems.map(problem => problem.message), [derivation]);
  const dirty = history.past.length > 0;
  const floors = floorCount(draft);
  // 되돌리기로 층이 줄어도 없는 층을 가리키지 않게
  const floor = Math.min(floorPick, floors - 1);
  const canAddFloor = floors < FLOOR_MAX_COUNT && (floors + 1) * floorRows(draft) <= SEAT_MAP_MAX_ROWS;
  /** 왼쪽 목록과 배치도 크기 칸에 넘길, 편집하는 층만 담은 배치도 */
  const floorDraft = useMemo<SeatMapDraft>(() => ({
    ...draft, rows: floorRows(draft),
    sections: draft.sections.filter(section => floorOf(draft, section.y) === floor),
    facilities: draft.facilities.filter(facility => floorOf(draft, facility.y) === floor),
  }), [draft, floor]);
  const floorSummary = useMemo(() => Array.from({ length: floors }, (_, index) => ({
    name: floorLabel(draft, index) || `${index + 1}층`,
    sections: draft.sections.filter(section => floorOf(draft, section.y) === index).length,
    seats: derivation.seats.filter(seat => floorOf(draft, seat.y) === index).length,
  })), [draft, derivation, floors]);

  const act = useCallback((action: SeatMapAction, group?: string) => {
    setApplyError('');
    dispatch({ type: 'do', action, group });
  }, []);
  const endGroup = useCallback(() => dispatch({ type: 'endGroup' }), []);
  /** 구역·시설을 고르면 고칠 수 있게 속성 탭을 보여 준다 */
  const select = useCallback((next: Selection) => {
    setSelection(next);
    if (next) setRightTab('inspect');
  }, []);
  const chatOpen = aiEnabled && rightTab === 'chat';
  /** 새 구역은 편집하는 층에 놓는다 */
  const actOnFloor = useCallback((action: SeatMapAction, group?: string) => {
    act(action.type === 'addSection' ? { ...action, floor } : action, group);
  }, [act, floor]);

  /** 편집할 층을 바꾼다. 다른 층의 것은 고를 수 없으니 선택을 푼다 */
  function showFloor(next: number) {
    const to = Math.min(floors - 1, Math.max(0, next));
    if (to === floor) return;
    setFloorPick(to);
    setSelection(null);
  }

  function addFloor() {
    if (!canAddFloor) return;
    act({ type: 'addFloor' });
    setFloorPick(floors);
    setSelection(null);
  }

  function deleteFloor() {
    if (floors <= 1) return;
    const name = floorLabel(draft, floor);
    const filled = floorDraft.sections.length + floorDraft.facilities.length;
    if (filled && !window.confirm(`${name}의 구역 ${floorDraft.sections.length}개와 시설 ${floorDraft.facilities.length}개가 함께 지워져요. 지울까요? (되돌리기로 돌아올 수 있어요)`)) return;
    act({ type: 'deleteFloor', floor });
    setFloorPick(Math.max(0, floor - 1));
    setSelection(null);
  }

  const fitCell = useCallback((columns: number, rows: number) => {
    const scroller = scrollRef.current;
    if (!scroller) return;
    const width = scroller.clientWidth - CANVAS_PAD_X;
    const height = scroller.clientHeight - CANVAS_PAD_Y;
    setCell(Math.max(MIN_CELL, Math.min(MAX_CELL, Math.floor(Math.min(width / columns, height / rows)))));
  }, []);

  // 3D 미리보기에서는 2D 화면이 없어 맞출 수 없다. 그동안 크기가 바뀌었으면 2D로 돌아올 때 맞춘다
  const fittedSize = useRef('');
  useLayoutEffect(() => {
    const rows = floorRows(draft);
    const size = `${draft.columns}x${rows}`;
    if (view !== '2d' || fittedSize.current === size) return;
    fittedSize.current = size;
    fitCell(draft.columns, rows);
  }, [draft, view, fitCell]);

  useEffect(() => onDirtyChange?.(dirty), [dirty, onDirtyChange]);

  useEffect(() => {
    const controller = new AbortController();
    let retry = 0;
    // 서버가 잠깐 응답하지 않았거나(재시작 등) 로그인이 풀린 것(401)이면 다시 물어본다. 그 밖의 권한·요청 오류(4xx)는 다시 묻지 않는다
    const check = () => fetchSeatMapAiEnabled(controller.signal).then(enabled => {
      setAiEnabled(enabled);
      setAiSignedOut(false);
    }, error => {
      if (controller.signal.aborted) return;
      const signedOut = error instanceof ApiError && error.status === 401;
      setAiSignedOut(signedOut);
      if (error instanceof ApiError && error.status < 500 && !signedOut) return;
      retry = window.setTimeout(check, AI_STATUS_RETRY_MS);
    });
    check();
    return () => {
      controller.abort();
      window.clearTimeout(retry);
    };
  }, []);

  function focusGradePrice(gradeId: string) {
    setLeftTab('grades');
    requestAnimationFrame(() => document.getElementById(`seatmap-grade-price-${gradeId}`)?.focus());
  }

  function jump(target: ProblemTarget) {
    if (target.kind === 'grade') {
      focusGradePrice(target.id);
      return;
    }
    setTool('select');
    setLeftTab('layers');
    select({ kind: target.kind, id: target.id });
    const rect = target.kind === 'section'
      ? (() => { const section = draft.sections.find(item => item.id === target.id); return section && sectionRect(section); })()
      : draft.facilities.find(item => item.id === target.id);
    if (!rect) return;
    // 그 구역·시설이 있는 층을 편집 층으로 바꾼 뒤 보이게 한다
    const at = floorOf(draft, rect.y);
    setFloorPick(at);
    scrollRef.current?.scrollTo({ left: (rect.x - 1) * cell - 24, top: (rect.y - floorOffset(draft, at) - 1) * cell - 24, behavior: 'smooth' });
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

  // 단축키는 창 전체에서 듣는다. 편집기 안의 무엇에 포커스가 있든(없든) 같은 키가 같은 일을 한다
  function keyDown(event: KeyboardEvent) {
    if (aiOpen || (event.target instanceof Element && event.target.closest('input, textarea, select, dialog'))) return;
    const key = event.key.toLowerCase();
    if ((event.ctrlKey || event.metaKey) && (key === 'z' || key === 'y')) {
      event.preventDefault();
      dispatch({ type: key === 'y' || event.shiftKey ? 'redo' : 'undo' });
      return;
    }
    if ((event.ctrlKey || event.metaKey) && key === 'd') {
      // 브라우저의 즐겨찾기 추가를 막고 고른 구역을 복제한다
      event.preventDefault();
      if (selectedSection) {
        const id = newId('s', draft.sections);
        act({ type: 'duplicateSection', id: selectedSection.id, newId: id });
        select({ kind: 'section', id });
      }
      return;
    }
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    // 캔버스가 이미 처리한 키(Delete, Esc 등)는 다시 처리하지 않는다
    if (event.defaultPrevented) return;
    const done = () => event.preventDefault();
    if (event.key === 'PageUp') { done(); showFloor(floor + 1); return; }
    if (event.key === 'PageDown') { done(); showFloor(floor - 1); return; }
    if (event.key === '?') { done(); setHelpOpen(open => !open); return; }
    if (key === 'q') { done(); setView(current => (current === '2d' ? '3d' : '2d')); return; }
    if (event.key === 'Escape') {
      if (helpOpen) setHelpOpen(false);
      else if (view === '2d') select(null);
      return;
    }
    if (view !== '2d') return;
    // 아래는 2D 편집에서만
    if (key === 'n') { done(); setShowNumbers(value => !value); return; }
    if (key === 'g') { done(); setShowGrid(value => !value); return; }
    if (event.key === '+' || event.key === '=') { done(); zoomBy(1.25); return; }
    if (event.key === '-') { done(); zoomBy(0.8); return; }
    if (event.key === '0') { done(); fitCell(draft.columns, floorRows(draft)); return; }
    if ((event.key === 'Delete' || event.key === 'Backspace') && selection) {
      done();
      act(selection.kind === 'section' ? { type: 'deleteSection', id: selection.id } : { type: 'deleteFacility', id: selection.id });
      setSelection(null);
      return;
    }
    const picked = tools[Number(event.key) - 1];
    if (picked) {
      done();
      setTool(picked.id);
    }
  }

  const onKey = useRef(keyDown);
  useEffect(() => { onKey.current = keyDown; });
  useEffect(() => {
    const listen = (event: KeyboardEvent) => onKey.current(event);
    window.addEventListener('keydown', listen);
    return () => window.removeEventListener('keydown', listen);
  }, []);

  const zoomBy = (factor: number) => setCell(value => {
    const next = Math.round(value * factor);
    return Math.max(MIN_CELL, Math.min(MAX_CELL, next === value ? value + Math.sign(factor - 1) : next));
  });

  return (
    <div className="relative flex min-h-0 min-w-[64rem] flex-1 flex-col bg-white text-stone-900">
      <header className="flex shrink-0 flex-wrap items-center justify-between gap-2 border-b border-stone-200 px-4 py-2">
        <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1">
          <h1 className="font-bold">좌석 배치 편집</h1>
          <p className="text-sm" aria-live="polite">
            <strong className="tabular-nums">{derivation.seats.length.toLocaleString('ko-KR')}석</strong>
            <span className="text-stone-500"> · 구역 {draft.sections.length}개{floors > 1 && ` · ${floors}개 층`}</span>
          </p>
          <span className={`rounded-full px-2.5 py-0.5 text-xs font-bold ${errors.length ? 'bg-rose-100 text-rose-800' : 'bg-emerald-100 text-emerald-800'}`}>
            {errors.length ? `고칠 것 ${errors.length}개` : '적용할 수 있어요'}
          </span>
        </div>
        <div className="ml-auto flex flex-wrap items-center justify-end gap-1.5">
          <button type="button" aria-label="되돌리기 (Ctrl+Z)" title="되돌리기 (Ctrl+Z)" disabled={!history.past.length}
            onClick={() => dispatch({ type: 'undo' })} className={iconButton}><Undo2 size={15} /></button>
          <button type="button" aria-label="다시 하기 (Ctrl+Shift+Z)" title="다시 하기 (Ctrl+Shift+Z)" disabled={!history.future.length}
            onClick={() => dispatch({ type: 'redo' })} className={iconButton}><Redo2 size={15} /></button>
          <span role="group" aria-label="보기 방식" className="flex rounded-lg bg-stone-100 p-0.5">
            {(['2d', '3d'] as const).map(mode => (
              <button key={mode} type="button" aria-pressed={view === mode} onClick={() => setView(mode)}
                className={`cursor-pointer rounded-md px-2.5 py-1 text-xs font-bold focus-visible:outline-2 focus-visible:outline-amber-600 ${view === mode
                  ? 'bg-white shadow-sm' : 'text-stone-600 hover:text-stone-900'}`}>
                {mode === '2d' ? '2D 편집' : '3D 미리보기'}
              </button>
            ))}
          </span>
          <span className={`mx-1 flex items-center gap-1.5 ${view === '3d' ? 'invisible' : ''}`}>
            <button type="button" aria-label="축소" onClick={() => zoomBy(0.8)} disabled={cell <= MIN_CELL} className={iconButton}><Minus size={15} /></button>
            <span className="w-12 text-center text-xs tabular-nums text-stone-600" aria-label="칸 크기">{cell}px</span>
            <button type="button" aria-label="확대" onClick={() => zoomBy(1.25)} disabled={cell >= MAX_CELL} className={iconButton}><Plus size={15} /></button>
            <button type="button" aria-label="화면에 맞추기" title="화면에 맞추기" onClick={() => fitCell(draft.columns, floorRows(draft))} className={iconButton}><Maximize2 size={14} /></button>
            <button type="button" aria-pressed={showNumbers} title="좌석 번호 보이기" onClick={() => setShowNumbers(value => !value)}
              className={toggleClass(showNumbers)}>번호</button>
            <button type="button" aria-pressed={showGrid} title="격자선 보이기" onClick={() => setShowGrid(value => !value)}
              className={toggleClass(showGrid)}>격자</button>
          </span>
          {aiEnabled && (
            <>
              <button type="button" aria-pressed={chatOpen} onClick={() => { setRightTab('chat'); setView('3d'); }}
                className={`${ghostButton} border-amber-300 bg-amber-50 hover:bg-amber-100`}>
                <MessagesSquare size={15} className="text-amber-600" />AI와 대화로 만들기
              </button>
              <button type="button" onClick={() => setAiOpen(true)} className={`${ghostButton} border-amber-300 bg-amber-50 hover:bg-amber-100`}>
                <Sparkles size={15} className="text-amber-600" />이미지로 자동 생성
              </button>
            </>
          )}
          {!aiEnabled && aiSignedOut && (
            <span role="status" className="rounded-lg border border-amber-300 bg-amber-50 px-2.5 py-1.5 text-xs text-amber-800">
              로그인이 풀려 AI 기능이 숨겨졌어요. 행사 등록 화면에서 다시 로그인하면 돌아와요.
            </span>
          )}
          <button type="button" onClick={onCancel} className={ghostButton}>취소</button>
          <button type="button" onClick={apply} className={primaryButton}>배치 적용</button>
        </div>
      </header>
      {applyError && <p role="alert" className="shrink-0 border-b border-rose-200 bg-rose-50 px-4 py-2 text-sm text-rose-900">{applyError}</p>}

      <div className="flex min-h-0 flex-1">
        <aside aria-label="구역·시설·등급" className="flex w-72 shrink-0 flex-col border-r border-stone-200">
          <div role="tablist" aria-label="왼쪽 패널" className="flex h-10 shrink-0 items-center gap-1 border-b border-stone-200 bg-white px-2">
            {leftTabs.map(([id, label]) => (
              <button key={id} type="button" role="tab" id={`seatmap-tab-${id}`} aria-selected={leftTab === id} aria-controls="seatmap-left-panel"
                onClick={() => setLeftTab(id)}
                className={`cursor-pointer rounded-lg px-3 py-1 text-sm focus-visible:outline-2 focus-visible:outline-amber-600 ${leftTab === id
                  ? 'bg-stone-100 font-bold' : 'text-stone-600 hover:bg-stone-50'}`}>
                {label}
              </button>
            ))}
          </div>
          <div role="tabpanel" id="seatmap-left-panel" aria-labelledby={`seatmap-tab-${leftTab}`} className="min-h-0 flex-1 space-y-3 overflow-y-auto bg-stone-50 p-3">
            {leftTab === 'layers' ? (
              <>
                {floors > 1 && (
                  <p className="rounded-xl border border-blue-200 bg-blue-50 px-3 py-2 text-sm text-blue-900">
                    <strong>{floorLabel(draft, floor)}</strong>을 편집하고 있어요. 아래 목록은 이 층 것만 보여요.
                  </p>
                )}
                <SectionPanel draft={floorDraft} seatCounts={seatCounts} selection={selection} onSelect={select} act={actOnFloor} />
                <FacilityPanel draft={floorDraft} selection={selection} onSelect={select} act={act} />
                <GridPanel draft={floorDraft} act={act} />
              </>
            ) : <GradePanel draft={draft} summaries={summaries} act={act} endGroup={endGroup} />}
          </div>
        </aside>

        <main className="relative min-w-0 flex-1">
          {view === '3d' ? <SeatMap3DPreview draft={draft} derivation={derivation} /> : (
            <>
            <SeatMapCanvas draft={draft} derivation={derivation} tool={tool} paintGradeId={activePaintGrade} facilityType={facilityType}
              cell={cell} numbers={showNumbers} grid={showGrid} floor={floor} dim={dim / 100}
              selection={selection} scrollRef={scrollRef} onSelect={select} onAction={act} onEndGroup={endGroup} onZoom={zoomBy}
              extra={floor > 0 && (
                <label className="flex shrink-0 items-center gap-2 text-xs font-bold text-stone-600">
                  <span>아래층 투명도</span>
                  <input type="range" min={0} max={100} step={5} value={dim} onChange={event => setDim(Number(event.target.value))}
                    className="w-28 accent-stone-900" />
                  <span className="w-9 text-right tabular-nums text-stone-900">{dim}%</span>
                </label>
              )} />
            <div role="group" aria-label="편집할 층" className="absolute top-14 left-3 flex flex-col gap-0.5 rounded-2xl border border-stone-200 bg-white p-1 shadow-lg">
              {Array.from({ length: floors }, (_, index) => floors - 1 - index).map(index => (
                <button key={index} type="button" aria-pressed={floor === index} title={`${floorLabel(draft, index) || '1층'} 편집 (PageUp / PageDown)`}
                  onClick={() => showFloor(index)}
                  className={`grid h-10 min-w-10 cursor-pointer place-items-center rounded-xl px-1.5 text-sm focus-visible:outline-2 focus-visible:outline-amber-600 ${floor === index
                    ? 'bg-stone-900 font-bold text-white' : 'text-stone-700 hover:bg-stone-100'}`}>
                  {floorLabel(draft, index) || '1층'}
                </button>
              ))}
              <span className="mx-1.5 my-0.5 h-px bg-stone-200" />
              <button type="button" aria-label="층 추가" title={canAddFloor ? '층 추가' : `층을 더 만들 수 없어요 (${FLOOR_MAX_COUNT}개 층, 세로 칸 합계 ${SEAT_MAP_MAX_ROWS}칸까지)`} disabled={!canAddFloor} onClick={addFloor}
                className="grid size-10 cursor-pointer place-items-center rounded-xl text-stone-600 hover:bg-stone-100 disabled:cursor-default disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-amber-600">
                <Plus size={16} />
              </button>
              {floors > 1 && (
                <button type="button" aria-label={`${floorLabel(draft, floor)} 삭제`} title={`${floorLabel(draft, floor)} 삭제`} onClick={deleteFloor}
                  className="grid size-10 cursor-pointer place-items-center rounded-xl text-stone-600 hover:bg-rose-50 hover:text-rose-700 focus-visible:outline-2 focus-visible:outline-amber-600">
                  <Trash2 size={15} />
                </button>
              )}
            </div>
            <div className="pointer-events-none absolute inset-x-0 bottom-4 flex flex-col items-center gap-2 px-4">
              {tool === 'paint' && (
                <div role="radiogroup" aria-label="칠할 등급" className="pointer-events-auto flex max-w-full flex-wrap justify-center gap-1.5 rounded-2xl border border-stone-200 bg-white p-1.5 shadow-lg">
                  {draft.grades.map(grade => (
                    <button key={grade.id} type="button" role="radio" aria-checked={activePaintGrade === grade.id} onClick={() => setPaintGradeId(grade.id)}
                      className={`inline-flex cursor-pointer items-center gap-1.5 rounded-full border px-2.5 py-1.5 text-xs font-bold focus-visible:outline-2 focus-visible:outline-amber-600 ${activePaintGrade === grade.id ? 'border-stone-900 ring-2 ring-stone-900/15' : 'border-stone-300'}`}>
                      <span className="size-3 rounded-full" style={{ backgroundColor: grade.color }} />{grade.name || '이름 없는 등급'}
                    </button>
                  ))}
                </div>
              )}
              {tool === 'facility' && (
                <label className="pointer-events-auto flex items-center gap-2 rounded-2xl border border-stone-200 bg-white p-1.5 pl-3 text-xs font-bold text-stone-600 shadow-lg">
                  <span className="shrink-0">그릴 시설</span>
                  <select value={facilityType} onChange={e => setFacilityType(e.target.value as FacilityType)} className={inputClass}>
                    {FACILITY_TYPES.map(type => <option key={type} value={type}>{FACILITY_LABELS[type]}</option>)}
                  </select>
                </label>
              )}
              <div role="toolbar" aria-label="편집 도구" className="pointer-events-auto flex gap-1 rounded-2xl border border-stone-200 bg-white p-1.5 shadow-lg">
                {tools.map(({ id, label, icon: Icon }) => (
                  <button key={id} type="button" aria-pressed={tool === id} aria-label={label} title={`${label} (${tools.findIndex(item => item.id === id) + 1})`} onClick={() => setTool(id)}
                    className={`grid size-11 cursor-pointer place-items-center rounded-xl focus-visible:outline-2 focus-visible:outline-amber-600 ${tool === id
                      ? 'bg-stone-900 text-white' : 'text-stone-700 hover:bg-stone-100'}`}>
                    <Icon size={18} />
                  </button>
                ))}
              </div>
            </div>
            </>
          )}
        </main>

        <aside aria-label="속성·요약과 AI 대화" className={`flex shrink-0 flex-col border-l border-stone-200 bg-stone-50 ${aiEnabled ? 'w-80 xl:w-96' : 'w-80'}`}>
          {aiEnabled && (
            <div role="tablist" aria-label="오른쪽 패널" className="flex h-10 shrink-0 items-center gap-1 border-b border-stone-200 bg-white px-2">
              {rightTabs.map(([id, label]) => (
                <button key={id} type="button" role="tab" id={`seatmap-right-tab-${id}`} aria-selected={rightTab === id} aria-controls={`seatmap-right-panel-${id}`}
                  onClick={() => setRightTab(id)}
                  className={`cursor-pointer rounded-lg px-3 py-1 text-sm focus-visible:outline-2 focus-visible:outline-amber-600 ${rightTab === id
                    ? 'bg-stone-100 font-bold' : 'text-stone-600 hover:bg-stone-50'}`}>
                  {label}
                </button>
              ))}
            </div>
          )}
          <div role={aiEnabled ? 'tabpanel' : undefined} id="seatmap-right-panel-inspect" aria-labelledby={aiEnabled ? 'seatmap-right-tab-inspect' : undefined}
            className={`min-h-0 flex-1 space-y-3 overflow-y-auto p-3 ${chatOpen ? 'hidden' : ''}`}>
          {selectedSection
            ? <SectionInspector draft={draft} section={selectedSection} seatCount={seatCounts.get(selectedSection.id) ?? 0}
              onSelect={select} act={act} endGroup={endGroup} />
            : selectedFacility
              ? <FacilityInspector draft={draft} facility={selectedFacility} onSelect={select} act={act} endGroup={endGroup} />
              : <p className="rounded-2xl border border-dashed border-stone-300 bg-white px-4 py-3 text-sm text-stone-600">
                구역이나 시설을 고르면 여기서 고칠 수 있어요.
              </p>}
          <SummaryPanel summaries={summaries} floors={floorSummary} problems={derivation.problems} onJump={jump} />
          </div>
          {/* 탭을 오가도 대화가 남도록 계속 그려 두고 숨기기만 한다 */}
          {aiEnabled && (
            <div role="tabpanel" id="seatmap-right-panel-chat" aria-labelledby="seatmap-right-tab-chat" className={`min-h-0 flex-1 ${chatOpen ? '' : 'hidden'}`}>
              <AiChatPanel draft={draft} problems={problemMessages} onChange={next => {
                act({ type: 'replace', draft: next });
                setSelection(null);
                setTool('select');
              }} />
            </div>
          )}
        </aside>
      </div>

      <footer aria-label="지금 상태" className="flex h-8 shrink-0 items-center justify-between gap-4 border-t border-stone-200 bg-white px-4 text-xs text-stone-600">
        <p className="flex min-w-0 items-center gap-2 truncate">
          {view === '3d' ? (
            <>
              <strong className="text-stone-900">3D 미리보기</strong>
              <span className="truncate">끌어서 돌리기 · 휠로 확대 · 좌석을 누르면 그 자리 시점</span>
              <span className="shrink-0"><kbd className={kbdClass}>Esc</kbd> 전체 보기</span>
            </>
          ) : (
            <>
              <strong className="text-stone-900">{activeTool.label}</strong>
              <span className="truncate">{activeTool.hint}</span>
              <span className="shrink-0"><kbd className={kbdClass}>1</kbd>~<kbd className={kbdClass}>5</kbd> 도구</span>
              <span className="shrink-0"><kbd className={kbdClass}>휠</kbd> 확대·축소</span>
              <span className="shrink-0"><kbd className={kbdClass}>휠 버튼 끌기</kbd> 화면 이동</span>
              {floors > 1 && <span className="shrink-0"><kbd className={kbdClass}>PageUp</kbd> <kbd className={kbdClass}>PageDown</kbd> 층</span>}
              <span className="shrink-0"><kbd className={kbdClass}>Ctrl</kbd>+<kbd className={kbdClass}>Z</kbd> 되돌리기</span>
            </>
          )}
        </p>
        <p className="flex shrink-0 items-center gap-3 tabular-nums" aria-live="polite">
          {floors > 1 && <span>편집 중: <strong className="text-stone-900">{floorLabel(draft, floor)}</strong></span>}
          <span>{selectedSection
            ? `선택: ${sectionLabel(selectedSection)} · ${(seatCounts.get(selectedSection.id) ?? 0).toLocaleString('ko-KR')}석`
            : selectedFacility ? `선택: ${facilityLabel(selectedFacility)} · ${selectedFacility.width}×${selectedFacility.height}칸` : '선택한 것 없음'}</span>
          <button type="button" aria-expanded={helpOpen} onClick={() => setHelpOpen(open => !open)}
            className="inline-flex cursor-pointer items-center gap-1 rounded-md px-1.5 py-0.5 font-bold text-stone-700 hover:bg-stone-100 focus-visible:outline-2 focus-visible:outline-amber-600">
            <Keyboard size={13} />단축키 <kbd className={kbdClass}>?</kbd>
          </button>
        </p>
      </footer>

      {helpOpen && (
        <section aria-label="단축키" className="absolute right-4 bottom-10 z-20 w-80 rounded-2xl border border-stone-200 bg-white p-4 shadow-xl">
          <div className="flex items-center justify-between">
            <h2 className="font-bold">단축키</h2>
            <button type="button" aria-label="단축키 안내 닫기" onClick={() => setHelpOpen(false)} className={iconButton}><X size={14} /></button>
          </div>
          <dl className="mt-2 space-y-1.5 text-xs">
            {shortcuts.map(([keys, what]) => (
              <div key={keys} className="flex items-center justify-between gap-3">
                <dt className="text-stone-700">{what}</dt>
                <dd><kbd className={kbdClass}>{keys}</kbd></dd>
              </div>
            ))}
          </dl>
          <p className="mt-2 text-xs text-stone-500">입력 칸에 글자를 넣는 동안에는 단축키가 듣지 않아요.</p>
        </section>
      )}

      {aiOpen && (
        <AiImportDialog onClose={() => setAiOpen(false)}
          onApply={flat => {
            const next = layerize(flat);
            setAiOpen(false);
            act({ type: 'replace', draft: next });
            setSelection(null);
            setFloorPick(0);
            setTool('select');
            const missing = next.grades.find(grade => grade.price === 0);
            if (missing) focusGradePrice(missing.id);
          }} />
      )}
    </div>
  );
}
