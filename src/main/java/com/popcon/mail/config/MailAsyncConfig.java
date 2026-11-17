package com.popcon.mail.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * [N-04] 커밋 후 비동기 발송(@Async)과 재시도 스케줄러(@Scheduled)를 켠다.
 * 실행기는 Spring Boot 기본 실행기(applicationTaskExecutor)를 쓴다.
 */
@Configuration
@EnableAsync
@EnableScheduling
public class MailAsyncConfig {
}
