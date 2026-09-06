-- A per-evaluator Golden release is publishable only after the exact anchor
-- evaluator has completed an APPROVAL comparison over this materialized
-- HELD_OUT revision and a separately published PRODUCTION revision.

CREATE TABLE push_quality_golden_dataset_replay_evidence
(
    id UUID PRIMARY KEY,
    candidate_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    anchor_evaluator_version_id UUID NOT NULL,
    comparison_id UUID NOT NULL,
    held_out_dataset_id UUID NOT NULL,
    held_out_revision_id UUID NOT NULL,
    production_dataset_id UUID NOT NULL,
    production_revision_id UUID NOT NULL,
    policy_version_id UUID NOT NULL,
    comparison_type VARCHAR(24) NOT NULL,
    recommendation VARCHAR(40) NOT NULL,
    comparison_content_hash CHAR(64) NOT NULL,
    metric_snapshot_hash CHAR(64) NOT NULL,
    evidence_snapshot JSONB NOT NULL,
    evidence_hash CHAR(64) NOT NULL,
    verified_by VARCHAR(255) NOT NULL,
    verified_by_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    correlation_id UUID NOT NULL,
    verified_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_replay_candidate_v770
        UNIQUE (candidate_id),
    CONSTRAINT uq_push_quality_golden_replay_comparison_v770
        UNIQUE (comparison_id),
    CONSTRAINT uq_push_quality_golden_replay_command_v770
        UNIQUE (golden_dataset_id, verified_by_user_id, idempotency_key_hash),
    CONSTRAINT fk_push_quality_golden_replay_candidate_v770
        FOREIGN KEY (
            candidate_id, golden_dataset_id, project_id, evaluator_code
        ) REFERENCES push_quality_golden_dataset_release_candidates(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_replay_comparison_v770
        FOREIGN KEY (comparison_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_comparisons(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_replay_anchor_v770
        FOREIGN KEY (anchor_evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_replay_held_revision_v770
        FOREIGN KEY (held_out_revision_id, project_id, held_out_dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_replay_prod_revision_v770
        FOREIGN KEY (production_revision_id, project_id, production_dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_replay_policy_v770
        FOREIGN KEY (policy_version_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_policy_versions(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_replay_values_v770 CHECK (
        held_out_revision_id <> production_revision_id
        AND held_out_dataset_id <> production_dataset_id
        AND comparison_type IN ('PAIR', 'INITIAL_BASELINE')
        AND recommendation IN (
            'INCOMPARABLE', 'LABEL_QUALITY_BLOCKED', 'TECHNICAL_BLOCKED',
            'INSUFFICIENT_EVIDENCE', 'QUALITY_BELOW_FLOOR',
            'REGRESSION_LIKELY', 'INITIAL_BASELINE_READY',
            'IMPROVEMENT_LIKELY', 'NO_MATERIAL_CHANGE',
            'INCONCLUSIVE_OR_MIXED'
        )
        AND comparison_content_hash ~ '^[0-9a-f]{64}$'
        AND metric_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(evidence_snapshot) = 'object'
        AND evidence_hash ~ '^[0-9a-f]{64}$'
        AND evidence_hash = encode(digest(
            convert_to(evidence_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND btrim(verified_by) <> ''
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE INDEX ix_push_quality_golden_replay_project_v770
    ON push_quality_golden_dataset_replay_evidence(
        project_id, evaluator_code, verified_at DESC, id
    );

CREATE FUNCTION validate_push_quality_golden_ds_replay_v770()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_snapshot JSONB;
BEGIN
    SELECT jsonb_build_object(
               'schemaVersion',
                   'push-quality-golden-dataset-exact-replay-v1',
               'goldenDatasetId', candidate.golden_dataset_id::TEXT,
               'evaluatorCode', candidate.evaluator_code,
               'anchorEvaluatorVersionId',
                   candidate.anchor_evaluator_version_id::TEXT,
               'candidateId', candidate.id::TEXT,
               'comparisonId', comparison.id::TEXT,
               'heldOutDatasetId', held_out.dataset_id::TEXT,
               'heldOutRevisionId', held_out.dataset_revision_id::TEXT,
               'productionDatasetId', production.dataset_id::TEXT,
               'productionRevisionId', production.dataset_revision_id::TEXT,
               'policyVersionId', comparison.policy_version_id::TEXT,
               'comparisonType', comparison.comparison_type,
               'recommendation', comparison.recommendation,
               'comparisonContentHash', comparison.content_hash,
               'metricSnapshotHash', comparison.metric_snapshot_hash,
               'verifiedByUserId', NEW.verified_by_user_id::TEXT
           )
      INTO expected_snapshot
      FROM push_quality_golden_dataset_release_candidates candidate
      JOIN push_quality_golden_datasets golden
        ON golden.id = candidate.golden_dataset_id
       AND golden.project_id = candidate.project_id
       AND golden.evaluator_code = candidate.evaluator_code
      JOIN push_quality_golden_dataset_participants lead
        ON lead.golden_dataset_id = candidate.golden_dataset_id
       AND lead.project_id = candidate.project_id
       AND lead.evaluator_code = candidate.evaluator_code
       AND lead.participant_role = 'QA_LEAD'
       AND lead.participant_user_id = NEW.verified_by_user_id
       AND lead.revoked_at IS NULL
      JOIN project_memberships membership
        ON membership.id = lead.membership_id
       AND membership.project_id = lead.project_id
       AND membership.user_id = lead.participant_user_id
       AND membership.revoked_at IS NULL
      JOIN push_evaluator_quality_comparisons comparison
        ON comparison.id = NEW.comparison_id
       AND comparison.project_id = candidate.project_id
       AND comparison.evaluator_code = candidate.evaluator_code
      JOIN push_evaluator_quality_comparison_slices held_out
        ON held_out.comparison_id = comparison.id
       AND held_out.project_id = comparison.project_id
       AND held_out.evaluator_code = comparison.evaluator_code
       AND held_out.source_type = 'GOLDEN'
      JOIN push_evaluator_quality_comparison_slices production
        ON production.comparison_id = comparison.id
       AND production.project_id = comparison.project_id
       AND production.evaluator_code = comparison.evaluator_code
       AND production.source_type = 'PRODUCTION'
     WHERE candidate.id = NEW.candidate_id
       AND candidate.golden_dataset_id = NEW.golden_dataset_id
       AND candidate.project_id = NEW.project_id
       AND candidate.evaluator_code = NEW.evaluator_code
       AND candidate.anchor_evaluator_version_id
           = NEW.anchor_evaluator_version_id
       AND candidate.dataset_id = NEW.held_out_dataset_id
       AND candidate.revision_id = NEW.held_out_revision_id
       AND golden.status = 'READY_TO_PUBLISH'
       AND NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_release_decisions decision
            WHERE decision.candidate_id = candidate.id
       )
       AND comparison.status = 'READY'
       AND comparison.purpose = 'APPROVAL'
       AND comparison.candidate_version_id
           = candidate.anchor_evaluator_version_id
       AND comparison.policy_version_id = NEW.policy_version_id
       AND comparison.comparison_type = NEW.comparison_type
       AND comparison.recommendation = NEW.recommendation
       AND comparison.content_hash = NEW.comparison_content_hash
       AND comparison.metric_snapshot_hash = NEW.metric_snapshot_hash
       AND held_out.dataset_id = candidate.dataset_id
       AND held_out.dataset_revision_id = candidate.revision_id
       AND held_out.dataset_id = NEW.held_out_dataset_id
       AND held_out.dataset_revision_id = NEW.held_out_revision_id
       AND production.dataset_id = NEW.production_dataset_id
       AND production.dataset_revision_id = NEW.production_revision_id
       AND production.dataset_id <> held_out.dataset_id
       AND production.dataset_revision_id <> held_out.dataset_revision_id
       AND push_evaluator_quality_comparison_release_eligible(
           comparison.project_id,
           comparison.evaluator_code,
           comparison.id
       )
       AND push_quality_golden_role_allowed_v758(
           NEW.verified_by_user_id, 'QA_LEAD'
       )
       AND NEW.verified_by IN (
           NEW.verified_by_user_id::TEXT,
           (SELECT username FROM iam_users
             WHERE id = NEW.verified_by_user_id)
       );

    IF expected_snapshot IS NULL
       OR NEW.evidence_snapshot IS DISTINCT FROM expected_snapshot THEN
        RAISE EXCEPTION
            'Golden dataset release requires one exact READY replay over its HELD_OUT and independent PRODUCTION revisions'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ds_replay_insert_v770
    BEFORE INSERT ON push_quality_golden_dataset_replay_evidence
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_replay_v770();
CREATE TRIGGER trg_push_quality_golden_ds_replay_immutable_v770
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_replay_evidence
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();

-- A materialized HELD_OUT revision inherits CLEAN only as a projection of the
-- already immutable, independent per-evaluator CLEAN attestation. This makes
-- pre-publication replay possible without approving the release first.
INSERT INTO push_evaluator_quality_revision_contamination_events (
    id, project_id, revision_id, event_sequence, target_status,
    reason_code, rationale, actor_id, request_hash,
    idempotency_key_hash, occurred_at
)
SELECT md5(
           'v770-golden-clean-projection:' || candidate.id::TEXT
       )::UUID,
       candidate.project_id, candidate.revision_id, 1, 'CLEAN', NULL,
       concat(
           'Projected from independent per-evaluator CLEAN attestation ',
           attestation.evidence_hash, '.'
       ),
       candidate.created_by, candidate.request_fingerprint,
       encode(digest(convert_to(
           'v770-golden-clean-projection:' || candidate.id::TEXT,
           'UTF8'
       ), 'sha256'), 'hex'),
       candidate.created_at
  FROM push_quality_golden_dataset_release_candidates candidate
  JOIN push_quality_golden_datasets golden
    ON golden.id = candidate.golden_dataset_id
   AND golden.project_id = candidate.project_id
   AND golden.evaluator_code = candidate.evaluator_code
  JOIN push_quality_golden_dataset_attestations attestation
    ON attestation.id = golden.latest_attestation_id
   AND attestation.golden_dataset_id = golden.id
   AND attestation.project_id = golden.project_id
   AND attestation.evaluator_code = golden.evaluator_code
   AND attestation.target_status = 'CLEAN'
  JOIN push_quality_dataset_revisions revision
    ON revision.id = candidate.revision_id
   AND revision.project_id = candidate.project_id
   AND revision.dataset_id = candidate.dataset_id
   AND revision.purpose = 'HELD_OUT'
 WHERE golden.contamination_status = 'CLEAN'
   AND NOT EXISTS (
       SELECT 1
         FROM push_evaluator_quality_revision_contamination_events existing
        WHERE existing.project_id = candidate.project_id
          AND existing.revision_id = candidate.revision_id
   );

DROP TRIGGER trg_push_quality_golden_ds_decision_insert_v769
    ON push_quality_golden_dataset_release_decisions;

CREATE FUNCTION validate_push_quality_golden_ds_decision_v770()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    replay_type VARCHAR(24);
    replay_recommendation VARCHAR(40);
BEGIN
    SELECT replay.comparison_type, replay.recommendation
      INTO replay_type, replay_recommendation
      FROM push_quality_golden_dataset_release_candidates candidate
      JOIN push_quality_golden_dataset_participants lead
        ON lead.golden_dataset_id = candidate.golden_dataset_id
       AND lead.project_id = candidate.project_id
       AND lead.evaluator_code = candidate.evaluator_code
       AND lead.participant_role = 'QA_LEAD'
       AND lead.participant_user_id = NEW.qa_lead_user_id
       AND lead.revoked_at IS NULL
      JOIN push_quality_golden_dataset_replay_evidence replay
        ON replay.candidate_id = candidate.id
       AND replay.golden_dataset_id = candidate.golden_dataset_id
       AND replay.project_id = candidate.project_id
       AND replay.evaluator_code = candidate.evaluator_code
       AND replay.anchor_evaluator_version_id
           = candidate.anchor_evaluator_version_id
       AND replay.verified_by_user_id = NEW.qa_lead_user_id
       AND replay.request_fingerprint = NEW.request_fingerprint
       AND replay.idempotency_key_hash = NEW.idempotency_key_hash
     WHERE candidate.id = NEW.candidate_id
       AND candidate.golden_dataset_id = NEW.golden_dataset_id
       AND candidate.project_id = NEW.project_id
       AND candidate.evaluator_code = NEW.evaluator_code
       AND candidate.system_recommendation = NEW.system_recommendation
       AND candidate.release_hash = NEW.release_hash;

    IF replay_type IS NULL THEN
        RAISE EXCEPTION
            'Golden dataset decision requires its exact QA lead, release hash and READY replay evidence'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.verdict = 'APPROVED'
       AND NOT (
           replay_type = 'INITIAL_BASELINE'
           AND replay_recommendation = 'INITIAL_BASELINE_READY'
           OR replay_type = 'PAIR'
           AND replay_recommendation IN (
               'IMPROVEMENT_LIKELY', 'NO_MATERIAL_CHANGE'
           )
       ) THEN
        RAISE EXCEPTION
            'Golden dataset replay recommendation blocks publication'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ds_decision_insert_v770
    BEFORE INSERT ON push_quality_golden_dataset_release_decisions
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_decision_v770();

REVOKE ALL ON TABLE
    push_quality_golden_dataset_replay_evidence
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    validate_push_quality_golden_ds_replay_v770(),
    validate_push_quality_golden_ds_decision_v770()
FROM PUBLIC;

DO $golden_exact_replay_v770_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL PRIVILEGES ON TABLE
            push_quality_golden_dataset_replay_evidence
        FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_dataset_replay_evidence
        TO qa_runtime;
    END IF;
END;
$golden_exact_replay_v770_runtime_acl$;

COMMENT ON TABLE push_quality_golden_dataset_replay_evidence IS
    'Append-only linkage from one per-evaluator Golden release candidate to one READY exact-evaluator APPROVAL comparison containing distinct GOLDEN and PRODUCTION evidence.';
