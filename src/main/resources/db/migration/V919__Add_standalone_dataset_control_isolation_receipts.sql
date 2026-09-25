-- Immutable, server-issued project-wide isolation receipts for standalone
-- temporal HELD_OUT revisions. Exact manifest linkage is checked against the
-- V920 revision lineage at issuance and admission time.

CREATE TABLE push_quality_dataset_control_isolation_receipts_v919
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    revision_id UUID NOT NULL
        REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    content_sha256 CHAR(64) NOT NULL,
    source_ready_manifest_id UUID NOT NULL
        REFERENCES push_quality_dataset_ready_manifests(id)
        ON DELETE RESTRICT,
    source_ready_manifest_sha256 CHAR(64) NOT NULL,
    profile_publication_id UUID NOT NULL
        REFERENCES push_evaluator_profile_publications(id)
        ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL
        REFERENCES push_evaluator_template_versions(id)
        ON DELETE RESTRICT,
    evaluator_version_number INTEGER NOT NULL,
    binding_canonical_json TEXT NOT NULL,
    binding_sha256 CHAR(64) NOT NULL,
    source_cutoff_at TIMESTAMPTZ NOT NULL,
    reference_scope_sha256 CHAR(64) NOT NULL,
    reference_count INTEGER NOT NULL,
    comparable_reference_count INTEGER NOT NULL,
    reviewed_item_count INTEGER NOT NULL,
    actor_separation_sha256 CHAR(64) NOT NULL,
    evidence_sha256 CHAR(64) NOT NULL,
    audit_evidence JSONB NOT NULL,
    audit_evidence_canonical_json TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'CLEAN',
    idempotency_key_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    issued_by VARCHAR(255) NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_quality_dataset_control_isolation_scope_v919
        UNIQUE (project_id, dataset_id, revision_id),
    CONSTRAINT uq_push_quality_dataset_control_isolation_key_v919
        UNIQUE (project_id, issued_by, idempotency_key_hash),
    CONSTRAINT ck_push_quality_dataset_control_isolation_shape_v919 CHECK (
        content_sha256 ~ '^[0-9a-f]{64}$'
        AND source_ready_manifest_sha256 ~ '^[0-9a-f]{64}$'
        AND evaluator_version_number > 0
        AND btrim(evaluator_code) <> ''
        AND jsonb_typeof(binding_canonical_json::JSONB) = 'object'
        AND binding_sha256 ~ '^[0-9a-f]{64}$'
        AND reference_scope_sha256 ~ '^[0-9a-f]{64}$'
        AND reference_count >= 0
        AND comparable_reference_count >= 0
        AND comparable_reference_count <= reference_count
        AND reviewed_item_count >= 120
        AND actor_separation_sha256 ~ '^[0-9a-f]{64}$'
        AND evidence_sha256 ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(audit_evidence) = 'object'
        AND audit_evidence_canonical_json::JSONB = audit_evidence
        AND audit_evidence ->> 'status' = 'PASSED'
        AND audit_evidence ->> 'containsSourceContent' = 'false'
        AND status = 'CLEAN'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND btrim(issued_by) <> ''
    )
);

CREATE INDEX idx_push_quality_dataset_control_isolation_admission_v919
    ON push_quality_dataset_control_isolation_receipts_v919
        (project_id, dataset_id, revision_id, profile_publication_id,
         evaluator_code, evaluator_version_id, evaluator_version_number,
         binding_sha256, status);

CREATE TRIGGER trg_push_quality_dataset_control_isolation_append_only_v919
    BEFORE UPDATE OR DELETE
    ON push_quality_dataset_control_isolation_receipts_v919
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

COMMENT ON TABLE push_quality_dataset_control_isolation_receipts_v919 IS
    'Server-derived immutable project-wide isolation receipts for exact temporal HELD_OUT revisions; metadata and fingerprints only.';
