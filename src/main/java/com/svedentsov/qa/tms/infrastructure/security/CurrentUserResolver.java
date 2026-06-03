package com.svedentsov.qa.tms.infrastructure.security;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.reactive.result.method.HandlerMethodArgumentResolver;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.security.Principal;
import java.util.Objects;

/**
 * Resolves {@link CurrentUser} values for handler method arguments.
 * Resolution order:
 * 1) configured header,
 * 2) authenticated principal name,
 * 3) annotation defaultValue when explicitly configured,
 * and throws 401 when required and nothing can be resolved.
 */
@Component
public class CurrentUserResolver implements HandlerMethodArgumentResolver {

    private static final String HEADER_FALLBACK = "X-User-Name";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUser.class)
                && (parameter.getParameterType().equals(String.class)
                || parameter.getParameterType().equals(Long.class)
                || parameter.getParameterType().equals(long.class));
    }

    @Override
    public Mono<Object> resolveArgument(
            MethodParameter parameter,
            BindingContext bindingContext,
            ServerWebExchange exchange) {

        CurrentUser annotation = parameter.getParameterAnnotation(CurrentUser.class);
        String configuredHeader = annotation != null && annotation.header() != null && !annotation.header().isBlank()
                ? annotation.header().trim()
                : HEADER_FALLBACK;
        String defaultValue = annotation != null ? annotation.defaultValue() : "";
        Mono<String> fromHeader = Mono.justOrEmpty(exchange.getRequest().getHeaders().getFirst(configuredHeader))
                .map(String::trim)
                .filter(value -> !value.isBlank());

        Mono<String> fromPrincipal = exchange.getPrincipal()
                .filter(Objects::nonNull)
                .cast(Principal.class)
                .map(Principal::getName)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .onErrorResume(Exception.class, ex -> Mono.empty());

        return fromHeader
                .switchIfEmpty(fromPrincipal)
                .switchIfEmpty(Mono.defer(() -> {
                    String normalizedDefault = defaultValue == null ? null : defaultValue.trim();
                    if (normalizedDefault == null || normalizedDefault.isBlank()) {
                        return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing required current user"));
                    }
                    return Mono.justOrEmpty(normalizedDefault);
                }))
                .map(value -> convertValue(value, parameter.getParameterType()))
                .cast(Object.class);
    }

    private Object convertValue(String value, Class<?> targetType) {
        if (targetType.equals(String.class)) {
            return value;
        }
        if (targetType.equals(Long.class) || targetType.equals(long.class)) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current user id must be a number");
            }
        }
        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Unsupported current user type");
    }
}
