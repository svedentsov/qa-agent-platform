package com.example.ragollama.shared.web;

import com.example.ragollama.tms.agent.support.AgentMdcContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter implements WebFilter {
    public static final String REQUEST_ID_HEADER = "X-Request-ID";

    @Override
    @NonNull
    public Mono<Void> filter(@NonNull ServerWebExchange exchange, @NonNull WebFilterChain chain) {
        String traceId = exchange.getRequest().getHeaders().getFirst(REQUEST_ID_HEADER);
        if (traceId == null || traceId.isBlank()) {
            traceId = AgentMdcContext.generateTraceId();
        }
        exchange.getResponse().getHeaders().add(REQUEST_ID_HEADER, traceId);
        
        return chain.filter(exchange)
                .contextWrite(AgentMdcContext.createContext(traceId, null, null, null))
                .doFinally(signal -> AgentMdcContext.clearMdc());
    }
}
