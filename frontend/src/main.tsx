import { createRoot } from 'react-dom/client';
import App from './App';
import { ChunkBoundary } from './components/ChunkBoundary';
import { SEAT_MAP_EDITOR_PARAM } from './components/seatmap/editorWindow';
import { lazyNamed } from './utils/lazyNamed';
import { reloadForNewVersion, sessionStorageOrUndefined } from './utils/chunkReload';
import './styles.css';

// 배포 뒤 열려 있던 탭이 지워진 화면 조각을 받으려다 실패하면 한 번 새로고침한다.
// 방금 새로고침했는데 또 실패하면 오류를 그대로 두어 화면 경계(ChunkBoundary)가 안내한다
window.addEventListener('vite:preloadError', event => {
  if (reloadForNewVersion(sessionStorageOrUndefined(), Date.now(), () => window.location.reload())) {
    event.preventDefault();
  }
});

// [T-02] 좌석 배치 편집 창은 행사 등록 화면이 새 창으로 연다. 이 주소로 열리면 편집기만 그린다
const SeatMapEditorWindow = lazyNamed(() => import('./components/seatmap/SeatMapEditorWindow'), 'SeatMapEditorWindow');
const isSeatMapEditorWindow = new URLSearchParams(window.location.search).has(SEAT_MAP_EDITOR_PARAM);

createRoot(document.getElementById('root')!).render(
  <ChunkBoundary fallback={<p role="status" className="p-6">화면을 불러오는 중…</p>}>
    {isSeatMapEditorWindow ? <SeatMapEditorWindow /> : <App />}
  </ChunkBoundary>,
);
