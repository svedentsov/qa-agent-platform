package com.svedentsov.qa.shared.exception;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.metrics.MetricService;
import com.svedentsov.qa.shared.task.TaskNotFoundException;
import com.svedentsov.qa.shared.task.BusySessionException;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRejectedException;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRejectionReason;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.ServerWebExchange;
import org.slf4j.MDC;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.CancellationException;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
@Order(-2)
@Slf4j
@RequiredArgsConstructor
public class GlobalExceptionHandler implements ErrorWebExceptionHandler {

    private final MetricService metricService;
    private final ObjectMapper objectMapper;

    @Override
    @NonNull
    public Mono<Void> handle(@NonNull ServerWebExchange exchange, @NonNull Throwable ex) {
        // 1. Критическая проверка: если ответ уже ушел (например, в середине SSE стрима),
        // мы не можем изменить статус или заголовки. Просто логируем и закрываем поток.
        if (exchange.getResponse().isCommitted()) {
            if (!isClientAbortException(ex)) {
                log.warn("Ошибка возникла после начала отправки ответа (Response Committed). Невозможно отправить JSON с ошибкой. Причина: {}", ex.getMessage(), ex);
            }
            return Mono.error(ex); // Позволяем Reactor корректно закрыть соединение
        }

        ProblemDetail problemDetail = createProblemDetailForException(ex);
        AssistantErrorCode errorCode = errorCode(ex, problemDetail.getStatus());
        String stablePublicErrorCode = stablePublicErrorCode(ex);
        String diagnosticReference = "http-error-" + UUID.randomUUID();
        problemDetail.setProperty(
                "code",
                stablePublicErrorCode == null
                        ? errorCode.name()
                        : stablePublicErrorCode
        );
        problemDetail.setProperty("category", errorCode.category());
        problemDetail.setProperty("retryable", errorCode.retryable());
        problemDetail.setProperty("diagnosticReference", diagnosticReference);
        String correlationId = boundedCorrelationId(exchange);
        if (correlationId != null) {
            problemDetail.setProperty("correlationId", correlationId);
        }

        if (problemDetail.getStatus() >= 500) {
            String jsonPath = jsonMappingPath(ex);
            if (jsonPath != null) {
                MDC.put("jsonPath", jsonPath);
            }
            try {
                log.error("Произошла внутренняя ошибка сервера ({}), diagnosticReference={}:",
                        problemDetail.getTitle(), diagnosticReference, ex);
            } finally {
                if (jsonPath != null) {
                    MDC.remove("jsonPath");
                }
            }
        } else if (!isClientAbortException(ex)) {
            StackTraceElement origin = ex.getStackTrace().length == 0 ? null : ex.getStackTrace()[0];
            try (var typeContext = MDC.putCloseable("failureType", ex.getClass().getName());
                 var originContext = MDC.putCloseable("failureOrigin", origin == null ? "" :
                         origin.getClassName() + "#" + origin.getMethodName() + ":" + origin.getLineNumber());
                 var referenceContext = MDC.putCloseable("diagnosticReference", diagnosticReference)) {
                // The production encoder deliberately drops arguments and messages.
                // Emit only typed source metadata, never the exception body or inputs.
                log.warn("Ошибка обработки запроса ({}), failureType={}, failureOrigin={}, diagnosticReference={}",
                        problemDetail.getTitle(), ex.getClass().getName(), origin, diagnosticReference);
            }
        } else {
            log.info("Клиент разорвал соединение: {}", ex.getMessage());
            return Mono.empty();
        }

        metricService.incrementApiError(problemDetail.getStatus());

        exchange.getResponse().setStatusCode(HttpStatus.valueOf(problemDetail.getStatus()));
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);

        return exchange.getResponse().writeWith(Mono.fromCallable(() -> {
                    try {
                        byte[] body = objectMapper.writeValueAsBytes(problemDetail);
                        return exchange.getResponse().bufferFactory().wrap(body);
                    } catch (JsonProcessingException e) {
                        log.error("Критическая ошибка: не удалось сериализовать ProblemDetail в JSON", e);
                        return exchange.getResponse().bufferFactory().wrap("Внутренняя ошибка сервера".getBytes(StandardCharsets.UTF_8));
                    }
                })
        );
    }

    private ProblemDetail createProblemDetailForException(Throwable ex) {
        // Request decoding failures are client errors, unlike response serialization failures.
        // Do not echo Jackson's path, rejected value or source body in the public problem.
        if (ex instanceof ServerWebInputException && hasJsonProcessingCause(ex)) {
            return createProblemDetail(HttpStatus.BAD_REQUEST, "Некорректное тело запроса", "Тело запроса не соответствует контракту.");
        }
        if (hasJsonProcessingCause(ex)) {
            return createProblemDetail(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Внутренняя ошибка сервера",
                    "Произошла внутренняя ошибка сервера."
            );
        }
        if (ex instanceof WebExchangeBindException e) {
            String errors = e.getBindingResult().getFieldErrors().stream()
                    .map(error -> String.format("'%s': %s", error.getField(), error.getDefaultMessage()))
                    .collect(Collectors.joining(", "));
            return createProblemDetail(HttpStatus.BAD_REQUEST, "Некорректное тело запроса", "Ошибка валидации: " + errors);
        }
        if (ex instanceof ResponseStatusException e) {
            String reason = e.getStatusCode().is5xxServerError()
                    ? "Внутренняя ошибка сервера. Используйте diagnostic reference для обращения к журналу."
                    : firstNonBlank(e.getReason(), "Ошибка запроса.");
            return createProblemDetail(e.getStatusCode(), reason, reason);
        }
        if (ex instanceof AccessDeniedException e) {
            return createProblemDetail(HttpStatus.FORBIDDEN, "Доступ запрещен", "Недостаточно полномочий для операции.");
        }
        if (ex instanceof PromptInjectionException e) {
            return createProblemDetail(HttpStatus.UNPROCESSABLE_ENTITY, "Обнаружена инъекция промпта", "Запрос отклонён политикой безопасности.");
        }
        if (ex instanceof QuotaExceededException e) {
            return createProblemDetail(HttpStatus.TOO_MANY_REQUESTS, "Квота исчерпана", "Лимит операций исчерпан. Повторите попытку позднее.");
        }
        if (ex instanceof PayloadTooLargeException e) {
            ProblemDetail problemDetail = createProblemDetail(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Файл слишком большой",
                    "Размер файла превышает допустимый лимит."
            );
            problemDetail.setProperty("maxBytes", e.getMaxBytes());
            return problemDetail;
        }
        if (ex instanceof RetrievalException e) {
            return createProblemDetail(HttpStatus.SERVICE_UNAVAILABLE, "Ошибка сервиса извлечения", "Сервис извлечения документов временно недоступен.");
        }
        if (ex instanceof GenerationException e) {
            return createProblemDetail(HttpStatus.SERVICE_UNAVAILABLE, "Ошибка сервиса генерации", "Сервис генерации ответов временно недоступен.");
        }
        if (ex instanceof ProcessingException e) {
            return createProblemDetail(HttpStatus.BAD_GATEWAY, "Ошибка ответа ИИ-сервиса", "Ошибка при обработке ответа от нижестоящего ИИ-сервиса.");
        }
        if (ex instanceof ResourceNotFoundException e) {
            return createProblemDetail(HttpStatus.NOT_FOUND, "Ресурс не найден", "Запрошенный ресурс не найден.");
        }
        if (ex instanceof NotFoundException e) {
            return createProblemDetail(HttpStatus.NOT_FOUND, "Не найдено", "Запрошенный ресурс не найден.");
        }
        if (ex instanceof TaskNotFoundException e) {
            return createProblemDetail(HttpStatus.NOT_FOUND, "Задача не найдена", "Запрошенная задача не найдена.");
        }
        if (ex instanceof BusySessionException e) {
            return createProblemDetail(
                    HttpStatus.CONFLICT,
                    "Сессия занята",
                    "Сессия уже выполняет активную задачу. Повторите запрос после её завершения."
            );
        }
        if (ex instanceof RuntimeAdmissionRejectedException e) {
            if (e.reason() == RuntimeAdmissionRejectionReason.SESSION_BUSY
                    || e.reason() == RuntimeAdmissionRejectionReason.GLOBAL_CAPACITY_EXCEEDED
                    || e.reason() == RuntimeAdmissionRejectionReason.TENANT_CAPACITY_EXCEEDED
                    || e.reason() == RuntimeAdmissionRejectionReason.PRINCIPAL_CAPACITY_EXCEEDED
                    || e.reason() == RuntimeAdmissionRejectionReason.WORK_ALREADY_ACTIVE) {
                return createProblemDetail(
                        HttpStatus.CONFLICT,
                        "Выполнение временно занято",
                        "Для операции сейчас нет свободного места выполнения. Повторите запрос позднее."
                );
            }
            if (e.reason() == RuntimeAdmissionRejectionReason.CAPACITY_POLICY_MISMATCH) {
                return createProblemDetail(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Конфигурация выполнения рассогласована",
                        "Экземпляры сервиса используют несовместимые ограничения выполнения."
                );
            }
            return createProblemDetail(
                    HttpStatus.BAD_REQUEST,
                    "Недостаточно данных для выполнения",
                    "Запрос не содержит доверенной области выполнения."
            );
        }
        if (ex instanceof IllegalArgumentException e) {
            return createProblemDetail(HttpStatus.BAD_REQUEST, "Некорректный запрос", "Параметры запроса недопустимы.");
        }
        if (ex instanceof OptimisticLockingFailureException e) {
            return createProblemDetail(HttpStatus.CONFLICT, "Одновременное изменение", "Не удалось выполнить операцию из-за одновременного изменения данных. Пожалуйста, повторите попытку.");
        }
        if (ex instanceof IllegalStateException e) {
            return createProblemDetail(HttpStatus.BAD_REQUEST, "Недопустимый переход состояния", "Операция недопустима в текущем состоянии ресурса.");
        }
        if (ex instanceof GitOperationException e) {
            return createProblemDetail(HttpStatus.SERVICE_UNAVAILABLE, "Git-репозиторий недоступен", "Не удалось выполнить операцию с Git-репозиторием. Проверьте URL и учетные данные.");
        }
        if (ex instanceof OllamaUnavailableException e) {
            return createProblemDetail(HttpStatus.SERVICE_UNAVAILABLE, "Сервис Ollama недоступен", "Сервис Ollama недоступен. Убедитесь, что Ollama запущен и доступен по адресу localhost:11434.");
        }
        return createProblemDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Внутренняя ошибка сервера", "Произошла внутренняя ошибка сервера.");
    }

    private static String stablePublicErrorCode(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (current instanceof StablePublicErrorCode failure) {
                String code = failure.stablePublicErrorCode();
                return code == null || code.isBlank() ? null : code;
            }
            current = current.getCause();
        }
        return null;
    }

    private static String boundedCorrelationId(ServerWebExchange exchange) {
        String value = exchange.getRequest().getHeaders()
                .getFirst("X-Correlation-Id");
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        return normalized.length() <= 128 ? normalized : null;
    }

    private ProblemDetail createProblemDetail(HttpStatusCode status, String title, String detail) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
        problemDetail.setTitle(title);
        problemDetail.setProperty("timestamp", Instant.now());
        return problemDetail;
    }

    private boolean isClientAbortException(Throwable ex) {
        // A mapped HTTP/domain failure remains an error response even when its
        // cause is storage I/O. Missing reference files are not client aborts.
        if (ex instanceof JsonProcessingException
                || ex instanceof ResponseStatusException
                || ex instanceof StablePublicErrorCode) {
            return false;
        }
        if (ex instanceof CancellationException || ex instanceof IOException) {
            return true;
        }
        return ex.getCause() != null && isClientAbortException(ex.getCause());
    }

    private boolean hasJsonProcessingCause(Throwable ex) {
        if (ex instanceof JsonProcessingException) {
            return true;
        }
        return ex.getCause() != null && hasJsonProcessingCause(ex.getCause());
    }

    private String jsonMappingPath(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof JsonMappingException mappingException) {
                String path = mappingException.getPath().stream()
                        .map(reference -> reference.getFieldName() != null
                                ? reference.getFieldName()
                                : Integer.toString(reference.getIndex()))
                        .filter(segment -> segment.matches("[A-Za-z0-9_]+"))
                        .collect(Collectors.joining("."));
                return path.isBlank() || path.length() > 128 ? null : path;
            }
            current = current.getCause();
        }
        return null;
    }

    private AssistantErrorCode errorCode(Throwable error, int status) {
        if (error instanceof PayloadTooLargeException) {
            return AssistantErrorCode.PAYLOAD_TOO_LARGE;
        }
        if (error instanceof AccessDeniedException || status == 401 || status == 403) {
            return AssistantErrorCode.AUTHORIZATION;
        }
        if (error instanceof PromptInjectionException || status == 422) {
            return AssistantErrorCode.POLICY_DENIED;
        }
        if (error instanceof OptimisticLockingFailureException || status == 409) {
            return AssistantErrorCode.CONFLICT;
        }
        if (error instanceof RetrievalException || error instanceof GitOperationException
                || error instanceof OllamaUnavailableException || status == 503) {
            return AssistantErrorCode.DEPENDENCY_UNAVAILABLE;
        }
        if (error instanceof GenerationException || error instanceof ProcessingException || status == 502) {
            return AssistantErrorCode.PROVIDER_FAILURE;
        }
        if (status == 408 || status == 504) {
            return AssistantErrorCode.TIMEOUT;
        }
        if (status >= 500) {
            return AssistantErrorCode.INTERNAL_FAILURE;
        }
        return AssistantErrorCode.VALIDATION;
    }

    private String firstNonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
