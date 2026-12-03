import { useEffect, useRef, useState } from 'react';
import { ApiError } from '../api/http';
import { ManagedServer, ManagedServers, ServerAction, controlServer, createServer, deleteServer, fetchManagedServers } from '../api/systemStatus';

/** 목록을 다시 묻는 간격 (ms) */
const POLL_MS = 3000;
/** 켜기·끄기를 누른 뒤 이 시간(ms) 동안은 '처리 중'으로 두고 버튼을 막는다. 그 전에 상태가 바뀌면 바로 푼다 */
const PENDING_MS = 30000;

const SERVICE_NAME: Record<string, string> = {
  spring: '예매 앱 (Spring)',
  payment: '결제 서버',
  lb: 'NGINX (접속 분배)',
  'mock-pg': '모의 PG',
  redis: 'Redis',
  rabbitmq: 'RabbitMQ',
  elasticsearch: 'Elasticsearch',
};

const ACTION_NAME: Record<ServerAction, string> = { start: '켜기', stop: '끄기', restart: '재시작' };

/** [A] 관리자: 서버를 한 대씩 켜고 끄고, 새로 만들고 지운다. 여러 대로 띄울 수 있는 서비스만 버튼이 있다 */
export default function AdminServerControl() {
  const [data, setData] = useState<ManagedServers | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  // 서버 ID → 누른 시각과 그때의 상태. 상태가 바뀌거나 시간이 지나면 지운다
  const [pending, setPending] = useState<Record<string, { at: number; wasRunning: boolean; restart: boolean }>>({});
  const [creating, setCreating] = useState<string | null>(null);
  const reload = useRef<() => void>(() => {});

  useEffect(() => {
    let alive = true;
    let timer: ReturnType<typeof setTimeout>;
    const load = async () => {
      clearTimeout(timer);
      try {
        const next = await fetchManagedServers();
        if (!alive) return;
        setData(next);
        setFailure(null);
        setPending(before => Object.fromEntries(Object.entries(before).filter(([id, mark]) => {
          const server = next.servers.find(row => row.id === id);
          const expired = Date.now() - mark.at > PENDING_MS;
          return server && !expired && (mark.restart || server.running === mark.wasRunning);
        })));
      } catch (error) {
        if (!alive) return;
        setFailure(error instanceof ApiError && error.status === 404
          ? '이 서버에는 서버 제어 API가 없어요. 최신 코드로 다시 띄워 주세요.'
          : '서버 목록을 불러오지 못했어요.');
      }
      if (alive) timer = setTimeout(load, document.hidden ? POLL_MS * 4 : POLL_MS);
    };
    reload.current = () => void load();
    void load();
    return () => { alive = false; clearTimeout(timer); };
  }, []);

  const act = async (server: ManagedServer, action: ServerAction) => {
    if (action !== 'start') {
      const question = action === 'stop' ? '서버를 끌까요?' : '서버를 재시작할까요?';
      if (!window.confirm(`${server.name} ${question}\n처리 중인 요청이 끝나길 기다리느라 최대 10초쯤 걸려요.`)) return;
    }
    setNotice(null);
    setPending(before => ({ ...before, [server.id]: { at: Date.now(), wasRunning: server.running, restart: action === 'restart' } }));
    try {
      await controlServer(server.id, action);
      setNotice(`${server.name} ${ACTION_NAME[action]} 요청을 보냈어요.`);
    } catch (error) {
      setPending(before => Object.fromEntries(Object.entries(before).filter(([id]) => id !== server.id)));
      setNotice(error instanceof ApiError ? error.message : '요청을 보내지 못했어요.');
    }
    reload.current();
  };

  const remove = async (server: ManagedServer) => {
    const wait = server.running ? '\n켜져 있어서 먼저 끕니다. 최대 10초쯤 걸려요.' : '';
    if (!window.confirm(`${server.name} 서버를 지울까요? 컨테이너가 삭제돼요.${wait}`)) return;
    setNotice(null);
    setPending(before => ({ ...before, [server.id]: { at: Date.now(), wasRunning: server.running, restart: true } }));
    try {
      await deleteServer(server.id);
      setNotice(`${server.name} 삭제 요청을 보냈어요.`);
    } catch (error) {
      setPending(before => Object.fromEntries(Object.entries(before).filter(([id]) => id !== server.id)));
      setNotice(error instanceof ApiError ? error.message : '요청을 보내지 못했어요.');
    }
    reload.current();
  };

  const add = async (service: string) => {
    setNotice(null);
    setCreating(service);
    try {
      const created = await createServer(service);
      setNotice(`${created.name} 서버를 만들어 켰어요. 준비되는 데 20초쯤 걸려요.`);
    } catch (error) {
      setNotice(error instanceof ApiError ? error.message : '서버를 만들지 못했어요.');
    }
    setCreating(null);
    reload.current();
  };

  const groups = new Map<string, ManagedServer[]>();
  data?.servers.forEach(server => groups.set(server.service, [...(groups.get(server.service) ?? []), server]));

  return (
    <section className="bg-white border-2 border-stone-900 rounded-2xl p-3.5 shadow-[4px_4px_0_0_#1c1917]">
      <h2 className="flex items-center justify-between pb-2 mb-2 border-b-2 border-stone-900 text-sm font-black">
        서버 제어
        {data?.available && (
          <small className="text-[11px] font-bold text-stone-500">
            켜짐 {data.servers.filter(server => server.running).length} / {data.servers.length}대
          </small>
        )}
      </h2>
      {failure && <p role="alert" className="text-xs font-bold text-rose-700">{failure}</p>}
      {data && !data.available && <p className="text-xs text-stone-600">{data.reason}</p>}
      {notice && <p role="status" className="mb-2 px-3 py-1.5 rounded-xl bg-amber-50 border border-amber-300 text-xs font-bold text-stone-800">{notice}</p>}
      {data?.available && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-x-6 gap-y-3">
          {[...groups.entries()].map(([service, servers]) => {
            const running = servers.filter(server => server.running).length;
            return (
              <div key={service}>
                <div className="flex items-center justify-between text-xs font-black">
                  <span>{SERVICE_NAME[service] ?? service}</span>
                  <span className="flex items-center gap-2 text-stone-500">
                    {running}/{servers.length}대 켜짐
                    {servers[0].controllable && (
                      <button type="button" disabled={creating !== null} onClick={() => void add(service)}
                        className="px-2 py-0.5 rounded-lg border-[1.5px] border-stone-900 bg-amber-300 text-stone-900 font-black disabled:opacity-40">
                        {creating === service ? '만드는 중…' : '+ 서버 추가'}
                      </button>
                    )}
                  </span>
                </div>
                <ul>
                  {servers.map(server => {
                    const busy = server.id in pending;
                    const lastOne = server.running && running <= 1;
                    return (
                      <li key={server.id} className="flex items-center gap-2 py-1.5 border-b border-stone-200 last:border-0 text-xs">
                        <span className={`w-2.5 h-2.5 rounded-full border-[1.5px] border-stone-900 flex-shrink-0 ${server.running ? 'bg-emerald-400' : 'bg-stone-300'}`} />
                        <span className="min-w-0 flex-1">
                          <span className="block truncate font-mono font-bold">{server.name}</span>
                          <span className="block truncate text-[11px] text-stone-500">{busy ? '처리 중…' : server.statusText}</span>
                        </span>
                        {server.controllable && (server.running ? (
                          <>
                            <button type="button" disabled={busy} onClick={() => void act(server, 'restart')}
                              className="px-2 py-1 rounded-lg border-[1.5px] border-stone-900 bg-white font-black disabled:opacity-40">재시작</button>
                            <button type="button" disabled={busy || lastOne} onClick={() => void act(server, 'stop')}
                              title={lastOne ? '마지막 한 대는 끌 수 없어요' : undefined}
                              className="px-2 py-1 rounded-lg border-[1.5px] border-stone-900 bg-rose-100 font-black disabled:opacity-40">끄기</button>
                          </>
                        ) : (
                          <button type="button" disabled={busy} onClick={() => void act(server, 'start')}
                            className="px-2 py-1 rounded-lg border-[1.5px] border-stone-900 bg-emerald-200 font-black disabled:opacity-40">켜기</button>
                        ))}
                        {server.controllable && (
                          <button type="button" disabled={busy || lastOne} onClick={() => void remove(server)}
                            title={lastOne ? '마지막 한 대는 지울 수 없어요' : undefined}
                            className="px-2 py-1 rounded-lg border-[1.5px] border-stone-900 bg-stone-900 text-white font-black disabled:opacity-40">삭제</button>
                        )}
                      </li>
                    );
                  })}
                </ul>
              </div>
            );
          })}
        </div>
      )}
      {data?.available && (
        <p className="mt-2 text-[11px] text-stone-500">
          새 서버는 같은 서비스의 기존 서버 설정을 그대로 본떠 만듭니다. 서비스마다 최대 6대까지 둘 수 있어요.
        </p>
      )}
    </section>
  );
}
