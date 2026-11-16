package com.popcon.lab.waitingroom.config;

import java.util.List;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

@Configuration(proxyBeanMethods = false)
@Profile("waiting-room-visual-load")
public class WaitingRoomLoadAccountsConfig {

    @Bean
    InMemoryUserDetailsManager waitingRoomLoadUsers(@Value("${POPCON_LOAD_TEST_PASSWORD}") String password) {
        String encodedPassword = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(password);
        List<UserDetails> users = IntStream.rangeClosed(1, 100)
                .mapToObj(id -> User.withUsername("load-test-" + id)
                        .password(encodedPassword)
                        .roles("USER")
                        .build())
                .toList();
        return new InMemoryUserDetailsManager(users);
    }
}
