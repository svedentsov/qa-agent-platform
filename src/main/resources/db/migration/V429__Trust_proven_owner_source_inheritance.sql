-- OWNER-scoped source inheritance is policy-allowed only when the database can prove that the
-- same authenticated actor explicitly selected the exact source version earlier on this branch.
-- Arbitrary SYSTEM bindings remain authorization-only.

CREATE OR REPLACE FUNCTION is_agent_runtime_owner_inheritance_user_proven(p_binding_id UUID)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
AS $$
BEGIN
    RETURN EXISTS (
        SELECT 1
          FROM agent_session_artifact_bindings inherited_binding
          JOIN agent_sources source
            ON source.source_id = inherited_binding.source_id
         WHERE inherited_binding.binding_id = p_binding_id
           AND inherited_binding.binding_type = 'INHERITED'
           AND inherited_binding.bound_by = 'SYSTEM'
           AND inherited_binding.access_scope = 'OWNER'
           AND inherited_binding.active = TRUE
           AND inherited_binding.deactivated_at IS NULL
           AND NULLIF(btrim(inherited_binding.bound_by_actor_id), '') IS NOT NULL
           AND source.deleted_at IS NULL
           AND source.access_scope = 'OWNER'
           AND inherited_binding.owner_id = source.owner_id
           AND inherited_binding.tenant_id IS NOT DISTINCT FROM source.tenant_id
           AND inherited_binding.project_id IS NOT DISTINCT FROM source.project_id
           AND inherited_binding.space_id IS NOT DISTINCT FROM source.space_id
           AND EXISTS (
                SELECT 1
                  FROM agent_session_artifact_bindings explicit_binding
                 WHERE explicit_binding.session_id = inherited_binding.session_id
                   AND explicit_binding.branch_id = inherited_binding.branch_id
                   AND explicit_binding.source_id = inherited_binding.source_id
                   AND explicit_binding.version_id = inherited_binding.version_id
                   AND explicit_binding.owner_id = inherited_binding.owner_id
                   AND explicit_binding.tenant_id IS NOT DISTINCT FROM inherited_binding.tenant_id
                   AND explicit_binding.project_id IS NOT DISTINCT FROM inherited_binding.project_id
                   AND explicit_binding.space_id IS NOT DISTINCT FROM inherited_binding.space_id
                   AND explicit_binding.access_scope = 'OWNER'
                   AND explicit_binding.binding_type = 'EXPLICIT'
                   AND explicit_binding.bound_by = 'USER'
                   AND NULLIF(btrim(explicit_binding.bound_by_actor_id), '') IS NOT NULL
                   AND explicit_binding.bound_by_actor_id = inherited_binding.bound_by_actor_id
                   AND explicit_binding.active = TRUE
                   AND explicit_binding.deactivated_at IS NULL
                   AND explicit_binding.binding_id <> inherited_binding.binding_id
                   AND explicit_binding.turn_id <> inherited_binding.turn_id
                   AND explicit_binding.created_at < inherited_binding.created_at
           )
    );
END;
$$;

COMMENT ON FUNCTION is_agent_runtime_owner_inheritance_user_proven(UUID) IS
    'Proves OWNER inheritance from an earlier active exact EXPLICIT/USER binding by the same actor.';

CREATE OR REPLACE FUNCTION derive_agent_runtime_evidence_assessment()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    current_version UUID;
    binding_id UUID;
    binding_actor VARCHAR(20);
    binding_scope VARCHAR(20);
    exact_binding BOOLEAN := FALSE;
    derived_trust_basis VARCHAR(40);
    derived_trust_status VARCHAR(32);
    derived_freshness VARCHAR(32);
    distinct_source_count INTEGER;
BEGIN
    SELECT source.current_version_id
      INTO current_version
      FROM agent_sources source
     WHERE source.source_id = NEW.source_id
       AND source.deleted_at IS NULL
     FOR SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'grounding assessment requires a live registered source'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.session_id IS NOT NULL THEN
        SELECT binding.binding_id, binding.bound_by, binding.access_scope
          INTO binding_id, binding_actor, binding_scope
          FROM agent_session_artifact_bindings binding
         WHERE binding.session_id = NEW.session_id
           AND binding.branch_id = NEW.branch_id
           AND binding.turn_id = NEW.turn_id
           AND binding.source_id = NEW.source_id
           AND binding.version_id = NEW.version_id
           AND binding.active = TRUE
           AND binding.deactivated_at IS NULL
         ORDER BY binding.created_at DESC, binding.binding_id
         LIMIT 1;
        exact_binding := FOUND;
    END IF;

    IF exact_binding AND (
        binding_actor = 'USER'
        OR is_agent_runtime_owner_inheritance_user_proven(binding_id)
    ) THEN
        derived_trust_basis := 'USER_BOUND';
        derived_trust_status := 'POLICY_ALLOWED';
    ELSIF exact_binding
          AND binding_actor = 'SYSTEM'
          AND binding_scope IN ('TENANT', 'PROJECT', 'SPACE') THEN
        derived_trust_basis := 'TENANT_CONTROLLED';
        derived_trust_status := 'POLICY_ALLOWED';
    ELSE
        derived_trust_basis := 'AUTHORIZATION_ONLY';
        derived_trust_status := 'UNVERIFIED';
    END IF;

    IF NEW.version_id = current_version THEN
        derived_freshness := 'CURRENT';
    ELSIF exact_binding THEN
        -- V325 already verifies NEW.content_hash against this exact immutable version. The exact
        -- accepted-turn binding above is the additional requirement for a pinned snapshot.
        derived_freshness := 'PINNED_SNAPSHOT';
    ELSE
        derived_freshness := 'STALE';
    END IF;

    SELECT count(DISTINCT evidence.source_id)
      INTO distinct_source_count
      FROM agent_runtime_evidence evidence
     WHERE evidence.run_id = NEW.run_id
       AND evidence.session_id IS NOT DISTINCT FROM NEW.session_id
       AND evidence.branch_id IS NOT DISTINCT FROM NEW.branch_id
       AND evidence.turn_id IS NOT DISTINCT FROM NEW.turn_id;

    INSERT INTO agent_runtime_evidence_assessments (
        evidence_id,
        trust_basis,
        trust_status,
        authorized,
        integrity_verified,
        freshness_status,
        freshness_as_of,
        freshness_valid_until,
        contradiction_status,
        contradiction_reason,
        assessment_origin,
        created_at
    ) VALUES (
        NEW.evidence_id,
        derived_trust_basis,
        derived_trust_status,
        TRUE,
        TRUE,
        derived_freshness,
        NEW.recorded_at,
        NULL,
        'NOT_APPLICABLE',
        CASE WHEN distinct_source_count <= 1
            THEN 'SINGLE_SOURCE'
            ELSE 'NO_COMPARABLE_CLAIMS'
        END,
        'SERVER_DERIVED',
        NEW.recorded_at
    );
    RETURN NEW;
END $$;

-- Keep the read-time projection aligned with the append-time assessment. Existing append-only
-- assessments are not rewritten; the view derives their current effective trust from provenance.
DO $$
BEGIN
    IF to_regclass('public.agent_runtime_evidence') IS NOT NULL
       AND to_regclass('public.agent_runtime_evidence_assessments') IS NOT NULL
       AND to_regclass('public.agent_sources') IS NOT NULL
       AND to_regclass('public.agent_source_versions') IS NOT NULL
       AND to_regclass('public.agent_session_artifact_bindings') IS NOT NULL THEN
        EXECUTE $agent_runtime_grounding_evidence_view$
CREATE OR REPLACE VIEW agent_runtime_grounding_evidence AS
SELECT
    evidence.*,
    CASE
        WHEN assessment.assessment_origin IS NULL
             OR assessment.assessment_origin = 'LEGACY_BACKFILL' THEN 'UNKNOWN'
        WHEN current_binding.bound_by = 'USER'
             OR is_agent_runtime_owner_inheritance_user_proven(current_binding.binding_id)
            THEN 'USER_BOUND'
        WHEN current_binding.bound_by = 'SYSTEM'
             AND current_binding.access_scope IN ('TENANT', 'PROJECT', 'SPACE')
            THEN 'TENANT_CONTROLLED'
        ELSE 'AUTHORIZATION_ONLY'
    END AS effective_trust_basis,
    CASE
        WHEN assessment.assessment_origin IS NULL
             OR assessment.assessment_origin = 'LEGACY_BACKFILL' THEN 'UNKNOWN'
        WHEN current_binding.bound_by = 'USER'
             OR is_agent_runtime_owner_inheritance_user_proven(current_binding.binding_id)
            THEN 'POLICY_ALLOWED'
        WHEN current_binding.bound_by = 'SYSTEM'
             AND current_binding.access_scope IN ('TENANT', 'PROJECT', 'SPACE')
            THEN 'POLICY_ALLOWED'
        ELSE 'UNVERIFIED'
    END AS effective_trust_status,
    (
        assessment.assessment_origin = 'SERVER_DERIVED'
        AND current_binding.binding_id IS NOT NULL
    ) AS effective_authorized,
    (
        assessment.assessment_origin = 'SERVER_DERIVED'
        AND version.status = 'READY'
        AND version.deleted_at IS NULL
        AND version.content_hash = evidence.content_hash
    ) AS effective_integrity_verified,
    CASE
        WHEN assessment.assessment_origin IS NULL
             OR assessment.assessment_origin = 'LEGACY_BACKFILL' THEN 'NOT_ASSESSED'
        WHEN source.deleted_at IS NOT NULL
             OR version.deleted_at IS NOT NULL
             OR version.status <> 'READY' THEN 'EXPIRED'
        WHEN source.current_version_id = evidence.version_id THEN 'CURRENT'
        WHEN current_binding.binding_id IS NOT NULL THEN 'PINNED_SNAPSHOT'
        ELSE 'STALE'
    END AS effective_freshness_status,
    CASE WHEN assessment.assessment_origin IS NULL
              OR assessment.assessment_origin = 'LEGACY_BACKFILL'
        THEN NULL
        ELSE assessment.freshness_as_of
    END AS effective_freshness_as_of,
    CASE
        WHEN assessment.assessment_origin IS NULL
             OR assessment.assessment_origin = 'LEGACY_BACKFILL' THEN NULL
        WHEN source.deleted_at IS NOT NULL
             OR version.deleted_at IS NOT NULL
             OR version.status <> 'READY'
            THEN GREATEST(
                assessment.freshness_as_of,
                COALESCE(source.deleted_at, version.deleted_at, version.updated_at)
            )
        ELSE assessment.freshness_valid_until
    END AS effective_freshness_valid_until,
    CASE
        WHEN assessment.evidence_id IS NULL THEN 'UNKNOWN'
        WHEN assessment.contradiction_status = 'CONFIRMED'
             OR EXISTS (
                SELECT 1
                  FROM agent_runtime_contradiction_receipts receipt
                  JOIN agent_runtime_evidence_claims left_claim
                    ON left_claim.claim_id = receipt.left_claim_id
                  JOIN agent_runtime_evidence_claims right_claim
                    ON right_claim.claim_id = receipt.right_claim_id
                 WHERE left_claim.evidence_id = evidence.evidence_id
                    OR right_claim.evidence_id = evidence.evidence_id
             ) THEN 'CONFIRMED'
        WHEN assessment.contradiction_status = 'CONFLICT'
             OR EXISTS (
                SELECT 1
                  FROM agent_runtime_evidence_claims left_claim
                  JOIN agent_runtime_evidence left_evidence
                    ON left_evidence.evidence_id = left_claim.evidence_id
                  JOIN agent_runtime_evidence_claims right_claim
                    ON right_claim.claim_id > left_claim.claim_id
                   AND right_claim.comparison_scope = left_claim.comparison_scope
                   AND right_claim.value_type = left_claim.value_type
                   AND right_claim.normalization_rule_version = left_claim.normalization_rule_version
                   AND right_claim.claim_key = left_claim.claim_key
                   AND right_claim.normalized_value <> left_claim.normalized_value
                  JOIN agent_runtime_evidence right_evidence
                    ON right_evidence.evidence_id = right_claim.evidence_id
                 WHERE (left_evidence.evidence_id = evidence.evidence_id
                        OR right_evidence.evidence_id = evidence.evidence_id)
                   AND (
                       (left_claim.comparison_scope = 'ACCEPTED_TURN'
                        AND right_evidence.run_id = left_evidence.run_id
                        AND right_evidence.session_id IS NOT DISTINCT FROM left_evidence.session_id
                        AND right_evidence.branch_id IS NOT DISTINCT FROM left_evidence.branch_id
                        AND right_evidence.turn_id IS NOT DISTINCT FROM left_evidence.turn_id)
                    OR (left_claim.comparison_scope = 'RUN'
                        AND right_evidence.run_id = left_evidence.run_id)
                    OR (left_claim.comparison_scope = 'SOURCE_VERSION'
                        AND right_evidence.source_id = left_evidence.source_id
                        AND right_evidence.version_id = left_evidence.version_id)
                   )
             ) THEN 'CONFLICT'
        WHEN assessment.contradiction_status = 'UNKNOWN' THEN 'UNKNOWN'
        WHEN EXISTS (
            SELECT 1
              FROM agent_runtime_evidence_claims claim
             WHERE claim.evidence_id = evidence.evidence_id
        ) THEN 'NOT_DETECTED'
        ELSE 'NOT_APPLICABLE'
    END AS effective_contradiction_status,
    CASE
        WHEN assessment.evidence_id IS NULL THEN 'ASSESSMENT_MISSING'
        WHEN assessment.contradiction_status = 'CONFIRMED'
             OR EXISTS (
                SELECT 1
                  FROM agent_runtime_contradiction_receipts receipt
                  JOIN agent_runtime_evidence_claims left_claim
                    ON left_claim.claim_id = receipt.left_claim_id
                  JOIN agent_runtime_evidence_claims right_claim
                    ON right_claim.claim_id = receipt.right_claim_id
                 WHERE left_claim.evidence_id = evidence.evidence_id
                    OR right_claim.evidence_id = evidence.evidence_id
             ) THEN 'EXPLICIT_RECEIPT'
        WHEN assessment.contradiction_status = 'CONFLICT'
             OR EXISTS (
                SELECT 1
                  FROM agent_runtime_evidence_claims left_claim
                  JOIN agent_runtime_evidence left_evidence
                    ON left_evidence.evidence_id = left_claim.evidence_id
                  JOIN agent_runtime_evidence_claims right_claim
                    ON right_claim.claim_id > left_claim.claim_id
                   AND right_claim.comparison_scope = left_claim.comparison_scope
                   AND right_claim.value_type = left_claim.value_type
                   AND right_claim.normalization_rule_version = left_claim.normalization_rule_version
                   AND right_claim.claim_key = left_claim.claim_key
                   AND right_claim.normalized_value <> left_claim.normalized_value
                  JOIN agent_runtime_evidence right_evidence
                    ON right_evidence.evidence_id = right_claim.evidence_id
                 WHERE (left_evidence.evidence_id = evidence.evidence_id
                        OR right_evidence.evidence_id = evidence.evidence_id)
                   AND (
                       (left_claim.comparison_scope = 'ACCEPTED_TURN'
                        AND right_evidence.run_id = left_evidence.run_id
                        AND right_evidence.session_id IS NOT DISTINCT FROM left_evidence.session_id
                        AND right_evidence.branch_id IS NOT DISTINCT FROM left_evidence.branch_id
                        AND right_evidence.turn_id IS NOT DISTINCT FROM left_evidence.turn_id)
                    OR (left_claim.comparison_scope = 'RUN'
                        AND right_evidence.run_id = left_evidence.run_id)
                    OR (left_claim.comparison_scope = 'SOURCE_VERSION'
                        AND right_evidence.source_id = left_evidence.source_id
                        AND right_evidence.version_id = left_evidence.version_id)
                   )
             ) THEN 'CLAIM_VALUE_CONFLICT'
        WHEN assessment.contradiction_status = 'UNKNOWN' THEN 'ASSESSMENT_MISSING'
        WHEN EXISTS (
            SELECT 1
              FROM agent_runtime_evidence_claims claim
             WHERE claim.evidence_id = evidence.evidence_id
        ) THEN 'NO_CONFLICTING_STRUCTURED_CLAIMS'
        ELSE CASE WHEN (
            SELECT count(DISTINCT comparable.source_id)
              FROM agent_runtime_evidence comparable
             WHERE comparable.run_id = evidence.run_id
               AND comparable.session_id IS NOT DISTINCT FROM evidence.session_id
               AND comparable.branch_id IS NOT DISTINCT FROM evidence.branch_id
               AND comparable.turn_id IS NOT DISTINCT FROM evidence.turn_id
        ) <= 1 THEN 'SINGLE_SOURCE' ELSE 'NO_COMPARABLE_CLAIMS' END
    END AS effective_contradiction_reason,
    COALESCE(assessment.assessment_origin, 'MISSING') AS assessment_origin,
    COALESCE(assessment.created_at, evidence.recorded_at) AS assessment_created_at
FROM agent_runtime_evidence evidence
LEFT JOIN agent_runtime_evidence_assessments assessment
  ON assessment.evidence_id = evidence.evidence_id
JOIN agent_sources source
  ON source.source_id = evidence.source_id
JOIN agent_source_versions version
  ON version.source_id = evidence.source_id
 AND version.version_id = evidence.version_id
LEFT JOIN LATERAL (
    SELECT binding.*
      FROM agent_session_artifact_bindings binding
     WHERE evidence.session_id IS NOT NULL
       AND source.deleted_at IS NULL
       AND version.status = 'READY'
       AND version.deleted_at IS NULL
       AND binding.session_id = evidence.session_id
       AND binding.branch_id = evidence.branch_id
       AND binding.turn_id = evidence.turn_id
       AND binding.source_id = evidence.source_id
       AND binding.version_id = evidence.version_id
       AND binding.active = TRUE
       AND binding.deactivated_at IS NULL
       -- ACL snapshots never remain authority after the source scope changes.
       AND binding.owner_id = source.owner_id
       AND binding.tenant_id IS NOT DISTINCT FROM source.tenant_id
       AND binding.project_id IS NOT DISTINCT FROM source.project_id
       AND binding.space_id IS NOT DISTINCT FROM source.space_id
       AND binding.access_scope = source.access_scope
     ORDER BY binding.created_at DESC, binding.binding_id
     LIMIT 1
) current_binding ON TRUE
$agent_runtime_grounding_evidence_view$;
    END IF;
END;
$$;
