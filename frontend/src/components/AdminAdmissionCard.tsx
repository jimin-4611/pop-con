import { useEffect, useState } from 'react';
import { ApiError } from '../api/http';
import { AdmissionStatus, AdmissionVerdict, fetchAdmissionStatus } from '../api/admissionStatus';

const POLL_MS = 3000;

const VERDICT: Record<AdmissionVerdict, { label: string; tone: string }> = {
  HEALTHY: { label: '여유', tone: 'bg-emerald-100 border-emerald-700 text-emerald-800' },
  BUSY: { label: '유지', tone: 'bg-amber-100 border-amber-700 text-amber-800' },
  OVERLOADED: { label: '과부하', tone: 'bg-rose-100 border-rose-700 text-rose-800' },
  NO_REPORT: { label: '보고 없음', tone: 'bg-stone-100 border-stone-500 text-stone-600' },
  FIXED: { label: '고정', tone: 'bg-sky-100 border-sky-700 text-sky-800' },
};

const clock = (time: number) => new Date(time).toTimeString().slice(0, 8);
const seconds = (millis: number) => `${Number((millis / 1000).toFixed(1))}초`;

/** [T-18] 관리자: 서버 부하로 정한 대기실 입장 속도와 그 근거 */
export function AdminAdmissionCard() {
  const [status, setStatus] = useState<AdmissionStatus | null>(null);
  const [failure, setFailure] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    let timer: ReturnType<typeof setTimeout>;
    const load = async () => {
      try {
        const next = await fetchAdmissionStatus();
        if (!alive) return;
        setStatus(next);
        setFailure(null);
      } catch (error) {
        if (!alive) return;
        setFailure(error instanceof ApiError && error.status === 404
          ? '이 서버에는 입장 속도 API가 없어요.'
          : '입장 속도를 불러오지 못했어요.');
      }
      if (alive) timer = setTimeout(load, document.hidden ? POLL_MS * 4 : POLL_MS);
    };
    void load();
    return () => { alive = false; clearTimeout(timer); };
  }, []);

  const verdict = status?.verdict ? VERDICT[status.verdict] : null;

  return (
    <section className="bg-white border-2 border-stone-900 rounded-2xl p-3.5 shadow-[4px_4px_0_0_#1c1917]">
      <h2 className="flex items-center justify-between pb-2 mb-2.5 border-b-2 border-stone-900 text-sm font-black">
        대기실 입장 속도
        <small className="text-[11px] font-bold text-stone-500">
          {status?.updatedAt ? `${clock(status.updatedAt)} 조절` : '조절 전'}
        </small>
      </h2>
      {failure && <p role="alert" className="mb-2 text-xs font-bold text-rose-700">{failure}</p>}
      {status && (
        <>
          <div className="flex items-center gap-2.5">
            <b className="font-mono text-2xl font-black">{status.rate}</b>
            <span className="text-xs font-bold text-stone-600">명/초</span>
            {verdict && (
              <span className={`ml-auto text-[11px] font-black px-2 rounded-full border-[1.5px] ${verdict.tone}`}>{verdict.label}</span>
            )}
          </div>
          {status.reason && <p className="mt-1 text-[11px] text-stone-500 break-words">{status.reason}</p>}
          <p className="mt-2 text-xs">
            {status.rooms === 0
              ? '지금 입장시킬 회차가 없어요'
              : <>입장 대상 회차 <b>{status.rooms}개</b> · 회차마다 {seconds(status.intervalMillis)}에 <b>{status.batchPerRoom}명</b></>}
          </p>
          <table className="w-full mt-2 text-xs">
            <thead>
              <tr className="text-[10.5px] text-stone-500 text-left">
                <th className="font-bold py-1">서버</th>
                <th className="font-bold text-right">p95 (요청)</th>
                <th className="font-bold text-right">DB 대기</th>
                <th className="font-bold text-right">CPU</th>
              </tr>
            </thead>
            <tbody>
              {status.servers.length === 0 && (
                <tr><td colSpan={4} className="py-2 text-center text-stone-500">최근 5초 동안 부하를 보고한 서버가 없어요</td></tr>
              )}
              {status.servers.map(server => (
                <tr key={server.instanceId} className="border-t border-stone-200">
                  <td className="py-1 font-mono truncate max-w-[120px]">{server.instanceId}</td>
                  <td className="text-right font-mono">{server.p95Millis}ms ({server.requests})</td>
                  <td className="text-right font-mono">{server.dbWaiting}</td>
                  <td className="text-right font-mono">{server.cpu < 0 ? '-' : `${Math.round(server.cpu * 100)}%`}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </section>
  );
}
