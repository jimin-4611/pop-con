import { apiFetch } from './http';

/** [N-01] 알림 한 줄 (서버 NotificationResponse) */
export interface NotificationItem {
  id: number;
  type: string;
  title: string;
  body: string | null;
  /** 누르면 갈 사이트 안 경로 (/popspot/?tab=...). 없으면 null */
  linkUrl: string | null;
  read: boolean;
  /** 서버 시각(Asia/Seoul) 기준 yyyy-MM-ddTHH:mm:ss */
  createdAt: string;
}

export interface UnreadCount {
  count: number;
  serverTime: string;
}

interface NotificationPageDto {
  page: { content: NotificationItem[]; totalCount: number; page: number; totalPages: number; hasNext: boolean };
  unreadCount: number;
  serverTime: string;
}

export interface NotificationPage {
  items: NotificationItem[];
  hasNext: boolean;
  unreadCount: number;
  serverTime: string;
}

const BASE = '/api/my/notifications';

export async function fetchNotifications(page: number, signal?: AbortSignal): Promise<NotificationPage> {
  const res = await apiFetch<NotificationPageDto>(`${BASE}?page=${page}&size=10`, { signal });
  return { items: res.page.content, hasNext: res.page.hasNext, unreadCount: res.unreadCount, serverTime: res.serverTime };
}

export function fetchUnreadCount(signal?: AbortSignal): Promise<UnreadCount> {
  return apiFetch<UnreadCount>(`${BASE}/unread-count`, { signal });
}

export function markNotificationRead(id: number): Promise<{ updated: boolean; unreadCount: number }> {
  return apiFetch(`${BASE}/${id}/read`, { method: 'POST' });
}

export function markAllNotificationsRead(): Promise<{ updated: number; unreadCount: number }> {
  return apiFetch(`${BASE}/read-all`, { method: 'POST' });
}

/**
 * [N-05] 실시간 배지. 새 알림이 저장되면 서버가 event: unread 로 {count, serverTime}을 보낸다.
 * 연결이 끊기면 브라우저(EventSource)가 알아서 다시 붙는다. 닫을 때는 돌려준 함수를 부른다.
 */
export function subscribeUnread(onUnread: (value: UnreadCount) => void): () => void {
  if (typeof EventSource === 'undefined') return () => undefined;
  const source = new EventSource(`${BASE}/stream`, { withCredentials: true });
  const handler = (e: MessageEvent<string>) => {
    try {
      onUnread(JSON.parse(e.data) as UnreadCount);
    } catch {
      // 형식이 맞지 않는 메시지는 무시
    }
  };
  source.addEventListener('unread', handler as EventListener);
  return () => {
    source.removeEventListener('unread', handler as EventListener);
    source.close();
  };
}

/** 서버 시각 기준 "방금 / n분 전 / n시간 전 / n일 전 / yyyy.MM.dd" */
export function timeAgo(createdAt: string, serverNow: string): string {
  const created = Date.parse(createdAt);
  const now = Date.parse(serverNow);
  if (Number.isNaN(created) || Number.isNaN(now)) return '';
  const minutes = Math.floor((now - created) / 60000);
  if (minutes < 1) return '방금';
  if (minutes < 60) return `${minutes}분 전`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours}시간 전`;
  const days = Math.floor(hours / 24);
  if (days < 7) return `${days}일 전`;
  return createdAt.slice(0, 10).replaceAll('-', '.');
}
