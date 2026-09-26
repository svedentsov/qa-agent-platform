-- Version-aware immutable dataset snapshots. V919 is owned by the independent
-- control receipt change; this migration adds the source linkage for freezes.

ALTER TABLE push_quality_dataset_ready_manifests
    ADD CONSTRAINT uq_push_quality_dataset_ready_manifest_freeze_v920
        UNIQUE (id, project_id, dataset_id, revision);

ALTER TABLE push_quality_dataset_item_versions
    ADD CONSTRAINT uq_push_quality_dataset_item_version_revision_v920
        UNIQUE (id, project_id, dataset_id, item_id, revision);

ALTER TABLE push_quality_dataset_ready_manifest_items
    ADD CONSTRAINT fk_push_quality_ready_manifest_item_exact_version_v920
        FOREIGN KEY (
            item_version_id, project_id, dataset_id, item_id, item_revision
        )
        REFERENCES push_quality_dataset_item_versions(
            id, project_id, dataset_id, item_id, revision
        )
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_revisions
    ADD COLUMN source_ready_manifest_id UUID,
    ADD COLUMN source_ready_manifest_sha256 CHAR(64),
    ADD CONSTRAINT fk_push_quality_dataset_revision_ready_source_v920
        FOREIGN KEY (
            source_ready_manifest_id, project_id, dataset_id,
            dataset_revision
        )
        REFERENCES push_quality_dataset_ready_manifests(
            id, project_id, dataset_id, revision
        )
        ON DELETE RESTRICT,
    ADD CONSTRAINT ck_push_quality_dataset_revision_ready_source_v920
        CHECK (
            (source_ready_manifest_id IS NULL
                AND source_ready_manifest_sha256 IS NULL)
            OR
            (source_ready_manifest_id IS NOT NULL
                AND source_ready_manifest_sha256 IS NOT NULL
                AND source_ready_manifest_sha256 ~ '^[0-9a-f]{64}$')
        );

CREATE UNIQUE INDEX uq_push_quality_dataset_revision_ready_source_v920
    ON push_quality_dataset_revisions(dataset_id, source_ready_manifest_id)
    WHERE source_ready_manifest_id IS NOT NULL;

ALTER TABLE push_quality_dataset_revision_items
    ADD COLUMN source_item_version_id UUID,
    ADD COLUMN source_input_snapshot JSONB,
    ADD COLUMN source_oracle_snapshot JSONB,
    ADD COLUMN source_input_sha256 CHAR(64),
    ADD COLUMN source_oracle_sha256 CHAR(64);

ALTER TABLE push_quality_dataset_revision_items
    ADD CONSTRAINT fk_push_quality_dataset_revision_item_source_version_v920
        FOREIGN KEY (
            source_item_version_id, project_id, dataset_id, item_id,
            item_revision
        )
        REFERENCES push_quality_dataset_item_versions(
            id, project_id, dataset_id, item_id, revision
        )
        ON DELETE RESTRICT,
    ADD CONSTRAINT ck_push_quality_dataset_revision_item_source_v920
        CHECK (
            (source_item_version_id IS NULL
                AND source_input_snapshot IS NULL
                AND source_oracle_snapshot IS NULL
                AND source_input_sha256 IS NULL
                AND source_oracle_sha256 IS NULL)
            OR
            (source_item_version_id IS NOT NULL
                AND source_input_snapshot IS NOT NULL
                AND source_oracle_snapshot IS NOT NULL
                AND source_input_sha256 IS NOT NULL
                AND source_oracle_sha256 IS NOT NULL
                AND jsonb_typeof(source_input_snapshot) = 'object'
                AND jsonb_typeof(source_oracle_snapshot) = 'object'
                AND source_input_sha256 ~ '^[0-9a-f]{64}$'
                AND source_oracle_sha256 ~ '^[0-9a-f]{64}$')
        );

CREATE FUNCTION push_quality_temporal_oracle_projection_v920(
    p_oracle JSONB
)
RETURNS JSONB
LANGUAGE plpgsql
IMMUTABLE
AS $$
DECLARE
    expectations JSONB;
    expectation JSONB;
BEGIN
    IF jsonb_typeof(p_oracle) <> 'object'
       OR p_oracle - ARRAY[
            'overallVerdict', 'evaluatorExpectations'
       ] <> '{}'::jsonb
       OR NOT (p_oracle ?& ARRAY[
            'overallVerdict', 'evaluatorExpectations'
       ])
       OR jsonb_typeof(p_oracle -> 'overallVerdict') <> 'string'
       OR p_oracle ->> 'overallVerdict' NOT IN (
            'PASS', 'WARN', 'REVIEW', 'BLOCK', 'ABSTAIN'
       )
       OR jsonb_typeof(p_oracle -> 'evaluatorExpectations') <> 'array'
       OR jsonb_array_length(p_oracle -> 'evaluatorExpectations') > 1 THEN
        RAISE EXCEPTION 'PUSH_DATASET_TEMPORAL_ORACLE_INVALID'
            USING ERRCODE = '23514';
    END IF;

    FOR expectation IN SELECT value
        FROM jsonb_array_elements(
            p_oracle -> 'evaluatorExpectations'
        ) AS entry(value)
    LOOP
        IF jsonb_typeof(expectation) <> 'object'
           OR expectation - ARRAY[
                'evaluatorCode', 'expectedDecision', 'expectedScore',
                'expectedFindingCodes', 'rationale'
           ] <> '{}'::jsonb
           OR NOT (expectation ?& ARRAY[
                'evaluatorCode', 'expectedDecision',
                'expectedFindingCodes'
           ])
           OR jsonb_typeof(expectation -> 'evaluatorCode') <> 'string'
           OR btrim(expectation ->> 'evaluatorCode') = ''
           OR (expectation ->> 'evaluatorCode') !~ '^[A-Z][A-Z0-9_]{1,119}$'
           OR jsonb_typeof(expectation -> 'expectedDecision') <> 'string'
           OR expectation ->> 'expectedDecision' NOT IN (
                'PASS', 'WARN', 'REVIEW', 'BLOCK', 'ABSTAIN'
           )
           OR jsonb_typeof(expectation -> 'expectedFindingCodes') <> 'array'
           OR (expectation ? 'expectedScore'
               AND expectation -> 'expectedScore' <> 'null'::jsonb
               AND (
                   jsonb_typeof(expectation -> 'expectedScore') <> 'object'
                   OR (expectation -> 'expectedScore') - ARRAY['min', 'max']
                       <> '{}'::jsonb
                   OR (expectation -> 'expectedScore' ? 'min'
                       AND jsonb_typeof(
                           expectation #> '{expectedScore,min}'
                       ) <> 'number')
                   OR (expectation -> 'expectedScore' ? 'max'
                       AND jsonb_typeof(
                           expectation #> '{expectedScore,max}'
                       ) <> 'number')
               )
               )
           OR (expectation ? 'rationale'
               AND expectation -> 'rationale' <> 'null'::jsonb
               AND jsonb_typeof(expectation -> 'rationale') <> 'string')
           OR EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     expectation -> 'expectedFindingCodes'
                 ) AS finding_codes(value)
                WHERE jsonb_typeof(finding_codes.value) <> 'string'
           ) THEN
            RAISE EXCEPTION 'PUSH_DATASET_TEMPORAL_ORACLE_INVALID'
                USING ERRCODE = '23514';
        END IF;
    END LOOP;

    SELECT COALESCE(
               jsonb_object_agg(
                   entry.value ->> 'evaluatorCode',
                   jsonb_strip_nulls(jsonb_build_object(
                       'decision', entry.value -> 'expectedDecision',
                       'minimumScore',
                           entry.value #> '{expectedScore,min}',
                       'maximumScore',
                           entry.value #> '{expectedScore,max}',
                       'findingCodes', COALESCE(
                           entry.value -> 'expectedFindingCodes', '[]'::jsonb
                       )
                   ))
               ),
               '{}'::jsonb
           )
      INTO expectations
      FROM jsonb_array_elements(
          p_oracle -> 'evaluatorExpectations'
      ) AS entry(value);

    RETURN jsonb_build_object(
        'overallVerdict', p_oracle -> 'overallVerdict',
        'evaluatorExpectations', expectations
    );
END;
$$;

CREATE FUNCTION push_quality_temporal_input_projection_v920(
    p_input JSONB
)
RETURNS JSONB
LANGUAGE sql
IMMUTABLE
AS $$
    SELECT jsonb_build_object(
        'title', p_input -> 'title',
        'body', p_input -> 'body',
        'locale', p_input -> 'locale',
        'platform', p_input -> 'platform',
        'campaignType', p_input -> 'campaignType',
        'id', p_input -> 'id',
        'insightTitle', p_input -> 'insightTitle',
        'insightDescription', p_input -> 'insightDescription',
        'subjectGroupKey', p_input -> 'subjectGroupKey',
        'sourceRunId', p_input -> 'sourceRunId',
        'artifactLocator', p_input -> 'artifactLocator',
        'campaignContext', p_input -> 'campaignContext'
    )
$$;

CREATE FUNCTION push_quality_temporal_revision_digest_v920(
    p_project_id UUID,
    p_dataset_id UUID,
    p_dataset_revision BIGINT,
    p_purpose VARCHAR,
    p_manifest_id UUID,
    p_manifest_sha256 CHAR(64),
    p_items JSONB
)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
AS $$
    SELECT encode(
        digest(
            convert_to(
                jsonb_build_object(
                    'projectId', p_project_id,
                    'datasetId', p_dataset_id,
                    'datasetRevision', p_dataset_revision,
                    'purpose', p_purpose,
                    'sourceReadyManifestId', p_manifest_id,
                    'sourceReadyManifestSha256', p_manifest_sha256,
                    'items', p_items
                )::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    )::CHAR(64)
$$;

CREATE FUNCTION guard_push_quality_dataset_revision_manifest_v920()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    manifest_sha256 CHAR(64);
    manifest_item_count INTEGER;
BEGIN
    IF NEW.source_ready_manifest_id IS NULL THEN
        RETURN NEW;
    END IF;

    SELECT manifest.manifest_sha256, manifest.item_count
      INTO manifest_sha256, manifest_item_count
      FROM push_quality_dataset_ready_manifests manifest
     WHERE manifest.id = NEW.source_ready_manifest_id
       AND manifest.project_id = NEW.project_id
       AND manifest.dataset_id = NEW.dataset_id
       AND manifest.revision = NEW.dataset_revision;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'PUSH_DATASET_READY_MANIFEST_SOURCE_CONFLICT'
            USING ERRCODE = '23514';
    END IF;

    IF manifest_sha256 IS DISTINCT FROM NEW.source_ready_manifest_sha256
       OR manifest_item_count IS DISTINCT FROM NEW.item_count THEN
        RAISE EXCEPTION 'PUSH_DATASET_READY_MANIFEST_SOURCE_CONFLICT'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_revision_manifest_v920
    BEFORE INSERT ON push_quality_dataset_revisions
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_revision_manifest_v920();

CREATE FUNCTION guard_push_quality_dataset_revision_item_source_v920()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    revision_manifest_id UUID;
    manifest_item_row RECORD;
BEGIN
    SELECT source_ready_manifest_id
      INTO revision_manifest_id
      FROM push_quality_dataset_revisions
     WHERE id = NEW.revision_id
       AND project_id = NEW.project_id
       AND dataset_id = NEW.dataset_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'PUSH_DATASET_REVISION_NOT_FOUND'
            USING ERRCODE = '23503';
    END IF;

    IF NEW.source_item_version_id IS NULL THEN
        IF revision_manifest_id IS NOT NULL THEN
            RAISE EXCEPTION 'PUSH_DATASET_REVISION_SOURCE_ITEM_REQUIRED'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    IF revision_manifest_id IS NULL THEN
        RAISE EXCEPTION 'PUSH_DATASET_REVISION_SOURCE_MANIFEST_REQUIRED'
            USING ERRCODE = '23514';
    END IF;

    SELECT manifest_item.item_version_id,
           manifest_item.item_revision,
           manifest_item.input_sha256,
           manifest_item.oracle_sha256,
           manifest_item.final_label_status
      INTO manifest_item_row
      FROM push_quality_dataset_ready_manifest_items manifest_item
     WHERE manifest_item.manifest_id = revision_manifest_id
       AND manifest_item.project_id = NEW.project_id
       AND manifest_item.dataset_id = NEW.dataset_id
       AND manifest_item.ordinal = NEW.ordinal
       AND manifest_item.item_id = NEW.item_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'PUSH_DATASET_READY_MANIFEST_ITEM_SOURCE_CONFLICT'
            USING ERRCODE = '23514';
    END IF;

    IF manifest_item_row.item_version_id
            IS DISTINCT FROM NEW.source_item_version_id
       OR manifest_item_row.item_revision
            IS DISTINCT FROM NEW.item_revision
       OR manifest_item_row.input_sha256
            IS DISTINCT FROM NEW.source_input_sha256
       OR manifest_item_row.oracle_sha256
            IS DISTINCT FROM NEW.source_oracle_sha256
       OR manifest_item_row.final_label_status
            IS DISTINCT FROM NEW.label_status
       OR NOT EXISTS (
            SELECT 1
              FROM push_quality_dataset_item_versions version
             WHERE version.id = NEW.source_item_version_id
               AND version.project_id = NEW.project_id
               AND version.dataset_id = NEW.dataset_id
               AND version.item_id = NEW.item_id
               AND version.revision = NEW.item_revision
               AND version.input_payload = NEW.source_input_snapshot
               AND version.oracle_payload = NEW.source_oracle_snapshot
               AND version.input_sha256 = NEW.source_input_sha256
               AND version.oracle_sha256 = NEW.source_oracle_sha256
               AND version.label_status = NEW.label_status
               AND NEW.input_snapshot =
                   push_quality_temporal_input_projection_v920(
                       version.input_payload
                   )
               AND NEW.oracle_snapshot =
                   push_quality_temporal_oracle_projection_v920(
                       version.oracle_payload
                   )
       ) THEN
        RAISE EXCEPTION 'PUSH_DATASET_READY_MANIFEST_ITEM_SOURCE_CONFLICT'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_revision_item_source_v920
    BEFORE INSERT ON push_quality_dataset_revision_items
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_revision_item_source_v920();

CREATE FUNCTION guard_push_quality_dataset_revision_digest_v920()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    revision_row RECORD;
    revision_id UUID;
    item_count INTEGER;
    calculated_digest CHAR(64);
BEGIN
    IF TG_TABLE_NAME = 'push_quality_dataset_revisions' THEN
        revision_id := NEW.id;
    ELSE
        revision_id := NEW.revision_id;
    END IF;
    SELECT revision_header.id,
           revision_header.project_id,
           revision_header.dataset_id,
           revision_header.dataset_revision,
           revision_header.purpose,
           revision_header.item_count AS expected_item_count,
           revision_header.content_sha256,
           revision_header.source_ready_manifest_id,
           revision_header.source_ready_manifest_sha256
      INTO revision_row
      FROM push_quality_dataset_revisions revision_header
     WHERE revision_header.id = revision_id;

    IF NOT FOUND THEN
        RETURN NULL;
    END IF;
    IF revision_row.source_ready_manifest_id IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT count(*)::INTEGER,
           push_quality_temporal_revision_digest_v920(
               revision_row.project_id,
               revision_row.dataset_id,
               revision_row.dataset_revision,
               revision_row.purpose,
               revision_row.source_ready_manifest_id,
               revision_row.source_ready_manifest_sha256,
               COALESCE(
                   jsonb_agg(
                       jsonb_build_object(
                           'ordinal', item.ordinal,
                           'itemId', item.item_id,
                           'sourceItemVersionId',
                               item.source_item_version_id,
                           'itemRevision', item.item_revision,
                           'itemName', item.item_name,
                           'inputSnapshot', item.input_snapshot,
                           'oracleSnapshot', item.oracle_snapshot,
                           'sourceInputSnapshot',
                               item.source_input_snapshot,
                           'sourceOracleSnapshot',
                               item.source_oracle_snapshot,
                           'sourceInputSha256', item.source_input_sha256,
                           'sourceOracleSha256', item.source_oracle_sha256,
                           'labelStatus', item.label_status
                       ) ORDER BY item.ordinal
                   ),
                   '[]'::jsonb
               )
           )
      INTO item_count, calculated_digest
      FROM push_quality_dataset_revision_items item
     WHERE item.revision_id = revision_row.id
       AND item.project_id = revision_row.project_id
       AND item.dataset_id = revision_row.dataset_id;

    IF item_count IS DISTINCT FROM revision_row.expected_item_count
       OR calculated_digest IS DISTINCT FROM revision_row.content_sha256 THEN
        RAISE EXCEPTION 'PUSH_DATASET_REVISION_SNAPSHOT_DIGEST_CONFLICT'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_quality_dataset_revision_digest_v920
    AFTER INSERT ON push_quality_dataset_revision_items
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_revision_digest_v920();

CREATE CONSTRAINT TRIGGER trg_push_quality_dataset_revision_header_digest_v920
    AFTER INSERT ON push_quality_dataset_revisions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_dataset_revision_digest_v920();

COMMENT ON COLUMN push_quality_dataset_revisions.source_ready_manifest_id IS
    'Exact immutable ready-manifest source for a temporal dataset revision; NULL only for legacy frozen revisions.';
COMMENT ON COLUMN push_quality_dataset_revision_items.source_oracle_snapshot IS
    'Full immutable temporal oracle payload, including fields not needed by the legacy runtime projection.';
