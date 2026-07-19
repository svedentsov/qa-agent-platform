package com.svedentsov.qa.shared.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.regex.Pattern;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter implements WebFilter {
    public static final String REQUEST_ID_HEADER = "X-Request-ID";
    public static final String REACTOR_CONTEXT_KEY = RequestIdFilter.class.getName() + ".requestId";
    private static final Pattern SAFE_REQUEST_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,99}");

    @Override
    @NonNull
    public Mono<Void> filter(@NonNull ServerWebExchange exchange, @NonNull WebFilterChain chain) {
        String requestId = exchange.getRequest().getHeaders().getFirst(REQUEST_ID_HEADER);
        if (requestId == null || !SAFE_REQUEST_ID.matcher(requestId).matches()) {
            requestId = UUID.randomUUID().toString();
        }
        exchange.getResponse().getHeaders().set(REQUEST_ID_HEADER, requestId);

        String authoritativeRequestId = requestId;
        ServerWebExchange authoritativeExchange = exchange.mutate()
                .request(request -> request.headers(headers ->
                        headers.set(REQUEST_ID_HEADER, authoritativeRequestId)))
                .build();

        return chain.filter(authoritativeExchange)
                .contextWrite(context -> context.put(REACTOR_CONTEXT_KEY, authoritativeRequestId));
    }
}
