-- Private task-scoped semantic batches and typed result lineage.
-- Source-derived payloads are stored only as AES-GCM artifact locators.

CREATE TABLE push_semantic_batches
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    evaluation_subject_type VARCHAR(24) NOT NULL,
    evaluation_subject_id UUID NOT NULL,
    artifact_id UUID NOT NULL,
    semantic_task_type VARCHAR(40) NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    task_input_fingerprint VARCHAR(64) NOT NULL,
    batch_fingerprint VARCHAR(64) NOT NULL,
    versions_json JSONB NOT NULL,
    expected_references_json JSONB NOT NULL,
    artifact_locator VARCHAR(320) NOT NULL,
    artifact_plaintext_sha256 VARCHAR(64) NOT NULL,
    artifact_plaintext_bytes INTEGER NOT NULL,
    status VARCHAR(16) NOT NULL,
    retention_deadline TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_semantic_batches_server_binding
        UNIQUE (
            project_id, evaluation_subject_type, evaluation_subject_id,
            semantic_task_type, task_input_fingerprint, config_fingerprint
        ),
    CONSTRAINT uq_push_semantic_batches_artifact UNIQUE (artifact_id),
    CONSTRAINT chk_push_semantic_batches_subject
        CHECK (
            evaluation_subject_type IN ('BATCH_RUN', 'ROW_REVISION')
            AND (
                evaluation_subject_type <> 'BATCH_RUN'
                OR evaluation_subject_id = run_id
            )
        ),
    CONSTRAINT chk_push_semantic_batches_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_semantic_batches_hashes
        CHECK (
            config_fingerprint ~ '^[0-9a-f]{64}$'
            AND task_input_fingerprint ~ '^[0-9a-f]{64}$'
            AND batch_fingerprint ~ '^[0-9a-f]{64}$'
            AND artifact_plaintext_sha256 ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_semantic_batches_json
        CHECK (
            jsonb_typeof(versions_json) = 'object'
            AND jsonb_typeof(expected_references_json) = 'array'
            AND jsonb_array_length(expected_references_json) BETWEEN 1 AND 8
        ),
    CONSTRAINT chk_push_semantic_batches_artifact
        CHECK (
            artifact_locator ~
                '^pushquality://projects/[0-9a-f-]{36}/runs/[0-9a-f-]{36}/semantic/batches/[0-9a-f-]{36}$'
            AND artifact_plaintext_bytes BETWEEN 1 AND 131072
        ),
    CONSTRAINT chk_push_semantic_batches_status
        CHECK (status IN ('READY', 'CONSUMED', 'EXPIRED')),
    CONSTRAINT chk_push_semantic_batches_retention
        CHECK (
            retention_deadline > created_at
            AND updated_at >= created_at
        )
);

CREATE INDEX idx_push_semantic_batches_guard
    ON push_semantic_batches(
        project_id, run_id, evaluation_subject_type,
        evaluation_subject_id, config_fingerprint, status
    );
CREATE INDEX idx_push_semantic_batches_retention
    ON push_semantic_batches(status, retention_deadline, id);

CREATE TABLE push_semantic_stage_results
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    semantic_batch_id UUID NOT NULL REFERENCES push_semantic_batches(id) ON DELETE RESTRICT,
    semantic_execution_id UUID NOT NULL,
    stage_attempt_id UUID NOT NULL REFERENCES push_semantic_stage_attempts(id) ON DELETE RESTRICT,
    semantic_task_type VARCHAR(40) NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    output_schema_version VARCHAR(160) NOT NULL,
    output_fingerprint VARCHAR(64) NOT NULL,
    result_count INTEGER NOT NULL,
    artifact_id UUID NOT NULL,
    artifact_locator VARCHAR(320) NOT NULL,
    artifact_plaintext_sha256 VARCHAR(64) NOT NULL,
    artifact_plaintext_bytes INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_semantic_stage_results_attempt
        UNIQUE (semantic_batch_id, semantic_execution_id, stage_attempt_id),
    CONSTRAINT uq_push_semantic_stage_results_artifact UNIQUE (artifact_id),
    CONSTRAINT chk_push_semantic_stage_results_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_semantic_stage_results_hashes
        CHECK (
            config_fingerprint ~ '^[0-9a-f]{64}$'
            AND output_fingerprint ~ '^[0-9a-f]{64}$'
            AND artifact_plaintext_sha256 ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_semantic_stage_results_artifact
        CHECK (
            artifact_locator ~
                '^pushquality://projects/[0-9a-f-]{36}/runs/[0-9a-f-]{36}/semantic/results/[0-9a-f-]{36}$'
            AND artifact_plaintext_bytes BETWEEN 1 AND 131072
            AND result_count BETWEEN 1 AND 8
        )
);

CREATE INDEX idx_push_semantic_stage_results_batch
    ON push_semantic_stage_results(
        project_id, semantic_batch_id, semantic_task_type, created_at
    );

CREATE TABLE push_semantic_finding_lineage
(
    finding_id UUID PRIMARY KEY
        REFERENCES push_evaluation_findings(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    row_id UUID NOT NULL REFERENCES push_evaluation_rows(id) ON DELETE RESTRICT,
    row_evaluation_id UUID NOT NULL REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    source_semantic_batch_id UUID NOT NULL REFERENCES push_semantic_batches(id) ON DELETE RESTRICT,
    verification_semantic_batch_id UUID NOT NULL REFERENCES push_semantic_batches(id) ON DELETE RESTRICT,
    remediation_semantic_batch_id UUID REFERENCES push_semantic_batches(id) ON DELETE RESTRICT,
    source_stage_result_id UUID NOT NULL REFERENCES push_semantic_stage_results(id) ON DELETE RESTRICT,
    verification_stage_result_id UUID NOT NULL REFERENCES push_semantic_stage_results(id) ON DELETE RESTRICT,
    remediation_stage_result_id UUID REFERENCES push_semantic_stage_results(id) ON DELETE RESTRICT,
    candidate_ref VARCHAR(160) NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    evidence_validator_version VARCHAR(160) NOT NULL,
    reducer_version VARCHAR(160) NOT NULL,
    finding_fingerprint VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_semantic_finding_lineage_fingerprint
        UNIQUE (project_id, row_evaluation_id, finding_fingerprint),
    CONSTRAINT chk_push_semantic_finding_lineage_fresh_verifier
        CHECK (
            source_stage_result_id <> verification_stage_result_id
            AND source_semantic_batch_id <> verification_semantic_batch_id
        ),
    CONSTRAINT chk_push_semantic_finding_lineage_remediation
        CHECK (
            (remediation_semantic_batch_id IS NULL)
                = (remediation_stage_result_id IS NULL)
        ),
    CONSTRAINT chk_push_semantic_finding_lineage_hashes
        CHECK (
            config_fingerprint ~ '^[0-9a-f]{64}$'
            AND finding_fingerprint ~ '^[0-9a-f]{64}$'
        )
);

CREATE INDEX idx_push_semantic_finding_lineage_batch
    ON push_semantic_finding_lineage(
        project_id, source_semantic_batch_id, row_evaluation_id
    );

CREATE OR REPLACE FUNCTION protect_push_semantic_batch()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push semantic batches cannot be deleted directly';
    END IF;
    IF to_jsonb(NEW) - ARRAY['status', 'updated_at']
        IS DISTINCT FROM
       to_jsonb(OLD) - ARRAY['status', 'updated_at'] THEN
        RAISE EXCEPTION 'push semantic batch facts are immutable';
    END IF;
    IF OLD.status IN ('CONSUMED', 'EXPIRED') AND NEW.status <> OLD.status THEN
        RAISE EXCEPTION 'terminal push semantic batch is immutable';
    END IF;
    IF NEW.status = 'EXPIRED'
        AND clock_timestamp() < OLD.retention_deadline THEN
        RAISE EXCEPTION 'push semantic batch cannot expire early';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_semantic_batches_protected
    BEFORE UPDATE OR DELETE ON push_semantic_batches
    FOR EACH ROW
    EXECUTE FUNCTION protect_push_semantic_batch();

CREATE OR REPLACE FUNCTION reject_push_semantic_append_only_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'push semantic result lineage is append-only';
END
$$;

CREATE TRIGGER trg_push_semantic_stage_results_append_only
    BEFORE UPDATE OR DELETE ON push_semantic_stage_results
    FOR EACH ROW
    EXECUTE FUNCTION reject_push_semantic_append_only_mutation();

CREATE TRIGGER trg_push_semantic_finding_lineage_append_only
    BEFORE UPDATE OR DELETE ON push_semantic_finding_lineage
    FOR EACH ROW
    EXECUTE FUNCTION reject_push_semantic_append_only_mutation();

REVOKE ALL ON TABLE
    push_semantic_batches,
    push_semantic_stage_results,
    push_semantic_finding_lineage
FROM PUBLIC;

DO $push_semantic_private_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE
            push_semantic_batches,
            push_semantic_stage_results,
            push_semantic_finding_lineage
        TO qa_runtime;
        GRANT UPDATE (status, updated_at)
            ON TABLE push_semantic_batches
            TO qa_runtime;
    END IF;
END
$push_semantic_private_acl$;

COMMENT ON TABLE push_semantic_batches IS
    'Private task-scoped metadata only; source text remains in encrypted non-RAG artifacts.';
COMMENT ON TABLE push_semantic_stage_results IS
    'Typed validated result metadata only; full model responses and chain-of-thought are prohibited.';
COMMENT ON TABLE push_semantic_finding_lineage IS
    'Backend reducer provenance for accepted semantic findings; unavailable to agent write scope.';
