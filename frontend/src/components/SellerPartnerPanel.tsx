import { useEffect, useState } from 'react';
import { BarChart3, Eye, EyeOff, Link2, Pencil, Plus, Save, Search, ShoppingBag, X } from 'lucide-react';
import {
  DailyClick, EventOption, SellerProduct, SellerProductInput, SellerProfile, createSellerProduct, errorText,
  fetchMySeller, fetchProductClicks, fetchSellerProducts, saveMySeller, searchLinkableEvents, shortDate,
  updateSellerProduct, won,
} from '../api/sellerStay';
import { ImageUploadField } from './upload/ImageUploadField';

/**
 * [E-01] 판매처 정보, [E-02] 상품 링크 등록·행사 연결, [E-03] 클릭 통계 (관계자 유형 SELLER).
 * 판매는 판매처 사이트에서 하고, 우리는 행사 상세에 상품을 보여 주고 클릭만 센다.
 */

const input = 'w-full rounded-xl border-2 border-stone-300 focus:border-stone-900 outline-none px-3 py-2 text-sm bg-white';
const label = 'block text-xs font-bold text-stone-700 space-y-1';
const groupLabel = 'block text-xs font-bold text-stone-700';
const CLICK_DAYS = 30; // 서버 Policy.SELLER_CLICK_STAT_DAYS

const emptyProduct: SellerProductInput = { title: '', imageUrl: '', price: null, externalUrl: '', visible: true, eventIds: [] };

export function SellerPartnerPanel({ onMessage }: { onMessage: (text: string) => void }) {
  const [seller, setSeller] = useState<SellerProfile | null | undefined>(undefined);
  const [profile, setProfile] = useState({ name: '', description: '', logoUrl: '', homepageUrl: '' });
  const [products, setProducts] = useState<SellerProduct[]>([]);
  const [editing, setEditing] = useState<{ linkId: number | null; form: SellerProductInput; events: EventOption[] } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const loadProducts = () => fetchSellerProducts().then(setProducts).catch(e => setError(errorText(e)));

  useEffect(() => {
    fetchMySeller().then(result => {
      setSeller(result);
      if (result) {
        setProfile({ name: result.name, description: result.description ?? '', logoUrl: result.logoUrl ?? '', homepageUrl: result.homepageUrl ?? '' });
        void loadProducts();
      }
    }).catch(e => { setSeller(null); setError(errorText(e)); });
  }, []);

  async function saveProfile() {
    if (busy) return;
    setBusy(true);
    setError('');
    try {
      const saved = await saveMySeller(profile);
      const first = !seller;
      setSeller(saved);
      onMessage(first ? '판매처를 만들었어요. 이제 상품 링크를 올릴 수 있어요.' : '판매처 정보를 저장했어요.');
      if (first) void loadProducts();
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  async function saveProduct() {
    if (!editing || busy) return;
    setBusy(true);
    setError('');
    try {
      const body = { ...editing.form, eventIds: editing.events.map(e => e.eventId) };
      if (editing.linkId == null) await createSellerProduct(body);
      else await updateSellerProduct(editing.linkId, body);
      onMessage(editing.linkId == null ? '상품 링크를 올렸어요.' : '상품 링크를 고쳤어요.');
      setEditing(null);
      await loadProducts();
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  if (seller === undefined) return <p role="status" className="text-sm text-stone-400 py-3">불러오는 중…</p>;

  return (
    <div className="space-y-4">
      {error && <p role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">{error}</p>}

      <section className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3" aria-labelledby="seller-profile-title">
        <h2 id="seller-profile-title" className="text-sm font-black text-stone-900 flex items-center gap-1.5 pb-2 border-b-2 border-stone-900">
          <ShoppingBag className="w-4 h-4" />
          판매처 정보
          {!seller && <span className="font-normal text-stone-500 text-xs">· 먼저 판매처를 만들어 주세요</span>}
        </h2>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <label className={label}><span>판매처 이름 *</span>
            <input className={input} value={profile.name} maxLength={100} onChange={e => setProfile({ ...profile, name: e.target.value })} />
          </label>
          <label className={label}><span>홈페이지 주소</span>
            <input className={input} value={profile.homepageUrl} maxLength={500} placeholder="https://"
              onChange={e => setProfile({ ...profile, homepageUrl: e.target.value })} />
          </label>
          <ImageUploadField label="로고 이미지" value={profile.logoUrl} labelClassName={groupLabel} inputClassName={input}
            onChange={logoUrl => setProfile(current => ({ ...current, logoUrl }))} />
          <label className={`${label} sm:col-span-2`}><span>소개</span>
            <textarea className={input} rows={2} value={profile.description} maxLength={500}
              onChange={e => setProfile({ ...profile, description: e.target.value })} />
          </label>
        </div>
        <div className="flex justify-end">
          <button type="button" onClick={() => void saveProfile()} disabled={busy || !profile.name.trim()}
            className="flex items-center gap-1.5 px-4 py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-sm font-black cursor-pointer disabled:opacity-40 disabled:cursor-default">
            <Save className="w-4 h-4" />{seller ? '저장' : '판매처 만들기'}
          </button>
        </div>
      </section>

      {seller && (
        <section className="space-y-3" aria-labelledby="seller-products-title">
          <div className="flex flex-wrap items-center justify-between gap-3 bg-white border-2 border-stone-900 rounded-2xl p-4">
            <div className="min-w-0">
              <h2 id="seller-products-title" className="text-sm font-black text-stone-900">판매 링크</h2>
              <p className="text-xs text-stone-500">상품 구매 페이지 주소를 올리고 행사와 연결하면 행사 상세 "관련 상품"에 보여요.</p>
            </div>
            <button type="button" onClick={() => setEditing({ linkId: null, form: emptyProduct, events: [] })} disabled={editing !== null}
              className="flex items-center gap-1.5 px-4 py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 border-2 border-stone-900 text-sm font-black cursor-pointer disabled:opacity-40 disabled:cursor-default">
              <Plus className="w-4 h-4" />새 판매 링크
            </button>
          </div>

          {editing && (
            <ProductForm value={editing.form} events={editing.events} busy={busy} isNew={editing.linkId == null}
              onChange={(form, events) => setEditing({ ...editing, form, events })}
              onCancel={() => setEditing(null)} onSave={() => void saveProduct()} />
          )}

          {products.length === 0 && !editing && (
            <p className="text-sm text-stone-500 bg-white border-2 border-dashed border-stone-300 rounded-2xl p-6 text-center">아직 올린 판매 링크가 없어요.</p>
          )}
          {products.map(product => (
            <ProductRow key={product.linkId} product={product}
              onEdit={() => setEditing({
                linkId: product.linkId,
                form: { title: product.title, imageUrl: product.imageUrl ?? '', price: product.price, externalUrl: product.externalUrl,
                  visible: product.status === 'VISIBLE', eventIds: product.events.map(e => e.eventId) },
                events: product.events,
              })} />
          ))}
        </section>
      )}
    </div>
  );
}

function ProductForm({ value, events, busy, isNew, onChange, onCancel, onSave }: {
  value: SellerProductInput;
  events: EventOption[];
  busy: boolean;
  isNew: boolean;
  onChange: (form: SellerProductInput, events: EventOption[]) => void;
  onCancel: () => void;
  onSave: () => void;
}) {
  const [keyword, setKeyword] = useState('');
  const [results, setResults] = useState<EventOption[]>([]);
  const [searchError, setSearchError] = useState('');

  useEffect(() => {
    const text = keyword.trim();
    if (!text) { setResults([]); return; }
    const controller = new AbortController();
    const timer = setTimeout(() => {
      searchLinkableEvents(text, controller.signal)
        .then(list => { setResults(list); setSearchError(''); })
        .catch(e => { if (!controller.signal.aborted) setSearchError(errorText(e)); });
    }, 250);
    return () => { clearTimeout(timer); controller.abort(); };
  }, [keyword]);

  const set = (patch: Partial<SellerProductInput>) => onChange({ ...value, ...patch }, events);

  return (
    <div className="bg-white border-2 border-stone-900 rounded-2xl p-4 sm:p-5 space-y-3">
      <h3 className="text-sm font-black text-stone-900">{isNew ? '새 판매 링크' : '판매 링크 고치기'}</h3>
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <label className={`${label} sm:col-span-2`}><span>상품 이름 *</span>
          <input className={input} value={value.title} maxLength={150} onChange={e => set({ title: e.target.value })} />
        </label>
        <label className={`${label} sm:col-span-2`}><span>구매 페이지 주소 *</span>
          <input className={input} value={value.externalUrl} maxLength={500} placeholder="https://" onChange={e => set({ externalUrl: e.target.value })} />
        </label>
        <ImageUploadField label="상품 이미지" value={value.imageUrl} labelClassName={groupLabel} inputClassName={input}
          onChange={imageUrl => set({ imageUrl })} />
        <label className={label}><span>표시 가격 (원, 비우면 "가격은 판매처에서")</span>
          <input className={input} type="number" min={0} inputMode="numeric" value={value.price ?? ''}
            onChange={e => set({ price: e.target.value === '' ? null : Math.max(0, Math.floor(Number(e.target.value))) })} />
        </label>
      </div>
      <label className="flex items-center gap-2 text-sm font-bold text-stone-800 cursor-pointer">
        <input type="checkbox" checked={value.visible} onChange={e => set({ visible: e.target.checked })} />
        행사 상세에 보이기
      </label>

      <div className="space-y-2">
        <div className="text-xs font-bold text-stone-700 flex items-center gap-1"><Link2 className="w-3.5 h-3.5" />연결할 행사 (최대 10개)</div>
        {events.length > 0 && (
          <div className="flex flex-wrap gap-1.5">
            {events.map(ev => (
              <span key={ev.eventId} className="inline-flex items-center gap-1 pl-2.5 pr-1 py-1 rounded-full bg-purple-50 border border-purple-300 text-xs font-bold text-purple-950 max-w-full">
                <span className="truncate">{ev.title}</span>
                <button type="button" aria-label={`${ev.title} 연결 빼기`} onClick={() => onChange(value, events.filter(e => e.eventId !== ev.eventId))}
                  className="w-5 h-5 rounded-full hover:bg-purple-200 flex items-center justify-center cursor-pointer flex-shrink-0"><X className="w-3 h-3" /></button>
              </span>
            ))}
          </div>
        )}
        <div className="relative">
          <Search className="w-4 h-4 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input className={`${input} pl-9`} value={keyword} onChange={e => setKeyword(e.target.value)} placeholder="행사 제목으로 찾기" />
        </div>
        {searchError && <p className="text-xs font-bold text-rose-700">{searchError}</p>}
        {results.length > 0 && (
          <ul className="max-h-48 overflow-y-auto rounded-xl border border-stone-300 divide-y divide-stone-200">
            {results.map(ev => {
              const added = events.some(e => e.eventId === ev.eventId);
              return (
                <li key={ev.eventId}>
                  <button type="button" disabled={added || events.length >= 10}
                    onClick={() => onChange(value, [...events, ev])}
                    className="w-full text-left px-3 py-2 text-xs hover:bg-stone-50 cursor-pointer disabled:opacity-40 disabled:cursor-default flex justify-between gap-2">
                    <span className="font-bold text-stone-900 truncate">{ev.title}</span>
                    <span className="text-stone-500 flex-shrink-0">{added ? '연결됨' : `${shortDate(ev.startDate)}~${shortDate(ev.endDate)}`}</span>
                  </button>
                </li>
              );
            })}
          </ul>
        )}
      </div>

      <div className="flex justify-end gap-2">
        <button type="button" onClick={onCancel} className="px-4 py-2.5 rounded-xl border-2 border-stone-300 text-sm font-bold cursor-pointer">닫기</button>
        <button type="button" onClick={onSave} disabled={busy || !value.title.trim() || !value.externalUrl.trim()}
          className="flex items-center gap-1.5 px-4 py-2.5 rounded-xl bg-stone-900 text-white text-sm font-black cursor-pointer disabled:opacity-40 disabled:cursor-default">
          <Save className="w-4 h-4" />저장
        </button>
      </div>
    </div>
  );
}

function ProductRow({ product, onEdit }: { product: SellerProduct; onEdit: () => void }) {
  const [clicks, setClicks] = useState<DailyClick[] | null>(null);
  const [open, setOpen] = useState(false);

  async function toggleStats() {
    if (!open && clicks === null) setClicks(await fetchProductClicks(product.linkId).catch(() => []));
    setOpen(!open);
  }

  const peak = Math.max(1, ...(clicks ?? []).map(c => c.clickCount));

  return (
    <div className="bg-white border-2 border-stone-900 rounded-2xl p-3 sm:p-4 space-y-3">
      <div className="flex gap-3">
        {product.imageUrl
          ? <img src={product.imageUrl} alt="" referrerPolicy="no-referrer" className="w-16 h-16 rounded-xl object-cover bg-stone-100 flex-shrink-0" />
          : <div className="w-16 h-16 rounded-xl bg-amber-50 flex items-center justify-center flex-shrink-0"><ShoppingBag className="w-6 h-6 text-amber-400" /></div>}
        <div className="min-w-0 flex-1 space-y-1">
          <div className="flex flex-wrap items-center gap-1.5">
            <span className={`inline-flex items-center gap-1 rounded-md px-2 py-0.5 text-[11px] font-bold ${
              product.status === 'VISIBLE' ? 'bg-emerald-100 text-emerald-900' : 'bg-stone-100 text-stone-600'}`}>
              {product.status === 'VISIBLE' ? <Eye className="w-3 h-3" /> : <EyeOff className="w-3 h-3" />}
              {product.status === 'VISIBLE' ? '보이는 중' : '숨김'}
            </span>
            <span className="text-sm font-black text-stone-900 truncate">{product.title}</span>
          </div>
          <div className="text-xs text-stone-600 break-all">{product.externalUrl}</div>
          <div className="text-xs text-stone-700 flex flex-wrap gap-x-3">
            <span>{product.price != null ? won(product.price) : '가격 미표시'}</span>
            <span>클릭 {product.clickCount.toLocaleString('ko-KR')} (최근 {CLICK_DAYS}일 {product.recentClickCount.toLocaleString('ko-KR')})</span>
            <span>찜 {product.wishCount.toLocaleString('ko-KR')}</span>
          </div>
          <div className="text-[11px] text-purple-900">
            {product.events.length === 0 ? '연결된 행사 없음' : product.events.map(e => e.title).join(' · ')}
          </div>
        </div>
      </div>
      <div className="flex flex-wrap gap-2">
        <button type="button" onClick={onEdit} className="inline-flex items-center gap-1 rounded-lg border border-stone-300 px-3 py-1.5 text-xs font-bold hover:bg-stone-100 cursor-pointer">
          <Pencil className="w-3.5 h-3.5" />고치기
        </button>
        <button type="button" onClick={() => void toggleStats()} aria-expanded={open}
          className="inline-flex items-center gap-1 rounded-lg border border-stone-300 px-3 py-1.5 text-xs font-bold hover:bg-stone-100 cursor-pointer">
          <BarChart3 className="w-3.5 h-3.5" />일별 클릭
        </button>
      </div>
      {open && clicks && (
        clicks.length === 0
          ? <p className="text-xs text-stone-500">최근 {CLICK_DAYS}일 클릭이 없어요.</p>
          : (
            <ul className="space-y-1" aria-label="일별 클릭 수">
              {clicks.map(day => (
                <li key={day.statDate} className="flex items-center gap-2 text-[11px]">
                  <span className="w-10 text-stone-500 flex-shrink-0 tabular-nums">{shortDate(day.statDate)}</span>
                  <span className="flex-1 min-w-0">
                    <span className="block h-3 rounded-sm bg-amber-400" style={{ width: `${Math.max(4, (day.clickCount / peak) * 100)}%` }} />
                  </span>
                  <span className="w-8 text-right font-bold tabular-nums flex-shrink-0">{day.clickCount}</span>
                </li>
              ))}
            </ul>
          )
      )}
    </div>
  );
}
