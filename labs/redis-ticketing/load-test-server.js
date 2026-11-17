import { readFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { createClient } from 'redis';

const host = '127.0.0.1';
const port = 8092;
const spring = `http://${host}:8082`;
const password = process.env.POPCON_LOAD_TEST_PASSWORD;
const waitingRoom = '/study/waiting-room';
const users = Array.from({ length: 100 }, (_, index) => `load-test-${index + 1}`);
const assets = new Map([
    ['/', ['index.html', 'text/html']],
    ['/load.css', ['load.css', 'text/css']],
    ['/load.js', ['load.js', 'text/javascript']],
]);

if (!password) throw new Error('POPCON_LOAD_TEST_PASSWORD에 Spring 실습 서버와 같은 비밀번호를 설정하세요.');

const redis = createClient({ url: `redis://${host}:16379`, socket: { reconnectStrategy: false } });
redis.on('error', error => console.error('실습 Redis:', error.message));
await redis.connect();

let phase = 'IDLE';
let prepared = 0;
let errorMessage = '';
let openingNote = '';
let roomId = null;
const results = new Map();

function springRequest(path, options = {}) {
    return fetch(spring + path, { ...options, redirect: 'manual', signal: AbortSignal.timeout(20_000) });
}

function sessionCookie(response) {
    return response.headers.getSetCookie()
        .find(cookie => cookie.startsWith('JSESSIONID='))?.split(';', 1)[0];
}

async function prepareSession(user) {
    const page = await springRequest('/login');
    const cookie = sessionCookie(page);
    const form = await page.text();
    const csrf = /<input\b[^>]*\bname="_csrf"[^>]*\bvalue="([^"]+)"/.exec(form)?.[1];
    if (!page.ok || !cookie || !csrf) throw new Error('Spring 로그인 폼을 읽을 수 없어요. 8082 실습 서버를 확인해 주세요.');

    const login = await springRequest('/login', {
        method: 'POST',
        headers: { Cookie: cookie },
        body: new URLSearchParams({ username: user, password, _csrf: csrf }),
    });
    const signedInCookie = sessionCookie(login) ?? cookie;
    await login.arrayBuffer();
    const status = await springRequest(`${waitingRoom}/42/status`, { headers: { Cookie: signedInCookie } });
    const header = status.headers.get('X-CSRF-Header');
    const token = status.headers.get('X-CSRF-Token');
    const member = status.headers.get('X-Waiting-Member');
    await status.arrayBuffer();

    if (!status.ok || !header || !token || member !== user) {
        throw new Error('테스트 계정 로그인에 실패했어요. Spring 프로필과 테스트 비밀번호를 확인해 주세요.');
    }
    prepared++;
    return { user, headers: { Cookie: signedInCookie, [header]: token } };
}

async function register(room, { user, headers }) {
    const start = performance.now();
    let status = 0;
    try {
        const response = await springRequest(`${room}/join`, { method: 'POST', headers });
        status = response.status;
        await response.arrayBuffer();
    } catch (error) {
        console.error('대기 등록 실패:', error.message);
    }
    results.set(user, { success: status >= 200 && status < 300, milliseconds: performance.now() - start });
}

async function run() {
    phase = 'PREPARING';
    prepared = 0;
    errorMessage = '';
    openingNote = '';
    roomId = null;
    results.clear();
    try {
        const sessions = [];
        for (let index = 0; index < users.length; index += 8) {
            const batch = await Promise.allSettled(users.slice(index, index + 8).map(prepareSession));
            for (const result of batch) {
                if (result.status === 'rejected') throw result.reason;
                sessions.push(result.value);
            }
        }

        const jsonHeaders = { ...sessions[0].headers, 'Content-Type': 'application/json' };
        const event = await springRequest(`${waitingRoom}/events`, {
            method: 'POST',
            headers: jsonHeaders,
            body: JSON.stringify({ name: '100명 동시 등록 실습', opensAt: new Date(Date.now() + 300_000).toISOString() }),
        });
        if (!event.ok) throw new Error(`테스트 행사 등록에 실패했어요. HTTP ${event.status}`);
        roomId = (await event.json()).roomId;
        const room = `${waitingRoom}/${roomId}`;
        phase = 'RUNNING';
        await Promise.all(sessions.map(session => register(room, session)));
        if ([...results.values()].some(result => result.success)) {
            const opensAt = new Date(Date.now() + 2_000).toISOString();
            const opening = await springRequest(`${room}/opening`, {
                method: 'POST',
                headers: jsonHeaders,
                body: JSON.stringify({ opensAt }),
            });
            await opening.arrayBuffer();
            if (!opening.ok) {
                throw new Error(`테스트 회차 오픈 예약에 실패했어요. HTTP ${opening.status}`);
            }
            openingNote = '새 회차의 오픈을 예약했어요. 처음 50명을 우선 입장시킵니다.';
        }
        phase = 'FINISHED';
    } catch (error) {
        phase = 'ERROR';
        errorMessage = error.message;
    }
}

async function snapshot() {
    const activeRoomId = roomId;
    const [queueMembers, entries] = activeRoomId === null ? [[], []] : await Promise.all([
        redis.zRange(`study:waiting-room:${activeRoomId}`, 0, -1),
        redis.mGet(users.map(user => `study:entry:${activeRoomId}:${user}`)),
    ]);
    const ranks = new Map(queueMembers.map((user, index) => [user, index]));
    const members = users.map((user, index) => ({
        user,
        rank: ranks.get(user) ?? null,
        state: entries[index] ? 'ADMITTED'
            : ranks.has(user) ? 'WAITING'
            : results.get(user)?.success === false ? 'FAILED' : 'IDLE',
    }));
    const succeeded = [...results.values()].filter(result => result.success);
    const times = succeeded.map(result => result.milliseconds).sort((a, b) => a - b);
    const p95 = times.length ? Math.round(times[Math.ceil(times.length * 0.95) - 1]) : null;

    return {
        phase, prepared, errorMessage, openingNote, roomId: activeRoomId, members, p95,
        registered: succeeded.length,
        failed: results.size - succeeded.length,
        waiting: members.filter(member => member.state === 'WAITING').length,
        admitted: members.filter(member => member.state === 'ADMITTED').length,
    };
}

function json(response, status, body) {
    response.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
    response.end(JSON.stringify(body));
}

async function route(request, response) {
    if (![`${host}:${port}`, `localhost:${port}`].includes(request.headers.host)) {
        return json(response, 400, { error: '로컬 주소로 접속해 주세요.' });
    }

    const path = request.url;
    if (request.method === 'GET' && assets.has(path)) {
        const [file, contentType] = assets.get(path);
        const body = await readFile(new URL(`./load-test/${file}`, import.meta.url));
        response.writeHead(200, { 'Content-Type': `${contentType}; charset=utf-8` });
        response.end(body);
        return;
    }

    if (request.method === 'GET' && path === '/api/status') return json(response, 200, await snapshot());
    if (request.method === 'POST' && path === '/api/run' && request.headers['content-type'] === 'application/json') {
        if (phase === 'PREPARING' || phase === 'RUNNING') return json(response, 409, { error: '테스트가 이미 실행 중이에요.' });
        void run();
        return json(response, 202, { phase });
    }

    return json(response, 404, { error: '요청한 화면을 찾을 수 없어요.' });
}

createServer((request, response) => {
    route(request, response).catch(error => {
        console.error(error.message);
        json(response, 503, { error: '테스트 상태를 불러올 수 없어요.' });
    });
}).listen(port, host, () => console.log(`100명 동시 대기 등록 실습  http://${host}:${port}`));
