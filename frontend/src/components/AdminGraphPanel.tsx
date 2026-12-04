import { useEffect, useRef, useState } from 'react';
import { ApiError } from '../api/http';
import { MetricPoint, SystemMetrics, fetchSystemMetrics } from '../api/systemStatus';

/** 다시 묻는 간격 (ms). 서버가 재는 간격과 같다 */
const POLL_MS = 3000;
/** 고를 수 있는 범위 (분). 서버가 30분까지 남겨 둔다 */
const RANGES = [5, 15, 30];
/** 서버별 선 색. 순서를 바꾸지 않는다 (색이 서버를 따라간다). 서버는 서비스당 최대 6대다 */
const SERVER_COLORS = ['#257de0', '#f47230', '#00b894', '#f2a600', '#ee7fac', '#008a17'];
/** 전체 합계를 그리는 색 */
const TOTAL_COLOR = '#1c1917';
/** 이미 꺼진 서버의 남은 기록. 다시 띄우면 서버가 새로 생기므로 예전 서버들은 색을 따로 주지 않고 한 색으로 둔다 */
const GONE_COLOR = '#a8a29e';
const GRID = '#e7e5e4';
const INK = '#57534e';

// 카드 폭(약 260~520px)에 맞춘 좌표계. 더 크게 잡으면 줄어들면서 눈금 글자가 읽히지 않는다
const W = 340;
const H = 150;
const PAD = { left: 38, right: 8, top: 8, bottom: 20 };

interface Line {
  id: string;
  name: string;
  color: string;
  points: [number, number][];
}

const clock = (time: number) => new Date(time).toTimeString().slice(0, 8);
const short = (value: number) => (value >= 100 ? Math.round(value).toLocaleString() : value.toFixed(1).replace(/\.0$/, ''));

/** 눈금이 깔끔하게 떨어지는 최댓값 */
function niceMax(value: number) {
  if (value <= 0) return 1;
  const power = 10 ** Math.floor(Math.log10(value));
  const lead = value / power;
  return (lead <= 1 ? 1 : lead <= 2 ? 2 : lead <= 5 ? 5 : 10) * power;
}

/** 서버들의 값을 같은 시각끼리 더한다 (서버마다 재는 시각이 조금씩 달라 간격 단위로 묶는다) */
function total(servers: SystemMetrics['servers'], stepMs: number, pick: (point: MetricPoint) => number): [number, number][] {
  const sums = new Map<number, number>();
  servers.forEach(server => server.points.forEach(point => {
    const slot = Math.round(point.t / stepMs) * stepMs;
    sums.set(slot, (sums.get(slot) ?? 0) + pick(point));
  }));
  return [...sums.entries()].sort((a, b) => a[0] - b[0]);
}

function Chart({ title, note, unit, lines, from, to, stepMs, area }: {
  title: string; note?: string; unit: string; lines: Line[]; from: number; to: number; stepMs: number; area?: boolean;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const top = niceMax(Math.max(0, ...lines.flatMap(line => line.points.map(point => point[1]))));
  const x = (time: number) => PAD.left + ((time - from) / (to - from)) * (W - PAD.left - PAD.right);
  const y = (value: number) => H - PAD.bottom - (value / top) * (H - PAD.top - PAD.bottom);
  // 측정이 끊긴 구간(서버가 꺼져 있던 동안)은 선을 잇지 않는다
  const path = (points: [number, number][]) => points.map((point, index) =>
    `${index === 0 || point[0] - points[index - 1][0] > stepMs * 3 ? 'M' : 'L'}${x(point[0]).toFixed(1)},${y(point[1]).toFixed(1)}`).join('');
  const nearest = (points: [number, number][], time: number) => {
    let best: [number, number] | null = null;
    for (const point of points) if (!best || Math.abs(point[0] - time) < Math.abs(best[0] - time)) best = point;
    return best && Math.abs(best[0] - time) <= stepMs * 2 ? best : null;
  };
  const move = (event: React.MouseEvent<SVGSVGElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    const px = ((event.clientX - box.left) / box.width) * W;
    const time = from + ((px - PAD.left) / (W - PAD.left - PAD.right)) * (to - from);
    setHover(time < from || time > to ? null : time);
  };
  const picked = hover == null ? [] : lines.map(line => ({ line, point: nearest(line.points, hover) })).filter(row => row.point);
  const empty = lines.every(line => line.points.length === 0);

  return (
    <section className="relative bg-white border-2 border-stone-900 rounded-2xl p-3 shadow-[4px_4px_0_0_#1c1917]">
      <h3 className="text-[13px] font-black text-stone-900">{title} <small className="font-bold text-stone-500">{unit}</small></h3>
      {note && <p className="text-[11px] text-stone-500">{note}</p>}
      <svg viewBox={`0 0 ${W} ${H}`} className="w-full h-auto mt-1" role="img" aria-label={`${title} 그래프`}
        onMouseMove={move} onMouseLeave={() => setHover(null)}>
        {[0, 0.5, 1].map(share => (
          <g key={share}>
            <line x1={PAD.left} x2={W - PAD.right} y1={y(top * share)} y2={y(top * share)} stroke={GRID} strokeWidth={1} />
            <text x={PAD.left - 6} y={y(top * share) + 3.5} textAnchor="end" fontSize={11} fill={INK}>{short(top * share)}</text>
          </g>
        ))}
        {[0, 0.5, 1].map(share => (
          <text key={share} x={PAD.left + share * (W - PAD.left - PAD.right)} y={H - 5} fontSize={11} fill={INK}
            textAnchor={share === 0 ? 'start' : share === 1 ? 'end' : 'middle'}>{clock(from + share * (to - from))}</text>
        ))}
        {area && lines.map(line => line.points.length > 1 && (
          <path key={`${line.id}-area`} fill={line.color} opacity={0.1}
            d={`${path(line.points)}L${x(line.points[line.points.length - 1][0]).toFixed(1)},${y(0)}L${x(line.points[0][0]).toFixed(1)},${y(0)}Z`} />
        ))}
        {lines.map(line => (
          <path key={line.id} d={path(line.points)} fill="none" stroke={line.color} strokeWidth={1.6} strokeLinejoin="round" strokeLinecap="round" />
        ))}
        {hover != null && picked.length > 0 && (
          <g pointerEvents="none">
            <line x1={x(picked[0].point![0])} x2={x(picked[0].point![0])} y1={PAD.top} y2={H - PAD.bottom} stroke="#1c1917" strokeWidth={1} strokeDasharray="3 3" />
            {picked.map(({ line, point }) => (
              <circle key={line.id} cx={x(point![0])} cy={y(point![1])} r={3.5} fill={line.color} stroke="#fff" strokeWidth={1.5} />
            ))}
          </g>
        )}
        {empty && <text x={W / 2} y={H / 2} textAnchor="middle" fontSize={12} fill={INK}>아직 기록이 없어요</text>}
      </svg>
      {hover != null && picked.length > 0 && (
        <div className="pointer-events-none absolute top-2 right-2 z-10 px-2.5 py-1.5 rounded-xl bg-white border-[1.5px] border-stone-900 text-[11px] shadow-[2px_2px_0_0_#1c1917]">
          <div className="font-mono font-bold text-stone-500">{clock(picked[0].point![0])}</div>
          {picked.map(({ line, point }) => (
            <div key={line.id} className="flex items-center gap-1.5 whitespace-nowrap">
              <i className="inline-block w-2.5 h-0.5 rounded" style={{ background: line.color }} />
              <span className="text-stone-700">{line.name}</span>
              <b className="ml-auto pl-3 font-mono text-stone-900">{short(point![1])}</b>
            </div>
          ))}
        </div>
      )}
    </section>
  );
}

function Tile({ label, value, unit, sub }: { label: string; value: string; unit: string; sub: string }) {
  return (
    <div className="p-3 rounded-2xl bg-white border-2 border-stone-900">
      <div className="text-[11px] font-bold text-stone-600">{label}</div>
      <div className="text-2xl font-black font-mono text-stone-900">{value}<span className="text-xs font-bold ml-0.5">{unit}</span></div>
      <div className="text-[11px] text-stone-500">{sub}</div>
    </div>
  );
}

/** [A] 관리자: 부하·서버 그래프. 서버가 직접 잰 값이라 k6 같은 부하 도구를 돌리면 그 부하가 그대로 보인다 */
export function AdminGraphPanel() {
  const [minutes, setMinutes] = useState(RANGES[0]);
  const [data, setData] = useState<SystemMetrics | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  // 서버 ID → 색 번호. 켜져 있는 서버를 처음 본 순서대로 주고, 다른 서버가 사라져도 바꾸지 않는다
  const slots = useRef(new Map<string, number>());

  useEffect(() => {
    let alive = true;
    let timer: ReturnType<typeof setTimeout>;
    const load = async () => {
      try {
        const next = await fetchSystemMetrics(minutes);
        if (!alive) return;
        setData(next);
        setFailure(null);
      } catch (error) {
        if (!alive) return;
        setFailure(error instanceof ApiError && error.status === 404
          ? '이 서버에는 그래프 API가 없어요. 최신 코드로 다시 띄워 주세요.'
          : '그래프 기록을 불러오지 못했어요.');
      }
      if (alive) timer = setTimeout(load, document.hidden ? POLL_MS * 4 : POLL_MS);
    };
    void load();
    return () => { alive = false; clearTimeout(timer); };
  }, [minutes]);

  const servers = [...(data?.servers ?? [])].sort((a, b) => a.points[0]?.t - b.points[0]?.t || a.id.localeCompare(b.id));
  const stepMs = (data?.stepSeconds ?? 3) * 1000;
  const to = data?.now ?? Date.now();
  const from = to - minutes * 60_000;
  const live = servers.filter(server => to - (server.points[server.points.length - 1]?.t ?? 0) < stepMs * 4);
  live.forEach(server => {
    if (!slots.current.has(server.id)) slots.current.set(server.id, slots.current.size);
  });
  const slotOf = (id: string) => slots.current.get(id);
  const nameOf = (id: string) => (slotOf(id) === undefined ? '이전 서버' : `서버 ${slotOf(id)! + 1}`);
  const colorOf = (id: string) => (slotOf(id) === undefined ? GONE_COLOR : SERVER_COLORS[slotOf(id)! % SERVER_COLORS.length]);
  const known = servers.filter(server => slotOf(server.id) !== undefined);
  const gone = servers.length - known.length;
  const perServer = (pick: (point: MetricPoint) => number): Line[] => servers.map(server => ({
    id: server.id, name: nameOf(server.id), color: colorOf(server.id), points: server.points.map(point => [point.t, pick(point)]),
  }));
  const totalLine = (name: string, pick: (point: MetricPoint) => number): Line[] =>
    [{ id: 'total', name, color: TOTAL_COLOR, points: total(servers, stepMs, pick) }];

  const requests = total(servers, stepMs, point => point.requestsPerSecond);
  const errors = total(servers, stepMs, point => point.errorsPerSecond);
  // 전체 평균 응답 시간은 서버별 평균을 요청 수로 가중해서 구한다
  const spent = total(servers, stepMs, point => point.avgMillis * point.requestsPerSecond);
  const latency: [number, number][] = requests.map(([time, count], index) => [time, count > 0 ? spent[index][1] / count : 0]);
  // 맨 끝 칸은 아직 일부 서버만 보고했을 수 있어 그 앞 칸을 '지금'으로 본다
  const lastOf = (rows: [number, number][]) => (rows.length > 1 ? rows[rows.length - 2][1] : rows[0]?.[1] ?? 0);
  const peak = (rows: [number, number][]) => Math.max(0, ...rows.map(row => row[1]));
  const sent = requests.reduce((sum, row) => sum + row[1] * (stepMs / 1000), 0);
  const failed = errors.reduce((sum, row) => sum + row[1] * (stepMs / 1000), 0);
  const charts = { from, to, stepMs };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3 bg-white border-2 border-stone-900 rounded-2xl px-4 py-3">
        <div>
          <h2 className="text-sm font-black text-stone-900">부하·서버 그래프</h2>
          <p className="text-[11px] text-stone-500">서버가 직접 잰 값이에요. k6 같은 부하 도구를 돌리면 그 부하가 여기에 그대로 나타나요. {data ? `${data.stepSeconds}초마다 갱신` : ''}</p>
        </div>
        <div className="flex items-center gap-3">
          <ul className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-bold text-stone-700">
            {known.map(server => (
              <li key={server.id} className="flex items-center gap-1" title={server.id}>
                <i className="inline-block w-3 h-[3px] rounded" style={{ background: colorOf(server.id) }} />
                {nameOf(server.id)}{live.includes(server) ? '' : ' (꺼짐)'}
              </li>
            ))}
            {gone > 0 && (
              <li className="flex items-center gap-1" title="지금은 없는 서버의 남은 기록">
                <i className="inline-block w-3 h-[3px] rounded" style={{ background: GONE_COLOR }} />
                이전 서버 {gone}대
              </li>
            )}
          </ul>
          <div role="group" aria-label="보는 범위" className="flex rounded-xl border-2 border-stone-900 overflow-hidden">
            {RANGES.map(range => (
              <button key={range} type="button" aria-pressed={minutes === range} onClick={() => setMinutes(range)}
                className={`px-2.5 py-1 text-xs font-black cursor-pointer ${minutes === range ? 'bg-stone-900 text-white' : 'bg-white text-stone-700 hover:bg-stone-100'}`}>
                {range}분
              </button>
            ))}
          </div>
        </div>
      </div>
      {failure && <div role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">{failure}</div>}

      <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
        <Tile label="지금 받는 요청" value={short(lastOf(requests))} unit="건/초" sub={`${minutes}분 중 최고 ${short(peak(requests))}건/초`} />
        <Tile label="지금 평균 응답 시간" value={short(lastOf(latency))} unit="ms" sub={`${minutes}분 중 최고 ${short(peak(latency))}ms`} />
        <Tile label={`${minutes}분 동안 서버 오류`} value={Math.round(failed).toLocaleString()} unit="건"
          sub={sent > 0 ? `요청 ${Math.round(sent).toLocaleString()}건 중 ${((failed / sent) * 100).toFixed(2)}%` : '요청 없음'} />
        <Tile label="켜진 서버" value={String(live.length)} unit="대" sub={`기록이 남은 서버 ${servers.length}대`} />
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <Chart title="부하: 전체 요청" unit="건/초" note="모든 서버가 받은 요청의 합" lines={totalLine('전체', point => point.requestsPerSecond)} area {...charts} />
        <Chart title="평균 응답 시간" unit="ms" note="전체 요청의 평균" lines={[{ id: 'total', name: '전체', color: TOTAL_COLOR, points: latency }]} area {...charts} />
        <Chart title="서버별 요청" unit="건/초" note="요청이 서버마다 고르게 나뉘는지" lines={perServer(point => point.requestsPerSecond)} {...charts} />
        <Chart title="서버별 평균 응답 시간" unit="ms" note="한 서버만 느린지" lines={perServer(point => point.avgMillis)} {...charts} />
        <Chart title="서버 오류 (5xx)" unit="건/초" note="모든 서버의 합" lines={totalLine('전체', point => point.errorsPerSecond)} area {...charts} />
        <Chart title="SQL 쿼리" unit="건/초" note="서버가 DB에 보낸 쿼리" lines={perServer(point => point.queriesPerSecond)} {...charts} />
        <Chart title="CPU" unit="% (코어 하나 = 100)" lines={perServer(point => point.cpuPercent)} {...charts} />
        <Chart title="힙 메모리" unit="MB" note="자바가 쓰고 있는 메모리" lines={perServer(point => point.heapMb)} {...charts} />
        <Chart title="DB 커넥션" unit="개" note="쓰고 있는 커넥션 수 (서버당 풀 크기까지)" lines={perServer(point => point.dbActive)} {...charts} />
      </div>

      <details className="bg-white border-2 border-stone-900 rounded-2xl p-3">
        <summary className="text-[13px] font-black text-stone-900 cursor-pointer">표로 보기 (서버별 가장 최근 값)</summary>
        <div className="overflow-x-auto mt-2">
          <table className="w-full text-xs text-right">
            <thead>
              <tr className="border-b-2 border-stone-900 text-stone-600">
                <th className="py-1 text-left">서버</th><th>시각</th><th>요청/초</th><th>응답 ms</th><th>오류/초</th><th>쿼리/초</th><th>CPU %</th><th>힙 MB</th><th>DB 커넥션</th>
              </tr>
            </thead>
            <tbody className="font-mono">
              {servers.map(server => {
                const point = server.points[server.points.length - 1];
                return point && (
                  <tr key={server.id} className="border-b border-stone-200 last:border-0">
                    <td className="py-1 text-left font-sans font-bold">
                      <i className="inline-block w-2.5 h-2.5 rounded-full mr-1.5 align-[-1px]" style={{ background: colorOf(server.id) }} />
                      {nameOf(server.id)} <span className="font-mono font-normal text-stone-400">{server.id}</span>
                    </td>
                    <td>{clock(point.t)}</td><td>{short(point.requestsPerSecond)}</td><td>{short(point.avgMillis)}</td>
                    <td>{short(point.errorsPerSecond)}</td><td>{short(point.queriesPerSecond)}</td><td>{short(point.cpuPercent)}</td>
                    <td>{point.heapMb}</td><td>{point.dbActive}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </details>
    </div>
  );
}
