package com.svedentsov.qa.pushquality.dataset.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetRevisionManifestPolicyCharacterizationTest {

    private static final Path POLICY = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "01-domain-api-versioning-and-security.md"
    );
    private static final Path RUN_SERVICE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "PushDatasetTestRunService.java"
    );
    private static final Path RUN_REPOSITORY = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/infrastructure/"
            + "PostgresPushDatasetTestRunRepository.java"
    );
    private static final Path CANONICALIZER = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/evaluatorquality/application/"
            + "PushEvaluatorQualityCanonicalizer.java"
    );

    @Test
    void approvedReadyManifestIsVersionedExactAndDoesNotAliasTheRunSnapshot()
        throws IOException {
        String policy = Files.readString(POLICY);

        assertThat(policy)
            .contains("### ADR-PQD-06: monotonic revision, draft/ready manifest")
            .contains("push-dataset-ready-manifest-v1")
            .contains("не является ready-manifest")
            .contains("compatibility fallback")
            .contains("datasetId + revisionNumber + manifestContractVersion + manifestHash");
    }

    @Test
    void currentRevisionSnapshotKeepsOptimisticAtomicBoundaryWithoutBecomingReady()
        throws IOException {
        String service = Files.readString(RUN_SERVICE);
        String repository = Files.readString(RUN_REPOSITORY);

        assertThat(service)
            .contains("datasetRevision(ifMatch)")
            .contains("PUSH_DATASET_REVISION_CONFLICT")
            .contains("Comparator.comparing(DatasetItem::createdAt)");
        assertThat(repository)
            .contains("lockDataset(command.projectId(), command.datasetId())")
            .contains("max(r.revision_number) + 1")
            .contains("ON CONFLICT (dataset_id, content_sha256) DO NOTHING");
    }

    @Test
    void canonicalManifestContractPinsByteAndItemOrderRules() throws IOException {
        String policy = Files.readString(POLICY);
        String canonicalizer = Files.readString(CANONICALIZER);

        assertThat(policy)
            .contains("canonical lowercase")
            .contains("hyphenated `itemId`")
            .contains("Unicode NFC")
            .contains("UTF-8 canonical JSON")
            .contains("SHA-256");
        assertThat(canonicalizer)
            .contains("push-evaluator-quality-canonical-json-v1")
            .contains("SORT_PROPERTIES_ALPHABETICALLY")
            .contains("ORDER_MAP_ENTRIES_BY_KEYS")
            .contains("StandardCharsets.UTF_8")
            .contains("Normalizer.Form.NFC");
    }
}
