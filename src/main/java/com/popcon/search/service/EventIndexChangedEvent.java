package com.popcon.search.service;

/**
 * [S] 행사 정보·상태가 바뀌었다는 신호. 서비스 트랜잭션 안에서 ApplicationEventPublisher로 발행하면
 * 커밋 뒤에 {@link EventIndexListener}가 그 행사를 다시 색인한다 (롤백되면 아무 일도 없다).
 * 발행하지 않아도 {@link EventIndexScheduler}의 변경분 색인(event.updated_at)이 곧 반영한다.
 */
public record EventIndexChangedEvent(long eventId) {
}
