package com.svedentsov.qa.tms.agent.api.controller;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import reactor.core.publisher.Mono;

import java.util.NoSuchElementException;

/**
 * Централизованный обработчик ошибок для агентных контроллеров.
 * Унифицирует формат ответов при ошибках.
 */
@Slf4j
@RestControllerAdvice(basePackages = "com.svedentsov.qa.tms.api.controller")
public class AgentExceptionHandler {

    /**
     * Обрабатывает ошибки отсутствия сущности.
     */
    @ExceptionHandler({NoSuchElementException.class, NotFoundException.class, ResourceNotFoundException.class})
    public Mono<ResponseEntity<AgentResult>> handleNotFound(Exception e) {
        log.warn("Entity not found: {}", e.getMessage());
        return Mono.just(ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(AgentResult.failure("not-found", e.getMessage())));
    }

    /**
     * Обрабатывает ошибки валидации аргументов.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<AgentResult>> handleIllegalArgument(IllegalArgumentException e) {
        log.warn("Invalid argument: {}", e.getMessage());
        return Mono.just(ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(AgentResult.failure("validation-error", e.getMessage())));
    }

    /**
     * Обрабатывает ошибки состояния (например, неверный статус workflow).
     */
    @ExceptionHandler(IllegalStateException.class)
    public Mono<ResponseEntity<AgentResult>> handleIllegalState(IllegalStateException e) {
        log.warn("Invalid state: {}", e.getMessage());
        return Mono.just(ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(AgentResult.failure("state-error", e.getMessage())));
    }

    /**
     * Обрабатывает все остальные ошибки.
     */
    @ExceptionHandler(Exception.class)
    public Mono<ResponseEntity<AgentResult>> handleGeneric(Exception e) {
        log.error("Unexpected error", e);
        return Mono.just(ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(AgentResult.failure("internal-error", "Internal server error: " + e.getMessage())));
    }

    /**
     * Обрабатывает ошибки выполнения агентов.
     */
    @ExceptionHandler(AgentExecutionException.class)
    public Mono<ResponseEntity<AgentResult>> handleAgentExecution(AgentExecutionException e) {
        log.error("Agent execution failed: {}", e.getMessage(), e.getCause());
        return Mono.just(ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(AgentResult.failure(e.getAgentName(), e.getMessage())));
    }

    /**
     * Исключение для ошибок выполнения агента.
     */
    public static class AgentExecutionException extends RuntimeException {
        private final String agentName;

        public AgentExecutionException(String agentName, String message) {
            super(message);
            this.agentName = agentName;
        }

        public AgentExecutionException(String agentName, String message, Throwable cause) {
            super(message, cause);
            this.agentName = agentName;
        }

        public String getAgentName() {
            return agentName;
        }
    }
}
