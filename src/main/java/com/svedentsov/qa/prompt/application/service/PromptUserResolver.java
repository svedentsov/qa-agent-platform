package com.svedentsov.qa.prompt.application.service;

import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class PromptUserResolver {

    private final SecurityContextAccessor securityContext;
    private final String anonymousUserId;

    public PromptUserResolver(
            SecurityContextAccessor securityContext,
            @Value("${app.prompt.anonymous-user-id:anonymous_user}") String anonymousUserId) {
        this.securityContext = securityContext;
        this.anonymousUserId = hasText(anonymousUserId) ? anonymousUserId.trim() : "anonymous_user";
    }

    public Mono<String> resolve() {
        return securityContext.getCurrentUsername()
                .onErrorResume(IllegalStateException.class, ignored -> Mono.just(anonymousUserId));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
