package com.svedentsov.qa.pushquality.dataset.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetQualityRunPortPolicyCharacterizationTest {

    private static final Path POLICY = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "01-domain-api-versioning-and-security.md"
    );
    private static final Path TEST_RUN_SERVICE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "PushDatasetTestRunService.java"
    );
    private static final Path TEST_RUN_PORT = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "PushDatasetTestRunPort.java"
    );
    private static final Path QUALITY_SERVICE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "PushDatasetService.java"
    );

    @Test
    void futurePortIsAnApprovedBoundaryNotAPrematureEngine() throws IOException {
        String policy = normalized(POLICY);

        assertThat(policy)
            .contains("### P0-10: future `DatasetQualityRunPort`")
            .contains("не реализует его как Java interface")
            .contains("не появляются migration/table")
            .contains("model/LLM dispatch")
            .contains("result DTO/schema/storage")
            .contains("`PQD-P4-03`")
            .contains("`PQD-P5-09`");
    }

    @Test
    void futurePortPinsManifestAndCurrentTargetUnionBeforeDispatch()
        throws IOException {
        String policy = normalized(POLICY);

        assertThat(policy)
            .contains("datasetId + revisionNumber + manifestContractVersion + manifestHash")
            .contains("не выбирает `latest`")
            .contains("compatibility fallback")
            .contains("PROFILE: profilePublicationId")
            .contains("EVALUATOR_VERSION: evaluatorCode + evaluatorVersionId")
            .contains("executionPlanDigest")
            .contains("одну exact evaluator binding");
    }

    @Test
    void inputOracleBoundaryAndCurrentRuntimeRemainDistinct() throws IOException {
        String policy = normalized(POLICY);
        String testRunService = Files.readString(TEST_RUN_SERVICE);
        String testRunPort = Files.readString(TEST_RUN_PORT);
        String qualityService = Files.readString(QUALITY_SERVICE);

        assertThat(policy)
            .contains("ordered input-only stream")
            .contains("после того, как будущий engine зафиксировал prediction")
            .contains("`AGENT_VERSION`")
            .contains("`PQD-P0-12`")
            .contains("не фиксирует форму prediction, result, metrics")
            .contains("не является ready-manifest")
            .contains("нельзя переименовать, обернуть adapter-ом");
        assertThat(testRunService)
            .contains("class PushDatasetTestRunService")
            .contains("launchExactSingleEvaluator")
            .contains("launchIndependentControlExactSingleEvaluator");
        assertThat(testRunPort)
            .contains("interface PushDatasetTestRunPort")
            .contains("Mono<TestRun> createRun")
            .contains("Mono<TestRun> completeRun");
        assertThat(qualityService)
            .contains("Mono<QualityRun> calculateQuality")
            .contains("freezeQualityRun")
            .contains("completeQualityRun");
    }

    private static String normalized(Path path) throws IOException {
        return Files.readString(path).replaceAll("\\s+", " ").trim();
    }
}
