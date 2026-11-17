const roomId = 42;
const endpoint = `/study/waiting-room/${roomId}`;
const account = document.querySelector('#account');
const badge = document.querySelector('#state');
const queueStatus = document.querySelector('#queue-status');
const rankLabel = document.querySelector('#rank-label');
const rank = document.querySelector('#rank');
const rankUnit = document.querySelector('#rank-unit');
const message = document.querySelector('#message');
const interval = document.querySelector('#interval');
const countdown = document.querySelector('#countdown');
const join = document.querySelector('#join');
const refresh = document.querySelector('#refresh');
const errorMessage = document.querySelector('#error');
const responseBody = document.querySelector('#response');
const activity = document.querySelector('#activity');
const openingForm = document.querySelector('#opening');
const openingTime = document.querySelector('#opens-at');
const schedule = document.querySelector('#schedule');
const openingNote = document.querySelector('#opening-note');

let currentStatus;
let csrf;
let busy = false;
let nextPoll;
let nextPollAt = 0;

function updateButtons() {
    join.disabled = busy || !csrf || currentStatus?.state !== 'IDLE';
    refresh.disabled = busy;
    schedule.disabled = busy || !csrf;
}

function showMessage(text) {
    if (message.textContent !== text) message.textContent = text;
}

function tickCountdown() {
    countdown.textContent = nextPollAt
        ? `${Math.ceil(Math.max(0, nextPollAt - Date.now()) / 1000)}초`
        : '—';
}

function recordRequest(method, path, status) {
    const item = document.createElement('li');
    const description = document.createElement('code');
    const time = document.createElement('time');
    description.textContent = `${method} /${roomId}${path} · ${status}`;
    time.textContent = new Date().toLocaleTimeString('ko-KR', { hour12: false });
    item.append(description, time);
    activity.prepend(item);
    if (activity.children.length > 6) activity.lastElementChild.remove();
}

async function request(path, options) {
    const response = await fetch(endpoint + path, options);
    recordRequest(options?.method ?? 'GET', path, response.status);

    if (response.redirected && new URL(response.url).pathname === '/login') {
        window.location.assign(response.url);
        throw new Error('로그인 페이지로 이동합니다.');
    }

    if (!response.ok) {
        throw new Error(`Spring 요청이 실패했어요. HTTP ${response.status}`);
    }

    return response;
}

function renderStatus(status) {
    currentStatus = status;
    queueStatus.dataset.state = status.state;
    badge.textContent = status.state;
    responseBody.textContent = JSON.stringify(status, null, 2);

    rankLabel.textContent = status.state === 'ADMITTED' ? '입장 허용' : '앞에 있는 사람';
    rank.textContent = status.state === 'ADMITTED' ? '완료' : (status.rank ?? '—');
    rankUnit.hidden = status.rank === null;
    interval.textContent = status.pollAfterSeconds ? `${status.pollAfterSeconds}초` : '—';

    if (status.state === 'ADMITTED') {
        showMessage('Spring이 입장을 허용했어요. 자동 조회가 끝났습니다.');
    } else if (status.state === 'WAITING' && status.pollAfterSeconds > 0) {
        showMessage(status.rank === 0 ? '맨 앞에서 기다리고 있어요.' : '차례가 되면 입장이 허용돼요.');
        const delay = status.pollAfterSeconds * 1000;
        nextPollAt = Date.now() + delay;
        nextPoll = setTimeout(() => run(readStatus), delay);
    } else {
        showMessage('대기 등록을 눌러 42번 회차의 줄에 서보세요.');
    }

    tickCountdown();
}

async function readStatus() {
    const response = await request('/status');
    const header = response.headers.get('X-CSRF-Header');
    const token = response.headers.get('X-CSRF-Token');
    csrf = header && token ? { [header]: token } : null;
    account.textContent = response.headers.get('X-Waiting-Member') ?? '로그인됨';
    renderStatus(await response.json());
}

async function run(action) {
    if (busy) return;
    busy = true;
    clearTimeout(nextPoll);
    nextPollAt = 0;
    tickCountdown();
    updateButtons();
    errorMessage.hidden = true;

    try {
        await action();
    } catch (error) {
        errorMessage.textContent = `${error.message} 다시 확인하려면 ‘지금 조회’를 누르세요.`;
        errorMessage.hidden = false;
    } finally {
        busy = false;
        updateButtons();
    }
}

join.addEventListener('click', () => run(async () => {
    await request('/join', { method: 'POST', headers: csrf });
    await readStatus();
}));
refresh.addEventListener('click', () => run(readStatus));
openingForm.addEventListener('submit', event => {
    event.preventDefault();
    run(async () => {
        const opensAt = new Date(`${openingTime.value}+09:00`).toISOString();
        const response = await request('/opening', {
            method: 'POST',
            headers: { ...csrf, 'Content-Type': 'application/json' },
            body: JSON.stringify({ opensAt }),
        });
        const booking = await response.json();
        const formatted = new Intl.DateTimeFormat('ko-KR', {
            timeZone: 'Asia/Seoul', dateStyle: 'short', timeStyle: 'medium', hour12: false,
        }).format(new Date(booking.opensAt));
        openingNote.textContent = `${formatted} 오픈 예약 완료`;
        await readStatus();
    });
});
setInterval(tickCountdown, 250);
run(readStatus);
