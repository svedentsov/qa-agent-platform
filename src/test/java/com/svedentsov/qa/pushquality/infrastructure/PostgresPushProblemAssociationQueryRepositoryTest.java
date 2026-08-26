package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.OccurrenceFacts;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushProblemAssociationQueryRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "73000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
        "73000000-0000-0000-0000-000000000002"
    );
    private static final UUID RUN_ONE = UUID.fromString(
        "73000000-0000-0000-0000-000000000011"
    );
    private static final UUID RUN_TWO = UUID.fromString(
        "73000000-0000-0000-0000-000000000012"
    );
    private static final UUID RUN_TWO_ROW_THREE = UUID.fromString(
        "73000000-0000-0000-0000-000000000023"
    );

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_push_problem_associations")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushProblemAssociationQueryRepository repository;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            createSchema(statement);
            seed(statement);
        }
        DatabaseClient database = DatabaseClient.create(ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        ));
        repository = new PostgresPushProblemAssociationQueryRepository(
            database,
            new ObjectMapper().findAndRegisterModules()
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void aggregatesCanonicalPairsWithPairSpecificEligibility() {
        AggregateFacts facts = repository.aggregate(
            PROJECT_ID,
            List.of(RUN_ONE, RUN_TWO),
            RUN_TWO,
            Set.of(),
            BigDecimal.valueOf(95)
        ).block();

        assertThat(facts).isNotNull();
        assertThat(facts.compatibleBindings()).isTrue();
        assertThat(facts.rowObservations()).isEqualTo(6);
        assertThat(facts.expectedResults()).isEqualTo(12);
        assertThat(facts.observedResults()).isEqualTo(11);
        assertThat(facts.eligibleResults()).isEqualTo(11);
        assertThat(facts.evaluators()).extracting(value -> value.evaluatorCode())
            .containsExactly("E101", "E102");
        assertThat(facts.evaluators().get(0).problemRows()).isEqualTo(5);
        assertThat(facts.evaluators().get(1).problemRows()).isEqualTo(3);

        assertThat(facts.pairs()).singleElement().satisfies(pair -> {
            assertThat(pair.leftOrdinal()).isZero();
            assertThat(pair.rightOrdinal()).isEqualTo(1);
            assertThat(pair.eligibleRows()).isEqualTo(5);
            assertThat(pair.leftProblemRows()).isEqualTo(4);
            assertThat(pair.rightProblemRows()).isEqualTo(3);
            assertThat(pair.coAffectedRows()).isEqualTo(2);
            assertThat(pair.unionProblemRows()).isEqualTo(5);
            assertThat(pair.supportRuns()).isEqualTo(2);
        });
    }

    @Test
    void occurrencePageKeepsReasonsLazyAndReportsMissingResults() {
        OccurrenceFacts facts = repository.findOccurrences(
            PROJECT_ID,
            List.of(RUN_ONE, RUN_TWO),
            "E101",
            "E102",
            Set.of(),
            BigDecimal.valueOf(95),
            0,
            25
        ).block();

        assertThat(facts).isNotNull();
        assertThat(facts.totalItems()).isEqualTo(2);
        assertThat(facts.items()).hasSize(2)
            .allSatisfy(item -> {
                assertThat(item.rowNumber()).isEqualTo(2);
                assertThat(item.leftResult().problemBasis())
                    .containsExactly("LOW_SCORE");
                assertThat(item.rightResult().problemBasis())
                    .containsExactly("LOW_SCORE");
                assertThat(item.leftResult().reason()).isEqualTo("low E101");
            });
        assertThat(facts.runs()).hasSize(2)
            .extracting(value -> value.coAffectedRows())
            .containsOnly(1L);
        assertThat(facts.rightExcludedStatusCounts())
            .containsEntry("MISSING", 1L);
    }

    private static void createSchema(Statement statement) throws SQLException {
        statement.executeUpdate("""
            CREATE TABLE push_evaluation_profiles (
                id uuid PRIMARY KEY,
                project_id uuid NOT NULL,
                name text NOT NULL
            );
            CREATE TABLE push_quality_product_runs_v1 (
                id uuid PRIMARY KEY,
                project_id uuid NOT NULL,
                profile_id uuid,
                profile_version integer,
                run_type text NOT NULL,
                preflight_summary_json jsonb NOT NULL DEFAULT '{}'::jsonb,
                source_artifact_uri text,
                completed_at timestamptz,
                updated_at timestamptz NOT NULL,
                config_fingerprint text,
                status text NOT NULL,
                input_snapshot_json jsonb NOT NULL DEFAULT '{}'::jsonb
            );
            CREATE TABLE push_evaluator_template_definitions (
                evaluator_code text PRIMARY KEY,
                label text,
                description text
            );
            CREATE TABLE push_evaluation_rows (
                id uuid PRIMARY KEY,
                project_id uuid NOT NULL,
                run_id uuid NOT NULL,
                row_number integer NOT NULL,
                latest_row_evaluation_id uuid,
                system_verdict text,
                effective_verdict text,
                content_visibility text NOT NULL,
                display_metrics_json jsonb NOT NULL DEFAULT '{}'::jsonb
            );
            CREATE TABLE push_evaluation_findings (
                project_id uuid NOT NULL,
                run_id uuid NOT NULL,
                row_id uuid NOT NULL,
                rule_code text NOT NULL,
                verification_status text NOT NULL
            );
            CREATE FUNCTION push_quality_product_row_snapshots_v1(
                p_project_id uuid,
                p_run_id uuid,
                p_review_cutoff timestamptz DEFAULT NULL
            ) RETURNS TABLE (
                row_id uuid,
                row_number integer,
                latest_row_evaluation_id uuid,
                system_verdict text,
                effective_verdict text,
                content_visibility text,
                display_metrics_json jsonb
            ) LANGUAGE sql STABLE AS $function$
                SELECT row.id,
                       row.row_number,
                       row.latest_row_evaluation_id,
                       row.system_verdict,
                       row.effective_verdict,
                       row.content_visibility,
                       row.display_metrics_json
                  FROM push_evaluation_rows row
                 WHERE row.project_id = p_project_id
                   AND row.run_id = p_run_id
                 ORDER BY row.row_number, row.id
            $function$;
            """);
    }

    private static void seed(Statement statement) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_evaluation_profiles (id, project_id, name)
            VALUES ('%s', '%s', 'Push Quality v3.2');
            INSERT INTO push_evaluator_template_definitions (
                evaluator_code, label, description
            ) VALUES
                ('E101', 'Наркотики', 'Запрещённый контент'),
                ('E102', 'Оружие', 'Опасные товары');
            """.formatted(PROFILE_ID, PROJECT_ID));

        String bindings = """
            {"profileRuntime":{"evaluatorPublication":{"bindings":[
              {"evaluatorCode":"E101","evaluatorVersion":1,
               "evaluatorVersionId":"version-e101","familyCode":"ETHICS"},
              {"evaluatorCode":"E102","evaluatorVersion":1,
               "evaluatorVersionId":"version-e102","familyCode":"ETHICS"}
            ]}}}
            """;
        statement.executeUpdate("""
            INSERT INTO push_quality_product_runs_v1 (
                id, project_id, profile_id, profile_version, run_type,
                preflight_summary_json, source_artifact_uri, completed_at,
                updated_at, config_fingerprint, status, input_snapshot_json
            ) VALUES
                ('%s', '%s', '%s', 3, 'INITIAL',
                 '{"sourceFilename":"one.csv"}', NULL,
                 '2026-08-20T10:00:00Z', '2026-08-20T10:01:00Z',
                 'same-config', 'COMPLETED', $json$%s$json$::jsonb),
                ('%s', '%s', '%s', 3, 'FULL_RESCORE',
                 '{"sourceFilename":"two.csv"}', NULL,
                 '2026-08-21T10:00:00Z', '2026-08-21T10:01:00Z',
                 'same-config', 'COMPLETED', $json$%s$json$::jsonb);
            """.formatted(
                RUN_ONE, PROJECT_ID, PROFILE_ID, bindings,
                RUN_TWO, PROJECT_ID, PROFILE_ID, bindings
            ));

        insertRow(statement, RUN_ONE, 1, 31, results(80, 100, false, true));
        insertRow(statement, RUN_ONE, 2, 32, results(80, 80, false, true));
        insertRow(statement, RUN_ONE, 3, 33, results(100, 80, true, true));
        insertRow(statement, RUN_TWO, 1, 41, results(80, 100, false, true));
        insertRow(statement, RUN_TWO, 2, 42, results(80, 80, false, true));
        insertRow(statement, RUN_TWO, 3, 43, results(100, 100, false, false));

        statement.executeUpdate("""
            INSERT INTO push_evaluation_findings (
                project_id, run_id, row_id, rule_code, verification_status
            ) VALUES ('%s', '%s', '%s', 'E101', 'VERIFIED');
            """.formatted(PROJECT_ID, RUN_TWO, RUN_TWO_ROW_THREE));
    }

    private static void insertRow(
        Statement statement,
        UUID runId,
        int rowNumber,
        int suffix,
        String evaluatorResults
    ) throws SQLException {
        UUID rowId = runId.equals(RUN_TWO) && rowNumber == 3
            ? RUN_TWO_ROW_THREE
            : UUID.fromString(
                "73000000-0000-0000-0000-0000000000" + suffix
            );
        UUID evaluationId = UUID.fromString(
            "73000000-0000-0000-0000-0000000001" + suffix
        );
        statement.executeUpdate("""
            INSERT INTO push_evaluation_rows (
                id, project_id, run_id, row_number,
                latest_row_evaluation_id, system_verdict, effective_verdict,
                content_visibility, display_metrics_json
            ) VALUES (
                '%s', '%s', '%s', %d, '%s', 'REVIEW', 'REVIEW',
                'AVAILABLE', $json${"evaluatorResults":%s}$json$::jsonb
            );
            """.formatted(
                rowId,
                PROJECT_ID,
                runId,
                rowNumber,
                evaluationId,
                evaluatorResults
            ));
    }

    private static String results(
        int leftScore,
        int rightScore,
        boolean leftEvidence,
        boolean includeRight
    ) {
        String left = """
            {"evaluatorCode":"E101","executionStatus":"COMPLETED",
             "applicability":"APPLICABLE","scoreGroupId":"1.1",
             "score":%d,"reason":"%s","evidence":%s}
            """.formatted(
                leftScore,
                leftScore < 95 ? "low E101" : "pass E101",
                leftEvidence ? "[{\"field\":\"title\"}]" : "[]"
            ).strip();
        if (!includeRight) {
            return "[" + left + "]";
        }
        String right = """
            {"evaluatorCode":"E102","executionStatus":"COMPLETED",
             "applicability":"APPLICABLE","scoreGroupId":"1.1",
             "score":%d,"reason":"%s","evidence":[]}
            """.formatted(
                rightScore,
                rightScore < 95 ? "low E102" : "pass E102"
            ).strip();
        return "[" + left + "," + right + "]";
    }
}
