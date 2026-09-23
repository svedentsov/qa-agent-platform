package com.svedentsov.qa.pushquality.dataset.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetTransferRetentionPolicyCharacterizationTest {

    private static final Path POLICY = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "01-domain-api-versioning-and-security.md"
    );
    private static final Path MVP = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "05-backend-mvp-implementation.md"
    );
    private static final Path PARSER = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
            + "ApacheCommonsPushCsvParser.java"
    );
    private static final Path STORAGE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
            + "PushQualityStorageProperties.java"
    );
    private static final Path ARTIFACT_PORT = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/application/port/artifact/"
            + "PushArtifactStorePort.java"
    );
    private static final Path ARTIFACT_STORE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
            + "PostgresPushQualityDatasetArtifactStore.java"
    );
    private static final Path FENCED_LEASE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/application/"
            + "FencedLeaseRunner.java"
    );
    private static final Path RETENTION = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/worker/"
            + "PushRetentionWorkerProperties.java"
    );

    @Test
    void approvedPolicySeparatesStagingValidationFromLaterCommitAndExport() throws IOException {
        String policy = Files.readString(POLICY);
        String mvp = Files.readString(MVP);

        assertThat(policy)
            .contains("### P0-08: bounded CSV/payload/volume/retention")
            .contains("P2-07 заменяет этот исторический baseline")
            .contains("Commit/cancel, export, UI и retention worker")
            .contains("10,485,760 bytes (10 MiB)")
            .contains("100,000")
            .contains("findingCodes.maxItems = 120")
            .contains("baseline `1m`")
            .contains("unbounded request");
        assertThat(mvp)
            .contains("baseline MVP **без import/export**")
            .contains("PQD-P2-07");
    }

    @Test
    void approvedCsvBoundsReuseTheExistingStrictParserAndUploadLimit()
        throws IOException {
        String policy = Files.readString(POLICY);
        String parser = Files.readString(PARSER);
        String storage = Files.readString(STORAGE);

        assertThat(policy)
            .contains("128")
            .contains("65,536")
            .contains("32,768")
            .contains("PushCsvParserPort")
            .contains("не создаёт второй CSV parser");
        assertThat(parser)
            .contains("MAX_ROWS = 100_000")
            .contains("MAX_COLUMNS = 128")
            .contains("MAX_RECORD_BYTES = 65_536")
            .contains("MAX_FIELD_BYTES = 32_768")
            .contains("REACTIVE_BUFFER_DEMAND = 2");
        assertThat(storage).contains("MAX_UPLOAD_BYTES = 10_485_760L");
    }

    @Test
    void approvedStorageAndCleanupReuseDatabaseAndFencedBoundaries()
        throws IOException {
        String policy = Files.readString(POLICY);
        String port = Files.readString(ARTIFACT_PORT);
        String store = Files.readString(ARTIFACT_STORE);
        String lease = Files.readString(FENCED_LEASE);
        String retention = Files.readString(RETENTION);

        assertThat(policy)
            .contains("PostgresPushQualityDatasetArtifactStore")
            .contains("FencedLeaseRunner")
            .contains("FOR UPDATE SKIP LOCKED")
            .contains("24 hours")
            .contains("artifact pages не более **500**");
        assertThat(port)
            .contains("Project-scoped PostgreSQL storage")
            .contains("storeGoldenDatasetImport");
        assertThat(store)
            .contains("Canonical database storage")
            .contains("storeGoldenDatasetImport");
        assertThat(lease)
            .contains("MAX_HEARTBEAT = Duration.ofSeconds(30)")
            .contains(".dividedBy(3)")
            .contains("leaseLost");
        assertThat(retention)
            .contains("Duration.ofMinutes(15)")
            .contains("batchSize = batchSize == 0 ? 500")
            .contains("Duration.ofHours(24)")
            .contains("Duration.ofMinutes(2)");
    }
}
