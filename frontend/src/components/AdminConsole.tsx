import { useState } from 'react';
import { AdminMemberPanel } from './AdminMemberPanel';
import { TicketingReviewPanel } from './TicketingReviewPanel';

const sections = [
  { id: 'events', label: '행사 심사' },
  { id: 'members', label: '회원 관리' },
  { id: 'requests', label: '관계자 신청' },
] as const;

export function AdminConsole({ isAdmin }: { isAdmin: boolean }) {
  const [section, setSection] = useState<(typeof sections)[number]['id']>('events');
  const [message, setMessage] = useState('');

  return (
    <section className="mx-auto max-w-6xl px-4 py-5 sm:px-6">
      <h1 className="mb-4 text-xl font-bold">관리자 콘솔</h1>
      {!isAdmin ? (
        <p className="rounded-lg border border-stone-200 bg-white p-4 text-sm">관리자 계정으로 로그인해 주세요.</p>
      ) : (
        <>
          <nav aria-label="관리자 메뉴" className="mb-4 flex flex-wrap gap-1 border-b border-stone-200">
            {sections.map(({ id, label }) => (
              <button key={id} type="button" aria-current={section === id ? 'page' : undefined}
                onClick={() => { setSection(id); setMessage(''); }}
                className={`cursor-pointer border-b-2 px-3 py-2 text-sm font-semibold ${section === id
                  ? 'border-stone-900 text-stone-900' : 'border-transparent text-stone-600 hover:text-stone-900'}`}>
                {label}
              </button>
            ))}
          </nav>
          {message && <p role="status" className="mb-3 rounded-lg border border-stone-200 bg-white px-3 py-2 text-sm">{message}</p>}
          {section === 'events' ? <TicketingReviewPanel onMessage={setMessage} />
            : <AdminMemberPanel key={section} view={section} onToast={setMessage} />}
        </>
      )}
    </section>
  );
}
