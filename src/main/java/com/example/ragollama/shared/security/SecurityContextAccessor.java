package com.example.ragollama.shared.security;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Абстракция для доступа к текущему контексту безопасности.
 * Позволяет легко подменить реализацию при внедрении Spring Security.
 */
@Component
public class SecurityContextAccessor {

    /**
     * Возвращает имя текущего пользователя.
     * @return Mono с именем пользователя.
     */
    public Mono<String> getCurrentUsername() {
        // В будущем: ReactiveSecurityContextHolder.getContext().map(...)
        return Mono.just("default-user");
    }

    /**
     * Возвращает список ролей текущего пользователя.
     * @return Mono со списком ролей.
     */
    public Mono<List<String>> getCurrentRoles() {
        // В будущем извлечение из Authentication
        return Mono.just(List.of("ROLE_USER", "ROLE_DEV"));
    }
}
