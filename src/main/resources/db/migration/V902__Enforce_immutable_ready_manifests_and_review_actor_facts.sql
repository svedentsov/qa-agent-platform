-- P1 readiness facts and append-only ready-manifest enforcement.

ALTER TABLE push_quality_dataset_item_versions
    ADD COLUMN labeled_by VARCHAR(255),
    ADD COLUMN labeled_at TIMESTAMPTZ,
    ADD COLUMN reviewed_by VARCHAR(255),
    ADD COLUMN reviewed_at TIMESTAMPTZ,
    ADD COLUMN adjudicated_by VARCHAR(255),
    ADD COLUMN adjudicated_at TIMESTAMPTZ;

CREATE FUNCTION guard_push_quality_dataset_latest_ready_revision_v902()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.latest_ready_revision IS DISTINCT FROM OLD.latest_ready_revision THEN
        IF NEW.latest_ready_revision IS NULL
           OR NEW.latest_ready_revision > NEW.current_revision THEN
            RAISE EXCEPTION
                'latest_ready_revision must be an existing current-or-earlier ready revision'
                USING ERRCODE = '23514';
        END IF;
        IF OLD.latest_ready_revision IS NOT NULL
           AND NEW.latest_ready_revision < OLD.latest_ready_revision THEN
            RAISE EXCEPTION
                'latest_ready_revision is monotonic'
                USING ERRCODE = '23514';
        END IF;
        IF NOT EXISTS (
            SELECT 1
              FROM push_quality_dataset_ready_manifests manifest
             WHERE manifest.project_id = NEW.project_id
               AND manifest.dataset_id = NEW.id
               AND manifest.revision = NEW.latest_ready_revision
               AND manifest.item_count = (
                   SELECT count(*)
                     FROM push_quality_dataset_ready_manifest_items item
                    WHERE item.manifest_id = manifest.id
               )
        ) THEN
            RAISE EXCEPTION
                'latest_ready_revision requires its complete exact immutable manifest'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_latest_ready_revision_v902
    BEFORE UPDATE OF latest_ready_revision ON push_quality_datasets
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_latest_ready_revision_v902();

CREATE TRIGGER trg_push_quality_dataset_ready_manifest_append_only_v902
    BEFORE UPDATE OR DELETE ON push_quality_dataset_ready_manifests
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_quality_dataset_ready_manifest_item_append_only_v902
    BEFORE UPDATE OR DELETE ON push_quality_dataset_ready_manifest_items
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

COMMENT ON TABLE push_quality_dataset_ready_manifests IS
    'Append-only exact ready-manifest headers. Mutating or deleting historical manifests is rejected.';
COMMENT ON TABLE push_quality_dataset_ready_manifest_items IS
    'Append-only canonical item-order rows. They contain hashes and coordinates only.';
