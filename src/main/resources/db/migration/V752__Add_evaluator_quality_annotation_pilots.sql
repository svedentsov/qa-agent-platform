-- Server-authoritative calibration replay used to size production annotation
-- batches.  Caller-provided aggregate cells are deliberately not persisted as
-- authority: every READY snapshot is derived from exact immutable dataset runs.

CREATE TABLE push_evaluator_quality_annotation_pilots
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    mode VARCHAR(24) NOT NULL,
    policy_version_id UUID NOT NULL,
    policy_content_hash CHAR(64) NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    dataset_content_hash CHAR(64) NOT NULL,
    item_lineage_digest CHAR(64) NOT NULL,
    profile_publication_id UUID NOT NULL,
    baseline_version_id UUID,
    baseline_version_number INTEGER,
    baseline_artifact_digest CHAR(64),
    candidate_version_id UUID NOT NULL,
    candidate_version_number INTEGER NOT NULL,
    candidate_artifact_digest CHAR(64) NOT NULL,
    design_effect NUMERIC(12, 6) NOT NULL,
    expected_usable_fraction NUMERIC(12, 10) NOT NULL,
    simulation_replications INTEGER NOT NULL,
    deterministic_seed BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    ready_snapshot JSONB,
    snapshot_hash CHAR(64),
    sample_size_method VARCHAR(160),
    target_size INTEGER,
    observed_size INTEGER,
    remaining_size INTEGER,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    failure_code VARCHAR(120),
    created_by VARCHAR(255) NOT NULL,
    correlation_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    ready_at TIMESTAMPTZ,

    CONSTRAINT uq_push_evaluator_quality_annotation_pilot_idempotency
        UNIQUE (project_id, created_by, idempotency_key_hash),
    CONSTRAINT uq_push_evaluator_quality_annotation_pilot_scope
        UNIQUE (id, project_id, evaluator_code, policy_version_id),
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_policy
        FOREIGN KEY (policy_version_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_policy_versions(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_revision
        FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_publication
        FOREIGN KEY (profile_publication_id, project_id)
        REFERENCES push_evaluator_profile_publications(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_baseline_version
        FOREIGN KEY (baseline_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_candidate_version
        FOREIGN KEY (candidate_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_annotation_pilot_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND mode IN ('PAIR', 'INITIAL_BASELINE')
        AND policy_content_hash ~ '^[0-9a-f]{64}$'
        AND dataset_content_hash ~ '^[0-9a-f]{64}$'
        AND item_lineage_digest ~ '^[0-9a-f]{64}$'
        AND candidate_version_number > 0
        AND candidate_artifact_digest ~ '^[0-9a-f]{64}$'
        AND design_effect >= 1
        AND expected_usable_fraction > 0
        AND expected_usable_fraction <= 1
        AND simulation_replications BETWEEN 1000 AND 100000
        AND status IN (
            'REQUESTED', 'RUN_SLOTS_RESERVED', 'RUNNING', 'AGGREGATING',
            'READY', 'FAILED', 'CANCELLED'
        )
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND aggregate_revision > 0
        AND (failure_code IS NULL
            OR failure_code ~ '^[A-Z][A-Z0-9_]{1,119}$')
        AND btrim(created_by) <> ''
        AND updated_at >= created_at
        AND (
            mode = 'PAIR'
            AND baseline_version_id IS NOT NULL
            AND baseline_version_id <> candidate_version_id
            AND baseline_version_number > 0
            AND baseline_artifact_digest ~ '^[0-9a-f]{64}$'
            OR mode = 'INITIAL_BASELINE'
            AND baseline_version_id IS NULL
            AND baseline_version_number IS NULL
            AND baseline_artifact_digest IS NULL
        )
        AND (
            status = 'READY'
            AND jsonb_typeof(ready_snapshot) = 'object'
            AND snapshot_hash ~ '^[0-9a-f]{64}$'
            AND btrim(sample_size_method) <> ''
            AND target_size > 0
            AND observed_size > 0
            AND remaining_size = GREATEST(target_size - observed_size, 0)
            AND ready_at IS NOT NULL
            AND failure_code IS NULL
            OR status <> 'READY'
            AND ready_snapshot IS NULL
            AND snapshot_hash IS NULL
            AND sample_size_method IS NULL
            AND target_size IS NULL
            AND observed_size IS NULL
            AND remaining_size IS NULL
            AND ready_at IS NULL
        )
        AND (status <> 'FAILED' OR failure_code IS NOT NULL)
    )
);

CREATE INDEX ix_push_evaluator_quality_annotation_pilots_history
    ON push_evaluator_quality_annotation_pilots(
        project_id, evaluator_code, created_at DESC, id
    );
CREATE INDEX ix_push_evaluator_quality_annotation_pilots_worker
    ON push_evaluator_quality_annotation_pilots(updated_at, id)
    WHERE status IN ('RUN_SLOTS_RESERVED', 'RUNNING', 'AGGREGATING');

CREATE TABLE push_evaluator_quality_annotation_pilot_slots
(
    id UUID PRIMARY KEY,
    pilot_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    policy_version_id UUID NOT NULL,
    side VARCHAR(16) NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    profile_publication_id UUID NOT NULL,
    evaluator_version_id UUID NOT NULL,
    evaluator_version_number INTEGER NOT NULL,
    artifact_digest CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    test_run_id UUID,
    run_profile_publication_id UUID,
    lease_owner VARCHAR(255),
    lease_expires_at TIMESTAMPTZ,
    fencing_token BIGINT NOT NULL DEFAULT 0,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    attempt INTEGER NOT NULL DEFAULT 1,
    failure_code VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_annotation_pilot_slot
        UNIQUE (pilot_id, side),
    CONSTRAINT uq_push_evaluator_quality_annotation_pilot_slot_run
        UNIQUE (test_run_id),
    CONSTRAINT uq_push_evaluator_quality_annotation_pilot_slot_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_slot_parent
        FOREIGN KEY (pilot_id, project_id, evaluator_code, policy_version_id)
        REFERENCES push_evaluator_quality_annotation_pilots(
            id, project_id, evaluator_code, policy_version_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_slot_revision
        FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_slot_publication
        FOREIGN KEY (profile_publication_id, project_id)
        REFERENCES push_evaluator_profile_publications(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_slot_version
        FOREIGN KEY (evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_slot_run
        FOREIGN KEY (
            test_run_id, project_id, dataset_id, dataset_revision_id
        ) REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_annotation_pilot_slot_run_publication
        FOREIGN KEY (run_profile_publication_id, project_id)
        REFERENCES push_evaluator_profile_publications(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_annotation_pilot_slot_values CHECK (
        side IN ('BASELINE', 'CANDIDATE')
        AND evaluator_version_number > 0
        AND artifact_digest ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND status IN (
            'RESERVED', 'QUEUED', 'RUNNING', 'COMPLETED',
            'FAILED', 'CANCELLED'
        )
        AND fencing_token >= 0
        AND aggregate_revision > 0
        AND attempt > 0
        AND (failure_code IS NULL
            OR failure_code ~ '^[A-Z][A-Z0-9_]{1,119}$')
        AND updated_at >= created_at
        AND (status NOT IN ('QUEUED', 'RUNNING', 'COMPLETED')
            OR test_run_id IS NOT NULL
            AND run_profile_publication_id IS NOT NULL)
        AND (status <> 'FAILED' OR failure_code IS NOT NULL)
    )
);

CREATE INDEX ix_push_evaluator_quality_annotation_pilot_slots_worker
    ON push_evaluator_quality_annotation_pilot_slots(updated_at, id)
    INCLUDE (pilot_id, lease_expires_at, fencing_token)
    WHERE status IN ('RESERVED', 'QUEUED', 'RUNNING');

CREATE FUNCTION validate_push_evaluator_quality_annotation_pilot_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    actual_lineage_digest TEXT;
BEGIN
    IF NEW.status <> 'REQUESTED' THEN
        RAISE EXCEPTION 'Annotation pilot must start in REQUESTED state'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_quality_policy_versions policy
         WHERE policy.id = NEW.policy_version_id
           AND policy.project_id = NEW.project_id
           AND policy.evaluator_code = NEW.evaluator_code
           AND policy.status = 'PUBLISHED'
           AND policy.content_hash = NEW.policy_content_hash
    ) THEN
        RAISE EXCEPTION 'Annotation pilot requires exact published policy lineage'
            USING ERRCODE = '23514';
    END IF;
    SELECT encode(digest(string_agg(
               item.item_id::TEXT || ':' || item.ordinal::TEXT || ':'
               || item.label_status || ':'
               || encode(digest(item.oracle_snapshot::TEXT, 'sha256'), 'hex'),
               '|' ORDER BY item.ordinal, item.item_id
           ), 'sha256'), 'hex')
      INTO actual_lineage_digest
      FROM push_quality_dataset_revisions revision
      JOIN push_quality_datasets dataset
        ON dataset.id = revision.dataset_id
       AND dataset.project_id = revision.project_id
      JOIN push_quality_dataset_revision_items item
        ON item.revision_id = revision.id
     WHERE revision.id = NEW.dataset_revision_id
       AND revision.project_id = NEW.project_id
       AND revision.dataset_id = NEW.dataset_id
       AND revision.purpose = 'CALIBRATION'
       AND dataset.purpose = 'CALIBRATION'
       AND revision.content_sha256 = NEW.dataset_content_hash
     GROUP BY revision.id, revision.item_count
    HAVING count(*) = revision.item_count;
    IF actual_lineage_digest IS NULL
       OR actual_lineage_digest <> NEW.item_lineage_digest THEN
        RAISE EXCEPTION 'Annotation pilot requires exact CALIBRATION revision lineage'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_versions version
         WHERE version.id = NEW.candidate_version_id
           AND version.evaluator_code = NEW.evaluator_code
           AND version.version_number = NEW.candidate_version_number
           AND version.content_digest = NEW.candidate_artifact_digest
    ) OR (NEW.mode = 'PAIR' AND NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_versions version
         WHERE version.id = NEW.baseline_version_id
           AND version.evaluator_code = NEW.evaluator_code
           AND version.version_number = NEW.baseline_version_number
           AND version.content_digest = NEW.baseline_artifact_digest
    )) THEN
        RAISE EXCEPTION 'Annotation pilot evaluator version lineage mismatch'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_annotation_pilot_validate
    BEFORE INSERT ON push_evaluator_quality_annotation_pilots
    FOR EACH ROW
    EXECUTE FUNCTION validate_push_evaluator_quality_annotation_pilot_insert();

CREATE FUNCTION validate_push_evaluator_quality_annotation_pilot_slot_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    pilot push_evaluator_quality_annotation_pilots%ROWTYPE;
BEGIN
    IF NEW.status <> 'RESERVED'
       OR NEW.test_run_id IS NOT NULL
       OR NEW.run_profile_publication_id IS NOT NULL
       OR NEW.fencing_token <> 0
       OR NEW.aggregate_revision <> 1
       OR NEW.attempt <> 1 THEN
        RAISE EXCEPTION 'Annotation pilot slot must start RESERVED and unbound'
            USING ERRCODE = '23514';
    END IF;
    SELECT * INTO pilot
      FROM push_evaluator_quality_annotation_pilots source
     WHERE source.id = NEW.pilot_id
       AND source.project_id = NEW.project_id
       AND source.evaluator_code = NEW.evaluator_code
       AND source.policy_version_id = NEW.policy_version_id;
    IF NOT FOUND
       OR NEW.dataset_id <> pilot.dataset_id
       OR NEW.dataset_revision_id <> pilot.dataset_revision_id
       OR NEW.profile_publication_id <> pilot.profile_publication_id
       OR NEW.side = 'CANDIDATE' AND (
           NEW.evaluator_version_id <> pilot.candidate_version_id
           OR NEW.evaluator_version_number <> pilot.candidate_version_number
           OR NEW.artifact_digest <> pilot.candidate_artifact_digest
       )
       OR NEW.side = 'BASELINE' AND (
           pilot.mode <> 'PAIR'
           OR NEW.evaluator_version_id <> pilot.baseline_version_id
           OR NEW.evaluator_version_number <> pilot.baseline_version_number
           OR NEW.artifact_digest <> pilot.baseline_artifact_digest
       ) THEN
        RAISE EXCEPTION 'Annotation pilot slot does not match immutable parent lineage'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_annotation_pilot_slot_validate
    BEFORE INSERT ON push_evaluator_quality_annotation_pilot_slots
    FOR EACH ROW
    EXECUTE FUNCTION validate_push_evaluator_quality_annotation_pilot_slot_insert();

CREATE FUNCTION guard_push_evaluator_quality_annotation_pilot_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_slots INTEGER;
    actual_slots INTEGER;
    baseline_slots INTEGER;
    candidate_slots INTEGER;
BEGIN
    IF OLD.status IN ('READY', 'FAILED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal annotation pilot is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.mode IS DISTINCT FROM OLD.mode
       OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
       OR NEW.policy_content_hash IS DISTINCT FROM OLD.policy_content_hash
       OR NEW.dataset_id IS DISTINCT FROM OLD.dataset_id
       OR NEW.dataset_revision_id IS DISTINCT FROM OLD.dataset_revision_id
       OR NEW.dataset_content_hash IS DISTINCT FROM OLD.dataset_content_hash
       OR NEW.item_lineage_digest IS DISTINCT FROM OLD.item_lineage_digest
       OR NEW.profile_publication_id IS DISTINCT FROM OLD.profile_publication_id
       OR NEW.baseline_version_id IS DISTINCT FROM OLD.baseline_version_id
       OR NEW.baseline_version_number IS DISTINCT FROM OLD.baseline_version_number
       OR NEW.baseline_artifact_digest IS DISTINCT FROM OLD.baseline_artifact_digest
       OR NEW.candidate_version_id IS DISTINCT FROM OLD.candidate_version_id
       OR NEW.candidate_version_number IS DISTINCT FROM OLD.candidate_version_number
       OR NEW.candidate_artifact_digest IS DISTINCT FROM OLD.candidate_artifact_digest
       OR NEW.design_effect IS DISTINCT FROM OLD.design_effect
       OR NEW.expected_usable_fraction IS DISTINCT FROM OLD.expected_usable_fraction
       OR NEW.simulation_replications IS DISTINCT FROM OLD.simulation_replications
       OR NEW.deterministic_seed IS DISTINCT FROM OLD.deterministic_seed
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.correlation_id IS DISTINCT FROM OLD.correlation_id
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation pilot request and lineage are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Annotation pilot revision must advance once'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        OLD.status = 'REQUESTED' AND NEW.status = 'RUN_SLOTS_RESERVED'
        OR OLD.status = 'RUN_SLOTS_RESERVED'
            AND NEW.status IN ('RUNNING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'RUNNING'
            AND NEW.status IN ('AGGREGATING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'AGGREGATING'
            AND NEW.status IN ('READY', 'FAILED', 'CANCELLED')
    ) THEN
        RAISE EXCEPTION 'Invalid annotation pilot transition'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status IN ('RUN_SLOTS_RESERVED', 'RUNNING', 'AGGREGATING', 'READY') THEN
        expected_slots := CASE WHEN NEW.mode = 'PAIR' THEN 2 ELSE 1 END;
        SELECT count(*)::INTEGER,
               count(*) FILTER (WHERE side = 'BASELINE')::INTEGER,
               count(*) FILTER (WHERE side = 'CANDIDATE')::INTEGER
          INTO actual_slots, baseline_slots, candidate_slots
          FROM push_evaluator_quality_annotation_pilot_slots
         WHERE pilot_id = NEW.id;
        IF actual_slots <> expected_slots
           OR candidate_slots <> 1
           OR baseline_slots <> (CASE
               WHEN NEW.mode = 'PAIR' THEN 1 ELSE 0
           END) THEN
            RAISE EXCEPTION 'Annotation pilot has invalid exact slot shape'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    IF NEW.status = 'AGGREGATING' AND EXISTS (
        SELECT 1
          FROM push_evaluator_quality_annotation_pilot_slots slot
         WHERE slot.pilot_id = NEW.id
           AND slot.status <> 'COMPLETED'
    ) THEN
        RAISE EXCEPTION 'Annotation pilot cannot aggregate incomplete slots'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_annotation_pilot_guard
    BEFORE UPDATE ON push_evaluator_quality_annotation_pilots
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_quality_annotation_pilot_update();

CREATE FUNCTION guard_push_evaluator_quality_annotation_pilot_slot_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal annotation pilot slot is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.pilot_id IS DISTINCT FROM OLD.pilot_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
       OR NEW.side IS DISTINCT FROM OLD.side
       OR NEW.dataset_id IS DISTINCT FROM OLD.dataset_id
       OR NEW.dataset_revision_id IS DISTINCT FROM OLD.dataset_revision_id
       OR NEW.profile_publication_id IS DISTINCT FROM OLD.profile_publication_id
       OR NEW.evaluator_version_id IS DISTINCT FROM OLD.evaluator_version_id
       OR NEW.evaluator_version_number IS DISTINCT FROM OLD.evaluator_version_number
       OR NEW.artifact_digest IS DISTINCT FROM OLD.artifact_digest
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation pilot slot request is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.test_run_id IS DISTINCT FROM OLD.test_run_id
       OR NEW.run_profile_publication_id
           IS DISTINCT FROM OLD.run_profile_publication_id THEN
        IF NOT (
            OLD.status = 'RESERVED' AND NEW.status = 'QUEUED'
                AND OLD.test_run_id IS NULL
                AND OLD.run_profile_publication_id IS NULL
                AND NEW.test_run_id IS NOT NULL
                AND NEW.run_profile_publication_id IS NOT NULL
            OR OLD.status = 'FAILED' AND NEW.status = 'RESERVED'
                AND NEW.test_run_id IS NULL
                AND NEW.run_profile_publication_id IS NULL
        ) THEN
            RAISE EXCEPTION 'Annotation pilot run lineage is immutable'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NEW.fencing_token < OLD.fencing_token THEN
        RAISE EXCEPTION 'Annotation pilot slot CAS/fence violation'
            USING ERRCODE = '40001';
    END IF;
    IF NEW.status IN ('QUEUED', 'RUNNING', 'COMPLETED')
       AND NOT EXISTS (
           SELECT 1
             FROM push_evaluator_profile_publications base_publication
             JOIN push_evaluator_profile_publications run_publication
               ON run_publication.id = NEW.run_profile_publication_id
              AND run_publication.project_id = base_publication.project_id
              AND run_publication.profile_id = base_publication.profile_id
             JOIN push_evaluator_template_versions evaluator_version
               ON evaluator_version.id = NEW.evaluator_version_id
              AND evaluator_version.evaluator_code = NEW.evaluator_code
              AND evaluator_version.version_number
                  = NEW.evaluator_version_number
              AND evaluator_version.content_digest = NEW.artifact_digest
             JOIN push_quality_dataset_test_runs run
               ON run.id = NEW.test_run_id
              AND run.project_id = NEW.project_id
              AND run.dataset_id = NEW.dataset_id
              AND run.dataset_revision_id = NEW.dataset_revision_id
              AND run.profile_publication_id = run_publication.id
              AND run.run_plan #>> '{request,profilePublicationId}'
                  = base_publication.id::TEXT
              AND run.run_plan ->> 'publicationId'
                  = run_publication.id::TEXT
             JOIN push_quality_dataset_test_run_bindings run_binding
               ON run_binding.run_id = run.id
              AND run_binding.project_id = run.project_id
              AND run_binding.dataset_id = run.dataset_id
              AND run_binding.dataset_revision_id = run.dataset_revision_id
              AND run_binding.evaluator_code = NEW.evaluator_code
              AND run_binding.evaluator_version_id = NEW.evaluator_version_id
              AND run_binding.evaluator_version_number
                  = NEW.evaluator_version_number
            CROSS JOIN LATERAL jsonb_array_elements(
                  run_publication.evaluator_bindings_json
            ) binding
            WHERE base_publication.id = NEW.profile_publication_id
              AND base_publication.project_id = NEW.project_id
              AND EXISTS (
                  SELECT 1
                    FROM jsonb_array_elements(
                         base_publication.evaluator_bindings_json
                    ) base_binding
                   WHERE base_binding ->> 'evaluatorCode'
                       = NEW.evaluator_code
              )
              AND jsonb_array_length(
                      run_publication.evaluator_bindings_json
                  ) = 1
              AND binding ->> 'evaluatorCode' = NEW.evaluator_code
              AND (binding ->> 'evaluatorVersionId')::UUID
                  = NEW.evaluator_version_id
              AND (binding ->> 'evaluatorVersion')::INTEGER
                  = NEW.evaluator_version_number
              AND binding ->> 'definitionDigest'
                  = run_binding.artifact_digest
       ) THEN
        RAISE EXCEPTION 'Annotation pilot slot publication derivation is not exact'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.status = 'RESERVED' AND NEW.status = 'RESERVED'
            AND NEW.fencing_token = OLD.fencing_token + 1
            AND NEW.lease_owner IS NOT NULL
            AND NEW.lease_expires_at IS NOT NULL
        OR OLD.status = 'RESERVED'
            AND NEW.status IN ('QUEUED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'QUEUED'
            AND NEW.status IN ('RUNNING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'RUNNING'
            AND NEW.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'FAILED' AND NEW.status = 'RESERVED'
            AND NEW.attempt = OLD.attempt + 1
            AND NEW.test_run_id IS NULL
            AND NEW.run_profile_publication_id IS NULL
            AND NEW.failure_code IS NULL
        OR OLD.status = 'FAILED' AND NEW.status = 'CANCELLED'
    ) THEN
        RAISE EXCEPTION 'Invalid annotation pilot slot transition'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'COMPLETED' AND NOT EXISTS (
        SELECT 1
          FROM push_quality_dataset_test_runs run
          JOIN push_quality_dataset_test_run_bindings binding
            ON binding.run_id = run.id
           AND binding.project_id = run.project_id
           AND binding.dataset_id = run.dataset_id
           AND binding.dataset_revision_id = run.dataset_revision_id
         WHERE run.id = NEW.test_run_id
           AND run.project_id = NEW.project_id
           AND run.dataset_id = NEW.dataset_id
           AND run.dataset_revision_id = NEW.dataset_revision_id
           AND run.profile_publication_id = NEW.run_profile_publication_id
           AND run.run_plan #>> '{request,profilePublicationId}'
               = NEW.profile_publication_id::TEXT
           AND run.run_plan ->> 'publicationId'
               = NEW.run_profile_publication_id::TEXT
           AND run.status = 'COMPLETED'
           AND binding.evaluator_code = NEW.evaluator_code
           AND binding.evaluator_version_id = NEW.evaluator_version_id
           AND binding.evaluator_version_number = NEW.evaluator_version_number
    ) THEN
        RAISE EXCEPTION 'Completed annotation pilot slot lacks exact lineage'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_annotation_pilot_slot_guard
    BEFORE UPDATE ON push_evaluator_quality_annotation_pilot_slots
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_quality_annotation_pilot_slot_update();

ALTER TABLE push_quality_annotation_batches
    ADD COLUMN pilot_snapshot_id UUID,
    ADD CONSTRAINT fk_push_quality_annotation_batch_pilot_scope
        FOREIGN KEY (
            pilot_snapshot_id, project_id, evaluator_code, policy_version_id
        ) REFERENCES push_evaluator_quality_annotation_pilots(
            id, project_id, evaluator_code, policy_version_id
        ) ON DELETE RESTRICT;

-- V746 froze pilot fields before a durable pilot resource existed.  Permit
-- exactly one legacy DRAFT binding; the separate V752 binding trigger below
-- proves that every supplied field comes from the exact READY pilot.
CREATE OR REPLACE FUNCTION guard_push_quality_annotation_pilot_retention_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF (
        NEW.pilot_snapshot IS DISTINCT FROM OLD.pilot_snapshot
        OR NEW.pilot_hash IS DISTINCT FROM OLD.pilot_hash
        OR NEW.sample_size_method IS DISTINCT FROM OLD.sample_size_method
        OR NEW.sample_size_calculated_at
            IS DISTINCT FROM OLD.sample_size_calculated_at
    ) AND NOT (
        OLD.status = 'DRAFT'
        AND OLD.pilot_snapshot_id IS NULL
        AND OLD.pilot_snapshot IS NULL
        AND OLD.pilot_hash IS NULL
        AND OLD.sample_size_method IS NULL
        AND OLD.sample_size_calculated_at IS NULL
        AND NEW.pilot_snapshot_id IS NOT NULL
        AND NEW.pilot_snapshot IS NOT NULL
        AND NEW.pilot_hash IS NOT NULL
        AND NEW.sample_size_method IS NOT NULL
        AND NEW.sample_size_calculated_at IS NOT NULL
    ) THEN
        RAISE EXCEPTION 'Annotation pilot fields are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.raw_content_retention_until
        IS DISTINCT FROM OLD.raw_content_retention_until THEN
        RAISE EXCEPTION 'Annotation retention deadline is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.retention_hold_active = FALSE
       AND NEW.retention_hold_active = TRUE THEN
        RAISE EXCEPTION 'Released annotation retention hold cannot be restored in place'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.retention_hold_active = TRUE
       AND NEW.retention_hold_active = FALSE
       AND (
           OLD.raw_content_retention_until IS NULL
           OR OLD.raw_content_retention_until > CURRENT_TIMESTAMP
       ) THEN
        RAISE EXCEPTION 'Raw-content audit retention window is still active'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.retention_hold_active = TRUE
       AND NEW.retention_hold_active = FALSE
       AND EXISTS (
           SELECT 1
             FROM (
                 SELECT comparison_id, project_id, dataset_revision_id
                   FROM push_evaluator_quality_comparison_evidence_refs
                 UNION
                 SELECT comparison_id, project_id, dataset_revision_id
                   FROM push_evaluator_quality_comparison_slices
             ) evidence
             JOIN push_evaluator_quality_decisions decision
               ON decision.comparison_id = evidence.comparison_id
              AND decision.project_id = evidence.project_id
              AND decision.verdict = 'APPROVED'
            WHERE evidence.project_id = OLD.project_id
              AND evidence.dataset_revision_id = OLD.published_revision_id
              AND NOT EXISTS (
                  SELECT 1
                    FROM push_evaluator_quality_decisions revoked
                   WHERE revoked.comparison_id = decision.comparison_id
                     AND revoked.project_id = decision.project_id
                     AND revoked.verdict = 'REVOKED'
                     AND revoked.decided_at > decision.decided_at
              )
       ) THEN
        RAISE EXCEPTION 'Active approval evidence must retain raw content'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_annotation_batch_pilot_binding()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    pilot push_evaluator_quality_annotation_pilots%ROWTYPE;
BEGIN
    IF TG_OP = 'UPDATE'
       AND NEW.pilot_snapshot_id IS DISTINCT FROM OLD.pilot_snapshot_id
       AND NOT (
           OLD.status = 'DRAFT'
           AND OLD.pilot_snapshot_id IS NULL
           AND NEW.pilot_snapshot_id IS NOT NULL
       ) THEN
        RAISE EXCEPTION 'Annotation batch pilot binding is immutable'
            USING ERRCODE = '23514';
    END IF;

    -- Historical pre-V752 batches remain readable.  No new batch and no DRAFT
    -- freeze may proceed without a server-derived READY pilot.
    IF NEW.pilot_snapshot_id IS NULL THEN
        IF TG_OP = 'INSERT'
           OR (TG_OP = 'UPDATE' AND OLD.status = 'DRAFT'
               AND NEW.status NOT IN ('DRAFT', 'CANCELLED')) THEN
            RAISE EXCEPTION 'READY annotation pilot snapshot is required'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    SELECT * INTO pilot
      FROM push_evaluator_quality_annotation_pilots source
     WHERE source.id = NEW.pilot_snapshot_id
       AND source.project_id = NEW.project_id
       AND source.evaluator_code = NEW.evaluator_code
       AND source.policy_version_id = NEW.policy_version_id;
    IF NOT FOUND
       OR pilot.status <> 'READY'
       OR pilot.ready_snapshot IS NULL
       OR pilot.snapshot_hash IS NULL
       OR NEW.pilot_snapshot IS DISTINCT FROM pilot.ready_snapshot
       OR NEW.pilot_hash IS DISTINCT FROM pilot.snapshot_hash
       OR NEW.sample_size_method IS DISTINCT FROM pilot.sample_size_method
       OR NEW.sample_size_calculated_at IS DISTINCT FROM pilot.ready_at
       OR NEW.target_size IS DISTINCT FROM pilot.target_size THEN
        RAISE EXCEPTION 'Annotation batch pilot snapshot is not READY or lineage-bound'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_annotation_batch_pilot_binding
    BEFORE INSERT OR UPDATE ON push_quality_annotation_batches
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_quality_annotation_batch_pilot_binding();

REVOKE ALL ON TABLE push_evaluator_quality_annotation_pilots FROM PUBLIC;
REVOKE ALL ON TABLE push_evaluator_quality_annotation_pilot_slots FROM PUBLIC;

DO $annotation_pilot_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON TABLE push_evaluator_quality_annotation_pilots
            FROM qa_runtime;
        REVOKE ALL ON TABLE push_evaluator_quality_annotation_pilot_slots
            FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_evaluator_quality_annotation_pilots,
            push_evaluator_quality_annotation_pilot_slots
        TO qa_runtime;
        GRANT UPDATE (
            status, ready_snapshot, snapshot_hash, sample_size_method,
            target_size, observed_size, remaining_size, aggregate_revision,
            failure_code, updated_at, ready_at
        ) ON TABLE push_evaluator_quality_annotation_pilots TO qa_runtime;
        GRANT UPDATE (
            status, test_run_id, run_profile_publication_id,
            lease_owner, lease_expires_at,
            fencing_token, aggregate_revision, attempt, failure_code, updated_at
        ) ON TABLE push_evaluator_quality_annotation_pilot_slots TO qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_evaluator_quality_annotation_pilot_insert()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_evaluator_quality_annotation_pilot_slot_insert()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            guard_push_evaluator_quality_annotation_pilot_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            guard_push_evaluator_quality_annotation_pilot_slot_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            guard_push_quality_annotation_batch_pilot_binding()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            guard_push_quality_annotation_pilot_retention_update()
            FROM qa_runtime;
    END IF;
END
$annotation_pilot_runtime_acl$;

REVOKE ALL ON FUNCTION
    validate_push_evaluator_quality_annotation_pilot_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION
    validate_push_evaluator_quality_annotation_pilot_slot_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION
    guard_push_evaluator_quality_annotation_pilot_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION
    guard_push_evaluator_quality_annotation_pilot_slot_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION
    guard_push_quality_annotation_batch_pilot_binding() FROM PUBLIC;
REVOKE ALL ON FUNCTION
    guard_push_quality_annotation_pilot_retention_update() FROM PUBLIC;

COMMENT ON TABLE push_evaluator_quality_annotation_pilots IS
    'Immutable server-authoritative CALIBRATION replay and sample-size snapshot; PAIR has two exact slots and INITIAL_BASELINE one candidate slot.';
COMMENT ON COLUMN push_quality_annotation_batches.pilot_snapshot_id IS
    'READY immutable server-derived pilot authority used to create and freeze this annotation batch; null only for pre-V752 history.';
