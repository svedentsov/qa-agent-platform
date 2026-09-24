package com.svedentsov.qa.pushquality.infrastructure;

/**
 * Shared persisted decision-policy attribution CTE used by the evaluator
 * summary and source-row filtering. Keep this fragment aligned with the
 * summary's validated attribution contract.
 */
public final class PushBlockingAttributionSql {

    private PushBlockingAttributionSql() {
    }

    /**
     * CTEs ending in {@code blocked_row_attributions(row_id,evaluator_code)}.
     * The caller must prepend {@code WITH} and append the next CTE.
     */
    public static final String BLOCKING_CTES = """
        scoped_run AS (
            SELECT id,
                   total_rows,
                   status,
                   input_snapshot_json #>> ARRAY[
                       'profileRuntime',
                       'scorePolicy',
                       'decisionPolicy',
                       'snapshotVersion'
                   ] AS decision_policy_snapshot_version,
                   input_snapshot_json #>> ARRAY[
                       'profileRuntime',
                       'scorePolicy',
                       'decisionPolicy',
                       'policyDigest'
                   ] AS decision_policy_digest,
                   input_snapshot_json #> ARRAY[
                       'profileRuntime',
                       'evaluatorPublication',
                       'bindings'
                   ] AS bindings
              FROM push_quality_product_runs_v1
             WHERE project_id = :projectId
               AND id = :runId
        ),
         evaluator_bindings AS (
             SELECT binding.ordinality::integer AS binding_ordinal,
                    binding.value ->> 'evaluatorCode' AS evaluator_code,
                    binding.value ->> 'evaluatorVersionId'
                        AS evaluator_version_id,
                    binding.value ->> 'familyCode' AS family_code,
                    COALESCE(
                        NULLIF(
                            binding.value #>> ARRAY[
                                'executionConfiguration',
                                'mechanism'
                            ],
                            ''
                        ),
                        'LLM'
                    ) AS execution_mechanism
              FROM scoped_run run
               CROSS JOIN LATERAL jsonb_array_elements(
                   COALESCE(run.bindings, '[]'::jsonb)
               ) WITH ORDINALITY binding(value, ordinality)
         ),
         decision_policy_rows AS (
             SELECT source_row.id AS row_id,
                    source_row.initial_row_evaluation_id,
                    source_row.system_verdict,
                    source_row.display_metrics_json
                        -> 'decisionPolicyOutcome' AS outcome,
                    run.status AS run_status,
                    run.total_rows,
                    run.decision_policy_snapshot_version,
                    run.decision_policy_digest
               FROM push_evaluation_rows source_row
               JOIN scoped_run run
                 ON run.id = source_row.run_id
              WHERE source_row.project_id = :projectId
                AND source_row.run_id = :runId
         ),
         validated_decision_policy_rows AS (
             SELECT persisted.*,
                    CASE
                        WHEN persisted.initial_row_evaluation_id IS NOT NULL
                         AND jsonb_typeof(persisted.outcome) = 'object'
                         AND jsonb_typeof(persisted.outcome
                             -> 'policySnapshotVersion') = 'string'
                         AND jsonb_typeof(persisted.outcome
                             -> 'policyDigest') = 'string'
                         AND persisted.outcome ->>
                             'policySnapshotVersion'
                             = persisted.decision_policy_snapshot_version
                         AND persisted.outcome ->> 'policyDigest'
                             = persisted.decision_policy_digest
                         AND jsonb_typeof(persisted.outcome
                             -> 'policyVerdict') = 'string'
                         AND persisted.outcome ->> 'policyVerdict' IN (
                             'REVIEW', 'WARN', 'PASS', 'BLOCK'
                         )
                         AND jsonb_typeof(persisted.outcome
                             -> 'finalVerdict') = 'string'
                         AND persisted.outcome ->> 'finalVerdict' IN (
                             'PASS', 'WARN', 'REVIEW', 'BLOCK'
                         )
                         AND persisted.outcome ->> 'finalVerdict'
                             IS NOT DISTINCT FROM persisted.system_verdict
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
                         AND (
                             jsonb_typeof(persisted.outcome
                                 -> 'scoreBandVerdict') = 'null'
                             OR persisted.outcome ->> 'scoreBandVerdict' IN (
                                 'REVIEW', 'WARN', 'PASS'
                             )
                         )
                         AND jsonb_typeof(persisted.outcome
                             -> 'maximumFindingSeverity') IN (
                                 'string', 'null'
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
                         AND (
                             jsonb_typeof(persisted.outcome
                                 -> 'zoneEvaluations') IS NULL
                             OR jsonb_typeof(persisted.outcome
                                 -> 'zoneEvaluations') = 'array'
                         )
                         AND NOT EXISTS (
                               SELECT 1
                                 FROM jsonb_array_elements(
                                    CASE WHEN jsonb_typeof(persisted.outcome
                                        -> 'decisionSources') = 'array'
                                    THEN persisted.outcome -> 'decisionSources'
                                    ELSE '[]'::jsonb END
                                 ) source
                              WHERE jsonb_typeof(source.value)
                                      IS DISTINCT FROM 'string'
                                 OR source.value #>> '{}' NOT IN (
                                      'SCORE_BAND', 'INCOMPLETE_RESULT',
                                      'EVALUATOR_FLOOR', 'GROUP_FLOOR',
                                      'FLOOR_OBSERVATION_UNAVAILABLE',
                                      'SEMANTIC_INCOMPLETE',
                                      'SEMANTIC_REVIEW_REQUIRED',
                                      'FINDING_REQUIRES_HUMAN_REVIEW',
                                      'FINDING_SEVERITY_HIGH',
                                      'FINDING_SEVERITY_MEDIUM',
                                      'FINDING_SEVERITY_LOW',
                                      'PROFILE_HARD_GATE',
                                      'DETERMINISTIC_CRITICAL_HARD_GATE',
                                      'SCORE_ZONE_RULE', 'GROUP_ZONE_RULE',
                                      'EVALUATOR_ZONE_RULE'
                                 )
                         )
                          AND jsonb_array_length(
                              CASE WHEN jsonb_typeof(persisted.outcome
                                  -> 'decisionSources') = 'array'
                              THEN persisted.outcome -> 'decisionSources'
                              ELSE '[]'::jsonb END
                          ) BETWEEN 1 AND 16
                         AND (
                             SELECT count(*) = count(DISTINCT source.value)
                                FROM jsonb_array_elements(
                                    CASE WHEN jsonb_typeof(persisted.outcome
                                        -> 'decisionSources') = 'array'
                                    THEN persisted.outcome -> 'decisionSources'
                                    ELSE '[]'::jsonb END
                                ) source
                         )
                         AND NOT EXISTS (
                               SELECT 1
                                 FROM jsonb_array_elements(
                                    CASE
                                        WHEN jsonb_typeof(persisted.outcome
                                            -> 'floorEvaluations') = 'array'
                                         AND jsonb_typeof(persisted.outcome
                                            -> 'firedFloors') = 'array'
                                        THEN (persisted.outcome
                                            -> 'floorEvaluations')
                                            || (persisted.outcome
                                            -> 'firedFloors')
                                        ELSE '[]'::jsonb
                                    END
                                ) floor
                              WHERE jsonb_typeof(floor.value)
                                      IS DISTINCT FROM 'object'
                                 OR jsonb_typeof(floor.value -> 'scope')
                                      IS DISTINCT FROM 'string'
                                 OR jsonb_typeof(floor.value -> 'target')
                                      IS DISTINCT FROM 'string'
                                 OR jsonb_typeof(floor.value
                                     -> 'minimumScore') IS DISTINCT FROM 'number'
                                 OR jsonb_typeof(floor.value -> 'action')
                                      IS DISTINCT FROM 'string'
                                 OR jsonb_typeof(floor.value -> 'state')
                                      IS DISTINCT FROM 'string'
                                 OR jsonb_typeof(floor.value -> 'advisory')
                                      IS DISTINCT FROM 'boolean'
                                 OR jsonb_typeof(floor.value -> 'hardGate')
                                      IS DISTINCT FROM 'boolean'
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
                                 OR floor.value ->> 'state' NOT IN (
                                      'SATISFIED', 'BREACHED',
                                      'NOT_APPLICABLE', 'UNAVAILABLE'
                                 )
                                 OR floor.value ->> 'state' IN (
                                      'SATISFIED', 'BREACHED'
                                 ) AND jsonb_typeof(floor.value
                                      -> 'observedScore') <> 'number'
                                 OR floor.value ->> 'state' IN (
                                      'NOT_APPLICABLE', 'UNAVAILABLE'
                                 ) AND jsonb_typeof(floor.value
                                      -> 'observedScore') <> 'null'
                                 OR floor.value ->> 'scope' = 'GROUP'
                                    AND (
                                        jsonb_typeof(floor.value
                                            -> 'evaluatorVersionId') <> 'null'
                                        OR (floor.value ->>
                                            'advisory') <> 'false'
                                    )
                         )
                         AND persisted.outcome -> 'firedFloors'
                             = jsonb_path_query_array(
                                 CASE WHEN jsonb_typeof(persisted.outcome
                                     -> 'floorEvaluations') = 'array'
                                 THEN persisted.outcome -> 'floorEvaluations'
                                 ELSE '[]'::jsonb END,
                                 ('$[*] ? (@.state == "BREACHED" || '
                                 || '@.state == "UNAVAILABLE")')::jsonpath
                             )
                         AND NOT EXISTS (
                             SELECT 1
                               FROM jsonb_array_elements(
                                   CASE WHEN jsonb_typeof(persisted.outcome
                                       -> 'zoneEvaluations') = 'array'
                                   THEN persisted.outcome -> 'zoneEvaluations'
                                   ELSE '[]'::jsonb END
                               ) zone
                              WHERE jsonb_typeof(zone.value)
                                      IS DISTINCT FROM 'object'
                                 OR jsonb_typeof(zone.value -> 'scope')
                                      IS DISTINCT FROM 'string'
                                 OR jsonb_typeof(zone.value -> 'target')
                                      IS DISTINCT FROM 'string'
                                 OR jsonb_typeof(zone.value -> 'zone')
                                      IS DISTINCT FROM 'string'
                                 OR jsonb_typeof(zone.value -> 'observedScore')
                                      IS DISTINCT FROM 'number'
                                 OR jsonb_typeof(zone.value -> 'action')
                                      IS DISTINCT FROM 'string'
                                 OR zone.value ->> 'scope' NOT IN (
                                      'ROW', 'GROUP', 'EVALUATOR'
                                 )
                                 OR zone.value ->> 'zone' NOT IN (
                                      'LOW', 'MEDIUM', 'HIGH'
                                 )
                                 OR zone.value ->> 'action' NOT IN (
                                      'WARN', 'REVIEW', 'BLOCK'
                                  )
                         )
                         AND CASE
                             WHEN jsonb_typeof(persisted.outcome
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
                              AND (
                                  jsonb_typeof(persisted.outcome
                                      -> 'zoneEvaluations') IS NULL
                                  OR jsonb_typeof(persisted.outcome
                                      -> 'zoneEvaluations') = 'array'
                              )
                             THEN (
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
                             SELECT 1
                               FROM jsonb_array_elements(
                                   persisted.outcome -> 'firedFloors'
                               ) floor
                              WHERE floor.value ->> 'scope' = 'EVALUATOR'
                         )
                         AND (
                             persisted.outcome -> 'decisionSources'
                                 @> '["GROUP_FLOOR"]'::jsonb
                         ) = EXISTS (
                             SELECT 1
                               FROM jsonb_array_elements(
                                   persisted.outcome -> 'firedFloors'
                               ) floor
                              WHERE floor.value ->> 'scope' = 'GROUP'
                         )
                         AND (
                             persisted.outcome -> 'decisionSources'
                                 @> '["FLOOR_OBSERVATION_UNAVAILABLE"]'
                                     ::jsonb
                         ) = EXISTS (
                             SELECT 1
                               FROM jsonb_array_elements(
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
                             persisted.outcome -> 'decisionSources'
                                 @> '["SEMANTIC_REVIEW_REQUIRED"]'::jsonb
                         ) = ((persisted.outcome ->>
                             'semanticReviewRequired')::boolean)
                         AND (
                             persisted.outcome -> 'decisionSources'
                                 @> '["FINDING_REQUIRES_HUMAN_REVIEW"]'
                                     ::jsonb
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
                             persisted.outcome -> 'decisionSources'
                                 @> '["PROFILE_HARD_GATE"]'::jsonb
                         ) = EXISTS (
                             SELECT 1
                               FROM jsonb_array_elements(
                                   persisted.outcome -> 'firedFloors'
                               ) floor
                              WHERE floor.value ->> 'state' = 'BREACHED'
                                AND (floor.value ->> 'hardGate') = 'true'
                         )
                         AND (
                             persisted.outcome -> 'decisionSources'
                                 @> '["DETERMINISTIC_CRITICAL_HARD_GATE"]'
                                     ::jsonb
                         ) = ((persisted.outcome ->>
                             'deterministicCriticalHardGateCount')::numeric > 0)
                         AND (
                             persisted.outcome -> 'decisionSources'
                                 @> '["SCORE_ZONE_RULE"]'::jsonb
                          ) = EXISTS (
                             SELECT 1
                               FROM jsonb_array_elements(CASE
                                   WHEN jsonb_typeof(persisted.outcome
                                       -> 'zoneEvaluations') = 'array'
                                   THEN persisted.outcome -> 'zoneEvaluations'
                                   ELSE '[]'::jsonb END
                               ) zone
                              WHERE zone.value ->> 'scope' = 'ROW'
                         )
                         AND (
                             persisted.outcome -> 'decisionSources'
                                 @> '["GROUP_ZONE_RULE"]'::jsonb
                         ) = EXISTS (
                             SELECT 1
                               FROM jsonb_array_elements(CASE
                                   WHEN jsonb_typeof(persisted.outcome
                                       -> 'zoneEvaluations') = 'array'
                                   THEN persisted.outcome -> 'zoneEvaluations'
                                   ELSE '[]'::jsonb END
                               ) zone
                              WHERE zone.value ->> 'scope' = 'GROUP'
                         )
                         AND (
                             persisted.outcome -> 'decisionSources'
                                 @> '["EVALUATOR_ZONE_RULE"]'::jsonb
                         ) = EXISTS (
                             SELECT 1
                               FROM jsonb_array_elements(CASE
                                   WHEN jsonb_typeof(persisted.outcome
                                       -> 'zoneEvaluations') = 'array'
                                   THEN persisted.outcome -> 'zoneEvaluations'
                                   ELSE '[]'::jsonb END
                               ) zone
                              WHERE zone.value ->> 'scope' = 'EVALUATOR'
                           )
                          AND persisted.outcome ->> 'policyVerdict' = CASE
                              WHEN EXISTS (
                                  SELECT 1
                                    FROM jsonb_array_elements(
                                        persisted.outcome -> 'floorEvaluations'
                                    ) floor
                                   WHERE floor.value ->> 'state' = 'BREACHED'
                                     AND (floor.value ->> 'hardGate') = 'true'
                              )
                                OR EXISTS (
                                  SELECT 1
                                    FROM jsonb_array_elements(CASE
                                        WHEN jsonb_typeof(persisted.outcome
                                            -> 'zoneEvaluations') = 'array'
                                        THEN persisted.outcome
                                            -> 'zoneEvaluations'
                                        ELSE '[]'::jsonb END
                                    ) zone
                                   WHERE zone.value ->> 'action' = 'BLOCK'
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
                                OR EXISTS (
                                  SELECT 1
                                    FROM jsonb_array_elements(CASE
                                        WHEN jsonb_typeof(persisted.outcome
                                            -> 'zoneEvaluations') = 'array'
                                        THEN persisted.outcome
                                            -> 'zoneEvaluations'
                                        ELSE '[]'::jsonb END
                                    ) zone
                                   WHERE zone.value ->> 'action' = 'REVIEW'
                              ) THEN 'REVIEW'
                              WHEN persisted.outcome ->>
                                       'scoreBandVerdict' = 'WARN'
                                OR EXISTS (
                                  SELECT 1
                                    FROM jsonb_array_elements(CASE
                                        WHEN jsonb_typeof(persisted.outcome
                                            -> 'zoneEvaluations') = 'array'
                                        THEN persisted.outcome
                                            -> 'zoneEvaluations'
                                        ELSE '[]'::jsonb END
                                    ) zone
                                   WHERE zone.value ->> 'action' = 'WARN'
                              ) THEN 'WARN'
                              ELSE 'PASS'
                          END
                          AND (persisted.outcome ->>
                                  'deterministicCriticalHardGateCount')::numeric
                              >= 0
                          AND (persisted.outcome ->>
                                  'deterministicCriticalHardGateCount')::numeric
                              = trunc((persisted.outcome ->>
                                  'deterministicCriticalHardGateCount')::numeric)
                          AND ((persisted.outcome ->>
                                  'deterministicCriticalHardGateCount')::numeric
                              > 0) = COALESCE(
                                  persisted.outcome ->>
                                      'maximumFindingSeverity' = 'CRITICAL',
                                  FALSE
                              )
                          AND persisted.outcome ->> 'finalVerdict' = CASE
                              WHEN (persisted.outcome ->>
                                      'deterministicCriticalHardGateCount')::numeric
                                      > 0
                                OR EXISTS (
                                  SELECT 1
                                    FROM jsonb_array_elements(
                                        persisted.outcome -> 'floorEvaluations'
                                    ) floor
                                   WHERE floor.value ->> 'state' = 'BREACHED'
                                     AND (floor.value ->> 'hardGate') = 'true'
                                )
                                OR EXISTS (
                                  SELECT 1
                                    FROM jsonb_array_elements(CASE
                                        WHEN jsonb_typeof(persisted.outcome
                                            -> 'zoneEvaluations') = 'array'
                                        THEN persisted.outcome
                                            -> 'zoneEvaluations'
                                        ELSE '[]'::jsonb END
                                    ) zone
                                   WHERE zone.value ->> 'action' = 'BLOCK'
                                ) THEN 'BLOCK'
                              WHEN persisted.outcome ->>
                                       'policyVerdict' = 'REVIEW'
                                OR (persisted.outcome ->>
                                       'semanticIncomplete')::boolean
                                OR (persisted.outcome ->>
                                       'semanticReviewRequired')::boolean
                                OR (persisted.outcome ->>
                                       'findingRequiresHumanReview')::boolean
                                OR persisted.outcome ->>
                                       'maximumFindingSeverity' = 'HIGH'
                                THEN 'REVIEW'
                              WHEN persisted.outcome ->>
                                       'policyVerdict' = 'WARN'
                                OR persisted.outcome ->>
                                       'maximumFindingSeverity' IN (
                                           'LOW', 'MEDIUM'
                                       )
                                THEN 'WARN'
                              ELSE 'PASS'
                          END
                             ELSE FALSE
                         END
                    THEN TRUE
                    ELSE FALSE
                    END AS attribution_valid
               FROM decision_policy_rows persisted
         ),
         decision_policy_coverage AS (
             SELECT run.id AS run_id,
                    run.total_rows,
                    run.status,
                    count(DISTINCT persisted.row_id) FILTER (
                        WHERE persisted.initial_row_evaluation_id IS NOT NULL
                    )::integer AS observed_rows,
                    count(DISTINCT persisted.row_id) FILTER (
                        WHERE persisted.attribution_valid
                    )::integer AS valid_rows
               FROM scoped_run run
               LEFT JOIN validated_decision_policy_rows persisted ON TRUE
              GROUP BY run.id, run.total_rows, run.status
         ),
         blocked_row_attributions AS (
             SELECT DISTINCT persisted.row_id, binding.evaluator_code
               FROM validated_decision_policy_rows persisted
               CROSS JOIN LATERAL jsonb_array_elements(
                   CASE WHEN jsonb_typeof(persisted.outcome
                       -> 'zoneEvaluations') = 'array'
                   THEN persisted.outcome -> 'zoneEvaluations'
                   ELSE '[]'::jsonb END
               ) zone
               JOIN evaluator_bindings binding
                 ON binding.evaluator_code = zone.value ->> 'target'
              WHERE persisted.attribution_valid
                AND persisted.system_verdict = 'BLOCK'
                AND persisted.outcome ->> 'finalVerdict' = 'BLOCK'
                AND persisted.outcome -> 'decisionSources'
                    @> '["EVALUATOR_ZONE_RULE"]'::jsonb
                AND zone.value ->> 'scope' = 'EVALUATOR'
                AND zone.value ->> 'action' = 'BLOCK'
             UNION
             SELECT DISTINCT persisted.row_id, binding.evaluator_code
               FROM validated_decision_policy_rows persisted
               CROSS JOIN LATERAL jsonb_array_elements(
                   CASE WHEN jsonb_typeof(persisted.outcome
                       -> 'firedFloors') = 'array'
                   THEN persisted.outcome -> 'firedFloors'
                   ELSE '[]'::jsonb END
               ) floor
               JOIN evaluator_bindings binding
                 ON binding.evaluator_code = floor.value ->> 'target'
                AND binding.evaluator_version_id
                    = floor.value ->> 'evaluatorVersionId'
              WHERE persisted.attribution_valid
                AND persisted.system_verdict = 'BLOCK'
                AND persisted.outcome ->> 'finalVerdict' = 'BLOCK'
                AND persisted.outcome -> 'decisionSources'
                    @> '["EVALUATOR_FLOOR"]'::jsonb
                AND persisted.outcome -> 'decisionSources'
                    @> '["PROFILE_HARD_GATE"]'::jsonb
                AND floor.value ->> 'scope' = 'EVALUATOR'
                AND floor.value ->> 'state' = 'BREACHED'
                AND (floor.value ->> 'hardGate') = 'true'
         ),
""";
}
