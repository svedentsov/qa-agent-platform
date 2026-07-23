package com.svedentsov.qa.shared.security.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionAuthenticationServiceTimingTest {

    @Test
    void missingLoginStillPerformsOnePasswordHashComparison() {
        CountingPasswordEncoder encoder = new CountingPasswordEncoder();
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("passwordEncoder", encoder);
        ReactiveUserDetailsService missingUsers = username -> Mono.empty();
        SessionAuthenticationService service = new SessionAuthenticationService(
                missingUsers,
                beans.getBeanProvider(PasswordEncoder.class)
        );

        assertThatThrownBy(() -> service.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        "missing-login", "attacker-password"
                )
        ).block()).isInstanceOf(BadCredentialsException.class);
        assertThat(encoder.matches.get()).isEqualTo(1);
    }

    @Test
    void disabledLoginAlsoPerformsOneDummyPasswordComparison() {
        CountingPasswordEncoder encoder = new CountingPasswordEncoder();
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("passwordEncoder", encoder);
        ReactiveUserDetailsService disabledUser = username -> Mono.just(
                User.withUsername(username)
                        .password("encoded:real-password")
                        .disabled(true)
                        .authorities(java.util.List.of())
                        .build()
        );
        SessionAuthenticationService service = new SessionAuthenticationService(
                disabledUser,
                beans.getBeanProvider(PasswordEncoder.class)
        );

        assertThatThrownBy(() -> service.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        "disabled-login", "attacker-password"
                )
        ).block()).isInstanceOf(org.springframework.security.authentication.DisabledException.class);
        assertThat(encoder.matches.get()).isEqualTo(1);
    }

    private static final class CountingPasswordEncoder implements PasswordEncoder {
        private final AtomicInteger matches = new AtomicInteger();

        @Override
        public String encode(CharSequence rawPassword) {
            return "encoded:" + rawPassword;
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            matches.incrementAndGet();
            return false;
        }
    }
}
