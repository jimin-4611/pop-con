package com.popcon.common.config;

import com.popcon.member.config.SocialLoginRegistrations;
import com.popcon.member.security.ClientIpLimiter;
import com.popcon.member.security.LoginFailureHandler;
import com.popcon.member.security.LoginSuccessHandler;
import com.popcon.member.security.SessionEpochService;
import com.popcon.member.security.SocialLoginHandlers;
import com.popcon.member.security.SocialLoginSession;
import com.popcon.member.security.SocialOAuth2UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * [M-01] 보안 설정: HTTP Basic 헤더로는 로그인되지 않는다.
 * Basic 인증은 로그인 실패 횟수(5회 → 10분 잠금)를 세지 않아 비밀번호 대입 통로가 되므로 꺼져 있어야 한다.
 */
@SpringJUnitWebConfig(SecurityConfigTest.TestConfig.class)
class SecurityConfigTest {
    private static final String VICTIM = "victim";
    private static final String PASSWORD = "correct-password";

    @Autowired
    WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void 틀린_비밀번호의_Basic_헤더는_무시되고_401_신호를_주지_않는다() throws Exception {
        mvc.perform(get("/api/auth/probe").with(basic(VICTIM, "wrong-guess")))
                .andExpect(status().isOk())
                .andExpect(content().string("anonymous"))
                .andExpect(header().doesNotExist("WWW-Authenticate"));
    }

    @Test
    void 맞는_비밀번호의_Basic_헤더로도_로그인되지_않는다() throws Exception {
        mvc.perform(get("/api/auth/probe").with(basic(VICTIM, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().string("anonymous"));
        mvc.perform(get("/api/my/anything").with(basic(VICTIM, PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void Referrer_Policy_헤더를_보낸다() throws Exception {
        mvc.perform(get("/api/auth/probe"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor basic(String user, String password) {
        String token = java.util.Base64.getEncoder()
                .encodeToString((user + ":" + password).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return request -> {
            request.addHeader("Authorization", "Basic " + token);
            return request;
        };
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(SecurityConfig.class)
    static class TestConfig {
        @Bean
        UserDetailsService userDetailsService() {
            return new InMemoryUserDetailsManager(User.withUsername(VICTIM).password(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode(PASSWORD))
                    .roles("USER").build());
        }

        @Bean
        LoginSuccessHandler loginSuccessHandler() {
            return mock(LoginSuccessHandler.class);
        }

        @Bean
        LoginFailureHandler loginFailureHandler() {
            return mock(LoginFailureHandler.class);
        }

        @Bean
        SocialLoginRegistrations socialLoginRegistrations() {
            SocialLoginRegistrations registrations = mock(SocialLoginRegistrations.class);
            when(registrations.isEmpty()).thenReturn(true);
            return registrations;
        }

        @Bean
        SocialOAuth2UserService socialOAuth2UserService() {
            return mock(SocialOAuth2UserService.class);
        }

        @Bean
        SocialLoginHandlers socialLoginHandlers() {
            return mock(SocialLoginHandlers.class);
        }

        @Bean
        SocialLoginSession socialLoginSession() {
            return mock(SocialLoginSession.class);
        }

        @Bean
        SessionEpochService sessionEpochService() {
            return mock(SessionEpochService.class);
        }

        @Bean
        ClientIpLimiter clientIpLimiter() {
            return mock(ClientIpLimiter.class);
        }

        @Bean
        ProbeController probeController() {
            return new ProbeController();
        }
    }

    @RestController
    static class ProbeController {
        @GetMapping("/api/auth/probe")
        String probe(Authentication authentication) {
            return authentication == null ? "anonymous" : authentication.getName();
        }
    }
}
