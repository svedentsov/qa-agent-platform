package com.svedentsov.qa.shared.security;

import com.svedentsov.qa.shared.security.auth.ApiAwareAuthenticationEntryPoint;
import com.svedentsov.qa.shared.security.auth.JsonAccessDeniedHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.security.reactive.ReactiveSecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.reactive.ReactiveUserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.web.server.SecurityWebFilterChain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SessionIdentitySecurityConfigurationTest {

    private final ReactiveWebApplicationContextRunner contextRunner =
            new ReactiveWebApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(
                            ReactiveUserDetailsServiceAutoConfiguration.class,
                            ReactiveSecurityAutoConfiguration.class
                    ))
                    .withUserConfiguration(SessionIdentitySecurityConfiguration.class)
                    .withBean(ApiAwareAuthenticationEntryPoint.class,
                            () -> mock(ApiAwareAuthenticationEntryPoint.class))
                    .withBean(JsonAccessDeniedHandler.class,
                            () -> mock(JsonAccessDeniedHandler.class))
                    .withPropertyValues(
                            "spring.security.user.name=local-user",
                            "spring.security.user.password={noop}local-password"
                    );

    @Test
    void localSessionSecurityStartsWithBootUserDetailsService() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(ReactiveUserDetailsService.class);
            assertThat(context).hasSingleBean(SecurityWebFilterChain.class);
            assertThat(context.getBean(ReactiveUserDetailsService.class)
                    .findByUsername("local-user")
                    .block())
                    .isNotNull();
        });
    }

    @Test
    void rejectsACsrfCookieNameThatWouldBreakTheBrowserContract() {
        contextRunner
                .withPropertyValues("app.security.auth.csrf-cookie.name=RENAMED-XSRF")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseMessage(
                                    "The CSRF cookie name is fixed by the browser contract: XSRF-TOKEN"
                            );
                });
    }
}
