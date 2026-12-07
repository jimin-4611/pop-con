package com.popcon.payment.service;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** [T-07] 결제 결과 아웃박스 발행: 메인 앱과 같은 테이블을 잠그므로 간격 잠금이 없는 READ COMMITTED로 잠근다 */
class OutboxPublisherTest {

    @Test
    void 발행_트랜잭션은_READ_COMMITTED다() throws Exception {
        Transactional tx = OutboxPublisher.class.getMethod("publishPending").getAnnotation(Transactional.class);

        assertThat(tx).isNotNull();
        assertThat(tx.isolation()).isEqualTo(Isolation.READ_COMMITTED);
    }
}
