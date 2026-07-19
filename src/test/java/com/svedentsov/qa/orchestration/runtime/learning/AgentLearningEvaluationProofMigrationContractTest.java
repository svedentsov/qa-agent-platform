package com.svedentsov.qa.orchestration.runtime.learning;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AgentLearningEvaluationProofMigrationContractTest {

    @Test
    void migrationFreezesCandidateArtifactDatasetAndPositiveResult() throws Exception {
        String sql;
        try (InputStream stream = getClass().getResourceAsStream(
                "/db/migration/V372__Freeze_agent_learning_evaluation_proofs.sql")) {
            assertThat(stream).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS agent_learning_candidate_revisions")
                .contains("CREATE TABLE IF NOT EXISTS agent_learning_evaluation_sets")
                .contains("frozen_candidate_revision_id")
                .contains("candidate_artifact_verification_status = 'VERIFIED'")
                .contains("confidence_lower_bound >= minimum_score_delta")
                .contains("CREATE TRIGGER trg_immutable_agent_learning_candidate_revisions")
                .contains("CREATE TRIGGER trg_immutable_agent_learning_evaluation_sets")
                .contains("CREATE TRIGGER trg_immutable_agent_learning_evaluation_runs")
                .contains("evaluated learning candidate identity is immutable")
                .contains("learning evaluation set contains duplicates, poisoned data, scope leakage or incomplete versions")
                .contains("positive evaluation proof does not match frozen candidate or evaluation set")
                .contains("'NOT_EVALUATED'");
    }
}
