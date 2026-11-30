package com.popcon.payment.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

/** [T-07] 아웃박스 발행이 PG 호출(환불·재확인)에 밀리지 않게 스케줄러 스레드를 나눈다 */
class PaymentYamlTest {

    @Test
    void 결제_서버_스케줄러_스레드는_작업_수만큼_있다() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-payment.yaml"));
        String size = yaml.getObject().getProperty("spring.task.scheduling.pool.size", "1");
        assertThat(Integer.parseInt(size)).isGreaterThanOrEqualTo(3);
    }
}
