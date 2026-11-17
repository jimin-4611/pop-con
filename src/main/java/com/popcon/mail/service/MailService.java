package com.popcon.mail.service;

import com.popcon.mail.domain.MailOutbox;
import com.popcon.mail.mapper.MailOutboxMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Locale;
import java.util.Map;

/**
 * [N-04] 메일 발송 요청.
 * 호출한 트랜잭션 안에서 mail_outbox에 저장만 하고, 실제 발송은 커밋 후 {@link MailDispatcher}가 한다 (공통 규칙 9).
 * 롤백되면 발송함 행도 같이 사라지므로 메일이 나가지 않는다.
 */
@Service
public class MailService {

    private final MailOutboxMapper mailOutboxMapper;
    private final ITemplateEngine templateEngine;
    private final ApplicationEventPublisher eventPublisher;

    public MailService(MailOutboxMapper mailOutboxMapper, ITemplateEngine templateEngine,
                       ApplicationEventPublisher eventPublisher) {
        this.mailOutboxMapper = mailOutboxMapper;
        this.templateEngine = templateEngine;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 메일을 발송함에 넣는다. 반드시 바깥 트랜잭션 안에서 불러야 한다 (커밋 후 발송).
     *
     * @param memberId 받는 회원 (회원이 아닌 주소면 null)
     * @param template templates/ 아래 메일 템플릿 이름 (예: "mail/signup-verify")
     * @param vars     템플릿 변수
     * @return mail_id
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long enqueue(Long memberId, String toEmail, String mailType, String subject,
                        String template, Map<String, Object> vars) {
        Context context = new Context(Locale.KOREAN, vars);
        String body = templateEngine.process(template, context);

        MailOutbox mail = new MailOutbox();
        mail.setMemberId(memberId);
        mail.setToEmail(toEmail);
        mail.setMailType(mailType);
        mail.setSubject(subject);
        mail.setBody(body);
        mailOutboxMapper.insert(mail);

        eventPublisher.publishEvent(new MailEnqueuedEvent(mail.getMailId()));
        return mail.getMailId();
    }
}
