package com.popcon.ticketing.config;

import com.popcon.ticketing.service.ServerLoadMonitor;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * [T-18] 예매 API(좌석 조회·선점·예매 상태) 응답 시간을 잰다. 대기실 입장 속도 조절의 부하 신호다.
 * 세션 조회·보안 검사까지 포함하려고 필터 중 가장 먼저 돈다. 대기실 조회는 가벼워서 신호를 흐리므로 뺀다.
 * 결제 요청은 결제 서버·PG 응답을 기다리는 시간이 대부분이라 이 서버의 부하가 아니므로 뺀다.
 */
public class BookingLoadFilter extends OncePerRequestFilter {
    private static final String BOOKING_PREFIX = "/api/ticketing/";

    private final ServerLoadMonitor monitor;

    BookingLoadFilter(ServerLoadMonitor monitor) {
        this.monitor = monitor;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith(BOOKING_PREFIX) || path.contains("/waiting-room/") || path.contains("/payment");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long startedAt = System.currentTimeMillis();
        monitor.begin();
        try {
            chain.doFilter(request, response);
        } finally {
            monitor.end(startedAt, System.currentTimeMillis());
        }
    }

    /** 필터를 @Component로 두면 컨트롤러 슬라이스 테스트에도 끼어들어 측정기 빈을 요구하므로 설정으로 등록한다 */
    @Configuration
    static class Registration {
        @Bean
        FilterRegistrationBean<BookingLoadFilter> bookingLoadFilter(ServerLoadMonitor monitor) {
            var registration = new FilterRegistrationBean<>(new BookingLoadFilter(monitor));
            registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
            registration.addUrlPatterns("/api/ticketing/*");
            return registration;
        }
    }
}
