package com.example.ragollama.shared.web;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.util.context.Context;

import java.util.UUID;

/**
 * Реактивный веб-фильтр для добавления уникального ID к каждому HTTP-запросу.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter implements WebFilter {

    /**
     * Имя HTTP-заголовка, в котором передается ID запроса.
     */
    public static final String REQUEST_ID_HEADER = "X-Request-ID";
    /**
     * Ключ, используемый для сохранения ID запроса в MDC и контексте Reactor.
     */
    private static final String MDC_KEY = "requestId";

    /**
     * Основной метод фильтра, выполняемый для каждого запроса в реактивной цепочке.
     *
     * @param exchange Объект, инкапсулирующий HTTP-запрос и ответ.
     * @param chain    Цепочка фильтров.
     * @return {@link Mono}, сигнализирующий о завершении обработки.
     */
    @Override
    @NonNull
    public Mono<Void> filter(@NonNull ServerWebExchange exchange, @NonNull WebFilterChain chain) {
        String requestId = exchange.getRequest().getHeaders().getFirst(REQUEST_ID_HEADER);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        exchange.getResponse().getHeaders().add(REQUEST_ID_HEADER, requestId);
        // Добавляем в MDC для текущего потока (для логов до переключения)
        MDC.put(MDC_KEY, requestId);
        // И в реактивный контекст для проброса дальше
        return chain.filter(exchange)
                .contextWrite(Context.of(MDC_KEY, requestId))
                .doFinally(signal -> MDC.remove(MDC_KEY));
    }
}
