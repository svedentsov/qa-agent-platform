package com.svedentsov.qa.tms.infrastructure.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CurrentUserResolverTest {

    private final CurrentUserResolver resolver = new CurrentUserResolver();

    @Test
    void resolvesOnlyAuthenticatedPrincipalAndIgnoresSpoofedHeaders() throws Exception {
        ServerWebExchange exchange = exchange("spoofed-user", "principal-user");

        StepVerifier.create(resolver.resolveArgument(parameter(), new BindingContext(), exchange))
                .expectNext("principal-user")
                .verifyComplete();
    }

    @Test
    void spoofedHeaderWithoutPrincipalIsUnauthorized() throws Exception {
        ServerWebExchange exchange = exchange("spoofed-user", null);

        StepVerifier.create(resolver.resolveArgument(parameter(), new BindingContext(), exchange))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(((ResponseStatusException) error).getStatusCode())
                            .isEqualTo(HttpStatus.UNAUTHORIZED);
                })
                .verify();
    }

    @Test
    void supportsOnlyStringSubjectParameters() throws Exception {
        Method stringMethod = Parameters.class.getDeclaredMethod("stringSubject", String.class);
        Method longMethod = Parameters.class.getDeclaredMethod("longSubject", Long.class);

        assertThat(resolver.supportsParameter(new MethodParameter(stringMethod, 0))).isTrue();
        assertThat(resolver.supportsParameter(new MethodParameter(longMethod, 0))).isFalse();
    }

    private MethodParameter parameter() throws Exception {
        return new MethodParameter(
                Parameters.class.getDeclaredMethod("stringSubject", String.class), 0
        );
    }

    private ServerWebExchange exchange(String headerUser, String principalUser) {
        MockServerHttpRequest.BaseBuilder<?> request = MockServerHttpRequest.get("/api/test");
        if (headerUser != null) {
            request.header("X-User-Name", headerUser);
        }
        ServerWebExchange exchange = mock(ServerWebExchange.class);
        when(exchange.getRequest()).thenReturn(request.build());
        when(exchange.getPrincipal()).thenReturn(principalUser == null
                ? Mono.empty()
                : Mono.just(UsernamePasswordAuthenticationToken.authenticated(
                        principalUser, "n/a", java.util.List.of()
                )));
        return exchange;
    }

    private static class Parameters {
        void stringSubject(@CurrentUser String subject) {
        }

        void longSubject(@CurrentUser Long subject) {
        }
    }
}
