package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRecoverableException;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.PromptInjectionException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/**
 * Produces public error payloads without copying exception messages across the trust boundary.
 */
public final class OrchestrationErrorFactory {

    private static final Pattern SAFE_DIAGNOSTIC_REFERENCE =
        Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");

    private OrchestrationErrorFactory() {
    }

    public static UniversalResponse.Error from(Throwable error) {
        return legacy(assistantFrom(error));
    }

    public static AssistantStreamEvent.Error assistantFrom(Throwable error) {
        if (find(error, PromptInjectionException.class) != null) {
            return assistantOf(
                AssistantErrorCode.POLICY_DENIED,
                "Запрос отклонён политикой безопасности."
            );
        }
        if (find(error, AccessDeniedException.class) != null) {
            return assistantOf(
                AssistantErrorCode.AUTHORIZATION,
                "Доступ к операции отозван. Войдите в систему снова."
            );
        }
        SourceResolutionException sourceFailure = find(error, SourceResolutionException.class);
        if (sourceFailure != null) {
            return assistantOf(sourceFailure.retryable()
                    ? AssistantErrorCode.DEPENDENCY_UNAVAILABLE
                    : AssistantErrorCode.INTEGRITY_FAILURE,
                sourceFailure.publicFailure().message());
        }
        if (find(error, AgentRuntimeRecoverableException.class) != null) {
            return assistantOf(AssistantErrorCode.DEPENDENCY_UNAVAILABLE,
                "Выполнение приостановлено и может быть продолжено повторно.");
        }
        Throwable root = root(error);
        if (root instanceof TimeoutException) {
            return assistantOf(AssistantErrorCode.TIMEOUT, "Время ожидания ответа истекло.");
        }
        if (root instanceof CallNotPermittedException) {
            return assistantOf(AssistantErrorCode.DEPENDENCY_UNAVAILABLE, "Сервис ИИ временно недоступен.");
        }
        if (root instanceof IllegalArgumentException) {
            return assistantOf(AssistantErrorCode.VALIDATION, "Некорректные параметры запроса.");
        }
        return assistantOf(AssistantErrorCode.INTERNAL_FAILURE, "Внутренняя ошибка помощника.");
    }

    public static UniversalResponse.Error fromSafeMessage(Throwable error, String safeMessage) {
        UniversalResponse.Error classified = from(error);
        String effective = safeMessage == null || safeMessage.isBlank() ? classified.message() : safeMessage.trim();
        return new UniversalResponse.Error(
            effective, classified.code(), classified.retryable(), classified.diagnosticReference()
        );
    }

    public static UniversalResponse.Error of(AssistantErrorCode code, String safeMessage) {
        return of(code, safeMessage, null);
    }

    public static UniversalResponse.Error of(
        AssistantErrorCode code,
        String safeMessage,
        String diagnosticReference
    ) {
        return legacy(assistantOf(code, safeMessage, diagnosticReference));
    }

    public static AssistantStreamEvent.Error assistantOf(AssistantErrorCode code, String safeMessage) {
        return assistantOf(code, safeMessage, null);
    }

    public static AssistantStreamEvent.Error assistantOf(
        AssistantErrorCode code,
        String safeMessage,
        String diagnosticReference
    ) {
        AssistantErrorCode effective = code == null ? AssistantErrorCode.INTERNAL_FAILURE : code;
        String effectiveMessage = safeMessage == null || safeMessage.isBlank()
            ? "Ошибка помощника."
            : safeMessage.trim();
        String effectiveDiagnosticReference = safeDiagnosticReference(diagnosticReference);
        return new AssistantStreamEvent.Error(
            effectiveMessage,
            effective,
            effective.retryable(),
            effectiveDiagnosticReference
        );
    }

    private static UniversalResponse.Error legacy(AssistantStreamEvent.Error error) {
        return new UniversalResponse.Error(
            error.message(), error.code(), error.retryable(), error.diagnosticReference());
    }

    private static String safeDiagnosticReference(String value) {
        String candidate = value == null ? "" : value.trim();
        return SAFE_DIAGNOSTIC_REFERENCE.matcher(candidate).matches()
            ? candidate
            : "assistant-error-" + UUID.randomUUID();
    }

    private static Throwable root(Throwable error) {
        Throwable current = error == null ? new IllegalStateException("unknown") : error;
        while (current.getCause() != null && current.getCause() != current) current = current.getCause();
        return current;
    }

    private static <T extends Throwable> T find(Throwable error, Class<T> type) {
        Throwable current = error;
        while (current != null) {
            if (type.isInstance(current)) return type.cast(current);
            if (current.getCause() == current) break;
            current = current.getCause();
        }
        return null;
    }
}
