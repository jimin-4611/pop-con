import { createRoot } from 'react-dom/client';
import App from './App';
import { ChunkBoundary } from './components/ChunkBoundary';
import { reloadForNewVersion, sessionStorageOrUndefined } from './utils/chunkReload';
import './styles.css';

// 배포 뒤 열려 있던 탭이 지워진 화면 조각을 받으려다 실패하면 한 번 새로고침한다.
// 방금 새로고침했는데 또 실패하면 오류를 그대로 두어 화면 경계(ChunkBoundary)가 안내한다
window.addEventListener('vite:preloadError', event => {
  if (reloadForNewVersion(sessionStorageOrUndefined(), Date.now(), () => window.location.reload())) {
    event.preventDefault();
  }
});

createRoot(document.getElementById('root')!).render(
  <ChunkBoundary fallback={<p role="status" className="p-6">화면을 불러오는 중…</p>}>
    <App />
  </ChunkBoundary>,
);
