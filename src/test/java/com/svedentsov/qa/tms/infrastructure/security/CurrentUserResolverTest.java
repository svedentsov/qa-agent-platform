package com.svedentsov.qa.tms.infrastructure.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.lang.reflect.Method;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CurrentUserResolverTest {

    private final CurrentUserResolver resolver = new CurrentUserResolver();

    @Test
    void shouldResolveUserFromHeaderBeforePrincipal() throws Exception {
        ServerWebExchange exchange = exchangeFor("header-user", "principal-user");

        Method method = MethodParameterController.class.getDeclaredMethod("withDefault", String.class);
        MethodParameter methodParameter = new MethodParameter(method, 0);

        StepVerifier.create(resolver.resolveArgument(methodParameter, new BindingContext(), exchange))
                .consumeNextWith(value -> assertEquals("header-user", value))
                .verifyComplete();
    }

    @Test
    void shouldResolveUserFromPrincipalWhenHeaderMissing() throws Exception {
        ServerWebExchange exchange = exchangeFor(null, "principal-user");

        Method method = MethodParameterController.class.getDeclaredMethod("withDefault", String.class);
        MethodParameter methodParameter = new MethodParameter(method, 0);

        StepVerifier.create(resolver.resolveArgument(methodParameter, new BindingContext(), exchange))
                .consumeNextWith(value -> assertEquals("principal-user", value))
                .verifyComplete();
    }

    @Test
    void shouldResolveUserFromConfiguredHeader() throws Exception {
        ServerWebExchange exchange = exchangeFor(null, "principal-user", "42");

        Method method = MethodParameterController.class.getDeclaredMethod("withCustomHeader", String.class);
        MethodParameter methodParameter = new MethodParameter(method, 0);

        StepVerifier.create(resolver.resolveArgument(methodParameter, new BindingContext(), exchange))
                .consumeNextWith(value -> assertEquals("42", value))
                .verifyComplete();
    }

    @Test
    void shouldResolveLongUserIdFromConfiguredHeader() throws Exception {
        ServerWebExchange exchange = exchangeFor(null, null, "42");

        Method method = MethodParameterController.class.getDeclaredMethod("withLongUserId", Long.class);
        MethodParameter methodParameter = new MethodParameter(method, 0);

        StepVerifier.create(resolver.resolveArgument(methodParameter, new BindingContext(), exchange))
                .consumeNextWith(value -> assertEquals(42L, value))
                .verifyComplete();
    }

    @Test
    void shouldFallbackToExplicitDefaultValueWhenNoHeaderAndPrincipal() throws Exception {
        ServerWebExchange exchange = exchangeFor(null, null);

        Method method = MethodParameterController.class.getDeclaredMethod("withDefault", String.class);
        MethodParameter methodParameter = new MethodParameter(method, 0);

        StepVerifier.create(resolver.resolveArgument(methodParameter, new BindingContext(), exchange))
                .consumeNextWith(value -> assertEquals("qa-fallback", value))
                .verifyComplete();
    }

    @Test
    void shouldReturnUnauthorizedWhenNoSourceAndNoDefaultProvided() throws Exception {
        ServerWebExchange exchange = exchangeFor(null, null);

        Method method = MethodParameterController.class.getDeclaredMethod("requiredWithoutDefault", String.class);
        MethodParameter methodParameter = new MethodParameter(method, 0);

        StepVerifier.create(resolver.resolveArgument(methodParameter, new BindingContext(), exchange))
                .expectErrorSatisfies(error -> {
                    assertSame(ResponseStatusException.class, error.getClass());
                    assertEquals(HttpStatus.UNAUTHORIZED, ((ResponseStatusException) error).getStatusCode());
                })
                .verify();
    }

    private ServerWebExchange exchangeFor(String headerUser, String principalUser, String headerId) {
        MockServerHttpRequest.BaseBuilder<?> requestBuilder = MockServerHttpRequest.get("/api/test");
        if (headerUser != null) {
            requestBuilder.header("X-User-Name", headerUser);
        }
        if (headerId != null) {
            requestBuilder.header("X-User-Id", headerId);
        }
        ServerHttpRequest request = requestBuilder.build();

        ServerWebExchange exchange = mock(ServerWebExchange.class);
        when(exchange.getRequest()).thenReturn(request);
        when(exchange.getPrincipal()).thenReturn(principalUser == null
                ? Mono.empty()
                : Mono.just((Principal) () -> principalUser));

        return exchange;
    }

    private ServerWebExchange exchangeFor(String headerUser, String principalUser) {
        return exchangeFor(headerUser, principalUser, null);
    }

    private static class MethodParameterController {

        void withDefault(@CurrentUser(defaultValue = "qa-fallback") String userName) {
        }

        void withoutDefault(@CurrentUser String userName) {
        }

        void withCustomHeader(@CurrentUser(header = "X-User-Id") String userId) {
        }

        void withLongUserId(@CurrentUser(header = "X-User-Id") Long userId) {
        }

        void requiredWithoutDefault(@CurrentUser(required = true, defaultValue = "") String userName) {
        }
    }
}
