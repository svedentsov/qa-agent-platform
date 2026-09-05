package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditScoreSnapshot;

import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;

import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
    .DecisionPolicyFloorBreakdown;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
    .DecisionPolicyOutcomeSummary;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.*;

/**
 * PostgreSQL read model that mirrors the production batch aggregation set.
 */
@Repository
public class PostgresPushScoreExplanationRepository
    implements PushScoreExplanationPort {

    static final String AGGREGATE_SQL = """
        WITH scoped_run AS (
            SELECT run.id,
                   run.project_id,
                   run.status,
                   run.total_score,
                   run.verdict,
                   run.total_rows,
                   run.partial_failure_count,
                   run.score_formula_result_json,
                   profile.thresholds_json -> 'scoreFormula'
                       AS score_formula_json,
                   COALESCE(
                       run.input_snapshot_json #>
                           '{profileRuntime,scorePolicy,decisionPolicy}',
                       profile.thresholds_json -> 'decisionPolicy'
                   ) AS decision_policy_json,
                   (
                       SELECT event.metadata_json ->
                                  'decisionPolicyOutcome'
                         FROM push_evaluation_state_events event
                        WHERE event.project_id = run.project_id
                          AND event.run_id = run.id
                          AND event.reason_code = 'BATCH_AGGREGATED'
                        ORDER BY event.sequence_number DESC
                        LIMIT 1
                   ) AS batch_decision_policy_outcome_json
              FROM push_evaluation_runs run
              LEFT JOIN push_evaluation_profiles profile
                ON profile.project_id = run.project_id
               AND profile.id = run.profile_id
               AND (
                   profile.version = run.profile_version
                   OR EXISTS (
                       SELECT 1
                         FROM push_evaluator_profile_publications exact_publication
                        WHERE exact_publication.project_id = run.project_id
                          AND exact_publication.profile_id = run.profile_id
                          AND exact_publication.profile_version = run.profile_version
                   )
               )
             WHERE run.project_id = :projectId
               AND run.id = :runId
        ),
        evaluated_rows AS (
            SELECT row.id AS row_id,
                   row.quality_score,
                   row.system_verdict,
                   row.effective_verdict,
                   row.max_severity,
                   row.requires_human_review,
                   row.semantic_state,
                   row.display_metrics_json
              FROM push_evaluation_rows row
              JOIN scoped_run run
                ON run.project_id = row.project_id
               AND run.id = row.run_id
             WHERE row.initial_row_evaluation_id IS NOT NULL
        ),
        scored_rows AS (
            SELECT *
              FROM evaluated_rows
             WHERE quality_score IS NOT NULL
        ),
        decision_policy_row_outcomes AS (
            SELECT evaluated.*,
                   display_metrics_json -> 'decisionPolicyOutcome'
                       AS outcome
              FROM evaluated_rows
                   evaluated
        ),
        decision_policy_validated_outcomes AS (
            SELECT persisted.*,
                   CASE
                       WHEN jsonb_typeof(persisted.outcome) = 'object'
                        AND jsonb_typeof(persisted.outcome
                            -> 'policySnapshotVersion') = 'string'
                        AND jsonb_typeof(persisted.outcome
                            -> 'policyDigest') = 'string'
                        AND jsonb_typeof(persisted.outcome
                            -> 'policyVerdict') = 'string'
                        AND jsonb_typeof(persisted.outcome
                            -> 'finalVerdict') = 'string'
                        AND jsonb_typeof(persisted.outcome
                            -> 'incompleteActionApplied') = 'boolean'
                        AND jsonb_typeof(persisted.outcome
                            -> 'semanticIncomplete') = 'boolean'
                        AND jsonb_typeof(persisted.outcome
                            -> 'semanticReviewRequired') = 'boolean'
                        AND jsonb_typeof(persisted.outcome
                            -> 'findingRequiresHumanReview') = 'boolean'
                        AND jsonb_typeof(persisted.outcome
                            -> 'deterministicCriticalHardGateCount')
                            = 'number'
                        AND jsonb_typeof(persisted.outcome
                            -> 'floorEvaluations') = 'array'
                        AND jsonb_typeof(persisted.outcome
                            -> 'firedFloors') = 'array'
                        AND jsonb_typeof(persisted.outcome
                            -> 'decisionSources') = 'array'
                        AND jsonb_typeof(persisted.outcome
                            -> 'observedScore') IN ('number', 'null')
                        AND jsonb_typeof(persisted.outcome
                            -> 'scoreBandVerdict') IN ('string', 'null')
                        AND jsonb_typeof(persisted.outcome
                            -> 'maximumFindingSeverity') IN (
                                'string', 'null'
                            )
                        AND persisted.outcome ->> 'policyVerdict' IN (
                            'REVIEW', 'WARN', 'PASS', 'BLOCK'
                        )
                        AND persisted.outcome ->> 'finalVerdict' IN (
                            'PASS', 'WARN', 'REVIEW', 'BLOCK'
                        )
                        AND (
                            jsonb_typeof(persisted.outcome
                                -> 'scoreBandVerdict') = 'null'
                            OR persisted.outcome ->> 'scoreBandVerdict' IN (
                                'REVIEW', 'WARN', 'PASS'
                            )
                        )
                        AND (
                            jsonb_typeof(persisted.outcome
                                -> 'maximumFindingSeverity') = 'null'
                            OR persisted.outcome ->>
                                'maximumFindingSeverity' IN (
                                    'INFO', 'LOW', 'MEDIUM', 'HIGH',
                                    'CRITICAL'
                                )
                        )
                       THEN NOT EXISTS (
                           SELECT 1
                             FROM jsonb_array_elements(
                                 persisted.outcome -> 'decisionSources'
                             ) source
                            WHERE jsonb_typeof(source.value)
                                    IS DISTINCT FROM 'string'
                               OR source.value #>> '{}' NOT IN (
                                    'SCORE_BAND',
                                    'INCOMPLETE_RESULT',
                                    'EVALUATOR_FLOOR',
                                    'GROUP_FLOOR',
                                    'FLOOR_OBSERVATION_UNAVAILABLE',
                                    'SEMANTIC_INCOMPLETE',
                                    'SEMANTIC_REVIEW_REQUIRED',
                                    'FINDING_REQUIRES_HUMAN_REVIEW',
                                    'FINDING_SEVERITY_HIGH',
                                    'FINDING_SEVERITY_MEDIUM',
                                    'FINDING_SEVERITY_LOW',
                                    'PROFILE_HARD_GATE',
                                    'DETERMINISTIC_CRITICAL_HARD_GATE'
                               )
                       ) AND NOT EXISTS (
                           SELECT 1
                             FROM jsonb_array_elements(
                                 (persisted.outcome -> 'floorEvaluations')
                                 || (persisted.outcome -> 'firedFloors')
                             ) floor
                            WHERE jsonb_typeof(floor.value)
                                IS DISTINCT FROM 'object'
                               OR jsonb_typeof(floor.value
                                   -> 'scope') IS DISTINCT FROM 'string'
                               OR jsonb_typeof(floor.value
                                   -> 'target') IS DISTINCT FROM 'string'
                               OR jsonb_typeof(floor.value
                                   -> 'minimumScore')
                                   IS DISTINCT FROM 'number'
                               OR jsonb_typeof(floor.value
                                   -> 'operator') IS NOT NULL
                                  AND jsonb_typeof(floor.value
                                      -> 'operator') <> 'string'
                               OR jsonb_typeof(floor.value
                                   -> 'action') IS DISTINCT FROM 'string'
                               OR jsonb_typeof(floor.value
                                   -> 'state') IS DISTINCT FROM 'string'
                               OR jsonb_typeof(floor.value
                                   -> 'advisory')
                                   IS DISTINCT FROM 'boolean'
                               OR jsonb_typeof(floor.value
                                   -> 'hardGate') IS NOT NULL
                                  AND jsonb_typeof(floor.value
                                      -> 'hardGate') <> 'boolean'
                               OR jsonb_typeof(floor.value
                                   -> 'evaluatorVersionId') IS NULL
                               OR jsonb_typeof(floor.value
                                   -> 'evaluatorVersionId') NOT IN (
                                       'string', 'null'
                                   )
                               OR jsonb_typeof(floor.value
                                   -> 'observedScore') IS NULL
                               OR jsonb_typeof(floor.value
                                   -> 'observedScore') NOT IN (
                                       'number', 'null'
                                   )
                               OR floor.value ->> 'scope' NOT IN (
                                    'EVALUATOR', 'GROUP'
                               )
                               OR floor.value ->> 'action' <> 'REVIEW'
                               OR COALESCE(floor.value ->> 'operator',
                                   'GREATER_THAN_OR_EQUAL') NOT IN (
                                    'EQUAL',
                                    'GREATER_THAN',
                                    'GREATER_THAN_OR_EQUAL',
                                    'LESS_THAN',
                                    'LESS_THAN_OR_EQUAL'
                               )
                               OR floor.value ->> 'state' NOT IN (
                                    'SATISFIED', 'BREACHED',
                                    'NOT_APPLICABLE', 'UNAVAILABLE'
                               )
                               OR (floor.value ->> 'minimumScore')::numeric
                                    < 0
                               OR (floor.value ->> 'minimumScore')::numeric
                                    >= 1
                               OR jsonb_typeof(floor.value
                                    -> 'observedScore') = 'number'
                                  AND (
                                      (floor.value ->>
                                          'observedScore')::numeric < 0
                                      OR (floor.value ->>
                                          'observedScore')::numeric > 1
                                  )
                               OR floor.value ->> 'state' IN (
                                    'SATISFIED', 'BREACHED'
                               ) AND jsonb_typeof(floor.value
                                    -> 'observedScore') <> 'number'
                               OR floor.value ->> 'state' IN (
                                    'NOT_APPLICABLE', 'UNAVAILABLE'
                               ) AND jsonb_typeof(floor.value
                                    -> 'observedScore') <> 'null'
                               OR (
                                   floor.value ->> 'state' IN (
                                       'SATISFIED', 'BREACHED'
                                   )
                                   AND (
                                       CASE COALESCE(
                                           floor.value ->> 'operator',
                                           'GREATER_THAN_OR_EQUAL'
                                       )
                                           WHEN 'EQUAL' THEN
                                               (floor.value ->>
                                                   'observedScore')::numeric
                                               = (floor.value ->>
                                                   'minimumScore')::numeric
                                           WHEN 'GREATER_THAN' THEN
                                               (floor.value ->>
                                                   'observedScore')::numeric
                                               > (floor.value ->>
                                                   'minimumScore')::numeric
                                           WHEN 'GREATER_THAN_OR_EQUAL' THEN
                                               (floor.value ->>
                                                   'observedScore')::numeric
                                               >= (floor.value ->>
                                                   'minimumScore')::numeric
                                           WHEN 'LESS_THAN' THEN
                                               (floor.value ->>
                                                   'observedScore')::numeric
                                               < (floor.value ->>
                                                   'minimumScore')::numeric
                                           WHEN 'LESS_THAN_OR_EQUAL' THEN
                                               (floor.value ->>
                                                   'observedScore')::numeric
                                               <= (floor.value ->>
                                                   'minimumScore')::numeric
                                       END
                                   ) IS DISTINCT FROM (
                                       floor.value ->> 'state' = 'SATISFIED'
                                   )
                               )
                               OR floor.value ->> 'scope' = 'GROUP'
                                  AND (
                                      jsonb_typeof(floor.value
                                          -> 'evaluatorVersionId') <> 'null'
                                      OR (floor.value ->>
                                          'advisory')::boolean
                                  )
                       )
                       AND jsonb_array_length(
                           persisted.outcome -> 'decisionSources'
                       ) BETWEEN 1 AND 13
                       AND (
                           SELECT count(*) = count(DISTINCT source.value)
                             FROM jsonb_array_elements(
                                 persisted.outcome -> 'decisionSources'
                             ) source
                       )
                       ELSE false
                   END AS structurally_valid,
                   persisted.outcome ->> 'policySnapshotVersion'
                       IS NOT DISTINCT FROM
                       run.decision_policy_json ->> 'snapshotVersion'
                   AND persisted.outcome ->> 'policyDigest'
                       IS NOT DISTINCT FROM
                       run.decision_policy_json ->> 'policyDigest'
                       AS lineage_consistent
              FROM decision_policy_row_outcomes persisted
              CROSS JOIN scoped_run run
        ),
        decision_policy_canonical_outcomes AS (
            SELECT persisted.*,
                   CASE
                       WHEN persisted.structurally_valid
                        AND persisted.lineage_consistent
                       THEN
                           jsonb_typeof(persisted.display_metrics_json
                               -> 'scoreFormulaResult') = 'object'
                           AND jsonb_typeof(
                               persisted.display_metrics_json
                                   #> '{scoreFormulaResult,state}'
                           ) = 'string'
                           AND jsonb_typeof(
                               persisted.display_metrics_json
                                   #> '{scoreFormulaResult,score}'
                           ) IN ('number', 'null')
                           AND jsonb_typeof(
                               persisted.display_metrics_json
                                   #> '{scoreFormulaResult,displayScore}'
                           ) IN ('number', 'null')
                           AND persisted.display_metrics_json
                                   #>> '{scoreFormulaResult,formulaDigest}'
                               IS NOT DISTINCT FROM
                                   run.score_formula_json ->> 'formulaDigest'
                           AND persisted.outcome ->> 'finalVerdict'
                               IS NOT DISTINCT FROM
                                   persisted.system_verdict
                           AND persisted.outcome ->>
                                   'maximumFindingSeverity'
                               IS NOT DISTINCT FROM
                                   persisted.max_severity
                           AND jsonb_typeof(
                               persisted.display_metrics_json
                                   -> 'deterministicHardGateCount'
                           ) = 'number'
                           AND (persisted.outcome ->>
                                   'deterministicCriticalHardGateCount'
                               )::numeric = (
                                   persisted.display_metrics_json ->>
                                       'deterministicHardGateCount'
                               )::numeric
                           AND (persisted.outcome ->>
                                   'deterministicCriticalHardGateCount'
                               )::numeric >= 0
                           AND (persisted.outcome ->>
                                   'deterministicCriticalHardGateCount'
                               )::numeric = trunc((persisted.outcome ->>
                                   'deterministicCriticalHardGateCount'
                               )::numeric)
                           AND COALESCE(
                               persisted.outcome ->>
                                   'maximumFindingSeverity' = 'CRITICAL',
                               false
                           ) = ((persisted.outcome ->>
                                   'deterministicCriticalHardGateCount'
                               )::numeric > 0)
                           AND (persisted.outcome ->>
                                   'semanticIncomplete')::boolean
                               = (persisted.semantic_state <> 'COMPLETED')
                           AND (persisted.outcome ->>
                                   'semanticReviewRequired')::boolean
                               = EXISTS (
                                   SELECT 1
                                     FROM jsonb_array_elements(
                                         CASE WHEN jsonb_typeof(
                                             persisted.display_metrics_json
                                                 -> 'evaluatorResults'
                                         ) = 'array'
                                         THEN persisted.display_metrics_json
                                             -> 'evaluatorResults'
                                         ELSE '[]'::jsonb END
                                     ) evaluator
                                    WHERE evaluator.value ->> 'outcomeCode'
                                        = 'REVIEW'
                               )
                           AND (persisted.outcome ->>
                                   'incompleteActionApplied')::boolean
                               = (persisted.display_metrics_json
                                   #>> '{scoreFormulaResult,state}'
                                   <> 'COMPLETE')
                           AND (
                               jsonb_typeof(persisted.outcome
                                   -> 'observedScore') = 'null'
                           ) = (
                               jsonb_typeof(
                                   persisted.display_metrics_json
                                       #> '{scoreFormulaResult,score}'
                               ) = 'null'
                           )
                           AND (
                               jsonb_typeof(
                                   persisted.display_metrics_json
                                       #> '{scoreFormulaResult,score}'
                               ) = 'null'
                           ) = (
                               jsonb_typeof(
                                   persisted.display_metrics_json
                                       #> '{scoreFormulaResult,displayScore}'
                               ) = 'null'
                           )
                           AND CASE WHEN jsonb_typeof(persisted.outcome
                                   -> 'observedScore') = 'number'
                               THEN (persisted.outcome ->>
                                       'observedScore')::numeric
                                   = (persisted.display_metrics_json
                                       #>> '{scoreFormulaResult,score}'
                                   )::numeric
                                   AND round((persisted.outcome ->>
                                           'observedScore')::numeric
                                       * 100, 3)
                                       = (persisted.display_metrics_json #>>
                                           '{scoreFormulaResult,displayScore}'
                                       )::numeric
                                   AND round((persisted.outcome ->>
                                           'observedScore')::numeric
                                       * 100, 3)
                                       = persisted.quality_score
                               ELSE persisted.outcome ->
                                       'scoreBandVerdict' = 'null'::jsonb
                                   AND (persisted.outcome ->>
                                       'incompleteActionApplied')::boolean
                               END
                           AND persisted.outcome ->> 'scoreBandVerdict'
                               IS NOT DISTINCT FROM (
                                   SELECT band.value ->> 'verdict'
                                     FROM jsonb_array_elements(
                                         run.decision_policy_json #>
                                             '{definition,rowVerdictBands}'
                                     ) band
                                    WHERE jsonb_typeof(persisted.outcome
                                              -> 'observedScore') = 'number'
                                      AND round((persisted.outcome ->>
                                          'observedScore')::numeric, 5)
                                          >= (band.value ->>
                                              'minInclusive')::numeric
                                      AND (
                                          jsonb_typeof(band.value
                                              -> 'maxExclusive') = 'number'
                                          AND round((persisted.outcome ->>
                                              'observedScore')::numeric, 5)
                                              < (band.value ->>
                                                  'maxExclusive')::numeric
                                          OR jsonb_typeof(band.value
                                              -> 'maxInclusive') = 'number'
                                          AND round((persisted.outcome ->>
                                              'observedScore')::numeric, 5)
                                              <= (band.value ->>
                                                  'maxInclusive')::numeric
                                      )
                                    LIMIT 1
                               )
                           AND persisted.outcome -> 'firedFloors'
                               = jsonb_path_query_array(
                                   persisted.outcome -> 'floorEvaluations',
                                   (
                                       '$[*] ? (@.state == "BREACHED" || '
                                       || '@.state == "UNAVAILABLE")'
                                   )::jsonpath
                               )
                           AND persisted.outcome ->> 'policyVerdict' = CASE
                               WHEN EXISTS (
                                   SELECT 1 FROM jsonb_array_elements(
                                       persisted.outcome -> 'floorEvaluations'
                                   ) floor
                                    WHERE floor.value ->> 'state' = 'BREACHED'
                                      AND COALESCE((floor.value ->>
                                          'hardGate')::boolean, false)
                               ) THEN 'BLOCK'
                               WHEN persisted.outcome ->>
                                       'scoreBandVerdict' IS NULL
                                 OR persisted.outcome ->>
                                       'scoreBandVerdict' = 'REVIEW'
                                 OR (persisted.outcome ->>
                                       'incompleteActionApplied')::boolean
                                 OR jsonb_array_length(
                                       persisted.outcome -> 'firedFloors'
                                   ) > 0
                               THEN 'REVIEW'
                               ELSE persisted.outcome ->>
                                   'scoreBandVerdict'
                           END
                           AND persisted.outcome ->> 'finalVerdict' = CASE
                               WHEN (persisted.outcome ->>
                                       'deterministicCriticalHardGateCount'
                                   )::numeric > 0 THEN 'BLOCK'
                               WHEN persisted.outcome ->>
                                       'policyVerdict' = 'BLOCK' THEN 'BLOCK'
                               WHEN persisted.outcome ->> 'policyVerdict'
                                       = 'REVIEW'
                                 OR (persisted.outcome ->>
                                       'semanticIncomplete')::boolean
                                 OR (persisted.outcome ->>
                                       'semanticReviewRequired')::boolean
                                 OR (persisted.outcome ->>
                                       'findingRequiresHumanReview')::boolean
                                 OR persisted.outcome ->>
                                       'maximumFindingSeverity' = 'HIGH'
                               THEN 'REVIEW'
                               WHEN persisted.outcome ->> 'policyVerdict'
                                       = 'WARN'
                                 OR persisted.outcome ->>
                                       'maximumFindingSeverity' IN (
                                           'LOW', 'MEDIUM'
                                       )
                               THEN 'WARN'
                               ELSE 'PASS'
                           END
                           AND persisted.requires_human_review = (
                               (persisted.outcome ->>
                                   'semanticIncomplete')::boolean
                               OR (persisted.outcome ->>
                                   'semanticReviewRequired')::boolean
                               OR (persisted.outcome ->>
                                   'findingRequiresHumanReview')::boolean
                               OR persisted.outcome ->> 'finalVerdict'
                                   = 'REVIEW'
                           )
                           AND (
                               persisted.outcome -> 'decisionSources'
                                   @> '["SCORE_BAND"]'::jsonb
                           ) = (persisted.outcome ->>
                               'scoreBandVerdict' IS NOT NULL)
                           AND (
                               persisted.outcome -> 'decisionSources'
                                   @> '["INCOMPLETE_RESULT"]'::jsonb
                           ) = ((persisted.outcome ->>
                               'incompleteActionApplied')::boolean)
                           AND (
                               persisted.outcome -> 'decisionSources'
                                   @> '["EVALUATOR_FLOOR"]'::jsonb
                           ) = EXISTS (
                               SELECT 1 FROM jsonb_array_elements(
                                   persisted.outcome -> 'firedFloors'
                               ) floor
                                WHERE floor.value ->> 'scope' = 'EVALUATOR'
                           )
                           AND (
                               persisted.outcome -> 'decisionSources'
                                   @> '["GROUP_FLOOR"]'::jsonb
                           ) = EXISTS (
                               SELECT 1 FROM jsonb_array_elements(
                                   persisted.outcome -> 'firedFloors'
                               ) floor
                                WHERE floor.value ->> 'scope' = 'GROUP'
                           )
                           AND (
                               persisted.outcome -> 'decisionSources' @>
                                   '["FLOOR_OBSERVATION_UNAVAILABLE"]'::jsonb
                           ) = EXISTS (
                               SELECT 1 FROM jsonb_array_elements(
                                   persisted.outcome -> 'firedFloors'
                               ) floor
                                WHERE floor.value ->> 'state' = 'UNAVAILABLE'
                           )
                           AND (
                               persisted.outcome -> 'decisionSources'
                                   @> '["SEMANTIC_INCOMPLETE"]'::jsonb
                           ) = ((persisted.outcome ->>
                               'semanticIncomplete')::boolean)
                           AND (
                               persisted.outcome -> 'decisionSources' @>
                                   '["SEMANTIC_REVIEW_REQUIRED"]'::jsonb
                           ) = ((persisted.outcome ->>
                               'semanticReviewRequired')::boolean)
                           AND (
                               persisted.outcome -> 'decisionSources' @>
                                   '["FINDING_REQUIRES_HUMAN_REVIEW"]'::jsonb
                           ) = ((persisted.outcome ->>
                               'findingRequiresHumanReview')::boolean)
                           AND (
                               persisted.outcome -> 'decisionSources'
                                   @> '["FINDING_SEVERITY_HIGH"]'::jsonb
                           ) = COALESCE(persisted.outcome ->>
                               'maximumFindingSeverity' = 'HIGH', false)
                           AND (
                               persisted.outcome -> 'decisionSources'
                                   @> '["FINDING_SEVERITY_MEDIUM"]'::jsonb
                           ) = COALESCE(persisted.outcome ->>
                               'maximumFindingSeverity' = 'MEDIUM', false)
                           AND (
                               persisted.outcome -> 'decisionSources'
                                   @> '["FINDING_SEVERITY_LOW"]'::jsonb
                           ) = COALESCE(persisted.outcome ->>
                               'maximumFindingSeverity' = 'LOW', false)
                           AND (
                               persisted.outcome -> 'decisionSources' @>
                                   '["PROFILE_HARD_GATE"]'::jsonb
                           ) = EXISTS (
                               SELECT 1 FROM jsonb_array_elements(
                                   persisted.outcome -> 'firedFloors'
                               ) floor
                                WHERE floor.value ->> 'state' = 'BREACHED'
                                  AND COALESCE((floor.value ->>
                                      'hardGate')::boolean, false)
                           )
                           AND (
                               persisted.outcome -> 'decisionSources' @>
                                   '["DETERMINISTIC_CRITICAL_HARD_GATE"]'
                                       ::jsonb
                           ) = ((persisted.outcome ->>
                               'deterministicCriticalHardGateCount')::numeric
                               > 0)
                       ELSE false
                   END AS persisted_facts_consistent
              FROM decision_policy_validated_outcomes persisted
              CROSS JOIN scoped_run run
        ),
        decision_policy_outcome_stats AS (
            SELECT count(*) FILTER (
                       WHERE structurally_valid
                         AND lineage_consistent
                         AND persisted_facts_consistent
                   )::integer AS persisted_policy_outcome_count,
                   CASE
                       WHEN run.decision_policy_json IS NULL THEN
                           count(*) FILTER (
                               WHERE persisted.outcome IS NOT NULL
                           ) = 0
                       ELSE count(*) = count(*) FILTER (
                           WHERE structurally_valid
                             AND lineage_consistent
                             AND persisted_facts_consistent
                       )
                   END AS decision_policy_outcomes_consistent
              FROM decision_policy_canonical_outcomes persisted
              CROSS JOIN scoped_run run
             GROUP BY run.decision_policy_json
        ),
        decision_policy_batch_validation AS (
            SELECT CASE
                       WHEN run.decision_policy_json IS NULL THEN
                           run.batch_decision_policy_outcome_json IS NULL
                       ELSE
                           jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                           ) = 'object'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'policySnapshotVersion'
                           ) = 'string'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'policyDigest'
                           ) = 'string'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'observedScore'
                           ) IN ('number', 'null')
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'minimumScore'
                           ) = 'number'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'inheritedWorstRowVerdict'
                           ) = 'string'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'partialFailureActionApplied'
                           ) = 'boolean'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'incompleteAuditActionApplied'
                           ) = 'boolean'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'belowMinimumActionApplied'
                           ) = 'boolean'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'policyVerdict'
                           ) = 'string'
                           AND jsonb_typeof(
                               run.batch_decision_policy_outcome_json
                                   -> 'decisionSources'
                           ) = 'array'
                           AND NOT EXISTS (
                               SELECT 1
                                 FROM jsonb_array_elements(
                                     run.batch_decision_policy_outcome_json
                                         -> 'decisionSources'
                                 ) source
                                WHERE jsonb_typeof(source.value)
                                    IS DISTINCT FROM 'string'
                           )
                           AND run.batch_decision_policy_outcome_json ->>
                                   'policySnapshotVersion'
                               IS NOT DISTINCT FROM
                                   run.decision_policy_json ->>
                                       'snapshotVersion'
                           AND run.batch_decision_policy_outcome_json ->>
                                   'policyDigest'
                               IS NOT DISTINCT FROM
                                   run.decision_policy_json ->>
                                       'policyDigest'
                           AND run.batch_decision_policy_outcome_json ->>
                                   'inheritedWorstRowVerdict' IN (
                                       'PASS', 'WARN', 'REVIEW', 'BLOCK'
                                   )
                           AND run.batch_decision_policy_outcome_json ->>
                                   'policyVerdict' IN (
                                       'PASS', 'WARN', 'REVIEW', 'BLOCK'
                                   )
                           AND (run.batch_decision_policy_outcome_json ->>
                                   'minimumScore')::numeric BETWEEN 0 AND 1
                           AND CASE WHEN jsonb_typeof(
                                   run.batch_decision_policy_outcome_json
                                       -> 'observedScore'
                               ) = 'number'
                               THEN (run.batch_decision_policy_outcome_json ->>
                                       'observedScore')::numeric
                                   BETWEEN 0 AND 1
                               ELSE true
                           END
                           AND jsonb_typeof(
                               run.score_formula_result_json
                           ) = 'object'
                           AND jsonb_typeof(
                               run.score_formula_result_json -> 'state'
                           ) = 'string'
                           AND jsonb_typeof(
                               run.score_formula_result_json -> 'score'
                           ) IN ('number', 'null')
                           AND jsonb_typeof(
                               run.score_formula_result_json
                                   -> 'incompleteRowCount'
                           ) = 'number'
                           AND jsonb_typeof(
                               run.score_formula_result_json
                                   -> 'unavailableRowCount'
                           ) = 'number'
                           AND (
                               jsonb_typeof(
                                   run.batch_decision_policy_outcome_json
                                       -> 'observedScore'
                               ) = 'null'
                           ) = (
                               jsonb_typeof(
                                   run.score_formula_result_json -> 'score'
                               ) = 'null'
                           )
                           AND CASE WHEN jsonb_typeof(
                                   run.batch_decision_policy_outcome_json
                                       -> 'observedScore'
                               ) = 'number'
                               THEN (run.batch_decision_policy_outcome_json ->>
                                       'observedScore')::numeric
                                   = (run.score_formula_result_json ->>
                                       'score')::numeric
                               ELSE true
                           END
                           AND (run.batch_decision_policy_outcome_json ->>
                                   'minimumScore')::numeric
                               = (run.decision_policy_json #>>
                                   '{definition,batchPolicy,minimumScore}'
                               )::numeric
                           AND run.decision_policy_json #>>
                                   '{definition,batchPolicy,partialFailureAction}'
                               IN ('WARN', 'REVIEW', 'BLOCK')
                           AND run.decision_policy_json #>>
                                   '{definition,batchPolicy,incompleteAuditAction}'
                               IN ('WARN', 'REVIEW', 'BLOCK')
                           AND run.decision_policy_json #>>
                                   '{definition,batchPolicy,belowMinimumAction}'
                               IN ('WARN', 'REVIEW', 'BLOCK')
                           AND (run.batch_decision_policy_outcome_json ->>
                                   'partialFailureActionApplied')::boolean
                               = (run.partial_failure_count > 0)
                           AND (run.batch_decision_policy_outcome_json ->>
                                   'incompleteAuditActionApplied')::boolean
                               = (
                                   run.score_formula_result_json ->> 'state'
                                       <> 'COMPLETE'
                                   OR (run.score_formula_result_json ->>
                                       'incompleteRowCount')::integer > 0
                                   OR (run.score_formula_result_json ->>
                                       'unavailableRowCount')::integer > 0
                               )
                           AND (run.batch_decision_policy_outcome_json ->>
                                   'belowMinimumActionApplied')::boolean
                               = (
                                   jsonb_typeof(
                                       run.batch_decision_policy_outcome_json
                                           -> 'observedScore'
                                   ) = 'number'
                                   AND (run.batch_decision_policy_outcome_json
                                           ->> 'observedScore')::numeric
                                       < (run.batch_decision_policy_outcome_json
                                           ->> 'minimumScore')::numeric
                               )
                           AND run.batch_decision_policy_outcome_json ->>
                                   'inheritedWorstRowVerdict' = CASE
                               WHEN EXISTS (
                                   SELECT 1 FROM evaluated_rows row
                                    WHERE row.system_verdict = 'BLOCK'
                               ) THEN 'BLOCK'
                               WHEN EXISTS (
                                   SELECT 1 FROM evaluated_rows row
                                    WHERE row.system_verdict = 'REVIEW'
                               ) THEN 'REVIEW'
                               WHEN EXISTS (
                                   SELECT 1 FROM evaluated_rows row
                                    WHERE row.system_verdict = 'WARN'
                               ) THEN 'WARN'
                               ELSE 'PASS'
                           END
                           AND run.batch_decision_policy_outcome_json ->>
                                   'policyVerdict' = run.verdict
                           AND run.batch_decision_policy_outcome_json ->>
                                   'policyVerdict' = CASE
                               WHEN run.batch_decision_policy_outcome_json ->>
                                       'inheritedWorstRowVerdict' = 'BLOCK'
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'partialFailureActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,partialFailureAction}' = 'BLOCK'
                                   )
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'incompleteAuditActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,incompleteAuditAction}' = 'BLOCK'
                                   )
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'belowMinimumActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,belowMinimumAction}' = 'BLOCK'
                                   )
                               THEN 'BLOCK'
                               WHEN run.batch_decision_policy_outcome_json ->>
                                       'inheritedWorstRowVerdict' = 'REVIEW'
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'partialFailureActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,partialFailureAction}' = 'REVIEW'
                                   )
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'incompleteAuditActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,incompleteAuditAction}' = 'REVIEW'
                                   )
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'belowMinimumActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,belowMinimumAction}' = 'REVIEW'
                                   )
                               THEN 'REVIEW'
                               WHEN run.batch_decision_policy_outcome_json ->>
                                       'inheritedWorstRowVerdict' = 'WARN'
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'partialFailureActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,partialFailureAction}' = 'WARN'
                                   )
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'incompleteAuditActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,incompleteAuditAction}' = 'WARN'
                                   )
                                 OR (
                                       (run.batch_decision_policy_outcome_json ->>
                                           'belowMinimumActionApplied')::boolean
                                       AND run.decision_policy_json #>>
                                           '{definition,batchPolicy,belowMinimumAction}' = 'WARN'
                                   )
                               THEN 'WARN'
                               ELSE 'PASS'
                           END
                           AND CASE WHEN jsonb_typeof(
                                   run.score_formula_result_json
                                       -> 'displayScore'
                               ) = 'number'
                               THEN (run.score_formula_result_json ->>
                                       'displayScore')::numeric
                                   = run.total_score
                               ELSE run.total_score IS NULL
                           END
                           AND jsonb_array_length(
                               run.batch_decision_policy_outcome_json
                                   -> 'decisionSources'
                           ) BETWEEN 1 AND 4
                           AND NOT EXISTS (
                               SELECT 1 FROM jsonb_array_elements(
                                   run.batch_decision_policy_outcome_json
                                       -> 'decisionSources'
                               ) source
                                WHERE source.value #>> '{}' NOT IN (
                                    'WORST_ROW_VERDICT',
                                    'PARTIAL_FAILURE',
                                    'INCOMPLETE_AUDIT',
                                    'BELOW_MINIMUM_SCORE'
                                )
                           )
                           AND (
                               SELECT count(*) = count(DISTINCT source.value)
                                 FROM jsonb_array_elements(
                                     run.batch_decision_policy_outcome_json
                                         -> 'decisionSources'
                                 ) source
                           )
                           AND run.batch_decision_policy_outcome_json
                                   -> 'decisionSources'
                               @> '["WORST_ROW_VERDICT"]'::jsonb
                           AND (
                               run.batch_decision_policy_outcome_json
                                   -> 'decisionSources'
                                   @> '["PARTIAL_FAILURE"]'::jsonb
                           ) = ((run.batch_decision_policy_outcome_json ->>
                               'partialFailureActionApplied')::boolean)
                           AND (
                               run.batch_decision_policy_outcome_json
                                   -> 'decisionSources'
                                   @> '["INCOMPLETE_AUDIT"]'::jsonb
                           ) = ((run.batch_decision_policy_outcome_json ->>
                               'incompleteAuditActionApplied')::boolean)
                           AND (
                               run.batch_decision_policy_outcome_json
                                   -> 'decisionSources'
                                   @> '["BELOW_MINIMUM_SCORE"]'::jsonb
                           ) = ((run.batch_decision_policy_outcome_json ->>
                               'belowMinimumActionApplied')::boolean)
                   END AS batch_decision_policy_outcome_consistent
              FROM scoped_run run
        ),
        decision_policy_source_observations AS (
            SELECT source.value #>> '{}' AS decision_source
              FROM decision_policy_canonical_outcomes persisted
              CROSS JOIN LATERAL jsonb_array_elements(
                  CASE WHEN persisted.structurally_valid
                      THEN persisted.outcome -> 'decisionSources'
                      ELSE '[]'::jsonb
                  END
              ) source
             WHERE persisted.structurally_valid
               AND persisted.lineage_consistent
               AND persisted.persisted_facts_consistent
               AND jsonb_typeof(source.value) = 'string'
        ),
        decision_policy_source_stats AS (
            SELECT COALESCE(jsonb_object_agg(
                       decision_source,
                       source_count
                       ORDER BY decision_source
                   ), '{}'::jsonb) AS decision_source_counts
              FROM (
                  SELECT decision_source,
                         count(*)::integer AS source_count
                    FROM decision_policy_source_observations
                   GROUP BY decision_source
              ) source_rollup
        ),
        decision_policy_floor_observations AS (
            SELECT floor.value AS floor
              FROM decision_policy_canonical_outcomes persisted
              CROSS JOIN LATERAL jsonb_array_elements(
                  CASE WHEN persisted.structurally_valid
                      THEN persisted.outcome -> 'firedFloors'
                      ELSE '[]'::jsonb
                  END
              ) floor
             WHERE persisted.structurally_valid
               AND persisted.lineage_consistent
               AND persisted.persisted_facts_consistent
        ),
        decision_policy_floor_rollup AS (
            SELECT floor ->> 'scope' AS scope,
                   floor ->> 'target' AS target,
                   NULLIF(floor ->> 'evaluatorVersionId', '')
                       AS evaluator_version_id,
                   (floor ->> 'minimumScore')::numeric
                       AS minimum_score,
                   COALESCE(floor ->> 'operator',
                       'GREATER_THAN_OR_EQUAL') AS operator,
                   floor ->> 'action' AS action,
                   floor ->> 'state' AS state,
                   COALESCE((floor ->> 'advisory')::boolean, false)
                       AS advisory,
                   COALESCE((floor ->> 'hardGate')::boolean, false)
                       AS hard_gate,
                   count(*)::integer AS row_count,
                   min(CASE
                       WHEN jsonb_typeof(floor -> 'observedScore')
                           = 'number'
                       THEN (floor ->> 'observedScore')::numeric
                       ELSE NULL
                   END) AS minimum_observed_score,
                   max(CASE
                       WHEN jsonb_typeof(floor -> 'observedScore')
                           = 'number'
                       THEN (floor ->> 'observedScore')::numeric
                       ELSE NULL
                   END) AS maximum_observed_score
              FROM decision_policy_floor_observations
             GROUP BY scope,
                      target,
                      evaluator_version_id,
                      minimum_score,
                      operator,
                      action,
                      state,
                      advisory,
                      hard_gate
        ),
        decision_policy_floor_stats AS (
            SELECT COALESCE(sum(row_count), 0)::integer
                       AS fired_floor_occurrence_count,
                   COALESCE(jsonb_agg(
                       jsonb_build_object(
                           'scope', scope,
                           'target', target,
                           'evaluatorVersionId', evaluator_version_id,
                           'minimumScore', minimum_score,
                           'operator', operator,
                           'action', action,
                           'state', state,
                           'advisory', advisory,
                           'hardGate', hard_gate,
                           'rowCount', row_count,
                           'minimumObservedScore',
                               minimum_observed_score,
                           'maximumObservedScore',
                               maximum_observed_score
                       )
                       ORDER BY scope,
                                target,
                                evaluator_version_id NULLS FIRST,
                                state
                   ), '[]'::jsonb) AS fired_floor_breakdowns
              FROM decision_policy_floor_rollup
        ),
        row_stats AS (
            SELECT count(*)::integer AS included_rows,
                   COALESCE(sum(quality_score), 0)::numeric
                       AS score_sum,
                   min(quality_score) AS minimum_score,
                   max(quality_score) AS maximum_score,
                   count(*) FILTER (
                       WHERE effective_verdict = 'PASS'
                   )::integer AS passed_rows,
                   count(*) FILTER (
                       WHERE effective_verdict = 'WARN'
                   )::integer AS warning_rows,
                   count(*) FILTER (
                       WHERE effective_verdict = 'REVIEW'
                   )::integer AS review_rows,
                   count(*) FILTER (
                       WHERE effective_verdict = 'BLOCK'
                   )::integer AS blocked_rows,
                   min(display_metrics_json
                           ->> 'scoreDefinitionVersion')
                       AS score_definition_version,
                   min(display_metrics_json
                           ->> 'thresholdVersion')
                       AS threshold_version,
                   min(display_metrics_json
                           ->> 'hardGatePolicyVersion')
                       AS hard_gate_policy_version,
                   (
                       count(*) = count(display_metrics_json
                           ->> 'scoreDefinitionVersion')
                       AND count(DISTINCT display_metrics_json
                           ->> 'scoreDefinitionVersion') <= 1
                       AND count(*) = count(display_metrics_json
                           ->> 'thresholdVersion')
                       AND count(DISTINCT display_metrics_json
                           ->> 'thresholdVersion') <= 1
                       AND count(*) = count(display_metrics_json
                           ->> 'hardGatePolicyVersion')
                       AND count(DISTINCT display_metrics_json
                           ->> 'hardGatePolicyVersion') <= 1
                   ) AS versions_consistent
              FROM scored_rows
        ),
        dimension_observations AS (
            SELECT scored.row_id,
                   dimension.key AS dimension_code,
                   (dimension.value #>> '{}')::numeric AS score
              FROM scored_rows scored
              CROSS JOIN LATERAL jsonb_each(COALESCE(
                  scored.display_metrics_json -> 'dimensions',
                  '{}'::jsonb
              )) dimension
             WHERE jsonb_typeof(dimension.value) = 'number'
        ),
        dimension_counts AS (
            SELECT row_id,
                   count(*)::numeric AS dimension_count
              FROM dimension_observations
             GROUP BY row_id
        ),
        dimension_rollup AS (
            SELECT observation.dimension_code,
                   avg(observation.score) AS average_score,
                   avg(100::numeric / count.dimension_count)
                       AS average_weight
              FROM dimension_observations observation
              JOIN dimension_counts count
                ON count.row_id = observation.row_id
             GROUP BY observation.dimension_code
        ),
        dimension_stats AS (
            SELECT COALESCE(jsonb_object_agg(
                       dimension_code,
                       average_score
                       ORDER BY dimension_code
                   ), '{}'::jsonb) AS dimension_averages,
                   COALESCE(jsonb_object_agg(
                       dimension_code,
                       average_weight
                       ORDER BY dimension_code
                   ), '{}'::jsonb) AS dimension_weights,
                   COALESCE(jsonb_object_agg(
                       dimension_code,
                       average_score * average_weight / 100
                       ORDER BY dimension_code
                   ), '{}'::jsonb) AS dimension_contributions
              FROM dimension_rollup
        ),
        semantic_stats AS (
            SELECT count(attempt.id)::integer AS attempt_count,
                   count(attempt.id) FILTER (
                       WHERE attempt.status = 'COMPLETED'
                   )::integer AS completed_attempt_count,
                   COALESCE(sum(attempt.input_tokens), 0)::bigint
                       AS input_tokens,
                   COALESCE(sum(attempt.output_tokens), 0)::bigint
                       AS output_tokens,
                   COALESCE(sum(attempt.latency_millis), 0)::bigint
                       AS latency_millis
              FROM scoped_run run
              JOIN push_evaluation_rows row
                ON row.project_id = run.project_id
               AND row.run_id = run.id
              LEFT JOIN push_semantic_stage_attempts attempt
                ON attempt.project_id = row.project_id
               AND attempt.row_evaluation_id =
                   row.latest_row_evaluation_id
               AND EXISTS (
                   SELECT 1
                     FROM push_row_evaluations evaluation
                    WHERE evaluation.project_id = attempt.project_id
                      AND evaluation.source_run_id = row.run_id
                      AND evaluation.source_row_id = row.id
                      AND evaluation.id = attempt.row_evaluation_id
                      AND evaluation.execution_kind
                          IS DISTINCT FROM 'EVALUATOR_RERUN'
               )
        )
        SELECT run.id AS run_id,
               run.project_id,
               run.status AS run_status,
               run.total_score,
               run.verdict,
               run.total_rows,
               run.partial_failure_count,
               run.score_formula_json,
               run.decision_policy_json,
               run.batch_decision_policy_outcome_json,
               decision_policy_outcome_stats.*,
               decision_policy_batch_validation.*,
               decision_policy_source_stats.*,
               decision_policy_floor_stats.*,
               run.score_formula_result_json,
               row_stats.*,
               dimension_stats.*,
               semantic_stats.*
          FROM scoped_run run
          CROSS JOIN row_stats
          CROSS JOIN decision_policy_outcome_stats
          CROSS JOIN decision_policy_batch_validation
          CROSS JOIN decision_policy_source_stats
          CROSS JOIN decision_policy_floor_stats
          CROSS JOIN dimension_stats
          CROSS JOIN semantic_stats
        """;

    private static final String ATTEMPT_SQL = """
        WITH authorized_route AS (
            SELECT route_run.id AS route_run_id,
                   route_run.project_id,
                   COALESCE(
                       route_run.root_run_id,
                       route_run.id
                   ) AS canonical_root_run_id,
                   route_row.id AS route_row_id,
                   route_row.origin_row_id
              FROM push_quality_product_runs_v1 route_run
              JOIN push_evaluation_rows route_row
                ON route_row.project_id = route_run.project_id
               AND route_row.run_id = route_run.id
             WHERE route_run.project_id = :projectId
               AND route_run.id = :runId
               AND route_row.id = :rowId
        )
        SELECT route.route_run_id,
               route.project_id,
               route.route_row_id,
                evaluation.id AS row_evaluation_id,
                attempt.id AS stage_attempt_id,
                attempt.semantic_batch_id,
                batch.run_id AS semantic_run_id,
                attempt.semantic_task_type,
               attempt.attempt_number,
               attempt.status AS attempt_status,
               attempt.failure_reason_code,
               attempt.semantic_execution_id,
               attempt.started_at,
               attempt.completed_at,
               batch.status AS batch_status,
               batch.retention_deadline,
               result.id AS stage_result_id,
               result.output_fingerprint
          FROM authorized_route route
          JOIN push_row_evaluations evaluation
            ON evaluation.project_id = route.project_id
           AND evaluation.root_run_id =
               route.canonical_root_run_id
           AND evaluation.origin_row_id = route.origin_row_id
           AND evaluation.id = :rowEvaluationId
           AND evaluation.execution_kind
               IS DISTINCT FROM 'EVALUATOR_RERUN'
          JOIN push_semantic_stage_attempts attempt
            ON attempt.project_id = evaluation.project_id
           AND attempt.row_evaluation_id = evaluation.id
           AND attempt.id = :stageAttemptId
          JOIN push_semantic_batches batch
            ON batch.project_id = attempt.project_id
           AND batch.id = attempt.semantic_batch_id
          LEFT JOIN push_semantic_stage_results result
            ON result.project_id = attempt.project_id
           AND result.semantic_batch_id = attempt.semantic_batch_id
           AND result.semantic_execution_id =
               attempt.semantic_execution_id
           AND result.stage_attempt_id = attempt.id
         LIMIT 1
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushScoreExplanationRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        );
    }

    @Override
    public Mono<ScoreAggregate> aggregate(UUID projectId, UUID runId) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        return database.sql(AGGREGATE_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, metadata) -> aggregate(row))
            .one();
    }

    @Override
    public Mono<SemanticAttemptBinding> findAttempt(
        UUID projectId,
        UUID runId,
        UUID rowId,
        UUID rowEvaluationId,
        UUID stageAttemptId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(rowId, "rowId");
        Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        Objects.requireNonNull(stageAttemptId, "stageAttemptId");
        return database.sql(ATTEMPT_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("rowId", rowId)
            .bind("rowEvaluationId", rowEvaluationId)
            .bind("stageAttemptId", stageAttemptId)
            .map((row, metadata) -> attempt(row))
            .one();
    }

    private ScoreAggregate aggregate(Row row) {
        Map<String, Integer> verdicts = new LinkedHashMap<>();
        verdicts.put("PASS", integer(row, "passed_rows"));
        verdicts.put("WARN", integer(row, "warning_rows"));
        verdicts.put("REVIEW", integer(row, "review_rows"));
        verdicts.put("BLOCK", integer(row, "blocked_rows"));
        Map<String, BigDecimal> dimensions = decimalMap(
            row,
            "dimension_averages"
        );
        Map<String, BigDecimal> weights = decimalMap(
            row,
            "dimension_weights"
        );
        Map<String, BigDecimal> contributions = decimalMap(
            row,
            "dimension_contributions"
        );
        ScoreDecisionPolicySnapshot decisionPolicy = jsonObject(
            row,
            "decision_policy_json",
            ScoreDecisionPolicySnapshot.class
        );
        boolean policyOutcomesConsistent = Boolean.TRUE.equals(row.get(
            "decision_policy_outcomes_consistent",
            Boolean.class
        ));
        boolean batchPolicyOutcomeConsistent = Boolean.TRUE.equals(row.get(
            "batch_decision_policy_outcome_consistent",
            Boolean.class
        ));
        BatchDecisionProvenance batchDecisionPolicyOutcome =
            decisionPolicy == null || !batchPolicyOutcomeConsistent
                ? null
                : jsonObject(
                    row,
                    "batch_decision_policy_outcome_json",
                    BatchDecisionProvenance.class
                );
        DecisionPolicyOutcomeSummary decisionPolicySummary =
            decisionPolicy == null
                || !policyOutcomesConsistent
                || !batchPolicyOutcomeConsistent
                ? null
                : new DecisionPolicyOutcomeSummary(
                    integer(row, "persisted_policy_outcome_count"),
                    integer(row, "fired_floor_occurrence_count"),
                    integerMap(row, "decision_source_counts"),
                    floorBreakdowns(row, "fired_floor_breakdowns")
                );
        return new ScoreAggregate(
            required(row, "run_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "run_status", String.class),
            decimal(row, "total_score"),
            row.get("verdict", String.class),
            integer(row, "total_rows"),
            integer(row, "partial_failure_count"),
            integer(row, "included_rows"),
            requiredDecimal(row, "score_sum"),
            decimal(row, "minimum_score"),
            decimal(row, "maximum_score"),
            verdicts,
            dimensions,
            weights,
            contributions,
            textOr(row, "score_definition_version",
                SCORE_DEFINITION_VERSION),
            textOr(row, "threshold_version", THRESHOLD_VERSION),
            textOr(row, "hard_gate_policy_version",
                HARD_GATE_POLICY_VERSION),
            Boolean.TRUE.equals(row.get(
                "versions_consistent",
                Boolean.class
            )) && (decisionPolicy == null
                || policyOutcomesConsistent
                    && batchPolicyOutcomeConsistent),
            integer(row, "attempt_count"),
            integer(row, "completed_attempt_count"),
            longValue(row, "input_tokens"),
            longValue(row, "output_tokens"),
            longValue(row, "latency_millis"),
            jsonObject(
                row,
                "score_formula_json",
                ScoreFormulaSnapshot.class
            ),
            jsonObject(
                row,
                "score_formula_result_json",
                AuditScoreSnapshot.class
            ),
            decisionPolicy,
            decisionPolicySummary,
            batchDecisionPolicyOutcome
        );
    }

    List<DecisionPolicyFloorBreakdown> floorBreakdowns(
        Row row,
        String column
    ) {
        Json encoded = row.get(column, Json.class);
        if (encoded == null) {
            return List.of();
        }
        try {
            JsonNode node = objectMapper.readTree(encoded.asString());
            if (node == null || !node.isArray()) {
                throw new IllegalStateException(column + " is not an array");
            }
            return objectMapper.readerForListOf(
                DecisionPolicyFloorBreakdown.class
            ).readValue(node);
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored decision policy floor summary is invalid: " + column,
                error
            );
        }
    }

    Map<String, Integer> integerMap(Row row, String column) {
        Json encoded = row.get(column, Json.class);
        if (encoded == null) {
            return Map.of();
        }
        try {
            JsonNode object = objectMapper.readTree(encoded.asString());
            if (object == null || !object.isObject()) {
                throw new IllegalStateException(column + " is not an object");
            }
            Map<String, Integer> values = new LinkedHashMap<>();
            object.fields().forEachRemaining(entry -> {
                if (!entry.getValue().canConvertToInt()
                    || entry.getValue().intValue() < 0) {
                    throw new IllegalStateException(
                        column + " contains an invalid count"
                    );
                }
                values.put(entry.getKey(), entry.getValue().intValue());
            });
            return values;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored decision policy source summary is invalid: "
                    + column,
                error
            );
        }
    }

    private <T> T jsonObject(Row row, String column, Class<T> type) {
        Json encoded = row.get(column, Json.class);
        if (encoded == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(encoded.asString());
            if (node == null || node.isNull() || !node.isObject()) {
                throw new IllegalStateException(column + " is not an object");
            }
            return objectMapper.treeToValue(node, type);
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored numeric score explanation is invalid: " + column,
                error
            );
        }
    }

    private Map<String, BigDecimal> decimalMap(Row row, String column) {
        Json encoded = row.get(column, Json.class);
        if (encoded == null) {
            return Map.of();
        }
        try {
            JsonNode object = objectMapper.readTree(encoded.asString());
            if (object == null || !object.isObject()) {
                throw new IllegalStateException(column + " is not an object");
            }
            Map<String, BigDecimal> values = new LinkedHashMap<>();
            object.fields().forEachRemaining(entry -> {
                if (!entry.getValue().isNumber()) {
                    throw new IllegalStateException(
                        column + " contains a non-numeric value"
                    );
                }
                values.put(entry.getKey(), entry.getValue().decimalValue());
            });
            return values;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored score dimension map is invalid: " + column,
                error
            );
        }
    }

    private static SemanticAttemptBinding attempt(Row row) {
        return new SemanticAttemptBinding(
            required(row, "project_id", UUID.class),
            required(row, "route_run_id", UUID.class),
            required(row, "route_row_id", UUID.class),
            required(row, "row_evaluation_id", UUID.class),
            required(row, "stage_attempt_id", UUID.class),
            required(row, "semantic_batch_id", UUID.class),
            required(row, "semantic_run_id", UUID.class),
            required(row, "semantic_task_type", String.class),
            integer(row, "attempt_number"),
            required(row, "attempt_status", String.class),
            row.get("failure_reason_code", String.class),
            required(row, "semantic_execution_id", UUID.class),
            row.get("stage_result_id", UUID.class),
            row.get("output_fingerprint", String.class),
            required(row, "batch_status", String.class),
            instant(row, "retention_deadline"),
            instant(row, "started_at"),
            nullableInstant(row, "completed_at")
        );
    }

    private static int integer(Row row, String name) {
        Number value = number(row, name);
        return Math.toIntExact(value.longValue());
    }

    private static long longValue(Row row, String name) {
        return number(row, name).longValue();
    }

    private static Number number(Row row, String name) {
        Object value = Objects.requireNonNull(row.get(name), name);
        if (value instanceof Number number) {
            return number;
        }
        throw new IllegalStateException(name + " is not numeric");
    }

    private static BigDecimal requiredDecimal(Row row, String name) {
        return Objects.requireNonNull(decimal(row, name), name);
    }

    private static BigDecimal decimal(Row row, String name) {
        Object value = row.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        return new BigDecimal(value.toString());
    }

    private static String textOr(Row row, String name, String fallback) {
        String value = row.get(name, String.class);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static Instant instant(Row row, String name) {
        return Objects.requireNonNull(nullableInstant(row, name), name);
    }

    private static Instant nullableInstant(Row row, String name) {
        Object value = row.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        throw new IllegalStateException(name + " has an unsupported type");
    }

    private static <T> T required(Row row, String name, Class<T> type) {
        return Objects.requireNonNull(row.get(name, type), name);
    }
}
