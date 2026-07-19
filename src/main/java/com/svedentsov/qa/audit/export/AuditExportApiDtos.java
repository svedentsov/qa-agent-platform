package com.svedentsov.qa.audit.export;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AuditExportApiDtos {

    private AuditExportApiDtos() {
    }

    public record CreateRequest(AuditExportFormat format, String timezone, Filters filters) {
    }

    public record Filters(
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant from,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant to,
            List<String> categories,
            List<String> eventTypes,
            List<String> outcomes,
            List<String> severities,
            String actorType,
            String actorId,
            String initiatorType,
            String initiatorId,
            String targetType,
            String targetId,
            UUID projectId,
            String sourceSystem,
            String requestId,
            String correlationId,
            String traceId,
            UUID sessionId,
            UUID taskId,
            UUID runId,
            UUID executionId
    ) {
    }

    public record Created(
            UUID jobId,
            AuditExportStatus status,
            String downloadToken,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant snapshotAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant expiresAt
    ) {
    }

    public record Status(
            UUID jobId,
            AuditExportStatus status,
            AuditExportFormat format,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant snapshotAt,
            int rowCount,
            long byteCount,
            String failureCode,
            String downloadUrl,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createdAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant completedAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant expiresAt
    ) {
    }

    public record ErrorResponse(
            String code,
            String message,
            String diagnosticReference,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant timestamp
    ) {
    }
}
