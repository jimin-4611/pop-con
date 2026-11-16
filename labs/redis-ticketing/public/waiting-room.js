const connection = document.querySelector('#connection');
const cadence = document.querySelector('#admission-cadence');
const display = document.querySelector('#queue-display');
const label = document.querySelector('#queue-label');
const count = document.querySelector('#queue-count');
const unit = document.querySelector('#queue-unit');
const message = document.querySelector('#queue-message');
const joinButton = document.querySelector('#join-button');
const enterLink = document.querySelector('#enter-link');
const actors = [...document.querySelectorAll('input[name="actor"]')];

let actor = sessionStorage.getItem('popcon-practice-actor') === 'user-b' ? 'user-b' : 'user-a';
let revision = 0;
let pending = false;
let online = false;
let status = null;

function setMessage(text) {
  if (message.textContent !== text) message.textContent = text;
}

function render() {
  const state = status?.state ?? 'idle';
  display.dataset.state = state;
  connection.dataset.online = String(online);
  connection.textContent = online ? 'Redis 연결됨' : '연결 확인 중';
  if (status) cadence.textContent = `실습에서는 ${status.admissionIntervalSeconds}초 간격으로 한 명씩 입장해요.`;

  const admitted = online && state === 'admitted';
  joinButton.hidden = admitted;
  enterLink.hidden = !admitted;
  joinButton.disabled = !online || pending || state === 'waiting';
  joinButton.textContent = pending ? '등록 중' : state === 'waiting' ? '순번 대기 중' : '대기 등록하기';

  label.textContent = admitted ? '입장 가능' : '내 앞에 기다리는 사람';
  count.textContent = admitted ? String(status.ttl) : String(status?.ahead ?? '—');
  unit.textContent = admitted ? '초' : state === 'waiting' ? '명' : '';

  if (!online) setMessage('대기실 상태를 확인하는 중이에요.');
  else if (admitted) setMessage('남은 시간 안에 좌석 선택 화면으로 이동하세요.');
  else if (state === 'waiting') setMessage('차례가 되면 좌석 선택 버튼이 열려요.');
  else setMessage('대기 등록을 눌러 순번을 받아보세요.');
}

async function loadStatus(method = 'GET') {
  const current = ++revision;
  const options = method === 'POST' ? { method, headers: { 'Content-Type': 'application/json' } } : {};
  try {
    const response = await fetch(`/api/waiting-room/${actor}`, options);
    if (!response.ok) throw new Error('Waiting room request failed');
    const result = await response.json();
    if (current !== revision) return;
    status = result;
    online = true;
  } catch {
    if (current !== revision) return;
    online = false;
  }
  render();
}

for (const input of actors) {
  input.checked = input.value === actor;
  input.addEventListener('change', () => {
    actor = input.value;
    sessionStorage.setItem('popcon-practice-actor', actor);
    status = null;
    online = false;
    render();
    loadStatus();
  });
}

joinButton.addEventListener('click', async () => {
  pending = true;
  render();
  await loadStatus('POST');
  pending = false;
  render();
});

async function pollStatus() {
  if (!pending) await loadStatus();
  window.setTimeout(pollStatus, 1000);
}

pollStatus();
