package com.popcon.systemstatus.service;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/** [A] 브라우저 → 메인 앱 요청 수·응답 시간·서버 오류를 센다. 상태 화면이 자기 자신을 부르는 요청은 빼고 센다 */
@Component
public class RequestCountFilter extends OncePerRequestFilter {
    static final String KEY = "http";
    /** 응답 시간 합계(ms)와 5xx 응답 수. 그래프의 평균 응답 시간·오류 수가 된다 */
    static final String MILLIS_KEY = "http.ms";
    static final String ERROR_KEY = "http.err";
    /** 상태·그래프·서버 제어 화면이 몇 초마다 부르는 주소. 세면 화면을 열어 둔 것만으로 부하처럼 보인다 */
    private static final List<String> OWN_PATHS = List.of("/api/admin/system-status", "/api/admin/system-metrics", "/api/admin/servers");

    private final TrafficCounter counter;

    public RequestCountFilter(TrafficCounter counter) {
        this.counter = counter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (OWN_PATHS.stream().anyMatch(path::endsWith)) {
            chain.doFilter(request, response);
            return;
        }
        long startedAt = System.nanoTime();
        boolean failed = true;
        try {
            chain.doFilter(request, response);
            failed = response.getStatus() >= 500;
        } finally {
            counter.add(KEY);
            counter.add(MILLIS_KEY, (System.nanoTime() - startedAt) / 1_000_000);
            if (failed) counter.add(ERROR_KEY);
        }
    }
}
