package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public final class PushIngestionContracts {

    private PushIngestionContracts() {
    }

    public record NormalizedContent(String title, String description) {

        public NormalizedContent {
            title = Objects.requireNonNull(title, "title");
            description = Objects.requireNonNull(description, "description");
        }

        @Override
        public String toString() {
            return "NormalizedContent[REDACTED_PUSH_CONTENT]";
        }
    }

    public record IngestionContext(
            UUID runId,
            UUID projectId,
            UUID rootRunId,
            RunType runType,
            String ownerId,
            String sourceArtifactUri,
            ColumnMapping columnMapping,
            int expectedRows,
            int profileVersion,
            String configFingerprint,
            Instant startedAt,
            SelectedCorrection selectedCorrection,
            String profileSchemaVersion
    ) {

        public IngestionContext {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            rootRunId = rootRunId == null ? runId : rootRunId;
            runType = runType == null ? RunType.INITIAL : runType;
            if (ownerId == null || ownerId.isBlank()) {
                throw new IllegalArgumentException("ownerId is required");
            }
            if (sourceArtifactUri == null || sourceArtifactUri.isBlank()) {
                throw new IllegalArgumentException("source artifact is required");
            }
            Objects.requireNonNull(columnMapping, "columnMapping");
            if (!columnMapping.complete() || expectedRows < 1 || profileVersion < 1) {
                throw new IllegalArgumentException("invalid ingestion snapshot");
            }
            if (configFingerprint == null || !configFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("invalid config fingerprint");
            }
            Objects.requireNonNull(startedAt, "startedAt");
            profileSchemaVersion = profileSchemaVersion == null
                    ? PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION
                    : profileSchemaVersion.trim();
            PushEvaluationProfileSchemaCatalog.require(profileSchemaVersion);
            if ((runType == RunType.ROW_CORRECTION)
                    != (selectedCorrection != null)) {
                throw new IllegalArgumentException(
                        "corrected run ingestion requires one selected correction"
                );
            }
        }

        public IngestionContext(
                UUID runId,
                UUID projectId,
                UUID rootRunId,
                RunType runType,
                String ownerId,
                String sourceArtifactUri,
                ColumnMapping columnMapping,
                int expectedRows,
                int profileVersion,
                String configFingerprint,
                Instant startedAt,
                SelectedCorrection selectedCorrection
        ) {
            this(
                    runId,
                    projectId,
                    rootRunId,
                    runType,
                    ownerId,
                    sourceArtifactUri,
                    columnMapping,
                    expectedRows,
                    profileVersion,
                    configFingerprint,
                    startedAt,
                    selectedCorrection,
                    PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION
            );
        }

        public IngestionContext(
                UUID runId,
                UUID projectId,
                UUID rootRunId,
                RunType runType,
                String ownerId,
                String sourceArtifactUri,
                ColumnMapping columnMapping,
                int expectedRows,
                int profileVersion,
                String configFingerprint,
                Instant startedAt
        ) {
            this(
                    runId,
                    projectId,
                    rootRunId,
                    runType,
                    ownerId,
                    sourceArtifactUri,
                    columnMapping,
                    expectedRows,
                    profileVersion,
                    configFingerprint,
                    startedAt,
                    null,
                    PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION
            );
        }

        public IngestionContext(
                UUID runId,
                UUID projectId,
                String ownerId,
                String sourceArtifactUri,
                ColumnMapping columnMapping,
                int expectedRows,
                int profileVersion,
                String configFingerprint,
                Instant startedAt
        ) {
            this(
                    runId,
                    projectId,
                    runId,
                    RunType.INITIAL,
                    ownerId,
                    sourceArtifactUri,
                    columnMapping,
                    expectedRows,
                    profileVersion,
                    configFingerprint,
                    startedAt,
                    null,
                    PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION
            );
        }
    }

    public record IngestedRow(
            UUID rowId,
            UUID originRowId,
            UUID contentRevisionId,
            int rowNumber,
            String userIdHmac,
            String contentHash,
            String encryptedContentLocator,
            String createdBy,
            Instant createdAt,
            Instant retentionDeadline
    ) {

        public IngestedRow {
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(originRowId, "originRowId");
            Objects.requireNonNull(contentRevisionId, "contentRevisionId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            requireHash(userIdHmac, "userIdHmac");
            requireHash(contentHash, "contentHash");
            if (encryptedContentLocator == null || encryptedContentLocator.isBlank()) {
                throw new IllegalArgumentException("encrypted content locator is required");
            }
            if (createdBy == null || createdBy.isBlank()) {
                throw new IllegalArgumentException("createdBy is required");
            }
            Objects.requireNonNull(createdAt, "createdAt");
            if (retentionDeadline != null
                    && retentionDeadline.isBefore(createdAt)) {
                throw new IllegalArgumentException("retention deadline precedes creation");
            }
        }
    }

    private static void requireHash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be a lowercase SHA-256 hash");
        }
    }
}
