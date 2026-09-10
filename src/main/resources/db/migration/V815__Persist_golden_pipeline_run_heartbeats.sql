-- Durable, fenced progress for one autonomous Golden lifecycle.  The payload
-- deliberately contains counters and reason codes only: dataset contents,
-- prompts, responses and credentials never belong in progress events.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE SEQUENCE push_quality_golden_pipeline_fence_generation;

CREATE TABLE push_quality_golden_pipeline_runs (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL,
    configuration_fingerprint CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    stage VARCHAR(24) NOT NULL,
    stage_rank SMALLINT NOT NULL,
    status VARCHAR(40) NOT NULL,
    stage_completed INTEGER NOT NULL,
    stage_required INTEGER NOT NULL,
    source_item_count INTEGER NOT NULL DEFAULT 0,
    packet_count INTEGER NOT NULL DEFAULT 0,
    current_evaluator_code VARCHAR(120),
    failure_code VARCHAR(160),
    worker_id VARCHAR(128) NOT NULL,
    fencing_token UUID NOT NULL,
    fence_generation BIGINT NOT NULL,
    lease_until TIMESTAMPTZ NOT NULL,
    heartbeat_at TIMESTAMPTZ NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1,
    started_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    UNIQUE (project_id, idempotency_key_hash),
    UNIQUE (id, project_id),
    FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_quality_golden_pipeline_hashes_v815 CHECK (
        configuration_fingerprint ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_stage_v815 CHECK (
        (stage, stage_rank) IN (
            ('REGISTRY', 0), ('AUTHORITY', 1), ('REFERENCES', 2),
            ('SOURCE', 3), ('IMPORT', 4), ('CORPUS', 5),
            ('ANNOTATION', 6), ('READINESS', 7), ('MATERIALIZE', 8),
            ('CONTROL', 9), ('DECISION', 10), ('MANIFEST', 11),
            ('COMPLETE', 12)
        )
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_status_v815 CHECK (
        status IN (
            'RUNNING', 'COMPLETED', 'COMPLETED_WITH_REJECTIONS',
            'FAILED', 'CANCELLED'
        )
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_counts_v815 CHECK (
        stage_completed >= 0 AND stage_required >= 0
        AND stage_completed <= stage_required
        AND source_item_count >= 0 AND packet_count >= 0
        AND revision >= 1 AND fence_generation >= 1
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_terminal_v815 CHECK (
        (status = 'RUNNING' AND completed_at IS NULL)
        OR (status <> 'RUNNING' AND completed_at IS NOT NULL)
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_time_v815 CHECK (
        heartbeat_at >= started_at
        AND updated_at >= heartbeat_at
        AND lease_until > heartbeat_at
        AND (completed_at IS NULL OR completed_at >= started_at)
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_text_v815 CHECK (
        btrim(worker_id) <> ''
        AND (current_evaluator_code IS NULL
             OR current_evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$')
        AND (failure_code IS NULL
             OR failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$')
    )
);

CREATE UNIQUE INDEX ux_push_quality_golden_pipeline_active_v815
    ON push_quality_golden_pipeline_runs(project_id, program_id)
    WHERE status = 'RUNNING';

CREATE INDEX ix_push_quality_golden_pipeline_history_v815
    ON push_quality_golden_pipeline_runs(
        project_id, program_id, started_at DESC, id
    );

CREATE TABLE push_quality_golden_pipeline_run_datasets (
    run_id UUID NOT NULL,
    project_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    stage VARCHAR(24) NOT NULL,
    stage_rank SMALLINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    completed_count INTEGER NOT NULL,
    required_count INTEGER NOT NULL,
    failure_code VARCHAR(160),
    revision BIGINT NOT NULL DEFAULT 1,
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (run_id, golden_dataset_id),
    FOREIGN KEY (run_id, project_id)
        REFERENCES push_quality_golden_pipeline_runs(id, project_id)
        ON DELETE RESTRICT,
    FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT chk_push_quality_golden_pipeline_dataset_stage_v815 CHECK (
        (stage, stage_rank) IN (
            ('REGISTRY', 0), ('AUTHORITY', 1), ('REFERENCES', 2),
            ('SOURCE', 3), ('IMPORT', 4), ('CORPUS', 5),
            ('ANNOTATION', 6), ('READINESS', 7), ('MATERIALIZE', 8),
            ('CONTROL', 9), ('DECISION', 10), ('MANIFEST', 11),
            ('COMPLETE', 12)
        )
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_dataset_status_v815 CHECK (
        status IN ('PENDING', 'RUNNING', 'COMPLETED', 'BLOCKED', 'FAILED')
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_dataset_counts_v815 CHECK (
        completed_count >= 0 AND required_count >= 0
        AND completed_count <= required_count AND revision >= 1
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_dataset_text_v815 CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND (failure_code IS NULL
             OR failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$')
    )
);

CREATE INDEX ix_push_quality_golden_pipeline_dataset_lookup_v815
    ON push_quality_golden_pipeline_run_datasets(
        project_id, golden_dataset_id, updated_at DESC
    );

CREATE TABLE push_quality_golden_pipeline_run_events (
    run_id UUID NOT NULL,
    project_id UUID NOT NULL,
    event_sequence BIGINT NOT NULL,
    stage VARCHAR(24) NOT NULL,
    status VARCHAR(40) NOT NULL,
    stage_completed INTEGER NOT NULL,
    stage_required INTEGER NOT NULL,
    source_item_count INTEGER NOT NULL,
    packet_count INTEGER NOT NULL,
    current_evaluator_code VARCHAR(120),
    failure_code VARCHAR(160),
    worker_id VARCHAR(128) NOT NULL,
    fence_generation BIGINT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (run_id, event_sequence),
    FOREIGN KEY (run_id, project_id)
        REFERENCES push_quality_golden_pipeline_runs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_quality_golden_pipeline_event_stage_v815 CHECK (
        stage IN (
            'REGISTRY', 'AUTHORITY', 'REFERENCES', 'SOURCE', 'IMPORT',
            'CORPUS', 'ANNOTATION', 'READINESS', 'MATERIALIZE',
            'CONTROL', 'DECISION', 'MANIFEST', 'COMPLETE'
        )
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_event_status_v815 CHECK (
        status IN (
            'RUNNING', 'COMPLETED', 'COMPLETED_WITH_REJECTIONS',
            'FAILED', 'CANCELLED'
        )
    ),
    CONSTRAINT chk_push_quality_golden_pipeline_event_values_v815 CHECK (
        event_sequence >= 1 AND stage_completed >= 0
        AND stage_required >= 0 AND stage_completed <= stage_required
        AND source_item_count >= 0 AND packet_count >= 0
        AND fence_generation >= 1 AND btrim(worker_id) <> ''
        AND (current_evaluator_code IS NULL
             OR current_evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$')
        AND (failure_code IS NULL
             OR failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$')
    )
);

CREATE INDEX ix_push_quality_golden_pipeline_events_v815
    ON push_quality_golden_pipeline_run_events(
        project_id, occurred_at DESC, run_id, event_sequence DESC
    );

CREATE FUNCTION guard_push_quality_golden_pipeline_run_v815()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Golden pipeline run is durable' USING ERRCODE='23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.configuration_fingerprint IS DISTINCT FROM OLD.configuration_fingerprint
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.started_at IS DISTINCT FROM OLD.started_at
       OR NEW.revision <> OLD.revision + 1
       OR NEW.stage_rank < OLD.stage_rank
       OR (NEW.stage_rank = OLD.stage_rank
           AND NEW.stage_completed < OLD.stage_completed)
       OR (NEW.stage_rank = OLD.stage_rank
           AND NEW.stage_required < OLD.stage_required)
       OR NEW.source_item_count < OLD.source_item_count
       OR NEW.packet_count < OLD.packet_count
       OR NEW.fence_generation < OLD.fence_generation
       OR NEW.lease_until < OLD.lease_until
       OR (NEW.fence_generation = OLD.fence_generation
           AND (NEW.worker_id IS DISTINCT FROM OLD.worker_id
                OR NEW.fencing_token IS DISTINCT FROM OLD.fencing_token))
       OR (NEW.fence_generation > OLD.fence_generation
           AND (OLD.lease_until > NEW.heartbeat_at
                OR NEW.fencing_token = OLD.fencing_token))
       OR OLD.status <> 'RUNNING'
       OR (OLD.status = 'RUNNING' AND NEW.status NOT IN (
            'RUNNING', 'COMPLETED', 'COMPLETED_WITH_REJECTIONS',
            'FAILED', 'CANCELLED'
       ))
       OR NEW.heartbeat_at < OLD.heartbeat_at
       OR NEW.updated_at < OLD.updated_at THEN
        RAISE EXCEPTION 'Golden pipeline run update is stale or non-monotonic'
            USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_pipeline_run_guard_v815
BEFORE UPDATE OR DELETE ON push_quality_golden_pipeline_runs
FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_pipeline_run_v815();

CREATE FUNCTION guard_push_quality_golden_pipeline_dataset_v815()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Golden pipeline dataset progress is durable'
            USING ERRCODE='23514';
    END IF;
    IF NEW.run_id IS DISTINCT FROM OLD.run_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.revision <> OLD.revision + 1
       OR NEW.stage_rank < OLD.stage_rank
       OR (NEW.stage_rank = OLD.stage_rank
           AND NEW.completed_count < OLD.completed_count)
       OR (NEW.stage_rank = OLD.stage_rank
           AND NEW.required_count < OLD.required_count)
       OR (NEW.stage_rank = OLD.stage_rank
           AND OLD.status = 'RUNNING' AND NEW.status = 'PENDING')
       OR (NEW.stage_rank = OLD.stage_rank
           AND OLD.status IN ('COMPLETED', 'BLOCKED', 'FAILED')
           AND NEW.status IS DISTINCT FROM OLD.status)
       OR NEW.updated_at < OLD.updated_at THEN
        RAISE EXCEPTION 'Golden pipeline dataset progress is non-monotonic'
            USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_pipeline_dataset_guard_v815
BEFORE UPDATE OR DELETE ON push_quality_golden_pipeline_run_datasets
FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_pipeline_dataset_v815();

CREATE FUNCTION validate_push_quality_golden_pipeline_event_v815()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_pipeline_runs run
         WHERE run.id = NEW.run_id
           AND run.project_id = NEW.project_id
           AND run.revision = NEW.event_sequence
           AND run.stage = NEW.stage
           AND run.status = NEW.status
           AND run.stage_completed = NEW.stage_completed
           AND run.stage_required = NEW.stage_required
           AND run.source_item_count = NEW.source_item_count
           AND run.packet_count = NEW.packet_count
           AND run.current_evaluator_code IS NOT DISTINCT FROM
               NEW.current_evaluator_code
           AND run.failure_code IS NOT DISTINCT FROM NEW.failure_code
           AND run.worker_id = NEW.worker_id
           AND run.fence_generation = NEW.fence_generation
           AND run.updated_at = NEW.occurred_at
    ) THEN
        RAISE EXCEPTION 'Golden pipeline event does not match run revision'
            USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_pipeline_event_insert_v815
BEFORE INSERT ON push_quality_golden_pipeline_run_events
FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_pipeline_event_v815();

CREATE FUNCTION guard_push_quality_golden_pipeline_event_v815()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Golden pipeline progress event is immutable'
        USING ERRCODE='23514';
END;
$$;

CREATE TRIGGER trg_push_quality_golden_pipeline_event_guard_v815
BEFORE UPDATE OR DELETE ON push_quality_golden_pipeline_run_events
FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_pipeline_event_v815();

REVOKE ALL ON TABLE push_quality_golden_pipeline_runs FROM PUBLIC;
REVOKE ALL ON TABLE push_quality_golden_pipeline_run_datasets FROM PUBLIC;
REVOKE ALL ON TABLE push_quality_golden_pipeline_run_events FROM PUBLIC;

DO $push_quality_golden_pipeline_acl_v815$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        -- Earlier installations may carry broad schema default privileges while
        -- the supported modular upgrade path does not. Normalize both paths
        -- before granting the exact runtime surface: runs and per-dataset
        -- checkpoints are mutable, events remain append-only, and none of the
        -- durable evidence tables is deletable by the application role.
        REVOKE ALL ON TABLE push_quality_golden_pipeline_runs
            FROM qa_runtime;
        REVOKE ALL ON TABLE push_quality_golden_pipeline_run_datasets
            FROM qa_runtime;
        REVOKE ALL ON TABLE push_quality_golden_pipeline_run_events
            FROM qa_runtime;
        REVOKE ALL ON SEQUENCE push_quality_golden_pipeline_fence_generation
            FROM qa_runtime;
        GRANT SELECT, INSERT, UPDATE
            ON TABLE push_quality_golden_pipeline_runs TO qa_runtime;
        GRANT SELECT, INSERT, UPDATE
            ON TABLE push_quality_golden_pipeline_run_datasets TO qa_runtime;
        GRANT SELECT, INSERT
            ON TABLE push_quality_golden_pipeline_run_events TO qa_runtime;
        GRANT USAGE, SELECT
            ON SEQUENCE push_quality_golden_pipeline_fence_generation
            TO qa_runtime;
    END IF;
END;
$push_quality_golden_pipeline_acl_v815$;

COMMENT ON TABLE push_quality_golden_pipeline_runs IS
    'Durable fenced lifecycle progress shown inside the unified dataset UI.';
COMMENT ON TABLE push_quality_golden_pipeline_run_events IS
    'Append-only progress evidence without prompts, model responses or row contents.';
