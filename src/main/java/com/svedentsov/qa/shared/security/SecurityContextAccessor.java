package com.svedentsov.qa.shared.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
public class SecurityContextAccessor {

    private final String defaultUsername;

    public SecurityContextAccessor(@Value("${app.security.identity.fallback-username:}") String defaultUsername) {
        this.defaultUsername = hasText(defaultUsername) ? defaultUsername.trim() : null;
    }

    public Mono<String> getCurrentUsername() {
        return currentIdentity()
                .flatMap(identity -> hasText(identity.username())
                        ? Mono.just(identity.username())
                        : configuredDefaultUsername())
                .switchIfEmpty(configuredDefaultUsername());
    }

    public Mono<List<String>> getCurrentRoles() {
        return currentIdentity()
                .map(RequestIdentity::roles)
                .defaultIfEmpty(List.of());
    }

    public Mono<List<String>> getCurrentPermissions() {
        return currentIdentity()
                .map(RequestIdentity::permissions)
                .defaultIfEmpty(List.of());
    }

    public Mono<List<String>> getCurrentAuthorities() {
        return currentIdentity()
                .map(RequestIdentity::authorities)
                .defaultIfEmpty(List.of());
    }

    public Mono<String> resolveActor(String explicitActor) {
        if (hasText(explicitActor)) {
            return Mono.just(explicitActor.trim());
        }
        return getCurrentUsername();
    }

    public <T> Mono<T> runAs(String username, Mono<T> operation) {
        return resolveActor(username)
                .flatMap(actor -> operation.contextWrite(context -> context.put(
                        RequestIdentity.CONTEXT_KEY,
                        new RequestIdentity(actor, actor, List.of(), List.of())
                )));
    }

    private Mono<String> configuredDefaultUsername() {
        if (hasText(defaultUsername)) {
            return Mono.just(defaultUsername);
        }
        return Mono.error(new IllegalStateException("Требуется идентификатор текущего пользователя"));
    }

    private Mono<RequestIdentity> currentIdentity() {
        return Mono.deferContextual(context -> context.hasKey(RequestIdentity.CONTEXT_KEY)
                ? Mono.just(context.get(RequestIdentity.CONTEXT_KEY))
                : Mono.empty());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
