package com.svedentsov.qa.tms.agent.api.controller;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.projects.application.ProjectInUseException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;

import java.util.NoSuchElementException;
import java.util.Map;
import java.util.Optional;

/**
 * Global exception handler for API layer.
 */
@Slf4j
@RestControllerAdvice(basePackages = "com.svedentsov.qa.tms.api.controller")
public class AgentExceptionHandler {

    private static final String PROJECT_IN_USE_CODE = "PROJECT_IN_USE";
    private static final String PROJECT_IN_USE_MESSAGE = "Проект используется и не может быть удалён";

    /**
     * Not found mapping.
     */
    @ExceptionHandler({NoSuchElementException.class, NotFoundException.class, ResourceNotFoundException.class})
    public Mono<ResponseEntity<AgentResult>> handleNotFound(Exception e) {
        log.warn("Entity not found: {}", e.getMessage());
        return Mono.just(ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(AgentResult.failure("not-found", e.getMessage())));
    }

    /**
     * Mapping for project deletion blocked by dependent data.
     */
    @ExceptionHandler(ProjectInUseException.class)
    public Mono<ResponseEntity<AgentResult>> handleProjectInUse(ProjectInUseException e) {
        log.warn("Project deletion blocked by dependencies: {}", e.blockers());
        return Mono.just(ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(new AgentResult(
                        PROJECT_IN_USE_CODE,
                        AgentResult.Status.FAILURE,
                        PROJECT_IN_USE_MESSAGE,
                        Map.of(
                                "code", PROJECT_IN_USE_CODE,
                                "blockers", e.blockers()))));
    }

    /**
     * Invalid input mapping.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<AgentResult>> handleIllegalArgument(IllegalArgumentException e) {
        log.warn("Invalid argument: {}", e.getMessage());
        return Mono.just(ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(AgentResult.failure("validation-error", e.getMessage())));
    }

    /**
     * Validation mapping for binding errors.
     */
    @ExceptionHandler(BindException.class)
    public Mono<ResponseEntity<AgentResult>> handleBindException(BindException e) {
        String summary = e.getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("Validation error");
        log.warn("Validation error: {}", summary);
        return Mono.just(ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(AgentResult.failure("validation-error", summary)));
    }

    /**
     * Validation mapping for type mismatch.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public Mono<ResponseEntity<AgentResult>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        String parameterName = Optional.ofNullable(e.getName()).orElse("parameter");
        String expectedType = Optional.ofNullable(e.getRequiredType())
                .map(Class::getSimpleName)
                .orElse("value");
        String providedValue = Optional.ofNullable(e.getValue())
                .map(Object::toString)
                .orElse("<empty>");
        log.warn("Type mismatch for {}: {}", parameterName, e.getMessage());
        return Mono.just(ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(AgentResult.failure("validation-error",
                        "Invalid value '" + providedValue + "' for parameter '" + parameterName + "'. Expected " + expectedType + ".")));
    }

    /**
     * Validation mapping for request payload issues.
     */
    @ExceptionHandler(ServerWebInputException.class)
    public Mono<ResponseEntity<AgentResult>> handleServerWebInput(ServerWebInputException e) {
        String summary = e.getReason() != null
                ? "Invalid request input: " + e.getReason()
                : "Invalid request input";
        log.warn("Invalid request input: {}", summary);
        return Mono.just(ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(AgentResult.failure("validation-error", summary)));
    }

    /**
     * Generic mapping for invalid state.
     */
    @ExceptionHandler(IllegalStateException.class)
    public Mono<ResponseEntity<AgentResult>> handleIllegalState(IllegalStateException e) {
        log.warn("Invalid state: {}", e.getMessage());
        return Mono.just(ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(AgentResult.failure("state-error", e.getMessage())));
    }

    /**
     * Generic mapping for unexpected exceptions.
     */
    @ExceptionHandler(Exception.class)
    public Mono<ResponseEntity<AgentResult>> handleGeneric(Exception e) {
        log.error("Unexpected error", e);
        return Mono.just(ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(AgentResult.failure("internal-error", "Internal server error: " + e.getMessage())));
    }

    /**
     * Mapping for runtime exceptions from agent execution.
     */
    @ExceptionHandler(AgentExecutionException.class)
    public Mono<ResponseEntity<AgentResult>> handleAgentExecution(AgentExecutionException e) {
        log.error("Agent execution failed: {}", e.getMessage(), e.getCause());
        return Mono.just(ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(AgentResult.failure(e.getAgentName(), e.getMessage())));
    }

    /**
     * Exception for agent execution failures.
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
