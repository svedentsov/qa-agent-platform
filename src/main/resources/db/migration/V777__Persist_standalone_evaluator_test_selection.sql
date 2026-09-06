-- Diagnostic workflow over existing immutable dataset revisions. No temporary
-- profile publication, oracle copy, quality-run binding, or approval authority.
CREATE TABLE push_evaluator_test_runs (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    execution_material JSONB NOT NULL,
    dependency_snapshot JSONB NOT NULL,
    dependency_fingerprint CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    execution_scope VARCHAR(24) NOT NULL DEFAULT 'EVALUATOR_VERSION',
    execution_kind VARCHAR(24) NOT NULL DEFAULT 'EVALUATOR_TEST',
    evidence_role VARCHAR(24) NOT NULL DEFAULT 'DIAGNOSTIC',
    dataset_purpose VARCHAR(24) NOT NULL,
    selection_mode VARCHAR(24) NOT NULL,
    parent_run_id UUID,
    attempt INTEGER NOT NULL,
    item_count INTEGER NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PREPARING',
    revision BIGINT NOT NULL DEFAULT 1,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    UNIQUE (id, project_id, dataset_id, dataset_revision_id),
    UNIQUE (project_id, created_by, idempotency_key_hash),
    FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id) ON DELETE RESTRICT,
    FOREIGN KEY (evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code) ON DELETE RESTRICT,
    FOREIGN KEY (parent_run_id, project_id, dataset_id, dataset_revision_id)
        REFERENCES push_evaluator_test_runs(id, project_id, dataset_id, dataset_revision_id) ON DELETE RESTRICT,
    CHECK (execution_scope = 'EVALUATOR_VERSION' AND execution_kind = 'EVALUATOR_TEST' AND evidence_role = 'DIAGNOSTIC'),
    CHECK (dataset_purpose IN ('REGRESSION', 'CALIBRATION')),
    CHECK ((selection_mode = 'SELECTED' AND parent_run_id IS NULL AND attempt = 1)
        OR (selection_mode = 'FAILED_ONLY' AND parent_run_id IS NOT NULL AND attempt > 1)),
    CHECK (item_count BETWEEN 1 AND 20 AND revision > 0 AND length(btrim(created_by)) > 0),
    CHECK (updated_at >= created_at AND (completed_at IS NULL OR completed_at BETWEEN created_at AND updated_at)),
    CHECK (dependency_fingerprint ~ '^[0-9a-f]{64}$' AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'),
    CHECK ((jsonb_typeof(execution_material) = 'object'
        AND octet_length(execution_material::text) <= 262144
        AND execution_material->>'materialVersion' = 'push-evaluator-execution-material-v1'
        AND execution_material->>'projectId' = project_id::text
        AND jsonb_array_length(execution_material->'bindings') = 1
        AND execution_material #>> '{bindings,0,evaluatorCode}' = evaluator_code
        AND execution_material #>> '{bindings,0,evaluatorVersionId}' = evaluator_version_id::text
        AND jsonb_typeof(execution_material->'promptLineage') = 'object'
        AND execution_material - ARRAY['materialVersion','projectId','bindings','promptLineage'] = '{}'::jsonb) IS TRUE),
    CHECK ((jsonb_typeof(dependency_snapshot) = 'object'
        AND octet_length(dependency_snapshot::text) <= 262144
        AND dependency_snapshot->>'snapshotVersion' = 'push-evaluator-test-dependencies-v1'
        AND dependency_snapshot->>'projectId' = project_id::text
        AND dependency_snapshot->>'evaluatorVersionId' = evaluator_version_id::text
        AND dependency_snapshot->>'fingerprint' = dependency_fingerprint
        AND dependency_snapshot->>'materialFingerprint' ~ '^[0-9a-f]{64}$'
        AND dependency_snapshot->>'mechanism' = execution_material #>> '{bindings,0,executionConfiguration,mechanism}'
        AND jsonb_typeof(dependency_snapshot->'runtimeContracts') = 'object'
        AND jsonb_typeof(dependency_snapshot->'references') = 'array'
        AND dependency_snapshot - ARRAY['snapshotVersion','projectId','evaluatorVersionId','materialFingerprint',
            'mechanism','inference','transport','capability','references','runtimeContracts','fingerprint'] = '{}'::jsonb) IS TRUE),
    CHECK ((status IN ('PREPARING','RUNNING','CANCEL_REQUESTED') AND completed_at IS NULL)
        OR (status IN ('COMPLETED','PARTIAL','FAILED','CANCELLED') AND completed_at IS NOT NULL))
);

CREATE TABLE push_evaluator_test_run_items (
    execution_item_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    project_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    item_id UUID NOT NULL,
    execution_ordinal INTEGER NOT NULL,
    frozen_ordinal INTEGER NOT NULL,
    frozen_item_revision BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'QUEUED',
    state_revision BIGINT NOT NULL DEFAULT 1,
    failure_code VARCHAR(120),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    UNIQUE (run_id, item_id),
    UNIQUE (run_id, execution_ordinal),
    UNIQUE (run_id, frozen_ordinal),
    FOREIGN KEY (run_id, project_id, dataset_id, dataset_revision_id)
        REFERENCES push_evaluator_test_runs(id, project_id, dataset_id, dataset_revision_id) ON DELETE RESTRICT,
    FOREIGN KEY (dataset_revision_id, item_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revision_items(revision_id, item_id, project_id, dataset_id) ON DELETE RESTRICT,
    CHECK (execution_ordinal BETWEEN 1 AND 20 AND frozen_ordinal > 0 AND frozen_item_revision > 0 AND state_revision > 0),
    CHECK ((status = 'QUEUED' AND started_at IS NULL AND completed_at IS NULL)
        OR (status = 'RUNNING' AND started_at IS NOT NULL AND completed_at IS NULL)
        OR (status IN ('COMPLETED','FAILED') AND started_at IS NOT NULL AND completed_at IS NOT NULL)
        OR (status = 'CANCELLED' AND started_at IS NULL AND completed_at IS NOT NULL)),
    CHECK ((status = 'FAILED' AND failure_code IS NOT NULL AND failure_code ~ '^[A-Z][A-Z0-9_]{0,119}$')
        OR (status <> 'FAILED' AND failure_code IS NULL)),
    CHECK (completed_at IS NULL OR started_at IS NULL OR completed_at >= started_at)
);

CREATE INDEX ix_push_evaluator_test_runs_active ON push_evaluator_test_runs(status, updated_at, id)
    WHERE status IN ('PREPARING','RUNNING','CANCEL_REQUESTED');
CREATE INDEX ix_push_evaluator_test_runs_project ON push_evaluator_test_runs(project_id, created_at DESC, id);

CREATE FUNCTION guard_push_evaluator_test_run() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE parent push_evaluator_test_runs;
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'PREPARING' OR NEW.revision <> 1 THEN
            RAISE EXCEPTION 'A diagnostic job starts in PREPARING' USING ERRCODE = '23514';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM push_quality_dataset_revisions revision
                JOIN push_quality_datasets dataset ON dataset.id=revision.dataset_id AND dataset.project_id=revision.project_id
                WHERE revision.id=NEW.dataset_revision_id AND revision.project_id=NEW.project_id
                    AND revision.dataset_id=NEW.dataset_id AND revision.purpose=NEW.dataset_purpose
                    AND dataset.purpose=revision.purpose AND dataset.status='ACTIVE')
            OR NOT EXISTS (SELECT 1 FROM push_evaluator_template_versions version
                WHERE version.id=NEW.evaluator_version_id AND version.evaluator_code=NEW.evaluator_code
                    AND version.version_number::text=NEW.execution_material #>> '{bindings,0,evaluatorVersion}') THEN
            RAISE EXCEPTION 'Diagnostic source or exact version is unavailable' USING ERRCODE = '23514';
        END IF;
        IF NEW.parent_run_id IS NOT NULL THEN
            SELECT * INTO parent FROM push_evaluator_test_runs WHERE id = NEW.parent_run_id;
            IF parent.id IS NULL OR parent.status NOT IN ('COMPLETED','PARTIAL','FAILED','CANCELLED')
                OR NEW.execution_material IS DISTINCT FROM parent.execution_material
                OR NEW.dependency_snapshot IS DISTINCT FROM parent.dependency_snapshot
                OR NEW.dependency_fingerprint IS DISTINCT FROM parent.dependency_fingerprint
                OR NEW.attempt <> parent.attempt + 1 THEN
                RAISE EXCEPTION 'Invalid diagnostic retry lineage' USING ERRCODE = '23514';
            END IF;
        END IF;
        RETURN NEW;
    END IF;
    IF (to_jsonb(NEW) - ARRAY['status','revision','updated_at','completed_at'])
        IS DISTINCT FROM (to_jsonb(OLD) - ARRAY['status','revision','updated_at','completed_at'])
        OR OLD.status IN ('COMPLETED','PARTIAL','FAILED','CANCELLED')
        OR NEW.revision <> OLD.revision + 1 OR NEW.updated_at < OLD.updated_at
        OR (OLD.status = 'CANCEL_REQUESTED' AND NEW.status NOT IN ('CANCEL_REQUESTED','CANCELLED'))
        OR (OLD.status = 'RUNNING' AND NEW.status = 'PREPARING') THEN
        RAISE EXCEPTION 'Diagnostic job identity and terminal state are immutable' USING ERRCODE = '23514';
    END IF;
    IF (NEW.status = 'COMPLETED' AND EXISTS (SELECT 1 FROM push_evaluator_test_run_items
            WHERE run_id=NEW.id AND status <> 'COMPLETED'))
        OR (NEW.status = 'FAILED' AND EXISTS (SELECT 1 FROM push_evaluator_test_run_items
            WHERE run_id=NEW.id AND status <> 'FAILED'))
        OR (NEW.status = 'PARTIAL' AND (EXISTS (SELECT 1 FROM push_evaluator_test_run_items
            WHERE run_id=NEW.id AND status NOT IN ('COMPLETED','FAILED'))
            OR NOT EXISTS (SELECT 1 FROM push_evaluator_test_run_items WHERE run_id=NEW.id AND status='FAILED')
            OR NOT EXISTS (SELECT 1 FROM push_evaluator_test_run_items WHERE run_id=NEW.id AND status='COMPLETED')))
        OR (NEW.status = 'CANCELLED' AND EXISTS (SELECT 1 FROM push_evaluator_test_run_items
            WHERE run_id=NEW.id AND status IN ('QUEUED','RUNNING')))
        OR (NEW.status = 'CANCEL_REQUESTED' AND (EXISTS (SELECT 1 FROM push_evaluator_test_run_items
            WHERE run_id=NEW.id AND status='QUEUED') OR NOT EXISTS (SELECT 1 FROM push_evaluator_test_run_items
            WHERE run_id=NEW.id AND status='RUNNING'))) THEN
        RAISE EXCEPTION 'Diagnostic job status must match selected item states' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_evaluator_test_run_item() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE job push_evaluator_test_runs;
BEGIN
    SELECT * INTO job FROM push_evaluator_test_runs WHERE id = NEW.run_id FOR UPDATE;
    IF TG_OP = 'INSERT' THEN
        IF job.status <> 'PREPARING' OR NEW.status <> 'QUEUED' OR NEW.state_revision <> 1
            OR NEW.execution_ordinal > job.item_count
            OR NOT EXISTS (SELECT 1 FROM push_quality_dataset_revision_items item
                WHERE item.revision_id = NEW.dataset_revision_id AND item.item_id = NEW.item_id
                    AND item.project_id = NEW.project_id AND item.dataset_id = NEW.dataset_id
                    AND item.ordinal = NEW.frozen_ordinal AND item.item_revision = NEW.frozen_item_revision)
            OR (job.parent_run_id IS NOT NULL AND NOT EXISTS (
                SELECT 1 FROM push_evaluator_test_run_items source
                    WHERE source.run_id = job.parent_run_id AND source.item_id = NEW.item_id
                        AND source.status = 'FAILED')) THEN
            RAISE EXCEPTION 'Diagnostic selection does not match frozen source' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    IF (to_jsonb(NEW) - ARRAY['status','state_revision','failure_code','started_at','completed_at'])
        IS DISTINCT FROM (to_jsonb(OLD) - ARRAY['status','state_revision','failure_code','started_at','completed_at'])
        OR NEW.state_revision <> OLD.state_revision + 1
        OR NOT ((OLD.status = 'QUEUED' AND NEW.status IN ('RUNNING','CANCELLED'))
            OR (OLD.status = 'RUNNING' AND NEW.status IN ('COMPLETED','FAILED')))
        OR (NEW.status = 'RUNNING' AND job.status NOT IN ('PREPARING','RUNNING'))
        OR (OLD.status = 'RUNNING' AND job.status NOT IN ('RUNNING','CANCEL_REQUESTED'))
        OR (OLD.started_at IS NOT NULL AND NEW.started_at IS DISTINCT FROM OLD.started_at) THEN
        RAISE EXCEPTION 'Invalid diagnostic item transition' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

-- The manifest and all selected rows must commit together, including direct
-- database callers. An incomplete selection can never become a visible job.
CREATE FUNCTION check_push_evaluator_test_selection_count() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF (SELECT count(*) FROM push_evaluator_test_run_items WHERE run_id=NEW.id) <> NEW.item_count THEN
        RAISE EXCEPTION 'Diagnostic selection must be persisted atomically' USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;
CREATE CONSTRAINT TRIGGER trg_push_evaluator_test_selection_count AFTER INSERT ON push_evaluator_test_runs
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_push_evaluator_test_selection_count();

CREATE TRIGGER trg_push_evaluator_test_runs_guard BEFORE INSERT OR UPDATE ON push_evaluator_test_runs
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_test_run();
CREATE TRIGGER trg_push_evaluator_test_run_items_guard BEFORE INSERT OR UPDATE ON push_evaluator_test_run_items
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_test_run_item();
CREATE TRIGGER trg_push_evaluator_test_runs_no_delete BEFORE DELETE ON push_evaluator_test_runs
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_test_run_items_no_delete BEFORE DELETE ON push_evaluator_test_run_items
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

COMMENT ON TABLE push_evaluator_test_runs IS
    'Diagnostic-only durable saved-version selection; never a profile publication or independent control receipt.';
COMMENT ON TABLE push_evaluator_test_run_items IS
    'Exact frozen-row to execution ordinal mapping and item lifecycle. Inputs and oracles are not copied.';
