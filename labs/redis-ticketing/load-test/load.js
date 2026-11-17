const start = document.querySelector('#start');
const phase = document.querySelector('#phase');
const errorMessage = document.querySelector('#error');
const people = document.querySelector('#members');
const stats = new Map(['registered', 'waiting', 'admitted', 'failed'].map(id => [id, document.getElementById(id)]));
const latency = document.querySelector('#latency');
const runRoom = document.querySelector('#run-room');
const cells = [];
const stateNames = { IDLE: '요청 전·만료', WAITING: '대기 중', ADMITTED: '입장 가능', FAILED: '실패' };
let requesting = false;
let status;

for (let index = 1; index <= 100; index++) {
    const person = document.createElement('li');
    person.dataset.state = 'IDLE';
    person.textContent = String(index).padStart(2, '0');
    people.append(person);
    cells.push(person);
}

async function fetchJson(path, options) {
    const response = await fetch(path, options);
    const data = await response.json();
    if (!response.ok) throw new Error(data.error ?? '테스트 서버에 접속하지 못했어요.');
    return data;
}

function showError(message) {
    errorMessage.hidden = !message;
    errorMessage.textContent = message;
}

function updateButton() {
    start.disabled = requesting || !status || ['PREPARING', 'RUNNING'].includes(status.phase);
    start.textContent = status?.phase === 'FINISHED' ? '100명 다시 등록' : '100명 동시 등록';
}

function render(snapshot) {
    status = snapshot;
    runRoom.textContent = snapshot.roomId ? `SPRING BOOT · 실습 회차 ${snapshot.roomId}` : 'SPRING BOOT · 새 회차로 테스트';
    for (const [name, item] of stats) item.textContent = snapshot[name];
    latency.textContent = snapshot.p95 === null ? '—' : `${snapshot.p95} ms`;

    const description = {
        IDLE: '버튼을 눌러 100명 등록을 시작하세요.',
        PREPARING: `테스트 계정 로그인 준비 중 · ${snapshot.prepared}/100`,
        RUNNING: 'Spring에 등록 요청 100건을 보내고 있어요.',
        FINISHED: snapshot.openingNote || '동시 등록이 끝났어요.',
        ERROR: '실행에 실패했어요.',
    }[snapshot.phase];
    if (phase.textContent !== description) phase.textContent = description;

    snapshot.members.forEach((member, index) => {
        const cell = cells[index];
        cell.dataset.state = member.state;
        const rank = member.rank === null ? '' : ` · 앞에 ${member.rank}명`;
        cell.title = `${member.user} · ${stateNames[member.state]}${rank}`;
        cell.setAttribute('aria-label', cell.title);
    });
    showError(snapshot.errorMessage);
    updateButton();
}

start.addEventListener('click', async () => {
    requesting = true;
    updateButton();
    try {
        const started = await fetchJson('/api/run', { method:'POST', headers:{ 'Content-Type':'application/json' } });
        status = { ...status, phase: started.phase };
        phase.textContent = '테스트 계정 로그인 준비 중';
    } catch (error) {
        showError(error.message);
    } finally {
        requesting = false;
        updateButton();
    }
});

async function poll() {
    try {
        render(await fetchJson('/api/status'));
    } catch (error) {
        showError(error.message);
    }
    setTimeout(poll, 1_000);
}

poll();
