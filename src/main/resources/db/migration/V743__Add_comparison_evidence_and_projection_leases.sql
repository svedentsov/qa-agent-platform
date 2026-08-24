-- Durable immutable evidence references and a fenced terminal-run projector.

CREATE TABLE push_evaluator_quality_comparison_evidence_refs
(
    comparison_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_type VARCHAR(24) NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    population_fingerprint CHAR(64) NOT NULL,
    manifest_digest CHAR(64) NOT NULL,
    sampling_design_digest CHAR(64),
    label_status VARCHAR(32) NOT NULL,
    labeled_count INTEGER NOT NULL,
    target_count INTEGER NOT NULL,
    remaining_count INTEGER NOT NULL,
    effective_sample_size NUMERIC(30, 10),
    created_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (comparison_id, source_type),
    CONSTRAINT uq_push_evaluator_quality_evidence_ref_scope
        UNIQUE (
            comparison_id, project_id, evaluator_code,
            source_type, dataset_revision_id
        ),
    CONSTRAINT fk_push_evaluator_quality_evidence_ref_comparison
        FOREIGN KEY (comparison_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_comparisons(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_evidence_ref_revision
        FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(
            id, project_id, dataset_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_evidence_ref_values CHECK (
        source_type IN ('GOLDEN', 'PRODUCTION')
        AND population_fingerprint ~ '^[0-9a-f]{64}$'
        AND manifest_digest ~ '^[0-9a-f]{64}$'
        AND (
            sampling_design_digest IS NULL
            OR sampling_design_digest ~ '^[0-9a-f]{64}$'
        )
        AND (
            source_type = 'GOLDEN' AND sampling_design_digest IS NULL
            OR source_type = 'PRODUCTION'
                AND sampling_design_digest IS NOT NULL
        )
        AND label_status IN ('READY', 'INSUFFICIENT', 'BLOCKED')
        AND labeled_count >= 0
        AND target_count >= 0
        AND remaining_count >= 0
        AND (
            effective_sample_size IS NULL
            OR effective_sample_size >= 0
        )
    )
);

CREATE INDEX ix_push_evaluator_quality_evidence_revision
    ON push_evaluator_quality_comparison_evidence_refs(
        project_id, dataset_revision_id, source_type, comparison_id
    );

-- A terminal run emits one projection event and therefore belongs to exactly
-- one comparison slot. Retry reuses that slot's deterministic launch; a new
-- comparison replays the immutable revision into a new exact run.
CREATE UNIQUE INDEX uq_push_evaluator_quality_slot_test_run
    ON push_evaluator_quality_comparison_run_slots(test_run_id)
    WHERE test_run_id IS NOT NULL;

CREATE UNIQUE INDEX uq_push_evaluator_quality_observation_run_projection
    ON push_evaluator_quality_observations(
        test_run_id, evaluator_version_id,
        projector_version, calculator_version, derived_revision
    );

ALTER TABLE push_evaluator_quality_outbox
    ADD COLUMN last_error_code VARCHAR(120),
    ADD COLUMN updated_at TIMESTAMPTZ;

UPDATE push_evaluator_quality_outbox
   SET updated_at = COALESCE(delivered_at, created_at)
 WHERE updated_at IS NULL;

ALTER TABLE push_evaluator_quality_outbox
    ALTER COLUMN updated_at SET NOT NULL,
    ADD CONSTRAINT ck_push_evaluator_quality_outbox_error CHECK (
        last_error_code IS NULL
        OR last_error_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
    );

CREATE OR REPLACE FUNCTION guard_push_evaluator_quality_outbox_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status = 'DELIVERED' THEN
        RAISE EXCEPTION 'Delivered evaluator quality outbox event is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.aggregate_type IS DISTINCT FROM OLD.aggregate_type
       OR NEW.aggregate_id IS DISTINCT FROM OLD.aggregate_id
       OR NEW.aggregate_revision IS DISTINCT FROM OLD.aggregate_revision
       OR NEW.event_type IS DISTINCT FROM OLD.event_type
       OR NEW.event_fingerprint IS DISTINCT FROM OLD.event_fingerprint
       OR NEW.payload IS DISTINCT FROM OLD.payload
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Evaluator quality outbox identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.fencing_token < OLD.fencing_token
       OR NEW.attempts < OLD.attempts
       OR NEW.updated_at < OLD.updated_at THEN
        RAISE EXCEPTION 'Evaluator quality outbox fence/attempt violation'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        OLD.status IN ('PENDING', 'FAILED')
            AND NEW.status = 'CLAIMED'
            AND NEW.fencing_token = OLD.fencing_token + 1
            AND NEW.attempts = OLD.attempts + 1
            AND NEW.lease_owner IS NOT NULL
            AND NEW.lease_expires_at IS NOT NULL
            AND NEW.delivered_at IS NULL
            AND NEW.available_at = OLD.available_at
        OR OLD.status = 'CLAIMED'
            AND NEW.status = 'CLAIMED'
            AND OLD.lease_expires_at <= NEW.updated_at
            AND NEW.fencing_token = OLD.fencing_token + 1
            AND NEW.attempts = OLD.attempts + 1
            AND NEW.lease_owner IS NOT NULL
            AND NEW.lease_expires_at IS NOT NULL
            AND NEW.delivered_at IS NULL
            AND NEW.available_at = OLD.available_at
        OR OLD.status = 'CLAIMED'
            AND NEW.status IN ('DELIVERED', 'FAILED')
            AND NEW.fencing_token = OLD.fencing_token
            AND NEW.attempts = OLD.attempts
            AND NEW.lease_owner IS NULL
            AND NEW.lease_expires_at IS NULL
            AND (
                NEW.status = 'DELIVERED'
                AND NEW.delivered_at IS NOT NULL
                AND NEW.last_error_code IS NULL
                AND NEW.available_at = OLD.available_at
                OR NEW.status = 'FAILED'
                AND NEW.delivered_at IS NULL
                AND NEW.last_error_code IS NOT NULL
                AND NEW.available_at >= NEW.updated_at
            )
    ) THEN
        RAISE EXCEPTION 'Invalid evaluator quality outbox transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_outbox_guard
    BEFORE UPDATE ON push_evaluator_quality_outbox
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_quality_outbox_update();

CREATE TRIGGER trg_push_evaluator_quality_evidence_refs_append_only
    BEFORE UPDATE OR DELETE
    ON push_evaluator_quality_comparison_evidence_refs
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

-- V736 creates terminal events before this column exists. From this point on,
-- every newly enqueued event receives a complete mutable-delivery timestamp.
CREATE OR REPLACE FUNCTION enqueue_push_evaluator_quality_run_projection()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    fingerprint TEXT;
BEGIN
    IF OLD.status IN ('COMPLETED', 'PARTIAL', 'FAILED')
       OR NEW.status NOT IN ('COMPLETED', 'PARTIAL', 'FAILED') THEN
        RETURN NEW;
    END IF;
    fingerprint := encode(digest(
        'push-evaluator-quality-run-terminal-v1:'
        || NEW.id::TEXT || ':' || NEW.revision::TEXT || ':' || NEW.status,
        'sha256'
    ), 'hex');
    INSERT INTO push_evaluator_quality_outbox (
        id, aggregate_type, aggregate_id, aggregate_revision,
        event_type, event_fingerprint, payload, status,
        fencing_token, attempts, available_at, created_at, updated_at
    ) VALUES (
        gen_random_uuid(), 'DATASET_TEST_RUN', NEW.id, NEW.revision,
        'DATASET_TEST_RUN_TERMINAL', fingerprint,
        jsonb_build_object(
            'projectId', NEW.project_id,
            'datasetId', NEW.dataset_id,
            'datasetRevisionId', NEW.dataset_revision_id,
            'runId', NEW.id,
            'runStatus', NEW.status,
            'runRevision', NEW.revision
        ), 'PENDING', 0, 0, NEW.updated_at, NEW.updated_at, NEW.updated_at
    ) ON CONFLICT DO NOTHING;
    RETURN NEW;
END;
$$;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE
            push_evaluator_quality_comparison_evidence_refs
        TO qa_runtime;
        REVOKE UPDATE, DELETE ON TABLE
            push_evaluator_quality_comparison_evidence_refs
        FROM qa_runtime;
    END IF;
END
$$;

COMMENT ON TABLE push_evaluator_quality_comparison_evidence_refs IS
    'Immutable resolved evidence fingerprints retained independently of expiring preflight records.';
