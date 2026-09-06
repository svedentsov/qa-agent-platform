-- Real operational anchors for diagnostic jobs. A diagnostic has no profile
-- identity; all pre-existing profile lifecycle requirements remain in force.
CREATE UNIQUE INDEX uq_push_evaluator_test_runs_project_identity ON push_evaluator_test_runs(project_id,id);
ALTER TABLE push_evaluation_runs
    ADD COLUMN evaluator_test_run_id UUID,
    ADD CONSTRAINT fk_push_run_diagnostic_scope FOREIGN KEY(project_id,evaluator_test_run_id)
        REFERENCES push_evaluator_test_runs(project_id,id) ON DELETE RESTRICT,
    ADD CONSTRAINT chk_push_run_diagnostic_identity CHECK(evaluator_test_run_id IS NULL OR evaluator_test_run_id=id);

ALTER TABLE push_evaluation_runs DROP CONSTRAINT chk_push_evaluation_runs_lifecycle;
ALTER TABLE push_evaluation_runs ADD CONSTRAINT chk_push_evaluation_runs_lifecycle CHECK (
    uploaded_at >= created_at AND updated_at >= created_at
    AND (started_at IS NULL OR started_at >= uploaded_at)
    AND (completed_at IS NULL OR (started_at IS NOT NULL AND completed_at >= started_at)
        OR (status='CANCELLED' AND started_at IS NULL AND completed_at >= uploaded_at))
    AND (status='UPLOADED' OR (status='CANCELLED' AND started_at IS NULL) OR (
        started_at IS NOT NULL AND input_snapshot_hash IS NOT NULL AND config_fingerprint IS NOT NULL
        AND ((evaluator_test_run_id IS NULL AND profile_id IS NOT NULL AND profile_version IS NOT NULL AND column_mapping_json IS NOT NULL)
            OR (evaluator_test_run_id IS NOT NULL AND profile_id IS NULL AND profile_version IS NULL AND column_mapping_json IS NULL))))
    AND (status NOT IN ('COMPLETED','FAILED','CANCELLED') OR completed_at IS NOT NULL)
);

CREATE FUNCTION guard_push_diagnostic_operational_run() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE diagnostic push_evaluator_test_runs; runtime JSONB;
BEGIN
    IF TG_OP='UPDATE' AND NEW.evaluator_test_run_id IS DISTINCT FROM OLD.evaluator_test_run_id THEN
        RAISE EXCEPTION 'Operational execution scope is immutable' USING ERRCODE='23514';
    END IF;
    IF NEW.evaluator_test_run_id IS NULL THEN
        IF COALESCE(NEW.input_snapshot_json ? 'evaluatorTestRuntime',false) THEN
            RAISE EXCEPTION 'A profile run cannot claim diagnostic material' USING ERRCODE='23514';
        END IF;
        RETURN NEW;
    END IF;
    SELECT * INTO diagnostic FROM push_evaluator_test_runs WHERE id=NEW.evaluator_test_run_id AND project_id=NEW.project_id FOR SHARE;
    runtime := NEW.input_snapshot_json->'evaluatorTestRuntime';
    IF diagnostic.id IS NULL OR (TG_OP='INSERT' AND diagnostic.status NOT IN ('PREPARING','RUNNING'))
        OR NEW.profile_id IS NOT NULL OR NEW.profile_version IS NOT NULL OR NEW.column_mapping_json IS NOT NULL
        OR NEW.run_type <> 'INITIAL' OR NEW.parent_run_id IS NOT NULL OR NEW.root_run_id IS DISTINCT FROM NEW.id
        OR NEW.total_rows <> diagnostic.item_count OR NEW.owner_id <> diagnostic.created_by
        OR NEW.config_fingerprint <> diagnostic.dependency_fingerprint
        OR NOT COALESCE(jsonb_typeof(runtime)='object'
            AND NEW.input_snapshot_json->>'snapshotVersion'='push-evaluator-test-run-input-v1'
            AND NEW.input_snapshot_json - ARRAY['snapshotVersion','evaluatorTestRuntime']='{}'::jsonb
            AND runtime->>'snapshotVersion'='push-evaluator-test-runtime-v1'
            AND runtime->>'projectId'=NEW.project_id::text AND runtime->>'runId'=NEW.id::text
            AND runtime->>'requestFingerprint'=diagnostic.request_fingerprint
            AND runtime->'material'=diagnostic.execution_material
            AND runtime->'dependencies'=diagnostic.dependency_snapshot
            AND runtime->>'approvalId'=NEW.semantic_approval_id::text
            AND (runtime->>'startedAt')::timestamptz=NEW.started_at
            AND (runtime->>'retentionDeadline')::timestamptz=NEW.retention_deadline
            AND NEW.retention_deadline>NEW.started_at
            AND runtime - ARRAY['snapshotVersion','projectId','runId','requestFingerprint','material','dependencies',
                'approvalId','startedAt','retentionDeadline','taskVersions']='{}'::jsonb,false)
        OR (TG_OP='UPDATE' AND (NEW.input_snapshot_json IS DISTINCT FROM OLD.input_snapshot_json
            OR NEW.started_at IS DISTINCT FROM OLD.started_at OR NEW.retention_deadline IS DISTINCT FROM OLD.retention_deadline)) THEN
        RAISE EXCEPTION 'Diagnostic operational context is invalid or changed' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_diagnostic_operational_run BEFORE INSERT OR UPDATE ON push_evaluation_runs
    FOR EACH ROW EXECUTE FUNCTION guard_push_diagnostic_operational_run();

ALTER TABLE push_row_evaluations ALTER COLUMN profile_version DROP NOT NULL;
CREATE FUNCTION guard_push_diagnostic_operational_evaluation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE diagnostic_id UUID;
BEGIN
    SELECT evaluator_test_run_id INTO diagnostic_id FROM push_evaluation_runs WHERE id=NEW.source_run_id AND project_id=NEW.project_id;
    IF diagnostic_id IS NULL THEN
        IF NEW.profile_version IS NULL THEN
            RAISE EXCEPTION 'A profile evaluation requires a profile version' USING ERRCODE='23514';
        END IF;
        RETURN NEW;
    END IF;
    IF NEW.profile_version IS NOT NULL OR NEW.contributes_to_batch_verdict
        OR NEW.root_run_id<>NEW.source_run_id OR NEW.parent_row_evaluation_id IS NOT NULL
        OR NEW.trigger<>'BATCH_INITIAL' OR NEW.revision_number<>1
        OR NOT EXISTS (SELECT 1 FROM push_evaluator_test_run_items selected
            JOIN push_evaluation_rows source ON source.id=selected.execution_item_id AND source.run_id=selected.run_id
                AND source.project_id=selected.project_id AND source.row_number=selected.execution_ordinal
            WHERE selected.project_id=NEW.project_id AND selected.run_id=diagnostic_id
                AND source.id=NEW.source_row_id AND source.origin_row_id=NEW.origin_row_id) THEN
        RAISE EXCEPTION 'Diagnostic row cannot claim profile or batch-decision authority' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_diagnostic_operational_evaluation BEFORE INSERT OR UPDATE ON push_row_evaluations
    FOR EACH ROW EXECUTE FUNCTION guard_push_diagnostic_operational_evaluation();

-- Queue ownership is explicit: even an erroneous legacy enqueue cannot route
-- diagnostic work into the profile/CSV processor.
CREATE FUNCTION reject_push_diagnostic_legacy_queue() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM push_evaluation_runs WHERE id=NEW.run_id AND evaluator_test_run_id IS NOT NULL) THEN
        RAISE EXCEPTION 'Diagnostic work uses its own durable selection queue' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_reject_push_diagnostic_legacy_queue BEFORE INSERT OR UPDATE ON push_evaluation_jobs
    FOR EACH ROW EXECUTE FUNCTION reject_push_diagnostic_legacy_queue();

-- Do not inherit broad defaults from older installations. Metadata mutation is
-- limited to the durable lifecycle; immutable identity is insert-only.
REVOKE ALL ON TABLE push_evaluator_test_runs,push_evaluator_test_run_items FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_diagnostic_operational_run(),
    guard_push_diagnostic_operational_evaluation(),reject_push_diagnostic_legacy_queue() FROM PUBLIC;
DO $diagnostic_operational_acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN
            EXECUTE format('REVOKE ALL ON TABLE push_evaluator_test_runs,push_evaluator_test_run_items FROM %I',protected_role);
        END IF;
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON TABLE push_evaluator_test_runs,push_evaluator_test_run_items TO qa_runtime;
        GRANT UPDATE(status,revision,updated_at,completed_at) ON push_evaluator_test_runs TO qa_runtime;
        GRANT UPDATE(status,state_revision,failure_code,started_at,completed_at) ON push_evaluator_test_run_items TO qa_runtime;
    END IF;
END
$diagnostic_operational_acl$;
