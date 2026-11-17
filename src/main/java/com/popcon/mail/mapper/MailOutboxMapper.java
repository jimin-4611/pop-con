package com.popcon.mail.mapper;

import com.popcon.mail.domain.MailOutbox;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface MailOutboxMapper {

    MailOutbox findById(Long mailId);

    int insert(MailOutbox mail);

    /** 재시도 대상: PENDING이고 created_at이 before 이전인 것, 오래된 순 */
    List<Long> findRetryTargetIds(@Param("before") LocalDateTime before, @Param("limit") int limit);

    /** 발송 성공. PENDING일 때만 바꾼다 (중복 처리 방지). 발송 후 본문은 비운다. */
    int markSent(@Param("mailId") Long mailId, @Param("now") LocalDateTime now);

    /** 발송 실패: retry_count +1, 한도에 닿으면 FAILED */
    int markFailure(@Param("mailId") Long mailId,
                    @Param("error") String error,
                    @Param("maxRetry") int maxRetry);
}
