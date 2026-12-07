package com.popcon.systemstatus.service;

import com.popcon.member.config.SocialLoginRegistrations;
import com.popcon.systemstatus.dto.SystemStatus.Node;
import com.popcon.systemstatus.dto.SystemStatus.State;
import com.popcon.systemstatus.mapper.SystemStatusMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

import java.net.ServerSocket;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** [A] 시스템 상태: 소셜 로그인 */
class SystemStatusServiceTest {

    @Test
    void 등록된_소셜_로그인이_없으면_OFF() {
        SocialLoginRegistrations registrations = mock(SocialLoginRegistrations.class);
        when(registrations.list()).thenReturn(List.of());

        assertThat(service(registrations).social().state()).isEqualTo(State.OFF);
    }

    @Test
    void SecurityConfig와_같은_등록_정보로_소셜_로그인을_확인한다() throws Exception {
        try (ServerSocket tokenServer = new ServerSocket(0)) {
            SocialLoginRegistrations registrations = mock(SocialLoginRegistrations.class);
            when(registrations.list()).thenReturn(List.of(ClientRegistration.withRegistrationId("kakao")
                    .clientName("카카오")
                    .clientId("test-client")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("http://localhost/login/oauth2/code/kakao")
                    .authorizationUri("http://127.0.0.1:" + tokenServer.getLocalPort() + "/authorize")
                    .tokenUri("http://127.0.0.1:" + tokenServer.getLocalPort() + "/token")
                    .build()));

            Node node = service(registrations).social();

            assertThat(node.state()).isIn(State.UP, State.SLOW);
            assertThat(node.detail()).contains("카카오");
        }
    }

    @SuppressWarnings("unchecked")
    private static SystemStatusService service(SocialLoginRegistrations registrations) {
        return new SystemStatusService(mock(SystemStatusMapper.class), mock(InstanceReporter.class),
                mock(RedisConnectionFactory.class), mock(TrafficCounter.class),
                mock(ObjectProvider.class), mock(ObjectProvider.class), registrations, new MockEnvironment(),
                "", "http://mock-pg:8082", "https://api.tosspayments.com", "", "https://api.anthropic.com",
                "", "", 587);
    }
}
