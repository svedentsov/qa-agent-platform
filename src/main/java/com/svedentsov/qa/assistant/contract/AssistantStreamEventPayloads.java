package com.svedentsov.qa.assistant.contract;

import java.util.Map;

/** Canonical projection from the public stream contract to the durable event payload contract. */
public final class AssistantStreamEventPayloads {

    private AssistantStreamEventPayloads() {
    }

    public static AssistantEventPayload from(AssistantStreamEvent event) {
        if (event == null) {
            return new AssistantEventPayload.Failed(
                    new AssistantError(
                            AssistantErrorCode.INTERNAL_FAILURE,
                            "Assistant returned no event.",
                            ""),
                    AssistantTurnOutcome.PARTIAL
            );
        }
        return switch (event) {
            case AssistantStreamEvent.TaskStarted value ->
                    new AssistantEventPayload.RunStarted(value.taskId());
            case AssistantStreamEvent.StatusUpdate value ->
                    new AssistantEventPayload.Progress("status", value.text());
            case AssistantStreamEvent.ThinkingThought value ->
                    new AssistantEventPayload.Progress(value.stepName(), value.status().name());
            case AssistantStreamEvent.Content value ->
                    new AssistantEventPayload.Content(value.text());
            case AssistantStreamEvent.Sources value ->
                    new AssistantEventPayload.Sources(
                            value.sources(), value.queryFormationHistory(), safe(value.finalPrompt()));
            case AssistantStreamEvent.WorkflowTrace value ->
                    new AssistantEventPayload.Trace(
                            value.event(), value.title(), value.message(), value.details());
            case AssistantStreamEvent.Code value ->
                    new AssistantEventPayload.Code(
                            safe(value.generatedCode()), safe(value.language()), safe(value.finalPrompt()));
            case AssistantStreamEvent.BugAnalysis value ->
                    new AssistantEventPayload.LegacyData(
                            "bugAnalysis", Map.of("present", value.analysis() != null));
            case AssistantStreamEvent.Done value ->
                    new AssistantEventPayload.Completed(
                            value.message(), value.runtimeStatus() == null
                                    ? AssistantTurnOutcome.SUCCEEDED
                                    : outcome(value.runtimeStatus()));
            case AssistantStreamEvent.Error value ->
                    new AssistantEventPayload.Failed(
                            new AssistantError(
                                    value.code(), value.message(), value.diagnosticReference()),
                            AssistantTurnOutcome.FAILED);
            case AssistantStreamEvent.Statistics value ->
                    new AssistantEventPayload.Statistics(
                            value.model(), value.totalTokens(), value.durationMs(),
                            value.tokensPerSecond(), value.tokenMetricsApplicable());
        };
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static AssistantTurnOutcome outcome(AssistantRuntimeStatus status) {
        return switch (status) {
            case COMPLETED -> AssistantTurnOutcome.SUCCEEDED;
            case PENDING_APPROVAL -> AssistantTurnOutcome.PENDING_APPROVAL;
            case CONTROLLED_STOP -> AssistantTurnOutcome.CONTROLLED_STOP;
            case PROVIDER_ERROR -> AssistantTurnOutcome.PROVIDER_ERROR;
            case BUDGET_EXHAUSTED -> AssistantTurnOutcome.BUDGET_EXHAUSTED;
            case TIMEOUT -> AssistantTurnOutcome.TIMED_OUT;
            case CANCELLED -> AssistantTurnOutcome.CANCELLED;
            case INCOMPLETE -> AssistantTurnOutcome.PARTIAL;
            case FAILED -> AssistantTurnOutcome.FAILED;
        };
    }
}
