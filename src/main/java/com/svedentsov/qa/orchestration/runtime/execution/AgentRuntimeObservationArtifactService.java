package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Переводит слишком большие наблюдения агентской среды в форму, подкрепленную артефактом.
 *
 * <p>Движок выполнения не должен знать детали лимитов, предпросмотра и метаданных артефактов: его
 * ответственность - маршрутизация решения и middleware. Этот сервис сохраняет прежний внешний
 * контракт трассы/UI, но держит бюджет вывода и запись артефакта в отдельной границе.</p>
 */
final class AgentRuntimeObservationArtifactService {

    static final int MAX_INLINE_OBSERVATION_CHARS = 4_000;
    static final int MAX_AGGREGATE_OBSERVATION_CHARS = 12_000;
    static final int MAX_ARTIFACT_PREVIEW_CHARS = 1_200;

    private final AgentRuntimeArtifactStore artifactStore;

    AgentRuntimeObservationArtifactService(AgentRuntimeArtifactStore artifactStore) {
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
    }

    AgentRuntimeObservation withArtifactBackedOutput(AgentRuntimeObservation observation, AgentRuntimeState state) {
        if (observation == null) {
            return null;
        }
        String largest = largestOutput(observation);
        int previousOutputChars = aggregateObservationOutputChars(state);
        int aggregateAfter = previousOutputChars + largest.length();
        boolean singleObservationTooLarge = largest.length() > MAX_INLINE_OBSERVATION_CHARS;
        boolean aggregateBudgetExceeded = aggregateAfter > MAX_AGGREGATE_OBSERVATION_CHARS;
        if (!singleObservationTooLarge && !aggregateBudgetExceeded) {
            return observation;
        }
        String artifactReason = singleObservationTooLarge ? "single_observation_limit" : "aggregate_turn_output_budget";
        String preview = abbreviate(largest, MAX_ARTIFACT_PREVIEW_CHARS);
        Map<String, Object> artifactMetadata = new LinkedHashMap<>(AgentRuntimeArtifactMetadataDetails
                .from(observation, artifactReason, previousOutputChars, aggregateAfter)
                .toMap());
        addScopeMetadata(artifactMetadata, state);
        AgentRuntimeArtifact artifact = artifactStore.store(
                "runtime-observation",
                largest,
                preview,
                artifactMetadata
        );
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.putAll(AgentRuntimeArtifactTraceDetails.from(
                artifact,
                artifactReason,
                MAX_AGGREGATE_OBSERVATION_CHARS,
                previousOutputChars,
                aggregateAfter
        ).toMap());
        String artifactSummary = "Большой результат сохранен как артефакт с идентификатором " + artifact.artifactId()
                + "; полный сырой текст не включен в трассу.";
        String artifactMessage = preview + "\n\n[Полный результат сохранен как артефакт с идентификатором " + artifact.artifactId() + "]";
        return new AgentRuntimeObservation(
                observation.capabilityName(),
                observation.status(),
                artifactSummary,
                details,
                observation.messageRole(),
                observation.messageName(),
                artifactMessage,
                artifactMessage
        );
    }

    private void addScopeMetadata(Map<String, Object> metadata, AgentRuntimeState state) {
        if (state == null) {
            return;
        }
        if (state.request() != null && state.request().sessionId() != null) {
            metadata.put("sessionId", state.request().sessionId().toString());
        }
        Map<String, Object> payload = state.context() == null ? Map.of() : state.context().payload();
        putIfPresent(metadata, "tenantId", payload.get("tenantId"));
        putIfPresent(metadata, "projectId", payload.get("projectId"));
        putIfPresent(metadata, "taskId", payload.get("taskId"));
        metadata.put("retentionClass", "RUNTIME_OBSERVATION_30D");
        metadata.put("redactionClassification", "REDACTED_PREVIEW_RAW_PAYLOAD_RESTRICTED");
    }

    private void putIfPresent(Map<String, Object> metadata, String key, Object value) {
        if (value != null && !String.valueOf(value).isBlank()) {
            metadata.put(key, AgentRuntimeRedactor.redactText(String.valueOf(value)));
        }
    }

    private String largestOutput(AgentRuntimeObservation observation) {
        String plannerContent = nullToEmpty(observation.plannerMessageContent());
        String messageContent = nullToEmpty(observation.messageContent());
        return plannerContent.length() >= messageContent.length() ? plannerContent : messageContent;
    }

    private int aggregateObservationOutputChars(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return 0;
        }
        int total = 0;
        for (AgentRuntimeObservation observation : state.observations()) {
            if (observation != null) {
                total += largestOutput(observation).length();
            }
        }
        return total;
    }

    private String abbreviate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() <= maxLength) {
            return trimmed;
        }
        return trimmed.substring(0, Math.max(0, maxLength)) + "...";
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
