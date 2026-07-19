package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class PostRunEvidencePackageMigrationContractTest {

    @Test
    void migrationFreezesEvidenceAndRejectsUnverifiedCandidateBindings() throws Exception {
        String sql;
        try (InputStream stream = getClass().getResourceAsStream(
                "/db/migration/V360__Freeze_post_run_evidence_packages.sql")) {
            assertThat(stream).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS agent_post_run_evidence_packages")
                .contains("CREATE TABLE IF NOT EXISTS agent_post_run_evidence_items")
                .contains("CONSTRAINT ux_agent_post_run_evidence_review UNIQUE (review_id)")
                .contains("production_eligible = (")
                .contains("CREATE TRIGGER trg_immutable_agent_post_run_evidence_packages")
                .contains("CREATE TRIGGER trg_immutable_agent_post_run_evidence_items")
                .contains("CREATE TRIGGER trg_protect_post_run_review_evidence_decision")
                .contains("CREATE TRIGGER trg_validate_learning_candidate_evidence_binding")
                .contains("candidate evidence package has not passed the bound review gate")
                .contains("candidate scope or trajectory does not match its evidence review")
                .contains("candidate evidence items are duplicated, foreign or unverified")
                .contains("'NOT_EVALUATED'")
                .contains("execution_provenance")
                .contains("excluded_from_learning");
    }
}
