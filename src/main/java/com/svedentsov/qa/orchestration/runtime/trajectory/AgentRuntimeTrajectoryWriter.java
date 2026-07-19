package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Runtime Trajectory Writer, используемый в контуре сохранения траекторий agent runtime.
 */
final class AgentRuntimeTrajectoryWriter {

    private final R2dbcEntityTemplate entityTemplate;
    private final ObjectMapper objectMapper;

    AgentRuntimeTrajectoryWriter(R2dbcEntityTemplate entityTemplate, ObjectMapper objectMapper) {
        this.entityTemplate = entityTemplate;
        this.objectMapper = objectMapper;
    }

    Mono<AgentRuntimeTrajectory> write(WriteRequest request) {
        AgentRuntimeTrajectoryArtifactFactory.AgentRuntimeTrajectoryArtifacts artifacts = request.artifacts();
        Json traceJson = toTraceJson(request.redactedTrace());
        Json replayJson = toReplayFixtureJson(artifacts.replayFixture());
        Json evaluationJson = toEvalSummaryJson(artifacts.evalSummary());
        Instant createdAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        AgentRuntimeTrajectoryProvenance provenance = request.provenance() == null
                ? AgentRuntimeTrajectoryProvenance.INCOMPLETE
                : request.provenance();
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setSessionId(request.sessionId());
        trajectory.setUserMessageId(request.userMessageId());
        trajectory.setAssistantMessageId(request.assistantMessageId());
        trajectory.setTaskId(request.taskId());
        trajectory.setInteractionMode(request.interactionMode() == null ? null : request.interactionMode().name());
        trajectory.setStatus(artifacts.status());
        trajectory.setEventCount(request.redactedTrace().size());
        trajectory.setFinalEvent(artifacts.finalEvent());
        trajectory.setContainsError(artifacts.containsError());
        trajectory.setUserContentHash(artifacts.userContentHash());
        trajectory.setAssistantContentHash(artifacts.assistantContentHash());
        trajectory.setTraceJson(traceJson);
        trajectory.setReplayFixtureJson(replayJson);
        trajectory.setEvalSummaryJson(evaluationJson);
        trajectory.setExecutionProvenance(provenance.name());
        trajectory.setIntegrityStatus(provenance.productionLearningEligible() ? "VERIFIED" : "VERIFIED_NON_PRODUCTION");
        trajectory.setExcludedFromLearning(!provenance.productionLearningEligible());
        trajectory.setCreatedAt(createdAt);
        trajectory.setIntegrityHash(AgentRuntimeTrajectoryIntegrity.hash(trajectory, objectMapper));
        return entityTemplate.insert(AgentRuntimeTrajectory.class).using(trajectory);
    }

    private Json toTraceJson(List<Map<String, Object>> trace) {
        try {
            return Json.of(AgentRuntimeJsonTracePayload.writeRedacted(trace, objectMapper));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("артефакт траектории не удалось сериализовать", error);
        }
    }

    private Json toReplayFixtureJson(AgentRuntimeTrajectoryReplayFixture fixture) {
        return toTrajectoryArtifactJson(fixture == null ? Map.of() : fixture.toMap());
    }

    private Json toEvalSummaryJson(AgentRuntimeTrajectoryEvalSummary summary) {
        return toTrajectoryArtifactJson(summary == null ? Map.of() : summary.toMap());
    }

    private Json toTrajectoryArtifactJson(Map<String, Object> artifact) {
        try {
            return Json.of(objectMapper.writeValueAsString(artifact == null ? Map.of() : artifact));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("артефакт траектории не удалось сериализовать", error);
        }
    }

    /**
     * Хранит компактный набор данных Write Request, передаваемый внутри контура сохранения траекторий agent runtime.
     */
    record WriteRequest(
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            List<Map<String, Object>> redactedTrace,
            AgentRuntimeTrajectoryArtifactFactory.AgentRuntimeTrajectoryArtifacts artifacts,
            AgentRuntimeTrajectoryProvenance provenance
    ) {
    }
}
