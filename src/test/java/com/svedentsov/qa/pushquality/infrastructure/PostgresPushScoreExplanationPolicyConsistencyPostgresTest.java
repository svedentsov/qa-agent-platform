package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushScoreExplanationPolicyConsistencyPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "77000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
        "77000000-0000-0000-0000-000000000002"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "77000000-0000-0000-0000-000000000003"
    );
    private static final String POLICY_DIGEST = "d".repeat(64);
    private static final String FORMULA_DIGEST = "f".repeat(64);

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("push_score_explanation_policy")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void prepareSchema() throws SQLException {
        POSTGRES.start();
        execute("""
            CREATE TABLE push_evaluation_profiles (
                id uuid,
                project_id uuid,
                version integer,
                thresholds_json jsonb
            );
            CREATE TABLE push_evaluator_profile_publications (
                project_id uuid,
                profile_id uuid,
                profile_version integer
            );
            CREATE TABLE push_evaluation_runs (
                id uuid,
                project_id uuid,
                status text,
                total_score numeric,
                verdict text,
                total_rows integer,
                partial_failure_count integer,
                score_formula_result_json jsonb,
                input_snapshot_json jsonb,
                profile_id uuid,
                profile_version integer
            );
            CREATE TABLE push_evaluation_state_events (
                project_id uuid,
                run_id uuid,
                reason_code text,
                sequence_number bigint,
                metadata_json jsonb
            );
            CREATE TABLE push_evaluation_rows (
                id uuid,
                project_id uuid,
                run_id uuid,
                quality_score numeric,
                system_verdict text,
                effective_verdict text,
                max_severity text,
                requires_human_review boolean,
                semantic_state text,
                display_metrics_json jsonb,
                initial_row_evaluation_id uuid,
                latest_row_evaluation_id uuid
            );
            CREATE TABLE push_row_evaluations (
                id uuid,
                project_id uuid,
                source_run_id uuid,
                source_row_id uuid,
                execution_kind text
            );
            CREATE TABLE push_semantic_stage_attempts (
                id uuid,
                project_id uuid,
                row_evaluation_id uuid,
                status text,
                input_tokens bigint,
                output_tokens bigint,
                latency_millis bigint
            )
            """);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @BeforeEach
    void seedCanonicalPolicyRun() throws SQLException {
        execute("""
            TRUNCATE push_semantic_stage_attempts,
                     push_evaluation_rows,
                     push_evaluation_state_events,
                     push_evaluation_runs,
                     push_evaluator_profile_publications,
                     push_evaluation_profiles
            """);
        execute(seedSql());
    }

    @Test
    void acceptsCanonicalPolicyFactsAndHumanEffectiveOverride()
        throws SQLException {
        Consistency consistency = consistency();

        assertThat(consistency.row()).isTrue();
        assertThat(consistency.batch()).isTrue();
        assertThat(consistency.persistedRows()).isEqualTo(1);
    }

    @Test
    void acceptsCanonicalBlockingFloorAndBatchVerdict() throws SQLException {
        execute("""
            UPDATE push_evaluation_profiles
               SET thresholds_json = thresholds_json || jsonb_build_object(
                   'decisionPolicy', jsonb_build_object(
                       'snapshotVersion',
                           'push-score-decision-policy-snapshot-v1',
                       'policyDigest', repeat('d', 64),
                       'definition', jsonb_build_object(
                           'rowVerdictBands', jsonb_build_array(
                               jsonb_build_object(
                                   'verdict', 'REVIEW',
                                   'minInclusive', 0,
                                   'maxExclusive', 0.65
                               ),
                               jsonb_build_object(
                                   'verdict', 'WARN',
                                   'minInclusive', 0.65,
                                   'maxExclusive', 0.8
                               ),
                               jsonb_build_object(
                                   'verdict', 'PASS',
                                   'minInclusive', 0.8,
                                   'maxInclusive', 1
                               )
                           ),
                           'batchPolicy', jsonb_build_object(
                               'minimumScore', 0
                           ),
                           'floorRules', jsonb_build_array(
                               jsonb_build_object(
                                   'scope', 'EVALUATOR',
                                   'targets', jsonb_build_array('CHECK_POLICY'),
                                   'minimumScore', 0.95,
                                   'operator', 'GREATER_THAN_OR_EQUAL',
                                   'onBreach', 'REVIEW',
                                   'allowAdvisory', false,
                                   'hardGate', true
                               )
                           )
                       )
                   )
               );
            UPDATE push_evaluation_runs
               SET verdict = 'BLOCK';
            UPDATE push_evaluation_rows
               SET system_verdict = 'BLOCK',
                   effective_verdict = 'BLOCK',
                   requires_human_review = false,
                   display_metrics_json = jsonb_set(
                       display_metrics_json,
                       '{decisionPolicyOutcome}',
                       jsonb_build_object(
                           'policySnapshotVersion',
                               'push-score-decision-policy-snapshot-v1',
                           'policyDigest', repeat('d', 64),
                           'observedScore', 0.9,
                           'scoreBandVerdict', 'PASS',
                           'policyVerdict', 'BLOCK',
                           'incompleteActionApplied', false,
                           'floorEvaluations', jsonb_build_array(
                               jsonb_build_object(
                                   'scope', 'EVALUATOR',
                                   'target', 'CHECK_POLICY',
                                   'evaluatorVersionId', null,
                                   'minimumScore', 0.95,
                                   'operator', 'GREATER_THAN_OR_EQUAL',
                                   'observedScore', 0.9,
                                   'action', 'REVIEW',
                                   'state', 'BREACHED',
                                   'advisory', false,
                                   'hardGate', true
                               )
                           ),
                           'firedFloors', jsonb_build_array(
                               jsonb_build_object(
                                   'scope', 'EVALUATOR',
                                   'target', 'CHECK_POLICY',
                                   'evaluatorVersionId', null,
                                   'minimumScore', 0.95,
                                   'operator', 'GREATER_THAN_OR_EQUAL',
                                   'observedScore', 0.9,
                                   'action', 'REVIEW',
                                   'state', 'BREACHED',
                                   'advisory', false,
                                   'hardGate', true
                               )
                           ),
                           'decisionSources', jsonb_build_array(
                               'SCORE_BAND',
                               'EVALUATOR_FLOOR',
                               'PROFILE_HARD_GATE'
                           ),
                           'finalVerdict', 'BLOCK',
                           'semanticIncomplete', false,
                           'semanticReviewRequired', false,
                           'findingRequiresHumanReview', false,
                           'maximumFindingSeverity', null,
                           'deterministicCriticalHardGateCount', 0
                       )
                   );
            UPDATE push_evaluation_state_events
               SET metadata_json = jsonb_set(
                   metadata_json,
                   '{decisionPolicyOutcome}',
                   jsonb_build_object(
                       'policySnapshotVersion',
                           'push-score-decision-policy-snapshot-v1',
                       'policyDigest', repeat('d', 64),
                       'observedScore', 0.9,
                       'minimumScore', 0,
                       'inheritedWorstRowVerdict', 'BLOCK',
                       'partialFailureActionApplied', false,
                       'incompleteAuditActionApplied', false,
                       'belowMinimumActionApplied', false,
                       'policyVerdict', 'BLOCK',
                       'decisionSources', jsonb_build_array(
                           'WORST_ROW_VERDICT'
                       )
                   )
               )
            """);

        Consistency consistency = consistency();
        assertThat(consistency.row()).isTrue();
        assertThat(consistency.batch()).isTrue();
        assertThat(consistency.persistedRows()).isEqualTo(1);
    }

    @Test
    void acceptsCanonicalUnavailableRowAndBatchProvenance()
        throws SQLException {
        execute("""
            UPDATE push_evaluation_rows
               SET system_verdict = 'REVIEW',
                   effective_verdict = 'REVIEW',
                   requires_human_review = true,
                   semantic_state = 'PARTIAL',
                   display_metrics_json = jsonb_set(
                       jsonb_set(
                           jsonb_set(
                               jsonb_set(
                                   display_metrics_json,
                                   '{scoreFormulaResult,state}',
                                   to_jsonb('UNAVAILABLE'::text)
                               ),
                               '{scoreFormulaResult,score}',
                               'null'::jsonb
                           ),
                           '{scoreFormulaResult,displayScore}',
                           'null'::jsonb
                       ),
                       '{decisionPolicyOutcome}',
                       jsonb_build_object(
                           'policySnapshotVersion',
                               'push-score-decision-policy-snapshot-v1',
                           'policyDigest', repeat('d', 64),
                           'observedScore', null,
                           'scoreBandVerdict', null,
                           'policyVerdict', 'REVIEW',
                           'incompleteActionApplied', true,
                           'floorEvaluations', '[]'::jsonb,
                           'firedFloors', '[]'::jsonb,
                           'decisionSources', jsonb_build_array(
                               'INCOMPLETE_RESULT',
                               'SEMANTIC_INCOMPLETE'
                           ),
                           'finalVerdict', 'REVIEW',
                           'semanticIncomplete', true,
                           'semanticReviewRequired', false,
                           'findingRequiresHumanReview', false,
                           'maximumFindingSeverity', null,
                           'deterministicCriticalHardGateCount', 0
                       )
                   );
            UPDATE push_evaluation_runs
               SET total_score = null,
                   verdict = 'REVIEW',
                   score_formula_result_json = jsonb_set(
                       jsonb_set(
                           jsonb_set(
                               jsonb_set(
                                   score_formula_result_json,
                                   '{state}',
                                   to_jsonb('UNAVAILABLE'::text)
                               ),
                               '{score}',
                               'null'::jsonb
                           ),
                           '{displayScore}',
                           'null'::jsonb
                       ),
                       '{incompleteRowCount}',
                       '1'::jsonb
                   ) || '{"unavailableRowCount":1}'::jsonb;
            UPDATE push_evaluation_state_events
               SET metadata_json = jsonb_set(
                   metadata_json,
                   '{decisionPolicyOutcome}',
                   jsonb_build_object(
                       'policySnapshotVersion',
                           'push-score-decision-policy-snapshot-v1',
                       'policyDigest', repeat('d', 64),
                       'observedScore', null,
                       'minimumScore', 0,
                       'inheritedWorstRowVerdict', 'REVIEW',
                       'partialFailureActionApplied', false,
                       'incompleteAuditActionApplied', true,
                       'belowMinimumActionApplied', false,
                       'policyVerdict', 'REVIEW',
                       'decisionSources', jsonb_build_array(
                           'WORST_ROW_VERDICT',
                           'INCOMPLETE_AUDIT'
                       )
                   )
               )
            """);

        Consistency consistency = consistency();
        assertThat(consistency.row()).isTrue();
        assertThat(consistency.batch()).isTrue();
    }

    @Test
    void rejectsTamperedRowFactsAndSources() throws SQLException {
        List<String> mutations = List.of(
            """
                UPDATE push_evaluation_rows
                   SET display_metrics_json = jsonb_set(
                       display_metrics_json,
                       '{decisionPolicyOutcome,finalVerdict}',
                       '"WARN"'::jsonb
                   )
                """,
            """
                UPDATE push_evaluation_rows
                   SET display_metrics_json = jsonb_set(
                       display_metrics_json,
                       '{scoreFormulaResult,score}',
                       '0.8'::jsonb
                   )
                """,
            """
                UPDATE push_evaluation_rows
                   SET display_metrics_json = jsonb_set(
                       display_metrics_json,
                       '{decisionPolicyOutcome,decisionSources}',
                       '["SCORE_BAND","SEMANTIC_INCOMPLETE"]'::jsonb
                   )
                """,
            """
                UPDATE push_evaluation_rows
                   SET display_metrics_json = jsonb_set(
                       jsonb_set(
                           display_metrics_json,
                           '{decisionPolicyOutcome,floorEvaluations}',
                           jsonb_build_array(jsonb_build_object(
                               'scope', 'EVALUATOR',
                               'target', 'CHECK_POLICY',
                               'evaluatorVersionId', null,
                               'minimumScore', 0.75,
                               'observedScore', 0.8,
                               'action', 'REVIEW',
                               'state', 'BREACHED',
                               'advisory', false
                           ))
                       ),
                       '{decisionPolicyOutcome,firedFloors}',
                       jsonb_build_array(jsonb_build_object(
                           'scope', 'EVALUATOR',
                           'target', 'CHECK_POLICY',
                           'evaluatorVersionId', null,
                           'minimumScore', 0.75,
                           'observedScore', 0.8,
                           'action', 'REVIEW',
                           'state', 'BREACHED',
                           'advisory', false
                       ))
                   )
                """
        );

        for (String mutation : mutations) {
            seedCanonicalPolicyRun();
            execute(mutation);
            assertThat(consistency().row()).as(mutation).isFalse();
        }
    }

    @Test
    void rejectsTamperedBatchFacts() throws SQLException {
        List<String> pathsAndValues = List.of(
            "policyVerdict|to_jsonb('WARN'::text)",
            "observedScore|'0.8'::jsonb",
            "minimumScore|'0.2'::jsonb",
            "partialFailureActionApplied|'true'::jsonb",
            "incompleteAuditActionApplied|'true'::jsonb",
            "inheritedWorstRowVerdict|to_jsonb('WARN'::text)"
        );

        for (String mutation : pathsAndValues) {
            seedCanonicalPolicyRun();
            String[] parts = mutation.split("\\|", 2);
            execute("""
                UPDATE push_evaluation_state_events
                   SET metadata_json = jsonb_set(
                       metadata_json,
                       '{decisionPolicyOutcome,%s}',
                       %s
                   )
                """.formatted(parts[0], parts[1]));
            assertThat(consistency().batch()).as(mutation).isFalse();
        }
    }

    private static Consistency consistency() throws SQLException {
        String sql = PostgresPushScoreExplanationRepository.AGGREGATE_SQL
            .replace(":projectId", "'" + PROJECT_ID + "'::uuid")
            .replace(":runId", "'" + RUN_ID + "'::uuid");
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return new Consistency(
                rows.getBoolean("decision_policy_outcomes_consistent"),
                rows.getBoolean(
                    "batch_decision_policy_outcome_consistent"
                ),
                rows.getInt("persisted_policy_outcome_count")
            );
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static String seedSql() {
        String policy = """
            {
              "snapshotVersion":"push-score-decision-policy-snapshot-v1",
              "policyDigest":"%s",
              "definition":{
                "rowVerdictBands":[
                  {"verdict":"REVIEW","minInclusive":0,
                   "maxExclusive":0.65},
                  {"verdict":"WARN","minInclusive":0.65,
                   "maxExclusive":0.8},
                  {"verdict":"PASS","minInclusive":0.8,
                   "maxInclusive":1}
                ],
                "batchPolicy":{"minimumScore":0}
              }
            }
            """.formatted(POLICY_DIGEST).replace("'", "''");
        String rowOutcome = """
            {
              "policySnapshotVersion":"push-score-decision-policy-snapshot-v1",
              "policyDigest":"%s",
              "observedScore":0.9,
              "scoreBandVerdict":"PASS",
              "policyVerdict":"PASS",
              "incompleteActionApplied":false,
              "floorEvaluations":[],
              "firedFloors":[],
              "decisionSources":["SCORE_BAND"],
              "finalVerdict":"PASS",
              "semanticIncomplete":false,
              "semanticReviewRequired":false,
              "findingRequiresHumanReview":false,
              "maximumFindingSeverity":null,
              "deterministicCriticalHardGateCount":0
            }
            """.formatted(POLICY_DIGEST).replace("'", "''");
        String batchOutcome = """
            {
              "policySnapshotVersion":"push-score-decision-policy-snapshot-v1",
              "policyDigest":"%s",
              "observedScore":0.9,
              "minimumScore":0,
              "inheritedWorstRowVerdict":"PASS",
              "partialFailureActionApplied":false,
              "incompleteAuditActionApplied":false,
              "belowMinimumActionApplied":false,
              "policyVerdict":"PASS",
              "decisionSources":["WORST_ROW_VERDICT"]
            }
            """.formatted(POLICY_DIGEST).replace("'", "''");
        String audit = """
            {
              "state":"COMPLETE",
              "formulaDigest":"%s",
              "score":0.9,
              "displayScore":90,
              "incompleteRowCount":0,
              "unavailableRowCount":0
            }
            """.formatted(FORMULA_DIGEST).replace("'", "''");
        String display = """
            {
              "scoreDefinitionVersion":"push-soft-score-v2",
              "thresholdVersion":"push-score-decision-policy-snapshot-v1",
              "hardGatePolicyVersion":"push-hard-gates-v1",
              "dimensions":{"quality":90},
              "deterministicHardGateCount":0,
              "evaluatorResults":[],
              "scoreFormulaResult":%s,
              "decisionPolicyOutcome":%s
            }
            """.formatted(audit, rowOutcome).replace("'", "''");
        return """
            INSERT INTO push_evaluation_profiles(
                id, project_id, version, thresholds_json
            ) VALUES (
                '%s', '%s', 47,
                jsonb_build_object(
                    'scoreFormula', jsonb_build_object(
                        'formulaDigest', '%s'
                    ),
                    'decisionPolicy', '%s'::jsonb
                )
            );
            INSERT INTO push_evaluation_runs(
                id, project_id, status, total_score, verdict, total_rows,
                partial_failure_count, score_formula_result_json,
                input_snapshot_json, profile_id, profile_version
            ) VALUES (
                '%s', '%s', 'COMPLETED', 90, 'PASS', 1, 0,
                '%s'::jsonb, '{}'::jsonb, '%s', 47
            );
            INSERT INTO push_evaluation_state_events(
                project_id, run_id, reason_code, sequence_number,
                metadata_json
            ) VALUES (
                '%s', '%s', 'BATCH_AGGREGATED', 1,
                jsonb_build_object(
                    'decisionPolicyOutcome', '%s'::jsonb
                )
            );
            INSERT INTO push_evaluation_rows(
                id, project_id, run_id, quality_score, system_verdict,
                effective_verdict, max_severity, requires_human_review,
                semantic_state, display_metrics_json,
                initial_row_evaluation_id, latest_row_evaluation_id
            ) VALUES (
                '77000000-0000-0000-0000-000000000004',
                '%s', '%s', 90, 'PASS', 'REVIEW', null, false,
                'COMPLETED', '%s'::jsonb,
                '77000000-0000-0000-0000-000000000005',
                '77000000-0000-0000-0000-000000000005'
            )
            """.formatted(
                PROFILE_ID,
                PROJECT_ID,
                FORMULA_DIGEST,
                policy,
                RUN_ID,
                PROJECT_ID,
                audit,
                PROFILE_ID,
                PROJECT_ID,
                RUN_ID,
                batchOutcome,
                PROJECT_ID,
                RUN_ID,
                display
            );
    }

    private record Consistency(
        boolean row,
        boolean batch,
        int persistedRows
    ) {
    }
}
