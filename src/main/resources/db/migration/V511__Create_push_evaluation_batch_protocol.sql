-- PCQG-REF-09: deterministic evaluation batches are staged without owning
-- run/job locks and published by one short, lease-fenced set-based function.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_evaluation_batch_staging
(
    batch_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    lease_owner VARCHAR(160) NOT NULL,
    lease_token UUID NOT NULL,
    previous_checkpoint INTEGER NOT NULL,
    next_checkpoint INTEGER NOT NULL,
    row_count INTEGER NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    payload_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_evaluation_batch_staging_run
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluation_batch_staging_range
        CHECK (
            previous_checkpoint >= 0
            AND next_checkpoint > previous_checkpoint
            AND row_count = next_checkpoint - previous_checkpoint
            AND row_count BETWEEN 1 AND 500
        ),
    CONSTRAINT chk_push_evaluation_batch_staging_hash
        CHECK (payload_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluation_batch_staging_payload
        CHECK (
            jsonb_typeof(payload_json) = 'object'
            AND payload_json ->> 'schemaVersion'
                = 'push-evaluation-batch-v1'
            AND pg_column_size(payload_json) <= 33554432
        ),
    CONSTRAINT chk_push_evaluation_batch_staging_time
        CHECK (expires_at > created_at)
);

CREATE INDEX idx_push_evaluation_batch_staging_expiry
    ON push_evaluation_batch_staging(expires_at, batch_id);

CREATE INDEX idx_push_evaluation_batch_staging_logical
    ON push_evaluation_batch_staging(
        project_id, run_id, previous_checkpoint, next_checkpoint, batch_id
    );

CREATE TABLE push_evaluation_batch_promotions
(
    batch_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    lease_token UUID NOT NULL,
    previous_checkpoint INTEGER NOT NULL,
    next_checkpoint INTEGER NOT NULL,
    row_count INTEGER NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    lock_wait_millis BIGINT NOT NULL,
    transaction_millis BIGINT NOT NULL,
    lease_remaining_millis BIGINT NOT NULL,
    promoted_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_evaluation_batch_promotion_run
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_evaluation_batch_promotion_logical
        UNIQUE (
            project_id, run_id, previous_checkpoint, next_checkpoint
        ),
    CONSTRAINT chk_push_evaluation_batch_promotion_range
        CHECK (
            previous_checkpoint >= 0
            AND next_checkpoint > previous_checkpoint
            AND row_count = next_checkpoint - previous_checkpoint
            AND row_count BETWEEN 1 AND 500
        ),
    CONSTRAINT chk_push_evaluation_batch_promotion_hash
        CHECK (payload_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluation_batch_promotion_metrics
        CHECK (
            lock_wait_millis >= 0
            AND transaction_millis >= 0
            AND lease_remaining_millis >= 0
        )
);

CREATE INDEX idx_push_evaluation_batch_promotions_run
    ON push_evaluation_batch_promotions(
        project_id, run_id, promoted_at, batch_id
    );

CREATE OR REPLACE FUNCTION protect_push_evaluation_batch_promotion()
RETURNS trigger
LANGUAGE plpgsql
AS $protect_push_evaluation_batch_promotion$
BEGIN
    RAISE EXCEPTION 'evaluation batch promotion receipt is immutable'
        USING ERRCODE = '55000';
END
$protect_push_evaluation_batch_promotion$;

CREATE TRIGGER trg_push_evaluation_batch_promotions_immutable
    BEFORE UPDATE OR DELETE ON push_evaluation_batch_promotions
    FOR EACH ROW
    EXECUTE FUNCTION protect_push_evaluation_batch_promotion();

CREATE OR REPLACE FUNCTION stage_push_evaluation_batch(
    p_batch_id UUID,
    p_project_id UUID,
    p_run_id UUID,
    p_lease_owner VARCHAR,
    p_lease_token UUID,
    p_previous_checkpoint INTEGER,
    p_next_checkpoint INTEGER,
    p_row_count INTEGER,
    p_payload_hash VARCHAR,
    p_payload JSONB
)
RETURNS TABLE (
    batch_id UUID,
    project_id UUID,
    run_id UUID,
    previous_checkpoint INTEGER,
    next_checkpoint INTEGER,
    row_count INTEGER,
    payload_hash VARCHAR,
    replay BOOLEAN,
    created_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
SET lock_timeout = '2s'
SET statement_timeout = '30s'
AS $stage_push_evaluation_batch$
DECLARE
    staged_now TIMESTAMPTZ := clock_timestamp();
    inserted_rows INTEGER;
    payload_rows INTEGER;
    distinct_row_numbers INTEGER;
    first_row_number INTEGER;
    last_row_number INTEGER;
    stored public.push_evaluation_batch_staging%ROWTYPE;
    promotion public.push_evaluation_batch_promotions%ROWTYPE;
BEGIN
    IF p_batch_id IS NULL
       OR p_project_id IS NULL
       OR p_run_id IS NULL
       OR p_lease_owner IS NULL
       OR btrim(p_lease_owner) = ''
       OR length(p_lease_owner) > 160
       OR p_lease_token IS NULL
       OR p_previous_checkpoint < 0
       OR p_next_checkpoint <= p_previous_checkpoint
       OR p_row_count <> p_next_checkpoint - p_previous_checkpoint
       OR p_row_count NOT BETWEEN 1 AND 500
       OR p_payload_hash !~ '^[0-9a-f]{64}$'
       OR p_payload IS NULL
       OR jsonb_typeof(p_payload) <> 'object'
       OR p_payload ->> 'schemaVersion'
            <> 'push-evaluation-batch-v1'
       OR pg_column_size(p_payload) > 33554432 THEN
        RAISE EXCEPTION 'evaluation batch staging command is invalid'
            USING ERRCODE = '22023';
    END IF;

    IF p_payload #>> '{context,projectId}' <> p_project_id::TEXT
       OR p_payload #>> '{context,runId}' <> p_run_id::TEXT
       OR p_payload #>> '{context,leaseOwner}' <> p_lease_owner
       OR p_payload #>> '{context,leaseToken}' <> p_lease_token::TEXT
       OR (p_payload #>> '{context,previousCheckpoint}')::INTEGER
            <> p_previous_checkpoint
       OR (p_payload #>> '{context,nextCheckpoint}')::INTEGER
            <> p_next_checkpoint
       OR jsonb_typeof(p_payload -> 'rows') <> 'array' THEN
        RAISE EXCEPTION 'evaluation batch payload binding is invalid'
            USING ERRCODE = '23514';
    END IF;

    SELECT COUNT(*)::INTEGER,
           COUNT(DISTINCT (item ->> 'rowNumber')::INTEGER)::INTEGER,
           MIN((item ->> 'rowNumber')::INTEGER),
           MAX((item ->> 'rowNumber')::INTEGER)
      INTO payload_rows,
           distinct_row_numbers,
           first_row_number,
           last_row_number
      FROM jsonb_array_elements(p_payload -> 'rows') item;

    IF payload_rows <> p_row_count
       OR distinct_row_numbers <> p_row_count
       OR first_row_number <> p_previous_checkpoint + 1
       OR last_row_number <> p_next_checkpoint
       OR EXISTS (
            SELECT 1
              FROM jsonb_array_elements(p_payload -> 'rows') item
             WHERE item ->> 'rowId' IS NULL
                OR item ->> 'originRowId' IS NULL
                OR item ->> 'contentRevisionId' IS NULL
                OR item ->> 'rowEvaluationId' IS NULL
                OR item ->> 'evaluationFingerprint' IS NULL
                OR jsonb_typeof(item -> 'findings') <> 'array'
                OR jsonb_typeof(item -> 'metrics') <> 'array'
       ) THEN
        RAISE EXCEPTION 'evaluation batch payload rows are invalid'
            USING ERRCODE = '23514';
    END IF;

    -- This is deliberately a non-locking MVCC admission read. Publication
    -- performs the authoritative run -> job row-lock fence later.
    IF NOT EXISTS (
        SELECT 1
          FROM public.push_evaluation_runs run
         WHERE run.project_id = p_project_id
           AND run.id = p_run_id
           AND run.status = 'EVALUATING'
    ) THEN
        RAISE EXCEPTION 'evaluation batch run is no longer writable'
            USING ERRCODE = '55000';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM public.push_evaluation_jobs job
         WHERE job.project_id = p_project_id
           AND job.run_id = p_run_id
           AND job.status = 'CLAIMED'
           AND job.lease_owner = p_lease_owner
           AND job.lease_token = p_lease_token
           AND job.lease_expires_at > clock_timestamp()
           AND job.checkpoint_row_number IN (
               p_previous_checkpoint,
               p_next_checkpoint
           )
    ) THEN
        RAISE EXCEPTION 'evaluation batch staging claim is not live'
            USING ERRCODE = '55000';
    END IF;

    -- Reject a changed replay before writing staging, otherwise the failed
    -- promotion transaction would leave a conflicting orphan for later exact
    -- retries of the same claim-scoped batch id.
    SELECT receipt.*
      INTO promotion
      FROM public.push_evaluation_batch_promotions receipt
     WHERE receipt.project_id = p_project_id
       AND receipt.run_id = p_run_id
       AND receipt.previous_checkpoint = p_previous_checkpoint
       AND receipt.next_checkpoint = p_next_checkpoint;
    IF FOUND
       AND (
           promotion.payload_hash <> p_payload_hash
           OR promotion.row_count <> p_row_count
       ) THEN
        RAISE EXCEPTION 'evaluation batch promotion replay mismatch'
            USING ERRCODE = '23514';
    END IF;

    -- Orphan reclamation is bounded and locks only staging rows.
    DELETE FROM public.push_evaluation_batch_staging staging
     WHERE staging.batch_id IN (
         SELECT orphan.batch_id
           FROM public.push_evaluation_batch_staging orphan
          WHERE orphan.expires_at <= staged_now
             OR (
                 orphan.project_id = p_project_id
                 AND orphan.run_id = p_run_id
                 AND orphan.previous_checkpoint = p_previous_checkpoint
                 AND orphan.next_checkpoint = p_next_checkpoint
                 AND orphan.lease_token <> p_lease_token
             )
          ORDER BY orphan.expires_at, orphan.batch_id
          FOR UPDATE SKIP LOCKED
          LIMIT 64
     );

    INSERT INTO public.push_evaluation_batch_staging (
        batch_id, project_id, run_id, lease_owner, lease_token,
        previous_checkpoint, next_checkpoint, row_count,
        payload_hash, payload_json, created_at, expires_at
    ) VALUES (
        p_batch_id, p_project_id, p_run_id, p_lease_owner, p_lease_token,
        p_previous_checkpoint, p_next_checkpoint, p_row_count,
        p_payload_hash, p_payload, staged_now, staged_now + INTERVAL '4 hours'
    ) ON CONFLICT ON CONSTRAINT push_evaluation_batch_staging_pkey
      DO NOTHING;
    GET DIAGNOSTICS inserted_rows = ROW_COUNT;

    SELECT staging.*
      INTO stored
      FROM public.push_evaluation_batch_staging staging
     WHERE staging.batch_id = p_batch_id;

    IF NOT FOUND
       OR ROW(
            stored.project_id,
            stored.run_id,
            stored.lease_owner,
            stored.lease_token,
            stored.previous_checkpoint,
            stored.next_checkpoint,
            stored.row_count,
            stored.payload_hash,
            stored.payload_json
       ) IS DISTINCT FROM ROW(
            p_project_id,
            p_run_id,
            p_lease_owner,
            p_lease_token,
            p_previous_checkpoint,
            p_next_checkpoint,
            p_row_count,
            p_payload_hash,
            p_payload
       ) THEN
        RAISE EXCEPTION 'evaluation batch staging idempotency mismatch'
            USING ERRCODE = '23514';
    END IF;

    batch_id := stored.batch_id;
    project_id := stored.project_id;
    run_id := stored.run_id;
    previous_checkpoint := stored.previous_checkpoint;
    next_checkpoint := stored.next_checkpoint;
    row_count := stored.row_count;
    payload_hash := stored.payload_hash;
    replay := inserted_rows = 0;
    created_at := stored.created_at;
    expires_at := stored.expires_at;
    RETURN NEXT;
END
$stage_push_evaluation_batch$;

CREATE OR REPLACE FUNCTION promote_push_evaluation_batch(p_batch_id UUID)
RETURNS TABLE (
    batch_id UUID,
    project_id UUID,
    run_id UUID,
    previous_checkpoint INTEGER,
    next_checkpoint INTEGER,
    promoted_rows INTEGER,
    replay BOOLEAN,
    lock_wait_millis BIGINT,
    transaction_millis BIGINT,
    lease_remaining_millis BIGINT,
    promoted_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
SET lock_timeout = '5s'
SET statement_timeout = '30s'
AS $promote_push_evaluation_batch$
DECLARE
    transaction_started_at TIMESTAMPTZ := clock_timestamp();
    lock_started_at TIMESTAMPTZ;
    locks_acquired_at TIMESTAMPTZ;
    promotion_at TIMESTAMPTZ;
    live_checkpoint INTEGER;
    live_lease_expires_at TIMESTAMPTZ;
    affected_rows INTEGER;
    expected_findings INTEGER;
    expected_metrics INTEGER;
    measured_lock_wait BIGINT;
    measured_transaction BIGINT;
    measured_lease_remaining BIGINT;
    batch_payload JSONB;
    staged public.push_evaluation_batch_staging%ROWTYPE;
    receipt public.push_evaluation_batch_promotions%ROWTYPE;
BEGIN
    IF p_batch_id IS NULL THEN
        RAISE EXCEPTION 'evaluation batch id is required'
            USING ERRCODE = '22023';
    END IF;

    SELECT candidate.*
      INTO staged
      FROM public.push_evaluation_batch_staging candidate
     WHERE candidate.batch_id = p_batch_id
     FOR UPDATE;

    IF NOT FOUND THEN
        SELECT promotion.*
          INTO receipt
          FROM public.push_evaluation_batch_promotions promotion
         WHERE promotion.batch_id = p_batch_id;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'evaluation batch staging record is missing'
                USING ERRCODE = '23503';
        END IF;

        batch_id := receipt.batch_id;
        project_id := receipt.project_id;
        run_id := receipt.run_id;
        previous_checkpoint := receipt.previous_checkpoint;
        next_checkpoint := receipt.next_checkpoint;
        promoted_rows := receipt.row_count;
        replay := TRUE;
        lock_wait_millis := receipt.lock_wait_millis;
        transaction_millis := receipt.transaction_millis;
        lease_remaining_millis := receipt.lease_remaining_millis;
        promoted_at := receipt.promoted_at;
        RETURN NEXT;
        RETURN;
    END IF;
    batch_payload := staged.payload_json;

    -- A durable exact receipt is authoritative even after the originating
    -- lease expired. Returning it cannot publish new facts.
    SELECT promotion.*
      INTO receipt
      FROM public.push_evaluation_batch_promotions promotion
     WHERE promotion.project_id = staged.project_id
       AND promotion.run_id = staged.run_id
       AND promotion.previous_checkpoint = staged.previous_checkpoint
       AND promotion.next_checkpoint = staged.next_checkpoint;
    IF FOUND THEN
        IF receipt.payload_hash <> staged.payload_hash
           OR receipt.row_count <> staged.row_count THEN
            RAISE EXCEPTION 'evaluation batch promotion replay mismatch'
                USING ERRCODE = '23514';
        END IF;
        DELETE FROM public.push_evaluation_batch_staging candidate
         WHERE candidate.batch_id = staged.batch_id;

        batch_id := receipt.batch_id;
        project_id := receipt.project_id;
        run_id := receipt.run_id;
        previous_checkpoint := receipt.previous_checkpoint;
        next_checkpoint := receipt.next_checkpoint;
        promoted_rows := receipt.row_count;
        replay := TRUE;
        lock_wait_millis := receipt.lock_wait_millis;
        transaction_millis := receipt.transaction_millis;
        lease_remaining_millis := receipt.lease_remaining_millis;
        promoted_at := receipt.promoted_at;
        RETURN NEXT;
        RETURN;
    END IF;

    IF staged.expires_at <= clock_timestamp() THEN
        RAISE EXCEPTION 'evaluation batch staging record expired'
            USING ERRCODE = '55000';
    END IF;

    lock_started_at := clock_timestamp();

    -- Global mutation order is run -> job. No fact is written until both
    -- authoritative rows have been locked and matched to the staged snapshot.
    PERFORM 1
      FROM public.push_evaluation_runs run
     WHERE run.id = staged.run_id
       AND run.project_id = staged.project_id
       AND run.owner_id = batch_payload #>> '{context,ownerId}'
       AND run.status = 'EVALUATING'
       AND run.started_at = (
           batch_payload #>> '{context,startedAt}'
       )::TIMESTAMPTZ
       AND run.total_rows = (
           batch_payload #>> '{context,expectedRows}'
       )::INTEGER
       AND run.profile_version = (
           batch_payload #>> '{context,profileVersion}'
       )::INTEGER
       AND run.config_fingerprint =
           batch_payload #>> '{context,configFingerprint}'
       AND COALESCE(run.root_run_id, run.id) = (
           batch_payload #>> '{context,rootRunId}'
       )::UUID
       AND run.parent_run_id IS NOT DISTINCT FROM (
           batch_payload #>> '{context,parentRunId}'
       )::UUID
       AND run.run_type = batch_payload #>> '{context,runType}'
     FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'evaluation batch run is no longer writable'
            USING ERRCODE = '55000';
    END IF;

    SELECT job.checkpoint_row_number, job.lease_expires_at
      INTO live_checkpoint, live_lease_expires_at
      FROM public.push_evaluation_jobs job
     WHERE job.run_id = staged.run_id
       AND job.project_id = staged.project_id
       AND job.status = 'CLAIMED'
       AND job.lease_owner = staged.lease_owner
       AND job.lease_token = staged.lease_token
       AND job.lease_expires_at > clock_timestamp()
     FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'evaluation batch worker lease was lost'
            USING ERRCODE = '55000';
    END IF;

    locks_acquired_at := clock_timestamp();
    measured_lock_wait := GREATEST(
        0,
        FLOOR(EXTRACT(EPOCH FROM (
            locks_acquired_at - lock_started_at
        )) * 1000)::BIGINT
    );
    measured_lease_remaining := GREATEST(
        0,
        FLOOR(EXTRACT(EPOCH FROM (
            live_lease_expires_at - locks_acquired_at
        )) * 1000)::BIGINT
    );

    -- A concurrent exact publisher may have completed while this call waited
    -- for the run lock. Re-read its receipt before interpreting checkpoint.
    SELECT promotion.*
      INTO receipt
      FROM public.push_evaluation_batch_promotions promotion
     WHERE promotion.project_id = staged.project_id
       AND promotion.run_id = staged.run_id
       AND promotion.previous_checkpoint = staged.previous_checkpoint
       AND promotion.next_checkpoint = staged.next_checkpoint;
    IF FOUND THEN
        IF receipt.payload_hash <> staged.payload_hash
           OR receipt.row_count <> staged.row_count THEN
            RAISE EXCEPTION 'evaluation batch promotion replay mismatch'
                USING ERRCODE = '23514';
        END IF;
        DELETE FROM public.push_evaluation_batch_staging candidate
         WHERE candidate.batch_id = staged.batch_id;

        batch_id := receipt.batch_id;
        project_id := receipt.project_id;
        run_id := receipt.run_id;
        previous_checkpoint := receipt.previous_checkpoint;
        next_checkpoint := receipt.next_checkpoint;
        promoted_rows := receipt.row_count;
        replay := TRUE;
        lock_wait_millis := receipt.lock_wait_millis;
        transaction_millis := receipt.transaction_millis;
        lease_remaining_millis := receipt.lease_remaining_millis;
        promoted_at := receipt.promoted_at;
        RETURN NEXT;
        RETURN;
    END IF;

    IF live_checkpoint <> staged.previous_checkpoint THEN
        RAISE EXCEPTION 'evaluation batch checkpoint fence was lost'
            USING ERRCODE = '55000';
    END IF;

    WITH staged_rows AS (
        SELECT item,
               (item ->> 'rowId')::UUID AS row_id,
               (item ->> 'originRowId')::UUID AS origin_row_id,
               (item ->> 'rowEvaluationId')::UUID AS row_evaluation_id,
               (item ->> 'selectedParentEvaluationId')::UUID
                   AS selected_parent_evaluation_id
          FROM jsonb_array_elements(batch_payload -> 'rows') item
    ), lineage AS (
        SELECT staged_row.*,
               CASE
                   WHEN batch_payload #>> '{context,runType}' = 'INITIAL'
                       THEN NULL
                   ELSE COALESCE(
                       staged_row.selected_parent_evaluation_id,
                       (
                           SELECT parent.id
                             FROM public.push_row_evaluations parent
                            WHERE parent.project_id = staged.project_id
                              AND parent.root_run_id = (
                                  batch_payload #>> '{context,rootRunId}'
                              )::UUID
                              AND parent.origin_row_id =
                                  staged_row.origin_row_id
                              AND parent.source_run_id = (
                                  batch_payload #>> '{context,parentRunId}'
                              )::UUID
                              AND parent.contributes_to_batch_verdict
                            ORDER BY parent.revision_number DESC
                            LIMIT 1
                       )
                   )
               END AS parent_evaluation_id,
               CASE
                   WHEN batch_payload #>> '{context,runType}' = 'INITIAL'
                       THEN 1
                   ELSE COALESCE((
                       SELECT MAX(previous.revision_number)
                         FROM public.push_row_evaluations previous
                        WHERE previous.project_id = staged.project_id
                          AND previous.root_run_id = (
                              batch_payload #>> '{context,rootRunId}'
                          )::UUID
                          AND previous.origin_row_id =
                              staged_row.origin_row_id
                   ), 0) + 1
               END AS revision_number
          FROM staged_rows staged_row
    )
    INSERT INTO public.push_row_evaluations (
        id, project_id, source_run_id, root_run_id,
        source_row_id, origin_row_id, parent_row_evaluation_id,
        content_revision_id, revision_number, trigger, status,
        contributes_to_batch_verdict, system_verdict, quality_score,
        max_severity, requires_human_review, display_metrics_json,
        semantic_state, profile_version, rule_version,
        calibration_status, recommendation_policy_version,
        improvement_plan_json, evaluation_fingerprint,
        semantic_cache_policy, cache_status, attempt_count,
        idempotency_key_hash, created_by, created_at,
        started_at, completed_at
    )
    SELECT lineage.row_evaluation_id,
           staged.project_id,
           staged.run_id,
           (batch_payload #>> '{context,rootRunId}')::UUID,
           lineage.row_id,
           lineage.origin_row_id,
           lineage.parent_evaluation_id,
           (lineage.item ->> 'contentRevisionId')::UUID,
           lineage.revision_number,
           batch_payload #>> '{context,evaluationTrigger}',
           'COMPLETED',
           TRUE,
           lineage.item ->> 'systemVerdict',
           (lineage.item ->> 'qualityScore')::NUMERIC,
           lineage.item ->> 'maxSeverity',
           (lineage.item ->> 'requiresHumanReview')::BOOLEAN,
           lineage.item -> 'displayMetrics',
           'NOT_REQUESTED',
           (batch_payload #>> '{context,profileVersion}')::INTEGER,
           batch_payload #>> '{context,ruleVersion}',
           'NOT_APPLICABLE',
           batch_payload #>> '{context,recommendationPolicyVersion}',
           lineage.item -> 'improvementPlan',
           lineage.item ->> 'evaluationFingerprint',
           'BYPASS',
           'BYPASSED',
           1,
           lineage.item ->> 'evaluationFingerprint',
           batch_payload #>> '{context,ownerId}',
           (lineage.item ->> 'evaluatedAt')::TIMESTAMPTZ,
           (lineage.item ->> 'evaluatedAt')::TIMESTAMPTZ,
           (lineage.item ->> 'evaluatedAt')::TIMESTAMPTZ
      FROM lineage;
    GET DIAGNOSTICS affected_rows = ROW_COUNT;
    IF affected_rows <> staged.row_count THEN
        RAISE EXCEPTION 'evaluation batch row-evaluation coverage mismatch'
            USING ERRCODE = '23514';
    END IF;

    WITH staged_rows AS (
        SELECT item,
               (item ->> 'rowEvaluationId')::UUID AS row_evaluation_id,
               (item ->> 'originRowId')::UUID AS origin_row_id
          FROM jsonb_array_elements(batch_payload -> 'rows') item
    )
    INSERT INTO public.push_row_review_projections (
        row_evaluation_id, project_id, effective_verdict,
        review_state, review_version, updated_at
    )
    SELECT staged_row.row_evaluation_id,
           staged.project_id,
           COALESCE(
               snapshot.effective_verdict,
               staged_row.item ->> 'systemVerdict'
           ),
           COALESCE(
               snapshot.review_state,
               staged_row.item ->> 'systemReviewState'
           ),
           COALESCE(snapshot.review_version, 0),
           (staged_row.item ->> 'evaluatedAt')::TIMESTAMPTZ
      FROM staged_rows staged_row
      LEFT JOIN public.push_corrected_run_review_snapshots snapshot
        ON snapshot.child_run_id = staged.run_id
       AND snapshot.project_id = staged.project_id
       AND snapshot.origin_row_id = staged_row.origin_row_id;
    GET DIAGNOSTICS affected_rows = ROW_COUNT;
    IF affected_rows <> staged.row_count THEN
        RAISE EXCEPTION 'evaluation batch review coverage mismatch'
            USING ERRCODE = '23514';
    END IF;

    WITH staged_rows AS (
        SELECT item,
               (item ->> 'rowEvaluationId')::UUID AS row_evaluation_id
          FROM jsonb_array_elements(batch_payload -> 'rows') item
    )
    INSERT INTO public.push_row_evaluation_attempts (
        id, row_evaluation_id, attempt_number, trigger,
        status, cache_status, started_at, completed_at
    )
    SELECT (staged_row.item ->> 'attemptId')::UUID,
           staged_row.row_evaluation_id,
           1,
           'INITIAL',
           'COMPLETED',
           'BYPASSED',
           (staged_row.item ->> 'evaluatedAt')::TIMESTAMPTZ,
           (staged_row.item ->> 'evaluatedAt')::TIMESTAMPTZ
      FROM staged_rows staged_row;
    GET DIAGNOSTICS affected_rows = ROW_COUNT;
    IF affected_rows <> staged.row_count THEN
        RAISE EXCEPTION 'evaluation batch attempt coverage mismatch'
            USING ERRCODE = '23514';
    END IF;

    SELECT COUNT(*)::INTEGER
      INTO expected_findings
      FROM jsonb_array_elements(batch_payload -> 'rows') staged_row,
           LATERAL jsonb_array_elements(
               staged_row -> 'findings'
           ) finding;
    IF expected_findings > 50000 THEN
        RAISE EXCEPTION 'evaluation batch finding count is not bounded'
            USING ERRCODE = '22023';
    END IF;

    WITH staged_findings AS (
        SELECT staged_row,
               finding
          FROM jsonb_array_elements(batch_payload -> 'rows') staged_row,
               LATERAL jsonb_array_elements(
                   staged_row -> 'findings'
               ) finding
    )
    INSERT INTO public.push_evaluation_findings (
        id, project_id, run_id, row_id, row_evaluation_id,
        rule_code, severity, verification_status,
        calibration_status, evidence, details_json, source,
        rule_version, remediation_status,
        remediation_reason_code, remediation_action_code,
        remediation_target_fields, remediation_guidance,
        remediation_constraints_json, requires_external_fact,
        remediation_source, remediation_validation_status,
        remediation_definition_version, created_at
    )
    SELECT (finding ->> 'id')::UUID,
           staged.project_id,
           staged.run_id,
           (staged_row ->> 'rowId')::UUID,
           (staged_row ->> 'rowEvaluationId')::UUID,
           finding ->> 'ruleCode',
           finding ->> 'severity',
           finding ->> 'verificationStatus',
           'NOT_APPLICABLE',
           finding -> 'evidence',
           finding -> 'details',
           'DETERMINISTIC',
           finding ->> 'ruleVersion',
           finding ->> 'remediationStatus',
           finding ->> 'remediationReasonCode',
           finding ->> 'remediationActionCode',
           finding -> 'remediationTargetFields',
           finding ->> 'remediationGuidance',
           finding -> 'remediationConstraints',
           (finding ->> 'requiresExternalFact')::BOOLEAN,
           finding ->> 'remediationSource',
           finding ->> 'remediationValidationStatus',
           finding ->> 'remediationDefinitionVersion',
           (staged_row ->> 'evaluatedAt')::TIMESTAMPTZ
      FROM staged_findings;
    GET DIAGNOSTICS affected_rows = ROW_COUNT;
    IF affected_rows <> expected_findings THEN
        RAISE EXCEPTION 'evaluation batch finding coverage mismatch'
            USING ERRCODE = '23514';
    END IF;

    SELECT COUNT(*)::INTEGER
      INTO expected_metrics
      FROM jsonb_array_elements(batch_payload -> 'rows') staged_row,
           LATERAL jsonb_array_elements(
               staged_row -> 'metrics'
           ) metric;
    IF expected_metrics < staged.row_count * 7
       OR expected_metrics > staged.row_count * 64 THEN
        RAISE EXCEPTION 'evaluation batch metric count is invalid'
            USING ERRCODE = '23514';
    END IF;

    WITH staged_metrics AS (
        SELECT staged_row,
               metric
          FROM jsonb_array_elements(batch_payload -> 'rows') staged_row,
               LATERAL jsonb_array_elements(
                   staged_row -> 'metrics'
               ) metric
    )
    INSERT INTO public.push_row_metric_results (
        id, project_id, run_id, row_id, row_evaluation_id,
        metric_key, metric_definition_version,
        metric_catalog_version, status, value_type,
        numeric_value, boolean_value, text_value, reason_code,
        config_fingerprint, population_fingerprint, created_at
    )
    SELECT (metric ->> 'id')::UUID,
           staged.project_id,
           staged.run_id,
           (staged_row ->> 'rowId')::UUID,
           (staged_row ->> 'rowEvaluationId')::UUID,
           metric ->> 'metricKey',
           batch_payload #>> '{context,metricDefinitionVersion}',
           batch_payload #>> '{context,metricCatalogVersion}',
           metric ->> 'status',
           metric ->> 'valueType',
           CASE
               WHEN metric ->> 'valueType' = 'NUMBER'
                AND metric ->> 'status' = 'AVAILABLE'
                   THEN (metric ->> 'numericValue')::NUMERIC
               ELSE NULL
           END,
           CASE
               WHEN metric ->> 'valueType' = 'BOOLEAN'
                AND metric ->> 'status' = 'AVAILABLE'
                   THEN (metric ->> 'booleanValue')::BOOLEAN
               ELSE NULL
           END,
           CASE
               WHEN metric ->> 'valueType' = 'TEXT'
                AND metric ->> 'status' = 'AVAILABLE'
                   THEN metric ->> 'textValue'
               ELSE NULL
           END,
           metric ->> 'reasonCode',
           batch_payload #>> '{context,configFingerprint}',
           staged_row ->> 'populationFingerprint',
           (staged_row ->> 'evaluatedAt')::TIMESTAMPTZ
      FROM staged_metrics;
    GET DIAGNOSTICS affected_rows = ROW_COUNT;
    IF affected_rows <> expected_metrics THEN
        RAISE EXCEPTION 'evaluation batch metric coverage mismatch'
            USING ERRCODE = '23514';
    END IF;

    WITH staged_rows AS (
        SELECT item,
               (item ->> 'rowId')::UUID AS row_id,
               (item ->> 'originRowId')::UUID AS origin_row_id
          FROM jsonb_array_elements(batch_payload -> 'rows') item
    ), projected AS (
        SELECT staged_row.*,
               COALESCE(
                   snapshot.effective_verdict,
                   staged_row.item ->> 'systemVerdict'
               ) AS effective_verdict,
               COALESCE(
                   snapshot.review_state,
                   staged_row.item ->> 'systemReviewState'
               ) AS review_state,
               COALESCE(snapshot.review_version, 0) AS review_version
          FROM staged_rows staged_row
          LEFT JOIN public.push_corrected_run_review_snapshots snapshot
            ON snapshot.child_run_id = staged.run_id
           AND snapshot.project_id = staged.project_id
           AND snapshot.origin_row_id = staged_row.origin_row_id
    )
    UPDATE public.push_evaluation_rows target
       SET initial_row_evaluation_id =
               (projected.item ->> 'rowEvaluationId')::UUID,
           latest_row_evaluation_id =
               (projected.item ->> 'rowEvaluationId')::UUID,
           system_verdict = projected.item ->> 'systemVerdict',
           effective_verdict = projected.effective_verdict,
           quality_score = (projected.item ->> 'qualityScore')::NUMERIC,
           max_severity = projected.item ->> 'maxSeverity',
           requires_human_review = (
               projected.item ->> 'requiresHumanReview'
           )::BOOLEAN,
           review_state = projected.review_state,
           review_version = projected.review_version,
           display_metrics_json = projected.item -> 'displayMetrics',
           row_version = target.row_version + 1,
           updated_at = (
               projected.item ->> 'evaluatedAt'
           )::TIMESTAMPTZ
      FROM projected
     WHERE target.id = projected.row_id
       AND target.project_id = staged.project_id
       AND target.run_id = staged.run_id
       AND target.origin_row_id = projected.origin_row_id
       AND target.content_hash = projected.item ->> 'contentHash'
       AND target.user_id_hmac = projected.item ->> 'userIdHmac'
       AND target.initial_row_evaluation_id IS NULL;
    GET DIAGNOSTICS affected_rows = ROW_COUNT;
    IF affected_rows <> staged.row_count THEN
        RAISE EXCEPTION 'evaluation batch row projection coverage mismatch'
            USING ERRCODE = '23514';
    END IF;

    UPDATE public.push_evaluation_jobs job
       SET checkpoint_row_number = staged.next_checkpoint,
           updated_at = GREATEST(job.updated_at, clock_timestamp())
     WHERE job.run_id = staged.run_id
       AND job.project_id = staged.project_id
       AND job.status = 'CLAIMED'
       AND job.lease_owner = staged.lease_owner
       AND job.lease_token = staged.lease_token
       AND job.lease_expires_at > clock_timestamp()
       AND job.checkpoint_row_number = staged.previous_checkpoint;
    GET DIAGNOSTICS affected_rows = ROW_COUNT;
    IF affected_rows <> 1 THEN
        RAISE EXCEPTION 'evaluation batch final checkpoint fence was lost'
            USING ERRCODE = '55000';
    END IF;

    promotion_at := clock_timestamp();
    measured_transaction := GREATEST(
        0,
        FLOOR(EXTRACT(EPOCH FROM (
            promotion_at - transaction_started_at
        )) * 1000)::BIGINT
    );

    INSERT INTO public.push_evaluation_batch_promotions (
        batch_id, project_id, run_id, lease_token,
        previous_checkpoint, next_checkpoint, row_count,
        payload_hash, lock_wait_millis, transaction_millis,
        lease_remaining_millis, promoted_at
    ) VALUES (
        staged.batch_id,
        staged.project_id,
        staged.run_id,
        staged.lease_token,
        staged.previous_checkpoint,
        staged.next_checkpoint,
        staged.row_count,
        staged.payload_hash,
        measured_lock_wait,
        measured_transaction,
        measured_lease_remaining,
        promotion_at
    );

    DELETE FROM public.push_evaluation_batch_staging candidate
     WHERE candidate.batch_id = staged.batch_id;

    batch_id := staged.batch_id;
    project_id := staged.project_id;
    run_id := staged.run_id;
    previous_checkpoint := staged.previous_checkpoint;
    next_checkpoint := staged.next_checkpoint;
    promoted_rows := staged.row_count;
    replay := FALSE;
    lock_wait_millis := measured_lock_wait;
    transaction_millis := measured_transaction;
    lease_remaining_millis := measured_lease_remaining;
    promoted_at := promotion_at;
    RETURN NEXT;
END
$promote_push_evaluation_batch$;

REVOKE ALL ON TABLE
    push_evaluation_batch_staging,
    push_evaluation_batch_promotions
FROM PUBLIC;
REVOKE ALL ON FUNCTION protect_push_evaluation_batch_promotion()
FROM PUBLIC;
REVOKE ALL ON FUNCTION stage_push_evaluation_batch(
    UUID, UUID, UUID, VARCHAR, UUID,
    INTEGER, INTEGER, INTEGER, VARCHAR, JSONB
) FROM PUBLIC;
REVOKE ALL ON FUNCTION promote_push_evaluation_batch(UUID)
FROM PUBLIC;

DO $push_evaluation_batch_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL PRIVILEGES ON TABLE
            push_evaluation_batch_staging,
            push_evaluation_batch_promotions
        FROM qa_runtime;
        REVOKE ALL PRIVILEGES ON FUNCTION
            protect_push_evaluation_batch_promotion(),
            stage_push_evaluation_batch(
                UUID, UUID, UUID, VARCHAR, UUID,
                INTEGER, INTEGER, INTEGER, VARCHAR, JSONB
            ),
            promote_push_evaluation_batch(UUID)
        FROM qa_runtime;
        GRANT EXECUTE ON FUNCTION stage_push_evaluation_batch(
            UUID, UUID, UUID, VARCHAR, UUID,
            INTEGER, INTEGER, INTEGER, VARCHAR, JSONB
        ) TO qa_runtime;
        GRANT EXECUTE ON FUNCTION promote_push_evaluation_batch(UUID)
        TO qa_runtime;
    END IF;
END
$push_evaluation_batch_acl$;
