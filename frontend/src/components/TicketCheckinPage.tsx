import { useCallback, useEffect, useRef, useState } from 'react';
import { ArrowLeft, Camera, CameraOff, CheckCircle2, ScanLine, XCircle } from 'lucide-react';
import { checkinTicket, fetchCheckinSummary, formatServerTime, type CheckinResult, type CheckinSummary } from '../api/myTicketing';

/**
 * [T-16] 관계자 검표 화면 (휴대폰 브라우저 카메라). QR을 읽어 서버에 보내면 서버가 판정한다.
 * 카메라 QR 인식은 브라우저 내장 BarcodeDetector를 쓴다 (안드로이드 크롬 등). 없으면 코드를 붙여 넣어 검표한다.
 * TODO(확인 필요): BarcodeDetector가 없는 브라우저(아이폰 사파리, 윈도우 크롬)용 QR 인식 라이브러리를 넣을지
 */

interface DetectedBarcode { rawValue: string }
interface BarcodeDetectorLike { detect(source: CanvasImageSource): Promise<DetectedBarcode[]> }
type BarcodeDetectorCtor = new (options: { formats: string[] }) => BarcodeDetectorLike;

const SAME_CODE_PAUSE_MS = 3000;

export function TicketCheckinPage({ ticketingId, onBack }: { ticketingId: string; onBack: () => void }) {
  const [summary, setSummary] = useState<CheckinSummary | null>(null);
  const [error, setError] = useState('');
  const [result, setResult] = useState<CheckinResult | null>(null);
  const [manual, setManual] = useState('');
  const [scanning, setScanning] = useState(false);
  const [busy, setBusy] = useState(false);
  const video = useRef<HTMLVideoElement>(null);
  const lastCode = useRef({ code: '', at: 0 });
  const Detector = (window as unknown as { BarcodeDetector?: BarcodeDetectorCtor }).BarcodeDetector;

  useEffect(() => {
    const controller = new AbortController();
    fetchCheckinSummary(ticketingId, controller.signal).then(setSummary)
      .catch(e => { if (!controller.signal.aborted) setError(e instanceof Error ? e.message : '검표 정보를 불러오지 못했어요.'); });
    return () => controller.abort();
  }, [ticketingId]);

  const submit = useCallback(async (payload: string) => {
    const code = payload.trim();
    if (!code) return;
    const now = Date.now();
    // 카메라가 같은 QR을 연달아 읽어도 잠깐은 한 번만 보낸다
    if (lastCode.current.code === code && now - lastCode.current.at < SAME_CODE_PAUSE_MS) return;
    lastCode.current = { code, at: now };
    setBusy(true);
    try {
      const next = await checkinTicket(ticketingId, code);
      setResult(next);
      setSummary(current => current && { ...current, issued: next.issued, used: next.used });
      navigator.vibrate?.(next.ok ? 80 : [60, 60, 60]);
    } catch (e) {
      setResult({ ok: false, reason: e instanceof Error ? e.message : '검표하지 못했어요.', ticketId: null, seatName: null,
        holderNickname: null, usedAt: null, issued: summary?.issued ?? 0, used: summary?.used ?? 0 });
    } finally {
      setBusy(false);
    }
  }, [ticketingId, summary]);

  useEffect(() => {
    if (!scanning || !Detector) return;
    let stream: MediaStream | undefined;
    let timer: ReturnType<typeof setInterval> | undefined;
    let stopped = false;
    const detector = new Detector({ formats: ['qr_code'] });
    navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } }).then(media => {
      if (stopped) { media.getTracks().forEach(track => track.stop()); return; }
      stream = media;
      if (video.current) {
        video.current.srcObject = media;
        void video.current.play();
      }
      timer = setInterval(async () => {
        if (!video.current || video.current.readyState < 2) return;
        try {
          const codes = await detector.detect(video.current);
          if (codes[0]) void submit(codes[0].rawValue);
        } catch {
          // 다음 프레임에서 다시 시도
        }
      }, 400);
    }).catch(() => {
      setError('카메라를 열 수 없어요. 브라우저 카메라 권한을 확인하거나 코드를 붙여 넣어 주세요.');
      setScanning(false);
    });
    return () => {
      stopped = true;
      clearInterval(timer);
      stream?.getTracks().forEach(track => track.stop());
    };
  }, [scanning, Detector, submit]);

  return (
    <article className="space-y-5 pb-10">
      <button type="button" onClick={onBack} className="inline-flex cursor-pointer items-center gap-1.5 text-sm font-semibold text-stone-600">
        <ArrowLeft size={16} /> 티켓팅 상세
      </button>
      <div>
        <h1 className="flex items-center gap-2 text-2xl font-black"><ScanLine size={22} /> 검표</h1>
        {summary && <p className="mt-1 break-words text-sm text-stone-600">{summary.eventTitle} · {formatServerTime(summary.showStartsAt)}</p>}
      </div>
      {error && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{error}</p>}

      {summary && (
        <div className="grid grid-cols-2 gap-3">
          <div className="rounded-xl border border-stone-200 bg-white p-4">
            <p className="text-xs text-stone-500">입장</p>
            <p className="text-2xl font-black tabular-nums">{summary.used} <span className="text-base font-semibold text-stone-500">/ {summary.issued}</span></p>
          </div>
          <div className="rounded-xl border border-stone-200 bg-white p-4">
            <p className="text-xs text-stone-500">검표 시간</p>
            <p className={`text-sm font-bold ${summary.open ? 'text-emerald-700' : 'text-stone-600'}`}>{summary.open ? '검표 중' : '검표 시간 아님'}</p>
            <p className="text-xs text-stone-500">{formatServerTime(summary.opensAt)} ~ {formatServerTime(summary.showEndsAt)}</p>
          </div>
        </div>
      )}

      {result && (
        <div role="status" className={`flex items-start gap-3 rounded-xl border-2 p-4 ${result.ok ? 'border-emerald-500 bg-emerald-50' : 'border-rose-500 bg-rose-50'}`}>
          {result.ok ? <CheckCircle2 className="shrink-0 text-emerald-600" size={28} /> : <XCircle className="shrink-0 text-rose-600" size={28} />}
          <div className="min-w-0">
            <p className="text-lg font-black">{result.ok ? '입장 확인' : '입장 불가'}</p>
            {result.seatName && <p className="font-bold">{result.seatName}{result.holderNickname ? ` · ${result.holderNickname}` : ''}</p>}
            {result.reason && <p className="break-words text-sm">{result.reason}</p>}
          </div>
        </div>
      )}

      <section className="space-y-3 rounded-xl border border-stone-200 bg-white p-4">
        {Detector ? (
          <>
            <button type="button" onClick={() => setScanning(value => !value)}
              className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-lg bg-stone-900 px-4 py-3 text-sm font-bold text-white hover:bg-stone-700">
              {scanning ? <><CameraOff size={16} /> 카메라 끄기</> : <><Camera size={16} /> 카메라로 QR 읽기</>}
            </button>
            {scanning && <video ref={video} muted playsInline className="aspect-square w-full rounded-lg bg-black object-cover" />}
          </>
        ) : (
          <p className="text-sm text-stone-600">이 브라우저는 카메라 QR 인식을 지원하지 않아요. 티켓 화면의 코드를 붙여 넣어 검표하세요.</p>
        )}
        <form className="flex gap-2" onSubmit={e => { e.preventDefault(); lastCode.current = { code: '', at: 0 }; void submit(manual); }}>
          <label htmlFor="checkin-code" className="sr-only">티켓 코드</label>
          <input id="checkin-code" value={manual} onChange={e => setManual(e.target.value)} placeholder="PC1.123.abc…"
            autoComplete="off" className="min-w-0 flex-1 rounded-lg border border-stone-300 px-3 py-2 font-mono text-sm" />
          <button type="submit" disabled={busy || !manual.trim()}
            className="cursor-pointer rounded-lg border border-stone-300 px-3 py-2 text-sm font-semibold disabled:opacity-50">확인</button>
        </form>
      </section>
    </article>
  );
}
