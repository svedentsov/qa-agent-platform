package com.svedentsov.qa.orchestration.conversation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantPayloadTest {

    @Test
    void assistantContentMustBeNonBlank() {
        assertThatThrownBy(() -> AssistantPayload.of(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("content");
        assertThatThrownBy(() -> AssistantPayload.of(" \n\t"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("content");
    }

    @Test
    void payloadPreservesContentAndDefaultsOptionalUsageAndTrace() {
        AssistantPayload payload = new AssistantPayload("  answer  ", null, null, null);

        assertThat(payload.content()).isEqualTo("  answer  ");
        assertThat(payload.modelUsage()).isEqualTo(ModelUsage.empty());
        assertThat(payload.workflowTrace()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void payloadDeeplySnapshotsWorkflowTrace() {
        List<Object> steps = new ArrayList<>(List.of("retrieve"));
        Map<String, Object> details = new HashMap<>();
        details.put("steps", steps);
        int[] attempts = new int[]{1, 2};
        details.put("attempts", attempts);
        Map<String, Object> event = new HashMap<>();
        event.put("details", details);
        List<Map<String, Object>> trace = new ArrayList<>(List.of(event));

        AssistantPayload payload = new AssistantPayload(
                "answer",
                "prompt",
                ModelUsage.empty(),
                trace
        );
        steps.add("mutated");
        attempts[0] = 99;
        details.put("late", true);
        event.put("type", "mutated");
        trace.clear();

        assertThat(payload.workflowTrace()).hasSize(1);
        Map<String, Object> savedDetails = (Map<String, Object>) payload.workflowTrace()
                .getFirst()
                .get("details");
        assertThat((List<Object>) savedDetails.get("steps")).containsExactly("retrieve");
        assertThat((List<Object>) savedDetails.get("attempts")).containsExactly(1, 2);
        assertThat(savedDetails).doesNotContainKey("late");
        assertThat(payload.workflowTrace().getFirst()).doesNotContainKey("type");
        assertThatThrownBy(() -> savedDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<Object>) savedDetails.get("steps")).add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void modelUsageRejectsEveryNegativeCounterAndDuration() {
        assertInvalidUsage(new ModelUsageFactory() {
            @Override
            public ModelUsage create() {
                return new ModelUsage("model", -1, 1, 1, 1L);
            }
        }, "inputTokens");
        assertInvalidUsage(() -> new ModelUsage("model", 1, -1, 1, 1L), "outputTokens");
        assertInvalidUsage(() -> new ModelUsage("model", 1, 1, -1, 1L), "totalTokens");
        assertInvalidUsage(() -> new ModelUsage("model", 1, 1, 1, -1L), "durationMs");
    }

    @Test
    void modelUsageAllowsUnknownAndZeroValues() {
        ModelUsage empty = new ModelUsage("  ", null, null, null, null);
        ModelUsage zero = new ModelUsage("gpt", 0, 0, 0, 0L);

        assertThat(empty).isEqualTo(ModelUsage.empty());
        assertThat(zero.modelName()).isEqualTo("gpt");
        assertThat(zero.inputTokens()).isZero();
        assertThat(zero.durationMs()).isZero();
    }

    private void assertInvalidUsage(ModelUsageFactory factory, String field) {
        assertThatThrownBy(factory::create)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(field);
    }

    private interface ModelUsageFactory {
        ModelUsage create();
    }
}
