package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class RegressionMigrationContractTest {

    @Test
    void v364StoresImmutableExactlyBoundAssessmentsAndCiReceipts() throws IOException {
        String sql = resource("/db/migration/V364__Create_impact_regression_journey.sql")
            .toLowerCase(Locale.ROOT);

        assertThat(sql)
            .contains("create table if not exists agent_workspace_regression_assessments")
            .contains("create table if not exists agent_workspace_regression_ci_receipts")
            .contains("references agent_task_workspaces(id) on delete restrict")
            .contains("references agent_workspace_regression_assessments(journey_id) on delete restrict")
            .contains("evaluation_status = 'not_evaluated'")
            .contains("recall_basis_points is null and precision_basis_points is null")
            .contains("document_hash = encode(digest(convert_to(assessment_json, 'utf8'), 'sha256'), 'hex')")
            .contains("document_hash = encode(digest(convert_to(receipt_json, 'utf8'), 'sha256'), 'hex')")
            .contains("p_document_json is null")
            .contains("assessment.plan_status <> 'ready'")
            .contains("assessment.diff_snapshot_hash <> p_diff_snapshot_hash")
            .contains("assessment.base_commit <> p_base_commit")
            .contains("assessment.head_commit <> p_head_commit")
            .contains("assessment.plan_hash <> p_plan_hash")
            .contains("assessment.selected_test_set_hash <> p_selected_hash")
            .contains("before update on agent_workspace_regression_assessments")
            .contains("before delete on agent_workspace_regression_assessments")
            .contains("before update on agent_workspace_regression_ci_receipts")
            .contains("before delete on agent_workspace_regression_ci_receipts")
            .contains("is append-only")
            .doesNotContain("on delete cascade", "on conflict do update");
    }

    @Test
    void v384ClosesNullAndPartialJsonBindingBypasses() throws IOException {
        String sql = resource("/db/migration/V384__Harden_impact_regression_json_bindings.sql")
            .toLowerCase(Locale.ROOT);

        assertThat(sql)
            .contains("drop constraint if exists chk_workspace_regression_document_binding")
            .contains("drop constraint if exists chk_workspace_regression_ci_document_binding")
            .contains("jsonb_typeof(assessment_json::jsonb) = 'object'")
            .contains("assessment_json::jsonb ->> 'idempotencykey' = idempotency_key")
            .contains("{diff,repositoryid}")
            .contains("{diff,base,commithash}")
            .contains("{diff,head,commithash}")
            .contains("{evaluation,recall,evaluated}")
            .contains("{evaluation,precision,evaluated}")
            .contains("jsonb_typeof(receipt_json::jsonb) = 'object'")
            .contains("{handle,requestbindinghash}")
            .contains("{binding,ciconfigurationhash}")
            .contains("jsonb_typeof(receipt_json::jsonb -> 'executedtestids') = 'array'")
            .contains("jsonb_typeof(receipt_json::jsonb -> 'evidence') = 'array'")
            .contains("@.kind == \"ci_run\"")
            .contains("@.integrity == \"verified\"")
            .contains("@.contenthash == $digest")
            .contains("jsonb_build_object('digest', result_digest)")
            .contains(") is true);");
    }

    private String resource(String path) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
