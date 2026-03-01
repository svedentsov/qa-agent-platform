package com.example.ragollama.tms.api.resolver;

import com.example.ragollama.tms.api.annotation.CurrentUser;
import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.reactive.result.method.HandlerMethodArgumentResolver;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Резолвер для аннотации {@link CurrentUser}.
 * Извлекает имя пользователя из заголовка X-User-Name.
 */
@Component
public class CurrentUserResolver implements HandlerMethodArgumentResolver {

    private static final String USER_HEADER = "X-User-Name";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUser.class) 
                && parameter.getParameterType().equals(String.class);
    }

    @Override
    public Mono<Object> resolveArgument(
            MethodParameter parameter,
            BindingContext bindingContext,
            ServerWebExchange exchange) {
        
        CurrentUser annotation = parameter.getParameterAnnotation(CurrentUser.class);
        String defaultValue = annotation != null ? annotation.defaultValue() : "system";
        
        String userName = exchange.getRequest().getHeaders().getFirst(USER_HEADER);
        if (userName == null || userName.isBlank()) {
            userName = defaultValue;
        }
        
        return Mono.just(userName);
    }
}