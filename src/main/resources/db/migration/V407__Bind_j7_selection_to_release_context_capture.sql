-- J7 selection provenance hardening.
--
-- V402 proves an exact release-candidate context and six immutable source-run
-- selections. V396 used to accept equivalent-looking values without retaining
-- a database relationship to that capture. This migration makes the
-- relationship mandatory for every new selection while deliberately leaving
-- legacy unbound rows unreadable by the hardened application query.

ALTER TABLE agent_j7_release_context_captures
    ADD CONSTRAINT uq_agent_j7_capture_exact_selection_binding UNIQUE (
        capture_id, workspace_id, candidate_artifact_id, quality_artifact_id,
        source_revision, as_of
    );

ALTER TABLE agent_release_evidence_selections
    ADD CONSTRAINT uq_agent_release_selection_exact_capture_binding UNIQUE (
        selection_id, workspace_id, candidate_artifact_id, evidence_artifact_id,
        source_revision, as_of
    );

ALTER TABLE agent_j7_release_context_source_runs
    ADD CONSTRAINT uq_agent_j7_capture_source_run_proof UNIQUE (
        capture_id, journey_source, source_run_id, run_receipt_set_hash
    );

ALTER TABLE agent_release_evidence_selection_runs
    ADD CONSTRAINT uq_agent_release_selection_source_run UNIQUE (
        selection_id, journey_source, source_run_id
    );

CREATE TABLE agent_release_evidence_selection_capture_bindings
(
    selection_id          UUID                     PRIMARY KEY,
    capture_id            UUID                     NOT NULL UNIQUE,
    workspace_id          UUID                     NOT NULL,
    candidate_artifact_id UUID                     NOT NULL,
    quality_artifact_id   UUID                     NOT NULL,
    source_revision       VARCHAR(64)              NOT NULL,
    as_of                 TIMESTAMP WITH TIME ZONE NOT NULL,
    selection_hash        CHAR(64)                 NOT NULL,
    capture_request_hash  CHAR(64)                 NOT NULL,
    binding_hash          CHAR(64)                 NOT NULL UNIQUE,
    bound_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT fk_agent_release_selection_capture_exact_selection
        FOREIGN KEY (
            selection_id, workspace_id, candidate_artifact_id,
            quality_artifact_id, source_revision, as_of
        ) REFERENCES agent_release_evidence_selections(
            selection_id, workspace_id, candidate_artifact_id,
            evidence_artifact_id, source_revision, as_of
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_agent_release_selection_capture_exact_capture
        FOREIGN KEY (
            capture_id, workspace_id, candidate_artifact_id,
            quality_artifact_id, source_revision, as_of
        ) REFERENCES agent_j7_release_context_captures(
            capture_id, workspace_id, candidate_artifact_id,
            quality_artifact_id, source_revision, as_of
        ) ON DELETE RESTRICT,
    CONSTRAINT chk_agent_release_selection_capture_hashes CHECK (
        source_revision ~ '^(?:[0-9a-f]{40}|[0-9a-f]{64})$'
        AND selection_hash ~ '^[0-9a-f]{64}$'
        AND capture_request_hash ~ '^[0-9a-f]{64}$'
        AND binding_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT uq_agent_release_selection_capture_pair UNIQUE (selection_id, capture_id)
);

CREATE TABLE agent_release_evidence_selection_capture_runs
(
    selection_id         UUID                     NOT NULL,
    capture_id           UUID                     NOT NULL,
    journey_source       VARCHAR(40)              NOT NULL,
    source_run_id        UUID                     NOT NULL,
    run_receipt_set_hash CHAR(64)                 NOT NULL,
    bound_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (selection_id, journey_source),
    UNIQUE (capture_id, journey_source),
    CONSTRAINT fk_agent_release_selection_capture_run_parent
        FOREIGN KEY (selection_id, capture_id)
            REFERENCES agent_release_evidence_selection_capture_bindings(
                selection_id, capture_id
            ) ON DELETE RESTRICT,
    CONSTRAINT fk_agent_release_selection_capture_run_selected
        FOREIGN KEY (selection_id, journey_source, source_run_id)
            REFERENCES agent_release_evidence_selection_runs(
                selection_id, journey_source, source_run_id
            ) ON DELETE RESTRICT,
    CONSTRAINT fk_agent_release_selection_capture_run_captured
        FOREIGN KEY (
            capture_id, journey_source, source_run_id, run_receipt_set_hash
        ) REFERENCES agent_j7_release_context_source_runs(
            capture_id, journey_source, source_run_id, run_receipt_set_hash
        ) ON DELETE RESTRICT,
    CONSTRAINT chk_agent_release_selection_capture_run_hash CHECK (
        run_receipt_set_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE INDEX idx_agent_release_selection_capture_lookup
    ON agent_release_evidence_selection_capture_bindings(
        workspace_id, source_revision, as_of, capture_id
    );

ALTER FUNCTION register_agent_release_evidence_selection(
    UUID, UUID, UUID, UUID, VARCHAR, UUID, UUID, VARCHAR, VARCHAR,
    VARCHAR, VARCHAR, VARCHAR, TIMESTAMP WITH TIME ZONE, UUID, VARCHAR,
    UUID, VARCHAR, JSONB
) RENAME TO register_agent_release_evidence_selection_v396_unbound;

REVOKE ALL ON FUNCTION register_agent_release_evidence_selection_v396_unbound(
    UUID, UUID, UUID, UUID, VARCHAR, UUID, UUID, VARCHAR, VARCHAR,
    VARCHAR, VARCHAR, VARCHAR, TIMESTAMP WITH TIME ZONE, UUID, VARCHAR,
    UUID, VARCHAR, JSONB
) FROM PUBLIC;

CREATE OR REPLACE FUNCTION register_agent_release_evidence_selection(
    p_selection_id UUID, p_workspace_id UUID, p_release_run_id UUID,
    p_release_step_id UUID, p_tenant_id VARCHAR, p_project_id UUID,
    p_session_id UUID, p_release_id VARCHAR, p_release_version VARCHAR,
    p_candidate_id VARCHAR, p_environment VARCHAR, p_source_revision VARCHAR,
    p_as_of TIMESTAMP WITH TIME ZONE, p_candidate_artifact_id UUID,
    p_candidate_artifact_hash VARCHAR, p_evidence_artifact_id UUID,
    p_evidence_artifact_hash VARCHAR, p_runs JSONB
)
RETURNS TABLE(
    stored_selection_id UUID, stored_task_board_id UUID, stored_task_id UUID,
    stored_selection_hash CHAR(64), created_new BOOLEAN
)
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
DECLARE
    exact_capture agent_j7_release_context_captures%ROWTYPE;
    registered RECORD;
    existing_binding agent_release_evidence_selection_capture_bindings%ROWTYPE;
    calculated_binding_hash CHAR(64);
    inserted_run_count INTEGER;
BEGIN
    IF p_runs IS NULL OR jsonb_typeof(p_runs) <> 'object' THEN
        RAISE EXCEPTION 'J7 selection requires the exact V402 capture'
            USING ERRCODE = '22023';
    END IF;

    IF (SELECT array_agg(key ORDER BY key) FROM jsonb_object_keys(p_runs) key)
          <> ARRAY['J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST',
                   'J4_EXPLORATORY_UI','J5_SECURITY','J6_TEST_DATA']::TEXT[]
       OR EXISTS (
           SELECT 1
           FROM jsonb_each(p_runs) requested
           WHERE jsonb_typeof(requested.value) <> 'string'
              OR NOT (requested.value #>> '{}') ~
                 '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$'
       )
       OR (SELECT COUNT(DISTINCT requested.value #>> '{}')
           FROM jsonb_each(p_runs) requested) <> 6 THEN
        RAISE EXCEPTION 'J7 selection source runs must be six distinct UUIDs with exact journey keys'
            USING ERRCODE = '22023';
    END IF;

    SELECT capture.* INTO exact_capture
    FROM agent_j7_release_context_captures capture
    JOIN agent_task_workspace_execution_artifacts candidate
      ON candidate.artifact_id = capture.candidate_artifact_id
     AND candidate.workspace_id = capture.workspace_id
     AND candidate.run_id = capture.run_id
     AND candidate.step_id = capture.candidate_step_id
     AND candidate.task_id = capture.candidate_task_id
     AND candidate.tenant_id = capture.tenant_id
     AND candidate.project_id = capture.project_id
     AND candidate.session_id = capture.session_id
     AND candidate.artifact_type = 'qa.context.release-candidate'
    JOIN agent_task_workspace_step_receipts candidate_receipt
      ON candidate_receipt.receipt_id = capture.candidate_receipt_id
     AND candidate_receipt.run_id = capture.run_id
     AND candidate_receipt.step_id = capture.candidate_step_id
     AND candidate_receipt.task_id = capture.candidate_task_id
     AND candidate_receipt.outcome = 'SUCCEEDED'
     AND candidate_receipt.exit_code = 0
     AND candidate_receipt.output_hash = candidate.content_hash
     AND candidate_receipt.receipt_digest = encode(digest(
          convert_to(candidate_receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
    JOIN agent_task_workspace_evidence_receipts candidate_evidence
      ON candidate_evidence.id = capture.candidate_evidence_id
     AND candidate_evidence.execution_receipt_id = candidate_receipt.receipt_id
     AND candidate_evidence.workspace_id = capture.workspace_id
     AND candidate_evidence.run_id = capture.run_id
     AND candidate_evidence.step_id = capture.candidate_step_id
     AND candidate_evidence.task_id = capture.candidate_task_id
     AND candidate_evidence.evidence_kind = 'CONTEXT'
     AND candidate_evidence.origin = 'EXECUTION_RECEIPT'
     AND candidate_evidence.integrity = 'VERIFIED'
     AND candidate_evidence.result_status = 'PASSED'
     AND candidate_evidence.content_hash = candidate.content_hash
     AND candidate_evidence.source_receipt_digest = candidate_receipt.receipt_digest
    JOIN agent_task_workspace_execution_artifacts quality
      ON quality.artifact_id = capture.quality_artifact_id
     AND quality.workspace_id = capture.workspace_id
     AND quality.run_id = capture.run_id
     AND quality.step_id = capture.quality_step_id
     AND quality.task_id = capture.quality_task_id
     AND quality.tenant_id = capture.tenant_id
     AND quality.project_id = capture.project_id
     AND quality.session_id = capture.session_id
     AND quality.artifact_type = 'qa.context.quality-evidence'
    JOIN agent_task_workspace_step_receipts quality_receipt
      ON quality_receipt.receipt_id = capture.quality_receipt_id
     AND quality_receipt.run_id = capture.run_id
     AND quality_receipt.step_id = capture.quality_step_id
     AND quality_receipt.task_id = capture.quality_task_id
     AND quality_receipt.outcome = 'SUCCEEDED'
     AND quality_receipt.exit_code = 0
     AND quality_receipt.output_hash = quality.content_hash
     AND quality_receipt.receipt_digest = encode(digest(
          convert_to(quality_receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
    JOIN agent_task_workspace_evidence_receipts quality_evidence
      ON quality_evidence.id = capture.quality_evidence_id
     AND quality_evidence.execution_receipt_id = quality_receipt.receipt_id
     AND quality_evidence.workspace_id = capture.workspace_id
     AND quality_evidence.run_id = capture.run_id
     AND quality_evidence.step_id = capture.quality_step_id
     AND quality_evidence.task_id = capture.quality_task_id
     AND quality_evidence.evidence_kind = 'CONTEXT'
     AND quality_evidence.origin = 'EXECUTION_RECEIPT'
     AND quality_evidence.integrity = 'VERIFIED'
     AND quality_evidence.result_status = 'PASSED'
     AND quality_evidence.content_hash = quality.content_hash
     AND quality_evidence.source_receipt_digest = quality_receipt.receipt_digest
    WHERE capture.workspace_id = p_workspace_id
      AND capture.tenant_id = BTRIM(p_tenant_id)
      AND capture.project_id = p_project_id
      AND capture.session_id = p_session_id
      AND capture.release_id = BTRIM(p_release_id)
      AND capture.release_version = BTRIM(p_release_version)
      AND capture.candidate_id = BTRIM(p_candidate_id)
      AND capture.environment = BTRIM(p_environment)
      AND capture.source_revision = LOWER(BTRIM(p_source_revision))
      AND capture.as_of = p_as_of
      AND capture.candidate_artifact_id = p_candidate_artifact_id
      AND capture.quality_artifact_id = p_evidence_artifact_id
      AND candidate.content_hash = LOWER(p_candidate_artifact_hash)
      AND quality.content_hash = LOWER(p_evidence_artifact_hash)
      AND candidate.content_hash = encode(digest(
          convert_to(candidate.payload_json, 'UTF8'), 'sha256'), 'hex')
      AND quality.content_hash = encode(digest(
          convert_to(quality.payload_json, 'UTF8'), 'sha256'), 'hex')
      AND candidate.payload_json::JSONB ->> 'schemaVersion'
          = 'qa-context-release-candidate-v1'
      AND candidate.payload_json::JSONB ->> 'releaseId' = capture.release_id
      AND candidate.payload_json::JSONB ->> 'releaseVersion' = capture.release_version
      AND candidate.payload_json::JSONB ->> 'candidateId' = capture.candidate_id
      AND candidate.payload_json::JSONB ->> 'environment' = capture.environment
      AND candidate.payload_json::JSONB ->> 'sourceRevision' = capture.source_revision
      AND (candidate.payload_json::JSONB ->> 'asOf')::TIMESTAMP WITH TIME ZONE = capture.as_of
      AND quality.payload_json::JSONB ->> 'schemaVersion'
          = 'qa-context-quality-evidence-v1'
      AND jsonb_typeof(quality.payload_json::JSONB -> 'sourceRuns') = 'array'
      AND jsonb_array_length(quality.payload_json::JSONB -> 'sourceRuns') = 6
      AND capture.source_runs_json = p_runs
      AND capture.source_revision = agent_j7_verified_j2_source_revision(
          (capture.source_runs_json ->> 'J2_REGRESSION')::UUID,
          capture.workspace_id, capture.tenant_id, capture.project_id,
          capture.session_id, capture.as_of)
      AND (SELECT COUNT(*)
           FROM agent_j7_release_context_source_runs captured
           WHERE captured.capture_id = capture.capture_id) = 6
      AND NOT EXISTS (
          SELECT 1
          FROM jsonb_each_text(p_runs) requested
          LEFT JOIN agent_j7_release_context_source_runs captured
            ON captured.capture_id = capture.capture_id
           AND captured.journey_source = requested.key
           AND captured.source_run_id = requested.value::UUID
          WHERE captured.source_run_id IS NULL
             OR captured.route_journey <> agent_j7_expected_source_route(requested.key)
             OR captured.run_receipt_set_hash <>
                agent_j7_source_run_receipt_set_hash(captured.source_run_id)
             OR NOT agent_j7_source_run_is_eligible(
                captured.source_run_id, captured.journey_source,
                capture.workspace_id, capture.tenant_id, capture.project_id,
                capture.session_id, capture.as_of)
      )
      AND NOT EXISTS (
          SELECT 1
          FROM jsonb_each_text(p_runs) requested
          WHERE NOT EXISTS (
              SELECT 1
              FROM jsonb_array_elements(
                  quality.payload_json::JSONB -> 'sourceRuns') item
              WHERE item ->> 'source' = requested.key
                AND item ->> 'runId' = requested.value
          )
      );

    IF exact_capture.capture_id IS NULL THEN
        RAISE EXCEPTION 'J7 selection is not the exact verified V402 capture'
            USING ERRCODE = '55001';
    END IF;

    SELECT * INTO registered
    FROM register_agent_release_evidence_selection_v396_unbound(
        p_selection_id, p_workspace_id, p_release_run_id, p_release_step_id,
        p_tenant_id, p_project_id, p_session_id, p_release_id,
        p_release_version, p_candidate_id, p_environment, p_source_revision,
        p_as_of, p_candidate_artifact_id, p_candidate_artifact_hash,
        p_evidence_artifact_id, p_evidence_artifact_hash, p_runs
    );

    calculated_binding_hash := encode(digest(convert_to(
        agent_runtime_hash_frame_v1(
            'j7-selection-capture-binding-v1',
            ARRAY[
                registered.stored_selection_id::TEXT,
                exact_capture.capture_id::TEXT,
                BTRIM(registered.stored_selection_hash::TEXT),
                BTRIM(exact_capture.request_hash::TEXT),
                exact_capture.workspace_id::TEXT,
                exact_capture.source_revision,
                exact_capture.as_of::TEXT,
                exact_capture.candidate_artifact_id::TEXT,
                exact_capture.quality_artifact_id::TEXT,
                BTRIM(exact_capture.source_receipt_set_hash::TEXT)
            ]
        ), 'UTF8'), 'sha256'), 'hex');

    IF registered.created_new THEN
        INSERT INTO agent_release_evidence_selection_capture_bindings(
            selection_id, capture_id, workspace_id, candidate_artifact_id,
            quality_artifact_id, source_revision, as_of, selection_hash,
            capture_request_hash, binding_hash
        ) VALUES (
            registered.stored_selection_id, exact_capture.capture_id,
            exact_capture.workspace_id, exact_capture.candidate_artifact_id,
            exact_capture.quality_artifact_id, exact_capture.source_revision,
            exact_capture.as_of, registered.stored_selection_hash,
            exact_capture.request_hash, calculated_binding_hash
        );

        INSERT INTO agent_release_evidence_selection_capture_runs(
            selection_id, capture_id, journey_source, source_run_id,
            run_receipt_set_hash
        )
        SELECT registered.stored_selection_id, exact_capture.capture_id,
               captured.journey_source, captured.source_run_id,
               captured.run_receipt_set_hash
        FROM agent_j7_release_context_source_runs captured
        JOIN agent_release_evidence_selection_runs selected
          ON selected.selection_id = registered.stored_selection_id
         AND selected.journey_source = captured.journey_source
         AND selected.source_run_id = captured.source_run_id
        WHERE captured.capture_id = exact_capture.capture_id
        ORDER BY captured.journey_source;
        GET DIAGNOSTICS inserted_run_count = ROW_COUNT;
        IF inserted_run_count <> 6 THEN
            RAISE EXCEPTION 'J7 exact capture run binding is incomplete'
                USING ERRCODE = '55001';
        END IF;
    ELSE
        SELECT binding.* INTO existing_binding
        FROM agent_release_evidence_selection_capture_bindings binding
        WHERE binding.selection_id = registered.stored_selection_id
          AND binding.capture_id = exact_capture.capture_id
          AND binding.workspace_id = exact_capture.workspace_id
          AND binding.candidate_artifact_id = exact_capture.candidate_artifact_id
          AND binding.quality_artifact_id = exact_capture.quality_artifact_id
          AND binding.source_revision = exact_capture.source_revision
          AND binding.as_of = exact_capture.as_of
          AND binding.selection_hash = registered.stored_selection_hash
          AND binding.capture_request_hash = exact_capture.request_hash
          AND binding.binding_hash = calculated_binding_hash;
        IF existing_binding.selection_id IS NULL
           OR (SELECT COUNT(*)
               FROM agent_release_evidence_selection_capture_runs captured
               WHERE captured.selection_id = registered.stored_selection_id
                 AND captured.capture_id = exact_capture.capture_id) <> 6
           OR EXISTS (
               SELECT 1
               FROM agent_release_evidence_selection_capture_runs linked
               JOIN agent_j7_release_context_source_runs captured
                 ON captured.capture_id = linked.capture_id
                AND captured.journey_source = linked.journey_source
               WHERE linked.selection_id = registered.stored_selection_id
                 AND (linked.source_run_id <> captured.source_run_id
                      OR linked.run_receipt_set_hash <> captured.run_receipt_set_hash)
           ) THEN
            RAISE EXCEPTION 'J7 legacy or conflicting selection has no exact V402 binding'
                USING ERRCODE = '55001';
        END IF;
    END IF;

    RETURN QUERY SELECT
        registered.stored_selection_id,
        registered.stored_task_board_id,
        registered.stored_task_id,
        registered.stored_selection_hash,
        registered.created_new;
END;
$$;

CREATE OR REPLACE FUNCTION enforce_agent_release_selection_capture_completeness()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM agent_release_evidence_selection_capture_bindings binding
        WHERE binding.selection_id = NEW.selection_id
    ) OR (SELECT COUNT(*)
          FROM agent_release_evidence_selection_capture_runs linked
          WHERE linked.selection_id = NEW.selection_id) <> 6 THEN
        RAISE EXCEPTION 'J7 selection cannot commit without one exact V402 capture and six runs'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_agent_release_selection_capture_complete
    AFTER INSERT ON agent_release_evidence_selections
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION enforce_agent_release_selection_capture_completeness();

CREATE TRIGGER trg_agent_release_selection_capture_binding_append_only_u
    BEFORE UPDATE ON agent_release_evidence_selection_capture_bindings
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();
CREATE TRIGGER trg_agent_release_selection_capture_binding_append_only_d
    BEFORE DELETE ON agent_release_evidence_selection_capture_bindings
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();
CREATE TRIGGER trg_agent_release_selection_capture_run_append_only_u
    BEFORE UPDATE ON agent_release_evidence_selection_capture_runs
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();
CREATE TRIGGER trg_agent_release_selection_capture_run_append_only_d
    BEFORE DELETE ON agent_release_evidence_selection_capture_runs
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();
