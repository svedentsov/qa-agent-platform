package com.svedentsov.qa.shared.security;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
@RequiredArgsConstructor
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestIdentityWebFilter implements WebFilter {

    @Value("${app.security.identity.fallback-username:}")
    private String defaultUsername;

    @Value("${app.security.identity.fallback-permissions:}")
    private List<String> fallbackPermissions;

    @Override
    @NonNull
    public Mono<Void> filter(@NonNull ServerWebExchange exchange, @NonNull WebFilterChain chain) {
        RequestIdentity identity = RequestIdentity.fromHeaders(exchange.getRequest().getHeaders(), defaultUsername, fallbackPermissions);
        return chain.filter(exchange)
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }
}
