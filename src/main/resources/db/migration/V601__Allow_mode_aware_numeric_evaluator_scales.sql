-- PCQG-E11: explicit score-scale modes.
-- Historical score-scale-v1 remains immutable and discrete. Forward
-- score-scale-v2 distinguishes binary endpoints from a continuous [0,1]
-- interval whose anchors are semantic guidance rather than an allowlist.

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
                        ->> 'direction' = 'HIGHER_IS_BETTER'
                    AND jsonb_typeof(
                        runtime_configuration_json -> 'output' -> 'scoreScale'
                            -> 'anchors'
                    ) = 'array'
                    AND (
                        (
                            runtime_configuration_json -> 'output'
                                -> 'scoreScale' ->> 'scaleVersion'
                                = 'push-evaluator-score-scale-v1'
                            AND jsonb_typeof(
                                runtime_configuration_json -> 'output'
                                    -> 'scoreScale' -> 'allowedValues'
                            ) = 'array'
                            AND jsonb_array_length(
                                runtime_configuration_json -> 'output'
                                    -> 'scoreScale' -> 'allowedValues'
                            ) >= 2
                            AND jsonb_array_length(
                                runtime_configuration_json -> 'output'
                                    -> 'scoreScale' -> 'anchors'
                            ) = jsonb_array_length(
                                runtime_configuration_json -> 'output'
                                    -> 'scoreScale' -> 'allowedValues'
                            )
                        )
                        OR
                        (
                            runtime_configuration_json -> 'output'
                                -> 'scoreScale' ->> 'scaleVersion'
                                = 'push-evaluator-score-scale-v2'
                            AND runtime_configuration_json -> 'output'
                                -> 'scoreScale' ->> 'mode'
                                IN ('BINARY', 'CONTINUOUS')
                            AND jsonb_typeof(
                                runtime_configuration_json -> 'output'
                                    -> 'scoreScale' -> 'allowedValues'
                            ) = 'array'
                            AND (
                                (
                                    runtime_configuration_json -> 'output'
                                        -> 'scoreScale' ->> 'mode' = 'BINARY'
                                    AND runtime_configuration_json -> 'output'
                                        -> 'scoreScale' -> 'allowedValues'
                                        = '[0, 1]'::jsonb
                                    AND jsonb_array_length(
                                        runtime_configuration_json -> 'output'
                                            -> 'scoreScale' -> 'anchors'
                                    ) = 2
                                )
                                OR
                                (
                                    runtime_configuration_json -> 'output'
                                        -> 'scoreScale' ->> 'mode'
                                        = 'CONTINUOUS'
                                    AND runtime_configuration_json -> 'output'
                                        -> 'scoreScale' -> 'allowedValues'
                                        = '[]'::jsonb
                                    AND jsonb_array_length(
                                        runtime_configuration_json -> 'output'
                                            -> 'scoreScale' -> 'anchors'
                                    ) >= 3
                                )
                            )
                        )
                    )
                )
            )
        );

COMMENT ON COLUMN push_evaluator_prompt_versions.runtime_configuration_json IS
    'Immutable declarative evaluator runtime. Numeric scale-v2 is explicitly BINARY {0,1} or CONTINUOUS decimal [0,1]; technical failures never become score zero.';
