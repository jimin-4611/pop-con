import { useEffect, useRef, useState } from 'react';
import { ApiError } from '../api/http';
import AdminServerControl from './AdminServerControl';
import { AdminAdmissionCard } from './AdminAdmissionCard';
import { SystemLink, SystemNode, SystemState, SystemStatus, fetchSystemStatus } from '../api/systemStatus';

/** 상태를 다시 묻는 간격 */
const POLL_MS = 3000;
/** 연결도에 따로 그리는 메인 앱 서버 수. 넘으면 나머지는 목록에서만 보인다 */
const INSTANCE_CHIPS = 3;
/** 최근 이벤트로 남기는 줄 수 */
const LOG_MAX = 40;
/** 점 하나가 선을 지나는 시간(초): 분당 건수가 많을수록 빨라진다 */
const FLOW_SECONDS = { slowest: 6, fastest: 1 };

type NodeId = 'browser' | 'spring' | 'payment' | 'redis' | 'es' | 'mysql' | 'rabbitmq' | 'social' | 'ai' | 'smtp' | 'toss' | 'mockpg';

const COLOR: Record<SystemState, string> = { UP: '#34d399', SLOW: '#fb923c', DOWN: '#e11d48', OFF: '#d6d3d1' };
const LABEL: Record<SystemState, string> = { UP: '정상', SLOW: '지연', DOWN: '장애', OFF: '미사용' };
const RANK: Record<SystemState, number> = { UP: 0, SLOW: 1, OFF: 2, DOWN: 3 };
const BADGE: Record<SystemState, string> = {
  UP: 'bg-emerald-50 text-emerald-800 border-emerald-300',
  SLOW: 'bg-orange-50 text-orange-800 border-orange-300',
  DOWN: 'bg-rose-50 text-rose-800 border-rose-300',
  OFF: 'bg-stone-100 text-stone-500 border-stone-300',
};

const NODES: { id: NodeId; name: string; x: number; y: number; w: number; h: number }[] = [
  { id: 'browser', name: '브라우저', x: 30, y: 176, w: 120, h: 48 },
  { id: 'spring', name: '메인 앱', x: 220, y: 110, w: 150, h: 48 },
  { id: 'payment', name: '결제 서버', x: 220, y: 250, w: 150, h: 48 },
  { id: 'redis', name: 'Redis', x: 450, y: 50, w: 180, h: 40 },
  { id: 'es', name: '검색 ES', x: 450, y: 120, w: 180, h: 40 },
  { id: 'mysql', name: 'MySQL', x: 450, y: 190, w: 180, h: 40 },
  { id: 'rabbitmq', name: 'RabbitMQ', x: 450, y: 260, w: 180, h: 40 },
  { id: 'social', name: '소셜 로그인', x: 760, y: 12, w: 180, h: 40 },
  { id: 'ai', name: 'AI API', x: 760, y: 85, w: 180, h: 40 },
  { id: 'smtp', name: 'Gmail SMTP', x: 760, y: 155, w: 180, h: 40 },
  { id: 'toss', name: '토스 PG', x: 760, y: 298, w: 180, h: 40 },
  { id: 'mockpg', name: '모의 PG', x: 760, y: 352, w: 180, h: 40 },
];
const NAME = Object.fromEntries(NODES.map(node => [node.id, node.name])) as Record<NodeId, string>;

// 외부 서비스로 가는 선은 데이터 열의 노드 사이 빈 줄을 지난다
const EDGES: { id: string; from: NodeId; to: NodeId; d: string; proto: string }[] = [
  { id: 'b-s', from: 'browser', to: 'spring', d: 'M150,200 C185,200 185,134 220,134', proto: 'HTTP·SSE' },
  { id: 's-p', from: 'spring', to: 'payment', d: 'M295,158 L295,250', proto: 'REST' },
  { id: 's-so', from: 'spring', to: 'social', d: 'M370,116 C420,116 400,32 450,32 L760,32', proto: 'OAuth' },
  { id: 's-r', from: 'spring', to: 'redis', d: 'M370,122 C410,122 410,70 450,70', proto: 'RESP' },
  { id: 's-ai', from: 'spring', to: 'ai', d: 'M370,128 C410,128 410,105 450,105 L760,105', proto: 'HTTPS' },
  { id: 's-es', from: 'spring', to: 'es', d: 'M370,134 C410,134 410,140 450,140', proto: 'HTTP' },
  { id: 's-sm', from: 'spring', to: 'smtp', d: 'M370,140 C410,140 410,175 450,175 L760,175', proto: 'SMTP' },
  { id: 's-db', from: 'spring', to: 'mysql', d: 'M370,146 C410,146 410,204 450,204', proto: 'JDBC' },
  { id: 'mq-s', from: 'rabbitmq', to: 'spring', d: 'M450,274 C395,274 425,152 370,152', proto: 'AMQP' },
  { id: 'p-db', from: 'payment', to: 'mysql', d: 'M370,262 C410,262 410,218 450,218', proto: 'JDBC' },
  { id: 'p-mq', from: 'payment', to: 'rabbitmq', d: 'M370,272 C410,272 410,288 450,288', proto: 'AMQP' },
  { id: 'p-ts', from: 'payment', to: 'toss', d: 'M370,282 C410,282 410,318 450,318 L760,318', proto: 'HTTPS' },
  { id: 'p-pg', from: 'payment', to: 'mockpg', d: 'M370,292 C410,292 410,372 450,372 L760,372', proto: 'REST' },
];

/** 장애·지연일 때 사용자에게 생기는 일 (코드의 대체 동작과 제한 시간을 따른다) */
const IMPACT: Partial<Record<NodeId, { DOWN: string; SLOW: string }>> = {
  spring: { DOWN: '사이트 접속 불가. 결제 결과는 큐에 남았다가 다시 뜨면 처리', SLOW: '전체 화면 응답 지연' },
  payment: { DOWN: '결제 시작 실패: "결제 서버에 연결하지 못했어요" 안내 (연결 제한 2초)', SLOW: '결제 응답 대기 증가. 10초를 넘기면 실패로 안내하거나 나중에 상태를 다시 확인' },
  redis: { DOWN: '로그인 세션·대기실·예매 가드 오류. 알림은 같은 서버에 붙은 탭만 받고, AI 도우미는 키워드 검색으로 동작', SLOW: '로그인 확인·대기실 갱신 지연' },
  es: { DOWN: '검색이 MySQL LIKE로 대체 (정확도 하락). 실패 뒤 30초 동안은 바로 MySQL 사용', SLOW: '검색 응답 지연' },
  mysql: { DOWN: '전체 서비스 중단', SLOW: '선점·예매 응답 지연, 락 대기 증가' },
  rabbitmq: { DOWN: '결제 결과가 발행 대기로 남아 예매 확정 지연. 복구되면 1초 간격으로 다시 발행', SLOW: '예매 확정 반영 지연' },
  mockpg: { DOWN: 'PG 설정이 mock일 때 결제 승인 실패', SLOW: 'PG 설정이 mock일 때 승인 대기 증가' },
  toss: { DOWN: 'PG 설정이 toss일 때 결제창·승인 실패', SLOW: 'PG 설정이 toss일 때 승인 대기 증가' },
  social: { DOWN: '소셜 로그인 실패 안내 후 로그인 화면으로 돌아감. 아이디 로그인은 그대로', SLOW: '소셜 로그인 완료까지 지연' },
  ai: { DOWN: '자연어 검색·AI 도우미가 키워드 검색으로 동작', SLOW: '자연어 검색·AI 도우미 응답 지연 (제한 30초)' },
  smtp: { DOWN: '메일이 발송 대기로 남아 60초마다 재시도, 5회 실패하면 발송 실패 처리', SLOW: '메일 도착 지연' },
};

const ms = (value: number | null) => (value == null ? '' : value < 1 ? '<1ms' : `${value}ms`);
const clock = (time: number) => new Date(time).toTimeString().slice(0, 8);
const worst = (a: SystemState, b: SystemState): SystemState => (RANK[a] >= RANK[b] ? a : b);

function flowSeconds(perMinute: number) {
  const speed = Math.min(1, Math.log10(perMinute + 1) / 3);
  return FLOW_SECONDS.slowest - (FLOW_SECONDS.slowest - FLOW_SECONDS.fastest) * speed;
}

interface LogRow { key: number; time: number; level: 'INFO' | 'WARN' | 'ERROR'; text: string }

const LOG_TONE: Record<LogRow['level'], string> = {
  INFO: 'bg-stone-100 text-stone-600 border-stone-300',
  WARN: 'bg-orange-50 text-orange-800 border-orange-300',
  ERROR: 'bg-rose-50 text-rose-800 border-rose-300',
};

const MAP_CSS = `
.sysmap-down { animation: sysmap-blink 1.4s ease-in-out infinite; }
@keyframes sysmap-blink { 50% { opacity: .45; } }
@media (prefers-reduced-motion: reduce) { .sysmap-down { animation: none; } }
`;

/** [A] 관리자: 서버·외부 연동 상태 연결 지도. 서버가 확인한 실제 값만 그린다 */
export function AdminSystemPanel() {
  const [status, setStatus] = useState<SystemStatus | null>(null);
  const [roundTrip, setRoundTrip] = useState<number | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [logs, setLogs] = useState<LogRow[]>([]);
  const seen = useRef<Record<string, SystemState>>({});
  const logKey = useRef(0);

  useEffect(() => {
    let alive = true;
    let timer: ReturnType<typeof setTimeout>;
    const note = (level: LogRow['level'], text: string) =>
      setLogs(rows => [{ key: (logKey.current += 1), time: Date.now(), level, text }, ...rows].slice(0, LOG_MAX));
    // 상태가 바뀐 구성 요소만 이벤트로 남긴다
    const compare = (next: Record<string, SystemState>, details: Record<string, string | null>) => {
      for (const [id, state] of Object.entries(next)) {
        const before = seen.current[id];
        if (before === state || (before === undefined && state === 'UP')) continue;
        const name = NAME[id as NodeId] ?? id;
        if (state === 'UP') note('INFO', `${name} 복구 (${LABEL[before]} → 정상)`);
        else if (state === 'OFF') note('INFO', `${name} 미사용 · ${details[id] ?? ''}`);
        else note(state === 'DOWN' ? 'ERROR' : 'WARN', `${name} ${LABEL[state]} 감지${details[id] ? ` · ${details[id]}` : ''}`);
      }
      seen.current = { ...seen.current, ...next };
    };
    const load = async () => {
      const started = performance.now();
      try {
        const next = await fetchSystemStatus();
        if (!alive) return;
        setRoundTrip(Math.round(performance.now() - started));
        setStatus(next);
        setFailure(null);
        const servers = next.instances.length > 1 ? next.instances : [];
        compare(
          { ...Object.fromEntries(next.nodes.map(node => [node.id, node.state])), ...Object.fromEntries(servers.map(server => [`서버 ${server.id}`, server.state])) },
          { ...Object.fromEntries(next.nodes.map(node => [node.id, node.detail])), ...Object.fromEntries(servers.map(server => [`서버 ${server.id}`, server.state === 'DOWN' ? '보고가 끊겼어요' : null])) },
        );
      } catch (error) {
        if (!alive) return;
        const text = error instanceof ApiError && error.status === 404
          ? '이 서버에는 시스템 상태 API가 없어요. 서버를 최신 코드로 다시 띄워 주세요.'
          : error instanceof ApiError && (error.status === 401 || error.status === 403)
            ? '관리자 권한이 필요해요. 다시 로그인해 주세요.'
            : '메인 앱이 응답하지 않아요.';
        setFailure(text);
        if (!(error instanceof ApiError)) compare({ spring: 'DOWN' }, { spring: '상태 요청에 응답 없음' });
      }
      // 화면이 가려져 있는 동안은 묻지 않는다
      if (alive) timer = setTimeout(load, document.hidden ? POLL_MS * 4 : POLL_MS);
    };
    void load();
    return () => { alive = false; clearTimeout(timer); };
  }, []);

  const nodeOf = new Map<string, SystemNode>(status?.nodes.map(node => [node.id, node]));
  const linkOf = new Map<string, SystemLink>(status?.links.map(link => [link.id, link]));
  // 메인 앱이 답하지 않으면 나머지는 알 수 없다: 마지막으로 본 값을 흐리게 둔다
  const springDown = failure !== null && failure.startsWith('메인 앱');
  const stateOf = (id: NodeId): SystemState =>
    id === 'browser' ? 'UP' : id === 'spring' ? (springDown ? 'DOWN' : status ? 'UP' : 'OFF') : nodeOf.get(id)?.state ?? 'OFF';
  const latencyOf = (id: NodeId) => (id === 'spring' ? (springDown ? null : roundTrip) : nodeOf.get(id)?.latencyMs ?? null);
  const detailOf = (id: NodeId) => (id === 'spring' ? (springDown ? '상태 요청에 응답 없음' : '이 화면의 요청 왕복 시간') : nodeOf.get(id)?.detail ?? null);

  const parts = NODES.filter(node => node.id !== 'browser');
  // 메인 앱을 여러 대 띄웠으면 서버마다 따로 센다
  const servers = (status?.instances.length ?? 0) > 1 ? status!.instances : [];
  const stopped = servers.filter(server => server.state === 'DOWN');
  const counts: Record<SystemState, number> = { UP: 0, SLOW: 0, DOWN: 0, OFF: 0 };
  parts.forEach(node => { if (node.id !== 'spring' || servers.length === 0) counts[stateOf(node.id)] += 1; });
  servers.forEach(server => { counts[server.state] += 1; });
  const total = parts.length + Math.max(0, servers.length - 1);
  const used = total - counts.OFF;
  const overall: SystemState = counts.DOWN ? 'DOWN' : counts.SLOW ? 'SLOW' : 'UP';
  const troubled = parts.filter(node => stateOf(node.id) === 'DOWN' || stateOf(node.id) === 'SLOW')
    .sort((a, b) => RANK[stateOf(b.id)] - RANK[stateOf(a.id)]);

  return (
    <div className="space-y-4">
      <style>{MAP_CSS}</style>
      {failure && (
        <div role="alert" className="px-4 py-3 rounded-2xl bg-rose-50 border-2 border-rose-300 text-sm font-bold text-rose-800">{failure}</div>
      )}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="space-y-4 order-2">
          <section className="bg-white border-2 border-stone-900 rounded-2xl p-3.5 shadow-[4px_4px_0_0_#1c1917]">
            <h2 className="flex items-center justify-between pb-2 mb-2.5 border-b-2 border-stone-900 text-sm font-black">
              지금 상태
              <small className="text-[11px] font-bold text-stone-500">{status ? `${clock(status.checkedAt)} 확인` : '확인 중…'}</small>
            </h2>
            <div className="flex items-center gap-3">
              <svg viewBox="0 0 100 100" className="w-20 h-20 flex-shrink-0" aria-hidden="true">
                <circle cx="50" cy="50" r="40" fill="#fff" stroke="#1c1917" strokeWidth="3" />
                <circle cx="50" cy="50" r="31" fill="none" stroke="#f5f5f4" strokeWidth="10" />
                <circle cx="50" cy="50" r="31" fill="none" stroke="#fbbf24" strokeWidth="10" transform="rotate(-90 50 50)"
                  strokeDasharray={`${used ? (counts.UP / used) * 195 : 0} 195`} />
                <text x="50" y="51" textAnchor="middle" dominantBaseline="central" fontSize="17" fontWeight="900" fill="#1c1917" fontFamily="Consolas, monospace">
                  {counts.UP}/{used}
                </text>
              </svg>
              <div>
                <b className="block text-[15px] font-black">
                  {!status && !failure ? '확인하는 중' : { UP: '모두 잘 튀겨지는 중', SLOW: '조금 느린 곳이 있어요', DOWN: '멈춘 곳이 있어요', OFF: '' }[overall]}
                </b>
                <span className="text-xs text-stone-600">
                  {{ UP: '쓰는 연결이 모두 정상이에요', SLOW: '응답이 느린 연결을 확인해 주세요', DOWN: '장애 영향부터 확인해 주세요', OFF: '' }[overall]}
                </span>
              </div>
            </div>
            <div className="grid grid-cols-4 gap-1.5 mt-2.5">
              {(['UP', 'SLOW', 'DOWN', 'OFF'] as SystemState[]).map(state => (
                <div key={state} className={`text-center border-2 border-stone-900 rounded-xl py-1.5 ${BADGE[state].split(' ')[0]}`}>
                  <div className="font-mono text-lg font-black leading-tight">{counts[state]}</div>
                  <div className="text-[10.5px] font-extrabold text-stone-600">{LABEL[state]}</div>
                </div>
              ))}
            </div>
          </section>

          <section className="bg-white border-2 border-stone-900 rounded-2xl p-3.5 shadow-[4px_4px_0_0_#1c1917]">
            <h2 className="flex items-center justify-between pb-2 mb-1 border-b-2 border-stone-900 text-sm font-black">
              구성 요소 <small className="text-[11px] font-bold text-stone-500">{total}개</small>
            </h2>
            <ul>
              {parts.map(node => {
                const state = stateOf(node.id);
                return (
                  <li key={node.id} className="py-2 border-b border-stone-200 last:border-0">
                    <div className="flex items-center gap-2 text-[13px] font-bold">
                      <span className="w-2.5 h-2.5 rounded-full border-[1.5px] border-stone-900 flex-shrink-0" style={{ background: COLOR[state] }} />
                      <span className="flex-1 min-w-0 truncate">{node.name}</span>
                      <span className={`text-[11px] font-black px-2 rounded-full border-[1.5px] whitespace-nowrap ${BADGE[state]}`}>
                        {LABEL[state]}{latencyOf(node.id) != null ? ` · ${ms(latencyOf(node.id))}` : ''}
                      </span>
                    </div>
                    {detailOf(node.id) && <p className="mt-0.5 pl-[18px] text-[11px] text-stone-500 break-words">{detailOf(node.id)}</p>}
                    {node.id === 'spring' && servers.map(server => (
                      <div key={server.id} className="mt-1 pl-[18px] flex items-center gap-2 text-xs">
                        <span className="w-2 h-2 rounded-full border border-stone-900 flex-shrink-0" style={{ background: COLOR[server.state] }} />
                        <span className="flex-1 min-w-0 truncate font-mono">{server.id}{server.self ? ' (응답한 서버)' : ''}</span>
                        <span className={`text-[10.5px] font-black px-1.5 rounded-full border-[1.5px] whitespace-nowrap ${BADGE[server.state]}`}>
                          {server.state === 'DOWN' ? `${clock(server.reportedAt)} 이후 보고 없음` : `요청 ${server.requestsPerMinute.toLocaleString()} · 쿼리 ${server.queriesPerMinute.toLocaleString()}`}
                        </span>
                      </div>
                    ))}
                  </li>
                );
              })}
            </ul>
          </section>
        </div>

        <section className="order-1 lg:col-span-2 overflow-hidden bg-white border-2 border-stone-900 rounded-2xl shadow-[4px_4px_0_0_#1c1917]">
          <div className="flex flex-wrap items-center justify-between gap-2.5 px-4 py-3 border-b-2 border-stone-900">
            <b className="text-sm font-black">연결 지도</b>
            <div className="flex flex-wrap items-center gap-3 text-[11px] font-bold text-stone-600">
              {(['UP', 'SLOW', 'DOWN', 'OFF'] as SystemState[]).map(state => (
                <span key={state}><i className="inline-block w-[9px] h-[9px] rounded-full mr-1 align-[-1px] border border-stone-900" style={{ background: COLOR[state] }} />{LABEL[state]}</span>
              ))}
              <span className="flex items-center gap-1">
                <i className="inline-block w-[9px] h-[9px] rounded-full bg-amber-400 border border-stone-900" />
                움직이는 점 = 최근 1분에 실제로 지나간 요청
              </span>
            </div>
          </div>
          <div className="overflow-x-auto p-3 sm:p-4 bg-stone-50"
            style={{ backgroundImage: 'radial-gradient(#d6d3d1 1px, transparent 1px)', backgroundSize: '18px 18px' }}>
            <svg viewBox="0 -30 960 430" className="block w-full min-w-[760px] h-auto" role="img" aria-label="서버와 외부 연동의 연결 상태"
              style={{ opacity: springDown ? 0.5 : 1 }}>
              {([['사용자', 90], ['애플리케이션', 295], ['데이터 · 메시지', 540], ['외부 서비스', 850]] as [string, number][]).map(([text, x]) => (
                <g key={text}>
                  <rect x={x - 62} y={-30} width="124" height="20" rx="10" fill="#1c1917" />
                  <text x={x} y={-20} textAnchor="middle" dominantBaseline="central" fontSize="11" fontWeight="800" fill="#fff">{text}</text>
                </g>
              ))}
              {EDGES.map(edge => {
                const state = worst(stateOf(edge.from), stateOf(edge.to));
                const rate = linkOf.get(edge.id)?.perMinute ?? 0;
                const flowing = (state === 'UP' || state === 'SLOW') && rate > 0;
                const seconds = flowSeconds(rate);
                // 정상인데 지나간 요청이 없는 선은 옅게, 요청이 있는 선은 진하게 그린다
                const stroke = state === 'UP' ? (flowing ? '#1c1917' : '#d6d3d1') : COLOR[state];
                return (
                  <g key={edge.id}>
                    <path id={`sysmap-${edge.id}`} d={edge.d} fill="none" stroke={stroke} strokeWidth={flowing ? 2 : 1.6}
                      strokeDasharray={state === 'DOWN' || state === 'OFF' ? '5 6' : undefined} />
                    {flowing && [0, seconds / 2].map(delay => (
                      <circle key={delay} r="4.5" fill="#fbbf24" stroke="#1c1917" strokeWidth="1.5">
                        <animateMotion dur={`${seconds.toFixed(1)}s`} begin={`${delay.toFixed(1)}s`} repeatCount="indefinite">
                          <mpath href={`#sysmap-${edge.id}`} />
                        </animateMotion>
                      </circle>
                    ))}
                  </g>
                );
              })}
              {servers.slice(0, INSTANCE_CHIPS).map((server, index) => (
                <g key={server.id} transform={`translate(220,${110 - 30 * (Math.min(servers.length, INSTANCE_CHIPS) - index)})`}>
                  {/* 깜빡임은 안쪽 묶음에 건다: CSS가 바깥 묶음의 자리 옮김을 덮어쓰지 않게 */}
                  <g className={server.state === 'DOWN' ? 'sysmap-down' : undefined}>
                    <title>{`서버 ${server.id} ${LABEL[server.state]}`}</title>
                    <rect width="150" height="24" rx="8" fill={server.state === 'DOWN' ? '#fff1f2' : '#fff'} stroke={server.state === 'DOWN' ? COLOR.DOWN : '#1c1917'} strokeWidth="1.5" />
                    <circle cx="12" cy="12" r="4" fill={COLOR[server.state]} stroke="#1c1917" strokeWidth="1" />
                    <text x="22" y="12" dominantBaseline="central" fontSize="11" fontWeight="800" fill="#1c1917">
                      서버 {index + 1}{server.self ? ' · 응답' : ''}
                    </text>
                    <text x="140" y="12" dominantBaseline="central" textAnchor="end" fontSize="10.5" fill={server.state === 'DOWN' ? COLOR.DOWN : '#57534e'} fontFamily="Consolas, monospace">
                      {server.state === 'DOWN' ? '보고 없음' : `${server.requestsPerMinute.toLocaleString()}/분`}
                    </text>
                  </g>
                </g>
              ))}
              {NODES.map(node => {
                const state = stateOf(node.id);
                const latency = latencyOf(node.id);
                const off = state === 'OFF';
                return (
                  <g key={node.id} transform={`translate(${node.x},${node.y})`}>
                    <g className={state === 'DOWN' ? 'sysmap-down' : undefined}>
                      <title>{`${node.name} ${LABEL[state]}${detailOf(node.id) ? ` · ${detailOf(node.id)}` : ''}`}</title>
                      {!off && <rect x="3" y="3" width={node.w} height={node.h} rx="12" fill="#1c1917" />}
                      <rect width={node.w} height={node.h} rx="12" fill={state === 'DOWN' ? '#fff1f2' : state === 'SLOW' ? '#fff7ed' : off ? '#f5f5f4' : '#fff'}
                        stroke={state === 'DOWN' ? COLOR.DOWN : off ? '#a8a29e' : '#1c1917'} strokeWidth="2" strokeDasharray={off ? '5 4' : undefined} />
                      <circle cx="17" cy={node.h / 2} r="6" fill={COLOR[state]} stroke={off ? '#a8a29e' : '#1c1917'} strokeWidth="1.5" />
                      <text x="31" y={node.h / 2} dominantBaseline="central" fontSize="14" fontWeight="900" fill={off ? '#a8a29e' : '#1c1917'}>{node.name}</text>
                      {node.id !== 'browser' && (
                        <text x={node.w - 12} y={node.h / 2} dominantBaseline="central" textAnchor="end" fontSize="11.5" fontWeight="700"
                          fill={state === 'DOWN' ? COLOR.DOWN : state === 'SLOW' ? '#c2410c' : off ? '#a8a29e' : '#57534e'} fontFamily="Consolas, monospace">
                          {state === 'DOWN' ? '응답 없음' : off ? '미사용' : node.id === 'spring' && servers.length > 0 ? `${servers.length - stopped.length}/${servers.length}대` : ms(latency)}
                        </text>
                      )}
                    </g>
                  </g>
                );
              })}
            </svg>
          </div>
        </section>

        <div className="space-y-4 order-3">
          <section className="bg-white border-2 border-stone-900 rounded-2xl p-3.5 shadow-[4px_4px_0_0_#1c1917]">
            <h2 className="flex items-center justify-between pb-2 mb-1 border-b-2 border-stone-900 text-sm font-black">
              연결별 흐름 <small className="text-[11px] font-bold text-stone-500">최근 1분</small>
            </h2>
            <table className="w-full text-xs">
              <tbody>
                {EDGES.map(edge => {
                  const link = linkOf.get(edge.id);
                  return (
                    <tr key={edge.id} className="border-b border-stone-200 last:border-0">
                      <td className="py-1.5"><b>{NAME[edge.from]}</b> → <b>{NAME[edge.to]}</b><div className="font-mono text-[10.5px] text-stone-500">{edge.proto}</div></td>
                      <td className="py-1.5 text-right whitespace-nowrap">
                        {link?.perMinute == null
                          ? <span className="text-stone-400">측정 안 함</span>
                          : <><b className="font-mono">{link.perMinute.toLocaleString()}</b><div className="text-[10.5px] text-stone-500">{link.unit}</div></>}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </section>

          <section className="bg-white border-2 border-stone-900 rounded-2xl p-3.5 shadow-[4px_4px_0_0_#1c1917]">
            <h2 className="flex items-center justify-between pb-2 mb-2.5 border-b-2 border-stone-900 text-sm font-black">
              장애 영향 <small className="text-[11px] font-bold text-stone-500">사용자에게 생기는 일</small>
            </h2>
            {stopped.map(server => (
              <div key={server.id} className="mb-2 px-2.5 py-1.5 bg-stone-50 border-l-4 text-xs leading-relaxed" style={{ borderColor: COLOR.DOWN }}>
                <b className="text-[13px]">메인 앱 서버 {server.id} 장애</b><br />{clock(server.reportedAt)} 이후 보고가 없어요. 남은 {servers.length - stopped.length}대가 요청을 받고 있어요
              </div>
            ))}
            {troubled.length === 0 && stopped.length > 0 ? null : troubled.length === 0
              ? <p className="py-2.5 text-center text-[13px] text-stone-500">영향 없음 · 쓰는 기능이 모두 정상 경로로 동작해요</p>
              : troubled.map(node => {
                const state = stateOf(node.id) as 'DOWN' | 'SLOW';
                return (
                  <div key={node.id} className="mb-2 px-2.5 py-1.5 bg-stone-50 border-l-4 text-xs leading-relaxed" style={{ borderColor: COLOR[state] }}>
                    <b className="text-[13px]">{node.name} {LABEL[state]}</b><br />{IMPACT[node.id]?.[state]}
                  </div>
                );
              })}
          </section>

          <AdminAdmissionCard />
        </div>
      </div>

      <section className="bg-white border-2 border-stone-900 rounded-2xl p-3.5 shadow-[4px_4px_0_0_#1c1917]">
        <h2 className="flex items-center justify-between pb-2 mb-1 border-b-2 border-stone-900 text-sm font-black">
          상태 변화 <small className="text-[11px] font-bold text-stone-500">이 화면을 연 뒤 {logs.length}건</small>
        </h2>
        {logs.length === 0
          ? <p className="py-3 text-center text-xs text-stone-500">아직 바뀐 것이 없어요</p>
          : (
            <ul className="max-h-40 overflow-y-auto text-xs">
              {logs.map(row => (
                <li key={row.key} className="grid grid-cols-[70px_64px_1fr] gap-2 py-1.5 border-b border-stone-200 last:border-0">
                  <span className="font-mono text-stone-500">{clock(row.time)}</span>
                  <span className={`self-start text-center text-[10.5px] font-black rounded-full border-[1.5px] ${LOG_TONE[row.level]}`}>{row.level}</span>
                  <span>{row.text}</span>
                </li>
              ))}
            </ul>
          )}
      </section>
      <AdminServerControl />
    </div>
  );
}
