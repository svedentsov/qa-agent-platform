-- Immutable selection used to overlay one completed EDITED_CONTENT revision
-- onto a full parent batch. The table stores identifiers and fingerprints
-- only; recipient HMAC remains in its canonical source row. The selected
-- plaintext is copied into a child-owned immutable encrypted artifact before
-- admission and is bound here without extending the parent/root deadline.

CREATE TABLE push_corrected_run_inputs
(
    child_run_id UUID PRIMARY KEY
        REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    parent_run_id UUID NOT NULL
        REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    source_row_id UUID NOT NULL
        REFERENCES push_evaluation_rows(id) ON DELETE RESTRICT,
    origin_row_id UUID NOT NULL,
    selected_row_evaluation_id UUID NOT NULL
        REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    content_revision_id UUID NOT NULL
        REFERENCES push_content_revisions(id) ON DELETE RESTRICT,
    child_content_artifact_id UUID NOT NULL,
    child_content_artifact_locator TEXT NOT NULL,
    child_content_artifact_sha256 VARCHAR(64) NOT NULL,
    selected_content_hash VARCHAR(64) NOT NULL,
    correction_retention_deadline TIMESTAMPTZ NOT NULL,
    expected_parent_decision_version BIGINT NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    reason_fingerprint VARCHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT chk_push_corrected_run_inputs_version
        CHECK (expected_parent_decision_version >= 0),
    CONSTRAINT chk_push_corrected_run_inputs_hashes
        CHECK (
            request_fingerprint ~ '^[0-9a-f]{64}$'
            AND reason_fingerprint ~ '^[0-9a-f]{64}$'
            AND child_content_artifact_sha256 ~ '^[0-9a-f]{64}$'
            AND selected_content_hash ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_corrected_run_inputs_artifact_locator
        CHECK (btrim(child_content_artifact_locator) <> ''),
    CONSTRAINT chk_push_corrected_run_inputs_retention_budget
        CHECK (
            correction_retention_deadline
                >= created_at + INTERVAL '30 minutes'
        ),
    CONSTRAINT chk_push_corrected_run_inputs_actor
        CHECK (btrim(created_by) <> '')
);

CREATE INDEX idx_push_corrected_run_inputs_parent
    ON push_corrected_run_inputs(
        project_id, parent_run_id, source_row_id, selected_row_evaluation_id
    );

CREATE OR REPLACE FUNCTION validate_push_corrected_run_input()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    child_project_id UUID;
    child_parent_run_id UUID;
    child_origin_row_id UUID;
    child_parent_decision_version BIGINT;
    child_run_type VARCHAR(24);
    child_retention_deadline TIMESTAMPTZ;
    parent_project_id UUID;
    parent_source_state VARCHAR(24);
    parent_source_artifact_uri TEXT;
    parent_source_expires_at TIMESTAMPTZ;
    root_project_id UUID;
    root_source_state VARCHAR(24);
    root_source_artifact_uri TEXT;
    root_source_expires_at TIMESTAMPTZ;
    selected_row_project_id UUID;
    selected_row_run_id UUID;
    selected_row_origin_id UUID;
    selected_row_source_state VARCHAR(24);
    selected_row_content_visibility VARCHAR(24);
    selected_evaluation_project_id UUID;
    selected_evaluation_run_id UUID;
    selected_evaluation_row_id UUID;
    selected_evaluation_origin_id UUID;
    selected_evaluation_content_id UUID;
    selected_evaluation_trigger VARCHAR(24);
    selected_evaluation_status VARCHAR(24);
    selected_evaluation_contributes BOOLEAN;
    selected_content_project_id UUID;
    selected_content_origin_id UUID;
    selected_content_hash VARCHAR(64);
    selected_content_visibility VARCHAR(24);
    selected_content_retention_deadline TIMESTAMPTZ;
BEGIN
    SELECT child.project_id, child.parent_run_id,
           child.changed_origin_row_id,
           child.parent_decision_version, child.run_type,
           child.retention_deadline,
           parent.project_id, parent.source_state,
           parent.source_artifact_uri, parent.source_expires_at,
           root.project_id, root.source_state,
           root.source_artifact_uri, root.source_expires_at
      INTO child_project_id, child_parent_run_id, child_origin_row_id,
           child_parent_decision_version, child_run_type,
           child_retention_deadline,
           parent_project_id, parent_source_state,
           parent_source_artifact_uri, parent_source_expires_at,
           root_project_id, root_source_state,
           root_source_artifact_uri, root_source_expires_at
      FROM push_evaluation_runs child
      JOIN push_evaluation_runs parent
        ON parent.id = child.parent_run_id
      JOIN push_evaluation_runs root
        ON root.id = COALESCE(parent.root_run_id, parent.id)
       AND root.id = child.root_run_id
     WHERE child.id = NEW.child_run_id;

    SELECT project_id, run_id, origin_row_id, source_state,
           content_visibility
      INTO selected_row_project_id, selected_row_run_id,
           selected_row_origin_id, selected_row_source_state,
           selected_row_content_visibility
      FROM push_evaluation_rows
     WHERE id = NEW.source_row_id;

    SELECT project_id, source_run_id, source_row_id, origin_row_id,
           content_revision_id, trigger, status,
           contributes_to_batch_verdict
      INTO selected_evaluation_project_id, selected_evaluation_run_id,
           selected_evaluation_row_id, selected_evaluation_origin_id,
           selected_evaluation_content_id, selected_evaluation_trigger,
           selected_evaluation_status, selected_evaluation_contributes
      FROM push_row_evaluations
     WHERE id = NEW.selected_row_evaluation_id;

    SELECT project_id, origin_row_id, content_hash,
           content_visibility, retention_deadline
      INTO selected_content_project_id, selected_content_origin_id,
           selected_content_hash, selected_content_visibility,
           selected_content_retention_deadline
      FROM push_content_revisions
     WHERE id = NEW.content_revision_id;

    IF child_run_type IS DISTINCT FROM 'ROW_CORRECTION'
        OR child_project_id IS DISTINCT FROM NEW.project_id
        OR child_parent_run_id IS DISTINCT FROM NEW.parent_run_id
        OR child_origin_row_id IS DISTINCT FROM NEW.origin_row_id
        OR child_parent_decision_version IS DISTINCT FROM
            NEW.expected_parent_decision_version
        OR child_retention_deadline IS DISTINCT FROM
            NEW.correction_retention_deadline
        OR parent_project_id IS DISTINCT FROM NEW.project_id
        OR parent_source_state IS DISTINCT FROM 'AVAILABLE'
        OR parent_source_artifact_uri IS NULL
        OR btrim(parent_source_artifact_uri) = ''
        OR parent_source_expires_at IS NULL
        OR root_project_id IS DISTINCT FROM NEW.project_id
        OR root_source_state IS DISTINCT FROM 'AVAILABLE'
        OR root_source_artifact_uri IS NULL
        OR btrim(root_source_artifact_uri) = ''
        OR root_source_expires_at IS NULL
        OR selected_row_project_id IS DISTINCT FROM NEW.project_id
        OR selected_row_run_id IS DISTINCT FROM NEW.parent_run_id
        OR selected_row_origin_id IS DISTINCT FROM NEW.origin_row_id
        OR selected_row_source_state IS DISTINCT FROM 'AVAILABLE'
        OR selected_row_content_visibility IS DISTINCT FROM 'AVAILABLE'
        OR selected_evaluation_project_id IS DISTINCT FROM NEW.project_id
        OR selected_evaluation_run_id IS DISTINCT FROM NEW.parent_run_id
        OR selected_evaluation_row_id IS DISTINCT FROM NEW.source_row_id
        OR selected_evaluation_origin_id IS DISTINCT FROM NEW.origin_row_id
        OR selected_evaluation_content_id IS DISTINCT FROM
            NEW.content_revision_id
        OR selected_evaluation_trigger IS DISTINCT FROM 'EDITED_CONTENT'
        OR selected_evaluation_status IS DISTINCT FROM 'COMPLETED'
        OR selected_evaluation_contributes IS DISTINCT FROM FALSE
        OR selected_content_project_id IS DISTINCT FROM NEW.project_id
        OR selected_content_origin_id IS DISTINCT FROM NEW.origin_row_id
        OR selected_content_hash IS DISTINCT FROM
            NEW.selected_content_hash
        OR selected_content_visibility IS DISTINCT FROM 'AVAILABLE'
        OR selected_content_retention_deadline IS NULL
        OR NEW.correction_retention_deadline IS DISTINCT FROM LEAST(
            parent_source_expires_at,
            root_source_expires_at,
            selected_content_retention_deadline
        )
        OR NEW.correction_retention_deadline
            < NEW.created_at + INTERVAL '30 minutes'
        OR NEW.child_content_artifact_locator IS DISTINCT FROM
            'pushquality://projects/'
                || NEW.project_id::text
                || '/runs/'
                || NEW.child_run_id::text
                || '/normalized/'
                || NEW.child_content_artifact_id::text
    THEN
        RAISE EXCEPTION 'invalid corrected run input selection'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_corrected_run_inputs_validate
    BEFORE INSERT ON push_corrected_run_inputs
    FOR EACH ROW
    EXECUTE FUNCTION validate_push_corrected_run_input();

CREATE TRIGGER trg_push_corrected_run_inputs_immutable
    BEFORE UPDATE OR DELETE ON push_corrected_run_inputs
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_corrected_run_inputs FROM PUBLIC;

DO $push_corrected_run_inputs_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE push_corrected_run_inputs TO qa_runtime;
    END IF;
END
$push_corrected_run_inputs_acl$;

COMMENT ON TABLE push_corrected_run_inputs IS
    'Append-only exact edited-content selection for one ROW_CORRECTION child run.';
