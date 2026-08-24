-- A disclosed disagreement is never rewritten. Corrections are new blind
-- batches linked to the published evidence and materialize a new revision of
-- the same production-monitoring dataset.

ALTER TABLE push_quality_annotation_batches
    ADD COLUMN correction_of_batch_id UUID,
    ADD COLUMN correction_of_dataset_id UUID,
    ADD COLUMN correction_of_revision_id UUID,
    ADD COLUMN correction_reason VARCHAR(2000);

ALTER TABLE push_quality_annotation_batches
    ADD CONSTRAINT fk_push_quality_annotation_batch_correction_batch
        FOREIGN KEY (correction_of_batch_id, project_id, evaluator_code)
        REFERENCES push_quality_annotation_batches(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_annotation_batch_correction_revision
        FOREIGN KEY (
            correction_of_revision_id, project_id, correction_of_dataset_id
        ) REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT ck_push_quality_annotation_batch_correction_values CHECK (
        correction_of_batch_id IS NULL
        AND correction_of_dataset_id IS NULL
        AND correction_of_revision_id IS NULL
        AND correction_reason IS NULL
        OR correction_of_batch_id IS NOT NULL
        AND correction_of_batch_id <> id
        AND correction_of_dataset_id IS NOT NULL
        AND correction_of_revision_id IS NOT NULL
        AND correction_reason IS NOT NULL
        AND btrim(correction_reason) <> ''
    );

CREATE FUNCTION guard_push_quality_annotation_correction_link_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.correction_of_batch_id IS DISTINCT FROM OLD.correction_of_batch_id
       OR NEW.correction_of_dataset_id IS DISTINCT FROM OLD.correction_of_dataset_id
       OR NEW.correction_of_revision_id IS DISTINCT FROM OLD.correction_of_revision_id
       OR NEW.correction_reason IS DISTINCT FROM OLD.correction_reason THEN
        RAISE EXCEPTION 'Annotation correction lineage is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_annotation_correction_link_guard
    BEFORE UPDATE ON push_quality_annotation_batches
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_quality_annotation_correction_link_update();

COMMENT ON COLUMN push_quality_annotation_batches.correction_of_batch_id IS
    'Published blind batch whose evidence is superseded by this new immutable correction batch.';

