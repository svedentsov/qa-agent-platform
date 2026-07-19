package com.svedentsov.qa.orchestration.stream;

import com.svedentsov.qa.assistant.contract.AssistantError;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantFailureDiagnosticCaptureTest {

    @Test
    void capturesBoundedTechnicalCauseWithoutReadingPromptOrKeepingSecrets() {
        IllegalStateException root = new IllegalStateException("token=TOKEN-private-value");
        root.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("com.svedentsov.qa.chat.ChatService", "send", "ChatService.java", 77)
        });
        RuntimeException failure = new RuntimeException("password=super-secret", root);
        failure.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("reactor.core.publisher.Mono", "subscribe", "Mono.java", 10),
                new StackTraceElement("com.svedentsov.qa.orchestration.OrchestrationService", "process", "OrchestrationService.java", 88)
        });
        AssistantTurnRequest request = request("PROMPT_MUST_NEVER_BE_CAPTURED");
        AssistantStreamEvent.Error publicError = new AssistantStreamEvent.Error(
                "Внутренняя ошибка помощника.",
                AssistantErrorCode.INTERNAL_FAILURE,
                false,
                "assistant-stream-test"
        );

        Map<String, Object> captured = AssistantFailureDiagnosticCapture.captured(
                failure, request, publicError
        );

        assertThat(captured)
                .containsEntry("diagnosticAvailable", true)
                .containsEntry("captureStatus", "CAPTURED")
                .containsEntry("interactionMode", "CHAT")
                .containsEntry("failureType", RuntimeException.class.getName())
                .containsEntry("rootCauseType", IllegalStateException.class.getName())
                .containsEntry("failureOrigin", "com.svedentsov.qa.chat.ChatService.send(ChatService.java:77)");
        assertThat(String.valueOf(captured))
                .doesNotContain("PROMPT_MUST_NEVER_BE_CAPTURED", "super-secret", "private-value")
                .contains("[скрыто]");
    }

    @Test
    void marksSourceFailuresWithoutThrowableAsUnavailable() {
        Map<String, Object> captured = AssistantFailureDiagnosticCapture.unavailable(
                new AssistantError(
                        AssistantErrorCode.INTEGRITY_FAILURE,
                        "Assistant stream ended without a terminal outcome.",
                        "assistant-stream-test"
                ),
                AssistantInteractionMode.AGENT,
                "STREAM_ENDED_WITHOUT_TERMINAL"
        );

        assertThat(captured)
                .containsEntry("diagnosticAvailable", false)
                .containsEntry("captureStatus", "STREAM_ENDED_WITHOUT_TERMINAL")
                .containsEntry("interactionMode", "AGENT")
                .doesNotContainKeys("failureType", "stackFrames", "causeChain");
    }

    private AssistantTurnRequest request(String query) {
        return new AssistantTurnRequest(
                query,
                UUID.fromString("00000000-0000-4000-8000-000000000001"),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                AssistantInteractionMode.CHAT,
                UUID.fromString("00000000-0000-4000-8000-000000000002")
        );
    }
}
