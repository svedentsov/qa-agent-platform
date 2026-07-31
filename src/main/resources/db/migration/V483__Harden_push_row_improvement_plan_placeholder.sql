-- Individual row evaluations must remain readable while they are queued and
-- after a technical failure. V482 inserted an empty JSON object as a temporary
-- improvement plan; PostgreSQL CHECK semantics allowed that object because a
-- NULL boolean does not violate a CHECK constraint. The detail projection,
-- correctly, rejected the incomplete domain object.
--
-- Backfill only the known empty placeholder. Any other malformed plan is left
-- for the tightened constraint to reject during migration instead of silently
-- discarding persisted remediation evidence.

LOCK TABLE push_row_evaluations IN ACCESS EXCLUSIVE MODE;

DROP TRIGGER IF EXISTS trg_push_row_evaluations_terminal_immutable
    ON push_row_evaluations;

UPDATE push_row_evaluations
   SET improvement_plan_json = jsonb_build_object(
           'status', 'NOT_AVAILABLE',
           'reasonCode', 'SEMANTIC_EVALUATION_INCOMPLETE',
           'summary', NULL,
           'orderedFindingIds', '[]'::jsonb,
           'generatedRewriteAvailable', FALSE,
           'definitionVersion', 'push-remediation-v1'
       )
 WHERE improvement_plan_json = '{}'::jsonb;

ALTER TABLE push_row_evaluations
    ALTER COLUMN improvement_plan_json SET DEFAULT
        '{
          "status": "NOT_AVAILABLE",
          "reasonCode": "SEMANTIC_EVALUATION_INCOMPLETE",
          "summary": null,
          "orderedFindingIds": [],
          "generatedRewriteAvailable": false,
          "definitionVersion": "push-remediation-v1"
        }'::jsonb,
    DROP CONSTRAINT chk_push_row_evaluations_remediation_plan,
    ADD CONSTRAINT chk_push_row_evaluations_remediation_plan
        CHECK ((
            recommendation_policy_version = 'push-remediation-v1'
            AND jsonb_typeof(improvement_plan_json) = 'object'
            AND improvement_plan_json ?& ARRAY[
                'status',
                'reasonCode',
                'summary',
                'orderedFindingIds',
                'generatedRewriteAvailable',
                'definitionVersion'
            ]
            AND jsonb_typeof(
                improvement_plan_json -> 'status'
            ) = 'string'
            AND improvement_plan_json ->> 'status' IN (
                'AVAILABLE',
                'PARTIAL',
                'NOT_AVAILABLE',
                'NOT_APPLICABLE'
            )
            AND jsonb_typeof(
                improvement_plan_json -> 'generatedRewriteAvailable'
            ) = 'boolean'
            AND improvement_plan_json
                ->> 'generatedRewriteAvailable' = 'false'
            AND jsonb_typeof(
                improvement_plan_json -> 'definitionVersion'
            ) = 'string'
            AND improvement_plan_json
                ->> 'definitionVersion' = 'push-remediation-v1'
            AND jsonb_typeof(
                improvement_plan_json -> 'orderedFindingIds'
            ) = 'array'
            AND (
                (
                    improvement_plan_json ->> 'status' = 'AVAILABLE'
                    AND (
                        improvement_plan_json -> 'reasonCode' IS NULL
                        OR improvement_plan_json
                            -> 'reasonCode' = 'null'::jsonb
                    )
                    AND jsonb_typeof(
                        improvement_plan_json -> 'summary'
                    ) = 'string'
                    AND btrim(
                        improvement_plan_json ->> 'summary'
                    ) <> ''
                    AND jsonb_array_length(
                        improvement_plan_json -> 'orderedFindingIds'
                    ) > 0
                )
                OR (
                    improvement_plan_json ->> 'status' = 'PARTIAL'
                    AND improvement_plan_json ->> 'reasonCode' IN (
                        'SAFE_TEMPLATE_UNAVAILABLE',
                        'SEMANTIC_EVALUATION_INCOMPLETE',
                        'SOURCE_EXPIRED',
                        'CONFLICTING_REMEDIATIONS'
                    )
                    AND jsonb_typeof(
                        improvement_plan_json -> 'summary'
                    ) = 'string'
                    AND btrim(
                        improvement_plan_json ->> 'summary'
                    ) <> ''
                    AND jsonb_array_length(
                        improvement_plan_json -> 'orderedFindingIds'
                    ) > 0
                )
                OR (
                    improvement_plan_json
                        ->> 'status' = 'NOT_AVAILABLE'
                    AND improvement_plan_json ->> 'reasonCode' IN (
                        'SAFE_TEMPLATE_UNAVAILABLE',
                        'SEMANTIC_EVALUATION_INCOMPLETE',
                        'SOURCE_EXPIRED',
                        'CONFLICTING_REMEDIATIONS'
                    )
                    AND improvement_plan_json -> 'summary' = 'null'::jsonb
                )
                OR (
                    improvement_plan_json
                        ->> 'status' = 'NOT_APPLICABLE'
                    AND improvement_plan_json
                        ->> 'reasonCode' = 'NO_ACTION_REQUIRED'
                    AND improvement_plan_json -> 'summary' = 'null'::jsonb
                    AND improvement_plan_json
                        -> 'orderedFindingIds' = '[]'::jsonb
                )
            )
        ) IS TRUE);

CREATE TRIGGER trg_push_row_evaluations_terminal_immutable
    BEFORE UPDATE OR DELETE ON push_row_evaluations
    FOR EACH ROW
    EXECUTE FUNCTION guard_terminal_push_row_evaluation();

COMMENT ON CONSTRAINT
    chk_push_row_evaluations_remediation_plan
    ON push_row_evaluations
    IS 'Every row revision stores a complete push-remediation-v1 projection; NULL CHECK results are rejected and generated rewrites remain prohibited.';
