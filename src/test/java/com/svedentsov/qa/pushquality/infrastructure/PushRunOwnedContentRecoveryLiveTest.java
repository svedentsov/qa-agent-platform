package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Explicit, hash-fenced recovery for a run whose source workbook is still
 * available outside the artifact store. Nothing is written unless every
 * normalized row matches the expected database aggregate first.
 */
@Tag("push-quality-live")
class PushRunOwnedContentRecoveryLiveTest {

    @Test
    void rebuildsOnlyAnExactlyMatchingRunSnapshot() throws Exception {
        String workbookValue = environment("PUSH_QUALITY_RECOVERY_XLSX");
        assumeTrue(workbookValue != null, "Recovery workbook is not configured");

        Path workbook = requiredFile(workbookValue);
        Path storageRoot = requiredDirectory(
            environment("PUSH_QUALITY_RECOVERY_STORAGE_ROOT")
        );
        Path keyFile = requiredFile(
            environment("PUSH_QUALITY_RECOVERY_ENCRYPTION_KEY_FILE")
        );
        UUID projectId = UUID.fromString(required(
            "PUSH_QUALITY_RECOVERY_PROJECT_ID"
        ));
        UUID runId = UUID.fromString(required(
            "PUSH_QUALITY_RECOVERY_RUN_ID"
        ));
        UUID rootRunId = UUID.fromString(required(
            "PUSH_QUALITY_RECOVERY_ROOT_RUN_ID"
        ));
        int expectedRows = Integer.parseInt(required(
            "PUSH_QUALITY_RECOVERY_EXPECTED_ROWS"
        ));
        String expectedAggregate = required(
            "PUSH_QUALITY_RECOVERY_EXPECTED_AGGREGATE"
        );
        String expectedSourceSha256 = required(
            "PUSH_QUALITY_RECOVERY_EXPECTED_SOURCE_SHA256"
        );
        assertThat(expectedAggregate).matches("[0-9a-f]{64}");
        assertThat(expectedSourceSha256).matches("[0-9a-f]{64}");

        byte[] csv = new PushXlsxToCsvConverter().convert(
            Files.readAllBytes(workbook)
        );
        assertThat(sha256(csv)).isEqualTo(expectedSourceSha256);
        ApacheCommonsPushCsvParser parser = new ApacheCommonsPushCsvParser();
        var preflight = parser.preflight(new ByteArrayInputStream(csv));
        assertThat(preflight.status()).isEqualTo(PreflightStatus.READY);
        assertThat(preflight.startAllowed()).isTrue();

        List<Snapshot> snapshots = new ArrayList<>(expectedRows);
        parser.parse(
            new ByteArrayInputStream(csv),
            preflight.inputSchema().columnMapping(),
            row -> snapshots.add(snapshot(rootRunId, row))
        );
        assertThat(snapshots).hasSize(expectedRows);
        assertThat(aggregate(snapshots)).isEqualTo(expectedAggregate);

        String encodedKey = Files.readString(
            keyFile,
            StandardCharsets.US_ASCII
        ).trim();
        var store = new EncryptedFilesystemPushQualityArtifactStore(
            new PushQualityStorageProperties(
                storageRoot.toString(),
                encodedKey
            )
        );
        var source = store.storeSource(
            projectId,
            runId,
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();
        assertThat(source).isNotNull();
        assertThat(source.plaintextSha256()).isEqualTo(expectedSourceSha256);
        for (Snapshot snapshot : snapshots) {
            var stored = store.storeNormalizedRow(
                projectId,
                runId,
                snapshot.originRowId(),
                snapshot.content()
            ).block();
            assertThat(stored).isNotNull();
        }
        List<Snapshot> restored = new ArrayList<>(expectedRows);
        for (Snapshot snapshot : snapshots) {
            NormalizedContent content = store.readNormalizedRow(
                projectId,
                runId,
                snapshot.originRowId()
            ).block();
            assertThat(content).isNotNull();
            restored.add(new Snapshot(
                snapshot.rowNumber(),
                snapshot.originRowId(),
                PushContentFingerprints.normalizedContentHash(content),
                content
            ));
        }
        assertThat(aggregate(restored)).isEqualTo(expectedAggregate);
    }

    private static Snapshot snapshot(UUID rootRunId, CsvRow row) {
        NormalizedContent content = new NormalizedContent(
            Normalizer.normalize(row.pushTitle(), Normalizer.Form.NFC),
            Normalizer.normalize(row.pushText(), Normalizer.Form.NFC),
            PushCandidateInputContract.normalizedOptionalText(
                row.insightTitle()
            ),
            PushCandidateInputContract.normalizedOptionalText(
                row.insightDescription()
            )
        );
        return new Snapshot(
            Math.toIntExact(row.rowNumber()),
            PushStableIds.forRunRow(
                rootRunId,
                row.rowNumber(),
                "origin"
            ),
            PushContentFingerprints.normalizedContentHash(content),
            content
        );
    }

    private static String aggregate(List<Snapshot> snapshots)
        throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (Snapshot snapshot : snapshots) {
            digest.update((snapshot.rowNumber() + ":" + snapshot.contentHash()
                + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(value)
        );
    }

    private static String required(String name) {
        String value = environment(name);
        if (value == null) {
            throw new IllegalStateException(name + " is required");
        }
        return value;
    }

    private static String environment(String name) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static Path requiredFile(String value) {
        if (value == null) {
            throw new IllegalStateException("Recovery file is required");
        }
        Path path = Path.of(value).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException("Recovery file does not exist");
        }
        return path;
    }

    private static Path requiredDirectory(String value) throws Exception {
        if (value == null) {
            throw new IllegalStateException("Recovery directory is required");
        }
        Path path = Path.of(value).toAbsolutePath().normalize();
        Files.createDirectories(path);
        if (!Files.isDirectory(path)) {
            throw new IllegalStateException("Recovery directory is invalid");
        }
        return path;
    }

    private record Snapshot(
        int rowNumber,
        UUID originRowId,
        String contentHash,
        NormalizedContent content
    ) {
    }
}
