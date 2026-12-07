package com.popcon.mail.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.lock.SchedulerLock;
import com.popcon.mail.domain.MailOutbox;
import com.popcon.mail.mapper.MailOutboxMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import com.popcon.mail.config.MailAsyncConfig;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [N-04] 메일 발송기 단위 테스트 */
class MailDispatcherTest {

    private MailOutboxMapper mapper;
    private JavaMailSender sender;

    @BeforeEach
    void setUp() {
        mapper = mock(MailOutboxMapper.class);
        sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
    }

    @Test
    void 발송_성공하면_SENT() {
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.PENDING));
        new MailDispatcher(mapper, sender, "popcon@example.test", SchedulerLock.noop()).dispatch(1L);

        verify(sender).send(any(MimeMessage.class));
        verify(mapper).markSent(eq(1L), any());
    }

    @Test
    void 발송_실패하면_재시도_횟수를_올린다() {
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.PENDING));
        doThrow(new MailSendException("smtp down")).when(sender).send(any(MimeMessage.class));
        new MailDispatcher(mapper, sender, "popcon@example.test", SchedulerLock.noop()).dispatch(1L);

        verify(mapper).markFailure(eq(1L), anyString(), eq(Policy.MAIL_MAX_RETRY));
        verify(mapper, never()).markSent(any(), any());
    }

    @Test
    void 계정이_없으면_보내지_않고_로그만_남긴다() {
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.PENDING));
        new MailDispatcher(mapper, sender, "", SchedulerLock.noop()).dispatch(1L);

        verify(sender, never()).send(any(MimeMessage.class));
        verify(mapper).markSent(eq(1L), any());
    }

    @Test
    void 이미_보낸_메일은_다시_보내지_않는다() {
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.SENT));
        new MailDispatcher(mapper, sender, "popcon@example.test", SchedulerLock.noop()).dispatch(1L);

        verify(sender, never()).send(any(MimeMessage.class));
        verify(mapper, never()).markSent(any(), any());
    }

    /** 느린 SMTP가 스케줄러 스레드(선점 만료·대기실 입장과 공유)를 붙잡지 않는다 */
    @Test
    void 재시도는_호출한_스레드를_붙잡지_않고_앞_실행이_끝나기_전에는_겹쳐_돌지_않는다() throws Exception {
        CountDownLatch sending = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(mapper.findRetryTargetIds(any(), anyInt())).thenReturn(List.of(1L));
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.PENDING));
        doAnswer(invocation -> {
            sending.countDown();
            release.await(5, TimeUnit.SECONDS);
            return null;
        }).when(sender).send(any(MimeMessage.class));

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskExecutionAutoConfiguration.class))
                .withUserConfiguration(MailAsyncConfig.class, MailDispatcher.class)
                .withBean(MailOutboxMapper.class, () -> mapper)
                .withBean(JavaMailSender.class, () -> sender)
                .withBean(SchedulerLock.class, SchedulerLock::noop)
                .withPropertyValues("spring.mail.username=popcon@example.test")
                .run(context -> {
                    MailDispatcher dispatcher = context.getBean(MailDispatcher.class);
                    assertTimeoutPreemptively(Duration.ofSeconds(1), dispatcher::retryPending);
                    assertThat(sending.await(5, TimeUnit.SECONDS)).isTrue();

                    dispatcher.retryPending();
                    verify(mapper, after(300).times(1)).findRetryTargetIds(any(), anyInt());

                    release.countDown();
                    verify(mapper, timeout(2000)).markSent(eq(1L), any());
                });
    }

    @Test
    void 다른_서버가_재시도_락을_잡고_있으면_메일을_집지_않는다() {
        SchedulerLock heldElsewhere = mock(SchedulerLock.class);
        when(heldElsewhere.tryRun(eq("mail-retry"), any(), any())).thenReturn(false);

        new MailDispatcher(mapper, sender, "popcon@example.test", heldElsewhere).retryPending();

        verify(mapper, never()).findRetryTargetIds(any(), anyInt());
        verify(sender, never()).send(any(MimeMessage.class));
    }

    @Test
    void 재시도_락을_잡으면_PENDING_메일을_다시_보낸다() {
        when(mapper.findRetryTargetIds(any(), anyInt())).thenReturn(List.of(1L));
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.PENDING));

        new MailDispatcher(mapper, sender, "popcon@example.test", SchedulerLock.noop()).retryPending();

        verify(sender).send(any(MimeMessage.class));
        verify(mapper).markSent(eq(1L), any());
    }

    private MailOutbox mail(String status) {
        MailOutbox m = new MailOutbox();
        m.setMailId(1L);
        m.setToEmail("user@example.test");
        m.setMailType("SIGNUP_VERIFY");
        m.setSubject("제목");
        m.setBody("<p>본문</p>");
        m.setStatus(status);
        return m;
    }
}
