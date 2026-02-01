package com.example.ragollama.shared.security;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
public class SecurityContextAccessor {

    public Mono<String> getCurrentUsername() {
        return Mono.just("default-user");
    }

    public Mono<List<String>> getCurrentRoles() {
        return Mono.just(List.of("ROLE_USER", "ROLE_DEV"));
    }
}
