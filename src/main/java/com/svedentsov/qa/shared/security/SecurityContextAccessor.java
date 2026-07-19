package com.svedentsov.qa.shared.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;

@Component
public class SecurityContextAccessor {

    public SecurityContextAccessor(@Value("${app.security.identity.fallback-username:}") String ignoredFallback) {
        // The property remains constructor-compatible for one migration release but is never trusted.
    }

    public Mono<String> getCurrentUsername() {
        return currentIdentity()
                .filter(identity -> hasText(identity.username()))
                .map(RequestIdentity::username)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Authenticated current user is required"
                )));
    }

    public Mono<String> getCurrentUserId() {
        return currentIdentity()
                .filter(RequestIdentity::trustedForWorkflow)
                .filter(identity -> hasText(identity.userId()))
                .map(RequestIdentity::userId)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Authenticated current user id is required"
                )));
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

    public Mono<List<String>> getCurrentTrustedAuthorities() {
        return getCurrentTrustedIdentity()
                .filter(RequestIdentity::trustedForWorkflow)
                .map(RequestIdentity::authorities)
                .defaultIfEmpty(List.of());
    }

    public Mono<RequestIdentity> getCurrentTrustedIdentity() {
        return currentIdentity().filter(RequestIdentity::trustedForWorkflow);
    }

    public Mono<String> resolveActor(String explicitActor) {
        return getCurrentUserId();
    }

    public <T> Mono<T> runAs(ServiceIdentity serviceIdentity, Mono<T> operation) {
        List<String> normalizedAuthorities = normalizeAuthorities(serviceIdentity.authorities());
        List<String> roles = normalizedAuthorities.stream()
                .filter(this::isRoleAuthority)
                .toList();
        List<String> permissions = normalizedAuthorities.stream()
                .filter(authority -> !isRoleAuthority(authority))
                .toList();
        RequestIdentity identity = new RequestIdentity(
                serviceIdentity.name(), serviceIdentity.subjectId(), roles, permissions,
                List.of(), List.of(), RequestIdentity.TrustLevel.SERVER_INTERNAL
        );
        return runAs(identity, operation);
    }

    public <T> Mono<T> runAs(RequestIdentity trustedIdentity, Mono<T> operation) {
        if (trustedIdentity == null || !trustedIdentity.trustedForWorkflow()) {
            return Mono.error(new IllegalArgumentException("A trusted typed identity is required"));
        }
        return operation.contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, trustedIdentity));
    }

    private Mono<RequestIdentity> currentIdentity() {
        return Mono.deferContextual(context -> context.hasKey(RequestIdentity.CONTEXT_KEY)
                ? Mono.just(context.get(RequestIdentity.CONTEXT_KEY))
                : Mono.empty());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private List<String> normalizeAuthorities(List<String> authorities) {
        if (authorities == null || authorities.isEmpty()) {
            return List.of();
        }
        return authorities.stream()
                .filter(this::hasText)
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    private boolean isRoleAuthority(String authority) {
        return authority != null && authority.startsWith("ROLE_");
    }
}
