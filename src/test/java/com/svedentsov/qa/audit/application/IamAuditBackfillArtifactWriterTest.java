package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IamAuditBackfillArtifactWriterTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    @TempDir
    Path temporaryDirectory;

    @Test
    void separatesIdentifierFreeAggregateFromRestrictedResumeCoordinates() throws Exception {
        IamAuditBackfillPosition upperBound = new IamAuditBackfillPosition(
                Instant.parse("2026-07-17T08:00:00Z"),
                UUID.fromString("00000000-0000-0000-0000-000000000901")
        );
        IamAuditBackfillPosition cursor = new IamAuditBackfillPosition(
                Instant.parse("2026-07-17T07:59:00Z"),
                UUID.fromString("00000000-0000-0000-0000-000000000900")
        );
        IamAuditBackfillRequest request = new IamAuditBackfillRequest(
                false, 10, 1, new IamAuditBackfillCheckpoint(null, upperBound)
        );
        IamAuditBackfillReport report = new IamAuditBackfillReport(
                Instant.parse("2026-07-17T08:01:00Z"),
                false,
                false,
                upperBound,
                new IamAuditBackfillCheckpoint(cursor, upperBound),
                1, 1, 1, 1, 1,
                0, 0, 0, 0, 0, Map.of()
        );
        Path reportPath = temporaryDirectory.resolve("evidence/backfill-report.json");
        Path checkpointDirectory = temporaryDirectory.resolve("restricted");
        Files.createDirectory(checkpointDirectory);
        Path checkpointPath = checkpointDirectory.resolve("backfill-checkpoint.json");

        new IamAuditBackfillArtifactWriter(MAPPER).write(
                reportPath, checkpointPath, request, report
        );

        JsonNode aggregate = MAPPER.readTree(reportPath.toFile());
        JsonNode checkpoint = MAPPER.readTree(checkpointPath.toFile());
        assertThat(aggregate.path("evidenceType").asText())
                .isEqualTo("AUDIT_IAM_BACKFILL_RUN_REPORT");
        assertThat(aggregate.path("explicitSnapshotBound").asBoolean()).isTrue();
        assertThat(aggregate.path("resumeRequired").asBoolean()).isTrue();
        assertThat(aggregate.path("containsIdentifiers").asBoolean()).isFalse();
        assertThat(aggregate.toString()).doesNotContain(
                upperBound.eventId().toString(), cursor.eventId().toString(),
                upperBound.occurredAt().toString(), cursor.occurredAt().toString(),
                "snapshotUpperBound", "resumeCursor"
        );

        assertThat(checkpoint.path("checkpointType").asText())
                .isEqualTo("AUDIT_IAM_BACKFILL_RESUME_CHECKPOINT");
        assertThat(checkpoint.path("containsIdentifiers").asBoolean()).isTrue();
        assertThat(checkpoint.path("releaseEvidence").asBoolean()).isFalse();
        assertThat(checkpoint.path("snapshotUpperBound").path("eventId").asText())
                .isEqualTo(upperBound.eventId().toString());
        assertThat(checkpoint.path("resumeCursor").path("eventId").asText())
                .isEqualTo(cursor.eventId().toString());
    }
}
