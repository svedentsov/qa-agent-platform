package com.svedentsov.qa.shared.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
public class SecurityContextAccessor {

    private final String defaultUsername;

    public SecurityContextAccessor(@Value("${app.security.identity.fallback-username:system}") String defaultUsername) {
        this.defaultUsername = hasText(defaultUsername) ? defaultUsername.trim() : "system";
    }

    public Mono<String> getCurrentUsername() {
        return currentIdentity()
                .map(RequestIdentity::username)
                .defaultIfEmpty(defaultUsername);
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

    private Mono<RequestIdentity> currentIdentity() {
        return Mono.deferContextual(context -> context.hasKey(RequestIdentity.CONTEXT_KEY)
                ? Mono.just(context.get(RequestIdentity.CONTEXT_KEY))
                : Mono.empty());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
