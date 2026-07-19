-- Typed, append-only grounding decisions. Trust/freshness are derived from registry rows and
-- accepted-turn bindings. Provider/tool metadata is deliberately absent from every derivation.

CREATE TABLE IF NOT EXISTS agent_runtime_evidence_assessments
(
    assessment_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    evidence_id UUID NOT NULL UNIQUE
        REFERENCES agent_runtime_evidence(evidence_id) ON DELETE RESTRICT,
    trust_basis VARCHAR(40) NOT NULL,
    trust_status VARCHAR(32) NOT NULL,
    authorized BOOLEAN NOT NULL,
    integrity_verified BOOLEAN NOT NULL,
    freshness_status VARCHAR(32) NOT NULL,
    freshness_as_of TIMESTAMPTZ,
    freshness_valid_until TIMESTAMPTZ,
    contradiction_status VARCHAR(32) NOT NULL,
    contradiction_reason VARCHAR(64) NOT NULL,
    assessment_origin VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_runtime_evidence_assessment_trust_basis CHECK (
        trust_basis IN (
            'CONTENT_AUTHORITY', 'USER_BOUND', 'TENANT_CONTROLLED',
            'AUTHORIZATION_ONLY', 'SYNTHETIC', 'UNKNOWN'
        )
    ),
    CONSTRAINT chk_runtime_evidence_assessment_trust_status CHECK (
        trust_status IN ('TRUSTED', 'POLICY_ALLOWED', 'UNVERIFIED', 'SYNTHETIC', 'UNKNOWN')
    ),
    CONSTRAINT chk_runtime_evidence_assessment_trust_shape CHECK (
        (trust_basis = 'CONTENT_AUTHORITY' AND trust_status = 'TRUSTED')
        OR (trust_basis IN ('USER_BOUND', 'TENANT_CONTROLLED') AND trust_status = 'POLICY_ALLOWED')
        OR (trust_basis = 'AUTHORIZATION_ONLY' AND trust_status = 'UNVERIFIED')
        OR (trust_basis = 'SYNTHETIC' AND trust_status = 'SYNTHETIC')
        OR (trust_basis = 'UNKNOWN' AND trust_status = 'UNKNOWN')
    ),
    CONSTRAINT chk_runtime_evidence_assessment_trust_proof CHECK (
        (trust_status IN ('TRUSTED', 'POLICY_ALLOWED') AND authorized AND integrity_verified)
        OR trust_status NOT IN ('TRUSTED', 'POLICY_ALLOWED')
    ),
    CONSTRAINT chk_runtime_evidence_assessment_freshness CHECK (
        freshness_status IN (
            'CURRENT', 'PINNED_SNAPSHOT', 'STALE', 'EXPIRED', 'UNKNOWN', 'NOT_ASSESSED'
        )
    ),
    CONSTRAINT chk_runtime_evidence_assessment_freshness_shape CHECK (
        (
            freshness_status IN ('CURRENT', 'PINNED_SNAPSHOT', 'STALE', 'EXPIRED')
            AND freshness_as_of IS NOT NULL
        )
        OR (
            freshness_status IN ('UNKNOWN', 'NOT_ASSESSED')
            AND freshness_as_of IS NULL
            AND freshness_valid_until IS NULL
        )
    ),
    CONSTRAINT chk_runtime_evidence_assessment_valid_until CHECK (
        freshness_valid_until IS NULL
        OR freshness_valid_until >= freshness_as_of
    ),
    CONSTRAINT chk_runtime_evidence_assessment_contradiction CHECK (
        contradiction_status IN (
            'NOT_APPLICABLE', 'NOT_DETECTED', 'CONFLICT', 'CONFIRMED', 'UNKNOWN'
        )
    ),
    CONSTRAINT chk_runtime_evidence_assessment_contradiction_shape CHECK (
        (contradiction_status = 'NOT_APPLICABLE'
            AND contradiction_reason IN ('SINGLE_SOURCE', 'NO_COMPARABLE_CLAIMS'))
        OR (contradiction_status = 'NOT_DETECTED'
            AND contradiction_reason = 'NO_CONFLICTING_STRUCTURED_CLAIMS')
        OR (contradiction_status = 'CONFLICT'
            AND contradiction_reason = 'CLAIM_VALUE_CONFLICT')
        OR (contradiction_status = 'CONFIRMED'
            AND contradiction_reason = 'EXPLICIT_RECEIPT')
        OR (contradiction_status = 'UNKNOWN'
            AND contradiction_reason = 'ASSESSMENT_MISSING')
    ),
    CONSTRAINT chk_runtime_evidence_assessment_origin CHECK (
        assessment_origin IN ('SERVER_DERIVED', 'LEGACY_BACKFILL')
    ),
    CONSTRAINT chk_runtime_evidence_assessment_legacy_shape CHECK (
        assessment_origin <> 'LEGACY_BACKFILL'
        OR (
            trust_basis = 'UNKNOWN'
            AND trust_status = 'UNKNOWN'
            AND NOT authorized
            AND NOT integrity_verified
            AND freshness_status = 'NOT_ASSESSED'
            AND contradiction_status = 'UNKNOWN'
        )
    )
);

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
)
SELECT
    evidence.evidence_id,
    'UNKNOWN',
    'UNKNOWN',
    FALSE,
    FALSE,
    'NOT_ASSESSED',
    NULL,
    NULL,
    'UNKNOWN',
    'ASSESSMENT_MISSING',
    'LEGACY_BACKFILL',
    now()
FROM agent_runtime_evidence evidence
ON CONFLICT (evidence_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS agent_runtime_evidence_claims
(
    claim_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    evidence_id UUID NOT NULL REFERENCES agent_runtime_evidence(evidence_id) ON DELETE RESTRICT,
    comparison_scope VARCHAR(32) NOT NULL,
    value_type VARCHAR(24) NOT NULL,
    normalization_rule_version VARCHAR(64) NOT NULL,
    claim_key VARCHAR(240) NOT NULL,
    normalized_value VARCHAR(2000) NOT NULL,
    claim_fingerprint VARCHAR(64) NOT NULL,
    producer VARCHAR(32) NOT NULL DEFAULT 'SERVER_RETRIEVAL',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_runtime_evidence_claim_rule UNIQUE (
        evidence_id, comparison_scope, value_type, normalization_rule_version, claim_key
    ),
    CONSTRAINT chk_runtime_evidence_claim_scope CHECK (
        comparison_scope IN ('ACCEPTED_TURN', 'RUN', 'SOURCE_VERSION')
    ),
    CONSTRAINT chk_runtime_evidence_claim_value_type CHECK (
        value_type IN ('TEXT', 'IDENTIFIER', 'NUMBER', 'BOOLEAN', 'DATE')
    ),
    CONSTRAINT chk_runtime_evidence_claim_rule CHECK (
        normalization_rule_version = 'grounding-v1'
    ),
    CONSTRAINT chk_runtime_evidence_claim_key CHECK (
        btrim(claim_key) <> ''
        AND claim_key = btrim(claim_key)
        AND claim_key = lower(claim_key)
        AND claim_key !~ '[[:space:]]{2,}'
    ),
    CONSTRAINT chk_runtime_evidence_claim_value CHECK (
        btrim(normalized_value) <> ''
        AND normalized_value = btrim(normalized_value)
        AND CASE value_type
            WHEN 'TEXT' THEN normalized_value = lower(normalized_value)
                AND normalized_value !~ '[[:space:]]{2,}'
            WHEN 'IDENTIFIER' THEN normalized_value ~ '^[a-z0-9._:/-]+$'
            WHEN 'NUMBER' THEN normalized_value ~ '^-?(0|[1-9][0-9]*)(\.[0-9]*[1-9])?$'
                AND normalized_value = trim_scale(normalized_value::numeric)::text
            WHEN 'BOOLEAN' THEN normalized_value IN ('true', 'false')
            WHEN 'DATE' THEN (
                (normalized_value ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
                    AND normalized_value = (normalized_value::date)::text)
                OR normalized_value ~
                    '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]+)?Z$'
                    AND normalized_value::timestamptz IS NOT NULL
            )
            ELSE FALSE
        END
    ),
    CONSTRAINT chk_runtime_evidence_claim_fingerprint CHECK (
        claim_fingerprint ~ '^[0-9a-f]{64}$'
        AND claim_fingerprint = encode(
            digest(
                convert_to(
                    comparison_scope || chr(31)
                    || value_type || chr(31)
                    || normalization_rule_version || chr(31)
                    || claim_key || chr(31)
                    || normalized_value,
                    'UTF8'
                ),
                'sha256'
            ),
            'hex'
        )
    ),
    CONSTRAINT chk_runtime_evidence_claim_producer CHECK (
        producer = 'SERVER_RETRIEVAL'
    )
);

CREATE INDEX IF NOT EXISTS idx_runtime_evidence_claim_comparison
    ON agent_runtime_evidence_claims(
        comparison_scope,
        value_type,
        normalization_rule_version,
        claim_key,
        normalized_value,
        evidence_id
    );

CREATE TABLE IF NOT EXISTS agent_runtime_contradiction_receipts
(
    receipt_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    left_claim_id UUID NOT NULL REFERENCES agent_runtime_evidence_claims(claim_id) ON DELETE RESTRICT,
    right_claim_id UUID NOT NULL REFERENCES agent_runtime_evidence_claims(claim_id) ON DELETE RESTRICT,
    comparison_scope VARCHAR(32) NOT NULL,
    value_type VARCHAR(24) NOT NULL,
    normalization_rule_version VARCHAR(64) NOT NULL,
    claim_key VARCHAR(240) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'CONFIRMED',
    reason VARCHAR(40) NOT NULL DEFAULT 'EXPLICIT_RECEIPT',
    produced_by VARCHAR(32) NOT NULL DEFAULT 'SERVER_POLICY',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_runtime_contradiction_receipt_pair UNIQUE (left_claim_id, right_claim_id),
    CONSTRAINT chk_runtime_contradiction_receipt_distinct CHECK (
        left_claim_id < right_claim_id
    ),
    CONSTRAINT chk_runtime_contradiction_receipt_scope CHECK (
        comparison_scope IN ('ACCEPTED_TURN', 'RUN', 'SOURCE_VERSION')
    ),
    CONSTRAINT chk_runtime_contradiction_receipt_value_type CHECK (
        value_type IN ('TEXT', 'IDENTIFIER', 'NUMBER', 'BOOLEAN', 'DATE')
    ),
    CONSTRAINT chk_runtime_contradiction_receipt_rule CHECK (
        normalization_rule_version = 'grounding-v1'
    ),
    CONSTRAINT chk_runtime_contradiction_receipt_key CHECK (
        btrim(claim_key) <> '' AND claim_key = lower(claim_key)
    ),
    CONSTRAINT chk_runtime_contradiction_receipt_verdict CHECK (
        status = 'CONFIRMED' AND reason = 'EXPLICIT_RECEIPT'
    ),
    CONSTRAINT chk_runtime_contradiction_receipt_producer CHECK (
        produced_by = 'SERVER_POLICY'
    )
);

CREATE OR REPLACE FUNCTION derive_agent_runtime_evidence_assessment()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    current_version UUID;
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
        SELECT binding.bound_by, binding.access_scope
          INTO binding_actor, binding_scope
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

    IF exact_binding AND binding_actor = 'USER' THEN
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

DROP TRIGGER IF EXISTS trg_runtime_evidence_derive_assessment ON agent_runtime_evidence;
CREATE TRIGGER trg_runtime_evidence_derive_assessment
    AFTER INSERT ON agent_runtime_evidence
    FOR EACH ROW
    EXECUTE FUNCTION derive_agent_runtime_evidence_assessment();

CREATE OR REPLACE FUNCTION validate_agent_runtime_contradiction_receipt()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    left_claim agent_runtime_evidence_claims%ROWTYPE;
    right_claim agent_runtime_evidence_claims%ROWTYPE;
    left_evidence agent_runtime_evidence%ROWTYPE;
    right_evidence agent_runtime_evidence%ROWTYPE;
BEGIN
    SELECT * INTO STRICT left_claim
      FROM agent_runtime_evidence_claims
     WHERE claim_id = NEW.left_claim_id
     FOR SHARE;
    SELECT * INTO STRICT right_claim
      FROM agent_runtime_evidence_claims
     WHERE claim_id = NEW.right_claim_id
     FOR SHARE;

    IF left_claim.comparison_scope IS DISTINCT FROM NEW.comparison_scope
       OR right_claim.comparison_scope IS DISTINCT FROM NEW.comparison_scope
       OR left_claim.value_type IS DISTINCT FROM NEW.value_type
       OR right_claim.value_type IS DISTINCT FROM NEW.value_type
       OR left_claim.normalization_rule_version IS DISTINCT FROM NEW.normalization_rule_version
       OR right_claim.normalization_rule_version IS DISTINCT FROM NEW.normalization_rule_version
       OR left_claim.claim_key IS DISTINCT FROM NEW.claim_key
       OR right_claim.claim_key IS DISTINCT FROM NEW.claim_key
       OR left_claim.normalized_value IS NOT DISTINCT FROM right_claim.normalized_value THEN
        RAISE EXCEPTION 'contradiction receipt claims are not comparable or do not conflict'
            USING ERRCODE = '23514';
    END IF;

    SELECT * INTO STRICT left_evidence
      FROM agent_runtime_evidence
     WHERE evidence_id = left_claim.evidence_id
     FOR SHARE;
    SELECT * INTO STRICT right_evidence
      FROM agent_runtime_evidence
     WHERE evidence_id = right_claim.evidence_id
     FOR SHARE;

    IF NEW.comparison_scope = 'ACCEPTED_TURN' AND (
        left_evidence.run_id IS DISTINCT FROM right_evidence.run_id
        OR left_evidence.session_id IS DISTINCT FROM right_evidence.session_id
        OR left_evidence.branch_id IS DISTINCT FROM right_evidence.branch_id
        OR left_evidence.turn_id IS DISTINCT FROM right_evidence.turn_id
    ) THEN
        RAISE EXCEPTION 'accepted-turn contradiction receipt crosses runtime coordinates'
            USING ERRCODE = '23514';
    ELSIF NEW.comparison_scope = 'RUN'
          AND left_evidence.run_id IS DISTINCT FROM right_evidence.run_id THEN
        RAISE EXCEPTION 'run contradiction receipt crosses run coordinates'
            USING ERRCODE = '23514';
    ELSIF NEW.comparison_scope = 'SOURCE_VERSION' AND (
        left_evidence.source_id IS DISTINCT FROM right_evidence.source_id
        OR left_evidence.version_id IS DISTINCT FROM right_evidence.version_id
    ) THEN
        RAISE EXCEPTION 'source-version contradiction receipt crosses source version'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_runtime_contradiction_receipt_validate
    ON agent_runtime_contradiction_receipts;
CREATE TRIGGER trg_runtime_contradiction_receipt_validate
    BEFORE INSERT ON agent_runtime_contradiction_receipts
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_runtime_contradiction_receipt();

CREATE OR REPLACE FUNCTION reject_agent_runtime_grounding_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'runtime grounding facts are append-only'
        USING ERRCODE = '23514';
END $$;

DROP TRIGGER IF EXISTS trg_runtime_evidence_assessment_append_only
    ON agent_runtime_evidence_assessments;
CREATE TRIGGER trg_runtime_evidence_assessment_append_only
    BEFORE UPDATE OR DELETE ON agent_runtime_evidence_assessments
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_runtime_grounding_mutation();

DROP TRIGGER IF EXISTS trg_runtime_evidence_claim_append_only
    ON agent_runtime_evidence_claims;
CREATE TRIGGER trg_runtime_evidence_claim_append_only
    BEFORE UPDATE OR DELETE ON agent_runtime_evidence_claims
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_runtime_grounding_mutation();

DROP TRIGGER IF EXISTS trg_runtime_contradiction_receipt_append_only
    ON agent_runtime_contradiction_receipts;
CREATE TRIGGER trg_runtime_contradiction_receipt_append_only
    BEFORE UPDATE OR DELETE ON agent_runtime_contradiction_receipts
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_runtime_grounding_mutation();

-- Read projection: conflicts are computed only from typed claims with the same comparison scope,
-- value type, normalization rule and key. Exact runtime/source coordinates bound each scope, and
-- only evidence rows which participate in the conflicting pair receive the blocking status.
CREATE OR REPLACE VIEW agent_runtime_grounding_evidence AS
SELECT
    evidence.*,
    CASE
        WHEN assessment.assessment_origin IS NULL
             OR assessment.assessment_origin = 'LEGACY_BACKFILL' THEN 'UNKNOWN'
        WHEN current_binding.bound_by = 'USER' THEN 'USER_BOUND'
        WHEN current_binding.bound_by = 'SYSTEM'
             AND current_binding.access_scope IN ('TENANT', 'PROJECT', 'SPACE')
            THEN 'TENANT_CONTROLLED'
        ELSE 'AUTHORIZATION_ONLY'
    END AS effective_trust_basis,
    CASE
        WHEN assessment.assessment_origin IS NULL
             OR assessment.assessment_origin = 'LEGACY_BACKFILL' THEN 'UNKNOWN'
        WHEN current_binding.bound_by = 'USER' THEN 'POLICY_ALLOWED'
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
) current_binding ON TRUE;

COMMENT ON TABLE agent_runtime_evidence_assessments IS
    'One immutable server-derived trust/freshness/contradiction assessment per evidence fact.';
COMMENT ON COLUMN agent_runtime_evidence_assessments.trust_basis IS
    'Content authority is distinct from ACL authorization and content-hash integrity.';
COMMENT ON TABLE agent_runtime_evidence_claims IS
    'Server-normalized structured claims; provider metadata is never promoted into this table.';
COMMENT ON TABLE agent_runtime_contradiction_receipts IS
    'Explicit server-policy confirmation that two comparable structured claims conflict.';
