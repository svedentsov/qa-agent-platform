-- Production command model for importing one closed, oracle-free Golden
-- corpus.  The raw CSV and push text never enter PostgreSQL: only encrypted
-- per-item locators, hashes, a manifest and overlap evidence are durable.

CREATE FUNCTION push_quality_golden_normalized_part_v760(value TEXT)
RETURNS TEXT
LANGUAGE SQL
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT CASE
        WHEN value IS NULL THEN '-1:'
        ELSE octet_length(convert_to(normalized, 'UTF8'))::TEXT
             || ':' || normalized
        END
      FROM (
          SELECT btrim(regexp_replace(
              lower(normalize(value, NFC)), '[[:space:]]+', ' ', 'g'
          )) AS normalized
      ) canonical
$$;

CREATE FUNCTION push_quality_golden_normalized_hash_v760(
    title TEXT,
    description TEXT,
    insight_title TEXT,
    insight_description TEXT
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT encode(digest(convert_to(
        'push-golden-overlap-normalization-v1|TITLE='
        || push_quality_golden_normalized_part_v760(title)
        || '|DESCRIPTION='
        || push_quality_golden_normalized_part_v760(description)
        || '|INSIGHT_TITLE='
        || push_quality_golden_normalized_part_v760(insight_title)
        || '|INSIGHT_DESCRIPTION='
        || push_quality_golden_normalized_part_v760(insight_description),
        'UTF8'
    ), 'sha256'), 'hex')
$$;

CREATE TABLE push_quality_golden_corpus_imports
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    artifact_name VARCHAR(255) NOT NULL,
    artifact_sha256 CHAR(64) NOT NULL,
    artifact_size_bytes BIGINT NOT NULL,
    source_created_at TIMESTAMPTZ NOT NULL,
    input_schema_version VARCHAR(80) NOT NULL,
    normalization_version VARCHAR(80) NOT NULL,
    near_match_algorithm VARCHAR(80) NOT NULL,
    near_match_threshold NUMERIC(8, 7) NOT NULL,
    row_count INTEGER NOT NULL,
    eligible_count INTEGER NOT NULL,
    pending_near_source_count INTEGER NOT NULL,
    near_candidate_count INTEGER NOT NULL,
    exact_overlap_count INTEGER NOT NULL,
    normalized_overlap_count INTEGER NOT NULL,
    import_status VARCHAR(32) NOT NULL,
    import_manifest JSONB NOT NULL,
    import_manifest_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    correlation_id UUID NOT NULL,
    imported_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_import_program UNIQUE (program_id),
    CONSTRAINT uq_push_quality_golden_import_command UNIQUE (
        project_id, actor_id, idempotency_key_hash
    ),
    CONSTRAINT uq_push_quality_golden_import_scope UNIQUE (
        id, program_id, project_id
    ),
    CONSTRAINT fk_push_quality_golden_import_program
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_import_values CHECK (
        btrim(artifact_name) <> ''
        AND artifact_sha256 ~ '^[0-9a-f]{64}$'
        AND artifact_size_bytes > 0
        AND input_schema_version = 'push-candidate-row-v2'
        AND normalization_version = 'push-golden-overlap-normalization-v1'
        AND near_match_algorithm = 'token-bigram-jaccard-v1'
        AND near_match_threshold > 0 AND near_match_threshold < 1
        AND row_count > 0
        AND eligible_count >= 0
        AND pending_near_source_count >= 0
        AND eligible_count + pending_near_source_count = row_count
        AND near_candidate_count >= pending_near_source_count
        AND exact_overlap_count = 0
        AND normalized_overlap_count = 0
        AND import_status IN ('IMPORTED', 'NEAR_REVIEW_REQUIRED')
        AND (import_status = 'IMPORTED'
             AND pending_near_source_count = 0
             AND near_candidate_count = 0
             OR import_status = 'NEAR_REVIEW_REQUIRED'
             AND pending_near_source_count > 0
             AND near_candidate_count > 0)
        AND jsonb_typeof(import_manifest) = 'object'
        AND import_manifest_hash ~ '^[0-9a-f]{64}$'
        AND import_manifest_hash = encode(digest(convert_to(
            import_manifest::TEXT, 'UTF8'
        ), 'sha256'), 'hex')
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(actor_id) <> ''
    )
);

-- A near duplicate can also be found between two rows of the newly supplied
-- closed artifact. The review evidence remains hash-only and uses the same
-- append-only decision table created by V757.
ALTER TABLE push_quality_golden_overlap_reviews
    DROP CONSTRAINT ck_push_quality_golden_overlap_values,
    ADD CONSTRAINT ck_push_quality_golden_overlap_values CHECK (
        candidate_scope IN (
            'WORK_SYSTEM', 'EXISTING_DATASET', 'PRODUCTION_RUN',
            'OTHER_GOLDEN_CORPUS', 'IMPORT_CORPUS'
        )
        AND btrim(candidate_key) <> ''
        AND candidate_hash ~ '^[0-9a-f]{64}$'
        AND similarity >= 0 AND similarity <= 1
        AND decision IN ('ACCEPT_NOT_DUPLICATE', 'EXCLUDE_DUPLICATE')
        AND btrim(rationale) <> ''
        AND jsonb_typeof(review_snapshot) = 'object'
        AND review_hash ~ '^[0-9a-f]{64}$'
        AND review_hash = encode(digest(
            convert_to(review_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND btrim(reviewer_id) <> ''
    );

CREATE TABLE push_quality_golden_overlap_candidates
(
    id UUID PRIMARY KEY,
    import_id UUID NOT NULL,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    source_item_id UUID NOT NULL,
    candidate_scope VARCHAR(32) NOT NULL,
    candidate_key VARCHAR(500) NOT NULL,
    candidate_hash CHAR(64) NOT NULL,
    similarity NUMERIC(8, 7) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    decision VARCHAR(32),
    review_id UUID REFERENCES push_quality_golden_overlap_reviews(id)
        ON DELETE RESTRICT,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL,
    reviewed_at TIMESTAMPTZ,

    CONSTRAINT uq_push_quality_golden_overlap_pending_candidate UNIQUE (
        program_id, source_item_id, candidate_scope, candidate_key
    ),
    CONSTRAINT uq_push_quality_golden_overlap_candidate_scope UNIQUE (
        id, program_id, project_id, source_item_id
    ),
    CONSTRAINT fk_push_quality_golden_overlap_candidate_import
        FOREIGN KEY (import_id, program_id, project_id)
        REFERENCES push_quality_golden_corpus_imports(
            id, program_id, project_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_overlap_candidate_source
        FOREIGN KEY (source_item_id, program_id, project_id)
        REFERENCES push_quality_golden_source_items(
            id, program_id, project_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_overlap_candidate_values CHECK (
        candidate_scope IN (
            'WORK_SYSTEM', 'EXISTING_DATASET', 'PRODUCTION_RUN',
            'OTHER_GOLDEN_CORPUS', 'IMPORT_CORPUS'
        )
        AND btrim(candidate_key) <> ''
        AND candidate_hash ~ '^[0-9a-f]{64}$'
        AND similarity >= 0.8500000 AND similarity < 1
        AND status IN ('PENDING', 'REVIEWED')
        AND aggregate_revision IN (1, 2)
        AND (
            status = 'PENDING'
            AND decision IS NULL
            AND review_id IS NULL
            AND aggregate_revision = 1
            AND reviewed_at IS NULL
            OR status = 'REVIEWED'
            AND decision IN ('ACCEPT_NOT_DUPLICATE', 'EXCLUDE_DUPLICATE')
            AND review_id IS NOT NULL
            AND aggregate_revision = 2
            AND reviewed_at IS NOT NULL
            AND reviewed_at >= created_at
        )
    )
);

CREATE INDEX ix_push_quality_golden_overlap_candidate_queue
    ON push_quality_golden_overlap_candidates(
        project_id, program_id, status, similarity DESC, id
    );

CREATE FUNCTION validate_push_quality_golden_source_independence_v760()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    cutoff TIMESTAMPTZ;
    program_status VARCHAR(32);
BEGIN
    SELECT program.source_cutoff_at, program.status
      INTO cutoff, program_status
      FROM push_quality_golden_programs program
     WHERE program.id = NEW.program_id
       AND program.project_id = NEW.project_id;
    IF program_status <> 'REGISTRY_FROZEN'
       OR cutoff IS NULL
       OR NEW.source_created_at <= cutoff THEN
        RAISE EXCEPTION 'Golden source must be newer than the frozen independence cutoff'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM push_quality_golden_source_items source
         WHERE source.project_id = NEW.project_id
           AND source.id <> NEW.id
           AND (
               source.content_sha256 = NEW.content_sha256
               OR source.normalized_sha256 = NEW.normalized_sha256
           )
    ) OR EXISTS (
        SELECT 1
          FROM push_content_revisions revision
         WHERE revision.project_id = NEW.project_id
           AND revision.created_at <= cutoff
           AND revision.content_hash = NEW.content_sha256
    ) OR EXISTS (
        SELECT 1
          FROM push_quality_dataset_items item
         WHERE item.project_id = NEW.project_id
           AND item.created_at <= cutoff
           AND push_quality_golden_normalized_hash_v760(
               item.push_title, item.push_body,
               item.insight_title, item.insight_description
           ) = NEW.normalized_sha256
    ) THEN
        RAISE EXCEPTION 'Golden source overlaps prior work or dataset content'
            USING ERRCODE = '23505';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_source_independence_v760
    BEFORE INSERT ON push_quality_golden_source_items
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_source_independence_v760();

CREATE FUNCTION validate_push_quality_golden_import_v760()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_programs program
         WHERE program.id = NEW.program_id
           AND program.project_id = NEW.project_id
           AND program.status = 'REGISTRY_FROZEN'
           AND program.source_cutoff_at IS NOT NULL
           AND NEW.source_created_at > program.source_cutoff_at
           AND NEW.row_count BETWEEN
               program.initial_target_per_evaluator
               AND program.maximum_target_per_evaluator
    ) THEN
        RAISE EXCEPTION 'Golden import is not bound to a frozen eligible program'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_import_v760
    BEFORE INSERT ON push_quality_golden_corpus_imports
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_import_v760();

CREATE FUNCTION check_push_quality_golden_import_v760()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF (
        SELECT count(*)
          FROM push_quality_golden_source_items source
         WHERE source.program_id = NEW.program_id
           AND source.project_id = NEW.project_id
    ) <> NEW.row_count
       OR (
        SELECT count(*)
          FROM push_quality_golden_source_items source
         WHERE source.program_id = NEW.program_id
           AND source.project_id = NEW.project_id
           AND source.eligibility_status = 'ELIGIBLE'
       ) <> NEW.eligible_count
       OR (
        SELECT count(*)
          FROM push_quality_golden_source_items source
         WHERE source.program_id = NEW.program_id
           AND source.project_id = NEW.project_id
           AND source.eligibility_status = 'NEAR_REVIEW'
       ) <> NEW.pending_near_source_count
       OR (
        SELECT count(*)
          FROM push_quality_golden_overlap_candidates candidate
         WHERE candidate.import_id = NEW.id
           AND candidate.program_id = NEW.program_id
           AND candidate.project_id = NEW.project_id
       ) <> NEW.near_candidate_count THEN
        RAISE EXCEPTION 'Golden import rows or overlap queue are incomplete'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_quality_golden_import_complete_v760
    AFTER INSERT ON push_quality_golden_corpus_imports
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_push_quality_golden_import_v760();

CREATE FUNCTION validate_push_quality_golden_overlap_candidate_v760()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status <> 'PENDING'
       OR NEW.aggregate_revision <> 1
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_source_items source
             JOIN push_quality_golden_programs program
               ON program.id = source.program_id
              AND program.project_id = source.project_id
            WHERE source.id = NEW.source_item_id
              AND source.program_id = NEW.program_id
              AND source.project_id = NEW.project_id
              AND source.eligibility_status = 'NEAR_REVIEW'
              AND program.status = 'REGISTRY_FROZEN'
       ) THEN
        RAISE EXCEPTION 'Golden near-match candidate requires a pending source item'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_overlap_candidate_insert_v760
    BEFORE INSERT ON push_quality_golden_overlap_candidates
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_overlap_candidate_v760();

CREATE FUNCTION guard_push_quality_golden_overlap_candidate_v760()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status <> 'PENDING'
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.import_id IS DISTINCT FROM OLD.import_id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.source_item_id IS DISTINCT FROM OLD.source_item_id
       OR NEW.candidate_scope IS DISTINCT FROM OLD.candidate_scope
       OR NEW.candidate_key IS DISTINCT FROM OLD.candidate_key
       OR NEW.candidate_hash IS DISTINCT FROM OLD.candidate_hash
       OR NEW.similarity IS DISTINCT FROM OLD.similarity
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.status <> 'REVIEWED'
       OR NEW.aggregate_revision <> 2
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_overlap_reviews review
            WHERE review.id = NEW.review_id
              AND review.program_id = NEW.program_id
              AND review.project_id = NEW.project_id
              AND review.source_item_id = NEW.source_item_id
              AND review.candidate_scope = NEW.candidate_scope
              AND review.candidate_key = NEW.candidate_key
              AND review.candidate_hash = NEW.candidate_hash
              AND review.similarity = NEW.similarity
              AND review.decision = NEW.decision
       ) THEN
        RAISE EXCEPTION 'Golden near-match decision is not exact append-only evidence'
            USING ERRCODE = '40001';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_overlap_candidate_update_v760
    BEFORE UPDATE ON push_quality_golden_overlap_candidates
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_overlap_candidate_v760();

CREATE TRIGGER trg_push_quality_golden_import_append_only_v760
    BEFORE UPDATE OR DELETE ON push_quality_golden_corpus_imports
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_quality_golden_overlap_candidate_delete_v760
    BEFORE DELETE ON push_quality_golden_overlap_candidates
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE
    push_quality_golden_corpus_imports,
    push_quality_golden_overlap_candidates
FROM PUBLIC;

REVOKE ALL ON FUNCTION push_quality_golden_normalized_part_v760(TEXT)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION push_quality_golden_normalized_hash_v760(
    TEXT, TEXT, TEXT, TEXT
) FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_source_independence_v760()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_import_v760()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION check_push_quality_golden_import_v760()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_overlap_candidate_v760()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_golden_overlap_candidate_v760()
    FROM PUBLIC;

DO $golden_import_v760_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE
            push_quality_golden_corpus_imports,
            push_quality_golden_overlap_candidates
        FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_corpus_imports
        TO qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_overlap_candidates
        TO qa_runtime;
        GRANT UPDATE (
            status, decision, review_id, aggregate_revision, reviewed_at
        ) ON TABLE push_quality_golden_overlap_candidates TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_normalized_part_v760(TEXT)
        TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_normalized_hash_v760(
                TEXT, TEXT, TEXT, TEXT
            )
        TO qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_source_independence_v760()
        FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_import_v760()
        FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            check_push_quality_golden_import_v760()
        FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_overlap_candidate_v760()
        FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            guard_push_quality_golden_overlap_candidate_v760()
        FROM qa_runtime;
    END IF;
END;
$golden_import_v760_runtime_acl$;

COMMENT ON TABLE push_quality_golden_corpus_imports IS
    'Immutable receipt for one bounded oracle-free closed Golden CSV import.';
COMMENT ON TABLE push_quality_golden_overlap_candidates IS
    'Private hash-only manual queue for deterministic near-match decisions.';
