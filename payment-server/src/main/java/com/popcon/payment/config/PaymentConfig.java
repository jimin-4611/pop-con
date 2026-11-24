package com.popcon.payment.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * [T-07] 결제 서버 설정.
 * 큐 이름·인자는 메인 앱 com.popcon.ticketing.config.PaymentMessagingConfig와 반드시 같아야 한다.
 */
@Configuration
@Profile("payment")
@EnableScheduling
public class PaymentConfig {
    public static final String EXCHANGE = "popcon.payment";
    public static final String ROUTING_KEY = "payment.result";
    public static final String RESULT_QUEUE = "popcon.ticketing.payment-result";
    public static final String DEAD_LETTER_EXCHANGE = "popcon.payment.dlx";
    public static final String DEAD_LETTER_QUEUE = "popcon.ticketing.payment-result.dlq";

    /** 결제 서버가 먼저 떠도 메시지가 버려지지 않게 큐까지 같이 선언한다 */
    @Bean
    public Declarables paymentResultTopology() {
        DirectExchange exchange = ExchangeBuilder.directExchange(EXCHANGE).durable(true).build();
        DirectExchange deadLetterExchange = ExchangeBuilder.directExchange(DEAD_LETTER_EXCHANGE).durable(true).build();
        Queue queue = QueueBuilder.durable(RESULT_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(ROUTING_KEY)
                .build();
        Queue deadLetterQueue = QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
        Binding binding = BindingBuilder.bind(queue).to(exchange).with(ROUTING_KEY);
        Binding deadLetterBinding = BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(ROUTING_KEY);
        return new Declarables(exchange, deadLetterExchange, queue, deadLetterQueue, binding, deadLetterBinding);
    }

    /** PG 호출. 응답이 5초 안에 없으면 결과 불명확(UNKNOWN)으로 두고 재확인 스케줄러가 이어받는다 */
    @Bean
    public RestClient pgRestClient(RestClient.Builder builder, Environment env) {
        var settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(Duration.ofSeconds(2))
                .withReadTimeout(Duration.ofSeconds(5));
        return builder
                .baseUrl(env.getRequiredProperty("popcon.pg.base-url"))
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
    }
}
