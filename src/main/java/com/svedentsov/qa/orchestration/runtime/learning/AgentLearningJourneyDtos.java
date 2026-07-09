package com.svedentsov.qa.orchestration.runtime.learning;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Learning Journey Dtos, используемый в контуре обучения agent runtime.
 */
public final class AgentLearningJourneyDtos {

    private AgentLearningJourneyDtos() {
    }

    /**
     * Хранит компактный набор данных Event Page, передаваемый внутри контура обучения agent runtime.
     */
    public record EventPage(
            List<JourneyItem> items,
            String nextCursor
    ) {
        public EventPage {
            items = List.copyOf(items == null ? List.of() : items);
        }
    }

    /**
     * Хранит компактный набор данных Diagnostics, передаваемый внутри контура обучения agent runtime.
     */
    public record Diagnostics(
            long totalEvents,
            long activeArtifacts,
            long runtimeUsageEvents,
            long warningEvents,
            Instant generatedAt,
            Map<String, Long> eventsByType,
            Map<String, Long> artifactsByType,
            List<String> alerts
    ) {
        public Diagnostics {
            eventsByType = Map.copyOf(eventsByType == null ? Map.of() : eventsByType);
            artifactsByType = Map.copyOf(artifactsByType == null ? Map.of() : artifactsByType);
            alerts = List.copyOf(alerts == null ? List.of() : alerts);
        }
    }

    /**
     * Хранит компактный набор данных Journey Item, передаваемый внутри контура обучения agent runtime.
     */
    public record JourneyItem(
            String id,
            String eventType,
            Instant eventTime,
            String runtimeModeId,
            String runtimeModeFingerprint,
            String tenantId,
            UUID projectId,
            String workspaceId,
            String sourceAgent,
            UUID sourceTrajectoryId,
            UUID candidateId,
            UUID evaluationRunId,
            String artifactType,
            String artifactRef,
            String artifactStatus,
            String targetRef,
            String gateVerdict,
            String actor,
            String reason,
            String summary,
            List<String> evidenceRefs,
            List<String> warnings,
            List<String> actions
    ) {
        public JourneyItem {
            evidenceRefs = List.copyOf(evidenceRefs == null ? List.of() : evidenceRefs);
            warnings = List.copyOf(warnings == null ? List.of() : warnings);
            actions = List.copyOf(actions == null ? List.of() : actions);
        }
    }

    /**
     * Хранит компактный набор данных Artifact Details, передаваемый внутри контура обучения agent runtime.
     */
    public record ArtifactDetails(
            String artifactRef,
            String artifactType,
            String status,
            String runtimeModeId,
            List<String> allowedRuntimeModes,
            Map<String, Object> scope,
            ArtifactSource source,
            ArtifactPreview preview,
            DiffAvailability diff,
            Usage usage,
            Rollback rollback,
            List<String> warnings,
            List<String> explanation,
            List<JourneyItem> events
    ) {
        public ArtifactDetails {
            allowedRuntimeModes = List.copyOf(allowedRuntimeModes == null ? List.of() : allowedRuntimeModes);
            scope = Map.copyOf(scope == null ? Map.of() : scope);
            warnings = List.copyOf(warnings == null ? List.of() : warnings);
            explanation = List.copyOf(explanation == null ? List.of() : explanation);
            events = List.copyOf(events == null ? List.of() : events);
        }
    }

    /**
     * Хранит компактный набор данных Artifact Source, передаваемый внутри контура обучения agent runtime.
     */
    public record ArtifactSource(
            UUID trajectoryId,
            UUID candidateId,
            UUID evaluationRunId
    ) {
    }

    /**
     * Хранит компактный набор данных Artifact Preview, передаваемый внутри контура обучения agent runtime.
     */
    public record ArtifactPreview(
            boolean redacted,
            String content,
            Map<String, Object> metadata
    ) {
        public ArtifactPreview {
            metadata = Map.copyOf(metadata == null ? Map.of() : metadata);
        }
    }

    /**
     * Хранит компактный набор данных Diff Availability, передаваемый внутри контура обучения agent runtime.
     */
    public record DiffAvailability(
            boolean available,
            boolean redacted,
            String format
    ) {
    }

    /**
     * Хранит компактный набор данных Usage, передаваемый внутри контура обучения agent runtime.
     */
    public record Usage(
            long totalUses,
            Instant lastUsedAt
    ) {
    }

    /**
     * Хранит компактный набор данных Rollback, передаваемый внутри контура обучения agent runtime.
     */
    public record Rollback(
            boolean available,
            String rollbackRef
    ) {
    }

    /**
     * Хранит компактный набор данных Diff Response, передаваемый внутри контура обучения agent runtime.
     */
    public record DiffResponse(
            String artifactRef,
            String format,
            boolean redacted,
            String diff,
            List<String> warnings
    ) {
        public DiffResponse {
            warnings = List.copyOf(warnings == null ? List.of() : warnings);
        }
    }

    /**
     * Хранит компактный набор данных Action Request, передаваемый внутри контура обучения agent runtime.
     */
    public record ActionRequest(
            String actor,
            String reason,
            String title
    ) {
    }

    /**
     * Хранит компактный набор данных Action Response, передаваемый внутри контура обучения agent runtime.
     */
    public record ActionResponse(
            String artifactRef,
            String action,
            String status,
            String message,
            String followUpRef,
            UUID auditEventId,
            Instant createdAt
    ) {
    }
}
