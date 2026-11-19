package com.popcon.common.config;

import com.popcon.member.security.LoginFailureHandler;
import com.popcon.member.security.LoginSuccessHandler;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter.XFrameOptionsMode;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 보안 설정 하나로 통합 (AGENTS.md 1장, 7장).
 * <ul>
 *   <li>React 화면(/popspot/**)과 행사 조회 API는 비회원 공개</li>
 *   <li>React는 /api/auth/** JSON API로 로그인하고, 세션 쿠키로 유지한다</li>
 *   <li>/api/** 에서 인증이 없으면 로그인 페이지로 보내지 않고 401</li>
 *   <li>CSRF 토큰은 XSRF-TOKEN 쿠키로 내려주고, React는 X-XSRF-TOKEN 헤더로 돌려준다</li>
 *   <li>대기실 실습 화면용 기본 로그인 폼(/login)은 그대로 둔다</li>
 * </ul>
 * test01의 PopspotSecurityConfig 규칙(화면 공개, 지도 iframe 허용)도 여기로 옮겼다.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   LoginSuccessHandler successHandler,
                                                   LoginFailureHandler failureHandler) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        RequestMatcher api = paths.matcher("/api/**");
        RequestMatcher apiLogout = paths.matcher(HttpMethod.POST, "/api/auth/logout");
        RequestMatcher maps = new OrRequestMatcher(
                paths.matcher("/popspot/explore-map.html"),
                paths.matcher("/popspot/venue-map.html"));
        var sameOrigin = new XFrameOptionsHeaderWriter(XFrameOptionsMode.SAMEORIGIN);
        var deny = new XFrameOptionsHeaderWriter();

        // SPA는 쿠키 값을 그대로 헤더에 넣으므로 XOR 마스킹 없는 핸들러를 쓴다
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);

        http
            .authorizeHttpRequests(auth -> auth
                // React 빌드 결과물 (test01)
                .requestMatchers(HttpMethod.GET, "/", "/popspot", "/popspot/**").permitAll()
                .requestMatchers(HttpMethod.HEAD, "/", "/popspot", "/popspot/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/events", "/events/**", "/signup",
                        "/css/**", "/js/**", "/images/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/signup").permitAll()
                // 행사 조회 (C, D 파트) - 비회원 공개
                .requestMatchers(HttpMethod.GET, "/api/events/**", "/api/regions/**", "/api/ticketing").permitAll()
                // 로그인·가입·이메일 인증 (M-01, M-02, M-10)
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers("/login", "/verify-email", "/error", "/favicon.ico").permitAll()
                .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/partner/**", "/api/partner/**").hasRole("PARTNER")
                .anyRequest().authenticated())
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(csrfHandler))
            // 대기실 실습 화면용 기본 로그인 폼 (아이디 = member.login_id)
            .formLogin(form -> form
                .loginPage("/login")
                .usernameParameter("loginId")
                .successHandler(successHandler)
                .failureHandler(failureHandler)
                .permitAll())
            .httpBasic(basic -> { })
            .exceptionHandling(ex -> ex
                .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), api))
            .logout(logout -> logout
                .logoutRequestMatcher(new OrRequestMatcher(paths.matcher(HttpMethod.POST, "/logout"), apiLogout))
                .logoutSuccessHandler((request, response, authentication) -> {
                    if (apiLogout.matches(request)) {
                        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                    } else {
                        response.sendRedirect(request.getContextPath() + "/");
                    }
                }))
            .headers(headers -> headers
                .frameOptions(frameOptions -> frameOptions.disable())
                // 지도 페이지는 React 화면 안 iframe으로 열리므로 같은 출처만 허용, 나머지는 DENY
                .addHeaderWriter((request, response) ->
                    (maps.matches(request) ? sameOrigin : deny).writeHeaders(request, response)));
        return http.build();
    }
}
