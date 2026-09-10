package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Drift checks complement PostgreSQL admission, worker and publication tests. */
@Tag("push-quality-architecture")
class PushProductionScopeArchitectureTest {
    @Test void everyProductionProjectionUsesTheSameServerOwnedScope() throws Exception {
        for (String file : List.of("PostgresPushMetricQueryRepository", "PostgresPushAgentOpsScorecardQueryRepository",
                "PostgresPushAgentOpsPublicationRepository", "PostgresPushEvaluationWorkRepository")) {
            assertThat(source(file)).as(file).contains("public.push_quality_execution_scope_v1(", "= 'PRODUCTION'");
        }
        String publication = source("PostgresPushAgentOpsPublicationRepository");
        assertThat(publication.substring(publication.indexOf("private Mono<ScorecardBinding> persistScorecard"),
                publication.indexOf("private Mono<Void> persistMetric")))
            .contains("WHERE public.push_quality_execution_scope_v1(:projectId,:runId) = 'PRODUCTION'");
    }

    @Test void spendNeverDropsTestsCancelledRunsOrUnresolvedCalls() throws Exception {
        String spend = source("PostgresPushProjectSemanticBudgetRepository");
        assertThat(spend).contains("public.push_quality_execution_scope_v1(run.project_id,run.id) AS scope",
            "COUNT(DISTINCT card.id)=1", "COUNT(*) FILTER(WHERE cost IS NULL)", "('TOTAL')");
        assertThat(spend).doesNotContain("= 'PRODUCTION'", "run.status =", "run.deleted_at", "run.source_expires_at",
            "push_quality_product_runs", "SUM(attribution.");
    }

    @Test void scopeIsImmutableBeforeAdmissionAndIndependentOfOutcomeOrRetention() throws Exception {
        String migration = Files.readString(Path.of("src/main/resources/db/migration/V786__Isolate_test_execution_from_production_metrics.sql"));
        String scope = migration.substring(migration.indexOf("-- BEGIN EXECUTION SCOPE FUNCTION"),migration.indexOf("-- END EXECUTION SCOPE FUNCTION"));
        assertThat(scope).contains("SECURITY INVOKER", "run.evaluator_test_run_id IS NOT NULL", "run.dataset_test_run_id IS NOT NULL",
            "test.project_id=run.project_id", "test.operational_run_id=run.id", "run.project_id=p_project_id AND run.id=p_run_id");
        assertThat(scope).doesNotContain("run_type", "status", "deleted_at", "source_state", "evidence_role", "campaign_context", "owner_id");
        assertThat(migration).contains("OLD.status<>'UPLOADED'", "OLD.started_at IS NOT NULL", "Dataset test is no longer admitted",
            "Test execution cannot publish a production quality scorecard", "BEFORE INSERT OR UPDATE OF project_id,run_id");
        assertThat(migration).doesNotContain("CREATE OR REPLACE VIEW push_quality_product_runs", "SECURITY DEFINER", "DELETE FROM", "TRUNCATE");
    }

    private static String source(String name) throws Exception {
        return Files.readString(Path.of("src/main/java/com/svedentsov/qa/pushquality/infrastructure",name+".java"));
    }
}
