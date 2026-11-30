package com.popcon.mail.service;

import com.popcon.common.constant.Policy;
import com.popcon.mail.domain.MailOutbox;
import com.popcon.mail.mapper.MailOutboxMapper;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * [N-04] mail_outbox의 메일을 실제로 보낸다.
 * <ul>
 *   <li>커밋 직후: {@link MailEnqueuedEvent}를 받아 비동기로 바로 보낸다.</li>
 *   <li>재시도: 1분마다 아직 PENDING인 메일을 다시 보낸다. 한도({@link Policy#MAIL_MAX_RETRY})를 넘으면 FAILED.</li>
 * </ul>
 * MAIL_USERNAME이 비어 있으면(로컬 개발) 보내지 않고 로그에 내용만 남긴 뒤 SENT로 표시한다.
 * 각 UPDATE는 한 문장이라 따로 트랜잭션을 걸지 않는다.
 * TODO(확인 필요): 서버를 여러 대 띄우면 같은 메일을 두 대가 동시에 집을 수 있다. 그때는 선점 컬럼이나 분산 락이 필요하다.
 */
@Component
@Profile("!local-db") // [N-04] 로컬 DB 연결용 복제본은 기존 메일 발송함을 처리하지 않는다.
public class MailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(MailDispatcher.class);
    private static final int RETRY_BATCH = 50;

    private final MailOutboxMapper mailOutboxMapper;
    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final AtomicBoolean retrying = new AtomicBoolean(false);

    public MailDispatcher(MailOutboxMapper mailOutboxMapper, JavaMailSender mailSender,
                          @Value("${spring.mail.username:}") String fromAddress) {
        this.mailOutboxMapper = mailOutboxMapper;
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onEnqueued(MailEnqueuedEvent event) {
        dispatch(event.mailId());
    }

    /**
     * SMTP 호출은 느릴 수 있어(건당 최대 수 초) 스케줄러 스레드가 아닌 비동기 실행기에서 돈다.
     * 스케줄러 스레드를 붙잡으면 선점 만료·대기실 입장 같은 예매 스케줄러가 멈추기 때문이다.
     * @Async라 fixedDelay가 겹침을 막지 못하므로, 앞 실행이 끝나지 않았으면 이번 실행은 건너뛴다 (같은 메일 중복 발송 방지).
     */
    @Async
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void retryPending() {
        if (!retrying.compareAndSet(false, true)) {
            return;
        }
        try {
            LocalDateTime before = now().minusSeconds(Policy.MAIL_RETRY_GRACE_SECONDS);
            List<Long> ids = mailOutboxMapper.findRetryTargetIds(before, RETRY_BATCH);
            for (Long id : ids) {
                dispatch(id);
            }
        } finally {
            retrying.set(false);
        }
    }

    /** 메일 1건 발송. PENDING이 아니면 아무것도 하지 않는다. */
    public void dispatch(Long mailId) {
        MailOutbox mail = mailOutboxMapper.findById(mailId);
        if (mail == null || !MailOutbox.PENDING.equals(mail.getStatus())) {
            return;
        }
        try {
            if (isLogOnly()) {
                log.info("[N-04] MAIL_USERNAME 미설정 - 메일 대신 로그 출력. mailId={}, to={}, type={}, subject={}\n{}",
                        mail.getMailId(), mail.getToEmail(), mail.getMailType(), mail.getSubject(), mail.getBody());
            } else {
                send(mail);
            }
            mailOutboxMapper.markSent(mailId, now());
        } catch (Exception e) {
            log.warn("[N-04] 메일 발송 실패 mailId={}, retry={}: {}", mailId, mail.getRetryCount() + 1, e.getMessage());
            String error = e.getClass().getSimpleName() + ": " + e.getMessage();
            mailOutboxMapper.markFailure(mailId, error, Policy.MAIL_MAX_RETRY);
        }
    }

    private void send(MailOutbox mail) throws Exception {
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
        helper.setFrom(fromAddress, "팝콘 POP-CON");
        helper.setTo(mail.getToEmail());
        helper.setSubject(mail.getSubject());
        helper.setText(mail.getBody(), true);
        mailSender.send(message);
    }

    private boolean isLogOnly() {
        return fromAddress == null || fromAddress.isBlank();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE).truncatedTo(ChronoUnit.SECONDS);
    }
}
