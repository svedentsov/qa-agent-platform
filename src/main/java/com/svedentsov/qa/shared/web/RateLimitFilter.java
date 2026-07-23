package com.svedentsov.qa.shared.web;

import com.svedentsov.qa.shared.security.RequestIdentity;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "app.rate-limiting.enabled", havingValue = "true")
@Order(2)
public class RateLimitFilter implements WebFilter {

    private final RateLimitingService rateLimitingService;

    @Override
    @NonNull
    public Mono<Void> filter(@NonNull ServerWebExchange exchange, @NonNull WebFilterChain chain) {
        return Mono.deferContextual(context -> {
            String endpoint = exchange.getRequest().getURI().getPath();
            RequestIdentity identity = context.getOrDefault(RequestIdentity.CONTEXT_KEY, null);
            Bucket bucket = rateLimitingService.resolveBucket(endpoint, subjectKey(exchange, identity));

            if (bucket == null) {
                return chain.filter(exchange);
            }

            ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
            if (probe.isConsumed()) {
                exchange.getResponse().getHeaders().add(
                        "X-Rate-Limit-Remaining",
                        String.valueOf(probe.getRemainingTokens())
                );
                return chain.filter(exchange);
            }

            long waitForRefillSeconds = Math.max(
                    1,
                    (probe.getNanosToWaitForRefill() + 999_999_999) / 1_000_000_000
            );
            exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            exchange.getResponse().getHeaders().add(
                    "X-Rate-Limit-Retry-After-Seconds",
                    String.valueOf(waitForRefillSeconds)
            );
            log.warn("Rate limit exceeded for endpoint {} and isolated subject", endpoint);
            return exchange.getResponse().setComplete();
        });
    }

    private String subjectKey(ServerWebExchange exchange, RequestIdentity identity) {
        if (identity != null && identity.trustedForWorkflow()
                && identity.userId() != null && !identity.userId().isBlank()) {
            return "user:" + identity.userId().trim();
        }
        if (exchange.getRequest().getRemoteAddress() != null
                && exchange.getRequest().getRemoteAddress().getAddress() != null) {
            return "ip:" + exchange.getRequest().getRemoteAddress().getAddress().getHostAddress();
        }
        return "anonymous";
    }
}
