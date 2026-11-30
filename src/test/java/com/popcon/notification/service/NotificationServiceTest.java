package com.popcon.notification.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.notification.domain.Notification;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.mapper.NotificationMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [N] 알림 서비스 단위 테스트: 커밋 후에만 저장되는지 (공통 규칙 9) */
class NotificationServiceTest {

    private NotificationMapper mapper;
    private PlatformTransactionManager txManager;
    private ApplicationEventPublisher events;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        mapper = mock(NotificationMapper.class);
        txManager = mock(PlatformTransactionManager.class);
        events = mock(ApplicationEventPublisher.class);
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        // insert가 AUTO_INCREMENT 키를 채워 주는 것처럼
        doAnswer(invocation -> {
            invocation.<Notification>getArgument(0).setNotificationId(42L);
            return 1;
        }).when(mapper).insert(any());
        service = new NotificationService(mapper, txManager, events);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    /** 트랜잭션이 진행 중인 상태를 흉내 낸다 (실제 트랜잭션 매니저가 하는 일) */
    private static void beginTransaction() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @Test
    void 트랜잭션_밖이면_바로_저장하고_이벤트를_발행한다() {
        service.notifyAfterCommit(5L, NotificationType.SYSTEM, "점검 안내", "내일 새벽 점검", "/my/notifications");

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(mapper).insert(saved.capture());
        assertThat(saved.getValue().getMemberId()).isEqualTo(5L);
        assertThat(saved.getValue().getType()).isEqualTo("SYSTEM");
        assertThat(saved.getValue().getTitle()).isEqualTo("점검 안내");
        assertThat(saved.getValue().getLinkUrl()).isEqualTo("/my/notifications");
        verify(events).publishEvent(new NotificationCreatedEvent(42L, 5L, "SYSTEM"));
    }

    @Test
    void 트랜잭션_안이면_커밋될_때까지_저장하지_않는다() {
        beginTransaction();
        service.notifyAfterCommit(5L, NotificationType.WAITLIST_OFFER, "취소표가 배정됐어요", null, "/my/waitlist");

        verify(mapper, never()).insert(any());
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        assertThat(syncs).hasSize(1);

        syncs.forEach(TransactionSynchronization::afterCommit);
        verify(mapper).insert(any());
        verify(events).publishEvent(any(NotificationCreatedEvent.class));
    }

    @Test
    void 커밋_후_저장은_새_트랜잭션으로_한다() {
        beginTransaction();
        service.notifyAfterCommit(5L, NotificationType.BOOKING_CONFIRMED, "예매가 확정됐어요", null, null);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(txManager).getTransaction(definition.capture());
        assertThat(definition.getValue().getPropagationBehavior())
                .isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Test
    void 롤백되면_저장하지_않는다() {
        beginTransaction();
        service.notifyAfterCommit(5L, NotificationType.LOTTERY_RESULT, "추첨 결과", null, null);

        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(mapper, never()).insert(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    void 커밋_후_저장이_실패해도_예외를_던지지_않는다() {
        doThrow(new IllegalStateException("db down")).when(mapper).insert(any());
        beginTransaction();
        service.notifyAfterCommit(5L, NotificationType.STAY, "숙소 예약 확정", null, null);

        assertThatCode(() -> TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit)).doesNotThrowAnyException();
        verify(events, never()).publishEvent(any());
    }

    @Test
    void 제목과_유형이_비면_호출_시점에_막는다() {
        assertThatThrownBy(() -> service.notifyAfterCommit(5L, " ", "제목", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.notifyAfterCommit(5L, NotificationType.SYSTEM, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(mapper, never()).insert(any());
    }

    @Test
    void 외부_주소_링크는_막는다() {
        for (String bad : List.of("https://evil.example", "//evil.example", "/\\evil.example", "my/tickets",
                "/ok\nSet-Cookie")) {
            assertThatThrownBy(() -> service.notifyAfterCommit(5L, NotificationType.SYSTEM, "제목", null, bad))
                    .as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        verify(mapper, never()).insert(any());
    }

    @Test
    void 긴_제목과_본문은_컬럼_길이에_맞춰_자른다() {
        Notification n = NotificationService.build(1L, NotificationType.SYSTEM, "가".repeat(150), "나".repeat(600), null);

        assertThat(n.getTitle()).hasSize(NotificationService.TITLE_MAX).endsWith("…");
        assertThat(n.getBody()).hasSize(NotificationService.BODY_MAX).endsWith("…");
    }

    @Test
    void 목록은_공통_페이징으로_돌려준다() {
        PageRequest page = new PageRequest(2, 10);
        when(mapper.findByMember(5L, page)).thenReturn(List.of(new Notification(5L, "SYSTEM", "a", null, null)));
        when(mapper.countByMember(5L)).thenReturn(11L);

        PageResponse<Notification> result = service.findPage(5L, page);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getTotalCount()).isEqualTo(11L);
        assertThat(result.getTotalPages()).isEqualTo(2);
    }

    @Test
    void 읽음_처리는_본인_알림만() {
        when(mapper.markRead(eq(9L), eq(5L), any())).thenReturn(1);
        when(mapper.markRead(eq(9L), eq(6L), any())).thenReturn(0);

        assertThat(service.markRead(5L, 9L)).isTrue();
        assertThat(service.markRead(6L, 9L)).isFalse();
        verify(mapper, never()).markAllRead(anyLong(), any());
    }

    /** 받는 사람이 많아도 회원마다 트랜잭션·INSERT를 열지 않는다: 커밋 뒤 트랜잭션 한 번, 여러 행 INSERT */
    @Test
    @SuppressWarnings("unchecked")
    void 여러_회원_알림은_커밋_뒤_한_트랜잭션에서_묶어_저장한다() {
        java.util.concurrent.atomic.AtomicLong ids = new java.util.concurrent.atomic.AtomicLong(100);
        doAnswer(invocation -> {
            List<Notification> rows = invocation.getArgument(0);
            rows.forEach(n -> n.setNotificationId(ids.incrementAndGet()));
            return rows.size();
        }).when(mapper).insertAll(any());
        List<NotificationService.Notice> notices = java.util.stream.LongStream.rangeClosed(1, 1200)
                .mapToObj(member -> new NotificationService.Notice(member, NotificationType.LOTTERY_RESULT,
                        "아쉽게도 당첨되지 않았어요", null, "/popspot/"))
                .toList();

        TransactionSynchronizationManager.initSynchronization();
        service.notifyAllAfterCommit(notices);
        verify(mapper, never()).insertAll(any());

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        ArgumentCaptor<List<Notification>> chunks = ArgumentCaptor.forClass(List.class);
        verify(mapper, org.mockito.Mockito.times(3)).insertAll(chunks.capture());
        assertThat(chunks.getAllValues()).extracting(List::size).containsExactly(500, 500, 200);
        verify(txManager, org.mockito.Mockito.times(1)).getTransaction(any());
        verify(mapper, never()).insert(any());
        verify(events, org.mockito.Mockito.times(1200)).publishEvent(any(NotificationCreatedEvent.class));
    }

    @Test
    void 여러_회원_알림도_링크가_사이트_밖이면_아무것도_남기지_않는다() {
        assertThatThrownBy(() -> service.notifyAllAfterCommit(List.of(
                new NotificationService.Notice(1L, NotificationType.LOTTERY_RESULT, "제목", null, "/popspot/"),
                new NotificationService.Notice(2L, NotificationType.LOTTERY_RESULT, "제목", null, "https://evil.example"))))
                .isInstanceOf(IllegalArgumentException.class);
        verify(mapper, never()).insertAll(any());
    }
}
