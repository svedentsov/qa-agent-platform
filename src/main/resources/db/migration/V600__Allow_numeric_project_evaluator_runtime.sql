-- PCQG-E11: project prompt versions must be able to persist the additive
-- numeric runtime already supported by the Java/OpenAPI contracts. Historical
-- categorical v1 versions stay valid and immutable.

ALTER TABLE push_evaluator_prompt_versions
    DROP CONSTRAINT IF EXISTS
        chk_push_evaluator_prompt_version_runtime_configuration;

ALTER TABLE push_evaluator_prompt_versions
    ADD CONSTRAINT chk_push_evaluator_prompt_version_runtime_configuration
        CHECK (
            jsonb_typeof(runtime_configuration_json) = 'object'
            AND runtime_configuration_json ->> 'mechanism'
                IN ('LLM', 'DETERMINISTIC')
            AND jsonb_typeof(runtime_configuration_json -> 'inputs') = 'array'
            AND jsonb_array_length(runtime_configuration_json -> 'inputs') > 0
            AND jsonb_typeof(runtime_configuration_json -> 'output') = 'object'
            AND (
                (
                    runtime_configuration_json ->> 'configurationVersion'
                        = 'push-configurable-evaluator-runtime-v1'
                    AND runtime_configuration_json -> 'output'
                        ->> 'schemaVersion' = 'configurable-evaluator-v1'
                    AND runtime_configuration_json ->> 'failureAction'
                        IN ('MARK_FAILED', 'REVIEW', 'ABSTAIN')
                )
                OR
                (
                    runtime_configuration_json ->> 'configurationVersion'
                        = 'push-configurable-evaluator-runtime-v2'
                    AND runtime_configuration_json ->> 'mechanism' = 'LLM'
                    AND runtime_configuration_json -> 'output'
                        ->> 'schemaVersion'
                        = 'configurable-evaluator-score-v2'
                    AND runtime_configuration_json ->> 'failureAction'
                        = 'MARK_FAILED'
                    AND jsonb_typeof(
                        runtime_configuration_json -> 'output' -> 'scoreScale'
                    ) = 'object'
                    AND runtime_configuration_json -> 'output' -> 'scoreScale'
                        ->> 'scaleVersion' = 'push-evaluator-score-scale-v1'
                    AND runtime_configuration_json -> 'output' -> 'scoreScale'
                        ->> 'direction' = 'HIGHER_IS_BETTER'
                    AND jsonb_typeof(
                        runtime_configuration_json -> 'output' -> 'scoreScale'
                            -> 'allowedValues'
                    ) = 'array'
                    AND jsonb_array_length(
                        runtime_configuration_json -> 'output' -> 'scoreScale'
                            -> 'allowedValues'
                    ) >= 2
                    AND jsonb_typeof(
                        runtime_configuration_json -> 'output' -> 'scoreScale'
                            -> 'anchors'
                    ) = 'array'
                    AND jsonb_array_length(
                        runtime_configuration_json -> 'output' -> 'scoreScale'
                            -> 'anchors'
                    ) = jsonb_array_length(
                        runtime_configuration_json -> 'output' -> 'scoreScale'
                            -> 'allowedValues'
                    )
                )
            )
        );

COMMENT ON COLUMN push_evaluator_prompt_versions.runtime_configuration_json IS
    'Immutable declarative evaluator runtime. Categorical v1 is historical; numeric v2 stores an exact anchored score scale and never maps technical failure to score zero.';
