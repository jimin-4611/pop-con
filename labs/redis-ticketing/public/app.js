const seatMap = document.querySelector('#seat-map');
const connection = document.querySelector('#connection');
const selectedSeat = document.querySelector('#selected-seat');
const selectedStatus = document.querySelector('#selected-status');
const holdButton = document.querySelector('#hold-button');
const feedback = document.querySelector('#hold-feedback');
const setCommand = document.querySelector('#set-command');
const setResult = document.querySelector('#set-result');
const getCommand = document.querySelector('#get-command');
const getResult = document.querySelector('#get-result');
const ttlCommand = document.querySelector('#ttl-command');
const ttlResult = document.querySelector('#ttl-result');

const buttons = new Map();
let seats = new Map();
let selected = 'B4';
let actor = sessionStorage.getItem('popcon-practice-actor') === 'user-b' ? 'user-b' : 'user-a';
let holdSeconds;
let online = false;
let pending = false;
let revision = 0;

function actorName(id) {
  if (id === 'user-a') return '사용자 A';
  if (id === 'user-b') return '사용자 B';
  return id;
}

function setFeedback(message, kind = '') {
  feedback.textContent = message;
  feedback.dataset.kind = kind;
}

function createSeats(rows, items) {
  for (const row of rows) {
    const line = document.createElement('div');
    line.className = 'seat-row';
    const label = document.createElement('span');
    label.className = 'row-label';
    label.textContent = row;
    label.setAttribute('aria-hidden', 'true');
    line.append(label);
    for (const { seat } of items.filter(item => item.seat.startsWith(row))) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'seat';
      button.textContent = seat.slice(1);
      button.addEventListener('click', () => {
        selected = seat;
        setFeedback('');
        updateView();
        refreshSeats();
      });
      buttons.set(seat, button);
      line.append(button);
    }
    seatMap.append(line);
  }
  seatMap.setAttribute('aria-busy', 'false');
}

function updateView() {
  for (const [seat, button] of buttons) {
    const holder = seats.get(seat)?.holder;
    button.classList.toggle('is-held', Boolean(holder));
    button.classList.toggle('is-selected', seat === selected);
    button.setAttribute('aria-pressed', String(seat === selected));
    button.setAttribute('aria-label', `${seat} 좌석, ${holder ? `${actorName(holder)} 선점 중` : '선택 가능'}`);
  }

  const current = seats.get(selected);
  connection.dataset.online = String(online);
  connection.textContent = online ? 'Redis 연결됨' : 'Redis 연결 끊김';
  selectedSeat.textContent = selected;
  if (!online) selectedStatus.textContent = 'Redis 연결을 확인해 주세요.';
  else if (!current?.holder) selectedStatus.textContent = '지금 선점할 수 있어요.';
  else if (current.ttl === -1) selectedStatus.textContent = `${actorName(current.holder)} 선점 중 · 만료 없음`;
  else selectedStatus.textContent = `${actorName(current.holder)} 선점 중 · ${current.ttl}초 남음`;

  holdButton.disabled = !online || pending || current?.holder === actor;
  if (pending) holdButton.textContent = '선점 요청 중';
  else if (current?.holder === actor) holdButton.textContent = '내가 선점한 좌석';
  else holdButton.textContent = holdSeconds ? `${holdSeconds}초 선점하기` : '좌석 선점하기';
}

async function refreshSeats() {
  const request = ++revision;
  const seat = selected;
  try {
    const [seatResponse, inspectResponse] = await Promise.all([
      fetch('/api/seats'),
      fetch(`/api/seats/${seat}`),
    ]);
    if (!seatResponse.ok || !inspectResponse.ok) throw new Error('Redis 조회 실패');
    const [snapshot, inspection] = await Promise.all([seatResponse.json(), inspectResponse.json()]);
    if (request !== revision) return;
    holdSeconds = snapshot.holdSeconds;
    seats = new Map(snapshot.seats.map(item => [item.seat, item]));
    seats.set(seat, inspection);
    if (buttons.size === 0) createSeats(snapshot.rows, snapshot.seats);
    online = true;
    getCommand.textContent = `GET ${inspection.key}`;
    getResult.textContent = inspection.holder ?? '(nil)';
    ttlCommand.textContent = `TTL ${inspection.key}`;
    ttlResult.textContent = String(inspection.ttl);
  } catch {
    if (request !== revision) return;
    online = false;
  }
  updateView();
}

async function holdSeat() {
  const seat = selected;
  const requester = actor;
  pending = true;
  updateView();
  setCommand.textContent = `SET study:ticket:hold:${seat} ${requester} NX EX ${holdSeconds}`;
  setResult.textContent = '요청 중';
  try {
    const response = await fetch(`/api/seats/${seat}/hold/${requester}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
    });
    if (response.status === 201) {
      setResult.textContent = 'OK';
      setFeedback(`${actorName(requester)}가 ${seat} 좌석을 선점했어요.`, 'success');
    } else if (response.status === 409) {
      setResult.textContent = '(nil)';
      setFeedback(`${seat} 좌석은 이미 선점 중이에요. 만료 후 다시 시도해 보세요.`, 'conflict');
    } else {
      throw new Error('선점 실패');
    }
  } catch {
    setResult.textContent = '요청 실패';
    setFeedback('Redis 연결을 확인해 주세요.', 'conflict');
  } finally {
    pending = false;
    await refreshSeats();
  }
}

for (const input of document.querySelectorAll('input[name="actor"]')) {
  input.checked = input.value === actor;
  input.addEventListener('change', () => {
    actor = input.value;
    sessionStorage.setItem('popcon-practice-actor', actor);
    setFeedback('');
    updateView();
  });
}
holdButton.addEventListener('click', holdSeat);

async function pollSeats() {
  await refreshSeats();
  window.setTimeout(pollSeats, 1000);
}
pollSeats();
