package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenDatasetController;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenProgramController;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenProgramPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenProgramService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Retired shared-program workflow handlers must not survive as hidden APIs. */
@Tag("push-quality-architecture")
class PushGoldenProgramReadinessRetirementArchitectureTest {

    private static final Path OPEN_API = Path.of(
        "src/main/resources/openapi/push-evaluator-quality-v1.json"
    );
    private static final Path FRONTEND_CONTRACT = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "pushEvaluatorQualityApiContract.generated.ts"
    );
    private static final Path FRONTEND_OPERATION_JOURNAL = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "pushOperationJournal.ts"
    );
    private static final Path COMMON_ANNOTATION_SERVICE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/evaluatorquality/"
            + "application/PushQualityAnnotationService.java"
    );
    private static final Path COMMON_ANNOTATION_REPOSITORY = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/evaluatorquality/"
            + "infrastructure/PostgresPushQualityAnnotationRepository.java"
    );
    private static final Path DATASET_STARTUP_VALIDATOR = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
            + "PushQualityDatasetDatabaseOnlyStartupValidator.java"
    );
    private static final String PROGRAM =
        "/api/v1/projects/{projectId}/push-quality/golden-programs/{programId}";

    @Test
    void retiredSharedProgramHandlersAndContractsAreAbsent() throws Exception {
        var contract = new ObjectMapper().readTree(
            Files.readString(OPEN_API, StandardCharsets.UTF_8)
        );
        var paths = contract.path("paths");
        assertThat(paths.has(PROGRAM + "/readiness/assess")).isFalse();
        assertThat(paths.has(PROGRAM + "/labeling/expand")).isFalse();
        assertThat(paths.has(PROGRAM + "/labeling/start")).isFalse();
        assertThat(paths.has(PROGRAM + "/corpus-imports")).isFalse();
        assertThat(paths.has(PROGRAM + "/corpus-attestations")).isFalse();
        assertThat(paths.has(PROGRAM + "/corpus/freeze")).isFalse();
        assertThat(paths.has(PROGRAM + "/overlap-candidates")).isFalse();
        assertThat(paths.has(
            PROGRAM + "/overlap-candidates/{candidateId}/decision"
        )).isFalse();

        var schemas = contract.path("components").path("schemas");
        assertThat(schemas.has("PushQualityGoldenReadinessV1")).isFalse();
        assertThat(schemas.has("PushQualityGoldenWaveExpansionV1")).isFalse();
        assertThat(schemas.has("PushQualityGoldenLabelingV1")).isFalse();
        assertThat(schemas.has("PushQualityGoldenCorpusImportV1")).isFalse();
        assertThat(schemas.has("AttestPushQualityGoldenCorpusRequestV1"))
            .isFalse();
        assertThat(schemas.has("PushQualityGoldenCorpusAttestationV1"))
            .isFalse();
        assertThat(schemas.has("PushQualityGoldenFrozenCorpusV1")).isFalse();
        assertThat(schemas.has("PushQualityGoldenOverlapCandidateV1"))
            .isFalse();
        assertThat(schemas.has(
            "ReviewPushQualityGoldenOverlapCandidateRequestV1"
        )).isFalse();
        assertThat(schemas.has("PushQualityGoldenOverlapDecisionV1"))
            .isFalse();
        assertThat(schemas.path("PushQualityAnnotationBatchV1")
            .has("goldenProgramId")).isFalse();

        assertThat(Arrays.stream(PushGoldenProgramController.class
            .getDeclaredMethods()).map(method -> method.getName()))
            .doesNotContain("startLabeling");
        assertThat(Arrays.stream(PushGoldenProgramService.class
            .getDeclaredMethods()).map(method -> method.getName()))
            .doesNotContain("startLabeling");
        assertThat(Arrays.stream(PushGoldenProgramPort.class
            .getDeclaredMethods()).map(method -> method.getName()))
            .doesNotContain("startLabeling");
        assertThat(Arrays.stream(PushArtifactStorePort.class
            .getDeclaredMethods()).map(method -> method.getName()))
            .doesNotContain(
                "storeGoldenSource", "readGoldenSource", "deleteGoldenSource"
            );
        assertThat(Arrays.stream(PushGoldenDatasetController.class
            .getDeclaredConstructors()).map(constructor ->
                constructor.getParameterCount()))
            .containsExactly(3);

        for (String className : List.of(
            "api/PushGoldenReadinessController",
            "application/PushGoldenReadinessService",
            "application/PushGoldenReadinessPort",
            "infrastructure/PostgresPushGoldenReadinessRepository",
            "api/PushGoldenCorpusController",
            "application/PushGoldenCorpusService",
            "application/PushGoldenCorpusPort",
            "infrastructure/PostgresPushGoldenCorpusRepository"
        )) {
            assertThat(getClass().getClassLoader().getResource(
                "com/svedentsov/qa/pushquality/evaluatorquality/"
                    + className + ".class"
            )).as(className).isNull();
        }

        String frontend = Files.readString(
            FRONTEND_CONTRACT, StandardCharsets.UTF_8
        );
        String annotationService = Files.readString(
            COMMON_ANNOTATION_SERVICE, StandardCharsets.UTF_8
        );
        String annotationRepository = Files.readString(
            COMMON_ANNOTATION_REPOSITORY, StandardCharsets.UTF_8
        );
        String operationJournal = Files.readString(
            FRONTEND_OPERATION_JOURNAL, StandardCharsets.UTF_8
        );
        String startupValidator = Files.readString(
            DATASET_STARTUP_VALIDATOR, StandardCharsets.UTF_8
        );
        assertThat(frontend)
            .doesNotContain("assessPushQualityGoldenReadinessV1")
            .doesNotContain("expandPushQualityGoldenLabelingWaveV1")
            .doesNotContain("startPushQualityGoldenProgramLabelingV1")
            .doesNotContain("PushQualityGoldenReadinessV1")
            .doesNotContain("PushQualityGoldenWaveExpansionV1")
            .doesNotContain("PushQualityGoldenLabelingV1")
            .doesNotContain("importPushQualityGoldenCorpusV1")
            .doesNotContain("attestPushQualityGoldenCorpusV1")
            .doesNotContain("freezePushQualityGoldenCorpusV1")
            .doesNotContain("listPushQualityGoldenOverlapCandidatesV1")
            .doesNotContain("reviewPushQualityGoldenOverlapCandidateV1")
            .doesNotContain("PushQualityGoldenCorpusImportV1")
            .doesNotContain("PushQualityGoldenCorpusAttestationV1")
            .doesNotContain("PushQualityGoldenFrozenCorpusV1")
            .doesNotContain("PushQualityGoldenOverlapCandidateV1")
            .doesNotContain("PushQualityGoldenOverlapDecisionV1");
        assertThat(operationJournal)
            .doesNotContain("golden-corpus-import")
            .doesNotContain("golden-overlap-review")
            .doesNotContain("golden-corpus-attest")
            .doesNotContain("golden-corpus-freeze");
        assertThat(annotationService).doesNotContain("readGoldenSource");
        assertThat(annotationRepository)
            .doesNotContain("push_quality_golden_source_items")
            .doesNotContain("push_quality_golden_programs")
            .doesNotContain("push_quality_golden_program_participants");
        assertThat(startupValidator)
            .doesNotContain("push_quality_golden_source_items")
            .contains("push_quality_golden_historical_source_facts");
    }
}
