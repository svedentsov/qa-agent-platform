CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_learning_candidate_revisions
(
    id                           UUID PRIMARY KEY,
    candidate_id                 UUID                     NOT NULL REFERENCES agent_learning_candidates(id) ON DELETE RESTRICT,
    version_ref                  TEXT                     NOT NULL,
    schema_version               VARCHAR(64)              NOT NULL,
    candidate_snapshot_json      TEXT                     NOT NULL,
    candidate_hash               CHAR(64)                 NOT NULL,
    artifact_schema_version      VARCHAR(64)              NOT NULL,
    artifact_snapshot_json       TEXT                     NOT NULL,
    artifact_hash                CHAR(64)                 NOT NULL,
    artifact_verification_status VARCHAR(40)              NOT NULL,
    created_at                   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT ux_agent_learning_candidate_revision_candidate UNIQUE (candidate_id),
    CONSTRAINT ux_agent_learning_candidate_revision_ref UNIQUE (version_ref),
    CONSTRAINT chk_agent_learning_candidate_revision_hashes CHECK (
        candidate_hash ~ '^[0-9a-f]{64}$' AND artifact_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_learning_candidate_artifact_verification CHECK (
        artifact_verification_status IN ('VERIFIED', 'NOT_VERIFIED')
    )
);

ALTER TABLE agent_learning_candidates
    ADD COLUMN IF NOT EXISTS frozen_candidate_revision_id UUID,
    ADD COLUMN IF NOT EXISTS frozen_candidate_version_ref TEXT,
    ADD COLUMN IF NOT EXISTS frozen_candidate_hash CHAR(64),
    ADD COLUMN IF NOT EXISTS frozen_artifact_hash CHAR(64);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fk_agent_learning_candidate_frozen_revision'
    ) THEN
        ALTER TABLE agent_learning_candidates
            ADD CONSTRAINT fk_agent_learning_candidate_frozen_revision
            FOREIGN KEY (frozen_candidate_revision_id)
            REFERENCES agent_learning_candidate_revisions(id)
            ON DELETE RESTRICT;
    END IF;
END $$;

ALTER TABLE agent_learning_candidates
    DROP CONSTRAINT IF EXISTS chk_agent_learning_candidate_frozen_identity;
ALTER TABLE agent_learning_candidates
    ADD CONSTRAINT chk_agent_learning_candidate_frozen_identity CHECK (
        (frozen_candidate_revision_id IS NULL
            AND frozen_candidate_version_ref IS NULL
            AND frozen_candidate_hash IS NULL
            AND frozen_artifact_hash IS NULL)
        OR
        (frozen_candidate_revision_id IS NOT NULL
            AND COALESCE(frozen_candidate_version_ref, '') <> ''
            AND frozen_candidate_hash ~ '^[0-9a-f]{64}$'
            AND frozen_artifact_hash ~ '^[0-9a-f]{64}$')
    );

CREATE TABLE IF NOT EXISTS agent_learning_evaluation_sets
(
    id                       UUID PRIMARY KEY,
    candidate_revision_id    UUID                     NOT NULL REFERENCES agent_learning_candidate_revisions(id) ON DELETE RESTRICT,
    version_ref              TEXT                     NOT NULL,
    evaluator_version        TEXT                     NOT NULL,
    tenant_id                TEXT,
    project_id               UUID,
    workspace_id             TEXT,
    session_id               UUID,
    runtime_mode_id          TEXT,
    snapshot_json            TEXT                     NOT NULL,
    snapshot_hash            CHAR(64)                 NOT NULL,
    example_count            INTEGER                  NOT NULL,
    training_references_json TEXT                     NOT NULL,
    training_references_hash CHAR(64)                 NOT NULL,
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_learning_evaluation_set_hashes CHECK (
        snapshot_hash ~ '^[0-9a-f]{64}$' AND training_references_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_learning_evaluation_set_count CHECK (example_count >= 0)
);

ALTER TABLE agent_learning_evaluation_runs
    ADD COLUMN IF NOT EXISTS candidate_revision_id UUID REFERENCES agent_learning_candidate_revisions(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS candidate_revision_hash CHAR(64),
    ADD COLUMN IF NOT EXISTS candidate_artifact_hash CHAR(64),
    ADD COLUMN IF NOT EXISTS candidate_artifact_verification_status VARCHAR(40),
    ADD COLUMN IF NOT EXISTS evaluation_set_id UUID REFERENCES agent_learning_evaluation_sets(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS evaluation_set_hash CHAR(64),
    ADD COLUMN IF NOT EXISTS evaluator_version TEXT,
    ADD COLUMN IF NOT EXISTS sample_size INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS standard_error NUMERIC(12, 8) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS confidence_level NUMERIC(5, 4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS confidence_lower_bound NUMERIC(12, 8) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS minimum_score_delta NUMERIC(12, 8) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS confidence_condition_met BOOLEAN;

ALTER TABLE agent_learning_evaluation_runs
    DROP CONSTRAINT IF EXISTS chk_agent_learning_eval_status;
ALTER TABLE agent_learning_evaluation_runs
    DROP CONSTRAINT IF EXISTS chk_agent_learning_eval_gate;

UPDATE agent_learning_evaluation_runs
SET status = 'NOT_EVALUATED',
    gate_verdict = 'NOT_EVALUATED',
    soft_findings_json = CASE
        WHEN soft_findings_json = '[]' THEN '["legacy_evaluation_proof_missing"]'
        ELSE soft_findings_json
    END
WHERE candidate_revision_id IS NULL
   OR evaluation_set_id IS NULL;

UPDATE agent_learning_candidates
SET gate_verdict = 'NOT_EVALUATED',
    status = CASE
        WHEN status IN ('DRAFT', 'PENDING_EVALUATION', 'EVALUATING', 'EVALUATED', 'CANARY') THEN 'BLOCKED'
        ELSE status
    END,
    evaluation_summary_json = CASE
        WHEN COALESCE(evaluation_summary_json, '{}') = '{}' THEN '{"reason":"legacy_evaluation_proof_missing"}'
        ELSE evaluation_summary_json
    END
WHERE frozen_candidate_revision_id IS NULL
  AND gate_verdict = 'PASSED';

ALTER TABLE agent_learning_evaluation_runs
    ADD CONSTRAINT chk_agent_learning_eval_status CHECK (
        status IN ('QUEUED', 'RUNNING', 'PASSED', 'NOT_EVALUATED', 'NEEDS_REVIEW', 'FAILED', 'BLOCKED', 'ERROR')
    );
ALTER TABLE agent_learning_evaluation_runs
    ADD CONSTRAINT chk_agent_learning_eval_gate CHECK (
        gate_verdict IN ('PASSED', 'FAILED', 'NEEDS_REVIEW', 'BLOCKED', 'NOT_EVALUATED')
    );
ALTER TABLE agent_learning_evaluation_runs
    ADD CONSTRAINT chk_agent_learning_positive_evaluation_proof CHECK (
        gate_verdict <> 'PASSED'
        OR (
            status = 'PASSED'
            AND candidate_revision_id IS NOT NULL
            AND candidate_revision_hash ~ '^[0-9a-f]{64}$'
            AND candidate_artifact_hash ~ '^[0-9a-f]{64}$'
            AND candidate_artifact_verification_status = 'VERIFIED'
            AND evaluation_set_id IS NOT NULL
            AND evaluation_set_hash ~ '^[0-9a-f]{64}$'
            AND COALESCE(evaluator_version, '') <> ''
            AND sample_size >= 2
            AND confidence_condition_met IS TRUE
            AND minimum_score_delta >= 0
            AND score_delta > 0
            AND score_delta >= minimum_score_delta
            AND confidence_lower_bound > 0
            AND confidence_lower_bound >= minimum_score_delta
            AND jsonb_typeof(hard_failures_json::jsonb) = 'array'
            AND jsonb_array_length(hard_failures_json::jsonb) = 0
            AND jsonb_typeof(soft_findings_json::jsonb) = 'array'
            AND jsonb_array_length(soft_findings_json::jsonb) = 0
        )
    );

CREATE INDEX IF NOT EXISTS idx_agent_learning_candidate_revision_candidate
    ON agent_learning_candidate_revisions(candidate_id);
CREATE INDEX IF NOT EXISTS idx_agent_learning_evaluation_set_revision
    ON agent_learning_evaluation_sets(candidate_revision_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_learning_evaluation_set_ref
    ON agent_learning_evaluation_sets(version_ref);
CREATE INDEX IF NOT EXISTS idx_agent_learning_evaluation_run_proof
    ON agent_learning_evaluation_runs(candidate_revision_id, evaluation_set_id, created_at DESC);

CREATE OR REPLACE FUNCTION validate_agent_learning_candidate_revision()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.candidate_hash IS DISTINCT FROM
       encode(digest(convert_to(NEW.candidate_snapshot_json, 'UTF8'), 'sha256'), 'hex')
       OR NEW.artifact_hash IS DISTINCT FROM
          encode(digest(convert_to(NEW.artifact_snapshot_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'learning candidate or artifact hash mismatch' USING ERRCODE = '23514';
    END IF;
    IF jsonb_typeof(NEW.candidate_snapshot_json::jsonb) <> 'object'
       OR jsonb_typeof(NEW.artifact_snapshot_json::jsonb) <> 'object'
       OR NEW.candidate_snapshot_json::jsonb ->> 'candidateId' <> NEW.candidate_id::TEXT
       OR NEW.artifact_snapshot_json::jsonb ->> 'candidateId' <> NEW.candidate_id::TEXT
       OR NEW.candidate_snapshot_json::jsonb ->> 'artifactHash' <> NEW.artifact_hash THEN
        RAISE EXCEPTION 'learning candidate revision identity mismatch' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION validate_agent_learning_evaluation_set()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    revision_hash CHAR(64);
    candidate_tenant_id TEXT;
    candidate_project_id UUID;
    candidate_workspace_id TEXT;
    candidate_session_id UUID;
    candidate_runtime_mode_id TEXT;
    total_examples INTEGER;
    distinct_example_ids INTEGER;
    distinct_source_refs INTEGER;
    distinct_content_hashes INTEGER;
    invalid_examples INTEGER;
    overlap_examples INTEGER;
    training_count INTEGER;
    distinct_training_count INTEGER;
BEGIN
    IF NEW.snapshot_hash IS DISTINCT FROM
       encode(digest(convert_to(NEW.snapshot_json, 'UTF8'), 'sha256'), 'hex')
       OR NEW.training_references_hash IS DISTINCT FROM
          encode(digest(convert_to(NEW.training_references_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'learning evaluation set hash mismatch' USING ERRCODE = '23514';
    END IF;
    IF jsonb_typeof(NEW.snapshot_json::jsonb) <> 'object'
       OR jsonb_typeof(NEW.snapshot_json::jsonb -> 'examples') <> 'array'
       OR jsonb_array_length(NEW.snapshot_json::jsonb -> 'examples') <> NEW.example_count
       OR NEW.snapshot_json::jsonb ->> 'candidateRevisionId' <> NEW.candidate_revision_id::TEXT
       OR jsonb_typeof(NEW.training_references_json::jsonb) <> 'array' THEN
        RAISE EXCEPTION 'learning evaluation set is incomplete or bound to another candidate revision'
            USING ERRCODE = '23514';
    END IF;

    SELECT revision.candidate_hash,
           candidate.tenant_id,
           candidate.project_id,
           candidate.workspace_id,
           candidate.session_id,
           candidate.runtime_mode_id
      INTO revision_hash,
           candidate_tenant_id,
           candidate_project_id,
           candidate_workspace_id,
           candidate_session_id,
           candidate_runtime_mode_id
      FROM agent_learning_candidate_revisions revision
      JOIN agent_learning_candidates candidate ON candidate.id = revision.candidate_id
     WHERE revision.id = NEW.candidate_revision_id;
    IF NOT FOUND
       OR NEW.snapshot_json::jsonb ->> 'candidateRevisionHash' <> revision_hash
       OR COALESCE(NEW.tenant_id, '') <> COALESCE(candidate_tenant_id, '')
       OR COALESCE(NEW.project_id::TEXT, '') <> COALESCE(candidate_project_id::TEXT, '')
       OR COALESCE(NEW.workspace_id, '') <> COALESCE(candidate_workspace_id, '')
       OR COALESCE(NEW.session_id::TEXT, '') <> COALESCE(candidate_session_id::TEXT, '')
       OR COALESCE(NEW.runtime_mode_id, '') <> COALESCE(candidate_runtime_mode_id, '')
       OR COALESCE(NEW.snapshot_json::jsonb #>> '{scope,tenantId}', '') <> COALESCE(NEW.tenant_id, '')
       OR COALESCE(NEW.snapshot_json::jsonb #>> '{scope,projectId}', '') <> COALESCE(NEW.project_id::TEXT, '')
       OR COALESCE(NEW.snapshot_json::jsonb #>> '{scope,workspaceId}', '') <> COALESCE(NEW.workspace_id, '')
       OR COALESCE(NEW.snapshot_json::jsonb #>> '{scope,sessionId}', '') <> COALESCE(NEW.session_id::TEXT, '')
       OR COALESCE(NEW.snapshot_json::jsonb #>> '{scope,runtimeModeId}', '') <> COALESCE(NEW.runtime_mode_id, '') THEN
        RAISE EXCEPTION 'learning evaluation set candidate revision hash mismatch'
            USING ERRCODE = '23514';
    END IF;

    SELECT COUNT(*),
           COUNT(DISTINCT item ->> 'exampleId'),
           COUNT(DISTINCT item ->> 'sourceRef'),
           COUNT(DISTINCT item ->> 'contentHash'),
           COUNT(*) FILTER (WHERE
               COALESCE(item ->> 'datasetRole', '') <> 'EVALUATION'
               OR COALESCE(item ->> 'datasetId', '') <> COALESCE(NEW.snapshot_json::jsonb ->> 'datasetId', '')
               OR COALESCE(item ->> 'datasetVersion', '') <> COALESCE(NEW.snapshot_json::jsonb ->> 'datasetVersion', '')
               OR COALESCE(item ->> 'evaluatorVersion', '') <> NEW.evaluator_version
               OR COALESCE(item ->> 'contentHash', '') !~ '^[0-9a-f]{64}$'
               OR COALESCE(item ->> 'integrityHash', '') !~ '^[0-9a-f]{64}$'
               OR COALESCE(item ->> 'integrityStatus', '') NOT IN ('VERIFIED', 'VERIFIED_NON_PRODUCTION')
               OR COALESCE(item ->> 'provenance', '') NOT IN ('REAL', 'SYNTHETIC', 'FAULT_INJECTION', 'REPLAY')
               OR COALESCE(item #>> '{scope,tenantId}', '') <> COALESCE(NEW.tenant_id, '')
               OR COALESCE(item #>> '{scope,projectId}', '') <> COALESCE(NEW.project_id::TEXT, '')
               OR COALESCE(item #>> '{scope,workspaceId}', '') <> COALESCE(NEW.workspace_id, '')
               OR COALESCE(item #>> '{scope,sessionId}', '') <> COALESCE(NEW.session_id::TEXT, '')
               OR COALESCE(item #>> '{scope,runtimeModeId}', '') <> COALESCE(NEW.runtime_mode_id, '')
               OR jsonb_typeof(item -> 'baselineScore') <> 'number'
               OR jsonb_typeof(item -> 'candidateScore') <> 'number'
           )
      INTO total_examples,
           distinct_example_ids,
           distinct_source_refs,
           distinct_content_hashes,
           invalid_examples
      FROM jsonb_array_elements(NEW.snapshot_json::jsonb -> 'examples') item;

    SELECT COUNT(*), COUNT(DISTINCT value)
      INTO training_count, distinct_training_count
      FROM jsonb_array_elements_text(NEW.training_references_json::jsonb);

    SELECT COUNT(*)
      INTO overlap_examples
      FROM jsonb_array_elements(NEW.snapshot_json::jsonb -> 'examples') item
     WHERE EXISTS (
         SELECT 1
           FROM jsonb_array_elements_text(NEW.training_references_json::jsonb) training(value)
          WHERE LOWER(training.value) IN (
              LOWER(COALESCE(item ->> 'trajectoryId', '')),
              LOWER(COALESCE(item ->> 'sourceRef', '')),
              LOWER(COALESCE(item ->> 'contentHash', ''))
          )
     );

    IF total_examples <> distinct_example_ids
       OR total_examples <> distinct_source_refs
       OR total_examples <> distinct_content_hashes
       OR invalid_examples > 0
       OR overlap_examples > 0
       OR training_count <> distinct_training_count
       OR (NEW.example_count > 0 AND (
           COALESCE(NEW.snapshot_json::jsonb ->> 'datasetId', '') = ''
           OR COALESCE(NEW.snapshot_json::jsonb ->> 'datasetVersion', '') = ''
           OR COALESCE(NEW.evaluator_version, '') = ''
       )) THEN
        RAISE EXCEPTION 'learning evaluation set contains duplicates, poisoned data, scope leakage or incomplete versions'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION protect_frozen_agent_learning_candidate()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    revision_candidate_id UUID;
    revision_ref TEXT;
    revision_candidate_hash CHAR(64);
    revision_artifact_hash CHAR(64);
BEGIN
    IF OLD.frozen_candidate_revision_id IS NOT NULL
       AND (
           OLD.candidate_type IS DISTINCT FROM NEW.candidate_type
           OR OLD.tenant_id IS DISTINCT FROM NEW.tenant_id
           OR OLD.project_id IS DISTINCT FROM NEW.project_id
           OR OLD.workspace_id IS DISTINCT FROM NEW.workspace_id
           OR OLD.session_id IS DISTINCT FROM NEW.session_id
           OR OLD.source_proposal_id IS DISTINCT FROM NEW.source_proposal_id
           OR OLD.source_trajectory_id IS DISTINCT FROM NEW.source_trajectory_id
           OR OLD.source_execution_id IS DISTINCT FROM NEW.source_execution_id
           OR OLD.source_agent IS DISTINCT FROM NEW.source_agent
           OR OLD.target_ref IS DISTINCT FROM NEW.target_ref
           OR OLD.runtime_mode_id IS DISTINCT FROM NEW.runtime_mode_id
           OR OLD.summary IS DISTINCT FROM NEW.summary
           OR OLD.rationale IS DISTINCT FROM NEW.rationale
           OR OLD.patch_json IS DISTINCT FROM NEW.patch_json
           OR OLD.risk_json IS DISTINCT FROM NEW.risk_json
           OR OLD.evidence_package_id IS DISTINCT FROM NEW.evidence_package_id
           OR OLD.evidence_package_hash IS DISTINCT FROM NEW.evidence_package_hash
           OR OLD.evidence_item_ids_json IS DISTINCT FROM NEW.evidence_item_ids_json
           OR OLD.candidate_schema_version IS DISTINCT FROM NEW.candidate_schema_version
           OR OLD.frozen_candidate_revision_id IS DISTINCT FROM NEW.frozen_candidate_revision_id
           OR OLD.frozen_candidate_version_ref IS DISTINCT FROM NEW.frozen_candidate_version_ref
           OR OLD.frozen_candidate_hash IS DISTINCT FROM NEW.frozen_candidate_hash
           OR OLD.frozen_artifact_hash IS DISTINCT FROM NEW.frozen_artifact_hash
       ) THEN
        RAISE EXCEPTION 'evaluated learning candidate identity is immutable' USING ERRCODE = '23514';
    END IF;

    IF NEW.frozen_candidate_revision_id IS NOT NULL THEN
        SELECT candidate_id, version_ref, candidate_hash, artifact_hash
          INTO revision_candidate_id, revision_ref, revision_candidate_hash, revision_artifact_hash
          FROM agent_learning_candidate_revisions
         WHERE id = NEW.frozen_candidate_revision_id;
        IF NOT FOUND
           OR revision_candidate_id IS DISTINCT FROM NEW.id
           OR revision_ref IS DISTINCT FROM NEW.frozen_candidate_version_ref
           OR revision_candidate_hash IS DISTINCT FROM NEW.frozen_candidate_hash
           OR revision_artifact_hash IS DISTINCT FROM NEW.frozen_artifact_hash THEN
            RAISE EXCEPTION 'candidate frozen identity does not match immutable revision' USING ERRCODE = '23514';
        END IF;
    END IF;
    IF NEW.gate_verdict = 'PASSED' AND NEW.frozen_candidate_revision_id IS NULL THEN
        RAISE EXCEPTION 'positive candidate gate requires an immutable candidate revision' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION validate_agent_learning_evaluation_proof()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    revision_candidate_id UUID;
    revision_candidate_hash CHAR(64);
    revision_artifact_hash CHAR(64);
    revision_artifact_status VARCHAR(40);
    set_revision_id UUID;
    set_hash CHAR(64);
    set_evaluator_version TEXT;
    set_example_count INTEGER;
BEGIN
    IF NEW.gate_verdict <> 'PASSED' THEN
        RETURN NEW;
    END IF;
    SELECT candidate_id, candidate_hash, artifact_hash, artifact_verification_status
      INTO revision_candidate_id, revision_candidate_hash, revision_artifact_hash, revision_artifact_status
      FROM agent_learning_candidate_revisions WHERE id = NEW.candidate_revision_id;
    SELECT candidate_revision_id, snapshot_hash, evaluator_version, example_count
      INTO set_revision_id, set_hash, set_evaluator_version, set_example_count
      FROM agent_learning_evaluation_sets WHERE id = NEW.evaluation_set_id;
    IF revision_candidate_id IS DISTINCT FROM NEW.candidate_id
       OR revision_candidate_hash IS DISTINCT FROM NEW.candidate_revision_hash
       OR revision_artifact_hash IS DISTINCT FROM NEW.candidate_artifact_hash
       OR revision_artifact_status <> 'VERIFIED'
       OR set_revision_id IS DISTINCT FROM NEW.candidate_revision_id
       OR set_hash IS DISTINCT FROM NEW.evaluation_set_hash
       OR set_evaluator_version IS DISTINCT FROM NEW.evaluator_version
       OR set_example_count IS DISTINCT FROM NEW.sample_size THEN
        RAISE EXCEPTION 'positive evaluation proof does not match frozen candidate or evaluation set'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_learning_evaluation_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'learning evaluation proof records are append-only' USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_agent_learning_candidate_revision
    ON agent_learning_candidate_revisions;
CREATE TRIGGER trg_validate_agent_learning_candidate_revision
    BEFORE INSERT OR UPDATE ON agent_learning_candidate_revisions
    FOR EACH ROW EXECUTE FUNCTION validate_agent_learning_candidate_revision();

DROP TRIGGER IF EXISTS trg_validate_agent_learning_evaluation_set
    ON agent_learning_evaluation_sets;
CREATE TRIGGER trg_validate_agent_learning_evaluation_set
    BEFORE INSERT OR UPDATE ON agent_learning_evaluation_sets
    FOR EACH ROW EXECUTE FUNCTION validate_agent_learning_evaluation_set();

DROP TRIGGER IF EXISTS trg_protect_frozen_agent_learning_candidate
    ON agent_learning_candidates;
CREATE TRIGGER trg_protect_frozen_agent_learning_candidate
    BEFORE UPDATE ON agent_learning_candidates
    FOR EACH ROW EXECUTE FUNCTION protect_frozen_agent_learning_candidate();

DROP TRIGGER IF EXISTS trg_validate_agent_learning_evaluation_proof
    ON agent_learning_evaluation_runs;
CREATE TRIGGER trg_validate_agent_learning_evaluation_proof
    BEFORE INSERT OR UPDATE ON agent_learning_evaluation_runs
    FOR EACH ROW EXECUTE FUNCTION validate_agent_learning_evaluation_proof();

DROP TRIGGER IF EXISTS trg_immutable_agent_learning_candidate_revisions
    ON agent_learning_candidate_revisions;
CREATE TRIGGER trg_immutable_agent_learning_candidate_revisions
    BEFORE UPDATE OR DELETE ON agent_learning_candidate_revisions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_learning_evaluation_mutation();

DROP TRIGGER IF EXISTS trg_immutable_agent_learning_evaluation_sets
    ON agent_learning_evaluation_sets;
CREATE TRIGGER trg_immutable_agent_learning_evaluation_sets
    BEFORE UPDATE OR DELETE ON agent_learning_evaluation_sets
    FOR EACH ROW EXECUTE FUNCTION reject_agent_learning_evaluation_mutation();

DROP TRIGGER IF EXISTS trg_immutable_agent_learning_evaluation_runs
    ON agent_learning_evaluation_runs;
CREATE TRIGGER trg_immutable_agent_learning_evaluation_runs
    BEFORE UPDATE OR DELETE ON agent_learning_evaluation_runs
    FOR EACH ROW EXECUTE FUNCTION reject_agent_learning_evaluation_mutation();

COMMENT ON TABLE agent_learning_candidate_revisions IS
    'Immutable versioned snapshots of learning candidates and their verifiable change artifacts.';
COMMENT ON TABLE agent_learning_evaluation_sets IS
    'Immutable evaluation-only example sets kept separate from training evidence.';
