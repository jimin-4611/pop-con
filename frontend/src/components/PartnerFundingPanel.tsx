import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { ArrowLeft, Megaphone, Plus, RefreshCw, Trash2, Users } from 'lucide-react';
import { ApiError } from '../api/http';
import {
  cancelPartnerFunding, fetchFundingBackers, fetchFundingTypes, fetchPartnerFunding, fetchPartnerFundings,
  fundingPercent, fundingPeriod, fundingTime, PHASE_LABEL, PLEDGE_LABEL, postFundingNotice, savePartnerFunding,
  submitPartnerFunding, won, type BackerRow, type FundingEditView, type FundingForm, type FundingType, type Page,
  type PartnerFundingRow,
} from '../api/funding';
import { Pagination } from './Pagination';
import { ImageUploadField } from './upload/ImageUploadField';

/**
 * [F] 관계자 센터 > 펀딩 관리. 행사 주최(ORGANIZER) 관계자가 펀딩을 만들고(작성 중) 심사를 요청한다.
 * 관리자가 승인하면 모집 시작 시각부터 공개 후원을 받는다. 소유자 검증은 서버가 한다.
 */

const errorText = (e: unknown) => (e instanceof Error ? e.message : '요청을 처리하지 못했어요.');
const button = 'cursor-pointer rounded-lg border border-stone-300 px-2.5 py-1.5 text-xs font-bold hover:bg-stone-100 disabled:cursor-default disabled:opacity-40';
const input = 'w-full rounded-xl border border-stone-300 bg-white px-3 py-2 text-sm focus:outline-none focus:border-stone-900';

type Mode = { kind: 'list' } | { kind: 'edit'; fundingId: number | null } | { kind: 'backers'; row: PartnerFundingRow };

export function PartnerFundingPanel({ canManage }: { canManage: boolean }) {
  const [mode, setMode] = useState<Mode>({ kind: 'list' });
  const [message, setMessage] = useState('');

  if (mode.kind === 'edit') {
    return (
      <FundingEditor fundingId={mode.fundingId}
        onBack={() => setMode({ kind: 'list' })}
        onDone={text => { setMessage(text); setMode({ kind: 'list' }); }} />
    );
  }
  if (mode.kind === 'backers') return <Backers row={mode.row} onBack={() => setMode({ kind: 'list' })} />;
  return (
    <FundingList canManage={canManage} message={message} setMessage={setMessage}
      onCreate={() => setMode({ kind: 'edit', fundingId: null })}
      onEdit={id => setMode({ kind: 'edit', fundingId: id })}
      onBackers={row => setMode({ kind: 'backers', row })} />
  );
}

function FundingList({ canManage, message, setMessage, onCreate, onEdit, onBackers }: {
  canManage: boolean; message: string; setMessage: (text: string) => void; onCreate: () => void;
  onEdit: (fundingId: number) => void; onBackers: (row: PartnerFundingRow) => void;
}) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<PartnerFundingRow> | null>(null);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const [busy, setBusy] = useState(false);
  const [noticeFor, setNoticeFor] = useState<number | null>(null);
  const [notice, setNotice] = useState('');
  const refresh = useCallback(() => setReload(value => value + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    fetchPartnerFundings(page, controller.signal)
      .then(result => { setData(result); setError(''); })
      .catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [page, reload]);

  async function run(action: () => Promise<string>) {
    if (busy) return;
    setBusy(true);
    setMessage('');
    try {
      setMessage(await action());
      refresh();
    } catch (e) {
      setMessage(errorText(e));
      if (e instanceof ApiError && e.status === 409) refresh();
    } finally {
      setBusy(false);
    }
  }

  const submit = (row: PartnerFundingRow) => run(async () => {
    const detail = await fetchPartnerFunding(row.fundingId);
    await submitPartnerFunding(row.fundingId, detail.version);
    return `'${row.title}' 심사를 요청했어요. 관리자가 승인하면 공개돼요.`;
  });

  const cancel = (row: PartnerFundingRow) => {
    const paid = row.status === 'OPEN' && row.backerCount > 0;
    if (!window.confirm(`'${row.title}' 펀딩을 취소할까요?${paid ? `\n후원 ${row.backerCount}건은 모두 환불되고 후원자에게 알림이 가요.` : ''}\n취소는 되돌릴 수 없어요.`)) return;
    void run(async () => {
      await cancelPartnerFunding(row.fundingId);
      return '펀딩을 취소했어요.';
    });
  };

  const sendNotice = (row: PartnerFundingRow) => run(async () => {
    await postFundingNotice(row.fundingId, notice);
    setNotice('');
    setNoticeFor(null);
    return '소식을 올렸어요. 후원자에게 알림이 가요.';
  });

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-3 bg-white border-2 border-stone-900 rounded-2xl p-4">
        <div className="min-w-0">
          <h2 className="text-sm font-black text-stone-900">펀딩 관리</h2>
          <p className="text-xs text-stone-500">팬 버스·응원 광고·굿즈 펀딩을 만들고 심사를 요청해요. 승인되면 모집 시작 시각부터 후원을 받아요.</p>
        </div>
        <div className="flex gap-2">
          <button type="button" onClick={refresh} className={`${button} inline-flex items-center gap-1 bg-white`}>
            <RefreshCw className="w-3.5 h-3.5" /> 새로고침
          </button>
          <button type="button" disabled={!canManage} onClick={onCreate}
            className="flex items-center gap-1.5 px-4 py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-sm font-black text-stone-950 cursor-pointer disabled:opacity-40 disabled:cursor-default">
            <Plus className="w-4 h-4" /> 새 펀딩
          </button>
        </div>
      </div>
      {!canManage && <p className="text-xs font-bold text-stone-600 px-1">'행사 주최' 유형을 승인받은 계정만 펀딩을 열 수 있어요.</p>}
      {message && <p role="status" className="px-4 py-2.5 rounded-2xl bg-emerald-50 border-2 border-emerald-300 text-sm font-bold text-emerald-900">{message}</p>}
      {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}

      {!data ? <p role="status" className="text-sm text-stone-500 px-1">불러오는 중…</p>
        : data.content.length === 0 ? (
          <p className="rounded-2xl border-2 border-stone-900 bg-white p-6 text-center text-sm text-stone-500">아직 만든 펀딩이 없어요.</p>
        ) : (
          <ul className="space-y-2.5">
            {data.content.map(row => {
              const phase = PHASE_LABEL[row.phase] ?? PHASE_LABEL.DRAFT;
              const editable = row.status === 'DRAFT' || row.status === 'REJECTED';
              const publicNow = ['OPEN', 'SUCCEEDED', 'FAILED', 'CANCELLED'].includes(row.status);
              // 취소된 펀딩은 후원금이 모두 환불돼 소식을 받을 후원자가 없다 (서버도 409)
              const canNotice = publicNow && row.status !== 'CANCELLED';
              const cancellable = ['DRAFT', 'PENDING', 'REJECTED'].includes(row.status) || row.phase === 'UPCOMING' || row.phase === 'ONGOING';
              return (
                <li key={row.fundingId} className="bg-white border-2 border-stone-900 rounded-2xl p-4 space-y-2.5">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className={`rounded-full border px-2 py-0.5 text-[11px] font-black ${phase.tone}`}>{phase.label}</span>
                        <span className="text-[11px] font-bold text-stone-500">{row.typeName}</span>
                      </div>
                      <h3 className="mt-1 text-base font-black break-words">{row.title}</h3>
                      <p className="text-xs text-stone-500">{fundingPeriod(row.startsAt, row.endsAt)}</p>
                    </div>
                    <div className="text-right text-xs">
                      <div className="font-black font-mono text-amber-700">{fundingPercent(row.pledgedAmount, row.goalAmount)}%</div>
                      <div className="font-bold">{won(row.pledgedAmount)} / {won(row.goalAmount)}</div>
                      <div className="text-stone-500">후원 {row.backerCount}건</div>
                    </div>
                  </div>
                  {row.status === 'REJECTED' && row.rejectReason && (
                    <p className="rounded-lg bg-rose-50 border border-rose-200 p-2 text-xs font-bold text-rose-800 break-words">반려 사유: {row.rejectReason}</p>
                  )}
                  <div className="flex flex-wrap gap-1.5">
                    {editable && <button type="button" className={button} disabled={busy} onClick={() => onEdit(row.fundingId)}>수정</button>}
                    {editable && <button type="button" className={`${button} bg-amber-50 border-amber-400`} disabled={busy} onClick={() => void submit(row)}>심사 요청</button>}
                    {publicNow && <button type="button" className={`${button} inline-flex items-center gap-1`} onClick={() => onBackers(row)}><Users className="w-3.5 h-3.5" /> 후원자</button>}
                    {canNotice && (
                      <button type="button" className={`${button} inline-flex items-center gap-1`} aria-expanded={noticeFor === row.fundingId}
                        onClick={() => { setNoticeFor(noticeFor === row.fundingId ? null : row.fundingId); setNotice(''); }}>
                        <Megaphone className="w-3.5 h-3.5" /> 소식 쓰기
                      </button>
                    )}
                    {cancellable && <button type="button" className={`${button} text-rose-700`} disabled={busy} onClick={() => cancel(row)}>펀딩 취소</button>}
                  </div>
                  {noticeFor === row.fundingId && (
                    <div className="space-y-2">
                      <textarea value={notice} onChange={e => setNotice(e.target.value)} rows={3} maxLength={2000}
                        placeholder="후원자에게 알릴 소식을 적어 주세요. (출발 장소 변경, 굿즈 제작 진행 상황 등)" className={input} />
                      <div className="flex justify-end">
                        <button type="button" disabled={busy || !notice.trim()} onClick={() => void sendNotice(row)}
                          className="px-4 py-2 rounded-xl bg-stone-900 text-white text-xs font-black cursor-pointer disabled:opacity-40">소식 올리기</button>
                      </div>
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
        )}
      {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
    </div>
  );
}

// ---------- 등록·수정 ----------

interface RewardDraft { name: string; description: string; price: string; totalQty: string; maxPerMember: string }
interface BusDraft { routeName: string; departurePlace: string; departureAt: string; returnAt: string; totalSeats: string; minPassengers: string }
interface Draft {
  typeCode: string; eventId: string; title: string; summary: string; description: string; imageUrl: string;
  goalAmount: string; startsAt: string; endsAt: string; rewards: RewardDraft[]; buses: BusDraft[];
  adPlace: string; adStartsOn: string; adEndsOn: string; designUrl: string; version: number | null;
}

const emptyReward = (): RewardDraft => ({ name: '', description: '', price: '', totalQty: '', maxPerMember: '4' });
const emptyBus = (): BusDraft => ({ routeName: '', departurePlace: '', departureAt: '', returnAt: '', totalSeats: '45', minPassengers: '1' });
const emptyDraft = (): Draft => ({
  typeCode: 'GOODS', eventId: '', title: '', summary: '', description: '', imageUrl: '', goalAmount: '',
  startsAt: '', endsAt: '', rewards: [emptyReward()], buses: [], adPlace: '', adStartsOn: '', adEndsOn: '', designUrl: '',
  version: null,
});

/** 서버 LocalDateTime "2026-12-01T12:00:00" → datetime-local "2026-12-01T12:00" */
const toInput = (value: string | null) => (value ? value.slice(0, 16) : '');
const text = (value: string) => (value.trim() ? value.trim() : null);
const num = (value: string) => (value.trim() === '' ? 0 : Number(value));

function fromView(view: FundingEditView): Draft {
  return {
    typeCode: view.typeCode, eventId: view.eventId ? String(view.eventId) : '', title: view.title,
    summary: view.summary ?? '', description: view.description ?? '', imageUrl: view.imageUrl ?? '',
    goalAmount: String(view.goalAmount), startsAt: toInput(view.startsAt), endsAt: toInput(view.endsAt),
    rewards: view.rewards.map(r => ({ name: r.name, description: r.description ?? '', price: String(r.price),
      totalQty: String(r.totalQty), maxPerMember: String(r.maxPerMember) })),
    buses: view.buses.map(b => ({ routeName: b.routeName, departurePlace: b.departurePlace, departureAt: toInput(b.departureAt),
      returnAt: toInput(b.returnAt), totalSeats: String(b.totalSeats), minPassengers: String(b.minPassengers) })),
    adPlace: view.ad?.adPlace ?? '', adStartsOn: view.ad?.adStartsOn ?? '', adEndsOn: view.ad?.adEndsOn ?? '',
    designUrl: view.ad?.designUrl ?? '', version: view.version,
  };
}

function toForm(draft: Draft): FundingForm {
  const isBus = draft.typeCode === 'BUS';
  const isAd = draft.typeCode === 'AD';
  return {
    typeCode: draft.typeCode,
    eventId: draft.eventId.trim() ? Number(draft.eventId) : null,
    title: draft.title, summary: text(draft.summary), description: text(draft.description), imageUrl: text(draft.imageUrl),
    goalAmount: num(draft.goalAmount), startsAt: draft.startsAt || null, endsAt: draft.endsAt || null,
    rewards: draft.rewards.map(r => ({ name: r.name, description: text(r.description), price: num(r.price),
      totalQty: num(r.totalQty), maxPerMember: num(r.maxPerMember) || 4 })),
    buses: isBus ? draft.buses.map(b => ({ routeName: b.routeName, departurePlace: b.departurePlace, departureAt: b.departureAt || null,
      returnAt: b.returnAt || null, totalSeats: num(b.totalSeats), minPassengers: num(b.minPassengers) || 1 })) : [],
    ad: isAd ? { adPlace: draft.adPlace, adStartsOn: draft.adStartsOn || null, adEndsOn: draft.adEndsOn || null, designUrl: text(draft.designUrl) } : null,
    version: draft.version,
  };
}

function Field({ label, children, hint }: { label: string; children: ReactNode; hint?: string }) {
  return (
    <label className="block space-y-1">
      <span className="text-xs font-black text-stone-700">{label}</span>
      {children}
      {hint && <span className="block text-[11px] text-stone-500">{hint}</span>}
    </label>
  );
}

function FundingEditor({ fundingId, onBack, onDone }: { fundingId: number | null; onBack: () => void; onDone: (message: string) => void }) {
  const [types, setTypes] = useState<FundingType[]>([]);
  const [draft, setDraft] = useState<Draft | null>(fundingId === null ? emptyDraft() : null);
  const [savedId, setSavedId] = useState<number | null>(fundingId);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    fetchFundingTypes(controller.signal).then(setTypes).catch(() => undefined);
    if (fundingId !== null) {
      fetchPartnerFunding(fundingId, controller.signal).then(view => setDraft(fromView(view)))
        .catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    }
    return () => controller.abort();
  }, [fundingId]);

  if (!draft) {
    return <p role="status" className="text-sm text-stone-500">{error || '불러오는 중…'}</p>;
  }
  const set = (patch: Partial<Draft>) => setDraft({ ...draft, ...patch });
  const setReward = (index: number, patch: Partial<RewardDraft>) =>
    set({ rewards: draft.rewards.map((r, i) => (i === index ? { ...r, ...patch } : r)) });
  const setBus = (index: number, patch: Partial<BusDraft>) =>
    set({ buses: draft.buses.map((b, i) => (i === index ? { ...b, ...patch } : b)) });

  async function save(andSubmit: boolean) {
    if (!draft || busy) return;
    setBusy(true);
    setError('');
    try {
      const saved = await savePartnerFunding(savedId, toForm(draft));
      setSavedId(saved.fundingId);
      setDraft({ ...draft, version: saved.version });
      if (andSubmit) {
        await submitPartnerFunding(saved.fundingId, saved.version);
        onDone(`'${draft.title.trim()}' 심사를 요청했어요. 관리자가 승인하면 공개돼요.`);
      } else {
        onDone(`'${draft.title.trim()}' 펀딩을 저장했어요. 내용을 확인한 뒤 심사를 요청해 주세요.`);
      }
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  const isBus = draft.typeCode === 'BUS';
  const isAd = draft.typeCode === 'AD';

  return (
    <div className="space-y-4">
      <button type="button" onClick={onBack} className="flex items-center gap-1 text-sm font-bold text-stone-700 hover:text-stone-950 cursor-pointer">
        <ArrowLeft className="w-4 h-4" /> 펀딩 목록
      </button>
      <section className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-4">
        <h2 className="text-base font-black">{fundingId === null ? '새 펀딩 만들기' : '펀딩 수정'}</h2>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <Field label="펀딩 유형">
            <select value={draft.typeCode} onChange={e => set({ typeCode: e.target.value, buses: e.target.value === 'BUS' && draft.buses.length === 0 ? [emptyBus()] : draft.buses })} className={input}>
              {(types.length ? types : [{ typeCode: draft.typeCode, name: draft.typeCode, description: null }]).map(type => (
                <option key={type.typeCode} value={type.typeCode}>{type.name}</option>
              ))}
            </select>
          </Field>
          <Field label="연결 행사 번호 (선택)" hint="행사 상세 주소의 event= 값. 공개된 행사만 연결돼요.">
            <input value={draft.eventId} onChange={e => set({ eventId: e.target.value.replace(/\D/g, '') })} inputMode="numeric" className={input} />
          </Field>
          <Field label="제목">
            <input value={draft.title} onChange={e => set({ title: e.target.value })} maxLength={100} className={input} />
          </Field>
          <Field label="한 줄 소개">
            <input value={draft.summary} onChange={e => set({ summary: e.target.value })} maxLength={300} className={input} />
          </Field>
          <Field label="목표 금액 (원)">
            <input value={draft.goalAmount} onChange={e => set({ goalAmount: e.target.value.replace(/\D/g, '') })} inputMode="numeric" className={input} />
          </Field>
          <ImageUploadField label="대표 이미지 (선택)" value={draft.imageUrl} onChange={imageUrl => set({ imageUrl })}
            hint="파일을 올리거나 https:// 로 시작하는 주소를 입력해요." inputClassName={input} />
          <Field label="모집 시작">
            <input type="datetime-local" value={draft.startsAt} onChange={e => set({ startsAt: e.target.value })} className={input} />
          </Field>
          <Field label="모집 종료">
            <input type="datetime-local" value={draft.endsAt} onChange={e => set({ endsAt: e.target.value })} className={input} />
          </Field>
        </div>
        <Field label="상세 소개">
          <textarea value={draft.description} onChange={e => set({ description: e.target.value })} rows={6} maxLength={20000} className={input} />
        </Field>
      </section>

      <section className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-sm font-black">리워드</h3>
          <button type="button" className={`${button} inline-flex items-center gap-1`} disabled={draft.rewards.length >= 10}
            onClick={() => set({ rewards: [...draft.rewards, emptyReward()] })}><Plus className="w-3.5 h-3.5" /> 리워드 추가</button>
        </div>
        {draft.rewards.map((reward, index) => (
          <div key={index} className="rounded-xl border border-stone-200 p-3 space-y-2">
            <div className="grid grid-cols-1 sm:grid-cols-[2fr_1fr_1fr_1fr] gap-2">
              <Field label="이름"><input value={reward.name} onChange={e => setReward(index, { name: e.target.value })} maxLength={100} className={input} /></Field>
              <Field label="금액 (원)"><input value={reward.price} onChange={e => setReward(index, { price: e.target.value.replace(/\D/g, '') })} inputMode="numeric" className={input} /></Field>
              <Field label="총 수량"><input value={reward.totalQty} onChange={e => setReward(index, { totalQty: e.target.value.replace(/\D/g, '') })} inputMode="numeric" className={input} /></Field>
              <Field label="1인 최대"><input value={reward.maxPerMember} onChange={e => setReward(index, { maxPerMember: e.target.value.replace(/\D/g, '') })} inputMode="numeric" className={input} /></Field>
            </div>
            <div className="flex gap-2 items-end">
              <div className="flex-1"><Field label="설명 (선택)"><input value={reward.description} onChange={e => setReward(index, { description: e.target.value })} maxLength={500} className={input} /></Field></div>
              <button type="button" aria-label="리워드 지우기" disabled={draft.rewards.length <= 1}
                onClick={() => set({ rewards: draft.rewards.filter((_, i) => i !== index) })} className={`${button} mb-0.5`}>
                <Trash2 className="w-3.5 h-3.5" />
              </button>
            </div>
          </div>
        ))}
        {isBus && <p className="text-[11px] text-stone-500">팬 버스는 리워드가 좌석 가격이에요. 후원자는 리워드와 탑승할 버스를 함께 골라요.</p>}
      </section>

      {isBus && (
        <section className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3">
          <div className="flex items-center justify-between gap-2">
            <h3 className="text-sm font-black">버스</h3>
            <button type="button" className={`${button} inline-flex items-center gap-1`} disabled={draft.buses.length >= 10}
              onClick={() => set({ buses: [...draft.buses, emptyBus()] })}><Plus className="w-3.5 h-3.5" /> 버스 추가</button>
          </div>
          {draft.buses.map((bus, index) => (
            <div key={index} className="rounded-xl border border-stone-200 p-3 grid grid-cols-1 sm:grid-cols-2 gap-2">
              <Field label="노선 이름"><input value={bus.routeName} onChange={e => setBus(index, { routeName: e.target.value })} maxLength={100} placeholder="부산 → 고척 1호차" className={input} /></Field>
              <Field label="출발 장소"><input value={bus.departurePlace} onChange={e => setBus(index, { departurePlace: e.target.value })} maxLength={200} className={input} /></Field>
              <Field label="출발 시각" hint="모집이 끝난 뒤여야 해요."><input type="datetime-local" value={bus.departureAt} onChange={e => setBus(index, { departureAt: e.target.value })} className={input} /></Field>
              <Field label="복귀 출발 (편도면 비움)"><input type="datetime-local" value={bus.returnAt} onChange={e => setBus(index, { returnAt: e.target.value })} className={input} /></Field>
              <Field label="좌석 수"><input value={bus.totalSeats} onChange={e => setBus(index, { totalSeats: e.target.value.replace(/\D/g, '') })} inputMode="numeric" className={input} /></Field>
              <Field label="운행 최소 인원" hint="마감 때 이 인원이 안 되면 그 버스만 취소·환불돼요.">
                <input value={bus.minPassengers} onChange={e => setBus(index, { minPassengers: e.target.value.replace(/\D/g, '') })} inputMode="numeric" className={input} />
              </Field>
              <div className="sm:col-span-2 flex justify-end">
                <button type="button" className={`${button} inline-flex items-center gap-1`} disabled={draft.buses.length <= 1}
                  onClick={() => set({ buses: draft.buses.filter((_, i) => i !== index) })}><Trash2 className="w-3.5 h-3.5" /> 버스 지우기</button>
              </div>
            </div>
          ))}
        </section>
      )}

      {isAd && (
        <section className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 grid grid-cols-1 sm:grid-cols-2 gap-3">
          <h3 className="sm:col-span-2 text-sm font-black">광고 게재 정보</h3>
          <Field label="광고 장소"><input value={draft.adPlace} onChange={e => set({ adPlace: e.target.value })} maxLength={200} placeholder="2호선 삼성역 스크린도어" className={input} /></Field>
          <ImageUploadField label="시안 이미지 (선택)" value={draft.designUrl} onChange={designUrl => set({ designUrl })}
            inputClassName={input} />
          <Field label="게재 시작일"><input type="date" value={draft.adStartsOn} onChange={e => set({ adStartsOn: e.target.value })} className={input} /></Field>
          <Field label="게재 종료일"><input type="date" value={draft.adEndsOn} onChange={e => set({ adEndsOn: e.target.value })} className={input} /></Field>
        </section>
      )}

      {error && <p role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">{error}</p>}
      <div className="flex flex-wrap justify-end gap-2">
        <button type="button" disabled={busy} onClick={() => void save(false)}
          className="px-4 py-2.5 rounded-xl border-2 border-stone-900 bg-white text-sm font-black cursor-pointer disabled:opacity-40">저장</button>
        <button type="button" disabled={busy} onClick={() => void save(true)}
          className="px-4 py-2.5 rounded-xl border-2 border-stone-900 bg-amber-400 hover:bg-amber-300 text-sm font-black cursor-pointer disabled:opacity-40">저장하고 심사 요청</button>
      </div>
    </div>
  );
}

// ---------- 후원자 ----------

function Backers({ row, onBack }: { row: PartnerFundingRow; onBack: () => void }) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<BackerRow> | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    fetchFundingBackers(row.fundingId, page, controller.signal)
      .then(result => { setData(result); setError(''); })
      .catch(e => { if (!controller.signal.aborted) setError(errorText(e)); });
    return () => controller.abort();
  }, [row.fundingId, page]);

  return (
    <div className="space-y-3">
      <button type="button" onClick={onBack} className="flex items-center gap-1 text-sm font-bold text-stone-700 hover:text-stone-950 cursor-pointer">
        <ArrowLeft className="w-4 h-4" /> 펀딩 목록
      </button>
      <section className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3">
        <h2 className="text-base font-black break-words">{row.title} · 후원자</h2>
        {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
        {!data ? <p role="status" className="text-sm text-stone-500">불러오는 중…</p>
          : data.content.length === 0 ? <p className="py-6 text-center text-sm text-stone-400">아직 후원이 없어요.</p>
          : (
            <ul className="divide-y divide-stone-100">
              {data.content.map(backer => {
                const status = PLEDGE_LABEL[backer.status] ?? PLEDGE_LABEL.PLEDGED;
                return (
                  <li key={backer.pledgeId} className="py-2.5 flex flex-wrap items-center justify-between gap-2 text-sm">
                    <div className="min-w-0">
                      <span className="font-black">{backer.nickname}</span>
                      <span className="text-stone-600 break-words"> · {backer.rewardName}{backer.busRouteName && ` · ${backer.busRouteName}`} × {backer.qty}</span>
                      <div className="text-[11px] text-stone-500">{fundingTime(backer.pledgedAt)}</div>
                    </div>
                    <div className="flex items-center gap-2">
                      <span className="font-mono font-bold">{won(backer.amount)}</span>
                      <span className={`rounded-full px-2 py-0.5 text-[11px] font-bold ${status.tone}`}>{status.label}</span>
                    </div>
                  </li>
                );
              })}
            </ul>
          )}
        {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
      </section>
    </div>
  );
}
