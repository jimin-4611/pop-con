package com.popcon.mail.service;

/** [N-04] 메일이 발송함에 들어갔다는 신호. 커밋 후에만 처리된다. */
public record MailEnqueuedEvent(Long mailId) {
}
