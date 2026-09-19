-- J4 has no executable successor. Keep its already-recorded rows available for
-- audit, but remove every write entry point and make the remaining history
-- read-only. New J7 release decisions use the same five sources as the Java
-- contract: J1, J2, J3, J5 and J6.
SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '5min';

CREATE OR REPLACE FUNCTION public.append_agent_release_gate_assessment(
    p_snapshot_id UUID,
    p_decision_id UUID,
    p_workspace_id UUID,
    p_task_board_id UUID,
    p_task_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_release_id VARCHAR,
    p_release_version VARCHAR,
    p_candidate_id VARCHAR,
    p_environment VARCHAR,
    p_source_revision VARCHAR,
    p_policy_version VARCHAR,
    p_as_of TIMESTAMP WITH TIME ZONE,
    p_issue_count INTEGER,
    p_contradiction_count INTEGER,
    p_snapshot_key VARCHAR,
    p_snapshot_hash CHAR(64),
    p_snapshot_document_hash CHAR(64),
    p_snapshot_json TEXT,
    p_decision_key VARCHAR,
    p_outcome VARCHAR,
    p_blocking_count INTEGER,
    p_waivable_count INTEGER,
    p_decision_hash CHAR(64),
    p_decision_document_hash CHAR(64),
    p_decision_json TEXT,
    p_decided_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_snapshot_hash CHAR(64), stored_decision_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing_snapshot agent_release_evidence_snapshots%ROWTYPE;
    existing_decision agent_release_gate_decisions%ROWTYPE;
    workspace agent_task_workspaces%ROWTYPE;
    exact_snapshot_key TEXT;
    exact_decision_key TEXT;
    read_entry_count INTEGER;
    read_sources TEXT[];
    required_kinds TEXT[];
    decision_dimensions TEXT[];
    contradiction_detected BOOLEAN;
    invalid_go_evidence BOOLEAN;
    invalid_waivable BOOLEAN;
BEGIN
    IF p_snapshot_id IS NULL OR p_decision_id IS NULL OR p_workspace_id IS NULL
       OR p_task_board_id IS NULL OR p_task_id IS NULL OR p_project_id IS NULL
       OR p_snapshot_json IS NULL OR p_decision_json IS NULL
       OR encode(digest(convert_to(p_snapshot_json, 'UTF8'), 'sha256'), 'hex') <> p_snapshot_document_hash
       OR encode(digest(convert_to(p_decision_json, 'UTF8'), 'sha256'), 'hex') <> p_decision_document_hash THEN
        RAISE EXCEPTION 'Release assessment command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_snapshot_key), 370));
    SELECT item.* INTO existing_snapshot
      FROM agent_release_evidence_snapshots item
     WHERE item.workspace_id = p_workspace_id
       AND item.idempotency_key = BTRIM(p_snapshot_key)
     FOR SHARE;
    IF existing_snapshot.snapshot_id IS NOT NULL THEN
        SELECT item.* INTO existing_decision
          FROM agent_release_gate_decisions item
         WHERE item.snapshot_id = existing_snapshot.snapshot_id
         FOR SHARE;
        IF existing_snapshot.snapshot_id <> p_snapshot_id
           OR existing_snapshot.snapshot_hash <> p_snapshot_hash
           OR existing_snapshot.document_hash <> p_snapshot_document_hash
           OR existing_decision.decision_id <> p_decision_id
           OR existing_decision.decision_hash <> p_decision_hash
           OR existing_decision.document_hash <> p_decision_document_hash THEN
            RAISE EXCEPTION 'Release assessment idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing_snapshot.snapshot_hash, existing_decision.decision_hash, FALSE;
        RETURN;
    END IF;

    SELECT item.* INTO workspace
      FROM agent_task_workspaces item
     WHERE item.id = p_workspace_id
     FOR SHARE;
    IF workspace.id IS NULL
       OR workspace.status NOT IN (
           'READY', 'RUNNING', 'CHECKING', 'DEFECT_FOUND', 'READY_FOR_REVIEW', 'MERGE_BLOCKED'
       )
       OR workspace.task_board_id IS DISTINCT FROM p_task_board_id
       OR workspace.task_id IS DISTINCT FROM p_task_id
       OR NOT EXISTS (
           SELECT 1 FROM agent_runtime_tasks task
            WHERE task.id = p_task_id AND task.board_id = p_task_board_id
       ) THEN
        RAISE EXCEPTION 'Release assessment workspace scope is not evaluable' USING ERRCODE = '23514';
    END IF;

    exact_snapshot_key := 'j7-snapshot:' || p_workspace_id || ':' || BTRIM(p_release_id)
        || ':' || p_snapshot_id || ':' || SUBSTRING(p_snapshot_hash, 1, 16);
    exact_decision_key := 'j7-decision:' || p_workspace_id || ':' || p_snapshot_id
        || ':' || p_decision_id || ':' || SUBSTRING(p_snapshot_hash, 1, 16);
    IF BTRIM(p_snapshot_key) <> exact_snapshot_key
       OR BTRIM(p_decision_key) <> exact_decision_key THEN
        RAISE EXCEPTION 'Release assessment idempotency key is not exact' USING ERRCODE = '23514';
    END IF;

    SELECT COUNT(*), array_agg(DISTINCT read ->> 'source' ORDER BY read ->> 'source')
      INTO read_entry_count, read_sources
      FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read;
    IF read_entry_count <> 5
       OR read_sources IS DISTINCT FROM ARRAY[
           'J1_REQUIREMENTS', 'J2_REGRESSION', 'J3_DEFECT_RETEST',
           'J5_SECURITY', 'J6_TEST_DATA'
       ]::TEXT[] THEN
        RAISE EXCEPTION 'Release snapshot must contain each current source exactly once'
            USING ERRCODE = '23514';
    END IF;

    SELECT EXISTS (
        SELECT 1
          FROM JSONB_ARRAY_ELEMENTS(p_decision_json::JSONB -> 'waivableBlockingSignalIds') item
         WHERE NOT (p_decision_json::JSONB -> 'blockingSignalIds' ? (item #>> '{}'))
    ) INTO invalid_waivable;
    IF invalid_waivable THEN
        RAISE EXCEPTION 'Waivable release signals must be blocking' USING ERRCODE = '23514';
    END IF;

    IF p_outcome = 'GO' THEN
        SELECT array_agg(DISTINCT artifact ->> 'kind' ORDER BY artifact ->> 'kind')
          INTO required_kinds
          FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
          CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(read #> '{bundle,artifacts}') artifact;
        SELECT array_agg(DISTINCT dimension ->> 'dimension' ORDER BY dimension ->> 'dimension')
          INTO decision_dimensions
          FROM JSONB_ARRAY_ELEMENTS(p_decision_json::JSONB -> 'dimensions') dimension;
        SELECT EXISTS (
            SELECT 1
              FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
             WHERE read ->> 'status' <> 'PRESENT'
        ) OR EXISTS (
            SELECT 1
              FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
              CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(read #> '{bundle,artifacts}') artifact
             WHERE artifact ->> 'integrity' <> 'VERIFIED'
                OR artifact ->> 'evaluation' IN ('UNKNOWN', 'FAILED', 'WARNING')
                OR CASE
                    WHEN artifact ->> 'validUntil'
                        ~ '^-?[0-9]+([.][0-9]+)?([eE][+-]?[0-9]+)?$'
                    THEN (artifact ->> 'validUntil')::NUMERIC <= EXTRACT(EPOCH FROM p_as_of)
                    ELSE (artifact ->> 'validUntil')::TIMESTAMP WITH TIME ZONE <= p_as_of
                   END
        ) OR EXISTS (
            SELECT 1
              FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
              CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(read #> '{bundle,artifacts}') artifact
              CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(artifact -> 'signals') signal
             WHERE signal ->> 'state' <> 'PASS'
                OR COALESCE((signal ->> 'denominator')::BIGINT, 0) <= 0
        ) INTO invalid_go_evidence;
        WITH facts AS (
            SELECT signal ->> 'factKey' AS fact_key,
                   COUNT(DISTINCT signal ->> 'observedValueHash') AS values_count
              FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
              CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(read #> '{bundle,artifacts}') artifact
              CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(artifact -> 'signals') signal
             GROUP BY signal ->> 'factKey'
        )
        SELECT EXISTS (SELECT 1 FROM facts WHERE values_count > 1)
          INTO contradiction_detected;
        IF p_issue_count <> 0 OR p_contradiction_count <> 0
           OR p_blocking_count <> 0 OR p_waivable_count <> 0
           OR required_kinds IS DISTINCT FROM ARRAY[
               'J1_REQUIREMENT_COVERAGE', 'J1_TMS_PUBLICATION',
               'J2_CI_RECEIPT', 'J2_REGRESSION_ASSESSMENT',
               'J3_DEFECT_RETEST_STATUS', 'J3_FAILURE_TRIAGE',
               'J5_SANDBOX_RECEIPT', 'J5_SECURITY_ASSESSMENT',
               'J6_PRIVACY_VALIDATION', 'J6_RETENTION_CLEANUP'
           ]::TEXT[]
           OR decision_dimensions IS DISTINCT FROM ARRAY[
               'COVERAGE', 'DEFECTS', 'PERFORMANCE', 'PRIVACY',
               'REGRESSION', 'REQUIREMENTS', 'SECURITY'
           ]::TEXT[]
           OR invalid_go_evidence OR contradiction_detected
           OR NOT (p_decision_json::JSONB -> 'reasons' @>
               '[{"code":"ALL_GATES_PASSED"}]'::JSONB) THEN
            RAISE EXCEPTION 'GO requires complete current consistent passing evidence'
                USING ERRCODE = '23514';
        END IF;
    ELSIF p_outcome = 'NO_GO' THEN
        IF p_blocking_count <= 0 OR NOT (p_decision_json::JSONB -> 'reasons' @>
            '[{"code":"BLOCKING_FAILURE"}]'::JSONB) THEN
            RAISE EXCEPTION 'NO_GO requires a known blocking signal' USING ERRCODE = '23514';
        END IF;
    ELSIF p_outcome = 'NOT_EVALUATED' THEN
        IF (p_issue_count = 0 AND p_contradiction_count = 0) OR p_blocking_count <> 0 THEN
            RAISE EXCEPTION 'NOT_EVALUATED requires an unknown or contradictory fact without known blocker'
                USING ERRCODE = '23514';
        END IF;
    ELSIF p_outcome = 'CONDITIONAL' THEN
        IF p_issue_count <> 0 OR p_contradiction_count <> 0 OR p_blocking_count <> 0
           OR NOT (p_decision_json::JSONB -> 'reasons' @>
               '[{"code":"NON_BLOCKING_CONCERN"}]'::JSONB) THEN
            RAISE EXCEPTION 'CONDITIONAL permits only known non-blocking concerns'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        RAISE EXCEPTION 'Unknown release outcome' USING ERRCODE = '23514';
    END IF;

    INSERT INTO agent_release_evidence_snapshots(
        snapshot_id, workspace_id, task_board_id, task_id, tenant_id, project_id,
        release_id, release_version, candidate_id, environment, source_revision,
        policy_version, as_of, issue_count, contradiction_count,
        idempotency_key, snapshot_hash, document_hash, snapshot_json
    ) VALUES (
        p_snapshot_id, p_workspace_id, p_task_board_id, p_task_id,
        BTRIM(p_tenant_id), p_project_id, BTRIM(p_release_id),
        BTRIM(p_release_version), BTRIM(p_candidate_id), BTRIM(p_environment),
        BTRIM(p_source_revision), BTRIM(p_policy_version), p_as_of,
        p_issue_count, p_contradiction_count, BTRIM(p_snapshot_key),
        p_snapshot_hash, p_snapshot_document_hash, p_snapshot_json
    );
    INSERT INTO agent_release_gate_decisions(
        decision_id, snapshot_id, workspace_id, idempotency_key, policy_version, outcome,
        blocking_signal_count, waivable_signal_count, snapshot_hash,
        decision_hash, document_hash, decision_json, decided_at
    ) VALUES (
        p_decision_id, p_snapshot_id, p_workspace_id, BTRIM(p_decision_key),
        BTRIM(p_policy_version), p_outcome, p_blocking_count, p_waivable_count,
        p_snapshot_hash, p_decision_hash, p_decision_document_hash,
        p_decision_json, p_decided_at
    );
    RETURN QUERY SELECT p_snapshot_hash, p_decision_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION public.sync_agent_workspace_route_definition_metadata()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    route_document JSONB;
    snapshot JSONB;
    requested_integrity TEXT;
BEGIN
    NEW.route_journey := NULL;
    NEW.route_schema_version := NULL;
    NEW.route_definition_id := NULL;
    NEW.route_definition_version := NULL;
    NEW.route_definition_hash := NULL;
    NEW.route_integrity_status := 'LEGACY_UNVERIFIED';

    IF NEW.agent_route_json IS NOT NULL AND BTRIM(NEW.agent_route_json) <> '' THEN
        BEGIN
            route_document := NEW.agent_route_json::JSONB;
            snapshot := route_document -> 'definition';
            requested_integrity := UPPER(COALESCE(snapshot ->> 'integrity', 'LEGACY_UNVERIFIED'));
            IF requested_integrity = 'NOT_APPLICABLE' THEN
                NEW.route_integrity_status := 'NOT_APPLICABLE';
                NEW.route_definition_id := COALESCE(snapshot ->> 'definitionId', 'direct-answer');
            ELSIF requested_integrity = 'VERIFIED'
                AND snapshot ->> 'journey' = 'J4_EXPLORATORY_UI' THEN
                RAISE EXCEPTION 'J4 exploratory route is retired' USING ERRCODE = '23514';
            ELSIF requested_integrity = 'VERIFIED'
                AND COALESCE(snapshot ->> 'journey', '') <> ''
                AND COALESCE((snapshot ->> 'schemaVersion')::INTEGER, 0) > 0
                AND COALESCE(snapshot ->> 'definitionId', '') <> ''
                AND COALESCE((snapshot ->> 'definitionVersion')::INTEGER, 0) > 0
                AND COALESCE(snapshot ->> 'definitionHash', '') ~ '^[0-9a-f]{64}$' THEN
                NEW.route_journey := snapshot ->> 'journey';
                NEW.route_schema_version := (snapshot ->> 'schemaVersion')::INTEGER;
                NEW.route_definition_id := snapshot ->> 'definitionId';
                NEW.route_definition_version := (snapshot ->> 'definitionVersion')::INTEGER;
                NEW.route_definition_hash := snapshot ->> 'definitionHash';
                NEW.route_integrity_status := 'VERIFIED';
            END IF;
        EXCEPTION
            WHEN invalid_text_representation OR numeric_value_out_of_range THEN
                NEW.route_integrity_status := 'LEGACY_UNVERIFIED';
        END;
    END IF;

    IF NEW.route_status IN ('RUNNING', 'COMPLETED')
       AND NEW.route_integrity_status <> 'VERIFIED' THEN
        RAISE EXCEPTION 'Непроверенный снимок маршрута запрещено исполнять'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

ALTER TABLE agent_task_workspaces
    DROP CONSTRAINT IF EXISTS chk_agent_workspace_verified_route_metadata;
ALTER TABLE agent_task_workspaces
    ADD CONSTRAINT chk_agent_workspace_verified_route_metadata_v876 CHECK (
        route_integrity_status <> 'VERIFIED'
        OR (
            route_journey IN (
                'J1_REQUIREMENTS_TO_TESTS',
                'J2_IMPACT_REGRESSION',
                'J3_FAILURE_TRIAGE',
                'J5_SECURITY_REVIEW',
                'J6_TEST_DATA',
                'J7_RELEASE_GATE'
            )
            AND route_schema_version > 0
            AND route_definition_id IS NOT NULL
            AND route_definition_version > 0
            AND route_definition_hash ~ '^[0-9a-f]{64}$'
        )
    ) NOT VALID;

ALTER TABLE agent_task_workspace_runs
    ADD CONSTRAINT chk_agent_task_workspace_runs_no_j4_v876
    CHECK (route_journey <> 'J4_EXPLORATORY_UI') NOT VALID;

ALTER TABLE agent_qa_assistant_journal
    DROP CONSTRAINT IF EXISTS chk_agent_qa_assistant_intent;
ALTER TABLE agent_qa_assistant_journal
    ADD CONSTRAINT chk_agent_qa_assistant_intent_v876 CHECK (intent IN (
        'J1_REQUIREMENTS_TO_TESTS',
        'J2_CHANGE_TO_REGRESSION',
        'J3_FAILURE_TO_DEFECT',
        'J5_API_ACCESS_SECURITY',
        'J6_SAFE_TEST_DATA',
        'J7_RELEASE_READINESS'
    )) NOT VALID;

ALTER TABLE agent_qa_assistant_run_bindings
    ADD CONSTRAINT chk_qa_assistant_run_binding_no_j4_v876
    CHECK (intent <> 'J4_EXPLORATORY_UI') NOT VALID;

CREATE OR REPLACE FUNCTION public.guard_workspace_merge_readiness_no_j4_v876()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM public.agent_task_workspace_runs run
         WHERE run.id = NEW.run_id
           AND run.route_journey = 'J4_EXPLORATORY_UI'
    ) THEN
        RAISE EXCEPTION 'J4 merge-readiness decisions are retired' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_merge_readiness_no_j4_v876
    ON public.agent_task_workspace_merge_readiness_decisions;
CREATE TRIGGER trg_workspace_merge_readiness_no_j4_v876
    BEFORE INSERT ON public.agent_task_workspace_merge_readiness_decisions
    FOR EACH ROW EXECUTE FUNCTION public.guard_workspace_merge_readiness_no_j4_v876();

DROP FUNCTION IF EXISTS public.append_agent_exploratory_plan(
    UUID, UUID, UUID, UUID, UUID, VARCHAR, VARCHAR, CHAR, CHAR, TEXT, TIMESTAMPTZ
);
DROP FUNCTION IF EXISTS public.append_agent_exploratory_run(
    UUID, UUID, UUID, UUID, VARCHAR, VARCHAR, CHAR, CHAR, CHAR, INTEGER, CHAR, CHAR,
    TEXT, TIMESTAMPTZ, TIMESTAMPTZ
);
DROP FUNCTION IF EXISTS public.append_agent_exploratory_findings(
    UUID, UUID, UUID, UUID, VARCHAR, VARCHAR, CHAR, CHAR, CHAR, CHAR, TEXT, TIMESTAMPTZ
);
DROP FUNCTION IF EXISTS public.append_agent_exploratory_human_review(
    UUID, UUID, UUID, UUID, UUID, VARCHAR, CHAR, CHAR, CHAR, VARCHAR, CHAR, TEXT,
    TIMESTAMPTZ, TIMESTAMPTZ
);
DROP FUNCTION IF EXISTS public.append_j4_local_browser_receipt(
    VARCHAR, UUID, UUID, UUID, UUID, UUID, VARCHAR, CHAR, TEXT, CHAR, TEXT, CHAR,
    TIMESTAMPTZ
);
DROP FUNCTION IF EXISTS public.create_agent_j4_exploration_context_capture(
    UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID,
    VARCHAR, UUID, UUID, TEXT, VARCHAR, VARCHAR, JSONB, JSONB, INTEGER, JSONB,
    VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR
);
DROP FUNCTION IF EXISTS public.register_agent_exploratory_review_pause(
    UUID, UUID, UUID, UUID, UUID, VARCHAR
);
DROP FUNCTION IF EXISTS public.wait_agent_exploratory_finding_review(
    UUID, UUID, VARCHAR, BIGINT
);
DROP FUNCTION IF EXISTS public.decide_agent_exploratory_finding_review(
    UUID, UUID, UUID, VARCHAR, BOOLEAN, VARCHAR, VARCHAR, VARCHAR
);

CREATE OR REPLACE FUNCTION public.reject_j4_historical_mutation_v876()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'J4 historical records are read-only' USING ERRCODE = '23514';
END;
$$;

DO $j4_history_read_only_v876$
DECLARE
    protected_table TEXT;
    protected_tables CONSTANT TEXT[] := ARRAY[
        'agent_exploratory_plans',
        'agent_exploratory_runs',
        'agent_exploratory_findings',
        'agent_exploratory_human_reviews',
        'agent_j4_local_browser_receipts',
        'agent_j4_exploration_context_captures',
        'agent_exploratory_review_pauses',
        'agent_exploratory_finding_review_decisions'
    ];
BEGIN
    FOREACH protected_table IN ARRAY protected_tables LOOP
        EXECUTE format(
            'DROP TRIGGER IF EXISTS trg_j4_history_row_fence_v876 ON public.%I',
            protected_table
        );
        EXECUTE format(
            'CREATE TRIGGER trg_j4_history_row_fence_v876 '
            || 'BEFORE INSERT OR UPDATE OR DELETE ON public.%I '
            || 'FOR EACH ROW EXECUTE FUNCTION public.reject_j4_historical_mutation_v876()',
            protected_table
        );
        EXECUTE format(
            'DROP TRIGGER IF EXISTS trg_j4_history_truncate_fence_v876 ON public.%I',
            protected_table
        );
        EXECUTE format(
            'CREATE TRIGGER trg_j4_history_truncate_fence_v876 '
            || 'BEFORE TRUNCATE ON public.%I '
            || 'FOR EACH STATEMENT EXECUTE FUNCTION public.reject_j4_historical_mutation_v876()',
            protected_table
        );
    END LOOP;
END;
$j4_history_read_only_v876$;

DO $j4_history_runtime_acl_v876$
DECLARE
    protected_table TEXT;
    protected_role TEXT;
    protected_tables CONSTANT TEXT[] := ARRAY[
        'agent_exploratory_plans',
        'agent_exploratory_runs',
        'agent_exploratory_findings',
        'agent_exploratory_human_reviews',
        'agent_j4_local_browser_receipts',
        'agent_j4_exploration_context_captures',
        'agent_exploratory_review_pauses',
        'agent_exploratory_finding_review_decisions'
    ];
    protected_roles CONSTANT TEXT[] := ARRAY[
        'qa_runtime', 'qa_audit_query', 'qa_audit_retention', 'qa_audit_retention_operator'
    ];
BEGIN
    FOREACH protected_role IN ARRAY protected_roles LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            FOREACH protected_table IN ARRAY protected_tables LOOP
                EXECUTE format(
                    'REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE public.%I FROM %I',
                    protected_table, protected_role
                );
            END LOOP;
        END IF;
    END LOOP;
END;
$j4_history_runtime_acl_v876$;

REVOKE ALL ON FUNCTION public.reject_j4_historical_mutation_v876() FROM PUBLIC;
REVOKE ALL ON FUNCTION public.guard_workspace_merge_readiness_no_j4_v876() FROM PUBLIC;
