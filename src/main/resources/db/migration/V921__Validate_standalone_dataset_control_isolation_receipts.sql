-- V919 receipt issuance is allowed only for exact, reviewed V920 temporal
-- revisions. The trigger validates immutable lineage and metadata integrity;
-- the full project census itself is computed by the trusted server-side
-- overlap provider in the same REPEATABLE READ transaction.

CREATE FUNCTION push_quality_dataset_control_canonical_json_v921(
    p_json JSONB
)
RETURNS TEXT
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $$
DECLARE
    kind TEXT := jsonb_typeof(p_json);
    result TEXT;
BEGIN
    IF kind = 'object' THEN
        SELECT '{' || COALESCE(
            string_agg(
                to_json(normalize(entry.key, NFC))::TEXT || ':' ||
                    push_quality_dataset_control_canonical_json_v921(
                        entry.value
                    ),
                ',' ORDER BY normalize(entry.key, NFC) COLLATE "C"
            ),
            ''
        ) || '}'
          INTO result
          FROM jsonb_each(p_json) AS entry(key, value);
        RETURN result;
    ELSIF kind = 'array' THEN
        SELECT '[' || COALESCE(
            string_agg(
                push_quality_dataset_control_canonical_json_v921(entry.value),
                ',' ORDER BY entry.ordinality
            ),
            ''
        ) || ']'
          INTO result
          FROM jsonb_array_elements(p_json) WITH ORDINALITY
               AS entry(value, ordinality);
        RETURN result;
    ELSIF kind = 'string' THEN
        RETURN to_json(normalize(p_json #>> '{}', NFC))::TEXT;
    ELSIF kind = 'number' THEN
        RETURN trim_scale((p_json #>> '{}')::NUMERIC)::TEXT;
    ELSE
        RETURN p_json::TEXT;
    END IF;
END;
$$;

CREATE FUNCTION validate_push_quality_dataset_control_isolation_v921()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    evidence JSONB := NEW.audit_evidence;
    scope_row RECORD;
    version_number INTEGER;
    coordinate_binding_count INTEGER;
    selected_binding_count INTEGER;
    revision_item_count INTEGER;
    exact_reviewed_item_count INTEGER;
    first_ordinal INTEGER;
    last_ordinal INTEGER;
    actor_facts JSONB;
    expected_actor_hash TEXT;
    expected_binding_hash TEXT;
    expected_evidence_hash TEXT;
    allowed_keys TEXT[] := ARRAY[
        'schemaVersion', 'projectId', 'profilePublicationId',
        'controlDatasetId', 'controlRevisionId', 'sourceCutoffAt',
        'sourceCount', 'referenceCount', 'comparableReferenceCount',
        'inputHash', 'bindingHash', 'referenceScopeHash',
        'analysisVersion', 'normalizationVersion', 'semanticVersion',
        'templateVersion', 'nearMatchThreshold', 'checks', 'status',
        'containsSourceContent', 'datasetId', 'datasetContentSha256',
        'sourceReadyManifestId', 'sourceReadyManifestSha256',
        'evaluatorCode', 'evaluatorVersionId', 'evaluatorVersionNumber',
        'reviewedItemCount', 'actorSeparationSha256',
        'bindingCanonicalizerVersion', 'sourceSnapshotSemantics'
    ];
BEGIN
    SELECT dataset.project_id,
           dataset.purpose AS dataset_purpose,
           dataset.status AS dataset_status,
           revision.purpose AS revision_purpose,
           revision.contamination_status,
           revision.item_count,
           revision.content_sha256,
           revision.dataset_revision,
           revision.created_at AS revision_created_at,
           revision.source_ready_manifest_id,
           revision.source_ready_manifest_sha256,
           manifest.purpose AS manifest_purpose,
           manifest.revision AS manifest_revision,
           manifest.manifest_sha256,
           manifest.item_count AS manifest_item_count,
           manifest.target_evaluator_code,
           manifest.anchor_evaluator_version_id,
           manifest.published_at
      INTO scope_row
      FROM push_quality_datasets dataset
      JOIN push_quality_dataset_revisions revision
        ON revision.dataset_id = dataset.id
       AND revision.project_id = dataset.project_id
      JOIN push_quality_dataset_ready_manifests manifest
        ON manifest.id = revision.source_ready_manifest_id
       AND manifest.project_id = revision.project_id
       AND manifest.dataset_id = revision.dataset_id
       AND manifest.revision = revision.dataset_revision
       AND manifest.manifest_sha256 =
           revision.source_ready_manifest_sha256
     WHERE dataset.id = NEW.dataset_id
       AND dataset.project_id = NEW.project_id
       AND revision.id = NEW.revision_id;

    IF NOT FOUND
       OR scope_row.dataset_purpose IS DISTINCT FROM 'HELD_OUT'
       OR scope_row.dataset_status IS DISTINCT FROM 'ACTIVE'
       OR scope_row.revision_purpose IS DISTINCT FROM 'HELD_OUT'
       OR scope_row.contamination_status IS DISTINCT FROM 'CLEAN'
       OR scope_row.item_count < 120
       OR scope_row.item_count IS DISTINCT FROM NEW.reviewed_item_count
       OR scope_row.content_sha256 IS DISTINCT FROM NEW.content_sha256
       OR scope_row.source_ready_manifest_id IS DISTINCT FROM
            NEW.source_ready_manifest_id
       OR scope_row.source_ready_manifest_sha256 IS DISTINCT FROM
            NEW.source_ready_manifest_sha256
       OR scope_row.manifest_purpose IS DISTINCT FROM 'HELD_OUT'
       OR scope_row.manifest_revision IS DISTINCT FROM
            scope_row.dataset_revision
       OR scope_row.manifest_sha256 IS DISTINCT FROM
            NEW.source_ready_manifest_sha256
       OR scope_row.manifest_item_count IS DISTINCT FROM scope_row.item_count
       OR scope_row.target_evaluator_code IS DISTINCT FROM NEW.evaluator_code
       OR scope_row.anchor_evaluator_version_id IS DISTINCT FROM
            NEW.evaluator_version_id
       OR scope_row.revision_created_at > NEW.source_cutoff_at
       OR scope_row.published_at > NEW.source_cutoff_at
       OR NEW.source_cutoff_at > NEW.issued_at THEN
        RAISE EXCEPTION
            'PUSH_DATASET_CONTROL_ISOLATION_TEMPORAL_LINEAGE_INVALID'
            USING ERRCODE = '23514';
    END IF;

    SELECT version.version_number
      INTO version_number
      FROM push_evaluator_template_versions version
     WHERE version.id = NEW.evaluator_version_id
       AND version.evaluator_code = NEW.evaluator_code;
    IF NOT FOUND OR version_number IS DISTINCT FROM
        NEW.evaluator_version_number THEN
        RAISE EXCEPTION
            'PUSH_DATASET_CONTROL_ISOLATION_EVALUATOR_VERSION_INVALID'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)::INTEGER,
           count(*) FILTER (WHERE binding.value =
               NEW.binding_canonical_json::JSONB)::INTEGER
      INTO coordinate_binding_count, selected_binding_count
      FROM push_evaluator_profile_publications publication
      CROSS JOIN LATERAL jsonb_array_elements(
          publication.evaluator_bindings_json
      ) AS binding(value)
     WHERE publication.id = NEW.profile_publication_id
       AND publication.project_id = NEW.project_id
       AND binding.value ->> 'evaluatorCode' = NEW.evaluator_code
       AND binding.value ->> 'evaluatorVersionId' =
            NEW.evaluator_version_id::TEXT
       AND (binding.value ->> 'evaluatorVersion')::INTEGER =
            NEW.evaluator_version_number;
    IF coordinate_binding_count IS DISTINCT FROM 1
       OR selected_binding_count IS DISTINCT FROM 1 THEN
        RAISE EXCEPTION
            'PUSH_DATASET_CONTROL_ISOLATION_PUBLICATION_BINDING_INVALID'
            USING ERRCODE = '23514';
    END IF;

    expected_binding_hash := encode(digest(convert_to(
        push_quality_dataset_control_canonical_json_v921(
            NEW.binding_canonical_json::JSONB
        ), 'UTF8'), 'sha256'), 'hex');
    expected_evidence_hash := encode(digest(convert_to(
        push_quality_dataset_control_canonical_json_v921(evidence), 'UTF8'
    ), 'sha256'), 'hex');
    IF expected_binding_hash IS DISTINCT FROM NEW.binding_sha256
       OR expected_evidence_hash IS DISTINCT FROM NEW.evidence_sha256
       OR NEW.audit_evidence_canonical_json::JSONB IS DISTINCT FROM evidence
       OR push_quality_dataset_control_canonical_json_v921(
            NEW.binding_canonical_json::JSONB
          ) IS DISTINCT FROM NEW.binding_canonical_json
       OR push_quality_dataset_control_canonical_json_v921(evidence)
            IS DISTINCT FROM NEW.audit_evidence_canonical_json THEN
        RAISE EXCEPTION
            'PUSH_DATASET_CONTROL_ISOLATION_CANONICAL_HASH_INVALID'
            USING ERRCODE = '23514';
    END IF;

    IF jsonb_typeof(evidence) IS DISTINCT FROM 'object'
       OR evidence - allowed_keys <> '{}'::JSONB
       OR NOT (evidence ?& allowed_keys)
       OR jsonb_typeof(evidence -> 'schemaVersion') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'projectId') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'profilePublicationId') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'controlDatasetId') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'controlRevisionId') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'datasetId') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'datasetContentSha256') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'sourceReadyManifestId') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'sourceReadyManifestSha256') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'evaluatorCode') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'evaluatorVersionId') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'evaluatorVersionNumber') IS DISTINCT FROM 'number'
       OR jsonb_typeof(evidence -> 'bindingHash') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'referenceScopeHash') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'actorSeparationSha256') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'sourceCount') IS DISTINCT FROM 'number'
       OR jsonb_typeof(evidence -> 'reviewedItemCount') IS DISTINCT FROM 'number'
       OR jsonb_typeof(evidence -> 'referenceCount') IS DISTINCT FROM 'number'
       OR jsonb_typeof(evidence -> 'comparableReferenceCount') IS DISTINCT FROM 'number'
       OR jsonb_typeof(evidence -> 'inputHash') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'analysisVersion') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'normalizationVersion') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'semanticVersion') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'templateVersion') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'nearMatchThreshold') IS DISTINCT FROM 'number'
       OR jsonb_typeof(evidence -> 'checks') IS DISTINCT FROM 'array'
       OR jsonb_typeof(evidence -> 'status') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'containsSourceContent') IS DISTINCT FROM 'boolean'
       OR jsonb_typeof(evidence -> 'bindingCanonicalizerVersion') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'sourceSnapshotSemantics') IS DISTINCT FROM 'string'
       OR jsonb_typeof(evidence -> 'sourceCutoffAt') IS DISTINCT FROM 'string'
       OR evidence ->> 'schemaVersion' IS DISTINCT FROM
            'push-dataset-independent-control-isolation-v1'
       OR evidence ->> 'projectId' IS DISTINCT FROM NEW.project_id::TEXT
       OR evidence ->> 'profilePublicationId' IS DISTINCT FROM
            NEW.profile_publication_id::TEXT
       OR evidence ->> 'controlDatasetId' IS DISTINCT FROM NEW.dataset_id::TEXT
       OR evidence ->> 'controlRevisionId' IS DISTINCT FROM NEW.revision_id::TEXT
       OR evidence ->> 'datasetId' IS DISTINCT FROM NEW.dataset_id::TEXT
       OR evidence ->> 'datasetContentSha256' IS DISTINCT FROM
            NEW.content_sha256::TEXT
       OR evidence ->> 'sourceReadyManifestId' IS DISTINCT FROM
            NEW.source_ready_manifest_id::TEXT
       OR evidence ->> 'sourceReadyManifestSha256' IS DISTINCT FROM
            NEW.source_ready_manifest_sha256::TEXT
       OR evidence ->> 'evaluatorCode' IS DISTINCT FROM NEW.evaluator_code
       OR evidence ->> 'evaluatorVersionId' IS DISTINCT FROM
            NEW.evaluator_version_id::TEXT
       OR evidence ->> 'evaluatorVersionNumber' IS DISTINCT FROM
            NEW.evaluator_version_number::TEXT
       OR evidence ->> 'bindingHash' IS DISTINCT FROM NEW.binding_sha256::TEXT
       OR evidence ->> 'referenceScopeHash' IS DISTINCT FROM
            NEW.reference_scope_sha256::TEXT
       OR evidence ->> 'actorSeparationSha256' IS DISTINCT FROM
            NEW.actor_separation_sha256::TEXT
       OR evidence ->> 'sourceCount' IS DISTINCT FROM
            scope_row.item_count::TEXT
       OR evidence ->> 'reviewedItemCount' IS DISTINCT FROM
            NEW.reviewed_item_count::TEXT
       OR evidence ->> 'referenceCount' IS DISTINCT FROM
            NEW.reference_count::TEXT
       OR evidence ->> 'comparableReferenceCount' IS DISTINCT FROM
            NEW.comparable_reference_count::TEXT
       OR evidence ->> 'referenceCount' !~ '^[0-9]+$'
       OR evidence ->> 'comparableReferenceCount' !~ '^[0-9]+$'
       OR (evidence ->> 'comparableReferenceCount')::BIGINT >
            (evidence ->> 'referenceCount')::BIGINT
       OR evidence ->> 'inputHash' !~ '^[0-9a-f]{64}$'
       OR evidence ->> 'status' IS DISTINCT FROM 'PASSED'
       OR evidence -> 'containsSourceContent' IS DISTINCT FROM 'false'::JSONB
       OR evidence -> 'checks' IS DISTINCT FROM
            '["EXACT","NORMALIZED","SEMANTIC","TEMPLATE","NEAR"]'::JSONB
       OR evidence ->> 'analysisVersion' IS DISTINCT FROM
            'project-wide-evaluator-consumed-input-isolation-v1'
       OR evidence ->> 'normalizationVersion' IS DISTINCT FROM
            'push-golden-overlap-normalization-v1'
       OR evidence ->> 'semanticVersion' IS DISTINCT FROM
            'push-golden-semantic-bag-v1'
       OR evidence ->> 'templateVersion' IS DISTINCT FROM
            'push-golden-template-family-v1'
       OR evidence -> 'nearMatchThreshold' IS DISTINCT FROM '0.85'::JSONB
       OR evidence ->> 'bindingCanonicalizerVersion' IS DISTINCT FROM
            'push-evaluator-quality-canonical-json-v1'
       OR evidence ->> 'sourceSnapshotSemantics' IS DISTINCT FROM
            'PG_REPEATABLE_READ_STATEMENT_SNAPSHOT'
       OR evidence ->> 'referenceScopeHash' !~ '^[0-9a-f]{64}$'
       OR evidence ->> 'actorSeparationSha256' !~ '^[0-9a-f]{64}$'
       OR evidence ->> 'datasetContentSha256' !~ '^[0-9a-f]{64}$'
       OR evidence ->> 'sourceReadyManifestSha256' !~ '^[0-9a-f]{64}$'
       OR evidence ->> 'bindingHash' !~ '^[0-9a-f]{64}$'
       OR evidence ->> 'evaluatorVersionNumber' !~ '^[1-9][0-9]*$'
       OR (evidence ->> 'sourceCutoffAt')::TIMESTAMPTZ IS DISTINCT FROM
            NEW.source_cutoff_at THEN
        RAISE EXCEPTION
            'PUSH_DATASET_CONTROL_ISOLATION_EVIDENCE_INVALID'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)::INTEGER,
           count(*) FILTER (WHERE
               manifest_item.manifest_id IS NOT NULL
               AND manifest_item.item_version_id =
                    revision_item.source_item_version_id
               AND manifest_item.item_revision = revision_item.item_revision
               AND manifest_item.input_sha256 =
                    revision_item.source_input_sha256
               AND manifest_item.oracle_sha256 =
                    revision_item.source_oracle_sha256
               AND manifest_item.final_label_status =
                    revision_item.label_status
               AND version.id = revision_item.source_item_version_id
               AND version.project_id = revision_item.project_id
               AND version.dataset_id = revision_item.dataset_id
               AND version.item_id = revision_item.item_id
               AND version.revision = revision_item.item_revision
               AND version.input_payload =
                    revision_item.source_input_snapshot
               AND version.oracle_payload =
                    revision_item.source_oracle_snapshot
               AND version.input_sha256 = revision_item.source_input_sha256
               AND version.oracle_sha256 = revision_item.source_oracle_sha256
               AND version.label_status = revision_item.label_status
               AND revision_item.input_snapshot =
                    push_quality_temporal_input_projection_v920(
                        version.input_payload
                    )
               AND revision_item.oracle_snapshot =
                    push_quality_temporal_oracle_projection_v920(
                        version.oracle_payload
                    )
               AND version.valid_from_revision <= scope_row.manifest_revision
               AND (version.valid_to_revision IS NULL
                    OR version.valid_to_revision > scope_row.manifest_revision)
               AND version.label_status IN ('REVIEWED', 'ADJUDICATED')
               AND manifest_item.final_label_status IN ('REVIEWED', 'ADJUDICATED')
               AND version.labeled_by IS NOT NULL
               AND version.reviewed_by IS NOT NULL
               AND version.labeled_by <> version.reviewed_by
               AND (
                    version.label_status = 'REVIEWED'
                    AND version.review_state = 'APPROVED'
                    AND version.adjudication_state = 'NOT_REQUIRED'
                    AND version.adjudicated_by IS NULL
                    OR version.label_status = 'ADJUDICATED'
                    AND version.review_state = 'CONFLICT'
                    AND version.adjudication_state = 'RESOLVED'
                    AND version.adjudicated_by IS NOT NULL
                    AND version.adjudicated_by <> version.labeled_by
                    AND version.adjudicated_by <> version.reviewed_by
               )
               AND jsonb_typeof(version.oracle_payload
                    -> 'evaluatorExpectations') = 'array'
               AND jsonb_array_length(version.oracle_payload
                    -> 'evaluatorExpectations') = 1
               AND version.oracle_payload
                    #>> '{evaluatorExpectations,0,evaluatorCode}' =
                    NEW.evaluator_code
           ),
           min(revision_item.ordinal), max(revision_item.ordinal),
           COALESCE(jsonb_agg(jsonb_build_object(
               'ordinal', revision_item.ordinal,
               'itemId', revision_item.item_id,
               'labeledBy', version.labeled_by,
               'reviewedBy', version.reviewed_by,
               'adjudicatedBy', version.adjudicated_by
           ) ORDER BY revision_item.ordinal), '[]'::JSONB)
      INTO revision_item_count, exact_reviewed_item_count,
           first_ordinal, last_ordinal, actor_facts
      FROM push_quality_dataset_revision_items revision_item
      LEFT JOIN push_quality_dataset_ready_manifest_items manifest_item
        ON manifest_item.manifest_id = NEW.source_ready_manifest_id
       AND manifest_item.project_id = revision_item.project_id
       AND manifest_item.dataset_id = revision_item.dataset_id
       AND manifest_item.item_id = revision_item.item_id
       AND manifest_item.ordinal = revision_item.ordinal
      LEFT JOIN push_quality_dataset_item_versions version
        ON version.id = revision_item.source_item_version_id
     WHERE revision_item.project_id = NEW.project_id
       AND revision_item.dataset_id = NEW.dataset_id
       AND revision_item.revision_id = NEW.revision_id;

    expected_actor_hash := encode(digest(convert_to(
        push_quality_dataset_control_canonical_json_v921(actor_facts),
        'UTF8'
    ), 'sha256'), 'hex');
    IF revision_item_count IS DISTINCT FROM scope_row.item_count
       OR exact_reviewed_item_count IS DISTINCT FROM scope_row.item_count
       OR first_ordinal IS DISTINCT FROM 1
       OR last_ordinal IS DISTINCT FROM scope_row.item_count
       OR expected_actor_hash IS DISTINCT FROM NEW.actor_separation_sha256 THEN
        RAISE EXCEPTION
            'PUSH_DATASET_CONTROL_ISOLATION_REVIEWED_ITEMS_INVALID'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_control_isolation_validate_v921
    BEFORE INSERT ON push_quality_dataset_control_isolation_receipts_v919
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_dataset_control_isolation_v921();

REVOKE ALL ON TABLE push_quality_dataset_control_isolation_receipts_v919
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    push_quality_dataset_control_canonical_json_v921(JSONB),
    validate_push_quality_dataset_control_isolation_v921()
    FROM PUBLIC;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;
    GRANT SELECT, INSERT ON TABLE
        push_quality_dataset_control_isolation_receipts_v919 TO qa_runtime;
    GRANT EXECUTE ON FUNCTION
        push_quality_dataset_control_canonical_json_v921(JSONB)
        TO qa_runtime;
    REVOKE UPDATE, DELETE, TRUNCATE ON TABLE
        push_quality_dataset_control_isolation_receipts_v919 FROM qa_runtime;
END
$$;

COMMENT ON FUNCTION validate_push_quality_dataset_control_isolation_v921() IS
    'Enforces exact temporal lineage, evaluated publication binding, reviewed item snapshots, and metadata-only evidence before a CLEAN receipt is inserted.';
