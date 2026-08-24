-- Admit one independent Golden corpus into the existing blind annotation
-- workflow without weakening the production-monitoring pilot contract.
-- Golden queues are lineage-bound to an exact program, evaluator plan and
-- source item.  Their per-evaluator batches are evidence only: the Golden
-- program remains the sole owner of the eventual unified HELD_OUT revision.

ALTER TABLE push_quality_annotation_batches
    ADD COLUMN golden_program_id UUID,
    ADD COLUMN golden_evaluator_plan_id UUID,
    ADD CONSTRAINT uq_push_quality_annotation_batch_golden_scope
        UNIQUE (id, golden_program_id, project_id, evaluator_code),
    ADD CONSTRAINT fk_push_quality_annotation_batch_golden_program
        FOREIGN KEY (golden_program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_annotation_batch_golden_plan
        FOREIGN KEY (
            golden_evaluator_plan_id, golden_program_id,
            project_id, evaluator_code
        ) REFERENCES push_quality_golden_evaluator_plans(
            id, program_id, project_id, evaluator_code
        ) ON DELETE RESTRICT;

CREATE UNIQUE INDEX uq_push_quality_annotation_batch_golden_plan
    ON push_quality_annotation_batches(golden_evaluator_plan_id)
    WHERE golden_evaluator_plan_id IS NOT NULL;

ALTER TABLE push_quality_golden_evaluator_plans
    ADD CONSTRAINT ck_push_quality_golden_plan_planned_unbound_v759 CHECK (
        status <> 'PLANNED' OR annotation_batch_id IS NULL
    );

ALTER TABLE push_quality_annotation_batches
    DROP CONSTRAINT ck_push_quality_annotation_batch_values,
    ADD CONSTRAINT ck_push_quality_annotation_batch_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND source_type IN ('PRODUCTION_MONITORING', 'GOLDEN_HELD_OUT')
        AND status IN (
            'DRAFT', 'FRAME_FROZEN', 'SCREENING', 'SAMPLING',
            'LABELING', 'ADJUDICATING', 'READY_TO_PUBLISH',
            'PUBLISHED', 'CANCELLED'
        )
        AND aggregate_revision > 0
        AND selected_size >= 0
        AND adjudicated_size BETWEEN 0 AND selected_size
        AND (target_size IS NULL OR target_size > 0)
        AND (remaining_labels IS NULL OR remaining_labels >= 0)
        AND btrim(retention_policy_version) <> ''
        AND btrim(created_by) <> ''
        AND updated_at >= created_at
        AND (
            sampling_frame_snapshot IS NULL
            OR jsonb_typeof(sampling_frame_snapshot) = 'object'
        )
        AND (
            selected_sample_manifest IS NULL
            OR jsonb_typeof(selected_sample_manifest) = 'object'
        )
        AND ((sampling_frame_hash IS NULL)
            = (sampling_frame_snapshot IS NULL))
        AND ((selected_sample_hash IS NULL)
            = (selected_sample_manifest IS NULL))
        AND (sampling_frame_hash IS NULL
            OR sampling_frame_hash ~ '^[0-9a-f]{64}$')
        AND (selected_sample_hash IS NULL
            OR selected_sample_hash ~ '^[0-9a-f]{64}$')
        AND (sampling_design_digest IS NULL
            OR sampling_design_digest ~ '^[0-9a-f]{64}$')
        AND (status <> 'PUBLISHED' OR published_revision_id IS NOT NULL)
        AND (
            source_type = 'PRODUCTION_MONITORING'
            AND golden_program_id IS NULL
            AND golden_evaluator_plan_id IS NULL
            OR source_type = 'GOLDEN_HELD_OUT'
            AND golden_program_id IS NOT NULL
            AND golden_evaluator_plan_id IS NOT NULL
            AND pilot_snapshot_id IS NULL
            AND pilot_snapshot IS NULL
            AND pilot_hash IS NULL
            AND sample_size_method IS NULL
            AND sample_size_calculated_at IS NULL
            AND correction_of_batch_id IS NULL
            AND correction_of_dataset_id IS NULL
            AND correction_of_revision_id IS NULL
            AND correction_reason IS NULL
            AND published_dataset_id IS NULL
            AND published_revision_id IS NULL
        )
    );

-- Golden source artifacts live in a separate encrypted namespace and cannot
-- point at an operational run.  The application store validates the same
-- coordinate before decrypting it.
ALTER TABLE push_quality_golden_source_items
    ADD CONSTRAINT ck_push_quality_golden_source_locator_v759 CHECK (
        encrypted_artifact_locator = concat(
            'pushquality://projects/', project_id::TEXT,
            '/golden/', program_id::TEXT,
            '/source/', id::TEXT
        )
    );

ALTER TABLE push_quality_annotation_units
    ADD COLUMN golden_program_id UUID,
    ADD COLUMN golden_source_item_id UUID,
    ALTER COLUMN source_run_id DROP NOT NULL,
    ALTER COLUMN source_row_id DROP NOT NULL,
    ALTER COLUMN source_row_number DROP NOT NULL,
    DROP CONSTRAINT uq_push_quality_annotation_unit_source,
    DROP CONSTRAINT ck_push_quality_annotation_unit_values,
    ADD CONSTRAINT fk_push_quality_annotation_unit_golden_batch
        FOREIGN KEY (
            batch_id, golden_program_id, project_id, evaluator_code
        ) REFERENCES push_quality_annotation_batches(
            id, golden_program_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_annotation_unit_golden_source
        FOREIGN KEY (golden_source_item_id, golden_program_id, project_id)
        REFERENCES push_quality_golden_source_items(id, program_id, project_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT ck_push_quality_annotation_unit_values CHECK (
        ordinal > 0
        AND frozen_input_hash ~ '^[0-9a-f]{64}$'
        AND btrim(stratum) <> ''
        AND inclusion_probability > 0
        AND inclusion_probability <= 1
        AND btrim(sampling_unit_id) <> ''
        AND btrim(cluster_id) <> ''
        AND sampling_stage > 0
        AND assignment_state IN (
            'AVAILABLE', 'CLAIMED', 'DOUBLE_SUBMITTED',
            'DISAGREEMENT', 'ADJUDICATED'
        )
        AND (
            golden_source_item_id IS NULL
            AND golden_program_id IS NULL
            AND source_run_id IS NOT NULL
            AND source_row_id IS NOT NULL
            AND source_row_number IS NOT NULL
            AND source_row_number > 0
            OR golden_source_item_id IS NOT NULL
            AND golden_program_id IS NOT NULL
            AND source_run_id IS NULL
            AND source_row_id IS NULL
            AND source_row_number IS NULL
        )
    );

CREATE UNIQUE INDEX uq_push_quality_annotation_unit_production_source_v759
    ON push_quality_annotation_units(batch_id, source_run_id, source_row_id)
    WHERE golden_source_item_id IS NULL;

CREATE UNIQUE INDEX uq_push_quality_annotation_unit_golden_source_v759
    ON push_quality_annotation_units(batch_id, golden_source_item_id)
    WHERE golden_source_item_id IS NOT NULL;

CREATE OR REPLACE FUNCTION guard_push_quality_annotation_batch_pilot_binding()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    pilot push_evaluator_quality_annotation_pilots%ROWTYPE;
BEGIN
    IF NEW.source_type = 'GOLDEN_HELD_OUT' THEN
        IF NEW.pilot_snapshot_id IS NOT NULL
           OR NEW.pilot_snapshot IS NOT NULL
           OR NEW.pilot_hash IS NOT NULL
           OR NEW.sample_size_method IS NOT NULL
           OR NEW.sample_size_calculated_at IS NOT NULL THEN
            RAISE EXCEPTION 'Golden annotation batch cannot use model-derived pilot evidence'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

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

    -- Historical pre-V752 production batches remain readable.  No new batch
    -- and no DRAFT freeze may proceed without a server-derived READY pilot.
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

CREATE FUNCTION validate_push_quality_golden_batch_insert_v759()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program push_quality_golden_programs%ROWTYPE;
    plan push_quality_golden_evaluator_plans%ROWTYPE;
    expected_design_digest CHAR(64);
BEGIN
    IF NEW.source_type <> 'GOLDEN_HELD_OUT' THEN
        RETURN NEW;
    END IF;

    SELECT * INTO program
      FROM push_quality_golden_programs source
     WHERE source.id = NEW.golden_program_id
       AND source.project_id = NEW.project_id;
    SELECT * INTO plan
      FROM push_quality_golden_evaluator_plans source
     WHERE source.id = NEW.golden_evaluator_plan_id
       AND source.program_id = NEW.golden_program_id
       AND source.project_id = NEW.project_id
       AND source.evaluator_code = NEW.evaluator_code;
    expected_design_digest := encode(digest(convert_to(
        'golden-held-out-all-eligible-v1:' || program.id::TEXT || ':'
        || plan.id::TEXT || ':' || program.source_manifest_hash,
        'UTF8'
    ), 'sha256'), 'hex');

    IF program.id IS NULL
       OR program.status NOT IN ('CORPUS_FROZEN', 'LABELING')
       OR program.source_item_count IS NULL
       OR program.source_manifest IS NULL
       OR program.source_manifest_hash IS NULL
       OR plan.id IS NULL
       OR plan.status <> 'PLANNED'
       OR plan.policy_version_id IS DISTINCT FROM NEW.policy_version_id
       OR NEW.status <> 'LABELING'
       OR NEW.aggregate_revision <> 1
       OR NEW.target_size IS DISTINCT FROM program.source_item_count
       OR NEW.selected_size IS DISTINCT FROM program.source_item_count
       OR NEW.adjudicated_size <> 0
       OR NEW.remaining_labels IS DISTINCT FROM program.source_item_count
       OR NEW.sampling_frame_snapshot IS DISTINCT FROM program.source_manifest
       OR NEW.sampling_frame_hash IS DISTINCT FROM program.source_manifest_hash
       OR NEW.selected_sample_manifest IS DISTINCT FROM program.source_manifest
       OR NEW.selected_sample_hash IS DISTINCT FROM program.source_manifest_hash
       OR NEW.sampling_design_digest IS DISTINCT FROM expected_design_digest
       OR NEW.sampling_seed IS NOT NULL
       OR NEW.retention_policy_version
            IS DISTINCT FROM 'push-quality-golden-held-out-retention-v1'
       OR NEW.raw_content_retention_until IS NOT NULL
       OR NOT NEW.retention_hold_active
       OR NEW.updated_at IS DISTINCT FROM NEW.created_at THEN
        RAISE EXCEPTION 'Golden annotation batch is not exact corpus-bound LABELING evidence'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_batch_insert_v759
    BEFORE INSERT ON push_quality_annotation_batches
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_batch_insert_v759();

CREATE FUNCTION validate_push_quality_golden_unit_insert_v759()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.golden_source_item_id IS NULL THEN
        RETURN NEW;
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_annotation_batches batch
          JOIN push_quality_golden_source_items source
            ON source.id = NEW.golden_source_item_id
           AND source.program_id = batch.golden_program_id
           AND source.project_id = batch.project_id
         WHERE batch.id = NEW.batch_id
           AND batch.project_id = NEW.project_id
           AND batch.evaluator_code = NEW.evaluator_code
           AND batch.source_type = 'GOLDEN_HELD_OUT'
           AND batch.status = 'LABELING'
           AND source.eligibility_status = 'ELIGIBLE'
           AND source.content_sha256 = NEW.frozen_input_hash
           AND source.ordinal = NEW.ordinal
           AND NEW.inclusion_probability = 1
           AND NEW.sampling_stage = 1
           AND NEW.sampling_unit_id = source.id::TEXT
           AND NEW.cluster_id = source.id::TEXT
    ) THEN
        RAISE EXCEPTION 'Golden annotation unit is not an exact eligible source item'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_unit_insert_v759
    BEFORE INSERT ON push_quality_annotation_units
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_unit_insert_v759();

CREATE OR REPLACE FUNCTION guard_push_quality_annotation_unit_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.batch_id IS DISTINCT FROM OLD.batch_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.source_run_id IS DISTINCT FROM OLD.source_run_id
       OR NEW.source_row_id IS DISTINCT FROM OLD.source_row_id
       OR NEW.source_row_number IS DISTINCT FROM OLD.source_row_number
       OR NEW.golden_program_id IS DISTINCT FROM OLD.golden_program_id
       OR NEW.golden_source_item_id IS DISTINCT FROM OLD.golden_source_item_id
       OR NEW.ordinal IS DISTINCT FROM OLD.ordinal
       OR NEW.frozen_input_hash IS DISTINCT FROM OLD.frozen_input_hash
       OR NEW.stratum IS DISTINCT FROM OLD.stratum
       OR NEW.inclusion_probability IS DISTINCT FROM OLD.inclusion_probability
       OR NEW.sampling_unit_id IS DISTINCT FROM OLD.sampling_unit_id
       OR NEW.cluster_id IS DISTINCT FROM OLD.cluster_id
       OR NEW.sampling_stage IS DISTINCT FROM OLD.sampling_stage
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation unit sampling lineage is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.assignment_state = 'ADJUDICATED' THEN
        RAISE EXCEPTION 'Adjudicated annotation unit is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.assignment_state = 'AVAILABLE'
            AND NEW.assignment_state = 'CLAIMED'
        OR OLD.assignment_state = 'CLAIMED'
            AND NEW.assignment_state IN ('DOUBLE_SUBMITTED', 'AVAILABLE')
        OR OLD.assignment_state = 'DOUBLE_SUBMITTED'
            AND NEW.assignment_state IN ('DISAGREEMENT', 'ADJUDICATED')
        OR OLD.assignment_state = 'DISAGREEMENT'
            AND NEW.assignment_state = 'ADJUDICATED'
    ) THEN
        RAISE EXCEPTION 'Invalid annotation unit transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_assignment_v759()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    batch push_quality_annotation_batches%ROWTYPE;
    actor_uuid UUID;
BEGIN
    SELECT * INTO batch
      FROM push_quality_annotation_batches source
     WHERE source.id = NEW.batch_id
       AND source.project_id = NEW.project_id
       AND source.evaluator_code = NEW.evaluator_code;
    IF batch.source_type <> 'GOLDEN_HELD_OUT' THEN
        RETURN NEW;
    END IF;
    BEGIN
        actor_uuid := NEW.actor_id::UUID;
    EXCEPTION WHEN invalid_text_representation THEN
        RAISE EXCEPTION 'Golden annotation actor must have a durable user identity'
            USING ERRCODE = '23514';
    END;
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_program_participants participant
          JOIN project_memberships membership
            ON membership.id = participant.membership_id
           AND membership.project_id = participant.project_id
           AND membership.user_id = participant.participant_user_id
           AND membership.revoked_at IS NULL
         WHERE participant.program_id = batch.golden_program_id
           AND participant.project_id = batch.project_id
           AND participant.participant_user_id = actor_uuid
           AND participant.participant_role = NEW.assignment_role
           AND participant.revoked_at IS NULL
           AND push_quality_golden_role_allowed_v758(
               participant.participant_user_id,
               participant.participant_role
           )
    ) THEN
        RAISE EXCEPTION 'Golden assignment requires the exact active program role'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_assignment_v759
    BEFORE INSERT ON push_quality_annotation_assignments
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_assignment_v759();

-- Every Golden batch must contain the full frozen shared corpus exactly once.
-- The check is deferred because the batch and its units are inserted in one
-- transaction.
CREATE FUNCTION check_push_quality_golden_batch_units_v759()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.source_type <> 'GOLDEN_HELD_OUT' THEN
        RETURN NULL;
    END IF;
    IF (
        SELECT count(*)
          FROM push_quality_annotation_units unit
         WHERE unit.batch_id = NEW.id
           AND unit.project_id = NEW.project_id
           AND unit.evaluator_code = NEW.evaluator_code
    ) <> NEW.selected_size
       OR EXISTS (
           SELECT 1
             FROM push_quality_golden_source_items source
            WHERE source.program_id = NEW.golden_program_id
              AND source.project_id = NEW.project_id
              AND source.eligibility_status = 'ELIGIBLE'
              AND NOT EXISTS (
                  SELECT 1
                    FROM push_quality_annotation_units unit
                   WHERE unit.batch_id = NEW.id
                     AND unit.project_id = NEW.project_id
                     AND unit.golden_program_id = source.program_id
                     AND unit.golden_source_item_id = source.id
              )
       )
       OR EXISTS (
           SELECT 1
             FROM push_quality_annotation_units unit
        LEFT JOIN push_quality_golden_source_items source
               ON source.id = unit.golden_source_item_id
              AND source.program_id = unit.golden_program_id
              AND source.project_id = unit.project_id
              AND source.eligibility_status = 'ELIGIBLE'
            WHERE unit.batch_id = NEW.id
              AND unit.project_id = NEW.project_id
              AND source.id IS NULL
       ) THEN
        RAISE EXCEPTION 'Golden annotation batch does not contain the exact frozen corpus'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_quality_golden_batch_units_v759
    AFTER INSERT ON push_quality_annotation_batches
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_push_quality_golden_batch_units_v759();

CREATE FUNCTION validate_push_quality_golden_labeling_start_v759()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status = 'CORPUS_FROZEN' AND NEW.status = 'LABELING'
       AND (
           (SELECT count(*)
              FROM push_quality_golden_evaluator_plans plan
             WHERE plan.program_id = NEW.id
               AND plan.project_id = NEW.project_id
               AND plan.status = 'LABELING'
               AND plan.annotation_batch_id IS NOT NULL
           ) <> NEW.expected_evaluator_count
           OR EXISTS (
               SELECT 1
                 FROM push_quality_golden_evaluator_plans plan
            LEFT JOIN push_quality_annotation_batches batch
                   ON batch.id = plan.annotation_batch_id
                  AND batch.project_id = plan.project_id
                  AND batch.evaluator_code = plan.evaluator_code
                  AND batch.golden_program_id = plan.program_id
                  AND batch.golden_evaluator_plan_id = plan.id
                  AND batch.source_type = 'GOLDEN_HELD_OUT'
                  AND batch.status = 'LABELING'
                WHERE plan.program_id = NEW.id
                  AND plan.project_id = NEW.project_id
                  AND batch.id IS NULL
           )
       ) THEN
        RAISE EXCEPTION 'Golden labeling requires one exact queue for every evaluator plan'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_labeling_start_v759
    BEFORE UPDATE ON push_quality_golden_programs
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_labeling_start_v759();

CREATE OR REPLACE FUNCTION guard_push_quality_golden_plan_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program_status VARCHAR(32);
BEGIN
    SELECT status INTO program_status
      FROM push_quality_golden_programs
     WHERE id = OLD.program_id AND project_id = OLD.project_id;
    IF program_status IN ('READY_TO_PUBLISH', 'PUBLISHED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Golden evaluator plan is frozen by program status'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.evaluator_version_id IS DISTINCT FROM OLD.evaluator_version_id
       OR NEW.evaluator_version_number IS DISTINCT FROM OLD.evaluator_version_number
       OR NEW.content_digest IS DISTINCT FROM OLD.content_digest
       OR NEW.prompt_digest IS DISTINCT FROM OLD.prompt_digest
       OR NEW.profile_binding_snapshot IS DISTINCT FROM OLD.profile_binding_snapshot
       OR NEW.profile_binding_hash IS DISTINCT FROM OLD.profile_binding_hash
       OR NEW.system_risk_mode IS DISTINCT FROM OLD.system_risk_mode
       OR NEW.initial_target IS DISTINCT FROM OLD.initial_target
       OR NEW.maximum_target IS DISTINCT FROM OLD.maximum_target
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Golden evaluator plan identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF program_status <> 'DRAFT' AND (
        NEW.qa_risk_mode IS DISTINCT FROM OLD.qa_risk_mode
        OR NEW.risk_decision_rationale IS DISTINCT FROM OLD.risk_decision_rationale
    ) THEN
        RAISE EXCEPTION 'Golden evaluator risk decision is frozen with the registry'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Golden evaluator plan revision must advance once'
            USING ERRCODE = '40001';
    END IF;
    IF NEW.status = 'PLANNED' AND NEW.annotation_batch_id IS NOT NULL THEN
        RAISE EXCEPTION 'PLANNED Golden evaluator cannot bind an annotation queue'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        NEW.status = OLD.status
        OR OLD.status = 'PLANNED'
           AND NEW.status IN ('LABELING', 'BLOCKED')
        OR OLD.status = 'LABELING'
           AND NEW.status IN ('READY', 'INSUFFICIENT_EVIDENCE', 'BLOCKED')
        OR OLD.status = 'INSUFFICIENT_EVIDENCE'
           AND NEW.status IN ('LABELING', 'BLOCKED')
        OR OLD.status = 'BLOCKED'
           AND NEW.status = 'PLANNED' AND program_status = 'DRAFT'
    ) THEN
        RAISE EXCEPTION 'Invalid Golden evaluator plan transition'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'PLANNED' AND NEW.status = 'LABELING'
       AND (
           program_status <> 'CORPUS_FROZEN'
           OR OLD.annotation_batch_id IS NOT NULL
           OR NEW.annotation_batch_id IS NULL
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_annotation_batches batch
                WHERE batch.id = NEW.annotation_batch_id
                  AND batch.project_id = NEW.project_id
                  AND batch.evaluator_code = NEW.evaluator_code
                  AND batch.golden_program_id = NEW.program_id
                  AND batch.golden_evaluator_plan_id = NEW.id
                  AND batch.source_type = 'GOLDEN_HELD_OUT'
                  AND batch.status = 'LABELING'
           )
       ) THEN
        RAISE EXCEPTION 'Golden evaluator plan requires its exact closed labeling queue'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status <> 'PLANNED'
       AND NEW.annotation_batch_id IS DISTINCT FROM OLD.annotation_batch_id THEN
        RAISE EXCEPTION 'Golden evaluator annotation queue binding is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'READY' AND NOT EXISTS (
        SELECT 1
          FROM push_quality_annotation_batches batch
         WHERE batch.id = NEW.annotation_batch_id
           AND batch.project_id = NEW.project_id
           AND batch.evaluator_code = NEW.evaluator_code
           AND batch.golden_program_id = NEW.program_id
           AND batch.golden_evaluator_plan_id = NEW.id
           AND batch.source_type = 'GOLDEN_HELD_OUT'
           AND batch.status = 'READY_TO_PUBLISH'
           AND batch.selected_size = NEW.labeled_count
           AND batch.adjudicated_size = NEW.labeled_count
    ) THEN
        RAISE EXCEPTION 'READY Golden evaluator requires its complete closed annotation queue'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION guard_push_quality_annotation_batch_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('PUBLISHED', 'CANCELLED') THEN
        IF (to_jsonb(NEW) - 'retention_hold_active')
            IS NOT DISTINCT FROM
           (to_jsonb(OLD) - 'retention_hold_active') THEN
            RETURN NEW;
        END IF;
        RAISE EXCEPTION 'Terminal annotation batch is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
       OR NEW.source_type IS DISTINCT FROM OLD.source_type
       OR NEW.golden_program_id IS DISTINCT FROM OLD.golden_program_id
       OR NEW.golden_evaluator_plan_id
            IS DISTINCT FROM OLD.golden_evaluator_plan_id
       OR NEW.retention_policy_version IS DISTINCT FROM OLD.retention_policy_version
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation batch identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status <> 'DRAFT'
       AND (
           NEW.sampling_frame_snapshot IS DISTINCT FROM OLD.sampling_frame_snapshot
           OR NEW.sampling_frame_hash IS DISTINCT FROM OLD.sampling_frame_hash
       ) THEN
        RAISE EXCEPTION 'Frozen annotation frame is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status IN (
        'LABELING', 'ADJUDICATING', 'READY_TO_PUBLISH'
    ) AND (
        NEW.selected_sample_manifest IS DISTINCT FROM OLD.selected_sample_manifest
        OR NEW.selected_sample_hash IS DISTINCT FROM OLD.selected_sample_hash
        OR NEW.sampling_design_digest IS DISTINCT FROM OLD.sampling_design_digest
        OR NEW.selected_size IS DISTINCT FROM OLD.selected_size
    ) THEN
        RAISE EXCEPTION 'Selected probability sample is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Annotation batch revision must advance once'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.status = 'DRAFT'
            AND NEW.status IN ('FRAME_FROZEN', 'CANCELLED')
        OR OLD.status = 'FRAME_FROZEN'
            AND NEW.status IN ('SCREENING', 'CANCELLED')
        OR OLD.status = 'SCREENING'
            AND NEW.status IN ('SAMPLING', 'CANCELLED')
        OR OLD.status = 'SAMPLING'
            AND NEW.status IN ('LABELING', 'CANCELLED')
        OR OLD.status = 'LABELING'
            AND NEW.status IN ('ADJUDICATING', 'READY_TO_PUBLISH', 'CANCELLED')
        OR OLD.status = 'ADJUDICATING'
            AND NEW.status IN ('READY_TO_PUBLISH', 'CANCELLED')
        OR OLD.status = 'READY_TO_PUBLISH'
            AND NEW.status IN ('PUBLISHED', 'CANCELLED')
    ) THEN
        RAISE EXCEPTION 'Invalid annotation batch transition'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'READY_TO_PUBLISH'
       AND OLD.status IN ('LABELING', 'ADJUDICATING')
       AND (
           NEW.selected_size IS NULL
           OR NEW.adjudicated_size IS DISTINCT FROM NEW.selected_size
           OR (
               SELECT count(*)
                 FROM push_quality_annotation_units unit
                WHERE unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
           ) <> NEW.selected_size
           OR EXISTS (
               SELECT 1
                 FROM push_quality_annotation_units unit
                WHERE unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
                  AND unit.assignment_state <> 'ADJUDICATED'
           )
       ) THEN
        RAISE EXCEPTION 'Annotation batch requires a complete adjudicated oracle before publication'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'READY_TO_PUBLISH' AND NEW.status = 'PUBLISHED' THEN
        IF OLD.source_type = 'GOLDEN_HELD_OUT' THEN
            RAISE EXCEPTION 'Golden annotation queues cannot publish separate dataset revisions'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.published_revision_id IS NULL
           OR NEW.published_dataset_id IS NULL
           OR NEW.selected_size IS NULL
           OR NEW.adjudicated_size IS DISTINCT FROM NEW.selected_size
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_dataset_revisions revision
                 JOIN push_quality_datasets dataset
                   ON dataset.id = revision.dataset_id
                  AND dataset.project_id = revision.project_id
                  AND dataset.purpose = 'PRODUCTION_MONITORING'
                WHERE revision.id = NEW.published_revision_id
                  AND revision.project_id = NEW.project_id
                  AND revision.dataset_id = NEW.published_dataset_id
                  AND revision.purpose = 'PRODUCTION_MONITORING'
           )
           OR (
               SELECT count(*)
                 FROM push_quality_dataset_revision_items revision_item
                WHERE revision_item.revision_id = NEW.published_revision_id
                  AND revision_item.project_id = NEW.project_id
                  AND revision_item.dataset_id = NEW.published_dataset_id
           ) <> NEW.selected_size
           OR EXISTS (
               SELECT 1
                 FROM push_quality_dataset_revision_items revision_item
            LEFT JOIN push_quality_annotation_units unit
                   ON unit.id = revision_item.item_id
                  AND unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
                WHERE revision_item.revision_id = NEW.published_revision_id
                  AND revision_item.project_id = NEW.project_id
                  AND revision_item.dataset_id = NEW.published_dataset_id
                   AND unit.id IS NULL
           )
           OR EXISTS (
               SELECT 1
                 FROM push_quality_annotation_units unit
                WHERE unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
                  AND unit.assignment_state <> 'ADJUDICATED'
           )
           OR EXISTS (
               SELECT 1
                 FROM push_quality_annotation_units unit
            LEFT JOIN push_quality_dataset_revision_items revision_item
                   ON revision_item.revision_id = NEW.published_revision_id
                  AND revision_item.project_id = NEW.project_id
                  AND revision_item.dataset_id = NEW.published_dataset_id
                  AND revision_item.item_id = unit.id
                WHERE unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
                  AND revision_item.item_id IS NULL
           ) THEN
            RAISE EXCEPTION 'Published annotation revision lineage is incomplete or mismatched'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION validate_push_quality_golden_batch_insert_v759()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_unit_insert_v759()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_assignment_v759()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION check_push_quality_golden_batch_units_v759()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_labeling_start_v759()
    FROM PUBLIC;

DO $golden_annotation_v759_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_batch_insert_v759()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_unit_insert_v759()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_assignment_v759()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            check_push_quality_golden_batch_units_v759()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_labeling_start_v759()
            FROM qa_runtime;
    END IF;
END;
$golden_annotation_v759_runtime_acl$;

COMMENT ON COLUMN push_quality_annotation_batches.golden_program_id IS
    'Exact independent Golden program owning this closed annotation queue; null for production monitoring.';
COMMENT ON COLUMN push_quality_annotation_batches.golden_evaluator_plan_id IS
    'Exact evaluator plan labeled by this Golden queue; unique across queues.';
COMMENT ON COLUMN push_quality_annotation_units.golden_source_item_id IS
    'Exact encrypted Golden source item; mutually exclusive with operational run/row lineage.';
