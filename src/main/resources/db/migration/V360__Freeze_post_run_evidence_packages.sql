ALTER TABLE agent_runtime_trajectories
    ADD COLUMN IF NOT EXISTS execution_provenance VARCHAR(40) NOT NULL DEFAULT 'LEGACY_UNVERIFIED',
    ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(40) NOT NULL DEFAULT 'LEGACY_UNVERIFIED',
    ADD COLUMN IF NOT EXISTS integrity_hash CHAR(64),
    ADD COLUMN IF NOT EXISTS excluded_from_learning BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE agent_runtime_trajectories
    DROP CONSTRAINT IF EXISTS chk_agent_runtime_trajectory_provenance;
ALTER TABLE agent_runtime_trajectories
    ADD CONSTRAINT chk_agent_runtime_trajectory_provenance CHECK (
        execution_provenance IN (
            'REAL', 'RECOVERY', 'REPLAY', 'SYNTHETIC', 'FAULT_INJECTION',
            'MIGRATED_LEGACY', 'INCOMPLETE', 'LEGACY_UNVERIFIED'
        )
    );

ALTER TABLE agent_runtime_trajectories
    DROP CONSTRAINT IF EXISTS chk_agent_runtime_trajectory_integrity;
ALTER TABLE agent_runtime_trajectories
    ADD CONSTRAINT chk_agent_runtime_trajectory_integrity CHECK (
        (integrity_status = 'VERIFIED' AND integrity_hash ~ '^[0-9a-f]{64}$' AND NOT excluded_from_learning)
        OR (integrity_status <> 'VERIFIED' AND excluded_from_learning)
    );

CREATE TABLE IF NOT EXISTS agent_post_run_evidence_packages
(
    id                   UUID PRIMARY KEY,
    review_id            UUID                     NOT NULL REFERENCES agent_post_run_reviews(id) ON DELETE RESTRICT,
    trajectory_id        UUID                     NOT NULL REFERENCES agent_runtime_trajectories(id) ON DELETE RESTRICT,
    schema_version       VARCHAR(32)              NOT NULL,
    provenance           VARCHAR(40)              NOT NULL,
    integrity_status     VARCHAR(40)              NOT NULL,
    completeness_status  VARCHAR(40)              NOT NULL,
    production_eligible  BOOLEAN                  NOT NULL,
    snapshot_json        TEXT                     NOT NULL,
    snapshot_hash        CHAR(64)                 NOT NULL,
    item_set_hash        CHAR(64)                 NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT ux_agent_post_run_evidence_review UNIQUE (review_id),
    CONSTRAINT chk_agent_post_run_evidence_hashes CHECK (
        snapshot_hash ~ '^[0-9a-f]{64}$' AND item_set_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_post_run_evidence_provenance CHECK (
        provenance IN (
            'REAL', 'RECOVERY', 'REPLAY', 'SYNTHETIC', 'FAULT_INJECTION',
            'MIGRATED_LEGACY', 'INCOMPLETE', 'LEGACY_UNVERIFIED'
        )
    ),
    CONSTRAINT chk_agent_post_run_evidence_eligibility CHECK (
        production_eligible = (
            provenance = 'REAL'
            AND integrity_status = 'VERIFIED'
            AND completeness_status = 'COMPLETE'
        )
    )
);

CREATE TABLE IF NOT EXISTS agent_post_run_evidence_items
(
    id                UUID PRIMARY KEY,
    package_id        UUID                     NOT NULL REFERENCES agent_post_run_evidence_packages(id) ON DELETE RESTRICT,
    ordinal_no        INTEGER                  NOT NULL,
    item_type         VARCHAR(40)              NOT NULL,
    source_ref        TEXT                     NOT NULL,
    source_version    TEXT                     NOT NULL,
    content_hash      CHAR(64)                 NOT NULL,
    integrity_status  VARCHAR(40)              NOT NULL,
    trust_level       VARCHAR(40)              NOT NULL,
    observed_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at        TIMESTAMP WITH TIME ZONE,
    payload_json      TEXT                     NOT NULL,
    payload_hash      CHAR(64)                 NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT ux_agent_post_run_evidence_item_ordinal UNIQUE (package_id, ordinal_no),
    CONSTRAINT chk_agent_post_run_evidence_item_hashes CHECK (
        content_hash ~ '^[0-9a-f]{64}$' AND payload_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_post_run_evidence_item_expiry CHECK (
        expires_at IS NULL OR expires_at > observed_at
    )
);

ALTER TABLE agent_post_run_reviews
    ADD COLUMN IF NOT EXISTS evidence_package_id UUID,
    ADD COLUMN IF NOT EXISTS evidence_package_hash CHAR(64),
    ADD COLUMN IF NOT EXISTS evidence_gate_verdict VARCHAR(40) NOT NULL DEFAULT 'NOT_EVALUATED',
    ADD COLUMN IF NOT EXISTS evidence_gate_reason TEXT,
    ADD COLUMN IF NOT EXISTS evidence_policy_version VARCHAR(40) NOT NULL DEFAULT 'post-run-evidence-v1';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fk_agent_post_run_review_evidence_package'
          AND conrelid = 'agent_post_run_reviews'::regclass
    ) THEN
        ALTER TABLE agent_post_run_reviews
            ADD CONSTRAINT fk_agent_post_run_review_evidence_package
            FOREIGN KEY (evidence_package_id)
            REFERENCES agent_post_run_evidence_packages(id)
            ON DELETE RESTRICT;
    END IF;
END $$;

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_review_evidence_binding;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_review_evidence_binding CHECK (
        (evidence_package_id IS NULL AND evidence_package_hash IS NULL)
        OR (evidence_package_id IS NOT NULL AND evidence_package_hash ~ '^[0-9a-f]{64}$')
    );

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_review_evidence_gate;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_review_evidence_gate CHECK (
        evidence_gate_verdict IN (
            'ALLOW_CANDIDATE_CREATION', 'NOT_EVALUATED', 'NO_OP_LOW_VALUE', 'BLOCK_BY_SAFETY'
        )
    );

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_reviews_outcome;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_reviews_outcome CHECK (
        outcome IS NULL OR outcome IN (
            'NO_OP', 'NOT_EVALUATED', 'CANDIDATES_CREATED',
            'BLOCKED_BY_SAFETY', 'SKIPPED_BY_POLICY', 'FAILED'
        )
    );

ALTER TABLE agent_learning_candidates
    ADD COLUMN IF NOT EXISTS evidence_package_id UUID REFERENCES agent_post_run_evidence_packages(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS evidence_package_hash CHAR(64),
    ADD COLUMN IF NOT EXISTS evidence_item_ids_json TEXT NOT NULL DEFAULT '[]',
    ADD COLUMN IF NOT EXISTS candidate_schema_version VARCHAR(32) NOT NULL DEFAULT 'learning-candidate-v2';

ALTER TABLE agent_learning_candidates
    DROP CONSTRAINT IF EXISTS chk_agent_learning_candidate_evidence_binding;
ALTER TABLE agent_learning_candidates
    ADD CONSTRAINT chk_agent_learning_candidate_evidence_binding CHECK (
        (evidence_package_id IS NULL AND evidence_package_hash IS NULL)
        OR (evidence_package_id IS NOT NULL AND evidence_package_hash ~ '^[0-9a-f]{64}$')
    );

ALTER TABLE agent_learning_candidates
    DROP CONSTRAINT IF EXISTS chk_agent_learning_candidates_gate;
ALTER TABLE agent_learning_candidates
    ADD CONSTRAINT chk_agent_learning_candidates_gate CHECK (
        gate_verdict IS NULL OR gate_verdict IN (
            'PASSED', 'FAILED', 'NEEDS_REVIEW', 'BLOCKED', 'NOT_EVALUATED'
        )
    );

UPDATE agent_post_run_reviews
SET evidence_gate_verdict = 'NOT_EVALUATED',
    evidence_gate_reason = COALESCE(
        evidence_gate_reason,
        'Historical review has no immutable evidence package.'
    )
WHERE evidence_package_id IS NULL;

UPDATE agent_learning_candidates
SET integrity_status = 'UNVERIFIABLE_LEGACY_EVIDENCE',
    integrity_reason = COALESCE(integrity_reason, 'IMMUTABLE_EVIDENCE_PACKAGE_MISSING'),
    excluded_from_learning = TRUE,
    gate_verdict = 'NOT_EVALUATED',
    status = CASE
        WHEN status IN ('DRAFT', 'PENDING_EVALUATION', 'EVALUATING', 'EVALUATED', 'CANARY') THEN 'BLOCKED'
        ELSE status
    END
WHERE evidence_package_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_agent_post_run_evidence_trajectory
    ON agent_post_run_evidence_packages(trajectory_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_post_run_evidence_items_package
    ON agent_post_run_evidence_items(package_id, ordinal_no);
CREATE INDEX IF NOT EXISTS idx_agent_learning_candidates_evidence_package
    ON agent_learning_candidates(evidence_package_id)
    WHERE evidence_package_id IS NOT NULL;

CREATE OR REPLACE FUNCTION validate_post_run_evidence_hashes()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_TABLE_NAME = 'agent_post_run_evidence_packages' THEN
        IF NEW.snapshot_hash IS DISTINCT FROM
           encode(digest(convert_to(NEW.snapshot_json, 'UTF8'), 'sha256'), 'hex') THEN
            RAISE EXCEPTION 'post-run evidence snapshot hash mismatch' USING ERRCODE = '23514';
        END IF;
        IF jsonb_typeof(NEW.snapshot_json::jsonb) <> 'object'
           OR NEW.snapshot_json::jsonb ->> 'trajectoryId' <> NEW.trajectory_id::TEXT
           OR NEW.snapshot_json::jsonb ->> 'provenance' <> NEW.provenance
           OR (NEW.production_eligible AND (
               COALESCE(NEW.snapshot_json::jsonb ->> 'runtimeModeId', '') = ''
               OR COALESCE(NEW.snapshot_json::jsonb ->> 'runtimeModeFingerprint', '') = ''
               OR COALESCE(NEW.snapshot_json::jsonb ->> 'eventCount', '') !~ '^[1-9][0-9]*$'
               OR jsonb_typeof(NEW.snapshot_json::jsonb -> 'traceEvents') <> 'array'
               OR jsonb_array_length(NEW.snapshot_json::jsonb -> 'traceEvents') = 0
           )) THEN
            RAISE EXCEPTION 'post-run evidence snapshot is incomplete or bound to another trajectory'
                USING ERRCODE = '23514';
        END IF;
    ELSIF TG_TABLE_NAME = 'agent_post_run_evidence_items' THEN
        IF NEW.payload_hash IS DISTINCT FROM
           encode(digest(convert_to(NEW.payload_json, 'UTF8'), 'sha256'), 'hex') THEN
            RAISE EXCEPTION 'post-run evidence item payload hash mismatch' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_agent_post_run_evidence_packages
    ON agent_post_run_evidence_packages;
CREATE TRIGGER trg_validate_agent_post_run_evidence_packages
    BEFORE INSERT OR UPDATE ON agent_post_run_evidence_packages
    FOR EACH ROW EXECUTE FUNCTION validate_post_run_evidence_hashes();

DROP TRIGGER IF EXISTS trg_validate_agent_post_run_evidence_items
    ON agent_post_run_evidence_items;
CREATE TRIGGER trg_validate_agent_post_run_evidence_items
    BEFORE INSERT OR UPDATE ON agent_post_run_evidence_items
    FOR EACH ROW EXECUTE FUNCTION validate_post_run_evidence_hashes();

CREATE OR REPLACE FUNCTION reject_post_run_evidence_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'post-run evidence records are append-only' USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_immutable_agent_post_run_evidence_packages
    ON agent_post_run_evidence_packages;
CREATE TRIGGER trg_immutable_agent_post_run_evidence_packages
    BEFORE UPDATE OR DELETE ON agent_post_run_evidence_packages
    FOR EACH ROW EXECUTE FUNCTION reject_post_run_evidence_mutation();

DROP TRIGGER IF EXISTS trg_immutable_agent_post_run_evidence_items
    ON agent_post_run_evidence_items;
CREATE TRIGGER trg_immutable_agent_post_run_evidence_items
    BEFORE UPDATE OR DELETE ON agent_post_run_evidence_items
    FOR EACH ROW EXECUTE FUNCTION reject_post_run_evidence_mutation();

CREATE OR REPLACE FUNCTION protect_post_run_review_evidence_decision()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.evidence_package_id IS NOT NULL
       AND (
           OLD.evidence_package_id IS DISTINCT FROM NEW.evidence_package_id
           OR OLD.evidence_package_hash IS DISTINCT FROM NEW.evidence_package_hash
       ) THEN
        RAISE EXCEPTION 'post-run review evidence binding is immutable' USING ERRCODE = '23514';
    END IF;
    IF OLD.evidence_gate_verdict <> 'NOT_EVALUATED'
       AND (
           OLD.evidence_gate_verdict IS DISTINCT FROM NEW.evidence_gate_verdict
           OR OLD.evidence_gate_reason IS DISTINCT FROM NEW.evidence_gate_reason
           OR OLD.evidence_policy_version IS DISTINCT FROM NEW.evidence_policy_version
       ) THEN
        RAISE EXCEPTION 'post-run review evidence decision is immutable' USING ERRCODE = '23514';
    END IF;
    IF OLD.status IN ('COMPLETED', 'SKIPPED', 'FAILED_FINAL', 'CANCELLED', 'RECOVERY_ACTION_REQUIRED')
       AND (
           OLD.evidence_package_id IS DISTINCT FROM NEW.evidence_package_id
           OR OLD.evidence_package_hash IS DISTINCT FROM NEW.evidence_package_hash
           OR OLD.evidence_gate_verdict IS DISTINCT FROM NEW.evidence_gate_verdict
           OR OLD.evidence_gate_reason IS DISTINCT FROM NEW.evidence_gate_reason
           OR OLD.evidence_policy_version IS DISTINCT FROM NEW.evidence_policy_version
       ) THEN
        RAISE EXCEPTION 'terminal post-run review evidence is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_post_run_review_evidence_decision
    ON agent_post_run_reviews;
CREATE TRIGGER trg_protect_post_run_review_evidence_decision
    BEFORE UPDATE ON agent_post_run_reviews
    FOR EACH ROW EXECUTE FUNCTION protect_post_run_review_evidence_decision();

CREATE OR REPLACE FUNCTION protect_learning_candidate_evidence_binding()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.evidence_package_id IS DISTINCT FROM NEW.evidence_package_id
       OR OLD.evidence_package_hash IS DISTINCT FROM NEW.evidence_package_hash
       OR OLD.evidence_item_ids_json IS DISTINCT FROM NEW.evidence_item_ids_json
       OR OLD.candidate_schema_version IS DISTINCT FROM NEW.candidate_schema_version THEN
        RAISE EXCEPTION 'learning candidate evidence identity is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION validate_learning_candidate_evidence_binding()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    package_hash CHAR(64);
    package_eligible BOOLEAN;
    package_trajectory_id UUID;
    review_status VARCHAR(40);
    review_gate_verdict VARCHAR(40);
    review_package_id UUID;
    review_package_hash CHAR(64);
    review_tenant_id TEXT;
    review_project_id TEXT;
    review_workspace_id TEXT;
    review_session_id TEXT;
    review_runtime_mode_id TEXT;
    requested_count INTEGER;
    distinct_count INTEGER;
BEGIN
    IF NEW.evidence_package_id IS NULL THEN
        IF COALESCE(NEW.excluded_from_learning, TRUE) IS NOT TRUE
           OR COALESCE(NEW.gate_verdict, '') <> 'NOT_EVALUATED' THEN
            RAISE EXCEPTION 'candidate without immutable evidence must be excluded and NOT_EVALUATED'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    SELECT package.snapshot_hash,
           package.production_eligible,
           package.trajectory_id,
           review.status,
           review.evidence_gate_verdict,
           review.evidence_package_id,
           review.evidence_package_hash,
           review.tenant_id,
           review.project_id,
           review.workspace_id,
           review.session_id,
           review.runtime_mode_id
      INTO package_hash,
           package_eligible,
           package_trajectory_id,
           review_status,
           review_gate_verdict,
           review_package_id,
           review_package_hash,
           review_tenant_id,
           review_project_id,
           review_workspace_id,
           review_session_id,
           review_runtime_mode_id
      FROM agent_post_run_evidence_packages package
      JOIN agent_post_run_reviews review ON review.id = package.review_id
     WHERE package.id = NEW.evidence_package_id;

    IF NOT FOUND
       OR package_hash IS DISTINCT FROM NEW.evidence_package_hash
       OR package_eligible IS NOT TRUE THEN
        RAISE EXCEPTION 'candidate evidence package is missing, mismatched or ineligible'
            USING ERRCODE = '23514';
    END IF;

    IF review_gate_verdict <> 'ALLOW_CANDIDATE_CREATION'
       OR review_package_id IS DISTINCT FROM NEW.evidence_package_id
       OR review_package_hash IS DISTINCT FROM NEW.evidence_package_hash THEN
        RAISE EXCEPTION 'candidate evidence package has not passed the bound review gate'
            USING ERRCODE = '23514';
    END IF;

    IF TG_OP = 'INSERT' AND review_status <> 'RUNNING' THEN
        RAISE EXCEPTION 'candidate may only be created by the running bound review'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.source_trajectory_id IS DISTINCT FROM package_trajectory_id
       OR COALESCE(NEW.tenant_id, '') <> COALESCE(review_tenant_id, '')
       OR COALESCE(NEW.project_id::TEXT, '') <> COALESCE(review_project_id, '')
       OR COALESCE(NEW.workspace_id, '') <> COALESCE(review_workspace_id, '')
       OR COALESCE(NEW.session_id::TEXT, '') <> COALESCE(review_session_id, '')
       OR COALESCE(NEW.runtime_mode_id, '') <> COALESCE(review_runtime_mode_id, '') THEN
        RAISE EXCEPTION 'candidate scope or trajectory does not match its evidence review'
            USING ERRCODE = '23514';
    END IF;

    IF jsonb_typeof(NEW.evidence_item_ids_json::jsonb) <> 'array'
       OR jsonb_array_length(NEW.evidence_item_ids_json::jsonb) = 0 THEN
        RAISE EXCEPTION 'candidate must reference evidence package items'
            USING ERRCODE = '23514';
    END IF;

    SELECT COUNT(*), COUNT(DISTINCT value)
      INTO requested_count, distinct_count
      FROM jsonb_array_elements_text(NEW.evidence_item_ids_json::jsonb);

    IF requested_count <> distinct_count
       OR requested_count <> (
            SELECT COUNT(*)
              FROM agent_post_run_evidence_items item
             WHERE item.package_id = NEW.evidence_package_id
       )
       OR EXISTS (
            SELECT 1
              FROM jsonb_array_elements_text(NEW.evidence_item_ids_json::jsonb) requested(value)
             WHERE NOT EXISTS (
                 SELECT 1
                   FROM agent_post_run_evidence_items item
                 WHERE item.id = requested.value::UUID
                    AND item.package_id = NEW.evidence_package_id
                    AND item.integrity_status = 'VERIFIED'
                    AND (item.expires_at IS NULL OR item.expires_at > clock_timestamp())
             )
       )
       OR (SELECT MIN(item.ordinal_no)
             FROM agent_post_run_evidence_items item
            WHERE item.package_id = NEW.evidence_package_id) <> 0
       OR (SELECT MAX(item.ordinal_no)
             FROM agent_post_run_evidence_items item
            WHERE item.package_id = NEW.evidence_package_id) <> requested_count - 1
       OR (SELECT COUNT(*)
             FROM agent_post_run_evidence_items item
            WHERE item.package_id = NEW.evidence_package_id
              AND item.item_type = 'TRAJECTORY') <> 1
       OR (SELECT COUNT(*)
             FROM agent_post_run_evidence_items item
            WHERE item.package_id = NEW.evidence_package_id
              AND item.item_type = 'TRACE_EVENT_SET') <> 1
       OR (SELECT COUNT(*)
             FROM agent_post_run_evidence_items item
            WHERE item.package_id = NEW.evidence_package_id
              AND item.item_type = 'SCOPE_BINDING') <> 1
       THEN
        RAISE EXCEPTION 'candidate evidence items are duplicated, foreign or unverified'
            USING ERRCODE = '23514';
    END IF;

    IF COALESCE(NEW.excluded_from_learning, TRUE)
       OR NEW.integrity_status <> 'VERIFIED_IMMUTABLE_EVIDENCE' THEN
        RAISE EXCEPTION 'eligible candidate integrity flags are inconsistent'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_learning_candidate_evidence_binding
    ON agent_learning_candidates;
CREATE TRIGGER trg_validate_learning_candidate_evidence_binding
    BEFORE INSERT OR UPDATE ON agent_learning_candidates
    FOR EACH ROW EXECUTE FUNCTION validate_learning_candidate_evidence_binding();

DROP TRIGGER IF EXISTS trg_protect_learning_candidate_evidence_binding
    ON agent_learning_candidates;
CREATE TRIGGER trg_protect_learning_candidate_evidence_binding
    BEFORE UPDATE ON agent_learning_candidates
    FOR EACH ROW EXECUTE FUNCTION protect_learning_candidate_evidence_binding();

COMMENT ON TABLE agent_post_run_evidence_packages IS
    'Immutable canonical evidence package frozen before post-run review and candidate creation.';
COMMENT ON TABLE agent_post_run_evidence_items IS
    'Immutable verified evidence items with content hashes, trust and freshness metadata.';
