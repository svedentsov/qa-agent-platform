-- Freeze the parent batch's effective review state at corrected-run
-- admission. The selected edited origin is deliberately absent so its child
-- evaluation starts from its own system result.

CREATE TABLE push_corrected_run_review_snapshots
(
    child_run_id UUID NOT NULL
        REFERENCES push_corrected_run_inputs(child_run_id)
        ON DELETE RESTRICT,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    parent_run_id UUID NOT NULL
        REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    origin_row_id UUID NOT NULL,
    parent_row_id UUID NOT NULL
        REFERENCES push_evaluation_rows(id) ON DELETE RESTRICT,
    parent_row_evaluation_id UUID NOT NULL
        REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    parent_review_decision_id UUID
        REFERENCES push_row_review_decisions(id) ON DELETE RESTRICT,
    effective_verdict VARCHAR(16) NOT NULL,
    review_state VARCHAR(24) NOT NULL,
    review_version BIGINT NOT NULL,
    parent_decision_version BIGINT NOT NULL,
    review_cutoff TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (child_run_id, origin_row_id),
    CONSTRAINT uq_push_corrected_review_snapshot_parent_row
        UNIQUE (child_run_id, parent_row_id),
    CONSTRAINT chk_push_corrected_review_snapshot_verdict
        CHECK (effective_verdict IN ('PASS', 'WARN', 'REVIEW', 'BLOCK')),
    CONSTRAINT chk_push_corrected_review_snapshot_state
        CHECK (review_state IN (
            'UNREVIEWED', 'PENDING', 'APPROVED',
            'REJECTED', 'OVERRIDDEN'
        )),
    CONSTRAINT chk_push_corrected_review_snapshot_versions
        CHECK (
            review_version >= 0
            AND parent_decision_version >= 0
        ),
    CONSTRAINT chk_push_corrected_review_snapshot_cutoff
        CHECK (review_cutoff = created_at)
);

CREATE INDEX idx_push_corrected_review_snapshot_parent
    ON push_corrected_run_review_snapshots(
        project_id, parent_run_id, origin_row_id
    );

CREATE OR REPLACE FUNCTION snapshot_push_corrected_run_parent_reviews()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    child_project_id UUID;
    child_parent_run_id UUID;
    child_changed_origin_row_id UUID;
    child_parent_decision_version BIGINT;
    child_review_cutoff TIMESTAMPTZ;
    child_run_type VARCHAR(24);
    parent_project_id UUID;
    parent_decision_version BIGINT;
    parent_total_rows INTEGER;
    parent_status VARCHAR(24);
    expected_snapshot_count BIGINT;
    actual_snapshot_count BIGINT;
BEGIN
    SELECT child.project_id,
           child.parent_run_id,
           child.changed_origin_row_id,
           child.parent_decision_version,
           child.review_cutoff,
           child.run_type
      INTO child_project_id,
           child_parent_run_id,
           child_changed_origin_row_id,
           child_parent_decision_version,
           child_review_cutoff,
           child_run_type
      FROM public.push_evaluation_runs child
     WHERE child.id = NEW.child_run_id;

    SELECT parent.project_id,
           parent.decision_version,
           parent.total_rows,
           parent.status
      INTO parent_project_id,
           parent_decision_version,
           parent_total_rows,
           parent_status
      FROM public.push_evaluation_runs parent
     WHERE parent.id = NEW.parent_run_id
       FOR UPDATE;

    IF child_run_type IS DISTINCT FROM 'ROW_CORRECTION'
        OR child_project_id IS DISTINCT FROM NEW.project_id
        OR child_parent_run_id IS DISTINCT FROM NEW.parent_run_id
        OR child_changed_origin_row_id IS DISTINCT FROM NEW.origin_row_id
        OR child_parent_decision_version IS DISTINCT FROM
            NEW.expected_parent_decision_version
        OR child_review_cutoff IS DISTINCT FROM NEW.created_at
        OR parent_project_id IS DISTINCT FROM NEW.project_id
        OR parent_decision_version IS DISTINCT FROM
            NEW.expected_parent_decision_version
        OR parent_status IS DISTINCT FROM 'COMPLETED'
        OR parent_total_rows IS NULL
        OR parent_total_rows < 1
    THEN
        RAISE EXCEPTION
            'corrected run review snapshot admission changed'
            USING ERRCODE = '23514';
    END IF;

    INSERT INTO public.push_corrected_run_review_snapshots (
        child_run_id,
        project_id,
        parent_run_id,
        origin_row_id,
        parent_row_id,
        parent_row_evaluation_id,
        parent_review_decision_id,
        effective_verdict,
        review_state,
        review_version,
        parent_decision_version,
        review_cutoff,
        created_at
    )
    SELECT NEW.child_run_id,
           NEW.project_id,
           NEW.parent_run_id,
           parent_row.origin_row_id,
           parent_row.id,
           parent_evaluation.id,
           effective_review.id,
           COALESCE(
               effective_review.new_effective_verdict,
               parent_evaluation.system_verdict
           ),
           COALESCE(
               CASE effective_review.action
                   WHEN 'APPROVE_ROW' THEN 'APPROVED'
                   WHEN 'BLOCK_ROW' THEN 'OVERRIDDEN'
                   WHEN 'ACCEPT_FINDING' THEN 'PENDING'
                   WHEN 'DISMISS_FINDING' THEN 'PENDING'
                   ELSE NULL
               END,
               CASE
                   WHEN parent_evaluation.requires_human_review
                       THEN 'PENDING'
                   ELSE 'UNREVIEWED'
               END
           ),
           COALESCE(effective_review.decision_version, 0),
           NEW.expected_parent_decision_version,
           child_review_cutoff,
           NEW.created_at
      FROM public.push_evaluation_rows parent_row
      JOIN LATERAL (
          SELECT evaluation.id,
                 evaluation.system_verdict,
                 evaluation.requires_human_review
            FROM public.push_row_evaluations evaluation
           WHERE evaluation.project_id = NEW.project_id
             AND evaluation.source_run_id = NEW.parent_run_id
             AND evaluation.source_row_id = parent_row.id
             AND evaluation.origin_row_id = parent_row.origin_row_id
             AND evaluation.contributes_to_batch_verdict
             AND evaluation.status = 'COMPLETED'
             AND evaluation.system_verdict IS NOT NULL
           ORDER BY evaluation.revision_number DESC, evaluation.id
           LIMIT 1
      ) parent_evaluation ON TRUE
      LEFT JOIN LATERAL (
          SELECT decision.id,
                 decision.action,
                 decision.new_effective_verdict,
                 decision.decision_version
            FROM public.push_row_review_decisions decision
           WHERE decision.project_id = NEW.project_id
             AND decision.row_evaluation_id = parent_evaluation.id
             AND decision.created_at <= child_review_cutoff
           ORDER BY decision.decision_version DESC, decision.id
           LIMIT 1
      ) effective_review ON TRUE
     WHERE parent_row.project_id = NEW.project_id
       AND parent_row.run_id = NEW.parent_run_id
       AND parent_row.origin_row_id <> NEW.origin_row_id;

    expected_snapshot_count := parent_total_rows - 1;
    SELECT count(*)
      INTO actual_snapshot_count
      FROM public.push_corrected_run_review_snapshots snapshot
     WHERE snapshot.child_run_id = NEW.child_run_id;

    IF actual_snapshot_count IS DISTINCT FROM expected_snapshot_count
        OR EXISTS (
            SELECT 1
              FROM public.push_corrected_run_review_snapshots snapshot
             WHERE snapshot.child_run_id = NEW.child_run_id
               AND snapshot.origin_row_id = NEW.origin_row_id
        )
    THEN
        RAISE EXCEPTION
            'corrected run review snapshot is incomplete'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_corrected_run_review_snapshot
    AFTER INSERT ON push_corrected_run_inputs
    FOR EACH ROW
    EXECUTE FUNCTION snapshot_push_corrected_run_parent_reviews();

CREATE TRIGGER trg_push_corrected_run_review_snapshot_immutable
    BEFORE UPDATE OR DELETE ON push_corrected_run_review_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_corrected_run_review_snapshots FROM PUBLIC;
REVOKE ALL ON FUNCTION
    snapshot_push_corrected_run_parent_reviews()
    FROM PUBLIC;

DO $push_corrected_run_review_snapshot_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT
            ON TABLE push_corrected_run_review_snapshots
            TO qa_runtime;
    END IF;
END
$push_corrected_run_review_snapshot_acl$;

COMMENT ON TABLE push_corrected_run_review_snapshots IS
    'Immutable admission-time parent review state for unchanged corrected-run origins.';
COMMENT ON COLUMN
    push_corrected_run_review_snapshots.parent_review_decision_id IS
    'Last parent review at or before review_cutoff; NULL means system baseline.';
