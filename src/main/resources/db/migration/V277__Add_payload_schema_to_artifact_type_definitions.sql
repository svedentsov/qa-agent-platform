ALTER TABLE artifact_type_definitions
    ADD COLUMN IF NOT EXISTS payload_schema_json JSONB NOT NULL DEFAULT '{}'::jsonb;

WITH latest_contract AS (
    SELECT DISTINCT ON (contract.artifact_type)
        contract.artifact_type,
        contract.json_schema_json
    FROM artifact_contracts contract
    WHERE contract.status IN ('STABLE', 'EXPERIMENTAL')
      AND contract.json_schema_json IS NOT NULL
      AND contract.json_schema_json <> '{}'::jsonb
    ORDER BY contract.artifact_type, contract.schema_version DESC
)
UPDATE artifact_type_definitions definition
SET payload_schema_json = COALESCE(
        (
            SELECT default_contract.json_schema_json
            FROM artifact_contracts default_contract
            WHERE default_contract.id = definition.default_contract_id
              AND default_contract.json_schema_json IS NOT NULL
              AND default_contract.json_schema_json <> '{}'::jsonb
            LIMIT 1
        ),
        latest_contract.json_schema_json,
        '{}'::jsonb)
FROM latest_contract
WHERE latest_contract.artifact_type = definition.artifact_type
  AND definition.payload_schema_json = '{}'::jsonb;

COMMENT ON COLUMN artifact_type_definitions.payload_schema_json IS 'Config-first payload JSON Schema for the artifact type. Runtime response schemas prefer this registry schema before falling back to contract snapshots or synthesized profile schemas.';
