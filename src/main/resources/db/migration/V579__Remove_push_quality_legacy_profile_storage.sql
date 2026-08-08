-- Final storage cutover for configurable Push evaluators.
--
-- Applied migrations are intentionally left unchanged.  This migration drops
-- only stores that belonged to the retired profile-prompt, hidden context,
-- calibration and Tone-of-Voice-specific paths. Seeded corpora and disposable test
-- information are deleted with those stores and are not copied elsewhere.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

-- Refuse the cutover if a live table added after V578 points at a retired
-- relation.  DROP without CASCADE is the second line of defence against an
-- accidental removal of an unknown dependent object.
DO $assert_no_external_legacy_dependents$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM pg_constraint dependency
         WHERE dependency.contype = 'f'
           AND dependency.confrelid::REGCLASS::TEXT IN (
               'push_semantic_task_profile_families',
               'push_semantic_prompt_artifacts',
               'push_semantic_task_profile_versions',
               'push_evaluation_profile_draft_task_bindings',
               'push_evaluation_profile_version_task_bindings',
               'push_semantic_acceptance_corpora',
               'push_semantic_calibration_jobs',
               'push_semantic_calibration_reports',
               'push_tone_of_voice_run_contexts',
               'push_tone_of_voice_row_contexts',
               'push_tov_calibration_corpora',
               'push_tov_calibration_reports',
               'push_tov_calibration_jobs',
               'push_evaluator_row_context_snapshots',
               'push_evaluator_run_context_snapshots',
               'push_evaluator_prompt_legacy_mappings',
               'push_legacy_profile_retirement_evidence',
               'push_evaluator_profile_runtime_materializations'
           )
           AND dependency.conrelid::REGCLASS::TEXT NOT IN (
               'push_semantic_task_profile_families',
               'push_semantic_prompt_artifacts',
               'push_semantic_task_profile_versions',
               'push_evaluation_profile_draft_task_bindings',
               'push_evaluation_profile_version_task_bindings',
               'push_semantic_acceptance_corpora',
               'push_semantic_calibration_jobs',
               'push_semantic_calibration_reports',
               'push_tone_of_voice_run_contexts',
               'push_tone_of_voice_row_contexts',
               'push_tov_calibration_corpora',
               'push_tov_calibration_reports',
               'push_tov_calibration_jobs',
               'push_evaluator_row_context_snapshots',
               'push_evaluator_run_context_snapshots',
               'push_evaluator_prompt_legacy_mappings',
               'push_legacy_profile_retirement_evidence',
               'push_evaluator_profile_runtime_materializations'
           )
    ) THEN
        RAISE EXCEPTION
            'a non-legacy relation still references Push legacy storage';
    END IF;
END
$assert_no_external_legacy_dependents$;

-- The operational wipe below names the complete V578 Push data graph.  A
-- child outside that set would make the wipe incomplete, so detect it before
-- changing any data.  Children that are retired later in this migration are
-- part of the accepted closure as well.
DO $assert_operational_wipe_dependency_closure$
BEGIN
    IF EXISTS (
        WITH operational_relation(name) AS (VALUES
            ('push_agentops_publication_outbox'),
            ('push_content_revisions'),
            ('push_corrected_run_inputs'),
            ('push_corrected_run_review_snapshots'),
            ('push_dashboard_snapshot_tokens'),
            ('push_dashboard_snapshots'),
            ('push_evaluation_batch_promotions'),
            ('push_evaluation_batch_staging'),
            ('push_evaluation_clusters'),
            ('push_evaluation_export_selections'),
            ('push_evaluation_exports'),
            ('push_evaluation_findings'),
            ('push_evaluation_jobs'),
            ('push_evaluation_profile_commands'),
            ('push_evaluation_profile_defaults'),
            ('push_evaluation_profile_drafts'),
            ('push_evaluation_profile_events'),
            ('push_evaluation_profile_families'),
            ('push_evaluation_profile_version_bindings'),
            ('push_evaluation_profiles'),
            ('push_evaluation_rows'),
            ('push_evaluation_run_commands'),
            ('push_evaluation_runs'),
            ('push_evaluation_state_events'),
            ('push_evaluator_profile_default_events'),
            ('push_evaluator_profile_publications'),
            ('push_personalization_actions'),
            ('push_personalization_bandit_policies'),
            ('push_personalization_decision_actions'),
            ('push_personalization_decisions'),
            ('push_personalization_experiment_arms'),
            ('push_personalization_experiments'),
            ('push_personalization_outcomes'),
            ('push_personalization_send_events'),
            ('push_profile_preview_requests'),
            ('push_profile_v3_publication_snapshots'),
            ('push_tov_project_reference_versions'),
            ('push_tov_project_reference_drafts'),
            ('push_tov_project_reference_commands'),
            ('push_tov_project_reference_events'),
            ('push_project_operational_observations'),
            ('push_reference_snapshots'),
            ('push_retention_work'),
            ('push_row_evaluation_attempts'),
            ('push_row_evaluation_commands'),
            ('push_row_evaluation_jobs'),
            ('push_row_evaluations'),
            ('push_row_metric_results'),
            ('push_row_review_decisions'),
            ('push_row_review_projections'),
            ('push_semantic_artifact_manifests'),
            ('push_semantic_batches'),
            ('push_semantic_budget_reservations'),
            ('push_semantic_budget_scopes'),
            ('push_semantic_cluster_memberships'),
            ('push_semantic_clustering_runs'),
            ('push_semantic_content_embeddings'),
            ('push_semantic_execution_approvals'),
            ('push_semantic_finding_lineage'),
            ('push_semantic_llm_exchanges'),
            ('push_semantic_stage_attempts'),
            ('push_semantic_stage_results'),
            ('push_user_context_snapshots')
        ),
        retired_relation(name) AS (VALUES
            ('push_semantic_task_profile_families'),
            ('push_semantic_prompt_artifacts'),
            ('push_semantic_task_profile_versions'),
            ('push_evaluation_profile_draft_task_bindings'),
            ('push_evaluation_profile_version_task_bindings'),
            ('push_semantic_acceptance_corpora'),
            ('push_semantic_calibration_jobs'),
            ('push_semantic_calibration_reports'),
            ('push_tone_of_voice_run_contexts'),
            ('push_tone_of_voice_row_contexts'),
            ('push_tov_calibration_corpora'),
            ('push_tov_calibration_reports'),
            ('push_tov_calibration_jobs'),
            ('push_evaluator_row_context_snapshots'),
            ('push_evaluator_run_context_snapshots'),
            ('push_evaluator_prompt_legacy_mappings'),
            ('push_legacy_profile_retirement_evidence'),
            ('push_evaluator_profile_runtime_materializations')
        )
        SELECT 1
          FROM pg_constraint dependency
         WHERE dependency.contype = 'f'
           AND dependency.confrelid::REGCLASS::TEXT IN (
               SELECT name FROM operational_relation
           )
           AND dependency.conrelid::REGCLASS::TEXT NOT IN (
               SELECT name FROM operational_relation
               UNION ALL
               SELECT name FROM retired_relation
           )
    ) THEN
        RAISE EXCEPTION
            'the Push operational wipe does not contain every FK child';
    END IF;
END
$assert_operational_wipe_dependency_closure$;

-- AgentOps scorecards are a projection outside the push_* namespace and have
-- no FK back to the run.  Capture exact Push run identities before the wipe
-- and remove only projections derived from those runs.
CREATE TEMP TABLE push_v579_retired_run_ids AS
SELECT id AS run_id, project_id
  FROM push_evaluation_runs;

DO $delete_retired_push_agentops_projections$
BEGIN
    -- The modular Push migration profile intentionally omits AgentOps.
    IF to_regclass('public.agentops_scorecards') IS NULL THEN
        RETURN;
    END IF;

    IF to_regclass('public.agent_alerts') IS NOT NULL THEN
        EXECUTE $sql$
            DELETE FROM public.agent_alerts alert
            USING public.agentops_scorecards scorecard,
                  pg_temp.push_v579_retired_run_ids retired_run
            WHERE alert.scorecard_id = scorecard.id
              AND scorecard.run_id = retired_run.run_id
              AND scorecard.project_id = retired_run.project_id
        $sql$;
    END IF;

    EXECUTE $sql$
        DELETE FROM public.agentops_scorecards scorecard
        USING pg_temp.push_v579_retired_run_ids retired_run
        WHERE scorecard.run_id = retired_run.run_id
          AND scorecard.project_id = retired_run.project_id
    $sql$;
END
$delete_retired_push_agentops_projections$;

-- The former profile-v3 snapshot relation remains the active immutable
-- profile snapshot store.  Its historical rows are deliberately disposable;
-- retain the storage contract under generation-free names for new V1 writes.
TRUNCATE TABLE push_profile_v3_publication_snapshots;

DROP TRIGGER trg_push_profile_v3_evaluator_lifecycle
    ON push_profile_v3_publication_snapshots;
DROP FUNCTION guard_push_profile_v3_evaluator_lifecycle();

ALTER TABLE push_profile_v3_publication_snapshots
    RENAME TO push_profile_publication_snapshots;

ALTER TABLE push_profile_publication_snapshots
    RENAME CONSTRAINT push_profile_v3_publication_snapshots_pkey
        TO push_profile_publication_snapshots_pkey;
ALTER TABLE push_profile_publication_snapshots
    RENAME CONSTRAINT fk_push_profile_v3_snapshot_family
        TO fk_push_profile_snapshot_family;
ALTER TABLE push_profile_publication_snapshots
    RENAME CONSTRAINT fk_push_profile_v3_snapshot_profile
        TO fk_push_profile_snapshot_profile;
ALTER TABLE push_profile_publication_snapshots
    RENAME CONSTRAINT chk_push_profile_v3_snapshot_hashes
        TO chk_push_profile_snapshot_hashes;
ALTER TABLE push_profile_publication_snapshots
    RENAME CONSTRAINT chk_push_profile_v3_snapshot_payload
        TO chk_push_profile_snapshot_payload;
ALTER TABLE push_profile_publication_snapshots
    RENAME CONSTRAINT chk_push_profile_v3_snapshot_versions
        TO chk_push_profile_snapshot_versions;

ALTER INDEX idx_push_profile_v3_snapshots_family
    RENAME TO idx_push_profile_snapshots_family;
ALTER TRIGGER trg_push_profile_v3_snapshots_append_only
    ON push_profile_publication_snapshots
    RENAME TO trg_push_profile_snapshots_append_only;

ALTER TABLE push_profile_publication_snapshots
    DROP CONSTRAINT chk_push_profile_snapshot_versions;
ALTER TABLE push_profile_publication_snapshots
    ADD CONSTRAINT chk_push_profile_snapshot_versions
        CHECK (
            snapshot_version = 'push-profile-publication-snapshot-v1'
            AND form_schema_version = 'push-profile-builder-form-v1'
            AND profile_schema_version = 'push-evaluation-profile-v1'
            AND jsonb_typeof(
                    publication_snapshot_json -> 'resolvedEvaluators'
                ) = 'array'
            AND jsonb_array_length(
                    publication_snapshot_json -> 'resolvedEvaluators'
                ) > 0
            AND NOT jsonb_path_exists(
                publication_snapshot_json,
                '$."resolvedEvaluators"[*]?(!(exists (@."versionBinding")))'
            )
            AND NOT jsonb_path_exists(
                publication_snapshot_json,
                '$."resolvedEvaluators"[*]."versionBinding"?(@.type() != "object")'
            )
            AND btrim(policy_version) <> ''
            AND btrim(score_definition_version) <> ''
        );

CREATE FUNCTION guard_push_profile_evaluator_lifecycle()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_profile_evaluator_lifecycle$
DECLARE
    bound_definition RECORD;
BEGIN
    FOR bound_definition IN
        SELECT definition.evaluator_code, definition.lifecycle_state
          FROM jsonb_array_elements(
                   NEW.publication_snapshot_json -> 'resolvedEvaluators'
               ) evaluator
          JOIN push_evaluator_definitions definition
            ON definition.project_id = NEW.project_id
           AND definition.evaluator_code = evaluator ->> 'evaluatorCode'
         FOR SHARE OF definition
    LOOP
        IF bound_definition.lifecycle_state = 'ARCHIVED' THEN
            RAISE EXCEPTION
                'archived Push evaluator cannot be newly bound: %',
                bound_definition.evaluator_code
                USING ERRCODE = '23514';
        END IF;
    END LOOP;
    RETURN NEW;
END
$guard_push_profile_evaluator_lifecycle$;

CREATE TRIGGER trg_push_profile_evaluator_lifecycle
    BEFORE INSERT ON push_profile_publication_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_profile_evaluator_lifecycle();

COMMENT ON TABLE push_profile_publication_snapshots IS
    'Immutable V1 profile authority with exact evaluator version bindings; prompt content and metadata are owned by evaluator versions.';
COMMENT ON FUNCTION guard_push_profile_evaluator_lifecycle() IS
    'Rejects a new profile snapshot if it binds an archived evaluator.';

-- Calibration is not part of the configurable evaluator lifecycle.  Remove
-- the profile policy and definition flag, and replace the calibration-only
-- prompt transition with ordinary append-only prompt versions.  Existing
-- prompt text/version lineage remains catalog data; only the obsolete
-- CALIBRATED label is folded into DEVELOPMENT_PASSED.
ALTER TABLE push_evaluation_profiles
    DROP CONSTRAINT chk_push_evaluation_profiles_json,
    DROP COLUMN calibration_policy,
    ADD CONSTRAINT chk_push_evaluation_profiles_json
        CHECK (
            jsonb_typeof(platform_profile) = 'object'
            AND jsonb_typeof(brand_policy) = 'object'
            AND jsonb_typeof(rules_json) = 'object'
            AND jsonb_typeof(thresholds_json) = 'object'
            AND jsonb_typeof(model_capability_profile) = 'object'
        );

DROP TRIGGER trg_push_evaluator_prompt_versions_guarded
    ON push_evaluator_prompt_versions;
DROP TRIGGER trg_push_direct_delete_guard
    ON push_evaluator_prompt_versions;
DROP FUNCTION guard_push_evaluator_prompt_version_mutation();

ALTER TABLE push_evaluator_prompt_versions
    DROP CONSTRAINT chk_push_evaluator_prompt_version_quality;

UPDATE push_evaluator_prompt_versions
   SET quality_state = 'DEVELOPMENT_PASSED'
 WHERE quality_state = 'CALIBRATED';

ALTER TABLE push_evaluator_prompt_versions
    ADD CONSTRAINT chk_push_evaluator_prompt_version_quality
        CHECK (quality_state IN ('NEEDS_CHECK', 'DEVELOPMENT_PASSED'));

-- A project bootstrap now persists the real initial evaluator prompt as
-- version 1.  Later versions must point at their concrete predecessor; the
-- former version >= 2 rule existed only because version 1 was virtual.
ALTER TABLE push_evaluator_prompt_versions
    ALTER COLUMN base_version_id DROP NOT NULL,
    DROP CONSTRAINT chk_push_evaluator_prompt_version_number,
    ADD CONSTRAINT chk_push_evaluator_prompt_version_number
        CHECK (version_number >= 1),
    ADD CONSTRAINT chk_push_evaluator_prompt_version_lineage
        CHECK (
            (version_number = 1 AND base_version_id IS NULL)
            OR (version_number >= 2 AND base_version_id IS NOT NULL)
        );

COMMENT ON COLUMN push_evaluator_prompt_versions.base_version_id IS
    'Null only for the persisted initial V1 prompt; later versions bind their predecessor.';

-- Remove the last calibration compatibility fields from current operational
-- storage.  Rewrite the three retained database functions first so dropping
-- the columns remains fail-closed and does not cascade through shared APIs.
DO $rewrite_retained_push_functions_without_calibration$
DECLARE
    source_definition TEXT;
    rewritten_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(
               'guard_terminal_push_row_evaluation()'::REGPROCEDURE
           )
      INTO source_definition;
    rewritten_definition := regexp_replace(
        source_definition,
        E'\\n[[:space:]]*OR NEW\\.calibration_profile_version[[:space:]]+IS DISTINCT FROM OLD\\.calibration_profile_version',
        '',
        'g'
    );
    IF rewritten_definition = source_definition
       OR lower(rewritten_definition) LIKE '%calibration_profile_version%'
    THEN
        RAISE EXCEPTION
            'could not remove calibration lineage from row guard';
    END IF;
    EXECUTE rewritten_definition;

    SELECT pg_get_functiondef(
               'promote_push_evaluation_batch(uuid)'::REGPROCEDURE
           )
      INTO source_definition;
    rewritten_definition := replace(
        source_definition,
        E'        calibration_status, recommendation_policy_version,',
        E'        recommendation_policy_version,'
    );
    rewritten_definition := replace(
        rewritten_definition,
        E'           ''NOT_APPLICABLE'',\n           batch_payload #>> ''{context,recommendationPolicyVersion}'',',
        E'           batch_payload #>> ''{context,recommendationPolicyVersion}'','
    );
    rewritten_definition := replace(
        rewritten_definition,
        E'        calibration_status, evidence, details_json, source,',
        E'        evidence, details_json, source,'
    );
    rewritten_definition := replace(
        rewritten_definition,
        E'           ''NOT_APPLICABLE'',\n           finding -> ''evidence'',',
        E'           finding -> ''evidence'','
    );
    IF rewritten_definition = source_definition
       OR lower(rewritten_definition) LIKE '%calibration_status%'
    THEN
        RAISE EXCEPTION
            'could not remove calibration fields from batch promotion';
    END IF;
    EXECUTE rewritten_definition;

    SELECT pg_get_functiondef(
               'push_quality_product_row_snapshots_v1(uuid,uuid,timestamp with time zone)'::REGPROCEDURE
           )
      INTO source_definition;
    rewritten_definition := replace(
        source_definition,
        'model_fingerprint text, calibration_profile_version text, recommendation_policy_version text',
        'model_fingerprint text, recommendation_policy_version text'
    );
    rewritten_definition := replace(
        rewritten_definition,
        E'           evaluation.model_fingerprint::text,\n           evaluation.calibration_profile_version::text,\n           evaluation.recommendation_policy_version::text,',
        E'           evaluation.model_fingerprint::text,\n           evaluation.recommendation_policy_version::text,'
    );
    IF rewritten_definition = source_definition
       OR lower(rewritten_definition) LIKE '%calibration_profile_version%'
    THEN
        RAISE EXCEPTION
            'could not remove calibration lineage from product snapshot';
    END IF;
    DROP FUNCTION push_quality_product_row_snapshots_v1(
        UUID,
        UUID,
        TIMESTAMPTZ
    );
    EXECUTE rewritten_definition;
    REVOKE ALL ON FUNCTION push_quality_product_row_snapshots_v1(
        UUID,
        UUID,
        TIMESTAMPTZ
    ) FROM PUBLIC;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION push_quality_product_row_snapshots_v1(
            UUID,
            UUID,
            TIMESTAMPTZ
        ) TO qa_runtime;
    END IF;
END
$rewrite_retained_push_functions_without_calibration$;

ALTER TABLE push_evaluation_findings
    DROP CONSTRAINT chk_push_evaluation_findings_calibration,
    DROP CONSTRAINT chk_push_evaluation_findings_reliability,
    DROP COLUMN calibration_status,
    DROP COLUMN calibrated_reliability,
    DROP COLUMN calibration_profile_version;

ALTER TABLE push_row_evaluations
    DROP CONSTRAINT chk_push_row_evaluations_calibration,
    DROP CONSTRAINT chk_push_row_evaluations_semantic_state,
    DROP COLUMN calibration_profile_version,
    DROP COLUMN calibration_status;

ALTER TABLE push_semantic_stage_attempts
    DROP COLUMN calibration_profile_version;

ALTER TABLE push_semantic_clustering_runs
    DROP CONSTRAINT chk_push_semantic_clustering_runs_hashes,
    DROP CONSTRAINT chk_push_semantic_clustering_runs_profile,
    DROP COLUMN calibration_manifest_digest,
    ADD CONSTRAINT chk_push_semantic_clustering_runs_hashes
        CHECK (
            config_fingerprint ~ '^[0-9a-f]{64}$'
            AND (
                embedding_model_digest IS NULL
                OR embedding_model_digest ~ '^[0-9a-f]{64}$'
            )
            AND (
                input_fingerprint IS NULL
                OR input_fingerprint ~ '^[0-9a-f]{64}$'
            )
        ),
    ADD CONSTRAINT chk_push_semantic_clustering_runs_profile
        CHECK (
            status IN ('FAILED', 'NOT_CONFIGURED')
            OR (
                profile_version IS NOT NULL
                AND algorithm_version IS NOT NULL
                AND candidate_index_version IS NOT NULL
                AND embedding_version IS NOT NULL
                AND embedding_model_digest IS NOT NULL
                AND normalization_version IS NOT NULL
                AND threshold_version IS NOT NULL
                AND cosine_threshold IS NOT NULL
                AND max_candidates_per_content IS NOT NULL
                AND input_fingerprint IS NOT NULL
            )
        );

-- These constraints are restored after the explicit operational wipe so old
-- disposable enum values do not need to be translated.
ALTER TABLE push_evaluation_rows
    DROP CONSTRAINT chk_push_evaluation_rows_semantic_state;
ALTER TABLE push_evaluation_profile_events
    DROP CONSTRAINT chk_push_profile_events_type;

CREATE TRIGGER trg_push_evaluator_prompt_versions_append_only
    BEFORE UPDATE ON push_evaluator_prompt_versions
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_direct_delete_guard
    BEFORE DELETE ON push_evaluator_prompt_versions
    FOR EACH ROW
    WHEN (pg_trigger_depth() = 0)
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

DO $revoke_evaluator_prompt_calibration_update$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE UPDATE (quality_state)
            ON TABLE push_evaluator_prompt_versions
            FROM qa_runtime;
    END IF;
END
$revoke_evaluator_prompt_calibration_update$;

-- V553 temporarily permitted one family backfill.  The backfill is complete;
-- family is now ordinary immutable catalog data with no Tone-of-Voice branch
-- and no calibration state.
CREATE OR REPLACE FUNCTION guard_push_evaluator_definition_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_evaluator_definition_mutation$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.ownership_kind <> 'PROJECT'
            OR OLD.lifecycle_state <> 'DRAFT'
            OR OLD.ever_bound
            OR OLD.ever_executed
            OR EXISTS (
                SELECT 1
                  FROM push_evaluator_prompt_definitions prompt_definition
                 WHERE prompt_definition.project_id = OLD.project_id
                   AND prompt_definition.evaluator_code = OLD.evaluator_code
            )
        THEN
            RAISE EXCEPTION 'push evaluator definition requires archive'
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.implementation_key IS DISTINCT FROM OLD.implementation_key
        OR NEW.ownership_kind IS DISTINCT FROM OLD.ownership_kind
        OR NEW.family_code IS DISTINCT FROM OLD.family_code
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR (OLD.ever_bound AND NOT NEW.ever_bound)
        OR (OLD.ever_executed AND NOT NEW.ever_executed)
        OR NEW.definition_revision <> OLD.definition_revision + 1
        OR NEW.updated_at < OLD.updated_at
    THEN
        RAISE EXCEPTION 'push evaluator definition mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$guard_push_evaluator_definition_mutation$;

ALTER TABLE push_evaluator_definitions
    DROP COLUMN ever_calibrated;

COMMENT ON COLUMN push_evaluator_definitions.family_code IS
    'Immutable evaluator category supplied as catalog data.';

-- V566 allowed deletion through an evidence table that is retired below.
-- Restore the original strict profile immutability rule before dropping it.
CREATE OR REPLACE FUNCTION guard_push_evaluation_profile_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_evaluation_profile_mutation$
BEGIN
    IF OLD.status IN ('PUBLISHED', 'RETIRED') THEN
        RAISE EXCEPTION 'published push evaluation profiles are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END
$guard_push_evaluation_profile_mutation$;

COMMENT ON FUNCTION guard_push_evaluation_profile_mutation() IS
    'Preserves immutable published and retired profile versions.';

-- Retire the two calibration stores.  The acceptance corpus and its job have
-- a deliberate mutual FK; remove that one edge before dropping both tables.
DROP TABLE push_tov_calibration_reports;
DROP TABLE push_tov_calibration_jobs;
DROP TABLE push_tov_calibration_corpora;
DROP TABLE push_semantic_calibration_reports;

ALTER TABLE push_semantic_acceptance_corpora
    DROP CONSTRAINT fk_push_acceptance_corpus_job;
DROP TABLE push_semantic_calibration_jobs;
DROP TABLE push_semantic_acceptance_corpora;

-- Remove the exact-profile compatibility bridge and old combined task-prompt
-- ownership.  Evaluator-owned prompt versions remain authoritative.
DROP TABLE push_evaluator_prompt_legacy_mappings;
DROP TABLE push_evaluation_profile_draft_task_bindings;
DROP TABLE push_evaluation_profile_version_task_bindings;
DROP TABLE push_semantic_task_profile_versions;
DROP TABLE push_semantic_prompt_artifacts;
DROP TABLE push_semantic_task_profile_families;

-- Runtime materialization sidecars were only a compatibility fallback for
-- publications without their own configuration.  V1 publications own the
-- exact runtime_configuration_json directly.
DROP TABLE push_evaluator_profile_runtime_materializations;

-- Context is supplied directly to each evaluator call.  No hidden profile,
-- run or row context sidecar is retained or migrated.
DROP TABLE push_tone_of_voice_row_contexts;
DROP TABLE push_tone_of_voice_run_contexts;
DROP TABLE push_evaluator_row_context_snapshots;
DROP TABLE push_evaluator_run_context_snapshots;

-- The project dictionary CRUD is current functionality, but its physical
-- schema was introduced under a Tone-of-Voice name.  Discard all old entries
-- and keep the same encrypted/versioned contract under category-independent
-- names.  No dictionary content is migrated.
TRUNCATE TABLE
    push_tov_project_reference_events,
    push_tov_project_reference_commands,
    push_tov_project_reference_drafts,
    push_tov_project_reference_versions;

DROP TRIGGER trg_guard_push_tov_reference_version_update
    ON push_tov_project_reference_versions;
DROP TRIGGER trg_push_direct_delete_guard
    ON push_tov_project_reference_versions;
DROP FUNCTION guard_push_tov_reference_version_mutation();

ALTER TABLE push_tov_project_reference_versions
    RENAME TO push_project_dictionary_versions;
ALTER TABLE push_tov_project_reference_drafts
    RENAME TO push_project_dictionary_drafts;
ALTER TABLE push_tov_project_reference_commands
    RENAME TO push_project_dictionary_commands;
ALTER TABLE push_tov_project_reference_events
    RENAME TO push_project_dictionary_events;

ALTER TABLE push_project_dictionary_versions
    RENAME COLUMN reference_type TO dictionary_type;
ALTER TABLE push_project_dictionary_drafts
    RENAME COLUMN reference_type TO dictionary_type;
ALTER TABLE push_project_dictionary_events
    RENAME COLUMN reference_type TO dictionary_type;

ALTER TABLE push_project_dictionary_versions
    DROP CONSTRAINT chk_push_tov_ref_version_type,
    ADD CONSTRAINT chk_push_project_dictionary_version_type
        CHECK (dictionary_type ~ '^[A-Z][A-Z0-9_]{1,47}$');
ALTER TABLE push_project_dictionary_drafts
    DROP CONSTRAINT chk_push_tov_ref_draft_type,
    ADD CONSTRAINT chk_push_project_dictionary_draft_type
        CHECK (dictionary_type ~ '^[A-Z][A-Z0-9_]{1,47}$');

DO $rename_project_dictionary_constraints$
DECLARE
    constraint_row RECORD;
    renamed TEXT;
BEGIN
    FOR constraint_row IN
        SELECT conrelid::REGCLASS AS table_name, conname
          FROM pg_constraint
         WHERE conrelid IN (
             'push_project_dictionary_versions'::REGCLASS,
             'push_project_dictionary_drafts'::REGCLASS,
             'push_project_dictionary_commands'::REGCLASS,
             'push_project_dictionary_events'::REGCLASS
         )
           AND lower(conname) LIKE '%tov%'
         ORDER BY conname
    LOOP
        renamed := replace(
            replace(
                constraint_row.conname,
                'push_tov_project_reference',
                'push_project_dictionary'
            ),
            'push_tov_ref',
            'push_project_dictionary'
        );
        EXECUTE format(
            'ALTER TABLE %s RENAME CONSTRAINT %I TO %I',
            constraint_row.table_name,
            constraint_row.conname,
            renamed
        );
    END LOOP;
END
$rename_project_dictionary_constraints$;

DO $rename_project_dictionary_indexes$
DECLARE
    index_row RECORD;
    renamed TEXT;
BEGIN
    FOR index_row IN
        SELECT schemaname, indexname
          FROM pg_indexes
         WHERE schemaname = 'public'
           AND tablename IN (
               'push_project_dictionary_versions',
               'push_project_dictionary_drafts',
               'push_project_dictionary_commands',
               'push_project_dictionary_events'
           )
           AND lower(indexname) LIKE '%tov%'
         ORDER BY indexname
    LOOP
        renamed := replace(
            replace(
                index_row.indexname,
                'push_tov_project_reference',
                'push_project_dictionary'
            ),
            'push_tov_ref',
            'push_project_dictionary'
        );
        EXECUTE format(
            'ALTER INDEX %I.%I RENAME TO %I',
            index_row.schemaname,
            index_row.indexname,
            renamed
        );
    END LOOP;
END
$rename_project_dictionary_indexes$;

CREATE FUNCTION guard_push_project_dictionary_version_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_project_dictionary_version_mutation$
BEGIN
    RAISE EXCEPTION 'Published project dictionary versions are immutable'
        USING ERRCODE = '55000';
END
$guard_push_project_dictionary_version_mutation$;

CREATE TRIGGER trg_guard_push_project_dictionary_version_update
    BEFORE UPDATE ON push_project_dictionary_versions
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_project_dictionary_version_mutation();

CREATE TRIGGER trg_push_direct_delete_guard
    BEFORE DELETE ON push_project_dictionary_versions
    FOR EACH ROW
    WHEN (pg_trigger_depth() = 0)
    EXECUTE FUNCTION guard_push_project_dictionary_version_mutation();

COMMENT ON TABLE push_project_dictionary_versions IS
    'Immutable encrypted project dictionary versions.';
COMMENT ON TABLE push_project_dictionary_drafts IS
    'Mutable encrypted project dictionary drafts.';
COMMENT ON TABLE push_project_dictionary_commands IS
    'Idempotent project dictionary publication commands.';
COMMENT ON TABLE push_project_dictionary_events IS
    'Append-only project dictionary lifecycle events.';
COMMENT ON COLUMN push_project_dictionary_versions.dictionary_type IS
    'User-configured project dictionary type.';
COMMENT ON COLUMN push_project_dictionary_drafts.dictionary_type IS
    'User-configured project dictionary type.';
COMMENT ON COLUMN push_project_dictionary_events.dictionary_type IS
    'User-configured project dictionary type recorded by the lifecycle event.';

-- Keep existing role grants and dependency edges by retaining the permission
-- UUID while replacing its old family-specific public code.  async_tasks is
-- the only relation that references the mutable code rather than the UUID.
DO $rename_push_dictionary_permission$
DECLARE
    dictionary_permission_id UUID;
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;

    SELECT id
      INTO dictionary_permission_id
      FROM iam_permissions
     WHERE code = 'TOV_REFERENCE_EDIT';

    IF dictionary_permission_id IS NULL THEN
        RAISE EXCEPTION
            'legacy dictionary permission TOV_REFERENCE_EDIT is missing';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM iam_permissions
         WHERE code = 'PUSH_QUALITY_DICTIONARY_EDIT'
           AND id <> dictionary_permission_id
    ) THEN
        RAISE EXCEPTION
            'generic dictionary permission code already belongs to another row';
    END IF;

    IF to_regclass('public.async_tasks') IS NOT NULL THEN
        EXECUTE $ddl$
            ALTER TABLE async_tasks
                DROP CONSTRAINT fk_async_tasks_required_permission
        $ddl$;
        UPDATE async_tasks
           SET required_permission = 'PUSH_QUALITY_DICTIONARY_EDIT'
         WHERE required_permission = 'TOV_REFERENCE_EDIT';
    END IF;

    UPDATE iam_permissions
       SET code = 'PUSH_QUALITY_DICTIONARY_EDIT',
           name = 'Редактирование справочников push-контента',
           description =
               'Создание, изменение и публикация версионируемых справочников проекта.'
     WHERE id = dictionary_permission_id;

    IF to_regclass('public.async_tasks') IS NOT NULL THEN
        EXECUTE $ddl$
            ALTER TABLE async_tasks
                ADD CONSTRAINT fk_async_tasks_required_permission
                FOREIGN KEY (required_permission)
                REFERENCES iam_permissions(code)
                ON DELETE RESTRICT
        $ddl$;
    END IF;
END
$rename_push_dictionary_permission$;

-- Calibration and disposable prompt checks no longer exist in the product.
-- Remove their permission in explicit foreign-key order; do not preserve
-- grants or dependency edges for an operation that cannot be performed.
DO $remove_push_prompt_calibration_permission$
DECLARE
    calibration_permission_id UUID;
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;

    SELECT id
      INTO calibration_permission_id
      FROM iam_permissions
     WHERE code = 'PUSH_QUALITY_PROMPT_CALIBRATE';

    IF calibration_permission_id IS NULL THEN
        RETURN;
    END IF;

    IF to_regclass('public.async_tasks') IS NOT NULL THEN
        UPDATE async_tasks
           SET required_permission = 'PUSH_QUALITY_PROMPT_EDIT'
         WHERE required_permission = 'PUSH_QUALITY_PROMPT_CALIBRATE';
    END IF;

    IF to_regclass('public.iam_role_permissions') IS NOT NULL THEN
        DELETE FROM iam_role_permissions
         WHERE permission_id = calibration_permission_id;
    END IF;

    IF to_regclass('public.iam_user_permissions') IS NOT NULL THEN
        DELETE FROM iam_user_permissions
         WHERE permission_id = calibration_permission_id;
    END IF;

    IF to_regclass('public.iam_permission_dependencies') IS NOT NULL THEN
        DELETE FROM iam_permission_dependencies
         WHERE permission_id = calibration_permission_id
            OR required_permission_id = calibration_permission_id;
    END IF;

    DELETE FROM iam_permissions
     WHERE id = calibration_permission_id;
END
$remove_push_prompt_calibration_permission$;

DROP TABLE push_legacy_profile_retirement_evidence;

-- Functions referenced only by the removed tables are not automatically
-- dropped with those tables.
DROP FUNCTION enforce_push_tov_calibration_job_binding_immutable();
DROP FUNCTION guard_push_prompt_artifact_mutation();
DROP FUNCTION guard_push_draft_task_binding_mutation();
DROP FUNCTION protect_push_tone_of_voice_context_snapshot();
DROP FUNCTION protect_push_evaluator_context_snapshot();

-- No pre-cutover profile, run, source/reference, preview, personalization,
-- metric, result, model exchange or retention work is carried into V1.  All
-- FK-connected operational relations are truncated in one explicit statement
-- so PostgreSQL verifies the dependency closure without CASCADE.  Evaluator
-- definitions, their lifecycle events and evaluator-owned prompt versions are
-- intentionally not listed and therefore remain the catalog authority.
TRUNCATE TABLE
    push_agentops_publication_outbox,
    push_content_revisions,
    push_corrected_run_inputs,
    push_corrected_run_review_snapshots,
    push_dashboard_snapshot_tokens,
    push_dashboard_snapshots,
    push_evaluation_batch_promotions,
    push_evaluation_batch_staging,
    push_evaluation_clusters,
    push_evaluation_export_selections,
    push_evaluation_exports,
    push_evaluation_findings,
    push_evaluation_jobs,
    push_evaluation_profile_commands,
    push_evaluation_profile_defaults,
    push_evaluation_profile_drafts,
    push_evaluation_profile_events,
    push_evaluation_profile_families,
    push_evaluation_profile_version_bindings,
    push_evaluation_profiles,
    push_evaluation_rows,
    push_evaluation_run_commands,
    push_evaluation_runs,
    push_evaluation_state_events,
    push_evaluator_profile_default_events,
    push_evaluator_profile_publications,
    push_personalization_actions,
    push_personalization_bandit_policies,
    push_personalization_decision_actions,
    push_personalization_decisions,
    push_personalization_experiment_arms,
    push_personalization_experiments,
    push_personalization_outcomes,
    push_personalization_send_events,
    push_profile_preview_requests,
    push_profile_publication_snapshots,
    push_project_dictionary_commands,
    push_project_dictionary_drafts,
    push_project_dictionary_events,
    push_project_dictionary_versions,
    push_project_operational_observations,
    push_reference_snapshots,
    push_retention_work,
    push_row_evaluation_attempts,
    push_row_evaluation_commands,
    push_row_evaluation_jobs,
    push_row_evaluations,
    push_row_metric_results,
    push_row_review_decisions,
    push_row_review_projections,
    push_semantic_artifact_manifests,
    push_semantic_batches,
    push_semantic_budget_reservations,
    push_semantic_budget_scopes,
    push_semantic_cluster_memberships,
    push_semantic_clustering_runs,
    push_semantic_content_embeddings,
    push_semantic_execution_approvals,
    push_semantic_finding_lineage,
    push_semantic_llm_exchanges,
    push_semantic_stage_attempts,
    push_semantic_stage_results,
    push_user_context_snapshots;

ALTER TABLE push_row_evaluations
    ADD CONSTRAINT chk_push_row_evaluations_semantic_state
        CHECK (semantic_state IN (
            'NOT_REQUESTED', 'QUEUED', 'RUNNING', 'COMPLETED',
            'PARTIAL', 'ABSTAINED', 'FAILED'
        ));

ALTER TABLE push_evaluation_rows
    ADD CONSTRAINT chk_push_evaluation_rows_semantic_state
        CHECK (semantic_state IN (
            'NOT_REQUESTED', 'QUEUED', 'RUNNING', 'COMPLETED',
            'PARTIAL', 'ABSTAINED', 'FAILED'
        ));

ALTER TABLE push_evaluation_profile_events
    ADD CONSTRAINT chk_push_profile_events_type
        CHECK (event_type IN (
            'DRAFT_CREATED', 'DRAFT_UPDATED', 'DRAFT_VALIDATED',
            'PROMPT_UPDATED', 'DEVELOPMENT_CHECK_STARTED',
            'DEVELOPMENT_CHECK_COMPLETED', 'PROFILE_PUBLISHED',
            'DEFAULT_CHANGED', 'PROFILE_RETIRED', 'DRAFT_ABANDONED'
        ));

-- These two rows are infrastructure singletons, not migrated user/test data.
-- Keep their keys because workers update rather than insert them, but reset all
-- traversal and lease state left by the old deployment.
INSERT INTO push_retention_orphan_scan(scan_key)
VALUES
    ('push-filesystem-orphans-v1'),
    ('push-semantic-filesystem-orphans-v1')
ON CONFLICT (scan_key) DO NOTHING;

UPDATE push_retention_orphan_scan
   SET cursor_key = NULL,
       lease_owner = NULL,
       lease_token = NULL,
       lease_expires_at = NULL,
       updated_at = statement_timestamp();

COMMENT ON TABLE push_evaluator_profile_default_events IS
    'Append-only explicit V1 default profile selections.';

DO $assert_push_legacy_storage_removed$
DECLARE
    relation_name TEXT;
    function_name TEXT;
    remaining BIGINT;
BEGIN
    FOREACH relation_name IN ARRAY ARRAY[
        'push_semantic_task_profile_families',
        'push_semantic_prompt_artifacts',
        'push_semantic_task_profile_versions',
        'push_evaluation_profile_draft_task_bindings',
        'push_evaluation_profile_version_task_bindings',
        'push_semantic_acceptance_corpora',
        'push_semantic_calibration_jobs',
        'push_semantic_calibration_reports',
        'push_tone_of_voice_run_contexts',
        'push_tone_of_voice_row_contexts',
        'push_tov_project_reference_versions',
        'push_tov_project_reference_drafts',
        'push_tov_project_reference_commands',
        'push_tov_project_reference_events',
        'push_tov_calibration_corpora',
        'push_tov_calibration_reports',
        'push_tov_calibration_jobs',
        'push_evaluator_run_context_snapshots',
        'push_evaluator_row_context_snapshots',
        'push_evaluator_prompt_legacy_mappings',
        'push_legacy_profile_retirement_evidence',
        'push_evaluator_profile_runtime_materializations',
        'push_profile_v3_publication_snapshots'
    ]
    LOOP
        IF to_regclass('public.' || relation_name) IS NOT NULL THEN
            RAISE EXCEPTION 'Push legacy relation remains: %', relation_name;
        END IF;
    END LOOP;

    FOREACH relation_name IN ARRAY ARRAY[
        'push_evaluator_definitions',
        'push_evaluator_prompt_definitions',
        'push_evaluator_prompt_artifacts',
        'push_evaluator_prompt_versions',
        'push_evaluator_profile_publications',
        'push_evaluator_profile_default_events',
        'push_profile_publication_snapshots',
        'push_evaluation_profile_families',
        'push_evaluation_profile_drafts',
        'push_evaluation_profile_defaults',
        'push_evaluation_profile_commands',
        'push_project_dictionary_versions',
        'push_project_dictionary_drafts',
        'push_project_dictionary_commands',
        'push_project_dictionary_events'
    ]
    LOOP
        IF to_regclass('public.' || relation_name) IS NULL THEN
            RAISE EXCEPTION 'required generic Push relation is missing: %',
                relation_name;
        END IF;
    END LOOP;

    FOREACH function_name IN ARRAY ARRAY[
        'enforce_push_tov_calibration_job_binding_immutable()',
        'guard_push_prompt_artifact_mutation()',
        'guard_push_draft_task_binding_mutation()',
        'protect_push_tone_of_voice_context_snapshot()',
        'protect_push_evaluator_context_snapshot()',
        'guard_push_tov_reference_version_mutation()',
        'guard_push_profile_v3_evaluator_lifecycle()',
        'guard_push_evaluator_prompt_version_mutation()'
    ]
    LOOP
        IF to_regprocedure('public.' || function_name) IS NOT NULL THEN
            RAISE EXCEPTION 'Push legacy function remains: %', function_name;
        END IF;
    END LOOP;

    IF EXISTS (
        SELECT 1
          FROM pg_class relation
          JOIN pg_namespace namespace
            ON namespace.oid = relation.relnamespace
         WHERE namespace.nspname = 'public'
           AND relation.relname LIKE 'push\_%' ESCAPE '\'
           AND (
               lower(relation.relname) LIKE '%tone_of_voice%'
               OR lower(relation.relname) LIKE '%tov%'
               OR lower(relation.relname) LIKE '%profile_v3%'
               OR lower(relation.relname) LIKE '%legacy_profile%'
           )
    ) THEN
        RAISE EXCEPTION 'family-specific Push relation name remains after V579';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM pg_constraint constraint_row
         WHERE constraint_row.connamespace = 'public'::REGNAMESPACE
           AND upper(pg_get_constraintdef(constraint_row.oid))
               LIKE '%TONE_OF_VOICE%'
    ) OR EXISTS (
        SELECT 1
          FROM pg_proc function_row
         WHERE function_row.pronamespace = 'public'::REGNAMESPACE
           AND function_row.prokind = 'f'
           AND upper(pg_get_functiondef(function_row.oid))
               LIKE '%TONE_OF_VOICE%'
    ) THEN
        RAISE EXCEPTION
            'family-specific Push database behavior remains after V579';
    END IF;

    FOREACH relation_name IN ARRAY ARRAY[
        'push_agentops_publication_outbox',
        'push_content_revisions',
        'push_corrected_run_inputs',
        'push_corrected_run_review_snapshots',
        'push_dashboard_snapshot_tokens',
        'push_dashboard_snapshots',
        'push_evaluation_batch_promotions',
        'push_evaluation_batch_staging',
        'push_evaluation_clusters',
        'push_evaluation_export_selections',
        'push_evaluation_exports',
        'push_evaluation_findings',
        'push_evaluation_jobs',
        'push_evaluation_profile_commands',
        'push_evaluation_profile_defaults',
        'push_evaluation_profile_drafts',
        'push_evaluation_profile_events',
        'push_evaluation_profile_families',
        'push_evaluation_profile_version_bindings',
        'push_evaluation_profiles',
        'push_evaluation_rows',
        'push_evaluation_run_commands',
        'push_evaluation_runs',
        'push_evaluation_state_events',
        'push_evaluator_profile_default_events',
        'push_evaluator_profile_publications',
        'push_personalization_actions',
        'push_personalization_bandit_policies',
        'push_personalization_decision_actions',
        'push_personalization_decisions',
        'push_personalization_experiment_arms',
        'push_personalization_experiments',
        'push_personalization_outcomes',
        'push_personalization_send_events',
        'push_profile_preview_requests',
        'push_profile_publication_snapshots',
        'push_project_dictionary_commands',
        'push_project_dictionary_drafts',
        'push_project_dictionary_events',
        'push_project_dictionary_versions',
        'push_project_operational_observations',
        'push_reference_snapshots',
        'push_retention_work',
        'push_row_evaluation_attempts',
        'push_row_evaluation_commands',
        'push_row_evaluation_jobs',
        'push_row_evaluations',
        'push_row_metric_results',
        'push_row_review_decisions',
        'push_row_review_projections',
        'push_semantic_artifact_manifests',
        'push_semantic_batches',
        'push_semantic_budget_reservations',
        'push_semantic_budget_scopes',
        'push_semantic_cluster_memberships',
        'push_semantic_clustering_runs',
        'push_semantic_content_embeddings',
        'push_semantic_execution_approvals',
        'push_semantic_finding_lineage',
        'push_semantic_llm_exchanges',
        'push_semantic_stage_attempts',
        'push_semantic_stage_results',
        'push_user_context_snapshots'
    ]
    LOOP
        EXECUTE format('SELECT count(*) FROM %I', relation_name)
           INTO remaining;
        IF remaining <> 0 THEN
            RAISE EXCEPTION
                'pre-cutover Push operational rows remain in %',
                relation_name;
        END IF;
    END LOOP;

    IF (SELECT count(*) FROM push_retention_orphan_scan) <> 2
       OR EXISTS (
           SELECT 1
             FROM push_retention_orphan_scan
            WHERE scan_key NOT IN (
                'push-filesystem-orphans-v1',
                'push-semantic-filesystem-orphans-v1'
            )
               OR cursor_key IS NOT NULL
               OR lease_owner IS NOT NULL
               OR lease_token IS NOT NULL
               OR lease_expires_at IS NOT NULL
       ) THEN
        RAISE EXCEPTION
            'Push orphan-scan infrastructure seeds were not cleanly reset';
    END IF;

    IF to_regclass('public.agentops_scorecards') IS NOT NULL THEN
        EXECUTE $sql$
            SELECT count(*)
              FROM public.agentops_scorecards scorecard
              JOIN pg_temp.push_v579_retired_run_ids retired_run
                ON retired_run.run_id = scorecard.run_id
               AND retired_run.project_id = scorecard.project_id
        $sql$ INTO remaining;
        IF remaining <> 0 THEN
            RAISE EXCEPTION
                'AgentOps projections of retired Push runs remain after V579';
        END IF;
    END IF;

    IF to_regclass('public.iam_permissions') IS NOT NULL
       AND (
           EXISTS (
               SELECT 1
                 FROM iam_permissions
                WHERE code = 'TOV_REFERENCE_EDIT'
           )
           OR (SELECT count(*)
                 FROM iam_permissions
                WHERE code = 'PUSH_QUALITY_DICTIONARY_EDIT') <> 1
       ) THEN
        RAISE EXCEPTION
            'generic Push dictionary permission was not installed exactly once';
    END IF;

    IF to_regclass('public.iam_permissions') IS NOT NULL
       AND EXISTS (
           SELECT 1
             FROM iam_permissions
            WHERE code = 'PUSH_QUALITY_PROMPT_CALIBRATE'
       ) THEN
        RAISE EXCEPTION
            'retired Push prompt calibration permission remains after V579';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM information_schema.columns
         WHERE table_schema = 'public'
           AND table_name = 'push_evaluator_prompt_versions'
           AND column_name = 'base_version_id'
           AND is_nullable <> 'YES'
    ) OR NOT EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE conrelid = 'push_evaluator_prompt_versions'::REGCLASS
           AND conname = 'chk_push_evaluator_prompt_version_number'
           AND pg_get_constraintdef(oid)
               = 'CHECK ((version_number >= 1))'
    ) OR NOT EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE conrelid = 'push_evaluator_prompt_versions'::REGCLASS
           AND conname = 'chk_push_evaluator_prompt_version_lineage'
           AND pg_get_constraintdef(oid) LIKE
               '%version_number = 1%base_version_id IS NULL%'
           AND pg_get_constraintdef(oid) LIKE
               '%version_number >= 2%base_version_id IS NOT NULL%'
    ) THEN
        RAISE EXCEPTION
            'generic evaluator prompt version lineage contract is missing';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM information_schema.columns
         WHERE table_schema = 'public'
           AND table_name LIKE 'push\_%' ESCAPE '\'
           AND lower(column_name) LIKE '%calibrat%'
    ) OR EXISTS (
        SELECT 1
          FROM pg_class relation
          JOIN pg_namespace namespace
            ON namespace.oid = relation.relnamespace
         WHERE namespace.nspname = 'public'
           AND relation.relname LIKE 'push\_%' ESCAPE '\'
           AND lower(relation.relname) LIKE '%calibrat%'
    ) OR EXISTS (
        SELECT 1
          FROM pg_constraint constraint_row
         WHERE constraint_row.connamespace = 'public'::REGNAMESPACE
           AND upper(pg_get_constraintdef(constraint_row.oid))
               LIKE '%CALIBRAT%'
    ) OR EXISTS (
        SELECT 1
          FROM pg_proc function_row
         WHERE function_row.pronamespace = 'public'::REGNAMESPACE
           AND function_row.prokind = 'f'
           AND upper(pg_get_functiondef(function_row.oid))
               LIKE '%CALIBRAT%'
    ) THEN
        RAISE EXCEPTION
            'calibration-specific Push database contract remains after V579';
    END IF;
END
$assert_push_legacy_storage_removed$;

DROP TABLE push_v579_retired_run_ids;
