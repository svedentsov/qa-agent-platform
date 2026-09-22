-- P2 command boundary: lifecycle tombstones and immutable temporal payloads.

ALTER TABLE push_quality_datasets
    DROP CONSTRAINT ck_push_quality_dataset_status,
    ADD CONSTRAINT ck_push_quality_dataset_status CHECK (
        status IN ('ACTIVE', 'ARCHIVED', 'DELETED')
    );

ALTER TABLE push_quality_dataset_items
    DROP CONSTRAINT ck_push_quality_item_lifecycle,
    ADD CONSTRAINT ck_push_quality_item_lifecycle CHECK (
        lifecycle IN ('ACTIVE', 'ARCHIVED', 'DELETED')
    );

CREATE FUNCTION guard_push_quality_dataset_temporal_closure_v903()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Temporal dataset versions are append-only'
            USING ERRCODE = '23514';
    END IF;

    IF (to_jsonb(NEW) - 'valid_to_revision')
           IS DISTINCT FROM (to_jsonb(OLD) - 'valid_to_revision')
       OR OLD.valid_to_revision IS NOT NULL
       OR NEW.valid_to_revision IS NULL
       OR NEW.valid_to_revision <= OLD.valid_from_revision THEN
        RAISE EXCEPTION
            'Temporal dataset versions may only close one open interval'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_dataset_item_temporal_closure_v903()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Temporal dataset item versions are append-only'
            USING ERRCODE = '23514';
    END IF;

    IF (to_jsonb(NEW) - 'valid_to_revision')
           IS DISTINCT FROM (to_jsonb(OLD) - 'valid_to_revision')
       OR OLD.valid_to_revision IS NOT NULL
       OR NEW.valid_to_revision IS NULL
       OR NEW.valid_to_revision <= OLD.valid_from_revision THEN
        RAISE EXCEPTION
            'Temporal dataset item versions may only close one open interval'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_temporal_closure_v903
    BEFORE UPDATE OR DELETE ON push_quality_dataset_versions
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_temporal_closure_v903();

CREATE TRIGGER trg_push_quality_dataset_item_temporal_closure_v903
    BEFORE UPDATE OR DELETE ON push_quality_dataset_item_versions
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_item_temporal_closure_v903();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_quality_dataset_versions,
            push_quality_dataset_item_versions
        TO qa_runtime;
    END IF;
END
$$;

COMMENT ON FUNCTION guard_push_quality_dataset_temporal_closure_v903() IS
    'A descriptor fact is immutable except for closing its one open revision interval.';
COMMENT ON FUNCTION guard_push_quality_dataset_item_temporal_closure_v903() IS
    'An item fact is immutable except for closing its one open revision interval.';
