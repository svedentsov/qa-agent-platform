package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushGoldenAiExecutionRepositoryContractTest {

    private static final Path ROOT = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/evaluatorquality"
    );

    @Test
    void derivesSubjectHashesAndRecordsEveryLifecycleOperationBeforeDml()
        throws Exception {
        String corpus = read("infrastructure",
            "PostgresPushGoldenDatasetRepository.java");
        String annotation = read("infrastructure",
            "PostgresPushGoldenDatasetAnnotationRepository.java");

        assertThat(corpus).contains(
            "push_quality_golden_record_ai_execution_v771(",
            "\"FREEZE_REGISTRY\"", "\"IMPORT_CORPUS\"",
            "\"REVIEW_OVERLAP\"", "\"ATTEST_CORPUS\"",
            "\"FREEZE_CORPUS\"", "jsonHash(",
            "registryExecutionOutputHash(", "sourceManifestHash(",
            "SELECT registry_hash AS value"
        );
        assertThat(annotation).contains(
            "push_quality_golden_record_ai_execution_v771(",
            "\"START_WAVE\"", "\"SUBMIT_VOTE\"",
            "\"ADJUDICATE\"", "\"ASSESS_READINESS\"",
            "push_quality_golden_ai_vote_hash_v771("
        );
        assertThat(corpus.indexOf("effectiveImport("))
            .isLessThan(corpus.indexOf("importCorpusOnce(effective)"));
        assertThat(annotation.indexOf("recordVoteExecution("))
            .isLessThan(annotation.indexOf(
                ".then(insertVote(assignment, effective))"
            ));
    }

    @Test
    void rejectsWrongGrantsAndUsesOnlyNonInteractiveServicePrincipals()
        throws Exception {
        for (String source : List.of(
            read("infrastructure",
                "PostgresPushGoldenDatasetRepository.java"),
            read("infrastructure",
                "PostgresPushGoldenDatasetAnnotationRepository.java")
        )) {
            assertThat(source).contains(
                "grant_row.workflow_role = :requiredRole",
                "participant.ai_principal_grant_id = grant_row.id",
                "principal.account_type = 'SERVICE'",
                "principal.identity_source = 'SERVICE'",
                "NOT principal.interactive_login_allowed",
                "GOLDEN_DATASET_AI_PRINCIPAL_GRANT_INVALID"
            );
        }
        assertThat(read("infrastructure",
            "PostgresPushGoldenDatasetRepository.java"))
            .doesNotContainPattern(
                "push_quality_golden_ai_principal_grants\\s+grant\\b"
            );
    }

    @Test
    void publicEnvelopeCannotAssertOutputHashOrExecutionSnapshot()
        throws Exception {
        String envelope = read("application", "PushGoldenAiExecution.java");
        String api = read("api", "PushGoldenAiExecutionV1.java");
        assertThat(envelope).doesNotContain(
            "String outputHash", "JsonNode executionSnapshot"
        );
        assertThat(api).doesNotContain(
            "String outputHash", "JsonNode executionSnapshot"
        );
    }

    @Test
    void controlEvidenceRequiresACompleteExactRunBeforeSuccessorAdmission()
        throws Exception {
        String release = read(
            "infrastructure", "PostgresPushGoldenNativePublicationRepository.java"
        );

        assertThat(release).contains(
            "native.run_id=:pipeline",
            "native.candidate_id=:candidate",
            "native.state='RUNNING'",
            "run.purpose='HELD_OUT' AND run.status='COMPLETED'",
            "run.item_count=native.required_count",
            "run.completed_item_count=run.item_count AND run.failed_item_count=0",
            "run.metrics->>'completedItems'",
            "run.metrics->>'failedItems'",
            "run.metrics->'evaluators'->candidate.evaluator_code->>'evaluated'",
            "JOIN push_quality_dataset_test_run_bindings binding",
            "WHERE exact_binding.run_id=run.id)=1",
            "proof.control_dataset_id=successor.control_dataset_id",
            "proof.control_revision_id=successor.control_revision_id",
            "successor.control_run_id=:run"
        );
        assertThat(release).doesNotContain("run.status IN ('COMPLETED','PARTIAL')", "decideAi", "publishManifest");
    }

    private static String read(String directory, String file)
        throws Exception {
        return Files.readString(ROOT.resolve(directory).resolve(file));
    }
}
