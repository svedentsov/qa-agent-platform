-- PostgreSQL-only staging boundary for oracle-free Golden source candidates.
-- The candidate row contains metadata and hashes only.  Its payload must
-- already be present in push_quality_dataset_artifacts; native worker code
-- never reads a file or invokes a model while promoting it.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE public.push_quality_golden_native_source_candidates (
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    import_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    source_key VARCHAR(240) NOT NULL,
    source_created_at TIMESTAMPTZ NOT NULL,
    artifact_locator TEXT NOT NULL,
    artifact_size_bytes BIGINT NOT NULL,
    artifact_sha256 CHAR(64) NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    normalized_sha256 CHAR(64) NOT NULL,
    semantic_fingerprint CHAR(64) NOT NULL,
    template_family_fingerprint CHAR(64) NOT NULL,
    slice_codes JSONB NOT NULL,
    source_intent_hash CHAR(64) NOT NULL,
    lineage_hash CHAR(64) NOT NULL,
    candidate_hash CHAR(64) NOT NULL,
    oracle_free BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(24) NOT NULL DEFAULT 'STAGED',
    failure_code VARCHAR(160),
    revision BIGINT NOT NULL DEFAULT 1,
    prepared_source_item_id UUID,
    prepared_run_id UUID,
    prepared_wave_id UUID,
    preparation_hash CHAR(64),
    prepared_by VARCHAR(255),
    prepared_at TIMESTAMPTZ,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_native_source_candidate_scope
        UNIQUE (id, golden_dataset_id, project_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_native_source_candidate_lineage
        UNIQUE (golden_dataset_id, source_intent_hash, lineage_hash),
    CONSTRAINT uq_push_quality_golden_native_source_candidate_hash
        UNIQUE (golden_dataset_id, candidate_hash),
    CONSTRAINT uq_push_quality_golden_native_source_candidate_ordinal
        UNIQUE (golden_dataset_id, import_id, ordinal),
    CONSTRAINT fk_push_quality_golden_native_source_candidate_dataset
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES public.push_quality_golden_datasets(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_native_source_candidate_import
        FOREIGN KEY (
            import_id, golden_dataset_id, project_id, evaluator_code
        ) REFERENCES public.push_quality_golden_dataset_imports(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_native_source_candidate_source
        FOREIGN KEY (
            prepared_source_item_id, golden_dataset_id,
            project_id, evaluator_code
        ) REFERENCES public.push_quality_golden_dataset_source_items(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_native_source_candidate_run
        FOREIGN KEY (prepared_run_id)
        REFERENCES public.push_quality_golden_pipeline_runs(id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_native_source_candidate_values
        CHECK (
            btrim(source_key) <> ''
            AND ordinal > 0
            AND artifact_size_bytes > 0
            AND artifact_sha256 ~ '^[0-9a-f]{64}$'
            AND content_sha256 ~ '^[0-9a-f]{64}$'
            AND normalized_sha256 ~ '^[0-9a-f]{64}$'
            AND semantic_fingerprint ~ '^[0-9a-f]{64}$'
            AND template_family_fingerprint ~ '^[0-9a-f]{64}$'
            AND source_intent_hash ~ '^[0-9a-f]{64}$'
            AND lineage_hash ~ '^[0-9a-f]{64}$'
            AND candidate_hash ~ '^[0-9a-f]{64}$'
            AND (
                preparation_hash IS NULL
                OR preparation_hash ~ '^[0-9a-f]{64}$'
            )
            AND jsonb_typeof(slice_codes) = 'array'
            AND jsonb_array_length(slice_codes) > 0
            AND oracle_free
            AND artifact_locator = concat(
                'pushquality://projects/', project_id::TEXT,
                '/golden-datasets/', golden_dataset_id::TEXT,
                '/source/', id::TEXT
            )
            AND status IN ('STAGED', 'REJECTED', 'PROMOTED')
            AND (failure_code IS NULL OR failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$')
            AND revision > 0
            AND btrim(created_by) <> ''
            AND btrim(updated_by) <> ''
            AND updated_at >= created_at
            AND (prepared_at IS NULL OR prepared_at >= created_at)
            AND (
                (
                    status = 'STAGED'
                AND failure_code IS NULL
                AND prepared_source_item_id IS NULL
                AND prepared_run_id IS NULL
                AND prepared_wave_id IS NULL
                AND preparation_hash IS NULL
                AND prepared_by IS NULL
                AND prepared_at IS NULL
                AND revision = 1
                )
                OR (
                    status = 'REJECTED'
                AND failure_code IS NOT NULL
                AND prepared_source_item_id IS NULL
                AND prepared_run_id IS NULL
                AND prepared_wave_id IS NULL
                AND preparation_hash IS NULL
                AND prepared_by IS NULL
                AND prepared_at IS NULL
                AND revision > 1
                )
                OR (
                    status = 'PROMOTED'
                AND failure_code IS NULL
                AND prepared_source_item_id IS NOT NULL
                AND prepared_run_id IS NOT NULL
                AND prepared_wave_id IS NOT NULL
                AND preparation_hash IS NOT NULL
                AND prepared_by IS NOT NULL
                AND btrim(prepared_by) <> ''
                AND prepared_at IS NOT NULL
                AND revision > 1
                )
            )
        )
);

CREATE INDEX ix_push_quality_golden_native_source_candidate_queue
    ON public.push_quality_golden_native_source_candidates(
        project_id, golden_dataset_id, status, source_created_at, id
    );
CREATE INDEX ix_push_quality_golden_native_source_candidate_content
    ON public.push_quality_golden_native_source_candidates(
        project_id, content_sha256, normalized_sha256,
        semantic_fingerprint, template_family_fingerprint
    );

CREATE FUNCTION public.validate_push_quality_golden_native_source_candidate_v871()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status <> 'STAGED'
       OR NOT NEW.oracle_free
       OR NEW.failure_code IS NOT NULL
       OR NEW.revision <> 1
       OR NEW.prepared_source_item_id IS NOT NULL
       OR NEW.prepared_run_id IS NOT NULL
       OR NEW.prepared_wave_id IS NOT NULL
       OR NEW.preparation_hash IS NOT NULL
       OR NEW.prepared_by IS NOT NULL
       OR NEW.prepared_at IS NOT NULL
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
            WHERE dataset.id = NEW.golden_dataset_id
              AND dataset.project_id = NEW.project_id
              AND dataset.evaluator_code = NEW.evaluator_code
              AND dataset.source_cutoff_at IS NOT NULL
              AND NEW.source_created_at > dataset.source_cutoff_at
              AND dataset.status IN (
                  'CORPUS_FROZEN', 'CORPUS_IMPORTED',
                  'INSUFFICIENT_EVIDENCE'
              )
       )
       OR NOT EXISTS (
           SELECT 1
             FROM public.push_quality_dataset_artifacts artifact
            WHERE artifact.project_id = NEW.project_id
              AND artifact.artifact_kind = 'GOLDEN_DATASET_SOURCE'
              AND artifact.scope_id = NEW.golden_dataset_id
              AND artifact.artifact_id = NEW.id
              AND artifact.content_sha256 = NEW.artifact_sha256
              AND artifact.reference_sha256 = NEW.content_sha256
              AND artifact.content_length = NEW.artifact_size_bytes
       ) THEN
        RAISE EXCEPTION
            'Native Golden source candidate is not a complete PostgreSQL-staged row'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_dataset_imports imported
         WHERE imported.id = NEW.import_id
           AND imported.golden_dataset_id = NEW.golden_dataset_id
           AND imported.project_id = NEW.project_id
           AND imported.evaluator_code = NEW.evaluator_code
           AND NEW.ordinal <= imported.row_count
    ) THEN
        RAISE EXCEPTION
            'Native Golden source candidate import lineage is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_native_source_candidate_insert_v871
    BEFORE INSERT
    ON public.push_quality_golden_native_source_candidates
    FOR EACH ROW EXECUTE FUNCTION
        public.validate_push_quality_golden_native_source_candidate_v871();

CREATE FUNCTION public.guard_push_quality_golden_native_source_candidate_v871()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION
            'GOLDEN_NATIVE_SOURCE_CANDIDATE_IMMUTABLE'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.import_id IS DISTINCT FROM OLD.import_id
       OR NEW.ordinal IS DISTINCT FROM OLD.ordinal
       OR NEW.source_key IS DISTINCT FROM OLD.source_key
       OR NEW.source_created_at IS DISTINCT FROM OLD.source_created_at
       OR NEW.artifact_locator IS DISTINCT FROM OLD.artifact_locator
       OR NEW.artifact_size_bytes IS DISTINCT FROM OLD.artifact_size_bytes
       OR NEW.artifact_sha256 IS DISTINCT FROM OLD.artifact_sha256
       OR NEW.content_sha256 IS DISTINCT FROM OLD.content_sha256
       OR NEW.normalized_sha256 IS DISTINCT FROM OLD.normalized_sha256
       OR NEW.semantic_fingerprint IS DISTINCT FROM OLD.semantic_fingerprint
       OR NEW.template_family_fingerprint IS DISTINCT FROM OLD.template_family_fingerprint
       OR NEW.slice_codes IS DISTINCT FROM OLD.slice_codes
       OR NEW.source_intent_hash IS DISTINCT FROM OLD.source_intent_hash
       OR NEW.lineage_hash IS DISTINCT FROM OLD.lineage_hash
       OR NEW.candidate_hash IS DISTINCT FROM OLD.candidate_hash
       OR NEW.oracle_free IS DISTINCT FROM OLD.oracle_free
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.revision <> OLD.revision + 1
       OR NOT (
           OLD.status = 'STAGED'
           AND NEW.status IN ('REJECTED', 'PROMOTED')
       ) THEN
        RAISE EXCEPTION
            'GOLDEN_NATIVE_SOURCE_CANDIDATE_IMMUTABLE'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_native_source_candidate_v871
    BEFORE UPDATE OR DELETE
    ON public.push_quality_golden_native_source_candidates
    FOR EACH ROW EXECUTE FUNCTION
        public.guard_push_quality_golden_native_source_candidate_v871();

-- The native worker creates a source item only after the dataset is frozen.
-- Widen the existing source-item state machine without reintroducing any
-- legacy corpus writer or changing the overlap/lineage checks.
CREATE OR REPLACE FUNCTION public.validate_push_quality_golden_ds_source_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    cutoff TIMESTAMPTZ;
BEGIN
    SELECT dataset.source_cutoff_at INTO cutoff
      FROM push_quality_golden_datasets dataset
     WHERE dataset.id = NEW.golden_dataset_id
       AND dataset.project_id = NEW.project_id
       AND dataset.evaluator_code = NEW.evaluator_code
       AND dataset.status IN (
           'REGISTRY_FROZEN', 'CORPUS_IMPORTED', 'CORPUS_FROZEN',
           'INSUFFICIENT_EVIDENCE'
       );
    IF cutoff IS NULL OR NEW.source_created_at <= cutoff THEN
        RAISE EXCEPTION
            'Golden dataset source must be newer than its frozen cutoff'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_quality_golden_source_items legacy
         WHERE legacy.project_id = NEW.project_id
           AND (
               legacy.content_sha256 = NEW.content_sha256
               OR legacy.normalized_sha256 = NEW.normalized_sha256
           )
    ) OR EXISTS (
        SELECT 1
          FROM push_content_revisions revision
         WHERE revision.project_id = NEW.project_id
           AND revision.created_at <= cutoff
           AND revision.content_hash = NEW.content_sha256
    ) OR EXISTS (
        SELECT 1
          FROM push_quality_dataset_items item
         WHERE item.project_id = NEW.project_id
           AND item.created_at <= cutoff
           AND push_quality_golden_normalized_hash_v760(
               item.push_title, item.push_body,
               item.insight_title, item.insight_description
           ) = NEW.normalized_sha256
    ) THEN
        RAISE EXCEPTION
            'Golden dataset source overlaps historical work or dataset content'
            USING ERRCODE = '23505';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.guard_push_quality_golden_ds_source_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.import_id IS DISTINCT FROM OLD.import_id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.ordinal IS DISTINCT FROM OLD.ordinal
       OR NEW.source_key IS DISTINCT FROM OLD.source_key
       OR NEW.source_created_at IS DISTINCT FROM OLD.source_created_at
       OR NEW.artifact_locator IS DISTINCT FROM OLD.artifact_locator
       OR NEW.content_sha256 IS DISTINCT FROM OLD.content_sha256
       OR NEW.normalized_sha256 IS DISTINCT FROM OLD.normalized_sha256
       OR NEW.semantic_fingerprint IS DISTINCT FROM OLD.semantic_fingerprint
       OR NEW.template_family_fingerprint IS DISTINCT FROM OLD.template_family_fingerprint
       OR NEW.slice_codes IS DISTINCT FROM OLD.slice_codes
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR OLD.eligibility_status NOT IN ('PENDING', 'NEAR_REVIEW')
       OR NEW.eligibility_status NOT IN ('NEAR_REVIEW', 'ELIGIBLE', 'EXCLUDED')
       OR OLD.eligibility_status = NEW.eligibility_status
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
            WHERE dataset.id = OLD.golden_dataset_id
              AND dataset.project_id = OLD.project_id
              AND dataset.evaluator_code = OLD.evaluator_code
              AND dataset.status IN (
                  'REGISTRY_FROZEN', 'CORPUS_IMPORTED', 'CORPUS_FROZEN',
                  'INSUFFICIENT_EVIDENCE'
              )
       ) THEN
        RAISE EXCEPTION 'Golden source identity or state transition is invalid'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.eligibility_status = 'NEAR_REVIEW'
       AND NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_overlap_candidates candidate
            WHERE candidate.source_item_id = NEW.id
              AND candidate.golden_dataset_id = NEW.golden_dataset_id
              AND candidate.status = 'PENDING'
       ) THEN
        RAISE EXCEPTION 'NEAR_REVIEW requires a pending overlap candidate'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.eligibility_status = 'ELIGIBLE'
       AND EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_overlap_candidates candidate
            WHERE candidate.source_item_id = NEW.id
              AND candidate.golden_dataset_id = NEW.golden_dataset_id
              AND (
                  candidate.status <> 'REVIEWED'
                  OR candidate.decision <> 'ACCEPT_NOT_DUPLICATE'
              )
       ) THEN
        RAISE EXCEPTION
            'ELIGIBLE source requires every overlap to be accepted as distinct'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.eligibility_status = 'EXCLUDED'
       AND OLD.eligibility_status = 'NEAR_REVIEW'
       AND NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_overlap_candidates candidate
            WHERE candidate.source_item_id = NEW.id
              AND candidate.golden_dataset_id = NEW.golden_dataset_id
              AND candidate.status = 'REVIEWED'
              AND candidate.decision = 'EXCLUDE_DUPLICATE'
       ) THEN
        RAISE EXCEPTION
            'Overlap exclusion requires an exact curator review decision'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON TABLE public.push_quality_golden_native_source_candidates FROM PUBLIC;
REVOKE ALL ON FUNCTION
    public.validate_push_quality_golden_native_source_candidate_v871(),
    public.guard_push_quality_golden_native_source_candidate_v871()
    FROM PUBLIC;

DO $$
DECLARE role_name TEXT;
BEGIN
    FOR role_name IN
        SELECT rolname
          FROM pg_roles
         WHERE rolname IN ('qa_runtime', 'qa_readonly', 'qa_read_only')
    LOOP
        EXECUTE format(
            'REVOKE ALL ON TABLE public.push_quality_golden_native_source_candidates FROM %I',
            role_name
        );
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE
            ON TABLE public.push_quality_golden_native_source_candidates
            TO qa_runtime;
    END IF;
END;
$$;

COMMENT ON TABLE public.push_quality_golden_native_source_candidates IS
    'Database-staged oracle-free Golden source metadata. Native Java promotion verifies PostgreSQL payload, lineage, source-intent and overlap hashes before creating the immutable source item.';
COMMENT ON COLUMN public.push_quality_golden_native_source_candidates.prepared_wave_id IS
    'Deterministic intended native wave identity. It is recorded before wave insertion so a crash cannot create a second source item; the wave itself is created by the normal annotation lifecycle.';
