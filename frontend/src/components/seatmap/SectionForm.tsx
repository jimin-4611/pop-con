// [T-02] 구역 추가·수정 양식. 편집기 옆 패널에서 쓴다.
import { useId, useState } from 'react';
import {
  SECTION_CURVE_MAX, SECTION_MAX_ROW_SEATS, SECTION_MAX_ROWS, SECTION_ROTATION_MAX, SECTION_ROW_PITCH_MAX, SECTION_ROW_PITCH_MIN, SECTION_ROW_RISE_MAX, FLOOR_MAX_LENGTH, SECTION_NAME_MAX_LENGTH, SEAT_START_MAX,
  isRowLabelStart, normalizeSeatStarts, rowLabel, sectionSize,
  type FrontEdge, type Numbering, type RowAlign, type SeatGrade, type SectionShape,
} from './model';
import { ghostButton, inputClass, labelClass, primaryButton } from './styles';

interface Props {
  grades: SeatGrade[];
  initial?: SectionShape;
  submitLabel: string;
  onSubmit(shape: SectionShape): void;
  onCancel(): void;
}

const frontEdges: [FrontEdge, string][] = [['TOP', '위'], ['BOTTOM', '아래'], ['LEFT', '왼쪽'], ['RIGHT', '오른쪽']];
const numberings: [Numbering, string][] = [['LTR', '왼쪽부터'], ['RTL', '오른쪽부터']];
const aligns: [RowAlign, string][] = [['CENTER', '가운데'], ['LEFT', '왼쪽'], ['RIGHT', '오른쪽']];

const splitList = (text: string) => text.split(/[\s,]+/).filter(Boolean);

function parseRowList(text: string): number[] | string {
  const parts = splitList(text);
  if (!parts.length) return '열별 좌석 수를 쉼표로 나눠 적어 주세요. 예: 14, 14, 15';
  const numbers = parts.map(Number);
  if (numbers.some(n => !Number.isInteger(n) || n < 1 || n > SECTION_MAX_ROW_SEATS)) {
    return `열마다 1~${SECTION_MAX_ROW_SEATS}석으로 적어 주세요.`;
  }
  if (numbers.length > SECTION_MAX_ROWS) return `열은 ${SECTION_MAX_ROWS}개까지 만들 수 있어요.`;
  return numbers;
}

/** 비우거나 열보다 적게 적으면 뒤 열은 마지막 번호를 따른다 */
function parseStartList(text: string, rows: number): number[] | string {
  const numbers = splitList(text).map(Number);
  if (numbers.some(n => !Number.isInteger(n) || n < 1 || n > SEAT_START_MAX)) {
    return `첫 좌석 번호는 1~${SEAT_START_MAX}로 적어 주세요.`;
  }
  if (numbers.length > rows) return `열이 ${rows}개인데 첫 좌석 번호가 ${numbers.length}개예요.`;
  return normalizeSeatStarts(numbers, rows);
}

/** 뒤쪽에서 반복되는 값은 하나만 남긴다. [5, 5, 3, 1, 1, 1] → "5, 5, 3, 1" */
function compactStarts(starts: readonly number[]) {
  let end = starts.length;
  while (end > 1 && starts[end - 2] === starts[end - 1]) end -= 1;
  return starts.slice(0, end).join(', ') || '1';
}

/** 미리보기 "4열~12열". 첫 열 이름이 틀리면 열 수만 */
function rowRangeText(rows: number, start: string) {
  if (!isRowLabelStart(start)) return `${rows}열`;
  const first = `${rowLabel(0, start)}열`;
  return rows === 1 ? first : `${first}~${rowLabel(rows - 1, start)}열`;
}

export function SectionForm({ grades, initial, submitLabel, onSubmit, onCancel }: Props) {
  const uniform = !initial || initial.rowSeats.every(n => n === initial.rowSeats[0]);
  const [floor, setFloor] = useState(initial?.floor ?? '');
  const [name, setName] = useState(initial?.name ?? '');
  const [mode, setMode] = useState<'same' | 'each'>(uniform ? 'same' : 'each');
  const [rowCount, setRowCount] = useState(String(initial?.rowSeats.length ?? 10));
  const [perRow, setPerRow] = useState(String(initial?.rowSeats[0] ?? 12));
  const [rowList, setRowList] = useState(initial?.rowSeats.join(', ') ?? '');
  const [startList, setStartList] = useState(initial ? compactStarts(initial.seatStarts) : '1');
  const [firstRowLabel, setFirstRowLabel] = useState(initial?.firstRowLabel ?? '1');
  const [frontEdge, setFrontEdge] = useState<FrontEdge>(initial?.frontEdge ?? 'TOP');
  const [numbering, setNumbering] = useState<Numbering>(initial?.numbering ?? 'LTR');
  const [align, setAlign] = useState<RowAlign>(initial?.align ?? 'CENTER');
  const [gradeId, setGradeId] = useState(initial?.gradeId ?? grades[0]?.id ?? '');
  const [rowRise, setRowRise] = useState(String(initial?.rowRise ?? 0));
  const [rotation, setRotation] = useState(String(initial?.rotation ?? 0));
  const [curve, setCurve] = useState(String(initial?.curve ?? 0));
  const [rowPitch, setRowPitch] = useState(String(initial?.rowPitch ?? 1));
  const [seatPitch, setSeatPitch] = useState(String(initial?.seatPitch ?? 1));
  const [touched, setTouched] = useState(false);
  const radioName = useId();
  const startsId = useId();
  const startsHintId = useId();
  const labelHintId = useId();
  const riseHintId = useId();

  const rowSeats: number[] | string = mode === 'each' ? parseRowList(rowList) : (() => {
    const rows = Number(rowCount);
    const seats = Number(perRow);
    if (!Number.isInteger(rows) || rows < 1 || rows > SECTION_MAX_ROWS) return `열 수는 1~${SECTION_MAX_ROWS}로 적어 주세요.`;
    if (!Number.isInteger(seats) || seats < 1 || seats > SECTION_MAX_ROW_SEATS) return `열당 좌석은 1~${SECTION_MAX_ROW_SEATS}석으로 적어 주세요.`;
    return Array<number>(rows).fill(seats);
  })();
  const rowStart = firstRowLabel.trim();
  const labelError = isRowLabelStart(rowStart) ? '' : '첫 열 이름은 1~999 숫자나 A~ZZ 영문 대문자로 적어 주세요.';
  const seatStarts = typeof rowSeats === 'string' ? null : parseStartList(startList, rowSeats.length);
  const startsError = typeof seatStarts === 'string' ? seatStarts : '';
  const rise = rowRise.trim() === '' ? 0 : Number(rowRise);
  const riseError = Number.isFinite(rise) && rise >= 0 && rise <= SECTION_ROW_RISE_MAX ? '' : `열 단차는 0~${SECTION_ROW_RISE_MAX} 사이로 적어 주세요.`;
  const turn = rotation.trim() === '' ? 0 : Number(rotation);
  const bend = curve.trim() === '' ? 0 : Number(curve);
  const tiltError = Number.isFinite(turn) && Math.abs(turn) <= SECTION_ROTATION_MAX && Number.isFinite(bend) && Math.abs(bend) <= SECTION_CURVE_MAX
    ? '' : `기울기는 -${SECTION_ROTATION_MAX}~${SECTION_ROTATION_MAX}도, 굴곡은 -${SECTION_CURVE_MAX}~${SECTION_CURVE_MAX}도로 적어 주세요.`;
  const pitch = rowPitch.trim() === '' ? 1 : Number(rowPitch);
  const gap = seatPitch.trim() === '' ? 1 : Number(seatPitch);
  const pitchError = [pitch, gap].every(value => Number.isFinite(value) && value >= SECTION_ROW_PITCH_MIN && value <= SECTION_ROW_PITCH_MAX)
    ? '' : `열 간격과 좌석 간격은 ${SECTION_ROW_PITCH_MIN}~${SECTION_ROW_PITCH_MAX} 사이로 적어 주세요.`;
  const valid = typeof rowSeats !== 'string' && Array.isArray(seatStarts) && !labelError && !riseError && !tiltError && !pitchError
    && grades.some(grade => grade.id === gradeId);
  const size = typeof rowSeats !== 'string' ? sectionSize({ rowSeats, frontEdge }) : null;
  const total = typeof rowSeats !== 'string' ? rowSeats.reduce((sum, n) => sum + n, 0) : 0;

  function submit() {
    setTouched(true);
    if (!valid || typeof rowSeats === 'string' || !Array.isArray(seatStarts)) return;
    onSubmit({
      floor: floor.trim(), name: name.trim(), rowSeats, seatStarts, firstRowLabel: rowStart,
      frontEdge, numbering, align, gradeId, rowRise: Math.round(rise * 100) / 100, rotation: Math.round(turn), curve: Math.round(bend),
      rowPitch: Math.round(pitch * 100) / 100, seatPitch: Math.round(gap * 100) / 100,
    });
  }

  function switchMode(next: 'same' | 'each') {
    if (next === 'each' && !rowList.trim() && typeof rowSeats !== 'string') setRowList(rowSeats.join(', '));
    setMode(next);
  }

  const showLabelError = labelError && (touched || rowStart !== '');

  return (
    <div className="space-y-3 rounded-xl border border-stone-200 bg-stone-50 p-3">
      <div className="grid grid-cols-2 gap-2">
        <label className={labelClass}><span>층 (없으면 비워 두기)</span>
          <input value={floor} maxLength={FLOOR_MAX_LENGTH} onChange={e => setFloor(e.target.value)} placeholder="1층" className={inputClass} />
        </label>
        <label className={labelClass}><span>구역 이름</span>
          <input value={name} maxLength={SECTION_NAME_MAX_LENGTH} onChange={e => setName(e.target.value)} placeholder="A구역" className={inputClass} />
        </label>
      </div>

      <fieldset className="space-y-2">
        <legend className="text-xs font-bold text-stone-600">좌석 수</legend>
        <div className="flex gap-3 text-sm">
          <label className="flex items-center gap-1.5"><input type="radio" name={radioName} checked={mode === 'same'} onChange={() => switchMode('same')} className="accent-stone-900" />열마다 같게</label>
          <label className="flex items-center gap-1.5"><input type="radio" name={radioName} checked={mode === 'each'} onChange={() => switchMode('each')} className="accent-stone-900" />열마다 다르게</label>
        </div>
        {mode === 'same' ? (
          <div className="grid grid-cols-2 gap-2">
            <label className={labelClass}><span>열 수</span>
              <input type="number" inputMode="numeric" min={1} max={SECTION_MAX_ROWS} value={rowCount} onChange={e => setRowCount(e.target.value)} className={inputClass} />
            </label>
            <label className={labelClass}><span>열당 좌석 수</span>
              <input type="number" inputMode="numeric" min={1} max={SECTION_MAX_ROW_SEATS} value={perRow} onChange={e => setPerRow(e.target.value)} className={inputClass} />
            </label>
          </div>
        ) : (
          <label className={labelClass}><span>무대 쪽 첫 열부터 열별 좌석 수 (쉼표로 구분)</span>
            <textarea rows={2} value={rowList} onChange={e => setRowList(e.target.value)} placeholder="14, 14, 15, 16, 16" className={inputClass} />
          </label>
        )}
        <div className="space-y-1">
          <div className="flex flex-wrap items-end justify-between gap-2">
            <label htmlFor={startsId} className="text-xs font-bold text-stone-600">열별 첫 좌석 번호</label>
            <button type="button" onClick={() => setStartList('1')} className={ghostButton}>모두 1번부터</button>
          </div>
          <input id={startsId} value={startList} onChange={e => setStartList(e.target.value)} placeholder="5, 5, 5, 3, 1"
            aria-invalid={startsError ? true : undefined} aria-describedby={startsHintId} className={inputClass} />
          <p id={startsHintId} className={`text-xs ${startsError ? 'text-rose-700' : 'text-stone-500'}`}>
            {startsError || '무대 쪽 첫 열부터 쉼표로 나눠 적어요. 적지 않은 뒤쪽 열은 마지막 번호를 따라요.'}
          </p>
        </div>
      </fieldset>

      <div className="grid grid-cols-2 gap-2">
        <label className={labelClass}><span>무대 쪽 (첫 열 위치)</span>
          <select value={frontEdge} onChange={e => setFrontEdge(e.target.value as FrontEdge)} className={inputClass}>
            {frontEdges.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        <label className={labelClass}><span>첫 열 이름</span>
          <input value={firstRowLabel} maxLength={3} autoCapitalize="characters" autoComplete="off" spellCheck={false}
            onChange={e => setFirstRowLabel(e.target.value.toUpperCase())} placeholder="1, 4, A"
            aria-invalid={showLabelError ? true : undefined} aria-describedby={showLabelError ? labelHintId : undefined} className={inputClass} />
          {showLabelError && <span id={labelHintId} className="block font-normal text-rose-700">{labelError}</span>}
        </label>
        <label className={labelClass}><span>번호 방향 (관객 기준)</span>
          <select value={numbering} onChange={e => setNumbering(e.target.value as Numbering)} className={inputClass}>
            {numberings.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        <label className={labelClass}><span>짧은 열 맞춤</span>
          <select value={align} onChange={e => setAlign(e.target.value as RowAlign)} className={inputClass}>
            {aligns.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        <label className={`${labelClass} col-span-2`}><span>등급</span>
          <select value={gradeId} onChange={e => setGradeId(e.target.value)} className={inputClass}>
            {grades.map(grade => <option key={grade.id} value={grade.id}>{grade.name || '이름 없는 등급'}</option>)}
          </select>
        </label>
        <label className={labelClass}><span>기울기 (도)</span>
          <input type="number" inputMode="numeric" min={-SECTION_ROTATION_MAX} max={SECTION_ROTATION_MAX} step={5} value={rotation}
            onChange={e => setRotation(e.target.value)} aria-invalid={tiltError ? true : undefined} className={inputClass} />
        </label>
        <label className={labelClass}><span>굴곡 (도)</span>
          <input type="number" inputMode="numeric" min={-SECTION_CURVE_MAX} max={SECTION_CURVE_MAX} step={5} value={curve}
            onChange={e => setCurve(e.target.value)} aria-invalid={tiltError ? true : undefined} className={inputClass} />
        </label>
        <p className={`col-span-2 text-xs font-normal ${tiltError ? 'text-rose-700' : 'text-stone-500'}`}>
          {tiltError || '기울기는 구역을 시계 방향으로 돌리고, 굴곡은 열이 무대를 감싸며 휘게 해요(음수는 반대로). 0이면 반듯해요. 저장은 반듯한 칸으로 되고 화면에서만 기울어 보여요.'}
        </p>
        <label className={labelClass}><span>열 간격</span>
          <input type="number" inputMode="decimal" min={SECTION_ROW_PITCH_MIN} max={SECTION_ROW_PITCH_MAX} step={0.1} value={rowPitch}
            onChange={e => setRowPitch(e.target.value)} aria-invalid={pitchError ? true : undefined} className={inputClass} />
        </label>
        <label className={labelClass}><span>좌석 간격</span>
          <input type="number" inputMode="decimal" min={SECTION_ROW_PITCH_MIN} max={SECTION_ROW_PITCH_MAX} step={0.1} value={seatPitch}
            onChange={e => setSeatPitch(e.target.value)} aria-invalid={pitchError ? true : undefined} className={inputClass} />
        </label>
        <p className={`col-span-2 text-xs font-normal ${pitchError ? 'text-rose-700' : 'text-stone-500'}`}>
          {pitchError || '열과 열, 좌석과 좌석 사이를 벌려요 (좌석 한 칸 = 1). 1이면 붙어 있고, 화면에서만 벌어져 보여요.'}
        </p>
        <label className={`${labelClass} col-span-2`}><span>열 단차 (3D 미리보기용)</span>
          <input type="number" inputMode="decimal" min={0} max={SECTION_ROW_RISE_MAX} step={0.1} value={rowRise} onChange={e => setRowRise(e.target.value)}
            aria-invalid={riseError ? true : undefined} aria-describedby={riseHintId} className={inputClass} />
          <span id={riseHintId} className={`block font-normal ${riseError ? 'text-rose-700' : 'text-stone-500'}`}>
            {riseError || '뒤로 한 열 갈 때마다 올라가는 높이예요. 좌석 한 칸 폭을 1로 봐요 (좌석 폭 50cm, 단차 15cm면 0.3). 평평하면 0.'}
          </span>
        </label>
      </div>

      <p className="text-xs text-stone-600" aria-live="polite">
        {typeof rowSeats === 'string'
          ? (touched || mode === 'each' ? <span className="text-rose-700">{rowSeats}</span> : null)
          : `${rowRangeText(rowSeats.length, rowStart)} · ${total.toLocaleString('ko-KR')}석 · 가로 ${size?.width}칸 × 세로 ${size?.height}칸`}
      </p>
      <div className="flex justify-end gap-2">
        <button type="button" onClick={onCancel} className={ghostButton}>취소</button>
        <button type="button" onClick={submit} disabled={touched && !valid} className={primaryButton}>{submitLabel}</button>
      </div>
    </div>
  );
}
