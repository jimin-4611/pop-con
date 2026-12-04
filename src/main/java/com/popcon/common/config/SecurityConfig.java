package com.popcon.common.config;

import com.popcon.member.config.SocialLoginRegistrations;
import com.popcon.member.security.ClientIpLimiter;
import com.popcon.member.security.LoginFailureHandler;
import com.popcon.member.security.LoginIpThrottleFilter;
import com.popcon.member.security.LoginSuccessHandler;
import com.popcon.member.security.SessionEpochFilter;
import com.popcon.member.security.SessionEpochService;
import com.popcon.member.security.SocialLoginHandlers;
import com.popcon.member.security.SocialLoginSession;
import com.popcon.member.security.SocialOAuth2UserService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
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
 *   <li>비밀번호 변경·탈퇴·정지 전에 로그인한 세션은 SessionEpochFilter가 끊는다</li>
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
                                                   LoginFailureHandler failureHandler,
                                                   SocialLoginRegistrations socialRegistrations,
                                                   SocialOAuth2UserService socialUserService,
                                                   SocialLoginHandlers socialHandlers,
                                                   SocialLoginSession socialSession,
                                                   SessionEpochService sessionEpochs,
                                                   ClientIpLimiter ipLimiter) throws Exception {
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
                // [공통] 이미지 업로드: 올린 이미지는 행사·펀딩·상품·숙소 화면에서 비회원도 본다. 올리기는 관계자·관리자만
                .requestMatchers(HttpMethod.GET, "/uploads/images/**").permitAll()
                .requestMatchers(HttpMethod.HEAD, "/uploads/images/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/uploads/images").hasAnyRole("PARTNER", "ADMIN")
                // [S] AI 어시스턴트(행사 찾기 + 이용 안내) - 처음 온 사람도 쓰도록 비회원 공개.
                // Claude API 비용은 AssistantService가 회원·IP별 분당 횟수와 비회원 하루 횟수로 막는다
                .requestMatchers(HttpMethod.POST, "/api/assistant/chat").permitAll()
                // 행사 조회 (C, D 파트) - 비회원 공개
                .requestMatchers(HttpMethod.GET, "/api/events/**", "/api/regions/**", "/api/ticketing").permitAll()
                // [W-01][L-01] 티켓팅 상세의 대기열·추첨 안내 - 비회원 공개 (신청·응모는 로그인 필요)
                .requestMatchers(HttpMethod.GET, "/api/ticketing/*/waitlist", "/api/ticketing/*/lottery").permitAll()
                // [F] 펀딩 목록·상세·소식 조회 - 비회원 공개 (후원·찜·댓글은 /api/my/** 로그인 필요)
                .requestMatchers(HttpMethod.GET, "/api/fundings", "/api/fundings/**", "/api/funding-types").permitAll()
                // [E-03] 상품 클릭 집계 후 외부 이동, [B-03] 숙소 상세·빈방·리뷰 조회 - 비회원 공개
                .requestMatchers(HttpMethod.GET, "/api/products/*/go", "/api/stays/**").permitAll()
                // 로그인·가입·이메일 인증 (M-01, M-02, M-10)
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers("/login", "/verify-email", "/error", "/favicon.ico").permitAll()
                // [M-09] 소셜 로그인 시작·콜백
                .requestMatchers("/oauth2/authorization/**", "/login/oauth2/code/**").permitAll()
                // [T-18] Prometheus 지표. cluster 프로필에서만 Docker 내부 전용 관리 포트(9080)에 열리고,
                // 서비스 포트(8080)·NGINX로는 이 주소가 없다 (application.yaml에서 기본은 꺼 둠)
                .requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/partner/**", "/api/partner/**").hasRole("PARTNER")
                .anyRequest().authenticated())
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(csrfHandler))
            // 대기실 실습 화면용 기본 로그인 폼 (아이디 = member.login_id)
            .formLogin(form -> form
                .successHandler(successHandler)
                .failureHandler(failureHandler)
                .permitAll())
            // HTTP Basic은 켜지 않는다: 실패 횟수를 세지 않아 로그인 잠금(5회/10분)을 우회하는 비밀번호 대입 통로가 된다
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
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .frameOptions(frameOptions -> frameOptions.disable())
                // 지도 페이지는 React 화면 안 iframe으로 열리므로 같은 출처만 허용, 나머지는 DENY
                .addHeaderWriter((request, response) ->
                    (maps.matches(request) ? sameOrigin : deny).writeHeaders(request, response)));

        // [M-03][M-05][A-02] 비밀번호 변경·탈퇴·정지 전에 로그인한 세션 끊기: 세션의 로그인 정보를 읽은 바로 뒤에 확인한다
        http.addFilterAfter(new SessionEpochFilter(sessionEpochs), SecurityContextHolderFilter.class);
        // [M-02] IP별 로그인 실패 제한을 기본 로그인 폼(POST /login)에도 건다 (/api/auth/login은 AuthApiController)
        http.addFilterBefore(new LoginIpThrottleFilter(ipLimiter), UsernamePasswordAuthenticationFilter.class);

        // [M-09] 소셜 로그인: 키가 있는 서비스가 하나라도 있을 때만 켠다.
        // loginPage를 /login으로 두어 로그인 안 된 화면 요청이 소셜 서비스로 바로 넘어가지 않게 한다.
        if (!socialRegistrations.isEmpty()) {
            var socialRepository = new InMemoryClientRegistrationRepository(socialRegistrations.list());
            var socialResolver = new DefaultOAuth2AuthorizationRequestResolver(
                    socialRepository, OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI);
            // 매번 로그인 화면 띄우기 (popcon.social.force-login)
            socialResolver.setAuthorizationRequestCustomizer(builder -> builder.attributes(attrs ->
                    builder.additionalParameters(params -> params.putAll(socialRegistrations.extraAuthorizationParameters(
                            (String) attrs.get(OAuth2ParameterNames.REGISTRATION_ID))))));
            http.oauth2Login(oauth -> oauth
                .loginPage("/login")
                .clientRegistrationRepository(socialRepository)
                // 키가 없는 서비스 주소(/oauth2/authorization/naver 등)로 직접 오면 500 대신 404
                .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(
                        ignoreUnknownProvider(socialResolver, socialSession)))
                .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                .userInfoEndpoint(userInfo -> userInfo.userService(socialUserService))
                .successHandler(socialHandlers.success())
                .failureHandler(socialHandlers.failure()));
        }
        return http.build();
    }

    /** [M-09] 등록되지 않은 서비스면 인증 요청을 만들지 않는다 (요청은 그대로 흘러가 404) */
    /** 소셜 로그인을 시작할 때 화면이 보낸 ?mode=signup|login 을 세션에 기억한다 (가입·로그인 구분) */
    private static OAuth2AuthorizationRequestResolver ignoreUnknownProvider(OAuth2AuthorizationRequestResolver delegate,
                                                                           SocialLoginSession socialSession) {
        return new OAuth2AuthorizationRequestResolver() {
            @Override
            public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
                try {
                    return remember(request, delegate.resolve(request));
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }

            @Override
            public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
                try {
                    return remember(request, delegate.resolve(request, clientRegistrationId));
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }

            private OAuth2AuthorizationRequest remember(HttpServletRequest request, OAuth2AuthorizationRequest resolved) {
                if (resolved != null) {
                    socialSession.saveMode(request);
                }
                return resolved;
            }
        };
    }
}
