package com.svedentsov.qa.orchestration.retirement;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Records the two exact legacy HTTP routes before their controller pipeline is subscribed. */
@Component
@Order(0)
public final class LegacyHttpTrafficObservationFilter implements WebFilter {

    private static final Duration RECEIPT_TIMEOUT = Duration.ofSeconds(2);

    private final LegacyRuntimeProbeCatalog catalog;
    private final LegacyTrafficRecorder recorder;
    private final LegacyProbeHealthTracker healthTracker;
    private final Clock clock;

    @Autowired
    public LegacyHttpTrafficObservationFilter(
        LegacyTrafficRecorder recorder,
        LegacyProbeHealthTracker healthTracker,
        Clock clock
    ) {
        this(LegacyRuntimeProbeCatalog.current(), recorder, healthTracker, clock);
    }

    LegacyHttpTrafficObservationFilter(
        LegacyRuntimeProbeCatalog catalog,
        LegacyTrafficRecorder recorder,
        LegacyProbeHealthTracker healthTracker,
        Clock clock
    ) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
        this.healthTracker = Objects.requireNonNull(healthTracker, "healthTracker");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        Objects.requireNonNull(exchange, "exchange");
        Objects.requireNonNull(chain, "chain");
        String method = exchange.getRequest().getMethod() == null
            ? ""
            : exchange.getRequest().getMethod().name();
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        LegacyRuntimeProbeCatalog.ProbeBinding binding = catalog.matchHttp(
                method,
                path,
                name -> exchange.getRequest().getHeaders().getFirst(name))
            .orElse(null);
        if (binding == null) {
            return chain.filter(exchange);
        }

        String requestId = exchange.getRequest().getId();
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        String stableRequestId = requestId;
        Instant occurredAt = clock.instant();
        return exchange.getPrincipal()
            .map(Principal::getName)
            .filter(value -> value != null && !value.isBlank())
            .defaultIfEmpty("anonymous-http-client")
            .flatMap(consumer -> recorder.recordCall(
                    binding.entrypointId(),
                    binding.probeId(),
                    consumer,
                    stableRequestId,
                    occurredAt,
                    "legacy-probe-http:" + binding.probeId() + ":" + stableRequestId))
            .timeout(RECEIPT_TIMEOUT)
            .doOnError(error -> healthTracker.recordDeliveryFailure(binding))
            .onErrorResume(error -> Mono.empty())
            .then(Mono.defer(() -> chain.filter(exchange)));
    }
}
