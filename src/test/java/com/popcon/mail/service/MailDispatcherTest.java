package com.popcon.mail.service;

import com.popcon.common.constant.Policy;
import com.popcon.mail.domain.MailOutbox;
import com.popcon.mail.mapper.MailOutboxMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.mockito.ArgumentMatchers.any;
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
        new MailDispatcher(mapper, sender, "popcon@example.test").dispatch(1L);

        verify(sender).send(any(MimeMessage.class));
        verify(mapper).markSent(eq(1L), any());
    }

    @Test
    void 발송_실패하면_재시도_횟수를_올린다() {
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.PENDING));
        doThrow(new MailSendException("smtp down")).when(sender).send(any(MimeMessage.class));
        new MailDispatcher(mapper, sender, "popcon@example.test").dispatch(1L);

        verify(mapper).markFailure(eq(1L), anyString(), eq(Policy.MAIL_MAX_RETRY));
        verify(mapper, never()).markSent(any(), any());
    }

    @Test
    void 계정이_없으면_보내지_않고_로그만_남긴다() {
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.PENDING));
        new MailDispatcher(mapper, sender, "").dispatch(1L);

        verify(sender, never()).send(any(MimeMessage.class));
        verify(mapper).markSent(eq(1L), any());
    }

    @Test
    void 이미_보낸_메일은_다시_보내지_않는다() {
        when(mapper.findById(1L)).thenReturn(mail(MailOutbox.SENT));
        new MailDispatcher(mapper, sender, "popcon@example.test").dispatch(1L);

        verify(sender, never()).send(any(MimeMessage.class));
        verify(mapper, never()).markSent(any(), any());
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
