package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeModelUsageResolverTest {

    @Test
    void combinesCumulativePlannerLedgerWithDirectAgentGenerationMetrics() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "explainer",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of("resultDetails", Map.of("generation", Map.of(
                        "modelName", "llama3.1:8b",
                        "promptTokens", 50L,
                        "completionTokens", 10L,
                        "totalTokens", 60L,
                        "durationMs", 1_200L
                )))
        );
        AgentRuntimeResult result = new AgentRuntimeResult(
                "answer",
                false,
                List.of(observation),
                List.of(
                        Map.of("event", "runtime.started", "timestamp", "2026-07-18T10:00:00Z"),
                        Map.of(
                                "event", "runtime.budget",
                                "timestamp", "2026-07-18T10:00:02Z",
                                "details", Map.of("providerUsageLedger", Map.of(
                                        "known", true,
                                        "promptTokens", 100L,
                                        "completionTokens", 20L,
                                        "totalTokens", 120L
                                ))
                        ),
                        Map.of("event", "runtime.completed", "timestamp", "2026-07-18T10:00:03Z")
                ),
                AgentRuntimeStatus.COMPLETED,
                List.of()
        );

        ModelUsage usage = AgentRuntimeModelUsageResolver.resolve(request("gpt-oss:20b"), result);

        assertThat(usage).isEqualTo(new ModelUsage("llama3.1:8b", 150, 30, 180, 3_000L));
    }

    @Test
    void keepsPinnedModelWhenRuntimeStopsBeforeProviderUsageIsKnown() {
        AgentRuntimeResult result = AgentRuntimeResult.controlledAnswer(
                "stopped",
                List.of(Map.of("event", "runtime.controlled_stop"))
        );

        assertThat(AgentRuntimeModelUsageResolver.resolve(request("gpt-oss:20b"), result))
                .isEqualTo(new ModelUsage("gpt-oss:20b", null, null, null, null));
    }

    @Test
    void returnsEmptyUsageWhenNoModelOrTelemetryExists() {
        AgentRuntimeResult result = new AgentRuntimeResult(
                "answer",
                false,
                List.of(),
                List.of(),
                AgentRuntimeStatus.COMPLETED,
                List.of()
        );

        assertThat(AgentRuntimeModelUsageResolver.resolve(request(null), result))
                .isEqualTo(ModelUsage.empty());
    }

    private UniversalRequest request(String modelName) {
        return new UniversalRequest(
                "Explain",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                modelName,
                InteractionMode.AGENT
        );
    }
}
