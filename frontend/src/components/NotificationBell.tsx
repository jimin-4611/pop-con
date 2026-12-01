import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Bell, Ticket, Shield, Sparkles, Loader2, Repeat } from 'lucide-react';
import {
  NotificationItem,
  fetchNotifications,
  fetchUnreadCount,
  markAllNotificationsRead,
  markNotificationRead,
  subscribeUnread,
  timeAgo,
} from '../api/notifications';

/** 실시간 연결이 끊겨도(서버 여러 대 등) 배지가 맞도록 하는 느린 주기 조회 (ms) */
const POLL_MS = 60_000;

interface NotificationBellProps {
  signedIn: boolean;
  /** 알림 링크가 이 화면의 탭(/popspot/?tab=...)이면 새로고침 없이 그 탭으로 */
  onNavigateTab: (tab: string) => void;
  onLogin: () => void;
}

function typeIcon(type: string) {
  if (type === 'BOOKING_CONFIRMED') return <Ticket className="w-3.5 h-3.5 text-emerald-600" />;
  if (type === 'TICKET_TRANSFER') return <Repeat className="w-3.5 h-3.5 text-sky-600" />;
  if (type === 'PARTNER_REQUEST' || type === 'EVENT_REVIEW') return <Shield className="w-3.5 h-3.5 text-purple-600" />;
  if (type === 'WAITLIST_OFFER' || type === 'LOTTERY_RESULT') return <Sparkles className="w-3.5 h-3.5 text-amber-600" />;
  return <Bell className="w-3.5 h-3.5 text-stone-500" />;
}

/**
 * [N-01] 알림함 드롭다운, [N-02] 읽음 처리, [N-05] 안 읽은 수 배지 (SSE + 느린 주기 조회).
 * "n분 전"은 서버가 준 시각 기준으로 계산한다 (공통 규칙 1).
 */
/** 상단 오른쪽 아이콘 버튼(검색·찜·알림)의 공통 크기·모양. 색은 각 버튼이 정한다 */
export const HEADER_ICON_BUTTON =
  'inline-flex shrink-0 items-center justify-center p-2 sm:p-2.5 rounded-xl border transition-all cursor-pointer';

export const NotificationBell: React.FC<NotificationBellProps> = ({ signedIn, onNavigateTab, onLogin }) => {
  const [open, setOpen] = useState(false);
  const [unread, setUnread] = useState(0);
  const [items, setItems] = useState<NotificationItem[]>([]);
  const [page, setPage] = useState(1);
  const [hasNext, setHasNext] = useState(false);
  const [serverTime, setServerTime] = useState<string>('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const ref = useRef<HTMLDivElement>(null);

  // 배지: 접속 시 한 번 + SSE + 느린 주기 조회
  useEffect(() => {
    if (!signedIn) {
      setUnread(0);
      setItems([]);
      return;
    }
    const controller = new AbortController();
    const refresh = () => {
      if (document.visibilityState !== 'visible') return;
      fetchUnreadCount(controller.signal)
        .then((u) => {
          setUnread(u.count);
          setServerTime(u.serverTime);
        })
        .catch(() => undefined);
    };
    refresh();
    const unsubscribe = subscribeUnread((u) => {
      setUnread(u.count);
      setServerTime(u.serverTime);
    });
    const timer = window.setInterval(refresh, POLL_MS);
    document.addEventListener('visibilitychange', refresh);
    return () => {
      controller.abort();
      unsubscribe();
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, [signedIn]);

  const loadPage = useCallback((next: number, signal?: AbortSignal) => {
    setLoading(true);
    setError(null);
    fetchNotifications(next, signal)
      .then((res) => {
        setItems((prev) => (next === 1 ? res.items : [...prev, ...res.items.filter((i) => !prev.some((p) => p.id === i.id))]));
        setHasNext(res.hasNext);
        setPage(next);
        setUnread(res.unreadCount);
        setServerTime(res.serverTime);
      })
      .catch((e: unknown) => {
        if (!signal?.aborted) setError(e instanceof Error ? e.message : '알림을 불러오지 못했어요.');
      })
      .finally(() => {
        if (!signal?.aborted) setLoading(false);
      });
  }, []);

  // 열 때마다 첫 페이지를 새로 받는다 (새 알림이 생겼을 수 있음)
  useEffect(() => {
    if (!open || !signedIn) return;
    const controller = new AbortController();
    loadPage(1, controller.signal);
    return () => controller.abort();
  }, [open, signedIn, unread > 0 ? 'has' : 'none', loadPage]);

  useEffect(() => {
    const onClickOutside = (e: MouseEvent) => {
      if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('mousedown', onClickOutside);
    return () => document.removeEventListener('mousedown', onClickOutside);
  }, []);

  const openItem = async (item: NotificationItem) => {
    if (!item.read) {
      setItems((prev) => prev.map((p) => (p.id === item.id ? { ...p, read: true } : p)));
      try {
        const res = await markNotificationRead(item.id);
        setUnread(res.unreadCount);
      } catch {
        // 읽음 표시 실패는 이동을 막지 않는다
      }
    }
    if (!item.linkUrl) return;
    setOpen(false);
    const url = new URL(item.linkUrl, window.location.origin);
    const tab = url.searchParams.get('tab');
    if (url.origin === window.location.origin && url.pathname.startsWith(import.meta.env.BASE_URL) && tab) {
      onNavigateTab(tab);
    } else if (url.origin === window.location.origin) {
      window.location.assign(url.pathname + url.search);
    }
  };

  const readAll = async () => {
    try {
      const res = await markAllNotificationsRead();
      setUnread(res.unreadCount);
      setItems((prev) => prev.map((p) => ({ ...p, read: true })));
    } catch (e) {
      setError(e instanceof Error ? e.message : '읽음 처리하지 못했어요.');
    }
  };

  return (
    <div ref={ref} className="relative">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        className={`relative ${HEADER_ICON_BUTTON} bg-white border-stone-300 hover:border-stone-900 text-stone-700 hover:bg-stone-50`}
        aria-label={unread > 0 ? `알림 (안 읽은 알림 ${unread}개)` : '알림'}
        aria-expanded={open}
      >
        <Bell className="w-4 h-4" />
        {unread > 0 && (
          <span className="absolute -top-1 -right-1 min-w-4 h-4 px-1 rounded-full bg-rose-500 text-white font-mono text-[9px] font-black flex items-center justify-center">
            {unread > 99 ? '99+' : unread}
          </span>
        )}
      </button>

      {open && (
        <div className="fixed inset-x-4 top-16 sm:absolute sm:inset-x-auto sm:right-0 sm:top-full sm:mt-2 sm:w-80 bg-white border-2 border-stone-900 rounded-2xl p-3 z-50 text-xs">
          <div className="flex items-center justify-between pb-2 border-b border-stone-200">
            <span className="font-bold text-stone-900">
              알림 {signedIn && unread > 0 && <span className="text-rose-600 font-mono">{unread}</span>}
            </span>
            {signedIn && (
              <button
                type="button"
                onClick={readAll}
                disabled={unread === 0}
                className="text-[11px] text-stone-500 hover:underline cursor-pointer disabled:opacity-40 disabled:no-underline disabled:cursor-default"
              >
                모두 읽음
              </button>
            )}
          </div>

          {!signedIn ? (
            <div className="py-6 text-center space-y-2">
              <p className="text-[11px] text-stone-500">로그인하면 예매·양도 소식을 알림으로 받을 수 있어요.</p>
              <button
                type="button"
                onClick={() => {
                  setOpen(false);
                  onLogin();
                }}
                className="px-3 py-1.5 rounded-lg bg-stone-900 text-white text-[11px] font-bold cursor-pointer"
              >
                로그인
              </button>
            </div>
          ) : (
            <div className="pt-2 max-h-72 overflow-y-auto space-y-1">
              {error && (
                <p role="alert" className="py-2 text-center text-[11px] text-rose-600">
                  {error}
                </p>
              )}
              {items.length === 0 && !loading && !error && (
                <p className="py-6 text-center text-[11px] text-stone-400">새 알림이 없어요.</p>
              )}
              {items.map((item) => (
                <button
                  type="button"
                  key={item.id}
                  onClick={() => void openItem(item)}
                  className={`w-full text-left p-2 rounded-xl flex gap-2 cursor-pointer transition-colors ${
                    item.read ? 'hover:bg-stone-50' : 'bg-amber-50/70 hover:bg-amber-50'
                  }`}
                >
                  <span className="mt-0.5 flex-shrink-0">{typeIcon(item.type)}</span>
                  <span className="min-w-0 flex-1">
                    <span className="flex items-start justify-between gap-2">
                      <span className={`font-bold leading-snug ${item.read ? 'text-stone-600' : 'text-stone-900'}`}>
                        {item.title}
                      </span>
                      {!item.read && <span className="mt-1 w-1.5 h-1.5 rounded-full bg-rose-500 flex-shrink-0" aria-label="안 읽음" />}
                    </span>
                    {item.body && <span className="block text-[11px] text-stone-500 mt-0.5 break-words">{item.body}</span>}
                    {serverTime && (
                      <span className="block text-[10px] text-stone-400 mt-0.5">{timeAgo(item.createdAt, serverTime)}</span>
                    )}
                  </span>
                </button>
              ))}
              {loading && (
                <div className="py-3 flex justify-center text-stone-400">
                  <Loader2 className="w-4 h-4 animate-spin" />
                </div>
              )}
              {hasNext && !loading && (
                <button
                  type="button"
                  onClick={() => loadPage(page + 1)}
                  className="w-full py-2 text-[11px] font-bold text-stone-600 hover:bg-stone-50 rounded-lg cursor-pointer"
                >
                  더 보기
                </button>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
};
