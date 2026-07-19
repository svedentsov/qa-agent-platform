package com.svedentsov.qa.assistant.contract;

import java.util.Map;
import java.util.UUID;
import java.util.List;

public sealed interface AssistantEventPayload {
    record RunStarted(UUID runId) implements AssistantEventPayload { }
    record Progress(String stage, String message) implements AssistantEventPayload { }
    record Content(String text) implements AssistantEventPayload { }
    record Sources(List<AssistantSourceCitation> sources, List<AssistantQueryStep> querySteps, String finalPrompt)
            implements AssistantEventPayload {
        public Sources {
            sources = sources == null ? List.of() : List.copyOf(sources);
            querySteps = querySteps == null ? List.of() : List.copyOf(querySteps);
        }
    }
    record Code(String generatedCode, String language, String finalPrompt) implements AssistantEventPayload { }
    record Statistics(String model, Integer totalTokens, Long durationMs, Double tokensPerSecond,
                      boolean tokenMetricsApplicable) implements AssistantEventPayload { }
    record Trace(String event, String title, String message, Map<String, Object> details) implements AssistantEventPayload {
        public Trace {
            details = details == null ? Map.of() : Map.copyOf(details);
        }
    }
    record Artifact(AssistantArtifactSummary artifact) implements AssistantEventPayload { }
    record Completed(String message, AssistantTurnOutcome outcome) implements AssistantEventPayload { }
    record Failed(AssistantError error, AssistantTurnOutcome outcome) implements AssistantEventPayload { }
    record LegacyData(String kind, Map<String, Object> data) implements AssistantEventPayload {
        public LegacyData {
            data = data == null ? Map.of() : Map.copyOf(data);
        }
    }
}
