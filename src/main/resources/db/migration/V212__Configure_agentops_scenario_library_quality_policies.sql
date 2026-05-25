-- Scenario Library quality decisions must be driven by metadata, not by runtime constants.
-- Existing packages receive explicit policies; future packages copy or create their own attention_policy.

UPDATE agentops_scenario_package_metadata metadata
SET quality_gate_profile_code = COALESCE(
        NULLIF(BTRIM(metadata.quality_gate_profile_code), ''),
        CASE
            WHEN LOWER(metadata.check_type) IN ('regulatory', 'security', 'compliance', 'contract') THEN 'strict'
            WHEN LOWER(metadata.lifecycle_status) IN ('draft', 'experimental', 'exploratory') THEN 'exploratory'
            ELSE 'standard'
        END
    ),
    attention_policy = CASE
        WHEN metadata.attention_policy IS NULL OR metadata.attention_policy = '{}'::jsonb THEN
            CASE
                WHEN LOWER(metadata.check_type) IN ('regulatory', 'security', 'compliance', 'contract') THEN
                    '{
                      "scoreMin": 82,
                      "scoreCriticalMin": 70,
                      "coverageMin": 85,
                      "maxFailed30d": 0,
                      "failedWarningMin": 1,
                      "failedCriticalMin": 1,
                      "requireApproval": true
                    }'::jsonb
                WHEN LOWER(metadata.lifecycle_status) IN ('draft', 'experimental', 'exploratory') THEN
                    '{
                      "scoreMin": 65,
                      "scoreCriticalMin": 45,
                      "coverageMin": 50,
                      "maxFailed30d": 5,
                      "failedWarningMin": 1,
                      "failedCriticalMin": 6,
                      "requireApproval": false
                    }'::jsonb
                ELSE
                    '{
                      "scoreMin": 75,
                      "scoreCriticalMin": 60,
                      "coverageMin": 70,
                      "maxFailed30d": 2,
                      "failedWarningMin": 1,
                      "failedCriticalMin": 3,
                      "requireApproval": true
                    }'::jsonb
            END
        ELSE metadata.attention_policy
    END,
    updated_at = NOW()
WHERE metadata.quality_gate_profile_code IS NULL
   OR BTRIM(metadata.quality_gate_profile_code) = ''
   OR metadata.attention_policy IS NULL
   OR metadata.attention_policy = '{}'::jsonb;
