-- Forward-only expansion of every semantic/profile task discriminator that
-- existed before the Tone of Voice task. No task is seeded by this migration.

ALTER TABLE push_semantic_stage_attempts
    DROP CONSTRAINT IF EXISTS chk_push_semantic_stage_attempts_task,
    ADD CONSTRAINT chk_push_semantic_stage_attempts_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_batches
    DROP CONSTRAINT IF EXISTS chk_push_semantic_batches_task,
    ADD CONSTRAINT chk_push_semantic_batches_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_stage_results
    DROP CONSTRAINT IF EXISTS chk_push_semantic_stage_results_task,
    ADD CONSTRAINT chk_push_semantic_stage_results_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_calibration_reports
    DROP CONSTRAINT IF EXISTS chk_push_semantic_calibration_task,
    ADD CONSTRAINT chk_push_semantic_calibration_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT',
            'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY',
            'FINDING_VERIFY',
            'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_artifact_manifests
    DROP CONSTRAINT IF EXISTS chk_push_semantic_artifact_manifest_task,
    ADD CONSTRAINT chk_push_semantic_artifact_manifest_task
        CHECK (
            semantic_task_type IS NULL
            OR semantic_task_type IN (
                'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
                'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
                'REMEDIATION_PLAN', 'TONE_OF_VOICE_EVALUATE'
            )
        );

ALTER TABLE push_semantic_budget_reservations
    DROP CONSTRAINT IF EXISTS chk_push_semantic_budget_task,
    ADD CONSTRAINT chk_push_semantic_budget_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_task_profile_families
    DROP CONSTRAINT IF EXISTS chk_push_task_profile_family_task,
    ADD CONSTRAINT chk_push_task_profile_family_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_prompt_artifacts
    DROP CONSTRAINT IF EXISTS chk_push_prompt_artifact_task,
    ADD CONSTRAINT chk_push_prompt_artifact_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_task_profile_versions
    DROP CONSTRAINT IF EXISTS chk_push_task_profile_version_task,
    ADD CONSTRAINT chk_push_task_profile_version_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_evaluation_profile_draft_task_bindings
    DROP CONSTRAINT IF EXISTS chk_push_draft_task_binding_task,
    ADD CONSTRAINT chk_push_draft_task_binding_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_evaluation_profile_version_task_bindings
    DROP CONSTRAINT IF EXISTS chk_push_profile_version_task_type,
    ADD CONSTRAINT chk_push_profile_version_task_type
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_acceptance_corpora
    DROP CONSTRAINT IF EXISTS chk_push_acceptance_corpus_task,
    ADD CONSTRAINT chk_push_acceptance_corpus_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));

ALTER TABLE push_semantic_calibration_jobs
    DROP CONSTRAINT IF EXISTS chk_push_calibration_job_task,
    ADD CONSTRAINT chk_push_calibration_job_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
            'TONE_OF_VOICE_EVALUATE'
        ));
