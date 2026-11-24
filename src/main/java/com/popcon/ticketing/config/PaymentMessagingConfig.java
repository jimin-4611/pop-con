package com.popcon.ticketing.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * [T-07][T-08] 결제 서버와 주고받는 연결 설정.
 * 큐 이름·인자는 결제 서버(payment-server)의 같은 설정과 반드시 같아야 한다 (먼저 뜬 쪽이 선언).
 */
@Configuration
@Profile("cluster")
public class PaymentMessagingConfig {
    public static final String EXCHANGE = "popcon.payment";
    public static final String ROUTING_KEY = "payment.result";
    public static final String RESULT_QUEUE = "popcon.ticketing.payment-result";
    public static final String DEAD_LETTER_EXCHANGE = "popcon.payment.dlx";
    public static final String DEAD_LETTER_QUEUE = "popcon.ticketing.payment-result.dlq";

    /** 지속성 교환기·큐. 메시지는 결제 서버가 영속(persistent)으로 보낸다 */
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

    /** JSON 본문을 리스너 메서드 파라미터 타입으로 바로 읽는다 */
    @Bean
    public MessageConverter paymentMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    /** 결제 서버 내부 API 호출용. PG 응답 대기(최대 5초)보다 길게 기다린다 */
    @Bean
    public RestClient paymentRestClient(RestClient.Builder builder, Environment env) {
        var settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(Duration.ofSeconds(2))
                .withReadTimeout(Duration.ofSeconds(10));
        return builder
                .baseUrl(env.getRequiredProperty("popcon.payment.base-url"))
                // 결제 서버 InternalTokenFilter와 같은 공유 비밀값
                .defaultHeader("X-Internal-Token", env.getProperty("popcon.internal-token", ""))
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
    }
}
