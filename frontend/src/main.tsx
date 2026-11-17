import { Suspense } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App';
import './styles.css';

createRoot(document.getElementById('root')!).render(
  <Suspense fallback={<p role="status" className="p-6">화면을 불러오는 중…</p>}>
    <App />
  </Suspense>,
);
