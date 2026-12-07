import { useEffect } from 'react';

/**
 * 앱 안 이동(상단 메뉴 탭, 알림 링크, 로그아웃) 전에 "저장하지 않은 입력이 있어요"를 묻는다.
 * 화면은 입력이 바뀌어 있는 동안 useLeaveGuard로 문구를 걸어 두고, App의 이동 함수가 confirmLeave로 묻는다.
 * 새로고침·창 닫기는 화면이 beforeunload로 따로 막는다.
 */
let leaveMessage: string | null = null;

/** active인 동안 앱 안 이동 전에 message로 묻게 한다 */
export function useLeaveGuard(active: boolean, message: string) {
  useEffect(() => {
    if (!active) return;
    leaveMessage = message;
    return () => {
      if (leaveMessage === message) leaveMessage = null;
    };
  }, [active, message]);
}

/** 이동해도 되면 true. 걸어 둔 문구가 있으면 확인 창으로 묻는다 */
export function confirmLeave(): boolean {
  return leaveMessage === null || window.confirm(leaveMessage);
}
