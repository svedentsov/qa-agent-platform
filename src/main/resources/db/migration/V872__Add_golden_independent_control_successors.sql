-- An explicit, database-owned successor for a terminal native control.
-- This is not a recovery checkpoint: the failed control and every inference
-- record remain immutable, while the successor gets new run/control/dataset
-- identities and pins a newly published evaluator/profile fingerprint.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE push_quality_golden_independent_control_successors (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
    parent_pipeline_run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    parent_control_id UUID NOT NULL REFERENCES push_quality_golden_native_controls(id) ON DELETE RESTRICT,
    parent_control_dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    successor_pipeline_run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    control_id UUID NOT NULL REFERENCES push_quality_golden_native_controls(id) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    control_dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    profile_publication_id UUID NOT NULL REFERENCES push_evaluator_profile_publications(id) ON DELETE RESTRICT,
    published_fingerprint CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    created_by_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_golden_independent_successor_identity_v872
        UNIQUE (project_id, parent_control_id, published_fingerprint),
    CONSTRAINT uq_golden_independent_successor_idempotency_v872
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT uq_golden_independent_successor_run_v872
        UNIQUE (successor_pipeline_run_id),
    CONSTRAINT uq_golden_independent_successor_control_v872
        UNIQUE (control_id),
    CONSTRAINT uq_golden_independent_successor_dataset_v872
        UNIQUE (control_dataset_id),
    CONSTRAINT fk_golden_independent_successor_evaluator_v872
        FOREIGN KEY (evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_golden_independent_successor_hashes_v872 CHECK (
        published_fingerprint ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT ck_golden_independent_successor_identity_v872 CHECK (
        id <> parent_control_id
        AND parent_pipeline_run_id <> successor_pipeline_run_id
        AND parent_control_id <> control_id
        AND parent_control_dataset_id <> control_dataset_id
    ),
    CONSTRAINT ck_golden_independent_successor_text_v872 CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
    )
);

CREATE INDEX ix_golden_independent_successor_parent_v872
    ON push_quality_golden_independent_control_successors(
        project_id, parent_control_id, created_at DESC
    );

CREATE FUNCTION golden_independent_control_published_fingerprint_v872(UUID, UUID)
RETURNS CHAR(64) LANGUAGE SQL STABLE AS $$
    SELECT encode(digest(convert_to(concat_ws(chr(10),
        'golden-independent-control-publication-v1',
        publication.id::TEXT,
        version.id::TEXT,
        btrim(publication.execution_plan_digest),
        btrim(version.content_digest)
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
    FROM push_evaluator_profile_publications publication
    JOIN push_evaluator_template_versions version
      ON version.id = $2
    WHERE publication.id = $1
$$;

CREATE FUNCTION guard_golden_independent_successor_v872()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'GOLDEN_INDEPENDENT_SUCCESSOR_IMMUTABLE' USING ERRCODE='23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_native_controls parent_control
          JOIN push_quality_golden_native_admissions parent_admission
            ON parent_admission.run_id = parent_control.run_id
           AND parent_admission.project_id = NEW.project_id
          JOIN push_quality_golden_native_targets parent_target
            ON parent_target.run_id = parent_control.run_id
           AND parent_target.golden_dataset_id = parent_control.golden_dataset_id
          JOIN push_quality_golden_pipeline_runs parent_run
            ON parent_run.id = parent_control.run_id
           AND parent_run.project_id = NEW.project_id
           AND parent_run.program_id = parent_admission.program_id
          JOIN push_quality_golden_pipeline_run_datasets parent_progress
            ON parent_progress.run_id = parent_control.run_id
           AND parent_progress.golden_dataset_id = parent_control.golden_dataset_id
         WHERE parent_control.id = NEW.parent_control_id
           AND parent_control.run_id = NEW.parent_pipeline_run_id
           AND parent_control.golden_dataset_id = NEW.golden_dataset_id
           AND parent_admission.program_id = NEW.program_id
           AND parent_control.state = 'FAILED'
           AND parent_control.failure_code IS NOT NULL
           AND parent_run.status IN ('FAILED', 'COMPLETED_WITH_REJECTIONS', 'CANCELLED')
           AND parent_run.completed_at IS NOT NULL
           AND parent_progress.status = 'FAILED'
           AND parent_progress.failure_code = parent_control.failure_code
           AND parent_target.evaluator_code = NEW.evaluator_code
    ) THEN
        RAISE EXCEPTION 'GOLDEN_INDEPENDENT_SUCCESSOR_PARENT_INVALID' USING ERRCODE='23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_pipeline_runs successor_run
          JOIN push_quality_golden_programs program
            ON program.id = NEW.program_id
           AND program.project_id = NEW.project_id
          JOIN push_quality_golden_datasets golden
            ON golden.id = NEW.golden_dataset_id
           AND golden.project_id = NEW.project_id
           AND golden.program_id = NEW.program_id
           AND golden.evaluator_code = NEW.evaluator_code
          JOIN push_evaluator_profile_publications publication
            ON publication.id = NEW.profile_publication_id
           AND publication.project_id = NEW.project_id
           AND publication.published_at IS NOT NULL
          JOIN push_evaluator_template_versions version
            ON version.id = NEW.evaluator_version_id
           AND version.evaluator_code = NEW.evaluator_code
          JOIN push_quality_golden_native_admissions admission
            ON admission.run_id = successor_run.id
           AND admission.project_id = NEW.project_id
           AND admission.program_id = NEW.program_id
           AND admission.initiated_by_user_id = NEW.created_by_user_id
           AND admission.configuration_hash = NEW.published_fingerprint
          JOIN push_quality_golden_native_targets target
            ON target.run_id = successor_run.id
           AND target.golden_dataset_id = NEW.golden_dataset_id
           AND target.evaluator_code = NEW.evaluator_code
           AND target.previous_run_id IS NULL
           AND target.preserved_failure_code IS NULL
          JOIN push_quality_golden_pipeline_run_datasets progress
            ON progress.run_id = successor_run.id
           AND progress.golden_dataset_id = NEW.golden_dataset_id
           AND progress.evaluator_code = NEW.evaluator_code
           AND progress.stage = 'CONTROL'
           AND progress.stage_rank = 9
           AND progress.status = 'RUNNING'
         WHERE successor_run.id = NEW.successor_pipeline_run_id
           AND successor_run.project_id = NEW.project_id
           AND successor_run.program_id = NEW.program_id
           AND successor_run.configuration_fingerprint = NEW.published_fingerprint
           AND successor_run.stage = 'CONTROL'
           AND successor_run.stage_rank = 9
           AND successor_run.status = 'RUNNING'
           AND successor_run.completed_at IS NULL
           AND successor_run.lease_until > clock_timestamp()
           AND (NEW.evaluator_version_id IS DISTINCT FROM golden.anchor_evaluator_version_id
                OR NEW.profile_publication_id IS DISTINCT FROM program.profile_publication_id)
           AND NEW.published_fingerprint = golden_independent_control_published_fingerprint_v872(
                NEW.profile_publication_id, NEW.evaluator_version_id)
    ) THEN
        RAISE EXCEPTION 'GOLDEN_INDEPENDENT_SUCCESSOR_PUBLICATION_INVALID' USING ERRCODE='23514';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_golden_independent_successor_v872
    BEFORE INSERT OR UPDATE OR DELETE
    ON push_quality_golden_independent_control_successors
    FOR EACH ROW EXECUTE FUNCTION guard_golden_independent_successor_v872();

-- V846/V849 keep the complete technical-recovery guard.  Patch only its
-- existing no-parent branch so the V849 execution-recovery proof logic is not
-- replaced by an older copy of the function.
DO $allow_independent_control_successor$
DECLARE definition TEXT; old_clause TEXT; new_clause TEXT;
BEGIN
    SELECT pg_get_functiondef('public.guard_native_control_recovery_v846()'::regprocedure)
      INTO definition;
    old_clause := 'IF NEW.previous_control_id IS NULL THEN
        IF EXISTS(SELECT 1 FROM push_quality_golden_native_controls WHERE candidate_id=NEW.candidate_id OR dataset_id=NEW.dataset_id) THEN';
    new_clause := 'IF NEW.previous_control_id IS NULL THEN
        IF EXISTS(SELECT 1 FROM push_quality_golden_independent_control_successors successor
            WHERE successor.control_id=NEW.id) THEN
            RETURN NEW;
        END IF;
        IF EXISTS(SELECT 1 FROM push_quality_golden_native_controls WHERE candidate_id=NEW.candidate_id OR dataset_id=NEW.dataset_id) THEN';
    IF position(old_clause IN definition)=0 THEN
        RAISE EXCEPTION 'GOLDEN_INDEPENDENT_SUCCESSOR_RECOVERY_GUARD_SOURCE_MISMATCH';
    END IF;
    EXECUTE replace(definition,old_clause,new_clause);
END
$allow_independent_control_successor$;

CREATE FUNCTION guard_golden_independent_control_v872()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM push_quality_golden_independent_control_successors successor
         WHERE successor.control_id = NEW.id
    ) THEN
        RETURN NEW;
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_independent_control_successors successor
          JOIN push_quality_golden_native_controls parent_control
            ON parent_control.id = successor.parent_control_id
           AND parent_control.state = 'FAILED'
          JOIN push_quality_golden_native_admissions parent_admission
            ON parent_admission.run_id = parent_control.run_id
           AND parent_admission.project_id = NEW.project_id
         WHERE successor.control_id = NEW.id
           AND successor.successor_pipeline_run_id = NEW.run_id
           AND successor.control_dataset_id = NEW.dataset_id
           AND successor.parent_control_id <> NEW.id
           AND NEW.golden_dataset_id = successor.golden_dataset_id
           AND NEW.candidate_id = parent_control.candidate_id
           AND NEW.previous_control_id IS NULL
           AND NEW.recovery_operation_id IS NULL
           AND NEW.recovery_response_hash IS NULL
           AND NEW.recovery_reason IS NULL
           AND NEW.attempt_number = 1
           AND NOT EXISTS(
               SELECT 1 FROM push_quality_dataset_items item
                WHERE item.dataset_id = NEW.dataset_id
           )
    ) THEN
        RAISE EXCEPTION 'GOLDEN_INDEPENDENT_SUCCESSOR_CONTROL_INVALID' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_golden_independent_control_v872
    AFTER INSERT ON push_quality_golden_native_controls
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION guard_golden_independent_control_v872();

REVOKE ALL ON TABLE push_quality_golden_independent_control_successors FROM PUBLIC;
REVOKE ALL ON FUNCTION golden_independent_control_published_fingerprint_v872(UUID,UUID),
    guard_golden_independent_successor_v872(),guard_native_control_recovery_v846(),guard_golden_independent_control_v872() FROM PUBLIC;

DO $$
BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON push_quality_golden_independent_control_successors TO qa_runtime;
        GRANT EXECUTE ON FUNCTION golden_independent_control_published_fingerprint_v872(UUID,UUID) TO qa_runtime;
    END IF;
END
$$;

COMMENT ON TABLE push_quality_golden_independent_control_successors IS
    'Append-only metadata lineage for an explicit successor after a newly published evaluator/profile fingerprint; no payload, oracle or inference response is copied.';
COMMENT ON COLUMN push_quality_golden_independent_control_successors.parent_control_id IS
    'Immutable terminal FAILED control that remains unchanged; this is lineage, not a recovery instruction.';
COMMENT ON COLUMN push_quality_golden_independent_control_successors.published_fingerprint IS
    'SHA-256 of the published profile/evaluator identity and immutable publication/version digests.';
