package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.shared.exception.PromptInjectionException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationErrorFactoryTest {

    @Test
    void throwableMessageNeverCrossesPublicStreamBoundary() {
        var error = OrchestrationErrorFactory.from(new RuntimeException(
                "password=hunter2 jdbc:postgresql://private-host/internal"
        ));

        assertThat(error.code()).isEqualTo(AssistantErrorCode.INTERNAL_FAILURE);
        assertThat(error.retryable()).isFalse();
        assertThat(error.message()).doesNotContain("hunter2", "private-host", "jdbc");
        assertThat(error.diagnosticReference()).startsWith("assistant-error-");
    }

    @Test
    void timeoutHasStableRetryableClassification() {
        var error = OrchestrationErrorFactory.from(new TimeoutException("provider raw timeout details"));
        assertThat(error.code()).isEqualTo(AssistantErrorCode.TIMEOUT);
        assertThat(error.retryable()).isTrue();
        assertThat(error.message()).doesNotContain("provider raw");
    }

    @Test
    void promptInjectionHasStableNonRetryablePolicyClassification() {
        var error = OrchestrationErrorFactory.from(new RuntimeException(
                "wrapper",
                new PromptInjectionException(
                        "raw model reasoning with internal policy details",
                        "offending prompt text"
                )
        ));

        assertThat(error.code()).isEqualTo(AssistantErrorCode.POLICY_DENIED);
        assertThat(error.retryable()).isFalse();
        assertThat(error.message())
                .isEqualTo("Запрос отклонён политикой безопасности.")
                .doesNotContain("raw model reasoning", "offending prompt");
        assertThat(error.diagnosticReference()).startsWith("assistant-error-");
    }

    @Test
    void staleBackgroundAuthorizationHasStableNonRetryableAuthorizationClassification() {
        var error = OrchestrationErrorFactory.from(new RuntimeException(
                "wrapper containing internal orchestration details",
                new StaleBackgroundAuthorizationException()
        ));

        assertThat(error.code()).isEqualTo(AssistantErrorCode.AUTHORIZATION);
        assertThat(error.retryable()).isFalse();
        assertThat(error.message())
                .isEqualTo("Доступ к операции отозван. Войдите в систему снова.")
                .doesNotContain("internal orchestration", "resource scope");
        assertThat(error.diagnosticReference()).startsWith("assistant-error-");
    }

    @Test
    void explicitFactoryPreservesSafeContractFieldsAndReplacesUnsafeDiagnosticReference() {
        var preserved = OrchestrationErrorFactory.of(
                AssistantErrorCode.DEPENDENCY_UNAVAILABLE,
                "Сервис временно недоступен.",
                "assistant-error-upstream-42"
        );
        var sanitized = OrchestrationErrorFactory.of(
                AssistantErrorCode.INTERNAL_FAILURE,
                "Внутренняя ошибка.",
                "raw secret\nstack trace"
        );

        assertThat(preserved.code()).isEqualTo(AssistantErrorCode.DEPENDENCY_UNAVAILABLE);
        assertThat(preserved.retryable()).isTrue();
        assertThat(preserved.diagnosticReference()).isEqualTo("assistant-error-upstream-42");
        assertThat(sanitized.diagnosticReference())
                .startsWith("assistant-error-")
                .doesNotContain("secret", "stack");
    }
}
