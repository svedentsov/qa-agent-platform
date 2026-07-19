package com.svedentsov.qa.audit.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import reactor.core.publisher.Mono;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class IamAuditBackfillCommandTest {

    @Test
    void publishesArtifactsWithoutLoggingRawCheckpoint(CapturedOutput output) {
        IamAuditBackfillPosition upperBound = new IamAuditBackfillPosition(
                Instant.parse("2026-07-17T08:00:00Z"),
                UUID.fromString("00000000-0000-0000-0000-000000000911")
        );
        IamAuditBackfillPosition cursor = new IamAuditBackfillPosition(
                Instant.parse("2026-07-17T07:59:00Z"),
                UUID.fromString("00000000-0000-0000-0000-000000000910")
        );
        IamAuditBackfillReport report = new IamAuditBackfillReport(
                Instant.parse("2026-07-17T08:01:00Z"), true, false, upperBound,
                new IamAuditBackfillCheckpoint(cursor, upperBound),
                1, 1, 1, 1, 0,
                0, 0, 0, 0, 0, Map.of()
        );
        IamAuditBackfillService service = mock(IamAuditBackfillService.class);
        when(service.run(any())).thenReturn(Mono.just(report));
        IamAuditBackfillArtifactWriter writer = mock(IamAuditBackfillArtifactWriter.class);
        IamAuditBackfillProperties properties = properties(upperBound);
        IamAuditBackfillCommand command = new IamAuditBackfillCommand(service, properties, writer);

        command.run(mock(ApplicationArguments.class));

        verify(writer).write(
                properties.getReportOutputPath(),
                properties.getCheckpointOutputPath(),
                properties.request(),
                report
        );
        assertThat(output.getOut())
                .contains("resumeRequired=true", "artifactsPublished=true")
                .doesNotContain(
                        upperBound.eventId().toString(), cursor.eventId().toString(),
                        "nextCheckpoint", "snapshotUpperBound", "resumeCursor"
                );
    }

    private IamAuditBackfillProperties properties(IamAuditBackfillPosition upperBound) {
        IamAuditBackfillProperties properties = new IamAuditBackfillProperties();
        properties.setDryRun(true);
        properties.setSnapshotUpperOccurredAt(upperBound.occurredAt());
        properties.setSnapshotUpperEventId(upperBound.eventId());
        properties.setReportOutputPath(Path.of("build/reports/audit/backfill.json"));
        properties.setCheckpointOutputPath(Path.of("build/restricted/audit/backfill-checkpoint.json"));
        return properties;
    }
}
