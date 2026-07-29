package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushReportFingerprint;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import com.svedentsov.qa.pushquality.infrastructure.EncryptedFilesystemPushQualityArtifactStore;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;

import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushExportCsvWriterTest {

    @TempDir
    Path temporary;

    @Test
    void annotatedCsvHasCanonicalColumnsAndEscapesEverySourceTextField()
            throws Exception {
        UUID projectId = uuid("annotated-project");
        UUID runId = uuid("annotated-run");
        var artifacts = artifacts();
        String source = "user_id,title,description\r\n"
                + "=recipient,\"  +title\",@description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        NormalizedContent content = new NormalizedContent(
                "  +title",
                "@description"
        );
        ExportRow row = row(
                runId,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(content)
        );
        ExportRunContext context = context(projectId, runId);
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                PushReportFingerprint.selectionFingerprint(
                        projectId,
                        runId,
                        List.of()
                )
        );
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, ignoredRaw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository(context, row)
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeAnnotated(snapshot, output).block();

        assertThat(sha256(output.toByteArray()))
                .isEqualTo(
                        "611fb28aaeb3c96241763f98577de2a4"
                                + "9b2dcee74ca200531d050e6df93b4b07"
                );

        try (CSVParser parsed = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get()
                .parse(new StringReader(output.toString(StandardCharsets.UTF_8)))) {
            assertThat(parsed.getHeaderNames()).containsExactly(
                    "user_id",
                    "title",
                    "description",
                    "system_verdict",
                    "effective_verdict",
                    "quality_score",
                    "max_severity",
                    "issue_codes",
                    "evidence",
                    "recommendation_codes",
                    "recommendation_summary",
                    "claim_types",
                    "cluster_id",
                    "requires_human_review",
                    "initial_row_evaluation_id",
                    "evaluation_profile_version",
                    "model_capability_profile_version",
                    "model_fingerprint",
                    "calibration_profile_version",
                    "recommendation_policy_version"
            );
            var record = parsed.getRecords().getFirst();
            assertThat(record.get("user_id")).isEqualTo("'=recipient");
            assertThat(record.get("title")).isEqualTo("'  +title");
            assertThat(record.get("description")).isEqualTo("'@description");
            assertThat(record.get("system_verdict")).isEqualTo("WARN");
            assertThat(record.get("quality_score")).isEqualTo("75.5");
        }
    }

    @Test
    void correctedCsvUsesOnlyTheExplicitSelectedRevisionAndLeavesSourceImmutable()
            throws Exception {
        UUID projectId = uuid("corrected-project");
        UUID runId = uuid("corrected-run");
        var artifacts = artifacts();
        String source = "user_id,title,description\r\n"
                + "u-1,original title,original description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        NormalizedContent original = new NormalizedContent(
                "original title",
                "original description"
        );
        NormalizedContent edited = new NormalizedContent(
                "=edited title",
                "edited description"
        );
        UUID artifactId = uuid("corrected-artifact");
        artifacts.storeNormalizedRow(
                projectId,
                runId,
                artifactId,
                edited
        ).block();
        ExportRow row = row(
                runId,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(original)
        );
        CorrectedSelection selection = new CorrectedSelection(
                row.rowId(),
                row.originRowId(),
                uuid("corrected-evaluation"),
                uuid("corrected-revision"),
                artifactId,
                1,
                PushContentFingerprints.normalizedContentHash(edited),
                "PASS",
                BigDecimal.valueOf(91),
                "LOW",
                List.of(),
                List.of(),
                1,
                "rules-v1",
                null,
                null,
                null,
                "recommend-v1"
        );
        ExportRunContext context = context(projectId, runId);
        var requested = List.of(
                new com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection(
                        row.rowId(),
                        selection.rowEvaluationId()
                )
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(selection),
                PushReportFingerprint.selectionFingerprint(
                        projectId,
                        runId,
                        requested
                )
        );
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, ignoredRaw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository(context, row)
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeCorrected(snapshot, output).block();

        assertThat(sha256(output.toByteArray()))
                .isEqualTo(
                        "35b8dcce3e6af5b8a6ff8b8cda0b9b"
                                + "d46ddf8e556ffb0af21a2788491f4eeb78"
                );

        String result = output.toString(StandardCharsets.UTF_8);
        assertThat(result)
                .contains("'=edited title")
                .contains(selection.rowEvaluationId().toString())
                .contains(selection.contentRevisionId().toString())
                .contains("evaluation_profile_version")
                .contains("model_capability_profile_version")
                .contains("recommendation_policy_version")
                .doesNotContain("original title");
        String restored = artifacts.readSource(
                projectId,
                runId,
                input -> new String(
                        input.readAllBytes(),
                        StandardCharsets.UTF_8
                )
        ).block();
        assertThat(restored).isEqualTo(source);
    }

    @Test
    void annotatedCsvUsesTheSharedHistoricalFilteredSelection()
            throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        var artifacts = artifacts();
        String source = "user_id,title,description\r\n"
                + "u-1,first title,first description\r\n"
                + "u-2,second title,second description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        ExportRow second = row(
                runId,
                2,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(
                        new NormalizedContent(
                                "second title",
                                "second description"
                        )
                )
        );
        ExportRunContext context = new ExportRunContext(
                projectId,
                runId,
                "b".repeat(64),
                "AVAILABLE",
                new ColumnMapping(
                        "user_id",
                        "title",
                        "description"
                ),
                2,
                2,
                1,
                "c".repeat(64)
        );
        PushEvaluationFilter filter = new PushEvaluationFilter(
                List.of(),
                List.of("WARN"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
        SnapshotSelection selection = new SnapshotSelection(
                projectId,
                runId,
                1,
                Instant.parse("2026-07-28T10:00:00Z"),
                Instant.parse("2026-07-28T09:59:00Z"),
                "c".repeat(64),
                filter,
                filter.fingerprint(),
                "d".repeat(64),
                1,
                false
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                filter.fingerprint(),
                selection
        );
        ExportRepository repository = mock(ExportRepository.class);
        when(repository.loadRowPage(
                selection,
                0,
                PushExportReportService.ROW_PAGE_SIZE
        )).thenReturn(reactor.core.publisher.Mono.just(
                List.of(second)
        ));
        when(repository.findCompletedRun(runId))
                .thenReturn(reactor.core.publisher.Mono.just(context));
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, raw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeAnnotated(snapshot, output).block();

        String result = output.toString(StandardCharsets.UTF_8);
        assertThat(result)
                .contains("u-2")
                .contains("second title")
                .doesNotContain("u-1")
                .doesNotContain("first title");
    }

    private EncryptedFilesystemPushQualityArtifactStore artifacts() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 17);
        return new EncryptedFilesystemPushQualityArtifactStore(
                new PushQualityStorageProperties(
                        temporary.toString(),
                        Base64.getEncoder().encodeToString(key)
                )
        );
    }

    private static ExportRunContext context(UUID projectId, UUID runId) {
        return new ExportRunContext(
                projectId,
                runId,
                "b".repeat(64),
                "AVAILABLE",
                new ColumnMapping("user_id", "title", "description"),
                1,
                1,
                1,
                "c".repeat(64)
        );
    }

    private static ExportRow row(
            UUID runId,
            String userIdHmac,
            String contentHash
    ) {
        return row(runId, 1, userIdHmac, contentHash);
    }

    private static ExportRow row(
            UUID runId,
            int rowNumber,
            String userIdHmac,
            String contentHash
    ) {
        return new ExportRow(
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        rowNumber,
                        "row"
                ),
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        rowNumber,
                        "origin"
                ),
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        rowNumber,
                        "evaluation"
                ),
                rowNumber,
                userIdHmac,
                contentHash,
                "WARN",
                "WARN",
                BigDecimal.valueOf(75.5),
                "MEDIUM",
                List.of("RULE_B", "RULE_A"),
                "[{\"field\":\"title\"}]",
                List.of("FIX_LANGUAGE_OR_GRAMMAR"),
                "Improve the title",
                "[]",
                List.of("PROMO"),
                null,
                true,
                1,
                "rules-v1",
                null,
                null,
                null,
                "push-remediation-v1"
        );
    }

    private static ExportRepository repository(
            ExportRunContext context,
            ExportRow row
    ) {
        ExportRepository repository = mock(ExportRepository.class);
        when(repository.loadRowPage(
                context.projectId(),
                context.runId(),
                0,
                PushExportReportService.ROW_PAGE_SIZE
        )).thenReturn(reactor.core.publisher.Mono.just(List.of(row)));
        when(repository.findCompletedRun(context.runId()))
                .thenReturn(reactor.core.publisher.Mono.just(context));
        return repository;
    }

    private static String sha256(byte[] value) throws Exception {
        return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(value)
        );
    }

    private static UUID uuid(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
