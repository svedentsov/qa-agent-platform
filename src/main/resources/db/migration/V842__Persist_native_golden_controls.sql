SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';

CREATE TABLE push_quality_golden_native_controls (
    id UUID PRIMARY KEY,
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    candidate_id UUID NOT NULL UNIQUE REFERENCES push_quality_golden_dataset_release_candidates(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL UNIQUE REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    revision_id UUID UNIQUE REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    test_run_id UUID UNIQUE REFERENCES push_quality_dataset_test_runs(id) ON DELETE RESTRICT,
    state TEXT NOT NULL DEFAULT 'GENERATING' CHECK(state IN ('GENERATING','ISOLATING','RUNNING','COMPLETED','FAILED')),
    required_count INTEGER NOT NULL DEFAULT 120 CHECK(required_count=120),
    failure_code TEXT CHECK(failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE(run_id,golden_dataset_id),
    FOREIGN KEY(run_id,golden_dataset_id) REFERENCES push_quality_golden_native_targets(run_id,golden_dataset_id) ON DELETE RESTRICT,
    CHECK((state='FAILED')=(failure_code IS NOT NULL)),
    CHECK(state IN ('GENERATING','FAILED') OR revision_id IS NOT NULL),
    CHECK(state NOT IN ('RUNNING','COMPLETED') OR test_run_id IS NOT NULL)
);
CREATE TABLE push_quality_golden_native_control_members (
    control_id UUID NOT NULL REFERENCES push_quality_golden_native_controls(id) ON DELETE RESTRICT,
    ordinal INTEGER NOT NULL CHECK(ordinal BETWEEN 1 AND 120),
    expected_label TEXT NOT NULL CHECK(expected_label IN ('PASS','REVIEW')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 5),
    item_id UUID UNIQUE REFERENCES push_quality_dataset_items(id) ON DELETE RESTRICT,
    input_hash CHAR(64) CHECK(input_hash ~ '^[0-9a-f]{64}$'),
    rationale TEXT,
    failure_code TEXT CHECK(failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$'),
    PRIMARY KEY(control_id,ordinal),
    CHECK((item_id IS NULL)=(input_hash IS NULL)),
    CHECK(item_id IS NULL OR (rationale IS NOT NULL AND length(rationale)>0 AND failure_code IS NULL))
);
CREATE TABLE push_quality_golden_native_control_packets (
    id UUID PRIMARY KEY,
    control_id UUID NOT NULL REFERENCES push_quality_golden_native_controls(id) ON DELETE RESTRICT,
    packet_number INTEGER NOT NULL CHECK(packet_number>0),
    operation_id UUID NOT NULL UNIQUE REFERENCES push_quality_golden_inference_operations(id) ON DELETE RESTRICT,
    attempt INTEGER NOT NULL DEFAULT 1 CHECK(attempt BETWEEN 1 AND 5),
    ordinals JSONB NOT NULL CHECK(jsonb_typeof(ordinals)='array' AND jsonb_array_length(ordinals) BETWEEN 1 AND 100),
    applied BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    applied_at TIMESTAMPTZ,
    UNIQUE(control_id,packet_number),
    CHECK(applied=(applied_at IS NOT NULL))
);
CREATE UNIQUE INDEX uq_native_control_pending_v842 ON push_quality_golden_native_control_packets(control_id) WHERE NOT applied;

CREATE FUNCTION guard_native_control_v842() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' OR (TG_OP='UPDATE' AND (
        (NEW.id,NEW.run_id,NEW.golden_dataset_id,NEW.candidate_id,NEW.dataset_id,NEW.required_count,NEW.created_at)
        IS DISTINCT FROM (OLD.id,OLD.run_id,OLD.golden_dataset_id,OLD.candidate_id,OLD.dataset_id,OLD.required_count,OLD.created_at)
        OR OLD.state IN ('COMPLETED','FAILED')
        OR (OLD.revision_id IS NOT NULL AND NEW.revision_id IS DISTINCT FROM OLD.revision_id)
        OR (OLD.test_run_id IS NOT NULL AND NEW.test_run_id IS DISTINCT FROM OLD.test_run_id)
        OR (OLD.state='ISOLATING' AND NEW.state='GENERATING') OR (OLD.state='RUNNING' AND NEW.state IN ('GENERATING','ISOLATING')))) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_native_admissions a
        JOIN push_quality_golden_dataset_release_candidates c ON c.id=NEW.candidate_id AND c.project_id=a.project_id
        JOIN push_quality_datasets d ON d.id=NEW.dataset_id AND d.project_id=a.project_id AND d.purpose='HELD_OUT'
        WHERE a.run_id=NEW.run_id AND c.golden_dataset_id=NEW.golden_dataset_id AND c.dataset_id<>NEW.dataset_id) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_SCOPE_INVALID' USING ERRCODE='23514';
    END IF;
    IF NEW.revision_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM push_quality_dataset_revisions r
        WHERE r.id=NEW.revision_id AND r.dataset_id=NEW.dataset_id AND r.item_count=NEW.required_count) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_REVISION_INVALID' USING ERRCODE='23514';
    END IF;
    IF NEW.test_run_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM push_quality_dataset_test_runs r
        JOIN push_quality_golden_control_isolation_receipts i ON i.control_revision_id=r.dataset_revision_id
        WHERE r.id=NEW.test_run_id AND r.dataset_id=NEW.dataset_id AND r.dataset_revision_id=NEW.revision_id
            AND i.golden_dataset_id=NEW.golden_dataset_id AND i.candidate_id=NEW.candidate_id) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RUN_INVALID' USING ERRCODE='23514';
    END IF;
    IF NEW.state='COMPLETED' AND NOT EXISTS(SELECT 1 FROM push_quality_golden_datasets d
        WHERE d.id=NEW.golden_dataset_id AND d.status='PUBLISHED') THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_DECISION_REQUIRED' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_v842 BEFORE INSERT OR UPDATE OR DELETE ON push_quality_golden_native_controls
FOR EACH ROW EXECUTE FUNCTION guard_native_control_v842();

CREATE FUNCTION guard_native_control_member_v842() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' OR (TG_OP='UPDATE' AND ((NEW.control_id,NEW.ordinal,NEW.expected_label)
        IS DISTINCT FROM (OLD.control_id,OLD.ordinal,OLD.expected_label) OR OLD.item_id IS NOT NULL
        OR NEW.attempts<>OLD.attempts+1)) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_MEMBER_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF NEW.item_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM push_quality_dataset_items i
        JOIN push_quality_golden_native_controls c ON c.dataset_id=i.dataset_id
        JOIN push_quality_golden_datasets g ON g.id=c.golden_dataset_id AND g.project_id=i.project_id
        WHERE c.id=NEW.control_id AND c.state='GENERATING' AND i.id=NEW.item_id
            AND i.label_status='REVIEWED' AND i.lifecycle='ACTIVE'
            AND i.overall_verdict=NEW.expected_label
            AND i.evaluator_expectations->g.evaluator_code->>'decision'=NEW.expected_label) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_ITEM_SCOPE_INVALID' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_member_v842 BEFORE INSERT OR UPDATE OR DELETE ON push_quality_golden_native_control_members
FOR EACH ROW EXECUTE FUNCTION guard_native_control_member_v842();

CREATE FUNCTION guard_native_control_packet_v842() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' OR (TG_OP='UPDATE' AND (OLD.applied OR
        (NEW.id,NEW.control_id,NEW.packet_number,NEW.ordinals,NEW.created_at)
            IS DISTINCT FROM (OLD.id,OLD.control_id,OLD.packet_number,OLD.ordinals,OLD.created_at)
        OR (NEW.operation_id IS DISTINCT FROM OLD.operation_id AND (NEW.attempt<>OLD.attempt+1 OR NEW.applied
            OR NOT EXISTS(SELECT 1 FROM push_quality_golden_inference_operations o WHERE o.id=OLD.operation_id AND o.state='REJECTED')))
        OR (NEW.operation_id=OLD.operation_id AND NEW.attempt<>OLD.attempt))) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_PACKET_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_inference_operations o
        JOIN push_quality_golden_native_controls c ON c.id=NEW.control_id AND c.run_id=o.original_run_id AND c.golden_dataset_id=o.golden_dataset_id
        WHERE o.id=NEW.operation_id AND o.role='QA_LEAD' AND o.stage='CONTROL' AND o.attempt=NEW.attempt
            AND (NOT NEW.applied OR o.state='SUCCEEDED')) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_PACKET_SCOPE_INVALID' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_packet_v842 BEFORE INSERT OR UPDATE OR DELETE ON push_quality_golden_native_control_packets
FOR EACH ROW EXECUTE FUNCTION guard_native_control_packet_v842();

REVOKE ALL ON push_quality_golden_native_controls,push_quality_golden_native_control_members,push_quality_golden_native_control_packets FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_native_control_v842(),guard_native_control_member_v842(),guard_native_control_packet_v842() FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT,UPDATE ON push_quality_golden_native_controls,push_quality_golden_native_control_members,
            push_quality_golden_native_control_packets TO qa_runtime;
    END IF;
END $$;
