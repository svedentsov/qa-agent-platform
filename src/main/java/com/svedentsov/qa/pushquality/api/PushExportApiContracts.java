package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushExportApiContracts {

    private PushExportApiContracts() {
    }

    public record CorrectedExportRequest(
        @NotBlank String format,
        @NotEmpty List<@Valid CorrectedExportSelectionRequest> selections
    ) {

        public List<ExportSelection> toDomain() {
            if (!"corrected_csv".equalsIgnoreCase(format.trim())) {
                throw new IllegalArgumentException(
                    "Only corrected_csv durable export is supported"
                );
            }
            return selections.stream()
                .map(CorrectedExportSelectionRequest::toDomain)
                .toList();
        }
    }

    public record CorrectedExportSelectionRequest(
        @NotNull UUID rowId,
        @NotNull UUID rowEvaluationId
    ) {

        ExportSelection toDomain() {
            return new ExportSelection(rowId, rowEvaluationId);
        }
    }

    public record ExportCreatedResponse(
        UUID exportId,
        String status,
        String downloadToken,
        String statusUrl,
        String downloadUrl
    ) {

        public static ExportCreatedResponse from(
            ExportJob job,
            String downloadToken
        ) {
            return from(job, downloadToken, "/api/v1");
        }

        private static ExportCreatedResponse from(
            ExportJob job,
            String downloadToken,
            String apiPrefix
        ) {
            String base = apiPrefix + "/push-evaluations/" + job.runId()
                + "/exports/" + job.id();
            return new ExportCreatedResponse(
                job.id(),
                job.status().name(),
                downloadToken,
                base,
                job.status() == ExportStatus.EXPIRED
                    ? null
                    : base + "/download"
            );
        }
    }

    public record ExportStatusResponse(
        UUID exportId,
        UUID runId,
        String exportType,
        String status,
        String selectionFingerprint,
        String reportFingerprint,
        long artifactBytes,
        int rowCount,
        String failureCode,
        Map<String, Object> manifestMetadata,
        int attemptCount,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant completedAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant expiresAt,
        String downloadUrl
    ) {

        public static ExportStatusResponse from(ExportJob job) {
            return from(job, "/api/v1");
        }

        private static ExportStatusResponse from(
            ExportJob job,
            String apiPrefix
        ) {
            return new ExportStatusResponse(
                job.id(),
                job.runId(),
                job.type().name(),
                job.status().name(),
                job.selectionFingerprint(),
                job.reportFingerprint(),
                job.artifactBytes(),
                job.rowCount(),
                job.failureCode(),
                job.manifestMetadata(),
                job.attemptCount(),
                job.createdAt(),
                job.completedAt(),
                job.expiresAt(),
                job.status() == ExportStatus.COMPLETED
                    ? apiPrefix + "/push-evaluations/" + job.runId()
                      + "/exports/" + job.id() + "/download"
                    : null
            );
        }
    }
}
