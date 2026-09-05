package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorReviewFeedbackV767MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V767__Add_push_evaluator_review_feedback.sql"
    );

    @Test
    void feedbackIsProjectScopedAppendOnlyAndManyToMany() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("CREATE TABLE push_evaluator_review_feedback")
            .contains("REFERENCES test_case_projects(id) ON DELETE RESTRICT")
            .contains("sentiment IN ('LIKE', 'DISLIKE')")
            .contains("CREATE TABLE push_evaluator_review_feedback_links")
            .contains("PRIMARY KEY (feedback_id, evaluator_code)")
            .contains("REFERENCES push_evaluator_template_versions(id, evaluator_code)")
            .contains("UNIQUE (supersedes_feedback_id)")
            .contains("BEFORE UPDATE OR DELETE ON push_evaluator_review_feedback")
            .contains("BEFORE UPDATE OR DELETE ON push_evaluator_review_feedback_links")
            .contains("GRANT SELECT, INSERT ON TABLE push_evaluator_review_feedback")
            .contains("GRANT SELECT, INSERT ON TABLE push_evaluator_review_feedback_links")
            .doesNotContain("GRANT UPDATE", "GRANT DELETE");
    }
}
