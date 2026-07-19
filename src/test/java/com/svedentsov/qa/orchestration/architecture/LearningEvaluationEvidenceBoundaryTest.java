package com.svedentsov.qa.orchestration.architecture;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LearningEvaluationEvidenceBoundaryTest {

    private static final Path SERVICE = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/AgentLearningEvaluationService.java");
    private static final Path ADAPTER = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/postrun/"
                    + "PostRunImmutableEvidencePackageQueryAdapter.java");
    private static final Path EVIDENCE_GATE = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/AgentLearningEvidencePackageGate.java");
    private static final Path INPUT_GATE = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/AgentLearningEvaluationInputGate.java");
    private static final Path RECEIPT_GATE = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/"
                    + "AgentLearningTrustedEvaluationReceiptGate.java");
    private static final Path RESULT_ASSEMBLER = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/"
                    + "AgentLearningEvaluationResultAssembler.java");

    @Test
    void learningReadsFrozenPostRunEvidenceOnlyThroughNeutralContract() throws Exception {
        String service = Files.readString(SERVICE);
        String adapter = Files.readString(ADAPTER);
        String evidenceGate = Files.readString(EVIDENCE_GATE);

        assertThat(service)
                .contains("AgentLearningEvidencePackageGate")
                .doesNotContain("runtime.postrun");
        assertThat(evidenceGate).contains("ImmutableEvidencePackageQueryPort");
        assertThat(adapter)
                .contains("implements ImmutableEvidencePackageQueryPort")
                .contains("store.findByPackageId");
    }

    @Test
    void positiveDeltaRequiresTrustedReceiptAndDeterministicIdentity() throws Exception {
        String service = Files.readString(SERVICE);
        String receiptGate = Files.readString(RECEIPT_GATE);

        assertThat(service)
                .contains("OrchestrationIdSource", "OrchestrationTimeSource")
                .doesNotContain("Instant.now()", "UUID.randomUUID()");
        assertThat(receiptGate)
                .contains("trusted_evaluation_receipt_unavailable")
                .contains("verifiers.isEmpty()");
    }

    @Test
    void coordinatorHasBoundedSizeAndDelegatesDetailedChecksAndMapping() throws Exception {
        String service = Files.readString(SERVICE);

        assertThat(Files.readAllLines(SERVICE)).hasSizeLessThanOrEqualTo(650);
        assertThat(service)
                .contains("AgentLearningEvidencePackageGate")
                .contains("AgentLearningEvaluationInputGate")
                .contains("AgentLearningEvaluationResultAssembler")
                .doesNotContain("baselineOutputHash", "evaluationReceiptHash", "immutable_evidence_package_");
        assertThat(Files.readString(INPUT_GATE)).contains("mixed_model_or_executable_versions");
        assertThat(Files.readString(RESULT_ASSEMBLER)).contains("AgentLearningEvaluationRun assemble");
    }
}
