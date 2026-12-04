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
    public static final String REQUEST_ROUTING_KEY = "payment.request";
    public static final String REQUEST_QUEUE = "popcon.payment.request";
    public static final String DEAD_LETTER_EXCHANGE = "popcon.payment.dlx";
    public static final String DEAD_LETTER_QUEUE = "popcon.ticketing.payment-result.dlq";
    public static final String REQUEST_DEAD_LETTER_QUEUE = "popcon.payment.request.dlq";

    /** 지속성 교환기·큐. 결제 요청(Spring → Payment)과 결과(Payment → Spring) 모두 영속(persistent)으로 보낸다 */
    @Bean
    public Declarables paymentResultTopology() {
        DirectExchange exchange = ExchangeBuilder.directExchange(EXCHANGE).durable(true).build();
        DirectExchange deadLetterExchange = ExchangeBuilder.directExchange(DEAD_LETTER_EXCHANGE).durable(true).build();
        Queue resultQueue = QueueBuilder.durable(RESULT_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(ROUTING_KEY)
                .build();
        Queue resultDeadLetterQueue = QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
        Binding resultBinding = BindingBuilder.bind(resultQueue).to(exchange).with(ROUTING_KEY);
        Binding resultDeadLetterBinding = BindingBuilder.bind(resultDeadLetterQueue).to(deadLetterExchange).with(ROUTING_KEY);

        Queue requestQueue = QueueBuilder.durable(REQUEST_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(REQUEST_ROUTING_KEY)
                .build();
        Queue requestDeadLetterQueue = QueueBuilder.durable(REQUEST_DEAD_LETTER_QUEUE).build();
        Binding requestBinding = BindingBuilder.bind(requestQueue).to(exchange).with(REQUEST_ROUTING_KEY);
        Binding requestDeadLetterBinding = BindingBuilder.bind(requestDeadLetterQueue).to(deadLetterExchange).with(REQUEST_ROUTING_KEY);

        return new Declarables(
                exchange, deadLetterExchange,
                resultQueue, resultDeadLetterQueue, resultBinding, resultDeadLetterBinding,
                requestQueue, requestDeadLetterQueue, requestBinding, requestDeadLetterBinding);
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
