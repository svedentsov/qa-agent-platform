package com.svedentsov.qa.shared.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @Test
    void propagatesAValidatedRequestIdToHeaderAndReactorContext() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/test")
                        .header(RequestIdFilter.REQUEST_ID_HEADER, "request-123")
                        .build()
        );
        AtomicReference<String> downstreamHeader = new AtomicReference<>();
        AtomicReference<String> reactorValue = new AtomicReference<>();
        WebFilterChain chain = downstream -> Mono.deferContextual(context -> {
            downstreamHeader.set(downstream.getRequest().getHeaders()
                    .getFirst(RequestIdFilter.REQUEST_ID_HEADER));
            reactorValue.set(context.get(RequestIdFilter.REACTOR_CONTEXT_KEY));
            return Mono.empty();
        });

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(downstreamHeader).hasValue("request-123");
        assertThat(reactorValue).hasValue("request-123");
        assertThat(exchange.getResponse().getHeaders().getFirst(RequestIdFilter.REQUEST_ID_HEADER))
                .isEqualTo("request-123");
    }

    @Test
    void replacesMalformedClientValueWithAFullServerUuid() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/test")
                        .header(RequestIdFilter.REQUEST_ID_HEADER, "bad value with spaces")
                        .build()
        );
        AtomicReference<String> propagated = new AtomicReference<>();
        WebFilterChain chain = downstream -> Mono.deferContextual(context -> {
            propagated.set(context.get(RequestIdFilter.REACTOR_CONTEXT_KEY));
            return Mono.empty();
        });

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThatCodeParsesAsUuid(propagated.get());
        assertThat(propagated.get()).hasSize(36).doesNotContain(" ");
    }

    private void assertThatCodeParsesAsUuid(String value) {
        assertThat(UUID.fromString(value)).isNotNull();
    }
}
