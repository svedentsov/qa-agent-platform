-- Derived comparison features remain project audit metadata while the original
-- content_hash lineage exists. No raw text, tokens, client labels or CLEAN claim.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';

CREATE FUNCTION push_golden_isolation_projection_valid_v805(projection JSONB)
RETURNS BOOLEAN LANGUAGE sql IMMUTABLE AS $$
    SELECT COALESCE(jsonb_typeof(projection) = 'object'
        AND projection ?& ARRAY['exact','normalized','semantic','template','nearFeatureIds']
        AND projection - ARRAY['exact','normalized','semantic','template','nearFeatureIds'] = '{}'::jsonb
        AND projection ->> 'exact' ~ '^[0-9a-f]{64}$'
        AND projection ->> 'normalized' ~ '^[0-9a-f]{64}$'
        AND projection ->> 'semantic' ~ '^[0-9a-f]{64}$'
        AND projection ->> 'template' ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(projection -> 'nearFeatureIds') = 'array'
        AND NOT EXISTS (
            SELECT 1 FROM jsonb_array_elements(
                CASE WHEN jsonb_typeof(projection -> 'nearFeatureIds') = 'array'
                    THEN projection -> 'nearFeatureIds' ELSE '[]'::jsonb END
            ) feature
            WHERE jsonb_typeof(feature) <> 'string' OR feature #>> '{}' !~ '^[0-9a-f]{64}$'
        ), FALSE);
$$;

CREATE TABLE push_quality_golden_isolation_evidence (
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    full_content_hash CHAR(64) NOT NULL CHECK (full_content_hash ~ '^[0-9a-f]{64}$'),
    algorithm_bundle_version VARCHAR(120) NOT NULL CHECK (algorithm_bundle_version ~ '^[a-z0-9][a-z0-9._:-]{1,119}$'),
    evidence_hash CHAR(64) NOT NULL CHECK (evidence_hash ~ '^[0-9a-f]{64}$'),
    evidence_json JSONB NOT NULL,
    payload_sha256 TEXT GENERATED ALWAYS AS (encode(digest(evidence_json::text, 'sha256'), 'hex')) STORED,
    retention_kind VARCHAR(32) NOT NULL DEFAULT 'PROJECT_AUDIT_METADATA' CHECK (retention_kind = 'PROJECT_AUDIT_METADATA'),
    provenance_kind VARCHAR(40) NOT NULL CHECK (provenance_kind IN ('OPERATIONAL_INGESTION','BACKFILL_FROM_ORIGINAL_FIELDS')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (project_id, full_content_hash, algorithm_bundle_version),
    CHECK (jsonb_typeof(evidence_json) = 'object'
        AND evidence_json ?& ARRAY['projectId','fullContentHash','algorithmBundleVersion','evidenceHash','full','push','insight']
        AND evidence_json - ARRAY['projectId','fullContentHash','algorithmBundleVersion','evidenceHash','full','push','insight'] = '{}'::jsonb
        AND evidence_json ->> 'projectId' = project_id::text
        AND evidence_json ->> 'fullContentHash' = full_content_hash
        AND evidence_json ->> 'algorithmBundleVersion' = algorithm_bundle_version
        AND evidence_json ->> 'evidenceHash' = evidence_hash
        AND push_golden_isolation_projection_valid_v805(evidence_json -> 'full')
        AND push_golden_isolation_projection_valid_v805(evidence_json -> 'push')
        AND ((evidence_json -> 'insight') = 'null'::jsonb
            OR push_golden_isolation_projection_valid_v805(evidence_json -> 'insight')))
);

CREATE TABLE push_quality_golden_isolation_backfills (
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    golden_dataset_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL CHECK (idempotency_key_hash ~ '^[0-9a-f]{64}$'),
    request_fingerprint CHAR(64) NOT NULL CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'),
    algorithm_bundle_version VARCHAR(120) NOT NULL CHECK (algorithm_bundle_version ~ '^[a-z0-9][a-z0-9._:-]{1,119}$'),
    matched_content_hashes JSONB NOT NULL CHECK (jsonb_typeof(matched_content_hashes) = 'array'
        AND jsonb_array_length(matched_content_hashes) BETWEEN 1 AND 100
        AND NOT jsonb_path_exists(matched_content_hashes, '$[*] ? (@.type() != "string" || !(@ like_regex "^[0-9a-f]{64}$"))')),
    provenance_kind VARCHAR(40) NOT NULL DEFAULT 'BACKFILL_FROM_ORIGINAL_FIELDS' CHECK (provenance_kind = 'BACKFILL_FROM_ORIGINAL_FIELDS'),
    actor_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    correlation_id UUID NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(project_id, golden_dataset_id, idempotency_key_hash),
    FOREIGN KEY(golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code) ON DELETE CASCADE
);

CREATE FUNCTION guard_push_golden_isolation_evidence_v805()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        RAISE EXCEPTION 'Golden isolation audit metadata is immutable' USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM push_content_revisions revision
        WHERE revision.project_id = NEW.project_id AND revision.content_hash = NEW.full_content_hash) THEN
        RAISE EXCEPTION 'Golden isolation evidence requires original project content hash lineage' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_golden_isolation_evidence_v805
BEFORE INSERT OR UPDATE ON push_quality_golden_isolation_evidence
FOR EACH ROW EXECUTE FUNCTION guard_push_golden_isolation_evidence_v805();

CREATE FUNCTION guard_push_golden_isolation_backfill_v805()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Golden isolation backfill receipts are immutable' USING ERRCODE = '23514';
END;
$$;
CREATE TRIGGER trg_push_golden_isolation_backfill_v805
BEFORE UPDATE ON push_quality_golden_isolation_backfills
FOR EACH ROW EXECUTE FUNCTION guard_push_golden_isolation_backfill_v805();

CREATE FUNCTION cleanup_push_golden_isolation_lineage_v805()
RETURNS TRIGGER LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
BEGIN
    DELETE FROM public.push_quality_golden_isolation_evidence evidence
     WHERE evidence.project_id = OLD.project_id AND evidence.full_content_hash = OLD.content_hash
       AND NOT EXISTS (SELECT 1 FROM public.push_content_revisions revision
            WHERE revision.project_id = OLD.project_id AND revision.content_hash = OLD.content_hash);
    RETURN OLD;
END;
$$;
-- Defensive cleanup for a future explicitly authorized lineage deletion path.
-- The current V481 immutable-revision guard rejects every direct DELETE;
-- normal retention changes visibility and removes raw artifacts, not hash facts.
-- Privileged disabling of existing integrity triggers is outside this contract.
CREATE TRIGGER trg_cleanup_push_golden_isolation_lineage_v805
AFTER DELETE ON push_content_revisions FOR EACH ROW EXECUTE FUNCTION cleanup_push_golden_isolation_lineage_v805();

REVOKE ALL ON push_quality_golden_isolation_evidence, push_quality_golden_isolation_backfills FROM PUBLIC;
REVOKE ALL ON FUNCTION cleanup_push_golden_isolation_lineage_v805() FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON push_quality_golden_isolation_evidence, push_quality_golden_isolation_backfills FROM qa_runtime;
        GRANT SELECT, INSERT ON push_quality_golden_isolation_evidence, push_quality_golden_isolation_backfills TO qa_runtime;
    END IF;
END $$;

COMMENT ON TABLE push_quality_golden_isolation_evidence IS
    'PROJECT_AUDIT_METADATA: server-computed hashed features tied to original project/content_hash lineage; deleted with that lineage or project. Not raw archive, anonymization guarantee, original CSV SHA verification, or CLEAN attestation.';
COMMENT ON TABLE push_quality_golden_isolation_backfills IS
    'Immutable metadata-only atomic command receipts. MATCHED_HISTORICAL_CONTENT_HASH does not verify original CSV bytes or grant CLEAN status; retained with the scoped Golden dataset/project lifecycle.';
