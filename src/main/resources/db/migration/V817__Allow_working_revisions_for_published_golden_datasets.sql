-- A materialized Golden release keeps its exact certified candidate revision
-- immutable, while the canonical dataset head remains editable through the
-- ordinary dataset CRUD API before and after publication. Every edit advances
-- the mutable head; historical
-- revision snapshots, release candidates, decisions and manifests remain
-- append-only evidence.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE OR REPLACE FUNCTION guard_push_quality_golden_release_dataset_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    value JSONB;
    protected_id UUID;
    protected_column TEXT;
    legacy_protected BOOLEAN := FALSE;
    per_evaluator_protected BOOLEAN := FALSE;
    working_head BOOLEAN := FALSE;
BEGIN
    value := CASE
        WHEN TG_OP IN ('UPDATE', 'DELETE') THEN to_jsonb(OLD)
        ELSE to_jsonb(NEW)
    END;
    IF TG_TABLE_NAME = 'push_quality_datasets' THEN
        protected_id := (value ->> 'id')::UUID;
        protected_column := 'dataset_id';
    ELSIF TG_TABLE_NAME IN (
        'push_quality_dataset_items', 'push_quality_dataset_revisions'
    ) THEN
        protected_id := (value ->> 'dataset_id')::UUID;
        protected_column := 'dataset_id';
    ELSE
        protected_id := (value ->> 'revision_id')::UUID;
        protected_column := 'revision_id';
    END IF;

    -- Historical common-release rows stay absolutely immutable. They are not
    -- part of the new per-evaluator working-revision contract.
    IF to_regclass(
        'public.push_quality_golden_release_candidates'
    ) IS NOT NULL THEN
        EXECUTE format(
            'SELECT EXISTS (SELECT 1 FROM public.'
            || 'push_quality_golden_release_candidates candidate '
            || 'WHERE candidate.%I = $1)',
            protected_column
        ) INTO legacy_protected USING protected_id;
    END IF;
    IF legacy_protected THEN
        RAISE EXCEPTION
            'Legacy Golden release dataset is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF protected_column = 'dataset_id' THEN
        SELECT EXISTS (
            SELECT 1
              FROM push_quality_golden_dataset_release_candidates candidate
             WHERE candidate.dataset_id = protected_id
        ) INTO per_evaluator_protected;
    ELSE
        SELECT EXISTS (
            SELECT 1
              FROM push_quality_golden_dataset_release_candidates candidate
             WHERE candidate.revision_id = protected_id
        ) INTO per_evaluator_protected;
    END IF;
    IF NOT per_evaluator_protected THEN
        RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
    END IF;

    -- A release candidate freezes one exact revision, not the mutable dataset
    -- head. Dataset-level operations therefore create a successor working
    -- revision even while independent control is still evaluating the frozen
    -- candidate. Revision-item operations continue to fail below.
    working_head := protected_column = 'dataset_id';

    IF working_head
       AND TG_TABLE_NAME = 'push_quality_dataset_items' THEN
        IF TG_OP = 'INSERT' THEN
            RETURN NEW;
        END IF;
        IF TG_OP = 'UPDATE'
           AND NEW.id = OLD.id
           AND NEW.project_id = OLD.project_id
           AND NEW.dataset_id = OLD.dataset_id
           AND NEW.created_by = OLD.created_by
           AND NEW.created_at = OLD.created_at
           AND NEW.revision = OLD.revision + 1
           AND OLD.lifecycle = 'ACTIVE'
           AND NEW.lifecycle IN ('ACTIVE', 'ARCHIVED')
           AND btrim(NEW.updated_by) <> ''
           AND NEW.updated_at >= OLD.updated_at THEN
            RETURN NEW;
        END IF;
    ELSIF working_head
       AND TG_TABLE_NAME = 'push_quality_datasets'
       AND TG_OP = 'UPDATE'
       AND NEW.id = OLD.id
       AND NEW.project_id = OLD.project_id
       AND NEW.name = OLD.name
       AND NEW.description = OLD.description
       AND NEW.purpose = OLD.purpose
       AND NEW.status = OLD.status
       AND NEW.status = 'ACTIVE'
       AND NEW.created_by = OLD.created_by
       AND NEW.created_at = OLD.created_at
       AND NEW.revision = OLD.revision + 1
       AND btrim(NEW.updated_by) <> ''
       AND NEW.updated_at >= OLD.updated_at THEN
        -- This is the ordinary dataset-head bump performed transactionally
        -- after an item create, edit or logical delete.
        RETURN NEW;
    ELSIF working_head
       AND TG_TABLE_NAME = 'push_quality_dataset_revisions'
       AND TG_OP = 'INSERT'
       AND NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_release_candidates candidate
            WHERE candidate.dataset_id = NEW.dataset_id
              AND candidate.revision_id = NEW.id
       ) THEN
        -- A new working snapshot is allowed. The certified revision ID can
        -- never be inserted, updated or deleted through this exception.
        RETURN NEW;
    END IF;

    RAISE EXCEPTION
        'Certified Golden revision is immutable; mutate only its working head'
        USING ERRCODE = '23514';
END;
$$;

COMMENT ON FUNCTION guard_push_quality_golden_release_dataset_v761() IS
    'Keeps materialized Golden evidence immutable while allowing standard item CRUD and successor snapshots on the canonical working dataset head.';
