import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import QRCode from 'qrcode';
import { X } from 'lucide-react';
import { fetchTicketQr, formatServerTime, showTimeLabel, type TicketQr } from '../api/myTicketing';
import { useBlockBackground, useEscapeToClose } from '../utils/modalBackground';

/**
 * [T-16] 회전 QR 모바일 티켓. 서버가 계산한 QR을 30초 구간이 끝날 때마다 다시 받아 그린다.
 * 남은 시간 막대는 서버 시각 기준 (PC·휴대폰 시계가 틀려도 맞게).
 */
export function TicketQrModal({ ticketId, onClose }: { ticketId: number; onClose: () => void }) {
  const [qr, setQr] = useState<TicketQr | null>(null);
  const [image, setImage] = useState('');
  const [error, setError] = useState('');
  const [now, setNow] = useState(Date.now());
  const offset = useRef(0);
  const dialog = useRef<HTMLDivElement>(null);
  // 내 티켓 화면 안에서 열리므로 body에 그리고, 그동안 뒤쪽 화면을 막는다. Esc는 포커스가 어디 있든 닫는다
  useBlockBackground(true);
  useEscapeToClose(true, onClose);

  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    // 탭이 다시 보여 새로 부르면 앞서 보낸 요청의 결과는 버린다 (조회 사슬이 둘로 늘지 않게)
    let generation = 0;
    async function load() {
      const current = ++generation;
      const stale = () => current !== generation || controller.signal.aborted;
      try {
        const result = await fetchTicketQr(ticketId, controller.signal);
        if (stale()) return;
        const serverOffset = result.serverNow - Date.now();
        const dataUrl = result.payload ? await QRCode.toDataURL(result.payload, { width: 280, margin: 1, errorCorrectionLevel: 'M' }) : '';
        if (stale()) return;
        offset.current = serverOffset;
        setQr(result);
        setError('');
        setImage(dataUrl);
        if (result.payload) {
          timer = setTimeout(load, Math.max(500, result.windowEndsAt - (Date.now() + offset.current) + 200));
        }
      } catch (e) {
        if (stale()) return;
        setError(e instanceof Error ? e.message : '티켓을 불러오지 못했어요.');
        timer = setTimeout(load, 3000);
      }
    }
    load();
    // 탭을 다시 보면 바로 새 QR을 받는다 (잠든 동안 만료됐을 수 있음)
    const onVisible = () => { if (document.visibilityState === 'visible') { clearTimeout(timer); load(); } };
    document.addEventListener('visibilitychange', onVisible);
    return () => { controller.abort(); clearTimeout(timer); document.removeEventListener('visibilitychange', onVisible); };
  }, [ticketId]);

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 250);
    dialog.current?.focus();
    return () => clearInterval(timer);
  }, []);

  const serverNow = now + offset.current;
  const remaining = qr?.payload ? Math.max(0, qr.windowEndsAt - serverNow) : 0;
  const statusText: Record<string, string> = {
    TRANSFERRING: '양도 진행 중이라 QR을 쓸 수 없어요.',
    USED: '입장 완료된 티켓이에요.',
    VOID: '취소되었거나 양도된 티켓이에요.',
  };

  return createPortal(
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4" onClick={onClose}>
      <div ref={dialog} role="dialog" aria-modal="true" aria-labelledby="ticket-qr-title" tabIndex={-1}
        onClick={e => e.stopPropagation()}
        className="w-full max-w-sm space-y-4 rounded-2xl bg-white p-5 outline-none">
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 id="ticket-qr-title" className="break-words text-lg font-black">{qr?.eventTitle ?? '모바일 티켓'}</h2>
            {qr && <p className="text-sm text-stone-600">{showTimeLabel(qr.showStartsAt, qr.roundNo)} · {qr.venue ?? '장소 미정'}</p>}
          </div>
          <button type="button" onClick={onClose} aria-label="닫기"
            className="cursor-pointer rounded-full p-1.5 text-stone-600 hover:bg-stone-100"><X size={18} /></button>
        </div>
        {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
        {qr && <>
          <p className="text-center text-2xl font-black tracking-tight">{qr.seatName}</p>
          {qr.payload && image ? (
            <div className="space-y-2">
              <img src={image} alt={`${qr.seatName} 입장 QR`} className="mx-auto size-64 rounded-lg border border-stone-200" />
              <div className="h-1.5 overflow-hidden rounded-full bg-stone-200" aria-hidden="true">
                <div className="h-full bg-stone-900 transition-[width] duration-200"
                  style={{ width: `${Math.min(100, (remaining / 30000) * 100)}%` }} />
              </div>
              <p className="text-center text-xs text-stone-600">{Math.ceil(remaining / 1000)}초 뒤 QR이 바뀌어요. 캡처한 화면으로는 입장할 수 없어요.</p>
              <details className="text-xs text-stone-500">
                <summary className="cursor-pointer">카메라가 안 될 때 검표원에게 보여 줄 코드</summary>
                <p className="mt-1 break-all font-mono">{qr.payload}</p>
              </details>
            </div>
          ) : (
            <p className="rounded-lg bg-stone-100 p-4 text-center text-sm text-stone-700">
              {statusText[qr.status] ?? '지금은 QR을 표시할 수 없어요.'}
              {qr.usedAt && <span className="mt-1 block text-xs">{formatServerTime(qr.usedAt)} 입장</span>}
            </p>
          )}
        </>}
      </div>
    </div>,
    document.body,
  );
}
