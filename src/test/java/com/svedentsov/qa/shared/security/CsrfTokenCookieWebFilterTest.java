package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.web.server.csrf.DefaultCsrfToken;
import org.springframework.security.web.server.csrf.CsrfToken;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class CsrfTokenCookieWebFilterTest {

    @Test
    void materializesTheDeferredTokenBeforeContinuingTheRequest() {
        AtomicBoolean subscribed = new AtomicBoolean();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("/").build()
        );
        exchange.getAttributes().put(
                CsrfToken.class.getName(),
                Mono.just(new DefaultCsrfToken("X-XSRF-TOKEN", "_csrf", "token"))
                        .doOnSubscribe(ignored -> subscribed.set(true))
        );

        new CsrfTokenCookieWebFilter().filter(exchange, ignored -> Mono.empty()).block();

        assertThat(subscribed).isTrue();
    }

    @Test
    void continuesWhenCsrfProtectionIsNotActiveForTheRequest() {
        AtomicBoolean continued = new AtomicBoolean();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("/").build()
        );

        new CsrfTokenCookieWebFilter().filter(exchange, ignored -> {
            continued.set(true);
            return Mono.empty();
        }).block();

        assertThat(continued).isTrue();
    }
}
