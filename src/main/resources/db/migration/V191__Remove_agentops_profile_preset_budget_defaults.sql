-- Presets describe evaluation policy shape only. Budget limits must be explicit
-- user configuration, not hidden seed defaults.
UPDATE agentops_evaluation_profile_presets
SET default_policy_settings = default_policy_settings - 'maxCostPerRunUsd',
    updated_at = NOW()
WHERE default_policy_settings ? 'maxCostPerRunUsd';
