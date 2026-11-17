import { useEffect, useRef, useState } from 'react';
import { listPracticeEvents, readWaitingStatus, type PracticeEvent } from '../api/waitingRoom';

const practicePage = '/study/waiting-room/ui/index.html';
const dateFormat = new Intl.DateTimeFormat('ko-KR', {
  dateStyle: 'short',
  timeStyle: 'short',
  timeZone: 'Asia/Seoul',
});

export function WaitingRoomDialog({ onClose }: { onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [events, setEvents] = useState<PracticeEvent[]>([]);
  const [roomId, setRoomId] = useState('');
  const [revision, setRevision] = useState(0);
  const [joinAttempt, setJoinAttempt] = useState(0);
  const [message, setMessage] = useState('회차 목록을 불러오는 중…');
  const [canJoin, setCanJoin] = useState(false);

  useEffect(() => { dialog.current?.showModal(); }, []);

  useEffect(() => {
    const controller = new AbortController();
    listPracticeEvents(controller.signal)
      .then((rooms) => {
        if (controller.signal.aborted) return;
        setEvents(rooms);
        setMessage(rooms.length ? '참여할 회차를 선택하세요.' : '등록된 실습 행사가 없어요.');
      })
      .catch((error: Error) => {
        if (!controller.signal.aborted) setMessage(error.message);
      });
    return () => controller.abort();
  }, [revision]);

  useEffect(() => {
    if (!roomId) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;

    // T-18. The Spring response supplies the delay for the next poll.
    async function poll(join = false) {
      try {
        const status = await readWaitingStatus(roomId, controller.signal, join);
        if (controller.signal.aborted) return;
        if (status.state === 'WAITING') {
          setMessage(`내 앞에 ${status.rank.toLocaleString('ko-KR')}명 · ${status.pollAfterSeconds}초 뒤 다시 확인`);
          timer = setTimeout(() => void poll(), status.pollAfterSeconds * 1000);
        } else if (status.state === 'ADMITTED') {
          setMessage('입장이 허용됐어요.');
        } else {
          setMessage('대기실 참여를 누르면 순번을 받을 수 있어요.');
          setCanJoin(true);
        }
      } catch (error) {
        if (!controller.signal.aborted) {
          setMessage((error as Error).message);
          setCanJoin(true);
        }
      }
    }

    void poll(joinAttempt > 0);
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [roomId, joinAttempt]);

  function selectRoom(value: string) {
    setRoomId(value);
    setJoinAttempt(0);
    setCanJoin(false);
    setMessage(value ? '대기실 상태를 확인하는 중…' : '참여할 회차를 선택하세요.');
  }

  return (
    <dialog ref={dialog} onClose={onClose} aria-labelledby="waiting-room-title"
      className="m-auto w-[min(32rem,calc(100%-2rem))] rounded-2xl border-2 border-stone-900 bg-white p-6 text-stone-900 shadow-xl backdrop:bg-black/50">
      <form method="dialog" className="float-right">
        <button type="submit" aria-label="닫기" className="cursor-pointer rounded-lg px-3 py-1 hover:bg-stone-100">×</button>
      </form>
      <h2 id="waiting-room-title" className="text-xl font-black">예매 대기실 실습</h2>
      <p className="my-3 text-sm text-stone-600">Spring에 등록한 실습 회차의 순번과 입장 상태를 확인할 수 있어요.</p>
      <label htmlFor="practice-room" className="block text-sm font-bold">실습 회차</label>
      <select id="practice-room" className="my-2 w-full rounded-lg border border-stone-400 bg-white p-2"
        value={roomId} disabled={!events.length} onChange={(event) => selectRoom(event.target.value)}>
        <option value="">회차를 선택하세요</option>
        {events.map((event) => (
          <option key={event.roomId} value={event.roomId}>{event.name} · {dateFormat.format(new Date(event.opensAt))}</option>
        ))}
      </select>
      <button type="button" disabled={!canJoin}
        className="cursor-pointer rounded-lg border border-stone-900 bg-amber-300 px-4 py-2 text-sm font-bold disabled:cursor-default disabled:opacity-50"
        onClick={() => {
          setCanJoin(false);
          setMessage('대기실에 참여하는 중…');
          setJoinAttempt((attempt) => attempt + 1);
        }}>
        대기실 참여
      </button>
      <p role="status" className="mt-4 rounded-lg bg-amber-50 p-3 text-sm">{message}</p>
      <div className="mt-4 flex flex-wrap gap-4 text-sm">
        <a href={practicePage} target="_blank" rel="noreferrer" className="underline">실습 로그인 및 행사 등록</a>
        <button type="button" className="cursor-pointer underline"
          onClick={() => {
            selectRoom('');
            setEvents([]);
            setMessage('회차 목록을 불러오는 중…');
            setRevision((value) => value + 1);
          }}>
          회차 목록 새로고침
        </button>
      </div>
    </dialog>
  );
}
