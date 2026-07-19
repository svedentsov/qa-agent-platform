package com.svedentsov.qa.shared.security;

import org.springframework.core.annotation.Order;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Forces the deferred CSRF token to be materialized while the page is loaded so the
 * browser UI can send it back with its first data-changing request.
 */
@Component
@Order(1)
public class CsrfTokenCookieWebFilter implements WebFilter {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        Mono<CsrfToken> csrfToken = exchange.getAttributeOrDefault(
                CsrfToken.class.getName(),
                Mono.empty()
        );
        return csrfToken.then(chain.filter(exchange));
    }
}
