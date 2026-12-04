package com.popcon.payment.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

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
    public static final String REQUEST_ROUTING_KEY = "payment.request";
    public static final String REQUEST_QUEUE = "popcon.payment.request";
    public static final String DEAD_LETTER_EXCHANGE = "popcon.payment.dlx";
    public static final String DEAD_LETTER_QUEUE = "popcon.ticketing.payment-result.dlq";
    public static final String REQUEST_DEAD_LETTER_QUEUE = "popcon.payment.request.dlq";

    /** 결제 서버가 먼저 떠도 메시지가 버려지지 않게 요청·결과 큐를 모두 선언한다 */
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

    @Bean
    public MessageConverter paymentMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
