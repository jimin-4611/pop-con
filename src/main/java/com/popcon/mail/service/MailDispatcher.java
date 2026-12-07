package com.popcon.mail.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.lock.SchedulerLock;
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
import java.time.Duration;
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
 * 서버가 여러 대여도 재시도는 한 주기에 한 대만 돈다 ({@link SchedulerLock}, Redis가 없으면 그냥 실행).
 */
@Component
@Profile("!local-db") // [N-04] 로컬 DB 연결용 복제본은 기존 메일 발송함을 처리하지 않는다.
public class MailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(MailDispatcher.class);
    private static final int RETRY_BATCH = 50;
    /** 재시도 락 유지 시간. 주기(60초)보다 짧게 둬서 다음 주기에는 다시 잡을 수 있다 */
    private static final Duration RETRY_LOCK_HOLD = Duration.ofSeconds(55);
    /**
     * 락을 잡은 뒤 새 메일을 집어도 되는 시간. 락은 다 썼다고 풀지 않고 시간이 지나야 풀리므로,
     * 마지막 한 건(SMTP 타임아웃 5초 × 연결·명령·쓰기)이 끝날 때까지 락이 남아 있도록 여유를 둔다
     */
    private static final Duration RETRY_SEND_WINDOW = Duration.ofSeconds(40);

    private final MailOutboxMapper mailOutboxMapper;
    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final SchedulerLock schedulerLock;
    private final AtomicBoolean retrying = new AtomicBoolean(false);

    public MailDispatcher(MailOutboxMapper mailOutboxMapper, JavaMailSender mailSender,
                          @Value("${spring.mail.username:}") String fromAddress, SchedulerLock schedulerLock) {
        this.mailOutboxMapper = mailOutboxMapper;
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.schedulerLock = schedulerLock;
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
     * 다른 서버와의 겹침은 분산 락으로 막는다.
     */
    @Async
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void retryPending() {
        if (!retrying.compareAndSet(false, true)) {
            return;
        }
        try {
            schedulerLock.tryRun("mail-retry", RETRY_LOCK_HOLD, this::retryBatch);
        } finally {
            retrying.set(false);
        }
    }

    private void retryBatch() {
        long deadline = System.nanoTime() + RETRY_SEND_WINDOW.toNanos();
        LocalDateTime before = now().minusSeconds(Policy.MAIL_RETRY_GRACE_SECONDS);
        List<Long> ids = mailOutboxMapper.findRetryTargetIds(before, RETRY_BATCH);
        for (Long id : ids) {
            if (System.nanoTime() - deadline > 0) {
                // 남은 메일은 다음 주기에 보낸다. 락이 풀린 뒤 계속 보내면 다른 서버가 같은 메일을 집을 수 있다
                return;
            }
            dispatch(id);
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
