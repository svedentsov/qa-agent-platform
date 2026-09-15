-- The versioned working successor is the only publication authority. Legacy
-- one-candidate release rows are historical evidence and are not consulted.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_quality_golden_working_successors
    ADD COLUMN release_hash CHAR(64);

ALTER TABLE push_quality_golden_working_successors
    DROP CONSTRAINT ck_push_quality_golden_working_successor_release,
    ADD CONSTRAINT ck_push_quality_golden_working_successor_release CHECK (
        (state = 'RELEASED' AND released_revision_id = dataset_revision_id
            AND released_content_sha256 IS NOT NULL
            AND release_hash ~ '^[0-9a-f]{64}$')
        OR (state <> 'RELEASED' AND released_revision_id IS NULL
            AND released_content_sha256 IS NULL AND release_hash IS NULL)
    );

CREATE TABLE push_quality_golden_working_release_receipts (
    id UUID PRIMARY KEY,
    successor_id UUID NOT NULL UNIQUE
        REFERENCES push_quality_golden_working_successors(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL
        REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
    dataset_revision_id UUID NOT NULL
        REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    content_sha256 CHAR(64) NOT NULL,
    candidate_hash CHAR(64) NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    profile_publication_id UUID NOT NULL,
    control_dataset_id UUID NOT NULL
        REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    control_revision_id UUID NOT NULL
        REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    control_run_id UUID NOT NULL
        REFERENCES push_quality_dataset_test_runs(id) ON DELETE RESTRICT,
    isolation_evidence_hash CHAR(64) NOT NULL,
    release_canonical_json TEXT NOT NULL,
    release_hash CHAR(64) NOT NULL,
    released_by VARCHAR(255) NOT NULL,
    fence_generation BIGINT NOT NULL,
    released_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_push_quality_golden_working_release_hashes CHECK (
        content_sha256 ~ '^[0-9a-f]{64}$'
        AND candidate_hash ~ '^[0-9a-f]{64}$'
        AND isolation_evidence_hash ~ '^[0-9a-f]{64}$'
        AND release_hash = encode(digest(
            convert_to(release_canonical_json, 'UTF8'), 'sha256'
        ), 'hex')
        AND fence_generation > 0
        AND btrim(released_by) <> ''
    )
);

CREATE FUNCTION validate_push_quality_golden_working_release_v857()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    facts JSONB := NEW.release_canonical_json::JSONB;
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_working_successors successor
          JOIN push_quality_dataset_revisions candidate
            ON candidate.id = successor.dataset_revision_id
           AND candidate.project_id = successor.project_id
           AND candidate.dataset_id = successor.golden_dataset_id
           AND candidate.content_sha256 = NEW.content_sha256
          JOIN push_quality_golden_working_control_isolation_receipts isolation
            ON isolation.successor_id = successor.id
           AND isolation.project_id = successor.project_id
           AND isolation.golden_dataset_id = successor.golden_dataset_id
           AND isolation.control_dataset_id = successor.control_dataset_id
           AND isolation.control_revision_id = successor.control_revision_id
           AND isolation.evidence_hash = successor.isolation_evidence_hash
          JOIN push_quality_dataset_test_runs control_run
            ON control_run.id = successor.control_run_id
           AND control_run.project_id = successor.project_id
           AND control_run.dataset_id = successor.control_dataset_id
           AND control_run.dataset_revision_id = successor.control_revision_id
           AND control_run.profile_publication_id = successor.profile_publication_id
           AND control_run.status = 'COMPLETED'
           AND control_run.item_count = isolation.item_count
           AND control_run.completed_item_count = isolation.item_count
           AND control_run.failed_item_count = 0
           AND (control_run.metrics -> 'evaluators'
                -> successor.evaluator_code ->> 'evaluated')::INTEGER
               = isolation.item_count
           AND (control_run.metrics -> 'evaluators'
                -> successor.evaluator_code ->> 'exactDecisionMatches')::INTEGER
               = isolation.item_count
           AND (control_run.metrics -> 'evaluators'
                -> successor.evaluator_code ->> 'exactDecisionAccuracy')::NUMERIC
               = 1.0
         WHERE successor.id = NEW.successor_id
           AND successor.state = 'CONTROL_PASSED'
           AND successor.project_id = NEW.project_id
           AND successor.golden_dataset_id = NEW.golden_dataset_id
           AND successor.dataset_revision_id = NEW.dataset_revision_id
           AND successor.candidate_hash = NEW.candidate_hash
           AND successor.evaluator_code = NEW.evaluator_code
           AND successor.evaluator_version_id = NEW.evaluator_version_id
           AND successor.profile_publication_id = NEW.profile_publication_id
           AND successor.control_dataset_id = NEW.control_dataset_id
           AND successor.control_revision_id = NEW.control_revision_id
           AND successor.control_run_id = NEW.control_run_id
           AND successor.isolation_evidence_hash = NEW.isolation_evidence_hash
           AND successor.owner_id = NEW.released_by
           AND successor.fence_generation = NEW.fence_generation
           AND successor.lease_until > clock_timestamp()
    ) OR facts ->> 'schemaVersion' IS DISTINCT FROM 'golden-working-release-v1'
       OR facts ->> 'successorId' IS DISTINCT FROM NEW.successor_id::TEXT
       OR facts ->> 'projectId' IS DISTINCT FROM NEW.project_id::TEXT
       OR facts ->> 'goldenDatasetId' IS DISTINCT FROM NEW.golden_dataset_id::TEXT
       OR facts ->> 'datasetRevisionId' IS DISTINCT FROM NEW.dataset_revision_id::TEXT
       OR facts ->> 'contentSha256' IS DISTINCT FROM NEW.content_sha256
       OR facts ->> 'candidateHash' IS DISTINCT FROM NEW.candidate_hash
       OR facts ->> 'evaluatorCode' IS DISTINCT FROM NEW.evaluator_code
       OR facts ->> 'evaluatorVersionId' IS DISTINCT FROM NEW.evaluator_version_id::TEXT
       OR facts ->> 'profilePublicationId' IS DISTINCT FROM NEW.profile_publication_id::TEXT
       OR facts ->> 'controlDatasetId' IS DISTINCT FROM NEW.control_dataset_id::TEXT
       OR facts ->> 'controlRevisionId' IS DISTINCT FROM NEW.control_revision_id::TEXT
       OR facts ->> 'controlRunId' IS DISTINCT FROM NEW.control_run_id::TEXT
       OR facts ->> 'isolationEvidenceHash' IS DISTINCT FROM NEW.isolation_evidence_hash
    THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_EVIDENCE_INVALID'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_quality_golden_working_release_validate_v857
BEFORE INSERT ON push_quality_golden_working_release_receipts
FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_working_release_v857();

CREATE FUNCTION reject_push_quality_golden_working_release_mutation_v857()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_RECEIPT_IMMUTABLE'
        USING ERRCODE = '23514';
END
$$;

CREATE TRIGGER trg_push_quality_golden_working_release_immutable_v857
BEFORE UPDATE OR DELETE ON push_quality_golden_working_release_receipts
FOR EACH ROW EXECUTE FUNCTION reject_push_quality_golden_working_release_mutation_v857();

CREATE OR REPLACE FUNCTION guard_push_quality_golden_dataset_update_v769()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    -- A successor release may publish any current non-retired working aggregate
    -- and may replace a previous published revision. No legacy candidate is read.
    IF NEW.status = 'PUBLISHED' AND EXISTS (
        SELECT 1
          FROM push_quality_golden_working_release_receipts receipt
          JOIN push_quality_golden_working_successors successor
            ON successor.id = receipt.successor_id
           AND successor.state = 'CONTROL_PASSED'
         WHERE receipt.golden_dataset_id = NEW.id
           AND receipt.project_id = NEW.project_id
           AND receipt.dataset_revision_id = NEW.published_revision_id
           AND receipt.release_hash = NEW.published_release_hash
           AND successor.golden_dataset_id = NEW.id
           AND successor.dataset_revision_id = NEW.published_revision_id
    ) THEN
        IF OLD.status IN ('CANCELLED', 'SUPERSEDED')
           OR NEW.published_dataset_id IS DISTINCT FROM NEW.id
           OR NEW.contamination_status <> 'CLEAN'
           OR NEW.published_at IS NULL
           OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
           OR (to_jsonb(NEW) - ARRAY[
                'status','contamination_status','published_dataset_id',
                'published_revision_id','published_release_hash',
                'aggregate_revision','updated_by','updated_at','published_at'
              ]::TEXT[]) IS DISTINCT FROM
              (to_jsonb(OLD) - ARRAY[
                'status','contamination_status','published_dataset_id',
                'published_revision_id','published_release_hash',
                'aggregate_revision','updated_by','updated_at','published_at'
              ]::TEXT[])
        THEN
            RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_MUTATION_INVALID'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    IF OLD.status IN ('PUBLISHED', 'CANCELLED', 'SUPERSEDED') THEN
        RAISE EXCEPTION 'Terminal Golden dataset is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.evaluator_plan_id IS DISTINCT FROM OLD.evaluator_plan_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.anchor_evaluator_version_id IS DISTINCT FROM OLD.anchor_evaluator_version_id
       OR NEW.anchor_evaluator_version_number IS DISTINCT FROM OLD.anchor_evaluator_version_number
       OR NEW.oracle_contract IS DISTINCT FROM OLD.oracle_contract
       OR NEW.oracle_contract_hash IS DISTINCT FROM OLD.oracle_contract_hash
       OR NEW.compatibility_policy IS DISTINCT FROM OLD.compatibility_policy
       OR NEW.compatibility_policy_hash IS DISTINCT FROM OLD.compatibility_policy_hash
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Golden dataset identity and contracts are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Golden dataset revision must advance exactly once'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        NEW.status = OLD.status
        OR OLD.status = 'DRAFT' AND NEW.status IN ('REGISTRY_FROZEN','BLOCKED','CANCELLED')
        OR OLD.status = 'REGISTRY_FROZEN' AND NEW.status IN ('CORPUS_IMPORTED','BLOCKED','CANCELLED')
        OR OLD.status = 'CORPUS_IMPORTED' AND NEW.status IN ('CORPUS_FROZEN','BLOCKED','CANCELLED')
        OR OLD.status = 'CORPUS_FROZEN' AND NEW.status IN ('LABELING','BLOCKED','CANCELLED')
        OR OLD.status = 'LABELING' AND NEW.status IN ('INSUFFICIENT_EVIDENCE','READY_TO_PUBLISH','BLOCKED','CANCELLED')
        OR OLD.status = 'INSUFFICIENT_EVIDENCE' AND NEW.status IN ('CORPUS_IMPORTED','LABELING','BLOCKED','CANCELLED')
        OR OLD.status = 'READY_TO_PUBLISH' AND NEW.status IN ('BLOCKED','CANCELLED')
        OR OLD.status = 'BLOCKED' AND NEW.status IN ('DRAFT','REGISTRY_FROZEN','CORPUS_IMPORTED','CORPUS_FROZEN','LABELING','CANCELLED')
    ) THEN
        RAISE EXCEPTION 'Invalid independent Golden dataset transition'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN' AND (
        NEW.source_cutoff_at IS NULL OR NEW.registry_hash IS NULL
        OR (SELECT count(*) FROM push_quality_golden_dataset_participants participant
             WHERE participant.golden_dataset_id=NEW.id AND participant.project_id=NEW.project_id
               AND participant.revoked_at IS NULL) <> 5
        OR (SELECT count(DISTINCT participant_role) FROM push_quality_golden_dataset_participants participant
             WHERE participant.golden_dataset_id=NEW.id AND participant.project_id=NEW.project_id
               AND participant.revoked_at IS NULL) <> 5
        OR (SELECT count(DISTINCT participant_user_id) FROM push_quality_golden_dataset_participants participant
             WHERE participant.golden_dataset_id=NEW.id AND participant.project_id=NEW.project_id
               AND participant.revoked_at IS NULL) <> 5
    ) THEN
        RAISE EXCEPTION 'Golden dataset registry requires five distinct active roles'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'CORPUS_FROZEN' AND (
        OLD.status <> 'CORPUS_IMPORTED' OR NEW.source_item_count < NEW.required_target
        OR NEW.source_manifest_hash IS NULL OR NEW.overlap_status <> 'PASS'
        OR NEW.pending_overlap_count <> 0 OR NEW.exact_overlap_count <> 0
        OR NEW.normalized_overlap_count <> 0 OR NEW.semantic_overlap_count <> 0
        OR NEW.template_overlap_count <> 0 OR NEW.contamination_status <> 'CLEAN'
        OR NEW.latest_attestation_id IS NULL
        OR (SELECT count(*) FROM push_quality_golden_dataset_source_items source
             WHERE source.golden_dataset_id=NEW.id AND source.project_id=NEW.project_id
               AND source.eligibility_status='ELIGIBLE') <> NEW.source_item_count
    ) THEN
        RAISE EXCEPTION 'Golden dataset corpus is not independently clean and complete'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'READY_TO_PUBLISH' AND (
        NEW.readiness_hash IS NULL OR NEW.labeled_count < NEW.required_target
        OR NEW.oracle_positive_count < 60 OR NEW.oracle_negative_count < 60
        OR NEW.minimum_slice_count < 20 OR NEW.agreement_alpha_lower IS NULL
        OR NEW.agreement_alpha_lower < 0.800000 OR NEW.agreement_ci_half_width IS NULL
        OR NEW.agreement_ci_half_width > 0.050000
        OR NOT EXISTS (SELECT 1 FROM push_quality_golden_dataset_readiness_assessments value
             WHERE value.golden_dataset_id=NEW.id AND value.project_id=NEW.project_id
               AND value.evaluator_code=NEW.evaluator_code AND value.status='READY'
               AND value.assessment_hash=NEW.readiness_hash)
    ) THEN
        RAISE EXCEPTION 'Golden dataset release requires its own READY evidence'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'PUBLISHED' THEN
        RAISE EXCEPTION 'Golden publication requires a versioned successor receipt'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

DO $migration$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_working_release_receipts TO qa_runtime;
        GRANT USAGE ON SCHEMA public TO qa_runtime;
    END IF;
END
$migration$;

COMMENT ON TABLE push_quality_golden_working_release_receipts IS
    'Immutable payload-free publication receipt for one versioned working successor.';
