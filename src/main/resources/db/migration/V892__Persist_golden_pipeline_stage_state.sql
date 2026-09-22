-- Durable, content-free state for the native per-evaluator Golden lifecycle.
-- Payloads remain in the canonical dataset-artifact tables; this migration
-- records only IDs, hashes, ownership and state transitions.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE public.push_quality_golden_pipeline_import_bindings (
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    import_id UUID NOT NULL,
    artifact_sha256 CHAR(64) NOT NULL,
    import_manifest_hash CHAR(64) NOT NULL,
    row_count INTEGER NOT NULL,
    binding_sha256 CHAR(64) NOT NULL,
    bound_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (run_id, golden_dataset_id, import_id),
    FOREIGN KEY (run_id, golden_dataset_id)
        REFERENCES public.push_quality_golden_pipeline_run_datasets(run_id, golden_dataset_id)
        ON DELETE RESTRICT,
    FOREIGN KEY (import_id, golden_dataset_id, project_id, evaluator_code)
        REFERENCES public.push_quality_golden_dataset_imports(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_pipeline_import_binding_v892 CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND artifact_sha256 ~ '^[0-9a-f]{64}$'
        AND import_manifest_hash ~ '^[0-9a-f]{64}$'
        AND binding_sha256 ~ '^[0-9a-f]{64}$'
        AND row_count > 0
    )
);

CREATE TABLE public.push_quality_golden_pipeline_source_bindings (
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    import_id UUID NOT NULL,
    source_item_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    normalized_sha256 CHAR(64) NOT NULL,
    semantic_fingerprint CHAR(64) NOT NULL,
    template_family_fingerprint CHAR(64) NOT NULL,
    binding_sha256 CHAR(64) NOT NULL,
    bound_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (run_id, golden_dataset_id, source_item_id),
    UNIQUE (run_id, golden_dataset_id, import_id, ordinal),
    FOREIGN KEY (run_id, golden_dataset_id, import_id)
        REFERENCES public.push_quality_golden_pipeline_import_bindings(
            run_id, golden_dataset_id, import_id
        ) ON DELETE RESTRICT,
    FOREIGN KEY (source_item_id, golden_dataset_id, project_id, evaluator_code)
        REFERENCES public.push_quality_golden_dataset_source_items(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_pipeline_source_binding_v892 CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND ordinal > 0
        AND content_sha256 ~ '^[0-9a-f]{64}$'
        AND normalized_sha256 ~ '^[0-9a-f]{64}$'
        AND semantic_fingerprint ~ '^[0-9a-f]{64}$'
        AND template_family_fingerprint ~ '^[0-9a-f]{64}$'
        AND binding_sha256 ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE public.push_quality_golden_pipeline_stage_attempts (
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    stage VARCHAR(24) NOT NULL,
    stage_rank SMALLINT NOT NULL,
    attempt INTEGER NOT NULL,
    state VARCHAR(16) NOT NULL,
    logical_operation_sha256 CHAR(64) NOT NULL,
    input_sha256 CHAR(64) NOT NULL,
    output_sha256 CHAR(64),
    failure_code VARCHAR(160),
    worker_id VARCHAR(128),
    fencing_token UUID,
    fence_generation BIGINT,
    lease_until TIMESTAMPTZ,
    heartbeat_at TIMESTAMPTZ,
    revision BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    completed_at TIMESTAMPTZ,
    PRIMARY KEY (run_id, golden_dataset_id, stage, attempt),
    UNIQUE (run_id, golden_dataset_id, stage, attempt, project_id),
    FOREIGN KEY (run_id, golden_dataset_id)
        REFERENCES public.push_quality_golden_pipeline_run_datasets(run_id, golden_dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_pipeline_stage_attempt_stage_v892 CHECK (
        (stage, stage_rank) IN (
            ('SOURCE', 3), ('IMPORT', 4), ('ANNOTATION', 6),
            ('ADJUDICATION', 6), ('READINESS', 7), ('MATERIALIZE', 8),
            ('CONTROL', 9), ('DECISION', 10), ('MANIFEST', 11)
        )
    ),
    CONSTRAINT ck_push_quality_golden_pipeline_stage_attempt_values_v892 CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND attempt BETWEEN 1 AND 5
        AND state IN ('PENDING', 'IN_FLIGHT', 'SUCCEEDED', 'FAILED', 'UNKNOWN')
        AND logical_operation_sha256 ~ '^[0-9a-f]{64}$'
        AND input_sha256 ~ '^[0-9a-f]{64}$'
        AND (output_sha256 IS NULL OR output_sha256 ~ '^[0-9a-f]{64}$')
        AND (failure_code IS NULL OR failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$')
        AND revision > 0
        AND updated_at >= created_at
        AND (
            (state = 'PENDING'
                AND output_sha256 IS NULL AND failure_code IS NULL
                AND worker_id IS NULL AND fencing_token IS NULL
                AND fence_generation IS NULL AND lease_until IS NULL
                AND heartbeat_at IS NULL AND completed_at IS NULL)
            OR (state = 'IN_FLIGHT'
                AND output_sha256 IS NULL AND failure_code IS NULL
                AND worker_id IS NOT NULL AND btrim(worker_id) <> ''
                AND fencing_token IS NOT NULL AND fence_generation IS NOT NULL
                AND fence_generation > 0 AND lease_until IS NOT NULL
                AND heartbeat_at IS NOT NULL AND lease_until > heartbeat_at
                AND completed_at IS NULL)
            OR (state = 'SUCCEEDED'
                AND output_sha256 IS NOT NULL AND failure_code IS NULL
                AND worker_id IS NOT NULL AND btrim(worker_id) <> ''
                AND fencing_token IS NOT NULL AND fence_generation IS NOT NULL
                AND fence_generation > 0 AND lease_until IS NOT NULL
                AND heartbeat_at IS NOT NULL AND completed_at IS NOT NULL)
            OR (state IN ('FAILED', 'UNKNOWN')
                AND failure_code IS NOT NULL
                AND worker_id IS NOT NULL AND btrim(worker_id) <> ''
                AND fencing_token IS NOT NULL AND fence_generation IS NOT NULL
                AND fence_generation > 0 AND lease_until IS NOT NULL
                AND heartbeat_at IS NOT NULL AND completed_at IS NOT NULL)
        )
    )
);

CREATE UNIQUE INDEX ux_push_quality_golden_pipeline_stage_attempt_active_v892
    ON public.push_quality_golden_pipeline_stage_attempts(
        run_id, golden_dataset_id, stage
    ) WHERE state IN ('PENDING', 'IN_FLIGHT');
CREATE INDEX ix_push_quality_golden_pipeline_stage_attempt_resume_v892
    ON public.push_quality_golden_pipeline_stage_attempts(
        project_id, state, lease_until, run_id, golden_dataset_id, stage_rank, attempt
    );
CREATE INDEX ix_push_quality_golden_pipeline_stage_attempt_logical_v892
    ON public.push_quality_golden_pipeline_stage_attempts(
        project_id, run_id, golden_dataset_id, stage, logical_operation_sha256, attempt DESC
    );

CREATE TABLE public.push_quality_golden_pipeline_stage_events (
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    event_sequence BIGINT NOT NULL,
    stage VARCHAR(24) NOT NULL,
    attempt INTEGER NOT NULL,
    attempt_revision BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL,
    logical_operation_sha256 CHAR(64) NOT NULL,
    input_sha256 CHAR(64) NOT NULL,
    output_sha256 CHAR(64),
    failure_code VARCHAR(160),
    worker_id VARCHAR(128),
    fence_generation BIGINT,
    occurred_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (run_id, golden_dataset_id, event_sequence),
    FOREIGN KEY (run_id, golden_dataset_id, stage, attempt, project_id)
        REFERENCES public.push_quality_golden_pipeline_stage_attempts(
            run_id, golden_dataset_id, stage, attempt, project_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_pipeline_stage_event_values_v892 CHECK (
        event_sequence > 0
        AND stage IN ('SOURCE', 'IMPORT', 'ANNOTATION', 'ADJUDICATION',
            'READINESS', 'MATERIALIZE', 'CONTROL', 'DECISION', 'MANIFEST')
        AND attempt BETWEEN 1 AND 5
        AND attempt_revision > 0
        AND state IN ('PENDING', 'IN_FLIGHT', 'SUCCEEDED', 'FAILED', 'UNKNOWN')
        AND logical_operation_sha256 ~ '^[0-9a-f]{64}$'
        AND input_sha256 ~ '^[0-9a-f]{64}$'
        AND (output_sha256 IS NULL OR output_sha256 ~ '^[0-9a-f]{64}$')
        AND (failure_code IS NULL OR failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$')
        AND (worker_id IS NULL OR btrim(worker_id) <> '')
        AND (fence_generation IS NULL OR fence_generation > 0)
    )
);

CREATE INDEX ix_push_quality_golden_pipeline_stage_events_history_v892
    ON public.push_quality_golden_pipeline_stage_events(
        project_id, occurred_at DESC, run_id, golden_dataset_id, event_sequence DESC
    );

CREATE OR REPLACE FUNCTION public.guard_push_quality_golden_pipeline_import_binding_v892()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_IMPORT_BINDING_IMMUTABLE' USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_dataset_imports imported
         WHERE imported.id = NEW.import_id
           AND imported.golden_dataset_id = NEW.golden_dataset_id
           AND imported.project_id = NEW.project_id
           AND imported.evaluator_code = NEW.evaluator_code
           AND imported.artifact_sha256 = NEW.artifact_sha256
           AND imported.import_manifest_hash = NEW.import_manifest_hash
           AND imported.row_count = NEW.row_count
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_IMPORT_BINDING_SCOPE_INVALID' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.guard_push_quality_golden_pipeline_source_binding_v892()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_SOURCE_BINDING_IMMUTABLE' USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_dataset_source_items source
         WHERE source.id = NEW.source_item_id
           AND source.import_id = NEW.import_id
           AND source.golden_dataset_id = NEW.golden_dataset_id
           AND source.project_id = NEW.project_id
           AND source.evaluator_code = NEW.evaluator_code
           AND source.ordinal = NEW.ordinal
           AND source.content_sha256 = NEW.content_sha256
           AND source.normalized_sha256 = NEW.normalized_sha256
           AND source.semantic_fingerprint = NEW.semantic_fingerprint
           AND source.template_family_fingerprint = NEW.template_family_fingerprint
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_SOURCE_BINDING_SCOPE_INVALID' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_pipeline_import_binding_v892
BEFORE INSERT OR UPDATE OR DELETE ON public.push_quality_golden_pipeline_import_bindings
FOR EACH ROW EXECUTE FUNCTION public.guard_push_quality_golden_pipeline_import_binding_v892();
CREATE TRIGGER trg_push_quality_golden_pipeline_source_binding_v892
BEFORE INSERT OR UPDATE OR DELETE ON public.push_quality_golden_pipeline_source_bindings
FOR EACH ROW EXECUTE FUNCTION public.guard_push_quality_golden_pipeline_source_binding_v892();

CREATE OR REPLACE FUNCTION public.guard_push_quality_golden_pipeline_stage_attempt_v892()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    previous_stage VARCHAR(24);
    source_binding_snapshot RECORD;
    recovered_expired_owner BOOLEAN := FALSE;
    reclaimed_expired_owner BOOLEAN := FALSE;
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_IMMUTABLE' USING ERRCODE = '23514';
    END IF;

    IF TG_OP = 'INSERT' THEN
        IF NOT EXISTS (
            SELECT 1
              FROM public.push_quality_golden_pipeline_run_datasets dataset
              JOIN public.push_quality_golden_pipeline_runs run
                ON run.id = dataset.run_id AND run.project_id = dataset.project_id
             WHERE dataset.run_id = NEW.run_id
               AND dataset.golden_dataset_id = NEW.golden_dataset_id
               AND dataset.project_id = NEW.project_id
               AND dataset.evaluator_code = NEW.evaluator_code
               AND run.status = 'RUNNING'
        ) THEN
            RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_SCOPE_INVALID' USING ERRCODE = '23514';
        END IF;
        IF NEW.state <> 'PENDING' OR NEW.revision <> 1 THEN
            RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_INITIAL_STATE_INVALID' USING ERRCODE = '23514';
        END IF;
        IF NEW.attempt > 1 THEN
            IF NOT EXISTS (
                SELECT 1
                  FROM public.push_quality_golden_pipeline_stage_attempts prior
                 WHERE prior.run_id = NEW.run_id
                   AND prior.golden_dataset_id = NEW.golden_dataset_id
                   AND prior.stage = NEW.stage
                   AND prior.attempt = NEW.attempt - 1
                   AND prior.state = 'FAILED'
                   AND prior.logical_operation_sha256 = NEW.logical_operation_sha256
                   AND prior.input_sha256 = NEW.input_sha256
            ) OR EXISTS (
                SELECT 1
                  FROM public.push_quality_golden_pipeline_stage_attempts unknown
                 WHERE unknown.run_id = NEW.run_id
                   AND unknown.golden_dataset_id = NEW.golden_dataset_id
                   AND unknown.stage = NEW.stage
                   AND unknown.state = 'UNKNOWN'
            ) THEN
                RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_RETRY_NOT_PERMITTED' USING ERRCODE = '23514';
            END IF;
        ELSE
            previous_stage := CASE NEW.stage
                WHEN 'SOURCE' THEN NULL
                WHEN 'IMPORT' THEN 'SOURCE'
                WHEN 'ANNOTATION' THEN 'IMPORT'
                WHEN 'ADJUDICATION' THEN 'ANNOTATION'
                WHEN 'READINESS' THEN 'ADJUDICATION'
                WHEN 'MATERIALIZE' THEN 'READINESS'
                WHEN 'CONTROL' THEN 'MATERIALIZE'
                WHEN 'DECISION' THEN 'CONTROL'
                WHEN 'MANIFEST' THEN 'DECISION'
            END;
            IF previous_stage IS NOT NULL AND NOT EXISTS (
                SELECT 1
                  FROM public.push_quality_golden_pipeline_stage_attempts prior
                 WHERE prior.run_id = NEW.run_id
                   AND prior.golden_dataset_id = NEW.golden_dataset_id
                   AND prior.stage = previous_stage
                   AND prior.state = 'SUCCEEDED'
            ) THEN
                RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_PREDECESSOR_NOT_SUCCEEDED' USING ERRCODE = '23514';
            END IF;
        END IF;
        IF NEW.stage = 'SOURCE' THEN
            PERFORM 1
              FROM public.push_quality_golden_pipeline_import_bindings binding
             WHERE binding.run_id = NEW.run_id
               AND binding.golden_dataset_id = NEW.golden_dataset_id;
            IF NOT FOUND THEN
                RAISE EXCEPTION 'GOLDEN_PIPELINE_SOURCE_BINDING_INCOMPLETE' USING ERRCODE = '23514';
            END IF;
            FOR source_binding_snapshot IN
                SELECT binding.row_count AS expected_source_count,
                       count(source.source_item_id) AS bound_source_count
              FROM public.push_quality_golden_pipeline_import_bindings binding
              LEFT JOIN public.push_quality_golden_pipeline_source_bindings source
                ON source.run_id = binding.run_id
               AND source.golden_dataset_id = binding.golden_dataset_id
               AND source.import_id = binding.import_id
             WHERE binding.run_id = NEW.run_id
               AND binding.golden_dataset_id = NEW.golden_dataset_id
             GROUP BY binding.run_id, binding.golden_dataset_id, binding.import_id, binding.row_count
            LOOP
                IF source_binding_snapshot.bound_source_count::BIGINT
                    <> source_binding_snapshot.expected_source_count::BIGINT THEN
                    RAISE EXCEPTION 'GOLDEN_PIPELINE_SOURCE_BINDING_INCOMPLETE' USING ERRCODE = '23514';
                END IF;
            END LOOP;
        END IF;
        RETURN NEW;
    END IF;

    IF NEW.run_id IS DISTINCT FROM OLD.run_id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.stage IS DISTINCT FROM OLD.stage
       OR NEW.stage_rank IS DISTINCT FROM OLD.stage_rank
       OR NEW.attempt IS DISTINCT FROM OLD.attempt
       OR NEW.logical_operation_sha256 IS DISTINCT FROM OLD.logical_operation_sha256
       OR NEW.input_sha256 IS DISTINCT FROM OLD.input_sha256
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.revision <> OLD.revision + 1
       OR NEW.updated_at < OLD.updated_at THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_MUTATION_INVALID' USING ERRCODE = '23514';
    END IF;
    IF NOT (
        (OLD.state = 'PENDING' AND NEW.state = 'IN_FLIGHT')
        OR (OLD.state = 'IN_FLIGHT' AND NEW.state IN ('IN_FLIGHT', 'SUCCEEDED', 'FAILED', 'UNKNOWN'))
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_TRANSITION_INVALID' USING ERRCODE = '23514';
    END IF;
    recovered_expired_owner := OLD.state = 'IN_FLIGHT'
        AND NEW.state = 'UNKNOWN'
        AND OLD.lease_until <= clock_timestamp()
        AND NEW.fence_generation > OLD.fence_generation
        AND NEW.heartbeat_at >= OLD.heartbeat_at;
    reclaimed_expired_owner := OLD.state = 'IN_FLIGHT'
        AND NEW.state = 'IN_FLIGHT'
        AND OLD.lease_until <= clock_timestamp()
        AND NEW.fence_generation > OLD.fence_generation
        AND NEW.heartbeat_at >= OLD.heartbeat_at;
    IF OLD.state = 'IN_FLIGHT' AND NOT recovered_expired_owner
       AND NOT reclaimed_expired_owner AND (
        NEW.worker_id IS DISTINCT FROM OLD.worker_id
        OR NEW.fencing_token IS DISTINCT FROM OLD.fencing_token
        OR NEW.fence_generation IS DISTINCT FROM OLD.fence_generation
        OR NEW.lease_until < OLD.lease_until
        OR NEW.heartbeat_at < OLD.heartbeat_at
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_FENCE_MUTATION_INVALID' USING ERRCODE = '23514';
    END IF;
    IF NEW.state IN ('IN_FLIGHT', 'SUCCEEDED', 'FAILED', 'UNKNOWN') AND NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_pipeline_runs run
         WHERE run.id = NEW.run_id
           AND run.project_id = NEW.project_id
           AND run.status = 'RUNNING'
           AND run.worker_id = NEW.worker_id
           AND run.fencing_token = NEW.fencing_token
           AND run.fence_generation = NEW.fence_generation
           AND run.lease_until > clock_timestamp()
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_OWNER_FENCED' USING ERRCODE = '23514';
    END IF;
    IF NEW.state = 'SUCCEEDED' AND NEW.stage = 'IMPORT' THEN
        FOR source_binding_snapshot IN
            SELECT binding.row_count AS expected_source_count,
                   count(source.source_item_id) AS bound_source_count
              FROM public.push_quality_golden_pipeline_import_bindings binding
              LEFT JOIN public.push_quality_golden_pipeline_source_bindings source
                ON source.run_id = binding.run_id
               AND source.golden_dataset_id = binding.golden_dataset_id
               AND source.import_id = binding.import_id
             WHERE binding.run_id = NEW.run_id
               AND binding.golden_dataset_id = NEW.golden_dataset_id
             GROUP BY binding.run_id, binding.golden_dataset_id, binding.import_id, binding.row_count
        LOOP
            IF source_binding_snapshot.bound_source_count::BIGINT
                <> source_binding_snapshot.expected_source_count::BIGINT THEN
                RAISE EXCEPTION 'GOLDEN_PIPELINE_IMPORT_BINDING_INCOMPLETE' USING ERRCODE = '23514';
            END IF;
        END LOOP;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_pipeline_stage_attempt_v892
BEFORE INSERT OR UPDATE OR DELETE ON public.push_quality_golden_pipeline_stage_attempts
FOR EACH ROW EXECUTE FUNCTION public.guard_push_quality_golden_pipeline_stage_attempt_v892();

CREATE OR REPLACE FUNCTION public.guard_push_quality_golden_pipeline_stage_event_v892()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_sequence BIGINT;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_EVENT_IMMUTABLE' USING ERRCODE = '23514';
    END IF;
    -- Serialise append-only event numbering per run/dataset.  The table never
    -- stores payloads, so this lock only protects the durable revision stream.
    PERFORM pg_advisory_xact_lock(hashtextextended(
        NEW.run_id::TEXT || ':' || NEW.golden_dataset_id::TEXT, 892
    ));
    SELECT coalesce(max(event_sequence), 0) + 1 INTO expected_sequence
      FROM public.push_quality_golden_pipeline_stage_events
     WHERE run_id = NEW.run_id
       AND golden_dataset_id = NEW.golden_dataset_id;
    IF NEW.event_sequence <> expected_sequence OR NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_pipeline_stage_attempts attempt
         WHERE attempt.run_id = NEW.run_id
           AND attempt.golden_dataset_id = NEW.golden_dataset_id
           AND attempt.project_id = NEW.project_id
           AND attempt.stage = NEW.stage
           AND attempt.attempt = NEW.attempt
           AND attempt.revision = NEW.attempt_revision
           AND attempt.state = NEW.state
           AND attempt.logical_operation_sha256 = NEW.logical_operation_sha256
           AND attempt.input_sha256 = NEW.input_sha256
           AND attempt.output_sha256 IS NOT DISTINCT FROM NEW.output_sha256
           AND attempt.failure_code IS NOT DISTINCT FROM NEW.failure_code
           AND attempt.worker_id IS NOT DISTINCT FROM NEW.worker_id
           AND attempt.fence_generation IS NOT DISTINCT FROM NEW.fence_generation
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_EVENT_MISMATCH' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_pipeline_stage_event_v892
BEFORE INSERT OR UPDATE OR DELETE ON public.push_quality_golden_pipeline_stage_events
FOR EACH ROW EXECUTE FUNCTION public.guard_push_quality_golden_pipeline_stage_event_v892();

REVOKE ALL ON TABLE
    public.push_quality_golden_pipeline_import_bindings,
    public.push_quality_golden_pipeline_source_bindings,
    public.push_quality_golden_pipeline_stage_attempts,
    public.push_quality_golden_pipeline_stage_events
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    public.guard_push_quality_golden_pipeline_import_binding_v892(),
    public.guard_push_quality_golden_pipeline_source_binding_v892(),
    public.guard_push_quality_golden_pipeline_stage_attempt_v892(),
    public.guard_push_quality_golden_pipeline_stage_event_v892()
    FROM PUBLIC;

DO $$
DECLARE role_name TEXT;
BEGIN
    FOR role_name IN
        SELECT rolname FROM pg_roles
         WHERE rolname IN ('qa_runtime', 'qa_readonly', 'qa_read_only')
    LOOP
        EXECUTE format(
            'REVOKE ALL ON TABLE public.push_quality_golden_pipeline_import_bindings, public.push_quality_golden_pipeline_source_bindings, public.push_quality_golden_pipeline_stage_attempts, public.push_quality_golden_pipeline_stage_events FROM %I',
            role_name
        );
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE
            public.push_quality_golden_pipeline_import_bindings,
            public.push_quality_golden_pipeline_source_bindings
            TO qa_runtime;
        GRANT SELECT, INSERT, UPDATE ON TABLE
            public.push_quality_golden_pipeline_stage_attempts
            TO qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            public.push_quality_golden_pipeline_stage_events
            TO qa_runtime;
    END IF;
END;
$$;

COMMENT ON TABLE public.push_quality_golden_pipeline_stage_attempts IS
    'DB-only, fenced state attempts for a single Golden run/dataset stage. No request, response or test-data payload is stored here.';
COMMENT ON TABLE public.push_quality_golden_pipeline_source_bindings IS
    'Immutable run-scoped source snapshot by IDs and integrity hashes only.';
COMMENT ON TABLE public.push_quality_golden_pipeline_import_bindings IS
    'Immutable run-scoped import snapshot by IDs and integrity hashes only.';
