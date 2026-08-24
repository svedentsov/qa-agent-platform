-- Freeze the independent Golden corpus after CORPUS_FROZEN and revalidate the
-- four-person human workflow at every release-bearing transition.  Project
-- membership revocation is deliberately never blocked: a revoked participant
-- instead makes the frozen workflow fail closed.  The program must then be
-- cancelled and restarted because participant replacement after corpus freeze
-- is intentionally not supported.

-- A perfect double-annotation wave has an agreement interval half-width of
-- exactly zero.  V757 accidentally rejected that valid boundary with `> 0`,
-- even though the readiness service and release gate both treat zero as the
-- strongest possible interval.  Replace the original check before any Golden
-- program can enter the hardened labeling workflow.
ALTER TABLE push_quality_golden_evaluator_plans
    DROP CONSTRAINT ck_push_quality_golden_plan_values;

ALTER TABLE push_quality_golden_evaluator_plans
    ADD CONSTRAINT ck_push_quality_golden_plan_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND evaluator_version_number > 0
        AND content_digest ~ '^[0-9a-f]{64}$'
        AND prompt_digest ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(profile_binding_snapshot) = 'object'
        AND profile_binding_hash ~ '^[0-9a-f]{64}$'
        AND system_risk_mode IN ('BALANCED', 'FN_SENSITIVE', 'FP_SENSITIVE')
        AND (qa_risk_mode IS NULL
            OR qa_risk_mode IN ('BALANCED', 'FN_SENSITIVE', 'FP_SENSITIVE'))
        AND (risk_decision_rationale IS NULL
            OR btrim(risk_decision_rationale) <> '')
        AND status IN (
            'PLANNED', 'LABELING', 'READY',
            'INSUFFICIENT_EVIDENCE', 'BLOCKED'
        )
        AND initial_target >= 120
        AND required_target >= initial_target
        AND maximum_target >= required_target
        AND labeled_count >= 0
        AND oracle_positive_count >= 0
        AND oracle_negative_count >= 0
        AND minimum_slice_count >= 0
        AND (agreement_alpha_lower IS NULL
            OR agreement_alpha_lower BETWEEN -1 AND 1)
        AND (agreement_ci_half_width IS NULL
            OR agreement_ci_half_width >= 0
            AND agreement_ci_half_width < 1)
        AND (readiness_snapshot IS NULL
            OR jsonb_typeof(readiness_snapshot) = 'object')
        AND ((readiness_snapshot IS NULL) = (readiness_hash IS NULL))
        AND (readiness_hash IS NULL OR readiness_hash ~ '^[0-9a-f]{64}$')
        AND aggregate_revision > 0
        AND btrim(created_by) <> ''
        AND btrim(updated_by) <> ''
        AND updated_at >= created_at
        AND (
            status <> 'READY'
            OR policy_version_id IS NOT NULL
            AND annotation_batch_id IS NOT NULL
            AND labeled_count >= required_target
            AND oracle_positive_count >= 60
            AND oracle_negative_count >= 60
            AND minimum_slice_count >= 20
            AND agreement_alpha_lower >= 0.800000
            AND agreement_ci_half_width <= 0.050000
            AND readiness_snapshot IS NOT NULL
        )
    );

CREATE FUNCTION push_quality_golden_registry_snapshot_v761(
    target_program_id UUID,
    target_project_id UUID,
    target_source_cutoff_at TIMESTAMPTZ
)
RETURNS JSONB
LANGUAGE SQL
STABLE
AS $$
    SELECT jsonb_build_object(
        'schemaVersion', 'push-quality-golden-registry-v2',
        'program', jsonb_build_object(
            'id', program.id,
            'projectId', program.project_id,
            'profilePublicationId', program.profile_publication_id,
            'profileId', program.profile_id,
            'profileVersion', program.profile_version,
            'executionPlanDigest', program.execution_plan_digest,
            'activeCatalogDigest', program.active_catalog_digest,
            'expectedEvaluatorCount', program.expected_evaluator_count,
            'initialTargetPerEvaluator',
                program.initial_target_per_evaluator,
            'targetIncrement', program.target_increment,
            'maximumTargetPerEvaluator',
                program.maximum_target_per_evaluator,
            'minimumOraclePositive', program.minimum_oracle_positive,
            'minimumOracleNegative', program.minimum_oracle_negative,
            'minimumSliceSize', program.minimum_slice_size,
            'minimumAgreementAlpha', program.minimum_agreement_alpha,
            'maximumAgreementCiHalfWidth',
                program.maximum_agreement_ci_half_width,
            'sourceCutoffAt', to_char(
                target_source_cutoff_at AT TIME ZONE 'UTC',
                'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'
            )
        ),
        'participants', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                       'membershipId', participant.membership_id,
                       'participantUserId', participant.participant_user_id,
                       'participantRole', participant.participant_role,
                       'assignmentReason', participant.assignment_reason
                   ) ORDER BY participant.participant_role)
              FROM push_quality_golden_program_participants participant
             WHERE participant.program_id = program.id
               AND participant.project_id = program.project_id
               AND participant.revoked_at IS NULL
        ), '[]'::JSONB),
        'signedEvents', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                       'id', event.id,
                       'aggregateRevision', event.aggregate_revision,
                       'eventType', event.event_type,
                       'eventHash', event.event_hash,
                       'actorId', event.actor_id
                   ) ORDER BY event.aggregate_revision, event.id)
              FROM push_quality_golden_program_events event
             WHERE event.program_id = program.id
               AND event.project_id = program.project_id
               AND event.event_type IN (
                   'PARTICIPANTS_ASSIGNED', 'RISK_DECISIONS_APPROVED'
               )
        ), '[]'::JSONB),
        'evaluatorPlans', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                       'evaluatorCode', plan.evaluator_code,
                       'evaluatorVersionId', plan.evaluator_version_id,
                       'evaluatorVersionNumber',
                           plan.evaluator_version_number,
                       'contentDigest', plan.content_digest,
                       'promptDigest', plan.prompt_digest,
                       'profileBindingHash', plan.profile_binding_hash,
                       'policyVersionId', plan.policy_version_id,
                       'systemRiskMode', plan.system_risk_mode,
                       'qaRiskMode', plan.qa_risk_mode,
                       'riskDecisionRationale',
                           plan.risk_decision_rationale,
                       'initialTarget', plan.initial_target,
                       'requiredTarget', plan.required_target,
                       'maximumTarget', plan.maximum_target
                   ) ORDER BY plan.evaluator_code)
              FROM push_quality_golden_evaluator_plans plan
             WHERE plan.program_id = program.id
               AND plan.project_id = program.project_id
        ), '[]'::JSONB)
    )
      FROM push_quality_golden_programs program
     WHERE program.id = target_program_id
       AND program.project_id = target_project_id;
$$;

CREATE FUNCTION push_quality_golden_registry_hash_v761(
    target_program_id UUID,
    target_project_id UUID,
    target_source_cutoff_at TIMESTAMPTZ
)
RETURNS CHAR(64)
LANGUAGE SQL
STABLE
AS $$
    SELECT encode(digest(convert_to(
        push_quality_golden_registry_snapshot_v761(
            target_program_id, target_project_id, target_source_cutoff_at
        )::TEXT,
        'UTF8'
    ), 'sha256'), 'hex')::CHAR(64);
$$;

CREATE FUNCTION push_quality_golden_curator_allowed_v761(
    target_user_id UUID,
    target_project_id UUID
)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
AS $$
BEGIN
    RETURN EXISTS (
        SELECT 1
          FROM iam_users actor
          JOIN project_memberships membership
            ON membership.user_id = actor.id
           AND membership.project_id = target_project_id
           AND membership.revoked_at IS NULL
         WHERE actor.id = target_user_id
           AND actor.account_type = 'HUMAN'
           AND actor.identity_source = 'LOCAL'
           AND actor.status = 'ACTIVE'
           AND actor.interactive_login_allowed
           AND (
               EXISTS (
                   SELECT 1
                     FROM iam_user_permissions user_permission
                     JOIN iam_permissions permission
                       ON permission.id = user_permission.permission_id
                      AND permission.enabled
                    WHERE user_permission.user_id = actor.id
                      AND permission.code = 'PUSH_QUALITY_GOLDEN_CURATE'
               )
               OR EXISTS (
                   SELECT 1
                     FROM iam_user_roles user_role
                     JOIN iam_roles role
                       ON role.id = user_role.role_id
                      AND NOT role.is_archived
                     JOIN iam_role_permissions role_permission
                       ON role_permission.role_id = role.id
                     JOIN iam_permissions permission
                       ON permission.id = role_permission.permission_id
                      AND permission.enabled
                    WHERE user_role.user_id = actor.id
                      AND permission.code = 'PUSH_QUALITY_GOLDEN_CURATE'
               )
               OR EXISTS (
                   SELECT 1
                     FROM iam_user_roles user_role
                     JOIN iam_roles role
                       ON role.id = user_role.role_id
                      AND NOT role.is_archived
                    WHERE user_role.user_id = actor.id
                      AND role.code = 'ADMIN'
               )
           )
    );
END;
$$;

CREATE FUNCTION push_quality_golden_source_snapshot_v761(
    target_program_id UUID,
    target_project_id UUID
)
RETURNS JSONB
LANGUAGE SQL
STABLE
AS $$
    SELECT jsonb_build_object(
        'schemaVersion', 'push-quality-golden-source-manifest-v2',
        'programId', program.id,
        'projectId', program.project_id,
        'sourceCutoffAt', to_char(
            program.source_cutoff_at AT TIME ZONE 'UTC',
            'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'
        ),
        'imports', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                       'id', imported.id,
                       'artifactName', imported.artifact_name,
                       'artifactSha256', imported.artifact_sha256,
                       'artifactSizeBytes', imported.artifact_size_bytes,
                       'sourceCreatedAt', to_char(
                           imported.source_created_at AT TIME ZONE 'UTC',
                           'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'
                       ),
                       'rowCount', imported.row_count,
                       'eligibleCount', imported.eligible_count,
                       'importStatus', imported.import_status,
                       'importManifestHash', imported.import_manifest_hash
                   ) ORDER BY imported.imported_at, imported.id)
              FROM push_quality_golden_corpus_imports imported
             WHERE imported.program_id = program.id
               AND imported.project_id = program.project_id
        ), '[]'::JSONB),
        'items', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                       'id', source.id,
                       'ordinal', source.ordinal,
                       'sourceKey', source.source_key,
                       'sourceCreatedAt', to_char(
                           source.source_created_at AT TIME ZONE 'UTC',
                           'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'
                       ),
                       'encryptedArtifactLocator',
                           source.encrypted_artifact_locator,
                       'contentSha256', source.content_sha256,
                       'normalizedSha256', source.normalized_sha256,
                       'sliceCodes', source.slice_codes,
                       'eligibilityStatus', source.eligibility_status,
                       'exclusionReason', source.exclusion_reason
                   ) ORDER BY source.ordinal, source.id)
              FROM push_quality_golden_source_items source
             WHERE source.program_id = program.id
               AND source.project_id = program.project_id
        ), '[]'::JSONB),
        'overlapDecisions', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                       'id', candidate.id,
                       'sourceItemId', candidate.source_item_id,
                       'candidateScope', candidate.candidate_scope,
                       'candidateKey', candidate.candidate_key,
                       'candidateHash', candidate.candidate_hash,
                       'similarity', candidate.similarity,
                       'status', candidate.status,
                       'decision', candidate.decision,
                       'reviewId', candidate.review_id,
                       'reviewHash', review.review_hash
                   ) ORDER BY candidate.source_item_id,
                              candidate.similarity DESC, candidate.id)
              FROM push_quality_golden_overlap_candidates candidate
         LEFT JOIN push_quality_golden_overlap_reviews review
                ON review.id = candidate.review_id
               AND review.program_id = candidate.program_id
               AND review.project_id = candidate.project_id
             WHERE candidate.program_id = program.id
               AND candidate.project_id = program.project_id
        ), '[]'::JSONB)
    )
      FROM push_quality_golden_programs program
     WHERE program.id = target_program_id
       AND program.project_id = target_project_id;
$$;

CREATE FUNCTION push_quality_golden_source_hash_v761(
    target_program_id UUID,
    target_project_id UUID
)
RETURNS CHAR(64)
LANGUAGE SQL
STABLE
AS $$
    SELECT encode(digest(convert_to(
        push_quality_golden_source_snapshot_v761(
            target_program_id, target_project_id
        )::TEXT,
        'UTF8'
    ), 'sha256'), 'hex')::CHAR(64);
$$;

CREATE TABLE push_quality_golden_corpus_attestations
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    event_sequence BIGINT NOT NULL,
    target_status VARCHAR(24) NOT NULL,
    reason_code VARCHAR(160),
    rationale VARCHAR(2000) NOT NULL,
    evidence JSONB NOT NULL,
    evidence_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    actor_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_quality_golden_corpus_attestation_program
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_quality_golden_corpus_attestation_program
        UNIQUE (program_id),
    CONSTRAINT uq_push_quality_golden_corpus_attestation_sequence
        UNIQUE (program_id, event_sequence),
    CONSTRAINT uq_push_quality_golden_corpus_attestation_idempotency
        UNIQUE (project_id, actor_id, idempotency_key_hash),
    CONSTRAINT ck_push_quality_golden_corpus_attestation_values CHECK (
        event_sequence = 1
        AND target_status IN ('CLEAN', 'CONTAMINATED')
        AND (
            target_status = 'CLEAN' AND reason_code IS NULL
            OR target_status = 'CONTAMINATED'
                AND reason_code ~ '^[A-Z][A-Z0-9_]{2,159}$'
        )
        AND btrim(rationale) <> ''
        AND jsonb_typeof(evidence) = 'object'
        AND evidence_hash ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(actor_id) <> ''
    )
);

CREATE FUNCTION push_quality_golden_corpus_attestation_snapshot_v761(
    target_program_id UUID,
    target_project_id UUID
)
RETURNS JSONB
LANGUAGE SQL
STABLE
AS $$
    SELECT jsonb_build_object(
        'schemaVersion', 'push-quality-golden-contamination-attestation-v1',
        'attestationId', attestation.id,
        'eventSequence', attestation.event_sequence,
        'targetStatus', attestation.target_status,
        'reasonCode', attestation.reason_code,
        'rationale', attestation.rationale,
        'evidence', attestation.evidence,
        'evidenceHash', attestation.evidence_hash,
        'actorUserId', attestation.actor_user_id,
        'occurredAt', to_char(
            attestation.occurred_at AT TIME ZONE 'UTC',
            'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'
        )
    )
      FROM push_quality_golden_corpus_attestations attestation
     WHERE attestation.program_id = target_program_id
       AND attestation.project_id = target_project_id;
$$;

CREATE FUNCTION validate_push_quality_golden_corpus_attestation_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    current_status VARCHAR(32);
    initial_target INTEGER;
    maximum_target INTEGER;
    eligible_count INTEGER;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(NEW.project_id, NEW.program_id)::TEXT,
        761
    ));
    SELECT program.status, program.initial_target_per_evaluator,
           program.maximum_target_per_evaluator
      INTO current_status, initial_target, maximum_target
      FROM push_quality_golden_programs program
     WHERE program.id = NEW.program_id
       AND program.project_id = NEW.project_id
     FOR UPDATE;
    IF NOT FOUND OR current_status <> 'REGISTRY_FROZEN' THEN
        RAISE EXCEPTION 'Golden corpus attestation requires a frozen registry'
            USING ERRCODE = '23514';
    END IF;
    IF NOT push_quality_golden_curator_allowed_v761(
        NEW.actor_user_id, NEW.project_id
    ) OR NEW.actor_id NOT IN (
        NEW.actor_user_id::TEXT,
        (SELECT actor.username FROM iam_users actor
          WHERE actor.id = NEW.actor_user_id)
    ) THEN
        RAISE EXCEPTION 'Golden corpus attestation requires the current independent curator'
            USING ERRCODE = '42501';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM push_quality_golden_program_participants participant
         WHERE participant.program_id = NEW.program_id
           AND participant.project_id = NEW.project_id
           AND participant.participant_user_id = NEW.actor_user_id
           AND participant.revoked_at IS NULL
    ) OR EXISTS (
        SELECT 1
          FROM push_quality_golden_evaluator_plans plan
          JOIN push_evaluator_template_versions version
            ON version.id = plan.evaluator_version_id
           AND version.evaluator_code = plan.evaluator_code
         WHERE plan.program_id = NEW.program_id
           AND plan.project_id = NEW.project_id
           AND version.created_by IN (
               NEW.actor_user_id::TEXT,
               (SELECT actor.username FROM iam_users actor
                 WHERE actor.id = NEW.actor_user_id)
           )
    ) THEN
        RAISE EXCEPTION 'Golden corpus attestor must be independent from workflow participants and evaluator authors'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.event_sequence <> 1
       OR NEW.evidence_hash <> encode(digest(convert_to(
           NEW.evidence::TEXT, 'UTF8'
       ), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'Golden corpus attestation identity or evidence hash is invalid'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.target_status = 'CLEAN' THEN
        SELECT count(*)::INTEGER INTO eligible_count
          FROM push_quality_golden_source_items source
         WHERE source.program_id = NEW.program_id
           AND source.project_id = NEW.project_id
           AND source.eligibility_status = 'ELIGIBLE';
        IF eligible_count NOT BETWEEN initial_target AND maximum_target
           OR NOT EXISTS (
               SELECT 1 FROM push_quality_golden_corpus_imports imported
                WHERE imported.program_id = NEW.program_id
                  AND imported.project_id = NEW.project_id
                  AND imported.import_status = 'IMPORTED'
                  AND imported.exact_overlap_count = 0
                  AND imported.normalized_overlap_count = 0
                  AND imported.pending_near_source_count = 0
           )
           OR EXISTS (
               SELECT 1 FROM push_quality_golden_source_items source
                WHERE source.program_id = NEW.program_id
                  AND source.project_id = NEW.project_id
                  AND source.eligibility_status IN ('PENDING', 'NEAR_REVIEW')
           )
           OR EXISTS (
               SELECT 1 FROM push_quality_golden_overlap_candidates candidate
                WHERE candidate.program_id = NEW.program_id
                  AND candidate.project_id = NEW.project_id
                  AND candidate.status <> 'REVIEWED'
           ) THEN
            RAISE EXCEPTION 'CLEAN Golden corpus attestation requires complete overlap evidence and an eligible reserve'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_corpus_attestation_validate_v761
    BEFORE INSERT ON push_quality_golden_corpus_attestations
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_corpus_attestation_v761();

CREATE FUNCTION reject_push_quality_golden_corpus_attestation_mutation_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Golden corpus attestations are append-only'
        USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER trg_push_quality_golden_corpus_attestation_immutable_v761
    BEFORE UPDATE OR DELETE ON push_quality_golden_corpus_attestations
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_corpus_attestation_mutation_v761();

CREATE INDEX ix_push_quality_golden_corpus_attestation_project_v761
    ON push_quality_golden_corpus_attestations(
        project_id, occurred_at DESC, id
    );

CREATE FUNCTION validate_push_quality_golden_roster_control_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program_status VARCHAR(32);
BEGIN
    SELECT status INTO program_status
      FROM push_quality_golden_programs
     WHERE id = NEW.program_id AND project_id = NEW.project_id;
    IF program_status <> 'DRAFT'
       OR EXISTS (
           SELECT 1
             FROM push_quality_golden_program_events event
            WHERE event.program_id = NEW.program_id
              AND event.project_id = NEW.project_id
              AND event.event_type = 'PARTICIPANTS_ASSIGNED'
       ) THEN
        RAISE EXCEPTION 'Golden participant roster is immutable after signed assignment'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_roster_control_v761
    BEFORE INSERT OR UPDATE ON push_quality_golden_program_participants
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_roster_control_v761();

CREATE FUNCTION validate_push_quality_golden_risk_control_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id THEN
        RAISE EXCEPTION 'Golden evaluator policy binding is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM push_quality_golden_program_events event
         WHERE event.program_id = NEW.program_id
           AND event.project_id = NEW.project_id
           AND event.event_type = 'RISK_DECISIONS_APPROVED'
    ) AND (
        NEW.qa_risk_mode IS DISTINCT FROM OLD.qa_risk_mode
        OR NEW.risk_decision_rationale
            IS DISTINCT FROM OLD.risk_decision_rationale
    ) THEN
        RAISE EXCEPTION 'Golden evaluator risk evidence is immutable after QA lead approval'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_risk_control_v761
    BEFORE UPDATE ON push_quality_golden_evaluator_plans
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_risk_control_v761();

DROP TRIGGER trg_push_quality_golden_program_update
    ON push_quality_golden_programs;

CREATE TRIGGER trg_push_quality_golden_program_update
    BEFORE UPDATE ON push_quality_golden_programs
    FOR EACH ROW
    WHEN (NOT (
        OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN'
        OR OLD.status = 'REGISTRY_FROZEN'
            AND NEW.status = 'CORPUS_FROZEN'
    ))
    EXECUTE FUNCTION guard_push_quality_golden_program_update();

CREATE FUNCTION validate_push_quality_golden_frozen_control_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    actual_catalog_count INTEGER;
    actual_catalog_digest CHAR(64);
    actual_registry_hash CHAR(64);
    actual_source_count INTEGER;
    actual_source_snapshot JSONB;
    actual_source_hash CHAR(64);
    actual_attestation_snapshot JSONB;
    actual_attestation_hash CHAR(64);
BEGIN
    IF OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN' THEN
        IF NEW.aggregate_revision <> OLD.aggregate_revision + 1
           OR NEW.id IS DISTINCT FROM OLD.id
           OR NEW.project_id IS DISTINCT FROM OLD.project_id
           OR NEW.profile_publication_id
                IS DISTINCT FROM OLD.profile_publication_id
           OR NEW.profile_id IS DISTINCT FROM OLD.profile_id
           OR NEW.profile_version IS DISTINCT FROM OLD.profile_version
           OR NEW.execution_plan_digest
                IS DISTINCT FROM OLD.execution_plan_digest
           OR NEW.active_catalog_digest
                IS DISTINCT FROM OLD.active_catalog_digest
           OR NEW.expected_evaluator_count
                IS DISTINCT FROM OLD.expected_evaluator_count
           OR NEW.initial_target_per_evaluator
                IS DISTINCT FROM OLD.initial_target_per_evaluator
           OR NEW.target_increment IS DISTINCT FROM OLD.target_increment
           OR NEW.maximum_target_per_evaluator
                IS DISTINCT FROM OLD.maximum_target_per_evaluator
           OR NEW.minimum_oracle_positive
                IS DISTINCT FROM OLD.minimum_oracle_positive
           OR NEW.minimum_oracle_negative
                IS DISTINCT FROM OLD.minimum_oracle_negative
           OR NEW.minimum_slice_size IS DISTINCT FROM OLD.minimum_slice_size
           OR NEW.minimum_agreement_alpha
                IS DISTINCT FROM OLD.minimum_agreement_alpha
           OR NEW.maximum_agreement_ci_half_width
                IS DISTINCT FROM OLD.maximum_agreement_ci_half_width
           OR NEW.created_by IS DISTINCT FROM OLD.created_by
           OR NEW.created_at IS DISTINCT FROM OLD.created_at
           OR NEW.source_cutoff_at IS NULL
           OR NEW.registry_hash IS NULL THEN
            RAISE EXCEPTION 'Golden registry freeze identity or revision is invalid'
                USING ERRCODE = '23514';
        END IF;

        SELECT count(*)::INTEGER,
               encode(digest(convert_to(string_agg(
                   definition.evaluator_code || ':'
                   || COALESCE(production.id::TEXT, 'MISSING') || ':'
                   || COALESCE(production.version_number::TEXT, 'MISSING')
                   || ':' || COALESCE(production.content_digest, 'MISSING')
                   || ':' || COALESCE(production.prompt_digest, 'MISSING'),
                   '|' ORDER BY definition.evaluator_code
               ), 'UTF8'), 'sha256'), 'hex')
          INTO actual_catalog_count, actual_catalog_digest
          FROM push_evaluator_template_definitions definition
          JOIN push_evaluator_template_versions current_version
            ON current_version.id = definition.current_version_id
           AND current_version.evaluator_code = definition.evaluator_code
     LEFT JOIN push_evaluator_template_versions production
            ON production.id = definition.production_version_id
           AND production.evaluator_code = definition.evaluator_code
         WHERE definition.lifecycle_state = 'ACTIVE'
           AND current_version.runtime_configuration_json
               ->> 'mechanism' = 'LLM';

        actual_registry_hash := push_quality_golden_registry_hash_v761(
            NEW.id, NEW.project_id, NEW.source_cutoff_at
        );

        IF actual_catalog_count <> NEW.expected_evaluator_count
           OR actual_catalog_digest IS NULL
           OR actual_catalog_digest <> NEW.active_catalog_digest
           OR actual_registry_hash IS NULL
           OR actual_registry_hash <> NEW.registry_hash
           OR (
               SELECT count(*)
                 FROM push_quality_golden_evaluator_plans plan
                WHERE plan.program_id = NEW.id
                  AND plan.project_id = NEW.project_id
           ) <> NEW.expected_evaluator_count
           OR EXISTS (
               SELECT 1
                 FROM push_evaluator_template_definitions definition
                 JOIN push_evaluator_template_versions current_version
                   ON current_version.id = definition.current_version_id
                  AND current_version.evaluator_code = definition.evaluator_code
            LEFT JOIN push_evaluator_template_versions production
                   ON production.id = definition.production_version_id
                  AND production.evaluator_code = definition.evaluator_code
            LEFT JOIN push_quality_golden_evaluator_plans plan
                   ON plan.program_id = NEW.id
                  AND plan.project_id = NEW.project_id
                  AND plan.evaluator_code = definition.evaluator_code
                WHERE definition.lifecycle_state = 'ACTIVE'
                  AND current_version.runtime_configuration_json
                      ->> 'mechanism' = 'LLM'
                  AND (
                      production.id IS NULL
                      OR plan.evaluator_version_id
                          IS DISTINCT FROM production.id
                      OR plan.evaluator_version_number
                          IS DISTINCT FROM production.version_number
                      OR plan.content_digest
                          IS DISTINCT FROM production.content_digest
                      OR plan.prompt_digest
                          IS DISTINCT FROM production.prompt_digest
                      OR plan.policy_version_id IS NULL
                      OR plan.qa_risk_mode IS NULL
                      OR plan.risk_decision_rationale IS NULL
                      OR plan.initial_target
                          IS DISTINCT FROM NEW.initial_target_per_evaluator
                      OR plan.maximum_target
                          IS DISTINCT FROM NEW.maximum_target_per_evaluator
                      OR NOT EXISTS (
                          SELECT 1
                            FROM push_evaluator_profile_publications publication
                            CROSS JOIN LATERAL jsonb_array_elements(
                                publication.evaluator_bindings_json
                            ) binding
                           WHERE publication.id = NEW.profile_publication_id
                             AND publication.project_id = NEW.project_id
                             AND binding IS NOT DISTINCT FROM
                                 plan.profile_binding_snapshot
                             AND binding ->> 'evaluatorCode'
                                 = definition.evaluator_code
                             AND binding ->> 'evaluatorVersionId'
                                 = production.id::TEXT
                      )
                  )
           ) THEN
            RAISE EXCEPTION 'Golden registry freeze failed: catalog, profile, policy or risk evidence drifted'
                USING ERRCODE = '23514';
        END IF;

        IF (
            SELECT count(*)
              FROM push_quality_golden_program_participants participant
              JOIN project_memberships membership
                ON membership.id = participant.membership_id
               AND membership.project_id = participant.project_id
               AND membership.user_id = participant.participant_user_id
               AND membership.revoked_at IS NULL
              JOIN iam_users actor
                ON actor.id = participant.participant_user_id
               AND actor.account_type = 'HUMAN'
               AND actor.identity_source = 'LOCAL'
               AND actor.status = 'ACTIVE'
               AND actor.interactive_login_allowed
             WHERE participant.program_id = NEW.id
               AND participant.project_id = NEW.project_id
               AND participant.revoked_at IS NULL
               AND push_quality_golden_role_allowed_v758(
                   participant.participant_user_id,
                   participant.participant_role
               )
        ) <> 4
           OR (
            SELECT count(DISTINCT participant.participant_role)
              FROM push_quality_golden_program_participants participant
             WHERE participant.program_id = NEW.id
               AND participant.project_id = NEW.project_id
               AND participant.revoked_at IS NULL
        ) <> 4
           OR (
            SELECT count(DISTINCT participant.participant_user_id)
              FROM push_quality_golden_program_participants participant
             WHERE participant.program_id = NEW.id
               AND participant.project_id = NEW.project_id
               AND participant.revoked_at IS NULL
        ) <> 4 THEN
            RAISE EXCEPTION 'Golden registry freeze requires four current independent human roles'
                USING ERRCODE = '23514';
        END IF;

        IF (
            SELECT count(*)
              FROM push_quality_golden_program_events event
              JOIN iam_users curator
                ON event.actor_id IN (curator.id::TEXT, curator.username)
             WHERE event.program_id = NEW.id
               AND event.project_id = NEW.project_id
               AND event.event_type = 'PARTICIPANTS_ASSIGNED'
               AND event.event_snapshot ->> 'assignedByUserId'
                   = curator.id::TEXT
               AND NOT EXISTS (
                   SELECT 1
                     FROM push_quality_golden_program_participants participant
                    WHERE participant.program_id = NEW.id
                      AND participant.project_id = NEW.project_id
                      AND participant.revoked_at IS NULL
                      AND participant.assigned_by <> curator.id
               )
        ) <> 1
           OR (
            SELECT count(*)
              FROM push_quality_golden_program_events event
              JOIN push_quality_golden_program_participants participant
                ON participant.program_id = event.program_id
               AND participant.project_id = event.project_id
               AND participant.participant_role = 'QA_LEAD'
               AND participant.revoked_at IS NULL
              JOIN iam_users qa_lead
                ON qa_lead.id = participant.participant_user_id
               AND event.actor_id IN (
                   qa_lead.id::TEXT, qa_lead.username
               )
             WHERE event.program_id = NEW.id
               AND event.project_id = NEW.project_id
               AND event.event_type = 'RISK_DECISIONS_APPROVED'
               AND event.event_snapshot ->> 'qaLeadUserId'
                   = qa_lead.id::TEXT
        ) <> 1
           OR (
            SELECT count(*)
              FROM push_quality_golden_program_events event
             WHERE event.program_id = NEW.id
               AND event.project_id = NEW.project_id
               AND event.aggregate_revision = NEW.aggregate_revision
               AND event.event_type = 'REGISTRY_FROZEN'
               AND event.from_status = 'DRAFT'
               AND event.to_status = 'REGISTRY_FROZEN'
               AND event.event_snapshot ->> 'registryHash'
                   = NEW.registry_hash
        ) <> 1 THEN
            RAISE EXCEPTION 'Golden registry freeze requires signed participant, QA risk and freeze events'
                USING ERRCODE = '23514';
        END IF;

        IF EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events event
              JOIN iam_users curator
                ON event.actor_id IN (curator.id::TEXT, curator.username)
             WHERE event.program_id = NEW.id
               AND event.project_id = NEW.project_id
               AND event.event_type = 'PARTICIPANTS_ASSIGNED'
               AND (
                   event.event_snapshot ->> 'assignedByUserId'
                       IS DISTINCT FROM curator.id::TEXT
                   OR event.event_snapshot -> 'participants'
                       IS DISTINCT FROM (
                           SELECT jsonb_agg(jsonb_build_object(
                               'id', participant.id,
                               'membershipId', participant.membership_id,
                               'participantUserId',
                                   participant.participant_user_id,
                               'participantRole',
                                   participant.participant_role,
                               'assignmentReason',
                                   participant.assignment_reason,
                               'assignedBy', participant.assigned_by,
                               'assignedAt', to_char(
                                   participant.assigned_at
                                       AT TIME ZONE 'UTC',
                                   'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'
                               )
                           ) ORDER BY participant.participant_role)
                             FROM push_quality_golden_program_participants
                                 participant
                            WHERE participant.program_id = NEW.id
                              AND participant.project_id = NEW.project_id
                              AND participant.revoked_at IS NULL
                       )
                   OR EXISTS (
                       SELECT 1
                         FROM push_quality_golden_program_participants
                             participant
                        WHERE participant.program_id = NEW.id
                          AND participant.project_id = NEW.project_id
                          AND participant.revoked_at IS NULL
                          AND participant.assigned_by <> curator.id
                   )
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events event
              JOIN push_quality_golden_program_participants qa_participant
                ON qa_participant.program_id = event.program_id
               AND qa_participant.project_id = event.project_id
               AND qa_participant.participant_role = 'QA_LEAD'
               AND qa_participant.revoked_at IS NULL
              JOIN iam_users qa_lead
                ON qa_lead.id = qa_participant.participant_user_id
               AND event.actor_id IN (
                   qa_lead.id::TEXT, qa_lead.username
               )
             WHERE event.program_id = NEW.id
               AND event.project_id = NEW.project_id
               AND event.event_type = 'RISK_DECISIONS_APPROVED'
               AND (
                   event.event_snapshot ->> 'qaLeadUserId'
                       IS DISTINCT FROM qa_lead.id::TEXT
                   OR event.event_snapshot -> 'riskDecisions'
                       IS DISTINCT FROM (
                           SELECT jsonb_agg(jsonb_build_object(
                               'evaluatorCode', plan.evaluator_code,
                               'evaluatorVersionId',
                                   plan.evaluator_version_id,
                               'evaluatorVersionNumber',
                                   plan.evaluator_version_number,
                               'contentDigest', plan.content_digest,
                               'promptDigest', plan.prompt_digest,
                               'profileBindingSnapshot',
                                   plan.profile_binding_snapshot,
                               'profileBindingHash',
                                   plan.profile_binding_hash,
                               'policyVersionId', plan.policy_version_id,
                               'systemRiskMode', plan.system_risk_mode,
                               'qaRiskMode', plan.qa_risk_mode,
                               'rationale',
                                   plan.risk_decision_rationale,
                               'initialTarget', plan.initial_target,
                               'requiredTarget', plan.required_target,
                               'maximumTarget', plan.maximum_target
                           ) ORDER BY plan.evaluator_code)
                             FROM push_quality_golden_evaluator_plans plan
                            WHERE plan.program_id = NEW.id
                              AND plan.project_id = NEW.project_id
                       )
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events event
              JOIN iam_users curator
                ON event.actor_id IN (curator.id::TEXT, curator.username)
             WHERE event.program_id = NEW.id
               AND event.project_id = NEW.project_id
               AND event.aggregate_revision = NEW.aggregate_revision
               AND event.event_type = 'REGISTRY_FROZEN'
               AND (
                   event.event_snapshot ->> 'curatorUserId'
                       IS DISTINCT FROM curator.id::TEXT
                   OR event.event_snapshot -> 'registrySnapshot'
                       IS DISTINCT FROM
                           push_quality_golden_registry_snapshot_v761(
                               NEW.id, NEW.project_id,
                               NEW.source_cutoff_at
                           )
                   OR event.event_snapshot ->> 'registryHash'
                       IS DISTINCT FROM NEW.registry_hash
               )
        ) THEN
            RAISE EXCEPTION 'Golden registry signed evidence does not match canonical database state'
                USING ERRCODE = '23514';
        END IF;

        IF EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events curator_event
         LEFT JOIN iam_users curator
                ON curator_event.actor_id IN (
                    curator.id::TEXT, curator.username
                )
             WHERE curator_event.program_id = NEW.id
               AND curator_event.project_id = NEW.project_id
               AND curator_event.event_type IN (
                   'PROGRAM_DRAFT_CREATED', 'PARTICIPANTS_ASSIGNED',
                   'REGISTRY_FROZEN'
               )
               AND (
                   curator.id IS NULL
                   OR NOT push_quality_golden_curator_allowed_v761(
                       curator.id, NEW.project_id
                   )
               )
        ) THEN
            RAISE EXCEPTION 'Golden registry requires current project-scoped curator authority'
                USING ERRCODE = '23514';
        END IF;

        IF EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events curator_event
              JOIN iam_users curator
                ON curator_event.actor_id IN (
                    curator.id::TEXT, curator.username
                )
              JOIN push_quality_golden_program_participants participant
                ON participant.program_id = curator_event.program_id
               AND participant.project_id = curator_event.project_id
               AND participant.participant_user_id = curator.id
               AND participant.revoked_at IS NULL
             WHERE curator_event.program_id = NEW.id
               AND curator_event.project_id = NEW.project_id
               AND curator_event.event_type IN (
                   'PROGRAM_DRAFT_CREATED', 'PARTICIPANTS_ASSIGNED',
                   'REGISTRY_FROZEN'
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events curator_event
              JOIN iam_users curator
                ON curator_event.actor_id IN (
                    curator.id::TEXT, curator.username
                )
              JOIN push_quality_golden_evaluator_plans plan
                ON plan.program_id = curator_event.program_id
               AND plan.project_id = curator_event.project_id
              JOIN push_evaluator_template_versions version
                ON version.id = plan.evaluator_version_id
               AND version.evaluator_code = plan.evaluator_code
             WHERE curator_event.program_id = NEW.id
               AND curator_event.project_id = NEW.project_id
               AND curator_event.event_type IN (
                   'PROGRAM_DRAFT_CREATED', 'PARTICIPANTS_ASSIGNED',
                   'REGISTRY_FROZEN'
               )
               AND version.created_by IN (
                   curator.id::TEXT, curator.username
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events curator_event
              JOIN iam_users curator
                ON curator_event.actor_id IN (
                    curator.id::TEXT, curator.username
                )
              JOIN push_quality_golden_program_participants participant
                ON participant.program_id = curator_event.program_id
               AND participant.project_id = curator_event.project_id
               AND participant.participant_user_id = curator.id
               AND participant.revoked_at IS NULL
             WHERE curator_event.program_id = NEW.id
               AND curator_event.project_id = NEW.project_id
               AND curator_event.event_type IN (
                   'PROGRAM_DRAFT_CREATED', 'PARTICIPANTS_ASSIGNED',
                   'REGISTRY_FROZEN', 'GOLDEN_CORPUS_IMPORTED',
                   'GOLDEN_NEAR_MATCH_SOURCE_RESOLVED', 'CORPUS_FROZEN',
                   'PROGRAM_LABELING_STARTED'
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_overlap_reviews review
              JOIN iam_users reviewer
                ON review.reviewer_id IN (
                    reviewer.id::TEXT, reviewer.username
                )
              JOIN push_quality_golden_program_participants participant
                ON participant.program_id = review.program_id
               AND participant.project_id = review.project_id
               AND participant.participant_user_id = reviewer.id
               AND participant.revoked_at IS NULL
             WHERE review.program_id = NEW.id
               AND review.project_id = NEW.project_id
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events curator_event
              JOIN iam_users curator
                ON curator_event.actor_id IN (
                    curator.id::TEXT, curator.username
                )
              JOIN push_quality_golden_evaluator_plans plan
                ON plan.program_id = curator_event.program_id
               AND plan.project_id = curator_event.project_id
              JOIN push_evaluator_template_versions version
                ON version.id = plan.evaluator_version_id
               AND version.evaluator_code = plan.evaluator_code
             WHERE curator_event.program_id = NEW.id
               AND curator_event.project_id = NEW.project_id
               AND curator_event.event_type IN (
                   'PROGRAM_DRAFT_CREATED', 'PARTICIPANTS_ASSIGNED',
                   'REGISTRY_FROZEN', 'GOLDEN_CORPUS_IMPORTED',
                   'GOLDEN_NEAR_MATCH_SOURCE_RESOLVED', 'CORPUS_FROZEN',
                   'PROGRAM_LABELING_STARTED'
               )
               AND version.created_by IN (
                   curator.id::TEXT, curator.username
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_overlap_reviews review
              JOIN iam_users reviewer
                ON review.reviewer_id IN (
                    reviewer.id::TEXT, reviewer.username
                )
              JOIN push_quality_golden_evaluator_plans plan
                ON plan.program_id = review.program_id
               AND plan.project_id = review.project_id
              JOIN push_evaluator_template_versions version
                ON version.id = plan.evaluator_version_id
               AND version.evaluator_code = plan.evaluator_code
             WHERE review.program_id = NEW.id
               AND review.project_id = NEW.project_id
               AND version.created_by IN (
                   reviewer.id::TEXT, reviewer.username
               )
        ) THEN
            RAISE EXCEPTION 'Golden curators must be independent from workflow participants and evaluator authors'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF OLD.status = 'REGISTRY_FROZEN'
       AND NEW.status = 'CORPUS_FROZEN' THEN
        actual_source_snapshot :=
            push_quality_golden_source_snapshot_v761(
                NEW.id, NEW.project_id
            );
        actual_source_hash := push_quality_golden_source_hash_v761(
            NEW.id, NEW.project_id
        );
        actual_attestation_snapshot :=
            push_quality_golden_corpus_attestation_snapshot_v761(
                NEW.id, NEW.project_id
            );
        actual_attestation_hash := encode(digest(convert_to(
            actual_attestation_snapshot::TEXT, 'UTF8'
        ), 'sha256'), 'hex');
        SELECT count(*)::INTEGER INTO actual_source_count
          FROM push_quality_golden_source_items source
         WHERE source.program_id = NEW.id
           AND source.project_id = NEW.project_id
           AND source.eligibility_status = 'ELIGIBLE';

        IF NEW.aggregate_revision <> OLD.aggregate_revision + 1
           OR NEW.id IS DISTINCT FROM OLD.id
           OR NEW.project_id IS DISTINCT FROM OLD.project_id
           OR NEW.profile_publication_id
                IS DISTINCT FROM OLD.profile_publication_id
           OR NEW.profile_id IS DISTINCT FROM OLD.profile_id
           OR NEW.profile_version IS DISTINCT FROM OLD.profile_version
           OR NEW.execution_plan_digest
                IS DISTINCT FROM OLD.execution_plan_digest
           OR NEW.active_catalog_digest
                IS DISTINCT FROM OLD.active_catalog_digest
           OR NEW.expected_evaluator_count
                IS DISTINCT FROM OLD.expected_evaluator_count
           OR NEW.registry_hash IS DISTINCT FROM OLD.registry_hash
           OR NEW.initial_target_per_evaluator
                IS DISTINCT FROM OLD.initial_target_per_evaluator
           OR NEW.target_increment IS DISTINCT FROM OLD.target_increment
           OR NEW.maximum_target_per_evaluator
                IS DISTINCT FROM OLD.maximum_target_per_evaluator
           OR NEW.minimum_oracle_positive
                IS DISTINCT FROM OLD.minimum_oracle_positive
           OR NEW.minimum_oracle_negative
                IS DISTINCT FROM OLD.minimum_oracle_negative
           OR NEW.minimum_slice_size
                IS DISTINCT FROM OLD.minimum_slice_size
           OR NEW.minimum_agreement_alpha
                IS DISTINCT FROM OLD.minimum_agreement_alpha
           OR NEW.maximum_agreement_ci_half_width
                IS DISTINCT FROM OLD.maximum_agreement_ci_half_width
           OR NEW.source_cutoff_at IS DISTINCT FROM OLD.source_cutoff_at
           OR NEW.created_by IS DISTINCT FROM OLD.created_by
           OR NEW.created_at IS DISTINCT FROM OLD.created_at
           OR NEW.published_dataset_id IS NOT NULL
           OR NEW.published_revision_id IS NOT NULL
           OR NEW.golden_snapshot_hash IS NOT NULL
           OR NEW.published_at IS NOT NULL THEN
            RAISE EXCEPTION 'Golden corpus freeze identity or revision is invalid'
                USING ERRCODE = '23514';
        END IF;

        IF actual_source_snapshot IS NULL
           OR actual_source_hash IS NULL
           OR NEW.source_manifest IS DISTINCT FROM actual_source_snapshot
           OR NEW.source_manifest_hash IS DISTINCT FROM actual_source_hash
           OR actual_source_count <> NEW.source_item_count
           OR actual_source_count NOT BETWEEN
                NEW.initial_target_per_evaluator
                AND NEW.maximum_target_per_evaluator
           OR NEW.overlap_status <> 'PASS'
           OR NEW.exact_overlap_count <> 0
           OR NEW.normalized_overlap_count <> 0
           OR NEW.pending_near_duplicate_count <> 0
           OR NEW.contamination_status <> 'CLEAN'
           OR actual_attestation_snapshot IS NULL
           OR actual_attestation_snapshot ->> 'targetStatus' <> 'CLEAN'
           OR NEW.contamination_evidence
                IS DISTINCT FROM actual_attestation_snapshot
           OR NEW.contamination_evidence_hash
                IS DISTINCT FROM actual_attestation_hash
           OR EXISTS (
               SELECT 1
                 FROM push_quality_golden_source_items source
                WHERE source.program_id = NEW.id
                  AND source.project_id = NEW.project_id
                  AND (
                      source.eligibility_status IN ('PENDING', 'NEAR_REVIEW')
                      OR source.eligibility_status = 'ELIGIBLE'
                          AND source.source_created_at <= NEW.source_cutoff_at
                  )
           )
           OR EXISTS (
               SELECT 1
                 FROM push_quality_golden_overlap_candidates candidate
                WHERE candidate.program_id = NEW.id
                  AND candidate.project_id = NEW.project_id
                  AND candidate.status <> 'REVIEWED'
           ) THEN
            RAISE EXCEPTION 'Golden corpus freeze requires exact canonical source and CLEAN attestation evidence'
                USING ERRCODE = '23514';
        END IF;

        IF (
            SELECT count(*)
              FROM push_quality_golden_program_events event
              JOIN iam_users curator
                ON event.actor_id IN (curator.id::TEXT, curator.username)
             WHERE event.program_id = NEW.id
               AND event.project_id = NEW.project_id
               AND event.aggregate_revision = NEW.aggregate_revision
               AND event.event_type = 'CORPUS_FROZEN'
               AND event.from_status = 'REGISTRY_FROZEN'
               AND event.to_status = 'CORPUS_FROZEN'
               AND push_quality_golden_curator_allowed_v761(
                   curator.id, NEW.project_id
               )
               AND NOT EXISTS (
                   SELECT 1
                     FROM push_quality_golden_program_participants participant
                    WHERE participant.program_id = NEW.id
                      AND participant.project_id = NEW.project_id
                      AND participant.participant_user_id = curator.id
                      AND participant.revoked_at IS NULL
               )
               AND event.event_snapshot ->> 'curatorUserId'
                   = curator.id::TEXT
               AND event.event_snapshot -> 'sourceManifest'
                   IS NOT DISTINCT FROM actual_source_snapshot
               AND event.event_snapshot ->> 'sourceManifestHash'
                   = actual_source_hash
               AND event.event_snapshot ->> 'contaminationAttestationId'
                   = actual_attestation_snapshot ->> 'attestationId'
               AND event.event_snapshot ->> 'contaminationEvidenceHash'
                   = actual_attestation_hash
        ) <> 1 THEN
            RAISE EXCEPTION 'Golden corpus freeze requires one exact signed curator event'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF OLD.status IN (
        'REGISTRY_FROZEN', 'CORPUS_FROZEN', 'LABELING',
        'READY_TO_PUBLISH'
    ) AND NEW.registry_hash IS DISTINCT FROM OLD.registry_hash THEN
        RAISE EXCEPTION 'Golden registry evidence is immutable after freeze'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status IN (
        'CORPUS_FROZEN', 'LABELING', 'READY_TO_PUBLISH'
    ) AND (
        NEW.source_cutoff_at IS DISTINCT FROM OLD.source_cutoff_at
        OR NEW.source_manifest IS DISTINCT FROM OLD.source_manifest
        OR NEW.source_manifest_hash IS DISTINCT FROM OLD.source_manifest_hash
        OR NEW.source_item_count IS DISTINCT FROM OLD.source_item_count
        OR NEW.overlap_status IS DISTINCT FROM OLD.overlap_status
        OR NEW.exact_overlap_count IS DISTINCT FROM OLD.exact_overlap_count
        OR NEW.normalized_overlap_count
            IS DISTINCT FROM OLD.normalized_overlap_count
        OR NEW.pending_near_duplicate_count
            IS DISTINCT FROM OLD.pending_near_duplicate_count
        OR NEW.contamination_status IS DISTINCT FROM OLD.contamination_status
        OR NEW.contamination_evidence
            IS DISTINCT FROM OLD.contamination_evidence
        OR NEW.contamination_evidence_hash
            IS DISTINCT FROM OLD.contamination_evidence_hash
    ) THEN
        RAISE EXCEPTION 'Golden corpus evidence is immutable after freeze'
            USING ERRCODE = '23514';
    END IF;

    IF (
        OLD.status = 'CORPUS_FROZEN' AND NEW.status = 'LABELING'
        OR OLD.status = 'LABELING' AND NEW.status = 'READY_TO_PUBLISH'
        OR OLD.status = 'READY_TO_PUBLISH' AND NEW.status = 'PUBLISHED'
    ) THEN
        IF (
            SELECT count(*)
              FROM push_quality_golden_program_participants participant
              JOIN project_memberships membership
                ON membership.id = participant.membership_id
               AND membership.project_id = participant.project_id
               AND membership.user_id = participant.participant_user_id
               AND membership.revoked_at IS NULL
              JOIN iam_users actor
                ON actor.id = participant.participant_user_id
               AND actor.account_type = 'HUMAN'
               AND actor.identity_source = 'LOCAL'
               AND actor.status = 'ACTIVE'
               AND actor.interactive_login_allowed
             WHERE participant.program_id = NEW.id
               AND participant.project_id = NEW.project_id
               AND participant.revoked_at IS NULL
               AND push_quality_golden_role_allowed_v758(
                   participant.participant_user_id,
                   participant.participant_role
               )
        ) <> 4
           OR (
            SELECT count(DISTINCT participant.participant_role)
              FROM push_quality_golden_program_participants participant
             WHERE participant.program_id = NEW.id
               AND participant.project_id = NEW.project_id
               AND participant.revoked_at IS NULL
           ) <> 4
           OR (
            SELECT count(DISTINCT participant.participant_user_id)
              FROM push_quality_golden_program_participants participant
             WHERE participant.program_id = NEW.id
               AND participant.project_id = NEW.project_id
               AND participant.revoked_at IS NULL
        ) <> 4 THEN
            RAISE EXCEPTION 'Golden workflow transition requires four current independent human roles'
                USING ERRCODE = '23514';
        END IF;

        IF EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events curator_event
         LEFT JOIN iam_users curator
                ON curator_event.actor_id IN (
                    curator.id::TEXT, curator.username
                )
             WHERE curator_event.program_id = NEW.id
               AND curator_event.project_id = NEW.project_id
               AND curator_event.event_type IN (
                   'PROGRAM_DRAFT_CREATED', 'PARTICIPANTS_ASSIGNED',
                   'REGISTRY_FROZEN', 'GOLDEN_CORPUS_IMPORTED',
                   'GOLDEN_NEAR_MATCH_SOURCE_RESOLVED', 'CORPUS_FROZEN',
                   'PROGRAM_LABELING_STARTED'
               )
               AND (
                   curator.id IS NULL
                   OR NOT push_quality_golden_curator_allowed_v761(
                       curator.id, NEW.project_id
                   )
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_overlap_reviews review
         LEFT JOIN iam_users reviewer
                ON review.reviewer_id IN (
                    reviewer.id::TEXT, reviewer.username
                )
             WHERE review.program_id = NEW.id
               AND review.project_id = NEW.project_id
               AND (
                   reviewer.id IS NULL
                   OR NOT push_quality_golden_curator_allowed_v761(
                       reviewer.id, NEW.project_id
                   )
               )
        ) THEN
            RAISE EXCEPTION 'Golden release transition requires current project-scoped curator authority'
                USING ERRCODE = '23514';
        END IF;

        IF EXISTS (
            SELECT 1
              FROM push_quality_golden_program_participants participant
              JOIN iam_users actor
                ON actor.id = participant.participant_user_id
             WHERE participant.program_id = NEW.id
               AND participant.project_id = NEW.project_id
               AND participant.revoked_at IS NULL
               AND (
                   NEW.created_by IN (actor.id::TEXT, actor.username)
                   OR EXISTS (
                       SELECT 1
                         FROM push_quality_golden_source_items source
                        WHERE source.program_id = NEW.id
                          AND source.project_id = NEW.project_id
                          AND source.created_by IN (
                              actor.id::TEXT, actor.username
                          )
                   )
                   OR EXISTS (
                       SELECT 1
                         FROM push_quality_golden_evaluator_plans plan
                         JOIN push_evaluator_template_versions version
                           ON version.id = plan.evaluator_version_id
                          AND version.evaluator_code = plan.evaluator_code
                        WHERE plan.program_id = NEW.id
                          AND plan.project_id = NEW.project_id
                          AND version.created_by IN (
                              actor.id::TEXT, actor.username
                          )
                   )
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events curator_event
              JOIN iam_users curator
                ON curator_event.actor_id IN (
                    curator.id::TEXT, curator.username
                )
              JOIN push_quality_golden_program_participants participant
                ON participant.program_id = curator_event.program_id
               AND participant.project_id = curator_event.project_id
               AND participant.participant_user_id = curator.id
               AND participant.revoked_at IS NULL
             WHERE curator_event.program_id = NEW.id
               AND curator_event.project_id = NEW.project_id
               AND curator_event.event_type IN (
                   'PROGRAM_DRAFT_CREATED', 'PARTICIPANTS_ASSIGNED',
                   'REGISTRY_FROZEN', 'GOLDEN_CORPUS_IMPORTED',
                   'GOLDEN_NEAR_MATCH_SOURCE_RESOLVED', 'CORPUS_FROZEN',
                   'PROGRAM_LABELING_STARTED'
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_overlap_reviews review
              JOIN iam_users reviewer
                ON review.reviewer_id IN (
                    reviewer.id::TEXT, reviewer.username
                )
              JOIN push_quality_golden_program_participants participant
                ON participant.program_id = review.program_id
               AND participant.project_id = review.project_id
               AND participant.participant_user_id = reviewer.id
               AND participant.revoked_at IS NULL
             WHERE review.program_id = NEW.id
               AND review.project_id = NEW.project_id
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_program_events curator_event
              JOIN iam_users curator
                ON curator_event.actor_id IN (
                    curator.id::TEXT, curator.username
                )
              JOIN push_quality_golden_evaluator_plans plan
                ON plan.program_id = curator_event.program_id
               AND plan.project_id = curator_event.project_id
              JOIN push_evaluator_template_versions version
                ON version.id = plan.evaluator_version_id
               AND version.evaluator_code = plan.evaluator_code
             WHERE curator_event.program_id = NEW.id
               AND curator_event.project_id = NEW.project_id
               AND curator_event.event_type IN (
                   'PROGRAM_DRAFT_CREATED', 'PARTICIPANTS_ASSIGNED',
                   'REGISTRY_FROZEN', 'GOLDEN_CORPUS_IMPORTED',
                   'GOLDEN_NEAR_MATCH_SOURCE_RESOLVED', 'CORPUS_FROZEN',
                   'PROGRAM_LABELING_STARTED'
               )
               AND version.created_by IN (
                   curator.id::TEXT, curator.username
               )
        ) OR EXISTS (
            SELECT 1
              FROM push_quality_golden_overlap_reviews review
              JOIN iam_users reviewer
                ON review.reviewer_id IN (
                    reviewer.id::TEXT, reviewer.username
                )
              JOIN push_quality_golden_evaluator_plans plan
                ON plan.program_id = review.program_id
               AND plan.project_id = review.project_id
              JOIN push_evaluator_template_versions version
                ON version.id = plan.evaluator_version_id
               AND version.evaluator_code = plan.evaluator_code
             WHERE review.program_id = NEW.id
               AND review.project_id = NEW.project_id
               AND version.created_by IN (
                   reviewer.id::TEXT, reviewer.username
               )
        ) THEN
            RAISE EXCEPTION 'Golden participants and curators must be independent from evaluators and corpus preparation'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_frozen_control_v761
    BEFORE UPDATE ON push_quality_golden_programs
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_frozen_control_v761();

REVOKE ALL ON FUNCTION
    validate_push_quality_golden_frozen_control_v761() FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_registry_snapshot_v761(UUID, UUID, TIMESTAMPTZ)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_registry_hash_v761(UUID, UUID, TIMESTAMPTZ)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_curator_allowed_v761(UUID, UUID)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_source_snapshot_v761(UUID, UUID)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_source_hash_v761(UUID, UUID)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_corpus_attestation_snapshot_v761(UUID, UUID)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    validate_push_quality_golden_corpus_attestation_v761()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    reject_push_quality_golden_corpus_attestation_mutation_v761()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    validate_push_quality_golden_roster_control_v761() FROM PUBLIC;
REVOKE ALL ON FUNCTION
    validate_push_quality_golden_risk_control_v761() FROM PUBLIC;
REVOKE ALL ON TABLE push_quality_golden_corpus_attestations FROM PUBLIC;

DO $golden_labeling_v761_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_frozen_control_v761()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_roster_control_v761()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_risk_control_v761()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_corpus_attestation_v761()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            reject_push_quality_golden_corpus_attestation_mutation_v761()
            FROM qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_registry_snapshot_v761(
                UUID, UUID, TIMESTAMPTZ
            ) TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_registry_hash_v761(
                UUID, UUID, TIMESTAMPTZ
            ) TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_curator_allowed_v761(UUID, UUID)
            TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_source_snapshot_v761(UUID, UUID)
            TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_source_hash_v761(UUID, UUID)
            TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_corpus_attestation_snapshot_v761(UUID, UUID)
            TO qa_runtime;
        REVOKE ALL ON TABLE push_quality_golden_corpus_attestations
            FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_corpus_attestations TO qa_runtime;
    END IF;
END;
$golden_labeling_v761_runtime_acl$;

COMMENT ON FUNCTION validate_push_quality_golden_frozen_control_v761() IS
    'Freezes registry/corpus evidence and revalidates four independent HUMAN participants at every release-bearing Golden transition without blocking security revocation.';

-- A frozen corpus is a reserve, not an instruction to expose every row to the
-- reviewers at once.  Each annotation queue starts with the first closed wave
-- and can later advance by the program increment.  Both the manifest and its
-- digest are derived by the database from the exact ordered source rows.
CREATE FUNCTION push_quality_golden_sample_snapshot_v761(
    target_program_id UUID,
    target_project_id UUID,
    target_size INTEGER
)
RETURNS JSONB
LANGUAGE sql
STABLE
AS $$
    SELECT CASE
        WHEN target_size < 1
          OR target_size > program.source_item_count
          OR selected.item_count <> target_size
        THEN NULL
        ELSE jsonb_build_object(
            'schemaVersion', 'push-quality-golden-selected-wave-v1',
            'programId', program.id,
            'projectId', program.project_id,
            'sourceManifestHash', program.source_manifest_hash,
            'selectedSize', target_size,
            'items', selected.items
        )
    END
      FROM push_quality_golden_programs program
      CROSS JOIN LATERAL (
          SELECT count(*)::INTEGER AS item_count,
                 COALESCE(jsonb_agg(jsonb_build_object(
                     'sourceItemId', source.id,
                     'ordinal', source.ordinal,
                     'sourceKey', source.source_key,
                     'contentSha256', source.content_sha256,
                     'normalizedSha256', source.normalized_sha256,
                     'sliceCodes', source.slice_codes
                 ) ORDER BY source.ordinal, source.id), '[]'::JSONB) AS items
            FROM (
                SELECT value.*
                  FROM push_quality_golden_source_items value
                 WHERE value.program_id = program.id
                   AND value.project_id = program.project_id
                   AND value.eligibility_status = 'ELIGIBLE'
                 ORDER BY value.ordinal, value.id
                 LIMIT target_size
            ) source
      ) selected
     WHERE program.id = target_program_id
       AND program.project_id = target_project_id;
$$;

CREATE FUNCTION push_quality_golden_sample_hash_v761(
    target_program_id UUID,
    target_project_id UUID,
    target_size INTEGER
)
RETURNS CHAR(64)
LANGUAGE sql
STABLE
AS $$
    SELECT encode(digest(convert_to(snapshot.value::TEXT, 'UTF8'), 'sha256'), 'hex')
      FROM (SELECT push_quality_golden_sample_snapshot_v761(
                       target_program_id, target_project_id, target_size
                   ) AS value) snapshot
     WHERE snapshot.value IS NOT NULL;
$$;

CREATE FUNCTION push_quality_golden_sampling_design_hash_v761(
    target_program_id UUID,
    target_project_id UUID,
    target_plan_id UUID,
    target_size INTEGER
)
RETURNS CHAR(64)
LANGUAGE sql
STABLE
AS $$
    SELECT encode(digest(convert_to(
        'golden-held-out-closed-wave-v1:' || target_program_id::TEXT || ':'
        || target_project_id::TEXT || ':' || target_plan_id::TEXT || ':'
        || target_size::TEXT || ':' || sample_hash,
        'UTF8'
    ), 'sha256'), 'hex')
      FROM (SELECT push_quality_golden_sample_hash_v761(
                       target_program_id, target_project_id, target_size
                   ) AS sample_hash) evidence
     WHERE sample_hash IS NOT NULL;
$$;

CREATE OR REPLACE FUNCTION validate_push_quality_golden_batch_insert_v759()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program push_quality_golden_programs%ROWTYPE;
    plan push_quality_golden_evaluator_plans%ROWTYPE;
    expected_sample JSONB;
    expected_sample_hash CHAR(64);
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
    expected_sample := push_quality_golden_sample_snapshot_v761(
        program.id, program.project_id, plan.required_target
    );
    expected_sample_hash := push_quality_golden_sample_hash_v761(
        program.id, program.project_id, plan.required_target
    );
    expected_design_digest := push_quality_golden_sampling_design_hash_v761(
        program.id, program.project_id, plan.id, plan.required_target
    );

    IF program.id IS NULL
       OR program.status NOT IN ('CORPUS_FROZEN', 'LABELING')
       OR program.source_item_count IS NULL
       OR program.source_manifest IS NULL
       OR program.source_manifest_hash IS NULL
       OR plan.id IS NULL
       OR plan.status <> 'PLANNED'
       OR plan.required_target > program.source_item_count
       OR plan.policy_version_id IS DISTINCT FROM NEW.policy_version_id
       OR expected_sample IS NULL
       OR expected_sample_hash IS NULL
       OR expected_design_digest IS NULL
       OR NEW.status <> 'LABELING'
       OR NEW.aggregate_revision <> 1
       OR NEW.target_size IS DISTINCT FROM plan.required_target
       OR NEW.selected_size IS DISTINCT FROM plan.required_target
       OR NEW.adjudicated_size <> 0
       OR NEW.remaining_labels IS DISTINCT FROM plan.required_target
       OR NEW.sampling_frame_snapshot IS DISTINCT FROM program.source_manifest
       OR NEW.sampling_frame_hash IS DISTINCT FROM program.source_manifest_hash
       OR NEW.selected_sample_manifest IS DISTINCT FROM expected_sample
       OR NEW.selected_sample_hash IS DISTINCT FROM expected_sample_hash
       OR NEW.sampling_design_digest IS DISTINCT FROM expected_design_digest
       OR NEW.sampling_seed IS NOT NULL
       OR NEW.retention_policy_version
            IS DISTINCT FROM 'push-quality-golden-held-out-retention-v1'
       OR NEW.raw_content_retention_until IS NOT NULL
       OR NOT NEW.retention_hold_active
       OR NEW.updated_at IS DISTINCT FROM NEW.created_at THEN
        RAISE EXCEPTION 'Golden annotation batch is not exact closed-wave LABELING evidence'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION check_push_quality_golden_batch_units_v759()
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
           WITH expected AS (
               SELECT source.id
                 FROM push_quality_golden_source_items source
                WHERE source.program_id = NEW.golden_program_id
                  AND source.project_id = NEW.project_id
                  AND source.eligibility_status = 'ELIGIBLE'
                ORDER BY source.ordinal, source.id
                LIMIT NEW.selected_size
           )
           SELECT 1
             FROM expected
            WHERE NOT EXISTS (
                SELECT 1
                  FROM push_quality_annotation_units unit
                 WHERE unit.batch_id = NEW.id
                   AND unit.project_id = NEW.project_id
                   AND unit.golden_program_id = NEW.golden_program_id
                   AND unit.golden_source_item_id = expected.id
            )
       )
       OR EXISTS (
           WITH expected AS (
               SELECT source.id
                 FROM push_quality_golden_source_items source
                WHERE source.program_id = NEW.golden_program_id
                  AND source.project_id = NEW.project_id
                  AND source.eligibility_status = 'ELIGIBLE'
                ORDER BY source.ordinal, source.id
                LIMIT NEW.selected_size
           )
           SELECT 1
             FROM push_quality_annotation_units unit
        LEFT JOIN expected ON expected.id = unit.golden_source_item_id
            WHERE unit.batch_id = NEW.id
              AND unit.project_id = NEW.project_id
              AND expected.id IS NULL
       ) THEN
        RAISE EXCEPTION 'Golden annotation batch does not contain the exact selected closed wave'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

REVOKE ALL ON FUNCTION
    push_quality_golden_sample_snapshot_v761(UUID, UUID, INTEGER)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_sample_hash_v761(UUID, UUID, INTEGER)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_sampling_design_hash_v761(UUID, UUID, UUID, INTEGER)
    FROM PUBLIC;

DO $golden_closed_wave_v761_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_sample_snapshot_v761(UUID, UUID, INTEGER)
            TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_sample_hash_v761(UUID, UUID, INTEGER)
            TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_sampling_design_hash_v761(
                UUID, UUID, UUID, INTEGER
            ) TO qa_runtime;
    END IF;
END;
$golden_closed_wave_v761_runtime_acl$;

-- Readiness is a typed, server-derived transition.  The snapshot is required
-- for READY and INSUFFICIENT_EVIDENCE alike; a later wave may reopen either
-- result, but only by the exact program increment and against the same queue.
CREATE OR REPLACE FUNCTION guard_push_quality_golden_plan_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program push_quality_golden_programs%ROWTYPE;
BEGIN
    SELECT * INTO program
      FROM push_quality_golden_programs
     WHERE id = OLD.program_id AND project_id = OLD.project_id;
    IF program.status IN ('READY_TO_PUBLISH', 'PUBLISHED', 'CANCELLED') THEN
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
    IF program.status <> 'DRAFT' AND (
        NEW.qa_risk_mode IS DISTINCT FROM OLD.qa_risk_mode
        OR NEW.risk_decision_rationale IS DISTINCT FROM OLD.risk_decision_rationale
        OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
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
        OR OLD.status IN ('READY', 'INSUFFICIENT_EVIDENCE')
           AND NEW.status IN ('LABELING', 'BLOCKED')
        OR OLD.status = 'BLOCKED'
           AND NEW.status = 'PLANNED' AND program.status = 'DRAFT'
    ) THEN
        RAISE EXCEPTION 'Invalid Golden evaluator plan transition'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'PLANNED' AND NEW.status = 'LABELING'
       AND (
           program.status <> 'CORPUS_FROZEN'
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
                  AND batch.selected_size = NEW.required_target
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

    IF OLD.status = 'LABELING'
       AND NEW.status IN ('READY', 'INSUFFICIENT_EVIDENCE')
       AND (
           program.status <> 'LABELING'
           OR NEW.required_target IS DISTINCT FROM OLD.required_target
           OR NEW.readiness_snapshot IS NULL
           OR NEW.readiness_hash IS NULL
           OR NEW.readiness_snapshot ->> 'programId' <> NEW.program_id::TEXT
           OR NEW.readiness_snapshot ->> 'projectId' <> NEW.project_id::TEXT
           OR NEW.readiness_snapshot ->> 'planId' <> NEW.id::TEXT
           OR NEW.readiness_snapshot ->> 'evaluatorCode' <> NEW.evaluator_code
           OR NEW.readiness_snapshot ->> 'batchId'
                <> NEW.annotation_batch_id::TEXT
           OR (NEW.readiness_snapshot ->> 'requiredTarget')::INTEGER
                <> NEW.required_target
           OR (NEW.readiness_snapshot ->> 'labeledCount')::INTEGER
                <> NEW.labeled_count
           OR (NEW.readiness_snapshot ->> 'oraclePositiveCount')::INTEGER
                <> NEW.oracle_positive_count
           OR (NEW.readiness_snapshot ->> 'oracleNegativeCount')::INTEGER
                <> NEW.oracle_negative_count
           OR (NEW.readiness_snapshot ->> 'minimumSliceCount')::INTEGER
                <> NEW.minimum_slice_count
           OR NEW.readiness_snapshot ->> 'status' <> NEW.status
           OR NOT EXISTS (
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
           )
       ) THEN
        RAISE EXCEPTION 'Golden readiness evidence is incomplete or mismatched'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status IN ('READY', 'INSUFFICIENT_EVIDENCE')
       AND NEW.status = 'LABELING'
       AND (
           program.status <> 'LABELING'
           OR NEW.required_target
                IS DISTINCT FROM OLD.required_target + program.target_increment
           OR NEW.required_target > NEW.maximum_target
           OR NEW.labeled_count IS DISTINCT FROM OLD.labeled_count
           OR NEW.oracle_positive_count
                IS DISTINCT FROM OLD.oracle_positive_count
           OR NEW.oracle_negative_count
                IS DISTINCT FROM OLD.oracle_negative_count
           OR NEW.minimum_slice_count IS DISTINCT FROM OLD.minimum_slice_count
           OR NEW.agreement_alpha_lower IS NOT NULL
           OR NEW.agreement_ci_half_width IS NOT NULL
           OR NEW.readiness_snapshot IS NOT NULL
           OR NEW.readiness_hash IS NOT NULL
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
                  AND batch.selected_size = NEW.required_target
                  AND batch.adjudicated_size = OLD.labeled_count
           )
       ) THEN
        RAISE EXCEPTION 'Golden evaluator wave expansion is not exact'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'READY' AND (
        NEW.labeled_count < NEW.required_target
        OR NEW.oracle_positive_count < program.minimum_oracle_positive
        OR NEW.oracle_negative_count < program.minimum_oracle_negative
        OR NEW.minimum_slice_count < program.minimum_slice_size
        OR NEW.agreement_alpha_lower < program.minimum_agreement_alpha
        OR NEW.agreement_ci_half_width
            > program.maximum_agreement_ci_half_width
    ) THEN
        RAISE EXCEPTION 'READY Golden evaluator does not meet the program thresholds'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

-- Preserve all production-monitoring transition rules while admitting one
-- tightly constrained Golden READY_TO_PUBLISH -> LABELING wave expansion.
CREATE OR REPLACE FUNCTION guard_push_quality_annotation_batch_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program push_quality_golden_programs%ROWTYPE;
    expected_sample JSONB;
    expected_sample_hash CHAR(64);
    expected_design_hash CHAR(64);
BEGIN
    IF OLD.source_type = 'GOLDEN_HELD_OUT'
       AND OLD.status = 'READY_TO_PUBLISH'
       AND NEW.status = 'LABELING' THEN
        SELECT * INTO program
          FROM push_quality_golden_programs source
         WHERE source.id = OLD.golden_program_id
           AND source.project_id = OLD.project_id;
        expected_sample := push_quality_golden_sample_snapshot_v761(
            OLD.golden_program_id, OLD.project_id, NEW.selected_size
        );
        expected_sample_hash := push_quality_golden_sample_hash_v761(
            OLD.golden_program_id, OLD.project_id, NEW.selected_size
        );
        expected_design_hash :=
            push_quality_golden_sampling_design_hash_v761(
                OLD.golden_program_id, OLD.project_id,
                OLD.golden_evaluator_plan_id, NEW.selected_size
            );
        IF program.id IS NULL
           OR program.status <> 'LABELING'
           OR NEW.id IS DISTINCT FROM OLD.id
           OR NEW.project_id IS DISTINCT FROM OLD.project_id
           OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
           OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
           OR NEW.source_type IS DISTINCT FROM OLD.source_type
           OR NEW.golden_program_id IS DISTINCT FROM OLD.golden_program_id
           OR NEW.golden_evaluator_plan_id
                IS DISTINCT FROM OLD.golden_evaluator_plan_id
           OR NEW.sampling_frame_snapshot
                IS DISTINCT FROM OLD.sampling_frame_snapshot
           OR NEW.sampling_frame_hash IS DISTINCT FROM OLD.sampling_frame_hash
           OR NEW.selected_size
                IS DISTINCT FROM OLD.selected_size + program.target_increment
           OR NEW.target_size IS DISTINCT FROM NEW.selected_size
           OR NEW.selected_size > program.source_item_count
           OR NEW.selected_size > program.maximum_target_per_evaluator
           OR NEW.adjudicated_size IS DISTINCT FROM OLD.selected_size
           OR OLD.adjudicated_size IS DISTINCT FROM OLD.selected_size
           OR NEW.remaining_labels IS DISTINCT FROM program.target_increment
           OR NEW.selected_sample_manifest IS DISTINCT FROM expected_sample
           OR NEW.selected_sample_hash IS DISTINCT FROM expected_sample_hash
           OR NEW.sampling_design_digest IS DISTINCT FROM expected_design_hash
           OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
           OR NEW.retention_policy_version
                IS DISTINCT FROM OLD.retention_policy_version
           OR NEW.raw_content_retention_until
                IS DISTINCT FROM OLD.raw_content_retention_until
           OR NEW.retention_hold_active
                IS DISTINCT FROM OLD.retention_hold_active
           OR NEW.published_dataset_id
                IS DISTINCT FROM OLD.published_dataset_id
           OR NEW.published_revision_id
                IS DISTINCT FROM OLD.published_revision_id
           OR NEW.created_by IS DISTINCT FROM OLD.created_by
           OR NEW.created_at IS DISTINCT FROM OLD.created_at
           OR NEW.updated_at <= OLD.updated_at THEN
            RAISE EXCEPTION 'Golden annotation queue expansion is not exact'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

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

DROP TRIGGER IF EXISTS trg_push_quality_golden_batch_units_update_v761
    ON push_quality_annotation_batches;
CREATE CONSTRAINT TRIGGER trg_push_quality_golden_batch_units_update_v761
    AFTER UPDATE OF selected_size, status
    ON push_quality_annotation_batches
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_push_quality_golden_batch_units_v759();

REVOKE ALL ON FUNCTION guard_push_quality_golden_plan_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_annotation_batch_update() FROM PUBLIC;

-- One unified HELD_OUT candidate is assembled only after every evaluator plan
-- is READY.  Materialization and the QA-lead decision are deliberately split:
-- the curator cannot attest CLEAN and the QA lead cannot alter the candidate.
CREATE TABLE push_quality_golden_release_candidates
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    revision_id UUID NOT NULL,
    system_recommendation VARCHAR(32) NOT NULL,
    selected_item_count INTEGER NOT NULL,
    evaluator_count INTEGER NOT NULL,
    revision_content_hash CHAR(64) NOT NULL,
    release_snapshot JSONB NOT NULL,
    release_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_by_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    correlation_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_release_program UNIQUE (program_id),
    CONSTRAINT uq_push_quality_golden_release_scope
        UNIQUE (id, program_id, project_id),
    CONSTRAINT fk_push_quality_golden_release_program
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_release_dataset
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_release_revision
        FOREIGN KEY (revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_release_candidate CHECK (
        system_recommendation = 'READY_TO_PUBLISH'
        AND selected_item_count > 0
        AND evaluator_count > 0
        AND revision_content_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(release_snapshot) = 'object'
        AND release_hash ~ '^[0-9a-f]{64}$'
        AND release_hash = encode(digest(
            convert_to(release_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(created_by) <> ''
    )
);

CREATE TABLE push_quality_golden_release_decisions
(
    id UUID PRIMARY KEY,
    candidate_id UUID NOT NULL,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    qa_lead_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    verdict VARCHAR(16) NOT NULL,
    rationale VARCHAR(2000) NOT NULL,
    system_recommendation VARCHAR(32) NOT NULL,
    release_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    correlation_id UUID NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_release_decision UNIQUE (candidate_id),
    CONSTRAINT fk_push_quality_golden_release_decision_candidate
        FOREIGN KEY (candidate_id, program_id, project_id)
        REFERENCES push_quality_golden_release_candidates(
            id, program_id, project_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_release_decision CHECK (
        verdict IN ('APPROVED', 'REJECTED')
        AND btrim(rationale) <> ''
        AND length(rationale) BETWEEN 10 AND 2000
        AND system_recommendation = 'READY_TO_PUBLISH'
        AND release_hash ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE FUNCTION push_quality_golden_release_oracle_v761(
    target_program_id UUID,
    target_project_id UUID,
    target_source_item_id UUID
)
RETURNS JSONB
LANGUAGE sql
STABLE
AS $$
    SELECT jsonb_object_agg(
        evidence.evaluator_code,
        jsonb_build_object(
            'decision', CASE evidence.final_label
                WHEN 'PASS' THEN 'PASS'
                WHEN 'FAIL' THEN 'BLOCK'
                ELSE 'ABSTAIN'
            END,
            'findingCodes', '[]'::JSONB,
            'humanLabel', evidence.final_label,
            'annotationUnitId', evidence.unit_id,
            'annotationBatchId', evidence.batch_id,
            'evaluatorVersionId', evidence.evaluator_version_id,
            'evaluatorVersionNumber', evidence.evaluator_version_number,
            'contentDigest', evidence.content_digest,
            'promptDigest', evidence.prompt_digest,
            'profileBindingHash', evidence.profile_binding_hash,
            'policyVersionId', evidence.policy_version_id,
            'readinessHash', evidence.readiness_hash,
            'reviewerA', jsonb_build_object(
                'voteId', evidence.reviewer_a_vote_id,
                'reviewerId', evidence.reviewer_a_id,
                'voteRevision', evidence.reviewer_a_revision,
                'label', evidence.reviewer_a_label
            ),
            'reviewerB', jsonb_build_object(
                'voteId', evidence.reviewer_b_vote_id,
                'reviewerId', evidence.reviewer_b_id,
                'voteRevision', evidence.reviewer_b_revision,
                'label', evidence.reviewer_b_label
            ),
            'adjudicator', CASE
                WHEN evidence.adjudicator_vote_id IS NULL THEN NULL
                ELSE jsonb_build_object(
                    'voteId', evidence.adjudicator_vote_id,
                    'reviewerId', evidence.adjudicator_id,
                    'voteRevision', evidence.adjudicator_revision,
                    'label', evidence.adjudicator_label
                )
            END
        ) ORDER BY evidence.evaluator_code
    )
      FROM (
          SELECT plan.evaluator_code, plan.evaluator_version_id,
                 plan.evaluator_version_number, plan.content_digest,
                 plan.prompt_digest, plan.profile_binding_hash,
                 plan.policy_version_id, plan.readiness_hash,
                 batch.id AS batch_id, unit.id AS unit_id,
                 reviewer_a.id AS reviewer_a_vote_id,
                 reviewer_a.reviewer_id AS reviewer_a_id,
                 reviewer_a.vote_revision AS reviewer_a_revision,
                 reviewer_a.label AS reviewer_a_label,
                 reviewer_b.id AS reviewer_b_vote_id,
                 reviewer_b.reviewer_id AS reviewer_b_id,
                 reviewer_b.vote_revision AS reviewer_b_revision,
                 reviewer_b.label AS reviewer_b_label,
                 adjudicator.id AS adjudicator_vote_id,
                 adjudicator.reviewer_id AS adjudicator_id,
                 adjudicator.vote_revision AS adjudicator_revision,
                 adjudicator.label AS adjudicator_label,
                 CASE
                     WHEN adjudicator.label IS NOT NULL
                         THEN adjudicator.label
                     WHEN reviewer_a.label = reviewer_b.label
                         THEN reviewer_a.label
                     ELSE NULL
                 END AS final_label
            FROM push_quality_golden_evaluator_plans plan
            JOIN push_quality_annotation_batches batch
              ON batch.id = plan.annotation_batch_id
             AND batch.project_id = plan.project_id
             AND batch.evaluator_code = plan.evaluator_code
             AND batch.golden_program_id = plan.program_id
             AND batch.golden_evaluator_plan_id = plan.id
             AND batch.source_type = 'GOLDEN_HELD_OUT'
             AND batch.status = 'READY_TO_PUBLISH'
            JOIN push_quality_annotation_units unit
              ON unit.batch_id = batch.id
             AND unit.project_id = batch.project_id
             AND unit.evaluator_code = batch.evaluator_code
             AND unit.golden_program_id = plan.program_id
             AND unit.golden_source_item_id = target_source_item_id
             AND unit.assignment_state = 'ADJUDICATED'
       LEFT JOIN LATERAL (
                 SELECT vote.id, vote.reviewer_id,
                        vote.vote_revision, vote.label
                   FROM push_quality_annotation_votes vote
                  WHERE vote.unit_id = unit.id
                    AND vote.reviewer_role = 'REVIEWER_A'
                  ORDER BY vote.vote_revision DESC
                  LIMIT 1
            ) reviewer_a ON TRUE
       LEFT JOIN LATERAL (
                 SELECT vote.id, vote.reviewer_id,
                        vote.vote_revision, vote.label
                   FROM push_quality_annotation_votes vote
                  WHERE vote.unit_id = unit.id
                    AND vote.reviewer_role = 'REVIEWER_B'
                  ORDER BY vote.vote_revision DESC
                  LIMIT 1
            ) reviewer_b ON TRUE
       LEFT JOIN LATERAL (
                 SELECT vote.id, vote.reviewer_id,
                        vote.vote_revision, vote.label
                   FROM push_quality_annotation_votes vote
                  WHERE vote.unit_id = unit.id
                    AND vote.reviewer_role = 'ADJUDICATOR'
                  ORDER BY vote.vote_revision DESC
                  LIMIT 1
            ) adjudicator ON TRUE
           WHERE plan.program_id = target_program_id
             AND plan.project_id = target_project_id
             AND plan.status = 'READY'
             AND reviewer_a.id IS NOT NULL
             AND reviewer_b.id IS NOT NULL
             AND CASE
                    WHEN adjudicator.label IS NOT NULL
                        THEN adjudicator.label
                    WHEN reviewer_a.label = reviewer_b.label
                        THEN reviewer_a.label
                    ELSE NULL
                 END IS NOT NULL
      ) evidence;
$$;

CREATE FUNCTION push_quality_golden_release_snapshot_v761(
    target_program_id UUID,
    target_project_id UUID,
    target_dataset_id UUID,
    target_revision_id UUID
)
RETURNS JSONB
LANGUAGE sql
STABLE
AS $$
    SELECT jsonb_build_object(
        'schemaVersion', 'push-quality-golden-release-snapshot-v1',
        'programId', program.id,
        'projectId', program.project_id,
        'registryHash', program.registry_hash,
        'sourceManifestHash', program.source_manifest_hash,
        'profilePublicationId', program.profile_publication_id,
        'profileId', program.profile_id,
        'profileVersion', program.profile_version,
        'executionPlanDigest', program.execution_plan_digest,
        'systemRecommendation',
            readiness.event_snapshot ->> 'recommendation',
        'readinessEventHash', readiness.event_hash,
        'datasetId', dataset.id,
        'revisionId', revision.id,
        'revisionContentHash', revision.content_sha256,
        'selectedItemCount', revision.item_count,
        'evaluatorCount', program.expected_evaluator_count,
        'evaluatorBindings', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                       'evaluatorCode', plan.evaluator_code,
                       'evaluatorVersionId', plan.evaluator_version_id,
                       'evaluatorVersionNumber',
                           plan.evaluator_version_number,
                       'contentDigest', plan.content_digest,
                       'promptDigest', plan.prompt_digest,
                       'profileBindingHash', plan.profile_binding_hash,
                       'policyVersionId', plan.policy_version_id,
                       'readinessHash', plan.readiness_hash
                   ) ORDER BY plan.evaluator_code)
              FROM push_quality_golden_evaluator_plans plan
             WHERE plan.program_id = program.id
               AND plan.project_id = program.project_id
        ), '[]'::JSONB),
        'items', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                       'sourceItemId', item.item_id,
                       'ordinal', item.ordinal,
                       'contentSha256', source.content_sha256,
                       'normalizedSha256', source.normalized_sha256,
                       'sliceCodes', source.slice_codes,
                       'oracleHash', encode(digest(convert_to(
                           item.oracle_snapshot::TEXT, 'UTF8'
                       ), 'sha256'), 'hex')
                   ) ORDER BY item.ordinal, item.item_id)
              FROM push_quality_dataset_revision_items item
              JOIN push_quality_golden_source_items source
                ON source.id = item.item_id
               AND source.program_id = program.id
               AND source.project_id = program.project_id
             WHERE item.revision_id = revision.id
               AND item.project_id = program.project_id
               AND item.dataset_id = dataset.id
        ), '[]'::JSONB)
    )
      FROM push_quality_golden_programs program
      JOIN push_quality_golden_program_events readiness
        ON readiness.program_id = program.id
       AND readiness.project_id = program.project_id
       AND readiness.aggregate_revision = program.aggregate_revision
       AND readiness.event_type = 'PROGRAM_READINESS_ASSESSED'
      JOIN push_quality_datasets dataset
        ON dataset.id = target_dataset_id
       AND dataset.project_id = program.project_id
       AND dataset.purpose = 'HELD_OUT'
      JOIN push_quality_dataset_revisions revision
        ON revision.id = target_revision_id
       AND revision.project_id = program.project_id
       AND revision.dataset_id = dataset.id
       AND revision.purpose = 'HELD_OUT'
     WHERE program.id = target_program_id
       AND program.project_id = target_project_id;
$$;

CREATE FUNCTION push_quality_golden_release_hash_v761(
    target_program_id UUID,
    target_project_id UUID,
    target_dataset_id UUID,
    target_revision_id UUID
)
RETURNS CHAR(64)
LANGUAGE sql
STABLE
AS $$
    SELECT encode(digest(convert_to(snapshot.value::TEXT, 'UTF8'), 'sha256'), 'hex')
      FROM (SELECT push_quality_golden_release_snapshot_v761(
                       target_program_id, target_project_id,
                       target_dataset_id, target_revision_id
                   ) AS value) snapshot
     WHERE snapshot.value IS NOT NULL;
$$;

CREATE FUNCTION validate_push_quality_golden_release_candidate_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program push_quality_golden_programs%ROWTYPE;
    revision push_quality_dataset_revisions%ROWTYPE;
    expected_snapshot JSONB;
    expected_hash CHAR(64);
    selected_target INTEGER;
BEGIN
    SELECT * INTO program
      FROM push_quality_golden_programs value
     WHERE value.id = NEW.program_id
       AND value.project_id = NEW.project_id
     FOR UPDATE;
    SELECT * INTO revision
      FROM push_quality_dataset_revisions value
     WHERE value.id = NEW.revision_id
       AND value.project_id = NEW.project_id
       AND value.dataset_id = NEW.dataset_id;
    SELECT min(plan.required_target) INTO selected_target
      FROM push_quality_golden_evaluator_plans plan
     WHERE plan.program_id = NEW.program_id
       AND plan.project_id = NEW.project_id;
    expected_snapshot := push_quality_golden_release_snapshot_v761(
        NEW.program_id, NEW.project_id, NEW.dataset_id, NEW.revision_id
    );
    expected_hash := push_quality_golden_release_hash_v761(
        NEW.program_id, NEW.project_id, NEW.dataset_id, NEW.revision_id
    );

    IF program.id IS NULL
       OR program.status <> 'LABELING'
       OR program.aggregate_revision < 1
       OR NEW.created_by NOT IN (
           NEW.created_by_user_id::TEXT,
           COALESCE((SELECT actor.username FROM iam_users actor
                      WHERE actor.id = NEW.created_by_user_id), '')
       )
       OR NOT push_quality_golden_curator_allowed_v761(
           NEW.created_by_user_id, NEW.project_id
       )
       OR EXISTS (
           SELECT 1
             FROM push_quality_golden_program_participants participant
            WHERE participant.program_id = NEW.program_id
              AND participant.project_id = NEW.project_id
              AND participant.participant_user_id = NEW.created_by_user_id
              AND participant.revoked_at IS NULL
       )
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_program_events readiness
            WHERE readiness.program_id = NEW.program_id
              AND readiness.project_id = NEW.project_id
              AND readiness.aggregate_revision = program.aggregate_revision
              AND readiness.event_type = 'PROGRAM_READINESS_ASSESSED'
              AND readiness.event_snapshot ->> 'recommendation'
                  = 'READY_TO_PUBLISH'
       )
       OR (
           SELECT count(*)
             FROM push_quality_golden_evaluator_plans plan
            WHERE plan.program_id = NEW.program_id
              AND plan.project_id = NEW.project_id
              AND plan.status = 'READY'
              AND plan.required_target = selected_target
              AND plan.readiness_hash IS NOT NULL
       ) <> program.expected_evaluator_count
       OR (
           SELECT count(*)
             FROM push_quality_annotation_batches batch
            WHERE batch.golden_program_id = NEW.program_id
              AND batch.project_id = NEW.project_id
              AND batch.source_type = 'GOLDEN_HELD_OUT'
              AND batch.status = 'READY_TO_PUBLISH'
              AND batch.selected_size = selected_target
              AND batch.adjudicated_size = selected_target
       ) <> program.expected_evaluator_count
       OR selected_target IS NULL
       OR NEW.selected_item_count <> selected_target
       OR NEW.evaluator_count <> program.expected_evaluator_count
       OR revision.id IS NULL
       OR revision.purpose <> 'HELD_OUT'
       OR revision.item_count <> selected_target
       OR revision.content_sha256 <> NEW.revision_content_hash
       OR revision.contamination_status <> 'UNKNOWN'
       OR EXISTS (
           SELECT 1
             FROM push_evaluator_quality_revision_contamination_events event
            WHERE event.revision_id = NEW.revision_id
              AND event.project_id = NEW.project_id
       )
       OR (
           SELECT count(*)
             FROM push_quality_dataset_revision_items item
            WHERE item.revision_id = NEW.revision_id
              AND item.project_id = NEW.project_id
              AND item.dataset_id = NEW.dataset_id
              AND item.label_status = 'ADJUDICATED'
       ) <> selected_target
       OR EXISTS (
           SELECT 1
             FROM push_quality_dataset_revision_items item
        LEFT JOIN (
                   SELECT source.id
                     FROM push_quality_golden_source_items source
                    WHERE source.program_id = NEW.program_id
                      AND source.project_id = NEW.project_id
                      AND source.eligibility_status = 'ELIGIBLE'
                    ORDER BY source.ordinal, source.id
                    LIMIT selected_target
             ) selected ON selected.id = item.item_id
            WHERE item.revision_id = NEW.revision_id
              AND item.project_id = NEW.project_id
              AND item.dataset_id = NEW.dataset_id
              AND selected.id IS NULL
       )
       OR EXISTS (
           SELECT 1
             FROM push_quality_dataset_revision_items item
             JOIN push_quality_golden_evaluator_plans plan
               ON plan.program_id = NEW.program_id
              AND plan.project_id = NEW.project_id
            WHERE item.revision_id = NEW.revision_id
              AND item.project_id = NEW.project_id
              AND item.dataset_id = NEW.dataset_id
              AND NOT (item.oracle_snapshot
                  -> 'evaluatorExpectations' ? plan.evaluator_code)
       )
       OR expected_snapshot IS NULL
       OR NEW.release_snapshot IS DISTINCT FROM expected_snapshot
       OR NEW.release_hash IS DISTINCT FROM expected_hash THEN
        RAISE EXCEPTION 'Golden release candidate is incomplete, stale or unauthorized'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_release_decision_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    candidate push_quality_golden_release_candidates%ROWTYPE;
    effective_contamination VARCHAR(24);
BEGIN
    SELECT value.* INTO candidate
      FROM push_quality_golden_release_candidates value
     WHERE value.id = NEW.candidate_id
       AND value.program_id = NEW.program_id
       AND value.project_id = NEW.project_id;
    SELECT evidence.contamination_status INTO effective_contamination
      FROM push_evaluator_quality_dataset_revision_evidence evidence
     WHERE evidence.id = candidate.revision_id
       AND evidence.project_id = NEW.project_id;
    IF candidate.id IS NULL
       OR NEW.system_recommendation <> candidate.system_recommendation
       OR NEW.release_hash <> candidate.release_hash
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_programs program
            WHERE program.id = NEW.program_id
              AND program.project_id = NEW.project_id
              AND program.status = 'READY_TO_PUBLISH'
       )
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_program_participants participant
             JOIN project_memberships membership
               ON membership.id = participant.membership_id
              AND membership.project_id = participant.project_id
              AND membership.user_id = participant.participant_user_id
              AND membership.revoked_at IS NULL
             JOIN iam_users actor
               ON actor.id = participant.participant_user_id
              AND actor.account_type = 'HUMAN'
              AND actor.identity_source = 'LOCAL'
              AND actor.status = 'ACTIVE'
              AND actor.interactive_login_allowed
            WHERE participant.program_id = NEW.program_id
              AND participant.project_id = NEW.project_id
              AND participant.participant_role = 'QA_LEAD'
              AND participant.participant_user_id = NEW.qa_lead_user_id
              AND participant.revoked_at IS NULL
              AND push_quality_golden_role_allowed_v758(
                  participant.participant_user_id, 'QA_LEAD'
              )
       )
       OR (NEW.verdict = 'APPROVED'
           AND effective_contamination <> 'CLEAN')
       OR (NEW.verdict = 'REJECTED'
           AND effective_contamination <> 'UNKNOWN') THEN
        RAISE EXCEPTION 'Golden release decision requires the exact active QA lead and candidate state'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_release_transition_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    candidate push_quality_golden_release_candidates%ROWTYPE;
BEGIN
    IF OLD.status = 'LABELING' AND NEW.status = 'READY_TO_PUBLISH' THEN
        SELECT value.* INTO candidate
          FROM push_quality_golden_release_candidates value
         WHERE value.program_id = NEW.id
           AND value.project_id = NEW.project_id;
        IF candidate.id IS NULL
           OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
           OR NEW.published_dataset_id IS NOT NULL
           OR NEW.published_revision_id IS NOT NULL
           OR NEW.golden_snapshot_hash IS NOT NULL
           OR NEW.published_at IS NOT NULL
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_golden_program_events event
                WHERE event.program_id = NEW.id
                  AND event.project_id = NEW.project_id
                  AND event.aggregate_revision = NEW.aggregate_revision
                  AND event.event_type = 'GOLDEN_RELEASE_MATERIALIZED'
                  AND event.from_status = 'LABELING'
                  AND event.to_status = 'READY_TO_PUBLISH'
                  AND event.event_snapshot ->> 'candidateId'
                      = candidate.id::TEXT
                  AND event.event_snapshot ->> 'releaseHash'
                      = candidate.release_hash
           ) THEN
            RAISE EXCEPTION 'Golden READY_TO_PUBLISH requires one exact immutable release candidate'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF OLD.status = 'READY_TO_PUBLISH' AND NEW.status = 'PUBLISHED' THEN
        SELECT value.* INTO candidate
          FROM push_quality_golden_release_candidates value
         WHERE value.program_id = NEW.id
           AND value.project_id = NEW.project_id;
        IF candidate.id IS NULL
           OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
           OR NEW.published_dataset_id IS DISTINCT FROM candidate.dataset_id
           OR NEW.published_revision_id IS DISTINCT FROM candidate.revision_id
           OR NEW.golden_snapshot_hash IS DISTINCT FROM candidate.release_hash
           OR NEW.published_at IS NULL
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_golden_release_decisions decision
                 JOIN push_evaluator_quality_dataset_revision_evidence evidence
                   ON evidence.id = candidate.revision_id
                  AND evidence.project_id = candidate.project_id
                WHERE decision.candidate_id = candidate.id
                  AND decision.program_id = candidate.program_id
                  AND decision.project_id = candidate.project_id
                  AND decision.verdict = 'APPROVED'
                  AND decision.release_hash = candidate.release_hash
                  AND evidence.contamination_status = 'CLEAN'
           )
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_golden_program_events event
                WHERE event.program_id = NEW.id
                  AND event.project_id = NEW.project_id
                  AND event.aggregate_revision = NEW.aggregate_revision
                  AND event.event_type = 'GOLDEN_RELEASE_APPROVED'
                  AND event.from_status = 'READY_TO_PUBLISH'
                  AND event.to_status = 'PUBLISHED'
                  AND event.event_snapshot ->> 'candidateId'
                      = candidate.id::TEXT
                  AND event.event_snapshot ->> 'releaseHash'
                      = candidate.release_hash
           ) THEN
            RAISE EXCEPTION 'Golden publication requires exact QA approval and CLEAN release evidence'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION reject_push_quality_golden_release_mutation_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Golden release candidates and decisions are append-only'
        USING ERRCODE = '23514';
END;
$$;

CREATE FUNCTION guard_push_quality_golden_release_dataset_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    value JSONB;
    protected BOOLEAN;
BEGIN
    value := CASE WHEN TG_OP = 'DELETE' THEN to_jsonb(OLD) ELSE to_jsonb(NEW) END;
    IF TG_TABLE_NAME = 'push_quality_datasets' THEN
        SELECT EXISTS (
            SELECT 1 FROM push_quality_golden_release_candidates candidate
             WHERE candidate.dataset_id = (value ->> 'id')::UUID
        ) INTO protected;
    ELSIF TG_TABLE_NAME IN (
        'push_quality_dataset_items', 'push_quality_dataset_revisions'
    ) THEN
        SELECT EXISTS (
            SELECT 1 FROM push_quality_golden_release_candidates candidate
             WHERE candidate.dataset_id = (value ->> 'dataset_id')::UUID
        ) INTO protected;
    ELSE
        SELECT EXISTS (
            SELECT 1 FROM push_quality_golden_release_candidates candidate
             WHERE candidate.revision_id = (value ->> 'revision_id')::UUID
        ) INTO protected;
    END IF;
    IF protected THEN
        RAISE EXCEPTION 'Golden release dataset is immutable after materialization'
            USING ERRCODE = '23514';
    END IF;
    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_release_candidate_validate_v761
    BEFORE INSERT ON push_quality_golden_release_candidates
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_release_candidate_v761();
CREATE TRIGGER trg_push_quality_golden_release_candidate_append_only_v761
    BEFORE UPDATE OR DELETE ON push_quality_golden_release_candidates
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_release_mutation_v761();
CREATE TRIGGER trg_push_quality_golden_release_decision_validate_v761
    BEFORE INSERT ON push_quality_golden_release_decisions
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_release_decision_v761();
CREATE TRIGGER trg_push_quality_golden_release_decision_append_only_v761
    BEFORE UPDATE OR DELETE ON push_quality_golden_release_decisions
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_release_mutation_v761();
CREATE TRIGGER trg_push_quality_golden_release_transition_v761
    BEFORE UPDATE ON push_quality_golden_programs
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_release_transition_v761();

CREATE TRIGGER trg_push_quality_golden_release_dataset_v761
    BEFORE UPDATE OR DELETE ON push_quality_datasets
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_release_dataset_v761();
CREATE TRIGGER trg_push_quality_golden_release_dataset_item_v761
    BEFORE INSERT OR UPDATE OR DELETE ON push_quality_dataset_items
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_release_dataset_v761();
CREATE TRIGGER trg_push_quality_golden_release_revision_v761
    BEFORE INSERT ON push_quality_dataset_revisions
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_release_dataset_v761();
CREATE TRIGGER trg_push_quality_golden_release_revision_item_v761
    BEFORE INSERT ON push_quality_dataset_revision_items
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_release_dataset_v761();

-- V757's publication branch checked the raw contamination column, which V753
-- intentionally freezes at UNKNOWN.  Keep its guard for every other update,
-- and route the two release transitions through the exact V761 guard above.
DROP TRIGGER trg_push_quality_golden_program_update
    ON push_quality_golden_programs;
CREATE TRIGGER trg_push_quality_golden_program_update
    BEFORE UPDATE ON push_quality_golden_programs
    FOR EACH ROW
    WHEN (NOT (
        OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN'
        OR OLD.status = 'REGISTRY_FROZEN'
            AND NEW.status = 'CORPUS_FROZEN'
        OR OLD.status = 'LABELING'
            AND NEW.status = 'READY_TO_PUBLISH'
        OR OLD.status = 'READY_TO_PUBLISH'
            AND NEW.status = 'PUBLISHED'
    ))
    EXECUTE FUNCTION guard_push_quality_golden_program_update();

REVOKE ALL ON TABLE
    push_quality_golden_release_candidates,
    push_quality_golden_release_decisions
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_release_oracle_v761(UUID, UUID, UUID)
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_release_snapshot_v761(UUID, UUID, UUID, UUID)
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_golden_release_hash_v761(UUID, UUID, UUID, UUID)
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    validate_push_quality_golden_release_candidate_v761()
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    validate_push_quality_golden_release_decision_v761()
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    validate_push_quality_golden_release_transition_v761()
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    reject_push_quality_golden_release_mutation_v761()
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    guard_push_quality_golden_release_dataset_v761()
FROM PUBLIC;

DO $golden_release_v761_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON TABLE
            push_quality_golden_release_candidates,
            push_quality_golden_release_decisions
        FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_release_candidates,
            push_quality_golden_release_decisions
        TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_release_oracle_v761(UUID, UUID, UUID),
            push_quality_golden_release_snapshot_v761(
                UUID, UUID, UUID, UUID
            ),
            push_quality_golden_release_hash_v761(
                UUID, UUID, UUID, UUID
            )
        TO qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_release_candidate_v761(),
            validate_push_quality_golden_release_decision_v761(),
            validate_push_quality_golden_release_transition_v761(),
            reject_push_quality_golden_release_mutation_v761(),
            guard_push_quality_golden_release_dataset_v761()
        FROM qa_runtime;
    END IF;
END;
$golden_release_v761_runtime_acl$;

COMMENT ON TABLE push_quality_golden_release_candidates IS
    'Immutable unified all-evaluator HELD_OUT candidate; materialization does not imply CLEAN or publication.';
COMMENT ON TABLE push_quality_golden_release_decisions IS
    'Append-only final verdict by the exact active QA_LEAD assigned to the Golden program.';
