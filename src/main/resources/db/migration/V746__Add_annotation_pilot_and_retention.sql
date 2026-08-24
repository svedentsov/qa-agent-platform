-- Freeze the aggregate pilot that produced an annotation sample target and
-- make raw production-content retention explicit and versioned.

ALTER TABLE push_quality_annotation_batches
    ADD COLUMN pilot_snapshot JSONB,
    ADD COLUMN pilot_hash CHAR(64),
    ADD COLUMN sample_size_method VARCHAR(160),
    ADD COLUMN sample_size_calculated_at TIMESTAMPTZ,
    ADD COLUMN raw_content_retention_until TIMESTAMPTZ,
    ADD COLUMN retention_hold_active BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE push_quality_annotation_batches
    ADD CONSTRAINT ck_push_quality_annotation_pilot CHECK (
        (
            pilot_snapshot IS NULL
            AND pilot_hash IS NULL
            AND sample_size_method IS NULL
            AND sample_size_calculated_at IS NULL
        ) OR (
            jsonb_typeof(pilot_snapshot) = 'object'
            AND pilot_hash ~ '^[0-9a-f]{64}$'
            AND btrim(sample_size_method) <> ''
            AND sample_size_calculated_at IS NOT NULL
        )
    ),
    ADD CONSTRAINT ck_push_quality_annotation_retention CHECK (
        raw_content_retention_until IS NULL
        OR raw_content_retention_until >= created_at
    );

-- Preserve terminal immutability while allowing the dedicated retention hold
-- bit to be released through the stricter trigger below.
CREATE OR REPLACE FUNCTION guard_push_quality_annotation_batch_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('PUBLISHED', 'CANCELLED') THEN
        IF (to_jsonb(NEW) - 'retention_hold_active')
            IS NOT DISTINCT FROM
           (to_jsonb(OLD) - 'retention_hold_active') THEN
            RETURN NEW;
        END IF;
        RAISE EXCEPTION 'Terminal annotation batch is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
       OR NEW.source_type IS DISTINCT FROM OLD.source_type
       OR NEW.retention_policy_version IS DISTINCT FROM OLD.retention_policy_version
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation batch identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status <> 'DRAFT'
       AND (
           NEW.sampling_frame_snapshot IS DISTINCT FROM OLD.sampling_frame_snapshot
           OR NEW.sampling_frame_hash IS DISTINCT FROM OLD.sampling_frame_hash
       ) THEN
        RAISE EXCEPTION 'Frozen annotation frame is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status IN (
        'LABELING', 'ADJUDICATING', 'READY_TO_PUBLISH'
    ) AND (
        NEW.selected_sample_manifest IS DISTINCT FROM OLD.selected_sample_manifest
        OR NEW.selected_sample_hash IS DISTINCT FROM OLD.selected_sample_hash
        OR NEW.sampling_design_digest IS DISTINCT FROM OLD.sampling_design_digest
        OR NEW.selected_size IS DISTINCT FROM OLD.selected_size
    ) THEN
        RAISE EXCEPTION 'Selected probability sample is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Annotation batch revision must advance once'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.status = 'DRAFT'
            AND NEW.status IN ('FRAME_FROZEN', 'CANCELLED')
        OR OLD.status = 'FRAME_FROZEN'
            AND NEW.status IN ('SCREENING', 'CANCELLED')
        OR OLD.status = 'SCREENING'
            AND NEW.status IN ('SAMPLING', 'CANCELLED')
        OR OLD.status = 'SAMPLING'
            AND NEW.status IN ('LABELING', 'CANCELLED')
        OR OLD.status = 'LABELING'
            AND NEW.status IN ('ADJUDICATING', 'READY_TO_PUBLISH', 'CANCELLED')
        OR OLD.status = 'ADJUDICATING'
            AND NEW.status IN ('READY_TO_PUBLISH', 'CANCELLED')
        OR OLD.status = 'READY_TO_PUBLISH'
            AND NEW.status IN ('PUBLISHED', 'CANCELLED')
    ) THEN
        RAISE EXCEPTION 'Invalid annotation batch transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_annotation_pilot_retention_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.pilot_snapshot IS DISTINCT FROM OLD.pilot_snapshot
       OR NEW.pilot_hash IS DISTINCT FROM OLD.pilot_hash
       OR NEW.sample_size_method IS DISTINCT FROM OLD.sample_size_method
       OR NEW.sample_size_calculated_at IS DISTINCT FROM OLD.sample_size_calculated_at
       OR NEW.raw_content_retention_until IS DISTINCT FROM OLD.raw_content_retention_until THEN
        RAISE EXCEPTION 'Annotation pilot and retention deadline are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.retention_hold_active = FALSE
       AND NEW.retention_hold_active = TRUE THEN
        RAISE EXCEPTION 'Released annotation retention hold cannot be restored in place'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.retention_hold_active = TRUE
       AND NEW.retention_hold_active = FALSE
       AND (
           OLD.raw_content_retention_until IS NULL
           OR OLD.raw_content_retention_until > CURRENT_TIMESTAMP
       ) THEN
        RAISE EXCEPTION 'Raw-content audit retention window is still active'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.retention_hold_active = TRUE
       AND NEW.retention_hold_active = FALSE
       AND EXISTS (
           SELECT 1
             FROM (
                 SELECT comparison_id, project_id, dataset_revision_id
                   FROM push_evaluator_quality_comparison_evidence_refs
                 UNION
                 SELECT comparison_id, project_id, dataset_revision_id
                   FROM push_evaluator_quality_comparison_slices
             ) evidence
             JOIN push_evaluator_quality_decisions decision
               ON decision.comparison_id = evidence.comparison_id
              AND decision.project_id = evidence.project_id
              AND decision.verdict = 'APPROVED'
            WHERE evidence.project_id = OLD.project_id
              AND evidence.dataset_revision_id = OLD.published_revision_id
              AND NOT EXISTS (
                  SELECT 1
                    FROM push_evaluator_quality_decisions revoked
                   WHERE revoked.comparison_id = decision.comparison_id
                     AND revoked.project_id = decision.project_id
                     AND revoked.verdict = 'REVOKED'
                     AND revoked.decided_at > decision.decided_at
              )
       ) THEN
        RAISE EXCEPTION 'Active approval evidence must retain raw content'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_annotation_pilot_retention_guard
    BEFORE UPDATE ON push_quality_annotation_batches
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_quality_annotation_pilot_retention_update();

CREATE INDEX ix_push_quality_annotation_retention_due
    ON push_quality_annotation_batches(
        raw_content_retention_until, project_id, id
    )
    WHERE retention_hold_active = FALSE
      AND raw_content_retention_until IS NOT NULL;
