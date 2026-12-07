/** 서버 시각 문자열. 오프셋이 없으면(LocalDateTime) 서버 기준 시간대인 서울 시각으로 읽는다 */
export function parseServerTime(value: string): number {
  return Date.parse(/(Z|[+-]\d\d:?\d\d)$/.test(value) ? value : `${value}+09:00`);
}

/**
 * 서버 만료 시각까지 남은 초. 브라우저 시계가 틀려도 serverNow와의 차이로 센다 (공통 규칙 1).
 * receivedAt은 serverNow가 든 응답을 받은 때의 Date.now()
 */
export function secondsLeft(expiresAt: string, serverNow: string, receivedAt: number): number {
  const remainingMs = parseServerTime(expiresAt) - parseServerTime(serverNow) - (Date.now() - receivedAt);
  return Math.max(0, Math.floor(remainingMs / 1000));
}
