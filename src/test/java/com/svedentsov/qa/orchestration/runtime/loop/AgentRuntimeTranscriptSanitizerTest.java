package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTranscriptSanitizerTest {

    private static final String NUL = String.valueOf((char) 0);

    private final AgentRuntimeTranscriptSanitizer sanitizer = new AgentRuntimeTranscriptSanitizer();

    @Test
    void exportsTypedTranscriptRepairDetails() {
        Map<String, Object> nullObservation = AgentRuntimeTranscriptRepairDetails.nullObservation().toMap();
        Map<String, Object> traceResult = AgentRuntimeTranscriptRepairDetails
                .traceResult(true, List.of("missing_tool_call_id"), 2, 2)
                .toMap();

        assertThat(nullObservation)
                .containsEntry("transcriptRepaired", true)
                .containsEntry("repairCode", "null_observation")
                .doesNotContainKey("rawContentIncluded");

        assertThat(traceResult)
                .containsEntry("repaired", true)
                .containsEntry("repairCodes", List.of("missing_tool_call_id"))
                .containsEntry("originalObservationCount", 2)
                .containsEntry("sanitizedObservationCount", 2)
                .containsEntry("rawContentIncluded", false);
        assertThatThrownBy(() -> nullObservation.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> traceResult.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> repairCodes(traceResult).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTranscriptRepairCodesBeforeExportingDetails() {
        Map<String, Object> details = AgentRuntimeTranscriptRepairDetails.traceResult(
                true,
                List.of("missing_tool_call_id", "provider token=TOKEN_REPAIR"),
                2,
                2
        ).toMap();

        assertThat(details.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain("TOKEN_REPAIR");
    }

    @Test
    void repairsProviderVisibleObservationWithoutMutatingChatTranscript() {
        AgentRuntimeObservation brokenObservation = new AgentRuntimeObservation(
                "CALL_AGENT",
                AgentRuntimeObservation.Status.SUCCESS,
                "Child result",
                Map.of("providerToolName", "CALL_AGENT"),
                "assistant",
                "CALL_AGENT",
                "Result with " + NUL + " control",
                "Planner result with " + NUL + " control"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(),
                new AgentContext(Map.of("query", "check transcript")),
                null,
                List.of(brokenObservation),
                1
        );

        AgentRuntimeTranscriptSanitizer.SanitizationResult result = sanitizer.sanitize(state);

        assertThat(result.repaired()).isTrue();
        assertThat(result.repairCodes())
                .contains("invalid_observation_role", "missing_tool_call_id", "control_chars_removed");
        assertThat(result.traceDetails())
                .containsEntry("rawContentIncluded", false)
                .containsEntry("originalObservationCount", 1)
                .containsEntry("sanitizedObservationCount", 1);
        AgentRuntimeObservation sanitized = result.state().observations().getFirst();
        assertThat(sanitized.messageRole()).isEqualTo("tool");
        assertThat(sanitized.details())
                .containsEntry("providerToolCallId", "runtime-repaired-0")
                .containsEntry("providerToolCallIdRepaired", true)
                .containsEntry("transcriptRepaired", true);
        assertThat((String) sanitized.plannerMessageLike().get("content")).doesNotContain(NUL);
        assertThat(brokenObservation.messageRole()).isEqualTo("assistant");
        assertThat(brokenObservation.details()).doesNotContainKey("providerToolCallId");
    }

    @Test
    void leavesCleanObservationStateUntouched() {
        AgentRuntimeObservation cleanObservation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Context found.",
                Map.of("providerToolCallId", "call-1", "providerToolName", "CALL_RAG"),
                "tool",
                "CALL_RAG",
                "Context found.",
                "Context found."
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(),
                new AgentContext(Map.of()),
                null,
                List.of(cleanObservation),
                1
        );

        AgentRuntimeTranscriptSanitizer.SanitizationResult result = sanitizer.sanitize(state);

        assertThat(result.repaired()).isFalse();
        assertThat(result.state()).isSameAs(state);
        assertThat(result.repairCodes()).isEmpty();
    }

    @Test
    void marksOrphanProviderToolResultAsReplayUnsafe() {
        AgentRuntimeObservation orphanObservation = new AgentRuntimeObservation(
                "CALL_AGENT",
                AgentRuntimeObservation.Status.SUCCESS,
                "Orphan tool result",
                Map.of("providerToolCallId", "call-orphan"),
                "tool",
                "CALL_AGENT",
                "Result without provider origin",
                "Result without provider origin"
        );

        AgentRuntimeTranscriptSanitizer.SanitizationResult result = sanitizer.sanitize(new AgentRuntimeState(
                request(),
                new AgentContext(Map.of()),
                null,
                List.of(orphanObservation),
                1
        ));

        assertThat(result.repaired()).isTrue();
        assertThat(result.repairCodes()).contains("orphan_provider_tool_result");
        assertThat(result.state().observations().getFirst().details())
                .containsEntry("providerToolResultOrphaned", true)
                .containsEntry("providerToolResultReplaySafe", false)
                .containsEntry("transcriptRepaired", true);
    }

    @Test
    void marksInterruptedToolBatchTailAsReplayUnsafe() {
        AgentRuntimeObservation interruptedObservation = new AgentRuntimeObservation(
                "CALL_AGENT",
                AgentRuntimeObservation.Status.FAILURE,
                "Tool batch stopped early",
                Map.of(
                        "providerToolName", "CALL_AGENT",
                        "providerToolCallId", "call-1",
                        "toolBatchExpectedCount", 2,
                        "toolBatchObservedCount", 1
                ),
                "tool",
                "CALL_AGENT",
                "One tool result arrived",
                "One tool result arrived"
        );

        AgentRuntimeTranscriptSanitizer.SanitizationResult result = sanitizer.sanitize(new AgentRuntimeState(
                request(),
                new AgentContext(Map.of()),
                null,
                List.of(interruptedObservation),
                1
        ));

        assertThat(result.repaired()).isTrue();
        assertThat(result.repairCodes()).contains("interrupted_tool_batch_tail");
        assertThat(result.state().observations().getFirst().details())
                .containsEntry("interruptedToolBatchTail", true)
                .containsEntry("providerToolBatchCompletion", "interrupted")
                .containsEntry("providerToolBatchReplaySafe", false);
    }

    private UniversalRequest request() {
        return new UniversalRequest(
                "check transcript",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
    }

    @SuppressWarnings("unchecked")
    private List<String> repairCodes(Map<String, Object> details) {
        return (List<String>) details.get("repairCodes");
    }
}
