-- Cross-row governance, lifecycle and append-only enforcement for V735.

CREATE FUNCTION guard_push_evaluator_quality_policy_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status = 'RETIRED' THEN
        RAISE EXCEPTION 'Retired evaluator quality policy is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.version_number IS DISTINCT FROM OLD.version_number
       OR NEW.task_type IS DISTINCT FROM OLD.task_type
       OR NEW.risk_mode IS DISTINCT FROM OLD.risk_mode
       OR NEW.primary_metric IS DISTINCT FROM OLD.primary_metric
       OR NEW.policy_json IS DISTINCT FROM OLD.policy_json
       OR NEW.content_hash IS DISTINCT FROM OLD.content_hash
       OR NEW.author_id IS DISTINCT FROM OLD.author_id
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Evaluator quality policy content is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.status = 'DRAFT' AND NEW.status = 'PUBLISHED'
        OR OLD.status = 'PUBLISHED' AND NEW.status = 'RETIRED'
    ) THEN
        RAISE EXCEPTION 'Invalid evaluator quality policy transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_policy_guard
    BEFORE UPDATE ON push_evaluator_quality_policy_versions
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_quality_policy_update();

CREATE FUNCTION guard_push_quality_annotation_batch_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('PUBLISHED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal annotation batch is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
       OR NEW.source_type IS DISTINCT FROM OLD.source_type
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
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_annotation_batch_guard
    BEFORE UPDATE ON push_quality_annotation_batches
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_annotation_batch_update();

CREATE FUNCTION guard_push_quality_annotation_unit_update()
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

CREATE TRIGGER trg_push_quality_annotation_unit_guard
    BEFORE UPDATE ON push_quality_annotation_units
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_annotation_unit_update();

CREATE FUNCTION guard_push_quality_annotation_assignment_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status = 'SUBMITTED' THEN
        RAISE EXCEPTION 'Submitted annotation assignment is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.unit_id IS DISTINCT FROM OLD.unit_id
       OR NEW.batch_id IS DISTINCT FROM OLD.batch_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.actor_id IS DISTINCT FROM OLD.actor_id
       OR NEW.assignment_role IS DISTINCT FROM OLD.assignment_role
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation assignment identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Annotation assignment revision must advance once'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.status = 'AVAILABLE' AND NEW.status = 'CLAIMED'
        OR OLD.status = 'CLAIMED' AND NEW.status IN ('SUBMITTED', 'EXPIRED')
        OR OLD.status = 'EXPIRED' AND NEW.status = 'CLAIMED'
    ) THEN
        RAISE EXCEPTION 'Invalid annotation assignment transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_annotation_assignment_guard
    BEFORE UPDATE ON push_quality_annotation_assignments
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_annotation_assignment_update();

CREATE FUNCTION validate_push_quality_adjudicator_assignment()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    reviewer_count INTEGER;
    distinct_labels INTEGER;
BEGIN
    IF NEW.assignment_role <> 'ADJUDICATOR' THEN
        RETURN NEW;
    END IF;
    SELECT count(*), count(DISTINCT latest.label)
      INTO reviewer_count, distinct_labels
      FROM (
          SELECT DISTINCT ON (reviewer_role)
                 reviewer_role, label
            FROM push_quality_annotation_votes
           WHERE unit_id = NEW.unit_id
             AND reviewer_role IN ('REVIEWER_A', 'REVIEWER_B')
           ORDER BY reviewer_role, vote_revision DESC
      ) latest;
    IF reviewer_count <> 2 OR distinct_labels <> 2 THEN
        RAISE EXCEPTION 'Adjudicator requires two disagreeing reviewer votes'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_adjudicator_assignment_validate
    BEFORE INSERT ON push_quality_annotation_assignments
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_adjudicator_assignment();

CREATE FUNCTION validate_push_quality_annotation_vote()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    assignment push_quality_annotation_assignments%ROWTYPE;
    previous_revision INTEGER;
BEGIN
    SELECT * INTO assignment
      FROM push_quality_annotation_assignments
     WHERE id = NEW.assignment_id
       AND unit_id = NEW.unit_id
       AND batch_id = NEW.batch_id
       AND project_id = NEW.project_id
       AND evaluator_code = NEW.evaluator_code
     FOR UPDATE;
    IF NOT FOUND
       OR assignment.actor_id <> NEW.reviewer_id
       OR assignment.assignment_role <> NEW.reviewer_role
       OR assignment.status <> 'CLAIMED'
       OR assignment.lease_expires_at <= NEW.submitted_at THEN
        RAISE EXCEPTION 'Annotation vote does not match an active blind assignment'
            USING ERRCODE = '23514';
    END IF;
    SELECT COALESCE(max(vote_revision), 0)
      INTO previous_revision
      FROM push_quality_annotation_votes
     WHERE unit_id = NEW.unit_id
       AND reviewer_id = NEW.reviewer_id;
    IF NEW.vote_revision <> previous_revision + 1 THEN
        RAISE EXCEPTION 'Annotation vote revision is not monotonic'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_annotation_vote_validate
    BEFORE INSERT ON push_quality_annotation_votes
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_annotation_vote();

CREATE FUNCTION guard_push_evaluator_quality_slot_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal evaluator quality slot is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.comparison_id IS DISTINCT FROM OLD.comparison_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.source_type IS DISTINCT FROM OLD.source_type
       OR NEW.side IS DISTINCT FROM OLD.side
       OR NEW.dataset_id IS DISTINCT FROM OLD.dataset_id
       OR NEW.dataset_revision_id IS DISTINCT FROM OLD.dataset_revision_id
       OR NEW.evaluator_version_id IS DISTINCT FROM OLD.evaluator_version_id
       OR NEW.evaluator_version_number IS DISTINCT FROM OLD.evaluator_version_number
       OR NEW.artifact_digest IS DISTINCT FROM OLD.artifact_digest
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Evaluator quality slot request is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NEW.fencing_token < OLD.fencing_token THEN
        RAISE EXCEPTION 'Evaluator quality slot CAS/fence violation'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        OLD.status = 'RESERVED'
            AND NEW.status IN ('QUEUED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'QUEUED'
            AND NEW.status IN ('RUNNING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'RUNNING'
            AND NEW.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'FAILED'
            AND NEW.status = 'RESERVED'
            AND NEW.attempt = OLD.attempt + 1
    ) THEN
        RAISE EXCEPTION 'Invalid evaluator quality slot transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_run_slot_guard
    BEFORE UPDATE ON push_evaluator_quality_comparison_run_slots
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_quality_slot_update();

CREATE FUNCTION guard_push_quality_screening_slot_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal annotation screening slot is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.batch_id IS DISTINCT FROM OLD.batch_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.side IS DISTINCT FROM OLD.side
       OR NEW.evaluator_version_id IS DISTINCT FROM OLD.evaluator_version_id
       OR NEW.evaluator_version_number IS DISTINCT FROM OLD.evaluator_version_number
       OR NEW.artifact_digest IS DISTINCT FROM OLD.artifact_digest
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation screening slot request is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NEW.fencing_token < OLD.fencing_token THEN
        RAISE EXCEPTION 'Annotation screening slot CAS/fence violation'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        OLD.status = 'RESERVED'
            AND NEW.status IN ('QUEUED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'QUEUED'
            AND NEW.status IN ('RUNNING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'RUNNING'
            AND NEW.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'FAILED'
            AND NEW.status = 'RESERVED'
            AND NEW.attempt = OLD.attempt + 1
    ) THEN
        RAISE EXCEPTION 'Invalid annotation screening slot transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_screening_slot_guard
    BEFORE UPDATE ON push_quality_annotation_screening_slots
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_screening_slot_update();

CREATE FUNCTION guard_push_evaluator_quality_comparison_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('CANCELLED', 'STALE') THEN
        RAISE EXCEPTION 'Terminal evaluator quality comparison is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.purpose IS DISTINCT FROM OLD.purpose
       OR NEW.comparison_type IS DISTINCT FROM OLD.comparison_type
       OR NEW.baseline_version_id IS DISTINCT FROM OLD.baseline_version_id
       OR NEW.baseline_version_number IS DISTINCT FROM OLD.baseline_version_number
       OR NEW.baseline_artifact_digest IS DISTINCT FROM OLD.baseline_artifact_digest
       OR NEW.candidate_version_id IS DISTINCT FROM OLD.candidate_version_id
       OR NEW.candidate_version_number IS DISTINCT FROM OLD.candidate_version_number
       OR NEW.candidate_artifact_digest IS DISTINCT FROM OLD.candidate_artifact_digest
       OR NEW.candidate_author_id IS DISTINCT FROM OLD.candidate_author_id
       OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.baseline_head_revision_at_creation IS DISTINCT FROM OLD.baseline_head_revision_at_creation
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Evaluator quality comparison identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'READY' AND (
        NEW.content_hash IS DISTINCT FROM OLD.content_hash
        OR NEW.metric_snapshot_hash IS DISTINCT FROM OLD.metric_snapshot_hash
        OR NEW.recommendation IS DISTINCT FROM OLD.recommendation
        OR NEW.recommendation_reasons IS DISTINCT FROM OLD.recommendation_reasons
        OR NEW.ready_at IS DISTINCT FROM OLD.ready_at
    ) THEN
        RAISE EXCEPTION 'Ready evaluator quality evidence is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Evaluator quality comparison revision must advance once'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.status = 'REQUESTED'
            AND NEW.status IN ('VALIDATING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'VALIDATING'
            AND NEW.status IN ('RUN_SLOTS_RESERVED', 'FAILED', 'CANCELLED', 'STALE')
        OR OLD.status = 'RUN_SLOTS_RESERVED'
            AND NEW.status IN ('EVIDENCE_RUNS_QUEUED', 'FAILED', 'CANCELLED', 'STALE')
        OR OLD.status = 'EVIDENCE_RUNS_QUEUED'
            AND NEW.status IN ('EVIDENCE_RUNNING', 'FAILED', 'CANCELLED', 'STALE')
        OR OLD.status = 'EVIDENCE_RUNNING'
            AND NEW.status IN ('OBSERVATIONS_PROJECTING', 'FAILED', 'CANCELLED', 'STALE')
        OR OLD.status = 'OBSERVATIONS_PROJECTING'
            AND NEW.status IN ('CALCULATING', 'FAILED', 'CANCELLED', 'STALE')
        OR OLD.status = 'CALCULATING'
            AND NEW.status IN ('READY', 'FAILED', 'CANCELLED', 'STALE')
        OR OLD.status = 'FAILED'
            AND NEW.status = 'VALIDATING'
        OR OLD.status = 'READY'
            AND NEW.status = 'STALE'
    ) THEN
        RAISE EXCEPTION 'Invalid evaluator quality comparison transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_comparison_guard
    BEFORE UPDATE ON push_evaluator_quality_comparisons
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_quality_comparison_update();

CREATE FUNCTION validate_push_evaluator_quality_ready()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    slice_count INTEGER;
    golden_count INTEGER;
    production_count INTEGER;
    slot_count INTEGER;
    invalid_slot_count INTEGER;
    invalid_observation_count INTEGER;
BEGIN
    IF NEW.status <> 'READY'
       OR (TG_OP = 'UPDATE' AND OLD.status = 'READY') THEN
        RETURN NEW;
    END IF;
    SELECT count(*),
           count(*) FILTER (WHERE source_type = 'GOLDEN'),
           count(*) FILTER (WHERE source_type = 'PRODUCTION')
      INTO slice_count, golden_count, production_count
      FROM push_evaluator_quality_comparison_slices
     WHERE comparison_id = NEW.id;
    IF slice_count <> 2 OR golden_count <> 1 OR production_count <> 1 THEN
        RAISE EXCEPTION 'READY comparison requires GOLDEN and PRODUCTION slices'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*) INTO slot_count
      FROM push_evaluator_quality_comparison_run_slots
     WHERE comparison_id = NEW.id
       AND status = 'COMPLETED';
    IF NEW.comparison_type = 'PAIR' AND (
        slot_count <> 4
        OR EXISTS (
            SELECT 1
              FROM (VALUES
                  ('GOLDEN', 'BASELINE'), ('GOLDEN', 'CANDIDATE'),
                  ('PRODUCTION', 'BASELINE'), ('PRODUCTION', 'CANDIDATE')
              ) expected(source_type, side)
             WHERE NOT EXISTS (
                 SELECT 1
                   FROM push_evaluator_quality_comparison_run_slots slot
                  WHERE slot.comparison_id = NEW.id
                    AND slot.source_type = expected.source_type
                    AND slot.side = expected.side
                    AND slot.status = 'COMPLETED'
             )
        )
    ) THEN
        RAISE EXCEPTION 'PAIR READY comparison requires four completed exact slots'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.comparison_type = 'INITIAL_BASELINE' AND (
        slot_count <> 2
        OR EXISTS (
            SELECT 1
              FROM push_evaluator_quality_comparison_run_slots
             WHERE comparison_id = NEW.id AND side = 'BASELINE'
        )
        OR EXISTS (
            SELECT 1
              FROM (VALUES ('GOLDEN'), ('PRODUCTION')) expected(source_type)
             WHERE NOT EXISTS (
                 SELECT 1
                   FROM push_evaluator_quality_comparison_run_slots slot
                  WHERE slot.comparison_id = NEW.id
                    AND slot.source_type = expected.source_type
                    AND slot.side = 'CANDIDATE'
                    AND slot.status = 'COMPLETED'
             )
        )
    ) THEN
        RAISE EXCEPTION 'INITIAL_BASELINE READY requires two candidate slots'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*) INTO invalid_slot_count
      FROM push_evaluator_quality_comparison_run_slots slot
     WHERE slot.comparison_id = NEW.id
       AND (
           slot.test_run_id IS NULL
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_dataset_test_run_bindings binding
                WHERE binding.run_id = slot.test_run_id
                  AND binding.project_id = slot.project_id
                  AND binding.evaluator_code = slot.evaluator_code
                  AND binding.evaluator_version_id = slot.evaluator_version_id
                  AND binding.evaluator_version_number = slot.evaluator_version_number
                  AND binding.artifact_digest = slot.artifact_digest
           )
       );
    IF invalid_slot_count <> 0 THEN
        RAISE EXCEPTION 'READY comparison has a slot without exact binding lineage'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*) INTO invalid_observation_count
      FROM push_evaluator_quality_comparison_slices slice
      JOIN push_evaluator_quality_observations candidate
        ON candidate.id = slice.candidate_observation_id
     LEFT JOIN push_evaluator_quality_observations baseline
        ON baseline.id = slice.baseline_observation_id
     WHERE slice.comparison_id = NEW.id
       AND (
           candidate.status <> 'READY'
           OR candidate.source_type <> slice.source_type
           OR candidate.population_fingerprint <> slice.population_fingerprint
           OR candidate.dataset_revision_id <> slice.dataset_revision_id
           OR (NEW.comparison_type = 'PAIR' AND (
               baseline.id IS NULL
               OR baseline.status <> 'READY'
               OR baseline.source_type <> slice.source_type
               OR baseline.population_fingerprint <> slice.population_fingerprint
               OR baseline.dataset_revision_id <> slice.dataset_revision_id
           ))
       );
    IF invalid_observation_count <> 0 THEN
        RAISE EXCEPTION 'READY comparison observations are incomplete or incomparable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_ready_validate
    BEFORE INSERT OR UPDATE OF status ON push_evaluator_quality_comparisons
    FOR EACH ROW EXECUTE FUNCTION validate_push_evaluator_quality_ready();

CREATE FUNCTION validate_push_evaluator_quality_decision()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    comparison push_evaluator_quality_comparisons%ROWTYPE;
    head_revision BIGINT;
BEGIN
    SELECT * INTO comparison
      FROM push_evaluator_quality_comparisons
     WHERE id = NEW.comparison_id
       AND project_id = NEW.project_id
       AND evaluator_code = NEW.evaluator_code
     FOR UPDATE;
    IF NOT FOUND
       OR comparison.status <> 'READY'
       OR comparison.content_hash <> NEW.comparison_content_hash
       OR comparison.recommendation <> NEW.recommendation_snapshot THEN
        RAISE EXCEPTION 'Decision evidence is missing, stale or not READY'
            USING ERRCODE = '40001';
    END IF;
    SELECT aggregate_revision INTO head_revision
      FROM push_evaluator_quality_baseline_heads
     WHERE project_id = NEW.project_id
       AND evaluator_code = NEW.evaluator_code
     FOR UPDATE;
    head_revision := COALESCE(head_revision, 0);
    IF NEW.baseline_head_revision <> head_revision
       OR NEW.verdict <> 'REVOKED'
       AND head_revision <> comparison.baseline_head_revision_at_creation THEN
        RAISE EXCEPTION 'Active evaluator baseline changed; rebase is required'
            USING ERRCODE = '40001';
    END IF;
    IF NEW.verdict = 'REVOKED' AND NOT EXISTS (
        SELECT 1
          FROM push_evaluator_quality_decisions approved
         WHERE approved.comparison_id = NEW.comparison_id
           AND approved.verdict = 'APPROVED'
    ) THEN
        RAISE EXCEPTION 'Only an approved evaluator comparison can be revoked'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.actor_id = comparison.candidate_author_id OR EXISTS (
        SELECT 1
          FROM push_evaluator_quality_comparison_slices slice
          JOIN push_evaluator_quality_observations observation
            ON observation.id IN (
                slice.candidate_observation_id,
                slice.baseline_observation_id
            )
          JOIN push_quality_annotation_votes vote
            ON vote.batch_id = observation.annotation_batch_id
         WHERE slice.comparison_id = comparison.id
           AND vote.reviewer_id = NEW.actor_id
    ) THEN
        RAISE EXCEPTION 'Evaluator quality separation-of-duties violation'
            USING ERRCODE = '42501';
    END IF;
    IF NEW.verdict = 'APPROVED'
       AND NEW.recommendation_snapshot IN (
           'INCOMPARABLE', 'LABEL_QUALITY_BLOCKED',
           'TECHNICAL_BLOCKED', 'INSUFFICIENT_EVIDENCE'
       ) THEN
        RAISE EXCEPTION 'Hard evaluator quality block cannot be overridden'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.verdict = 'APPROVED'
       AND NEW.recommendation_snapshot IN (
           'QUALITY_BELOW_FLOOR', 'REGRESSION_LIKELY'
       )
       AND NEW.decision_subtype <> 'OVERRIDE' THEN
        RAISE EXCEPTION 'Soft regression approval requires explicit override'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.verdict = 'APPROVED'
       AND comparison.comparison_type = 'INITIAL_BASELINE'
       AND (
           NEW.decision_subtype <> 'INITIAL_BASELINE'
           OR NEW.recommendation_snapshot <> 'INITIAL_BASELINE_READY'
       ) THEN
        RAISE EXCEPTION 'Initial baseline decision is not eligible'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.verdict IN ('APPROVED', 'REJECTED', 'NEEDS_MORE_DATA')
       AND EXISTS (
           SELECT 1 FROM push_evaluator_quality_decisions existing
            WHERE existing.comparison_id = NEW.comparison_id
              AND existing.verdict IN (
                  'APPROVED', 'REJECTED', 'NEEDS_MORE_DATA'
              )
       ) THEN
        RAISE EXCEPTION 'Evaluator quality comparison already has a verdict'
            USING ERRCODE = '23505';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_decision_validate
    BEFORE INSERT ON push_evaluator_quality_decisions
    FOR EACH ROW EXECUTE FUNCTION validate_push_evaluator_quality_decision();

CREATE FUNCTION guard_push_evaluator_quality_baseline_head_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NEW.monotonic_sequence <> OLD.monotonic_sequence + 1 THEN
        RAISE EXCEPTION 'Evaluator baseline head CAS/sequence violation'
            USING ERRCODE = '40001';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_baseline_head_guard
    BEFORE UPDATE ON push_evaluator_quality_baseline_heads
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_quality_baseline_head_update();

CREATE FUNCTION check_push_evaluator_quality_usage_allocation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    total NUMERIC(20, 16);
BEGIN
    IF NEW.attribution_status <> 'ALLOCATED' THEN
        RETURN NULL;
    END IF;
    SELECT sum(allocation_fraction) INTO total
      FROM push_evaluator_quality_usage_facts
     WHERE attempt_id = NEW.attempt_id
       AND attribution_status = 'ALLOCATED';
    IF total IS DISTINCT FROM 1::NUMERIC THEN
        RAISE EXCEPTION 'Shared evaluator usage allocations must sum to one'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_evaluator_quality_usage_allocation
    AFTER INSERT ON push_evaluator_quality_usage_facts
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_push_evaluator_quality_usage_allocation();

CREATE FUNCTION enqueue_push_evaluator_quality_run_projection()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    fingerprint TEXT;
BEGIN
    IF OLD.status IN ('COMPLETED', 'PARTIAL', 'FAILED')
       OR NEW.status NOT IN ('COMPLETED', 'PARTIAL', 'FAILED') THEN
        RETURN NEW;
    END IF;
    fingerprint := encode(digest(
        'push-evaluator-quality-run-terminal-v1:'
        || NEW.id::TEXT || ':' || NEW.revision::TEXT || ':' || NEW.status,
        'sha256'
    ), 'hex');
    INSERT INTO push_evaluator_quality_outbox (
        id, aggregate_type, aggregate_id, aggregate_revision,
        event_type, event_fingerprint, payload, status,
        fencing_token, attempts, available_at, created_at
    ) VALUES (
        gen_random_uuid(), 'DATASET_TEST_RUN', NEW.id, NEW.revision,
        'DATASET_TEST_RUN_TERMINAL', fingerprint,
        jsonb_build_object(
            'projectId', NEW.project_id,
            'datasetId', NEW.dataset_id,
            'datasetRevisionId', NEW.dataset_revision_id,
            'runId', NEW.id,
            'runStatus', NEW.status,
            'runRevision', NEW.revision
        ), 'PENDING', 0, 0, NEW.updated_at, NEW.updated_at
    ) ON CONFLICT DO NOTHING;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_run_projection_outbox
    AFTER UPDATE OF status ON push_quality_dataset_test_runs
    FOR EACH ROW EXECUTE FUNCTION enqueue_push_evaluator_quality_run_projection();

CREATE FUNCTION check_push_evaluator_quality_approval_atomicity()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.verdict = 'APPROVED' AND NOT EXISTS (
        SELECT 1
          FROM push_evaluator_quality_baseline_events event
          JOIN push_evaluator_quality_baseline_heads head
            ON head.project_id = event.project_id
           AND head.evaluator_code = event.evaluator_code
         WHERE event.decision_id = NEW.id
           AND event.baseline_kind = 'PREVIOUS_APPROVED'
           AND event.event_type = 'PROMOTED'
           AND head.approved_decision_id = NEW.id
           AND head.monotonic_sequence = event.monotonic_sequence
    ) THEN
        RAISE EXCEPTION 'Approval and baseline promotion must commit atomically'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_evaluator_quality_approval_atomicity
    AFTER INSERT ON push_evaluator_quality_decisions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_push_evaluator_quality_approval_atomicity();

CREATE FUNCTION check_push_evaluator_quality_baseline_event_head()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_quality_baseline_heads head
         WHERE head.project_id = NEW.project_id
           AND head.evaluator_code = NEW.evaluator_code
           AND head.monotonic_sequence = NEW.monotonic_sequence
           AND head.aggregate_revision = NEW.aggregate_revision
    ) THEN
        RAISE EXCEPTION 'Baseline event and locked head must commit atomically'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_evaluator_quality_baseline_event_head
    AFTER INSERT ON push_evaluator_quality_baseline_events
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_push_evaluator_quality_baseline_event_head();

CREATE TRIGGER trg_push_quality_annotation_votes_append_only
    BEFORE UPDATE OR DELETE ON push_quality_annotation_votes
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_observations_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_observations
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_metrics_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_metric_facts
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_rate_cards_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_rate_card_versions
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_usage_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_usage_facts
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_slices_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_comparison_slices
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_items_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_comparison_items
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_decisions_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_baseline_events_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_baseline_events
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_quality_audit_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_audit_events
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

COMMENT ON FUNCTION validate_push_evaluator_quality_ready() IS
    'Prevents partial READY and proves exact four-slot/two-slot lineage for both mandatory evidence branches.';
COMMENT ON FUNCTION validate_push_evaluator_quality_decision() IS
    'Fails closed on stale evidence, hard blocks and author/reviewer/adjudicator conflicts.';
