package com.svedentsov.qa.orchestration.memory;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Experience Memory API Dtos, используемый в контуре памяти опыта агентов.
 */
public final class AgentExperienceMemoryApiDtos {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private AgentExperienceMemoryApiDtos() {
    }

    /**
     * Хранит компактный набор данных Record Response, передаваемый внутри контура памяти опыта агентов.
     */
    public record RecordResponse(
            UUID id,
            String type,
            String status,
            String title,
            String summary,
            String lesson,
            List<String> applicability,
            List<String> constraints,
            Map<String, Object> scope,
            Map<String, Object> evidence,
            Map<String, Object> confidence,
            List<String> tags,
            Map<String, Object> metadata,
            String tenantId,
            String projectId,
            String repository,
            String domain,
            boolean globalScope,
            double confidenceOverall,
            Instant createdAt,
            Instant updatedAt,
            Instant expiresAt
    ) {
        static RecordResponse from(AgentExperienceRecord record) {
            return new RecordResponse(
                    record.getId(),
                    record.getType(),
                    record.getStatus(),
                    record.getTitle(),
                    record.getSummary(),
                    record.getLesson(),
                    AgentExperienceJson.parseStringList(record.getApplicabilityJson(), OBJECT_MAPPER),
                    AgentExperienceJson.parseStringList(record.getConstraintsJson(), OBJECT_MAPPER),
                    AgentExperienceJson.parseObject(record.getScopeJson(), OBJECT_MAPPER),
                    AgentExperienceJson.parseObject(record.getEvidenceJson(), OBJECT_MAPPER),
                    AgentExperienceJson.parseObject(record.getConfidenceJson(), OBJECT_MAPPER),
                    AgentExperienceJson.parseStringList(record.getTagsJson(), OBJECT_MAPPER),
                    AgentExperienceJson.parseObject(record.getMetadataJson(), OBJECT_MAPPER),
                    record.getTenantId(),
                    record.getProjectId(),
                    record.getRepository(),
                    record.getDomain(),
                    record.isGlobalScope(),
                    record.getConfidenceOverall(),
                    record.getCreatedAt(),
                    record.getUpdatedAt(),
                    record.getExpiresAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Create Record Request, передаваемый внутри контура памяти опыта агентов.
     */
    public record CreateRecordRequest(
            ExperienceType type,
            ExperienceStatus status,
            String title,
            String summary,
            String lesson,
            List<String> applicability,
            List<String> constraints,
            String tenantId,
            String projectId,
            String repository,
            String domain,
            List<String> agentIds,
            List<String> runtimeModes,
            boolean globalScope,
            UUID sourceTrajectoryId,
            UUID sourceTaskId,
            UUID sourceSessionId,
            List<String> artifactRefs,
            List<String> codeRefs,
            List<String> testRefs,
            String redactedExcerpt,
            List<String> tags,
            Map<String, Object> metadata,
            Instant observedAt,
            Instant expiresAt
    ) {
        AgentExperienceCreateRequest toServiceRequest() {
            return new AgentExperienceCreateRequest(
                    type,
                    status,
                    title,
                    summary,
                    lesson,
                    applicability,
                    constraints,
                    tenantId,
                    projectId,
                    repository,
                    domain,
                    agentIds,
                    runtimeModes,
                    globalScope,
                    sourceTrajectoryId,
                    sourceTaskId,
                    sourceSessionId,
                    artifactRefs,
                    codeRefs,
                    testRefs,
                    redactedExcerpt,
                    tags,
                    metadata,
                    observedAt,
                    expiresAt
            );
        }
    }

    /**
     * Хранит компактный набор данных Review Request, передаваемый внутри контура памяти опыта агентов.
     */
    public record ReviewRequest(String actor, String reason) {
    }

    /**
     * Хранит компактный набор данных Feedback Request, передаваемый внутри контура памяти опыта агентов.
     */
    public record FeedbackRequest(UUID taskId, ExperienceFeedbackRating rating, String comment, String actor) {
    }

    /**
     * Хранит компактный набор данных Audit Event Response, передаваемый внутри контура памяти опыта агентов.
     */
    public record AuditEventResponse(UUID id, UUID recordId, String eventType, String actor, String reason, Instant createdAt) {
        static AuditEventResponse from(AgentExperienceAuditEvent event) {
            return new AuditEventResponse(
                    event.getId(),
                    event.getRecordId(),
                    event.getEventType(),
                    event.getActor(),
                    event.getReason(),
                    event.getCreatedAt()
            );
        }
    }
}
