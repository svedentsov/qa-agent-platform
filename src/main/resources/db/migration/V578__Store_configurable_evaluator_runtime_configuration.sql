-- Store the complete declarative execution contract with every immutable
-- evaluator version. The visible prompt remains in the encrypted evaluator
-- artifact; no hidden system/user prompt is introduced here.

ALTER TABLE push_evaluator_prompt_versions
    ADD COLUMN runtime_configuration_json JSONB NOT NULL DEFAULT
    '{
      "configurationVersion": "push-configurable-evaluator-runtime-v1",
      "mechanism": "LLM",
      "inputs": [
        {"name": "title", "source": "TITLE", "required": true},
        {"name": "description", "source": "DESCRIPTION", "required": true},
        {"name": "locale", "source": "LOCALE", "required": true},
        {"name": "campaign_type", "source": "CAMPAIGN_TYPE", "required": false}
      ],
      "output": {
        "schemaVersion": "configurable-evaluator-v1",
        "allowedOutcomes": [
          "COMPLIANT", "MINOR_DEVIATION", "MAJOR_DEVIATION",
          "VIOLATION", "REVIEW", "ABSTAIN"
        ],
        "evidenceRequired": true
      },
      "failureAction": "MARK_FAILED"
    }'::JSONB;

ALTER TABLE push_evaluator_prompt_versions
    ALTER COLUMN runtime_configuration_json DROP DEFAULT,
    ADD CONSTRAINT chk_push_evaluator_prompt_version_runtime_configuration
        CHECK (
            jsonb_typeof(runtime_configuration_json) = 'object'
            AND runtime_configuration_json ->> 'configurationVersion'
                = 'push-configurable-evaluator-runtime-v1'
            AND runtime_configuration_json ->> 'mechanism'
                IN ('LLM', 'DETERMINISTIC')
            AND jsonb_typeof(runtime_configuration_json -> 'inputs') = 'array'
            AND jsonb_array_length(runtime_configuration_json -> 'inputs') > 0
            AND jsonb_typeof(runtime_configuration_json -> 'output') = 'object'
            AND runtime_configuration_json -> 'output' ->> 'schemaVersion'
                = 'configurable-evaluator-v1'
            AND runtime_configuration_json ->> 'failureAction'
                IN ('MARK_FAILED', 'REVIEW', 'ABSTAIN')
        );

COMMENT ON COLUMN push_evaluator_prompt_versions.runtime_configuration_json IS
    'Immutable declarative execution mechanism, safe input bindings, output contract and failure action for this evaluator version.';
