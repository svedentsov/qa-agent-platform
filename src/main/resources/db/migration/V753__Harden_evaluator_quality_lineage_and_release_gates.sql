-- Fail closed when approval evidence provenance, revoke ownership or
-- annotation-to-revision lineage cannot be proved from durable facts.

ALTER TABLE push_quality_dataset_revisions
    ADD COLUMN contamination_status VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
    ADD COLUMN contamination_reason_code VARCHAR(160),
    ADD CONSTRAINT ck_push_quality_dataset_revision_contamination CHECK (
        contamination_status IN ('UNKNOWN', 'CLEAN', 'CONTAMINATED')
        AND (
            contamination_status IN ('UNKNOWN', 'CLEAN')
                AND contamination_reason_code IS NULL
            OR contamination_status = 'CONTAMINATED'
                AND contamination_reason_code ~ '^[A-Z][A-Z0-9_]{2,159}$'
        )
    ) NOT VALID;

ALTER TABLE push_quality_dataset_revisions
    VALIDATE CONSTRAINT ck_push_quality_dataset_revision_contamination;

COMMENT ON COLUMN push_quality_dataset_revisions.contamination_status IS
    'Fail-closed state derived from append-only attestations. Only CLEAN HELD_OUT revisions may be approval Golden evidence.';
COMMENT ON COLUMN push_quality_dataset_revisions.contamination_reason_code IS
    'Bounded machine-readable reason required only for CONTAMINATED revisions.';

CREATE UNIQUE INDEX uq_push_quality_annotation_published_revision
    ON push_quality_annotation_batches(project_id, published_revision_id)
    WHERE published_revision_id IS NOT NULL;

CREATE INDEX ix_push_quality_dataset_test_runs_operational_identity
    ON push_quality_dataset_test_runs(
        project_id, operational_run_id, status, id
    )
    WHERE operational_run_id IS NOT NULL;

ALTER TABLE push_semantic_llm_exchanges
    ADD COLUMN provider_name VARCHAR(120),
    ADD COLUMN token_usage_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN input_tokens INTEGER,
    ADD COLUMN output_tokens INTEGER,
    ADD CONSTRAINT ck_push_semantic_llm_exchange_provider_v753 CHECK (
        provider_name IS NULL OR btrim(provider_name) <> ''
    ) NOT VALID,
    ADD CONSTRAINT ck_push_semantic_llm_exchange_tokens_v753 CHECK (
        token_usage_confirmed
            AND input_tokens IS NOT NULL
            AND input_tokens >= 0
            AND output_tokens IS NOT NULL
            AND output_tokens >= 0
        OR NOT token_usage_confirmed
            AND input_tokens IS NULL
            AND output_tokens IS NULL
    ) NOT VALID;

ALTER TABLE push_semantic_llm_exchanges
    VALIDATE CONSTRAINT ck_push_semantic_llm_exchange_provider_v753,
    VALIDATE CONSTRAINT ck_push_semantic_llm_exchange_tokens_v753;

COMMENT ON COLUMN push_semantic_llm_exchanges.provider_name IS
    'Authoritative provider identity emitted by the concrete provider adapter. NULL means legacy/unavailable, never an inferred provider.';
COMMENT ON COLUMN push_semantic_llm_exchanges.token_usage_confirmed IS
    'True only when the provider response authoritatively supplied token usage. Historical and unconfirmed exchanges remain false and fail closed for priced attribution.';
COMMENT ON COLUMN push_semantic_llm_exchanges.input_tokens IS
    'Authoritative provider-reported input token count; present exactly when token_usage_confirmed is true.';
COMMENT ON COLUMN push_semantic_llm_exchanges.output_tokens IS
    'Authoritative provider-reported output token count; present exactly when token_usage_confirmed is true.';

ALTER TABLE push_semantic_stage_attempts
    ADD COLUMN evaluator_version_id UUID,
    ADD CONSTRAINT fk_push_semantic_stage_attempt_evaluator_version_v753
        FOREIGN KEY (evaluator_version_id)
        REFERENCES push_evaluator_template_versions(id)
        ON DELETE RESTRICT;

COMMENT ON COLUMN push_semantic_stage_attempts.evaluator_version_id IS
    'Exact immutable evaluator identity for one-member CONFIGURABLE_EVALUATOR_EXECUTE. A server-reserved shared configurable call remains NULL and is authorized only by its complete immutable member set.';

CREATE UNIQUE INDEX uq_push_semantic_stage_attempt_scope_v753
    ON push_semantic_stage_attempts(project_id, run_id, id);

CREATE OR REPLACE FUNCTION validate_push_semantic_attempt_evaluator_identity_v753()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    exact_binding_count BIGINT;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF NEW.project_id IS DISTINCT FROM OLD.project_id
           OR NEW.run_id IS DISTINCT FROM OLD.run_id
           OR NEW.semantic_task_type IS DISTINCT FROM OLD.semantic_task_type
           OR NEW.evaluator_version_id
               IS DISTINCT FROM OLD.evaluator_version_id THEN
            RAISE EXCEPTION 'Semantic attempt evaluator identity is immutable'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    IF NEW.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE' THEN
        -- Configurable semantic attempt requires exact evaluator identity for
        -- the production one-evaluator path. The only nullable alternative is
        -- a server-reserved shared call whose complete membership is checked
        -- again before any provider exchange.
        IF NEW.evaluator_version_id IS NOT NULL THEN
            SELECT count(*)
              INTO exact_binding_count
              FROM push_evaluation_runs run
              JOIN push_evaluator_profile_publications publication
                ON publication.project_id = run.project_id
               AND publication.profile_id = run.profile_id
               AND publication.profile_version = run.profile_version
             CROSS JOIN LATERAL jsonb_array_elements(
                 publication.evaluator_bindings_json
             ) binding
             WHERE run.project_id = NEW.project_id
               AND run.id = NEW.run_id
               AND binding ->> 'evaluatorVersionId'
                   = NEW.evaluator_version_id::TEXT
               AND binding ->> 'taskType' = NEW.semantic_task_type;

            IF exact_binding_count <> 1 THEN
                RAISE EXCEPTION 'Configurable semantic attempt lacks one exact run-publication binding'
                    USING ERRCODE = '23514';
            END IF;
        END IF;
    ELSIF NEW.evaluator_version_id IS NOT NULL THEN
        RAISE EXCEPTION 'Shared semantic attempt cannot claim one evaluator identity'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

-- The name deliberately sorts after trg_push_semantic_stage_attempts_scope:
-- that older trigger first derives the immutable project/run coordinates.
CREATE TRIGGER trg_z_push_semantic_attempt_evaluator_identity_v753
    BEFORE INSERT OR UPDATE ON push_semantic_stage_attempts
    FOR EACH ROW
    EXECUTE FUNCTION validate_push_semantic_attempt_evaluator_identity_v753();

CREATE TABLE push_evaluator_quality_attempt_members (
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    attempt_id UUID NOT NULL,
    evaluator_version_id UUID NOT NULL,
    allocation_method VARCHAR(80) NOT NULL,
    allocation_fraction NUMERIC(20, 16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    PRIMARY KEY (
        project_id, run_id, attempt_id, evaluator_version_id
    ),
    CONSTRAINT fk_push_evaluator_quality_attempt_member_attempt
        FOREIGN KEY (project_id, run_id, attempt_id)
        REFERENCES push_semantic_stage_attempts(project_id, run_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_attempt_member_version
        FOREIGN KEY (evaluator_version_id)
        REFERENCES push_evaluator_template_versions(id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_attempt_member_values CHECK (
        allocation_method IN (
            'SINGLE', 'EQUAL_BY_BOUND_EVALUATOR_V1'
        )
        AND allocation_fraction > 0
        AND allocation_fraction <= 1
    )
);

CREATE INDEX ix_push_evaluator_quality_attempt_member_query
    ON push_evaluator_quality_attempt_members(
        project_id, run_id, evaluator_version_id, attempt_id
    );

CREATE OR REPLACE FUNCTION validate_push_evaluator_quality_attempt_member()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    attempt_task_type VARCHAR(40);
    attempt_evaluator_version_id UUID;
    attempt_started_at TIMESTAMPTZ;
    exact_binding_count BIGINT;
BEGIN
    SELECT attempt.semantic_task_type,
           attempt.evaluator_version_id,
           attempt.started_at,
           count(*) FILTER (
               WHERE binding ->> 'evaluatorVersionId'
                         = NEW.evaluator_version_id::TEXT
                 AND binding ->> 'taskType'
                         = attempt.semantic_task_type
           )
      INTO attempt_task_type, attempt_evaluator_version_id,
           attempt_started_at,
           exact_binding_count
      FROM push_semantic_stage_attempts attempt
      JOIN push_evaluation_runs run
        ON run.id = attempt.run_id
       AND run.project_id = attempt.project_id
      JOIN push_evaluator_profile_publications publication
        ON publication.project_id = run.project_id
       AND publication.profile_id = run.profile_id
       AND publication.profile_version = run.profile_version
     CROSS JOIN LATERAL jsonb_array_elements(
         publication.evaluator_bindings_json
     ) binding
     WHERE attempt.id = NEW.attempt_id
       AND attempt.project_id = NEW.project_id
       AND attempt.run_id = NEW.run_id
     GROUP BY attempt.semantic_task_type,
              attempt.evaluator_version_id,
              attempt.started_at;

    IF attempt_task_type IS NULL OR exact_binding_count <> 1 THEN
        RAISE EXCEPTION 'Evaluator attempt member lacks exact run-publication authority'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.created_at < attempt_started_at OR EXISTS (
        SELECT 1
          FROM push_semantic_llm_exchanges exchange
         WHERE exchange.attempt_id = NEW.attempt_id
    ) THEN
        RAISE EXCEPTION 'Evaluator attempt membership must be reserved before provider execution'
            USING ERRCODE = '23514';
    END IF;

    IF attempt_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE' THEN
        IF attempt_evaluator_version_id IS NOT NULL AND (
            attempt_evaluator_version_id
                IS DISTINCT FROM NEW.evaluator_version_id
            OR NEW.allocation_method <> 'SINGLE'
            OR NEW.allocation_fraction <> 1
        ) THEN
            RAISE EXCEPTION 'Configurable semantic attempt member must be its exact single evaluator'
                USING ERRCODE = '23514';
        ELSIF attempt_evaluator_version_id IS NULL
              AND NEW.allocation_method
                  <> 'EQUAL_BY_BOUND_EVALUATOR_V1' THEN
            RAISE EXCEPTION 'Shared configurable attempt requires equal server-reserved evaluator membership'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_attempt_member_validate
    BEFORE INSERT ON push_evaluator_quality_attempt_members
    FOR EACH ROW
    EXECUTE FUNCTION validate_push_evaluator_quality_attempt_member();

CREATE OR REPLACE FUNCTION check_push_evaluator_quality_attempt_members()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    member_count BIGINT;
    method_count BIGINT;
    allocation_method_value VARCHAR(80);
    allocated_fraction NUMERIC(30, 16);
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(
            NEW.project_id, NEW.run_id, NEW.attempt_id
        )::TEXT,
        753
    ));

    SELECT count(*),
           count(DISTINCT allocation_method),
           min(allocation_method),
           COALESCE(sum(allocation_fraction), 0)
      INTO member_count, method_count, allocation_method_value,
           allocated_fraction
      FROM push_evaluator_quality_attempt_members member
     WHERE member.project_id = NEW.project_id
       AND member.run_id = NEW.run_id
       AND member.attempt_id = NEW.attempt_id;

    IF method_count <> 1 OR allocated_fraction <> 1 THEN
        RAISE EXCEPTION 'Evaluator attempt membership must use one method and sum to one'
            USING ERRCODE = '23514';
    END IF;

    IF allocation_method_value = 'SINGLE' AND (
        member_count <> 1 OR NEW.allocation_fraction <> 1
    ) THEN
        RAISE EXCEPTION 'SINGLE evaluator membership requires one full member'
            USING ERRCODE = '23514';
    END IF;

    IF allocation_method_value = 'EQUAL_BY_BOUND_EVALUATOR_V1' THEN
        IF member_count <= 1 OR EXISTS (
            WITH ranked AS (
                SELECT member.evaluator_version_id,
                       member.allocation_fraction,
                       row_number() OVER (
                           ORDER BY member.evaluator_version_id
                       ) AS position,
                       count(*) OVER () AS total,
                       trunc(1::NUMERIC / count(*) OVER (), 16)
                           AS base_fraction
                  FROM push_evaluator_quality_attempt_members member
                 WHERE member.project_id = NEW.project_id
                   AND member.run_id = NEW.run_id
                   AND member.attempt_id = NEW.attempt_id
            )
            SELECT 1
              FROM ranked
             WHERE allocation_fraction <> CASE
                 WHEN position = total THEN
                     1 - base_fraction * (total - 1)
                 ELSE base_fraction
             END
        ) THEN
            RAISE EXCEPTION 'Equal evaluator membership fractions are not deterministic'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_evaluator_quality_attempt_members_complete
    AFTER INSERT ON push_evaluator_quality_attempt_members
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION check_push_evaluator_quality_attempt_members();

CREATE OR REPLACE FUNCTION reserve_push_evaluator_quality_configurable_member()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE'
       AND NEW.evaluator_version_id IS NOT NULL THEN
        INSERT INTO push_evaluator_quality_attempt_members (
            project_id, run_id, attempt_id, evaluator_version_id,
            allocation_method, allocation_fraction, created_at
        ) VALUES (
            NEW.project_id, NEW.run_id, NEW.id,
            NEW.evaluator_version_id, 'SINGLE', 1, NEW.started_at
        );
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_push_semantic_attempt_reserve_configurable_member_v753
    AFTER INSERT ON push_semantic_stage_attempts
    FOR EACH ROW
    EXECUTE FUNCTION reserve_push_evaluator_quality_configurable_member();

CREATE TRIGGER trg_push_evaluator_quality_attempt_member_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_attempt_members
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_evaluator_quality_attempt_member_no_truncate
    BEFORE TRUNCATE ON push_evaluator_quality_attempt_members
    FOR EACH STATEMENT EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_evaluator_quality_attempt_members FROM PUBLIC;
REVOKE ALL ON TABLE push_evaluator_quality_attempt_members FROM qa_runtime;
GRANT SELECT, INSERT ON TABLE
    push_evaluator_quality_attempt_members TO qa_runtime;

COMMENT ON TABLE push_evaluator_quality_attempt_members IS
    'Append-only server-planned evaluator membership reserved before provider execution. It is the single authority for causal allocation method and fraction.';

CREATE OR REPLACE FUNCTION reserve_push_evaluator_quality_shared_call_v753(
    p_project_id UUID,
    p_run_id UUID,
    p_semantic_batch_id UUID,
    p_attempt_id UUID,
    p_evaluator_codes TEXT[]
)
RETURNS INTEGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    attempt_row push_semantic_stage_attempts%ROWTYPE;
    expected_version_ids UUID[];
    expected_count INTEGER;
    existing_count INTEGER;
    reservation_time TIMESTAMPTZ;
BEGIN
    IF p_project_id IS NULL
       OR p_run_id IS NULL
       OR p_semantic_batch_id IS NULL
       OR p_attempt_id IS NULL
       OR p_evaluator_codes IS NULL
       OR array_ndims(p_evaluator_codes) <> 1
       OR cardinality(p_evaluator_codes) < 2
       OR EXISTS (
           SELECT 1
             FROM unnest(p_evaluator_codes) requested(code)
            WHERE code IS NULL
               OR code <> btrim(code)
               OR code !~ '^[A-Z][A-Z0-9_]{2,159}$'
       )
       OR (
           SELECT count(DISTINCT code)
             FROM unnest(p_evaluator_codes) requested(code)
       ) <> cardinality(p_evaluator_codes) THEN
        RAISE EXCEPTION 'Shared evaluator reservation requires at least two unique canonical evaluator codes'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(p_project_id, p_run_id, p_attempt_id)::TEXT,
        753
    ));

    SELECT attempt.*
      INTO attempt_row
      FROM push_semantic_stage_attempts attempt
     WHERE attempt.id = p_attempt_id
       AND attempt.project_id = p_project_id
       AND attempt.run_id = p_run_id
       AND attempt.semantic_batch_id = p_semantic_batch_id
     FOR UPDATE;

    IF NOT FOUND
       OR attempt_row.semantic_task_type
           <> 'CONFIGURABLE_EVALUATOR_EXECUTE'
       OR attempt_row.evaluator_version_id IS NOT NULL
       OR attempt_row.status <> 'RUNNING' THEN
        RAISE EXCEPTION 'Shared evaluator reservation requires one RUNNING unbound configurable attempt'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_llm_exchanges exchange
         WHERE exchange.attempt_id = p_attempt_id
           AND exchange.project_id = p_project_id
           AND exchange.run_id = p_run_id
           AND exchange.semantic_batch_id = p_semantic_batch_id
    ) THEN
        RAISE EXCEPTION 'Shared evaluator membership must be reserved before provider execution'
            USING ERRCODE = '23514';
    END IF;

    WITH requested AS (
        SELECT code
          FROM unnest(p_evaluator_codes) requested(code)
    ), binding_matches AS (
        SELECT requested.code,
               evaluator_version.id AS evaluator_version_id
          FROM requested
          JOIN push_evaluation_runs run
            ON run.project_id = p_project_id
           AND run.id = p_run_id
          JOIN push_evaluator_profile_publications publication
            ON publication.project_id = run.project_id
           AND publication.profile_id = run.profile_id
           AND publication.profile_version = run.profile_version
         CROSS JOIN LATERAL jsonb_array_elements(
             publication.evaluator_bindings_json
         ) binding
          JOIN push_evaluator_template_versions evaluator_version
            ON evaluator_version.id
                = (binding ->> 'evaluatorVersionId')::UUID
           AND evaluator_version.evaluator_code = requested.code
           AND evaluator_version.version_number
                = (binding ->> 'evaluatorVersion')::INTEGER
         WHERE binding ->> 'evaluatorCode' = requested.code
           AND binding ->> 'taskType'
               = 'CONFIGURABLE_EVALUATOR_EXECUTE'
    ), exact_bindings AS (
        SELECT code,
               (array_agg(
                   evaluator_version_id ORDER BY evaluator_version_id
               ))[1] AS evaluator_version_id
          FROM binding_matches
         GROUP BY code
        HAVING count(*) = 1
    )
    SELECT array_agg(evaluator_version_id ORDER BY evaluator_version_id),
           count(*)::INTEGER
      INTO expected_version_ids, expected_count
      FROM exact_bindings;

    IF expected_count <> cardinality(p_evaluator_codes) THEN
        RAISE EXCEPTION 'Shared evaluator reservation lacks one exact immutable run-publication binding per code'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)::INTEGER
      INTO existing_count
      FROM push_evaluator_quality_attempt_members member
     WHERE member.project_id = p_project_id
       AND member.run_id = p_run_id
       AND member.attempt_id = p_attempt_id;

    IF existing_count = 0 THEN
        reservation_time := GREATEST(
            clock_timestamp(), attempt_row.started_at
        );
        WITH ranked AS (
            SELECT evaluator_version_id,
                   row_number() OVER (
                       ORDER BY evaluator_version_id
                   ) AS position,
                   count(*) OVER () AS total,
                   trunc(1::NUMERIC / count(*) OVER (), 16)
                       AS base_fraction
              FROM unnest(expected_version_ids)
                  expected(evaluator_version_id)
        )
        INSERT INTO push_evaluator_quality_attempt_members (
            project_id, run_id, attempt_id, evaluator_version_id,
            allocation_method, allocation_fraction, created_at
        )
        SELECT p_project_id, p_run_id, p_attempt_id,
               evaluator_version_id,
               'EQUAL_BY_BOUND_EVALUATOR_V1',
               CASE
                   WHEN position = total THEN
                       1 - base_fraction * (total - 1)
                   ELSE base_fraction
               END,
               reservation_time
          FROM ranked;
    ELSIF existing_count <> expected_count OR EXISTS (
        WITH ranked AS (
            SELECT evaluator_version_id,
                   row_number() OVER (
                       ORDER BY evaluator_version_id
                   ) AS position,
                   count(*) OVER () AS total,
                   trunc(1::NUMERIC / count(*) OVER (), 16)
                       AS base_fraction
              FROM unnest(expected_version_ids)
                  expected(evaluator_version_id)
        ), expected AS (
            SELECT evaluator_version_id,
                   CASE
                       WHEN position = total THEN
                           1 - base_fraction * (total - 1)
                       ELSE base_fraction
                   END AS allocation_fraction
              FROM ranked
        ), stored AS (
            SELECT member.evaluator_version_id,
                   member.allocation_method,
                   member.allocation_fraction
              FROM push_evaluator_quality_attempt_members member
             WHERE member.project_id = p_project_id
               AND member.run_id = p_run_id
               AND member.attempt_id = p_attempt_id
        )
        SELECT 1
          FROM expected
          FULL JOIN stored USING (evaluator_version_id)
         WHERE expected.evaluator_version_id IS NULL
            OR stored.evaluator_version_id IS NULL
            OR stored.allocation_method
                <> 'EQUAL_BY_BOUND_EVALUATOR_V1'
            OR stored.allocation_fraction
                IS DISTINCT FROM expected.allocation_fraction
    ) THEN
        RAISE EXCEPTION 'Shared evaluator reservation replay does not match immutable membership'
            USING ERRCODE = '23514';
    END IF;

    RETURN expected_count;
END;
$$;

REVOKE ALL ON FUNCTION reserve_push_evaluator_quality_shared_call_v753(
    UUID, UUID, UUID, UUID, TEXT[]
) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION reserve_push_evaluator_quality_shared_call_v753(
    UUID, UUID, UUID, UUID, TEXT[]
) TO qa_runtime;

CREATE OR REPLACE FUNCTION validate_push_semantic_exchange_membership_v753()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    attempt_task_type VARCHAR(80);
    attempt_evaluator_version_id UUID;
    member_count BIGINT;
    method_count BIGINT;
    allocated_fraction NUMERIC(30, 16);
    latest_member_created_at TIMESTAMPTZ;
BEGIN
    SELECT attempt.semantic_task_type,
           attempt.evaluator_version_id
      INTO attempt_task_type, attempt_evaluator_version_id
      FROM push_semantic_stage_attempts attempt
     WHERE attempt.id = NEW.attempt_id
       AND attempt.project_id = NEW.project_id
       AND attempt.run_id = NEW.run_id
       AND attempt.semantic_batch_id = NEW.semantic_batch_id
       AND attempt.semantic_task_type = NEW.semantic_task_type;

    SELECT count(member.evaluator_version_id),
           count(DISTINCT member.allocation_method),
           COALESCE(sum(member.allocation_fraction), 0),
           max(member.created_at)
      INTO member_count, method_count, allocated_fraction,
           latest_member_created_at
      FROM push_semantic_stage_attempts attempt
      LEFT JOIN push_evaluator_quality_attempt_members member
        ON member.project_id = attempt.project_id
       AND member.run_id = attempt.run_id
       AND member.attempt_id = attempt.id
     WHERE attempt.id = NEW.attempt_id
       AND attempt.project_id = NEW.project_id
       AND attempt.run_id = NEW.run_id
       AND attempt.semantic_batch_id = NEW.semantic_batch_id
       AND attempt.semantic_task_type = NEW.semantic_task_type;

    IF member_count = 0
       OR method_count <> 1
       OR allocated_fraction <> 1
       OR latest_member_created_at > NEW.created_at
       OR attempt_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE'
          AND attempt_evaluator_version_id IS NULL
          AND (
              member_count < 2
              OR NOT EXISTS (
                  SELECT 1
                    FROM push_evaluator_quality_attempt_members member
                   WHERE member.project_id = NEW.project_id
                     AND member.run_id = NEW.run_id
                     AND member.attempt_id = NEW.attempt_id
                     AND member.allocation_method
                         = 'EQUAL_BY_BOUND_EVALUATOR_V1'
              )
          ) THEN
        RAISE EXCEPTION 'Semantic provider exchange requires complete pre-call evaluator membership'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_semantic_exchange_membership_v753
    BEFORE INSERT ON push_semantic_llm_exchanges
    FOR EACH ROW
    EXECUTE FUNCTION validate_push_semantic_exchange_membership_v753();

CREATE TABLE push_evaluator_quality_attempt_attributions (
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    attempt_id UUID NOT NULL,
    evaluator_version_id UUID NOT NULL,
    attribution_status VARCHAR(24) NOT NULL,
    provider VARCHAR(120) NOT NULL,
    model VARCHAR(200) NOT NULL,
    currency CHAR(3) NOT NULL,
    rate_card_version_id UUID,
    created_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (
        project_id, run_id, attempt_id, evaluator_version_id
    ),
    CONSTRAINT fk_push_evaluator_quality_attribution_member
        FOREIGN KEY (
            project_id, run_id, attempt_id, evaluator_version_id
        ) REFERENCES push_evaluator_quality_attempt_members(
            project_id, run_id, attempt_id, evaluator_version_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_attribution_rate_card
        FOREIGN KEY (rate_card_version_id)
        REFERENCES push_evaluator_quality_rate_card_versions(id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_attribution_values CHECK (
        attribution_status IN (
            'EXACT', 'ALLOCATED', 'NOT_CONFIGURED', 'UNAVAILABLE'
        )
        AND btrim(provider) <> ''
        AND btrim(model) <> ''
        AND currency ~ '^[A-Z]{3}$'
        AND (
            attribution_status IN ('EXACT', 'ALLOCATED')
                AND rate_card_version_id IS NOT NULL
            OR attribution_status IN ('NOT_CONFIGURED', 'UNAVAILABLE')
                AND rate_card_version_id IS NULL
        )
    )
);

CREATE INDEX ix_push_evaluator_quality_attempt_attribution_query
    ON push_evaluator_quality_attempt_attributions(
        project_id, run_id, evaluator_version_id, attempt_id
    );

CREATE OR REPLACE FUNCTION validate_push_evaluator_quality_attempt_attribution()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    attempt_started_at TIMESTAMPTZ;
    member_created_at TIMESTAMPTZ;
    member_method VARCHAR(80);
    member_count BIGINT;
    token_usage_confirmed BOOLEAN;
    authoritative_rate_card_id UUID;
    authoritative_currency CHAR(3);
    expected_rate_card_id UUID;
    expected_status VARCHAR(24);
BEGIN
    SELECT attempt.started_at,
           member.created_at,
           member.allocation_method,
           exchange.token_usage_confirmed
      INTO attempt_started_at, member_created_at, member_method,
           token_usage_confirmed
      FROM push_evaluator_quality_attempt_members member
      JOIN push_semantic_stage_attempts attempt
        ON attempt.id = member.attempt_id
       AND attempt.project_id = member.project_id
       AND attempt.run_id = member.run_id
      JOIN push_semantic_llm_exchanges exchange
        ON exchange.attempt_id = attempt.id
       AND exchange.project_id = attempt.project_id
       AND exchange.run_id = attempt.run_id
       AND exchange.semantic_batch_id = attempt.semantic_batch_id
       AND exchange.semantic_task_type = attempt.semantic_task_type
       AND exchange.provider_name = NEW.provider
       AND exchange.model_name = NEW.model
     WHERE member.project_id = NEW.project_id
       AND member.run_id = NEW.run_id
       AND member.attempt_id = NEW.attempt_id
       AND member.evaluator_version_id = NEW.evaluator_version_id;

    IF attempt_started_at IS NULL THEN
        RAISE EXCEPTION 'Evaluator attempt attribution lacks exchange-backed membership authority'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.created_at < member_created_at THEN
        RAISE EXCEPTION 'Evaluator attempt attribution predates membership reservation'
            USING ERRCODE = '23514';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(NEW.provider, NEW.model)::TEXT,
        753
    ));

    SELECT count(*)
      INTO member_count
      FROM push_evaluator_quality_attempt_members member
     WHERE member.project_id = NEW.project_id
       AND member.run_id = NEW.run_id
       AND member.attempt_id = NEW.attempt_id;

    SELECT card.id, card.currency
      INTO authoritative_rate_card_id, authoritative_currency
     FROM push_evaluator_quality_rate_card_versions card
     WHERE card.provider = NEW.provider
       AND card.model = NEW.model
       AND card.currency = NEW.currency
       AND card.effective_from <= attempt_started_at
       AND (
           card.effective_until IS NULL
           OR card.effective_until > attempt_started_at
       )
     ORDER BY card.effective_from DESC, card.id DESC
     LIMIT 1;

    IF NOT token_usage_confirmed THEN
        expected_status := 'UNAVAILABLE';
        expected_rate_card_id := NULL;
    ELSIF authoritative_rate_card_id IS NULL THEN
        expected_status := 'NOT_CONFIGURED';
        expected_rate_card_id := NULL;
    ELSIF member_method = 'SINGLE' AND member_count = 1 THEN
        expected_status := 'EXACT';
        expected_rate_card_id := authoritative_rate_card_id;
    ELSIF member_method = 'EQUAL_BY_BOUND_EVALUATOR_V1'
          AND member_count > 1 THEN
        expected_status := 'ALLOCATED';
        expected_rate_card_id := authoritative_rate_card_id;
    ELSE
        RAISE EXCEPTION 'Evaluator attempt membership is incomplete for attribution'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.attribution_status <> expected_status
       OR NEW.rate_card_version_id
           IS DISTINCT FROM expected_rate_card_id
       OR expected_rate_card_id IS NOT NULL
          AND NEW.currency <> authoritative_currency THEN
        RAISE EXCEPTION 'Evaluator attempt attribution does not match authoritative usage and rate card'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_attempt_attribution_validate
    BEFORE INSERT ON push_evaluator_quality_attempt_attributions
    FOR EACH ROW
    EXECUTE FUNCTION validate_push_evaluator_quality_attempt_attribution();

CREATE OR REPLACE FUNCTION check_push_evaluator_quality_attempt_attributions()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    member_count BIGINT;
    attribution_count BIGINT;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(
            NEW.project_id, NEW.run_id, NEW.attempt_id
        )::TEXT,
        753
    ));

    SELECT count(*)
      INTO member_count
      FROM push_evaluator_quality_attempt_members member
     WHERE member.project_id = NEW.project_id
       AND member.run_id = NEW.run_id
       AND member.attempt_id = NEW.attempt_id;

    SELECT count(*)
      INTO attribution_count
      FROM push_evaluator_quality_attempt_attributions attribution
     WHERE attribution.project_id = NEW.project_id
       AND attribution.run_id = NEW.run_id
       AND attribution.attempt_id = NEW.attempt_id;

    IF attribution_count <> member_count THEN
        RAISE EXCEPTION 'Evaluator attempt attribution must cover every reserved member atomically'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_evaluator_quality_attempt_attributions_complete
    AFTER INSERT ON push_evaluator_quality_attempt_attributions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION check_push_evaluator_quality_attempt_attributions();

CREATE TRIGGER trg_push_evaluator_quality_attempt_attribution_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_attempt_attributions
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_evaluator_quality_attempt_attribution_no_truncate
    BEFORE TRUNCATE ON push_evaluator_quality_attempt_attributions
    FOR EACH STATEMENT EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_evaluator_quality_attempt_attributions FROM PUBLIC;
REVOKE ALL ON TABLE push_evaluator_quality_attempt_attributions FROM qa_runtime;
GRANT SELECT, INSERT ON TABLE
    push_evaluator_quality_attempt_attributions TO qa_runtime;

COMMENT ON TABLE push_evaluator_quality_attempt_attributions IS
    'Append-only server-authored cost outcome for every pre-reserved evaluator member. Allocation method and fraction live only in the immutable membership authority.';

CREATE OR REPLACE FUNCTION record_push_evaluator_quality_shared_call_v753(
    p_project_id UUID,
    p_run_id UUID,
    p_semantic_batch_id UUID,
    p_attempt_id UUID,
    p_evaluator_codes TEXT[],
    p_currency CHAR(3)
)
RETURNS TABLE (
    disposition VARCHAR(16),
    token_usage_confirmed BOOLEAN,
    input_tokens INTEGER,
    output_tokens INTEGER
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    attempt_row push_semantic_stage_attempts%ROWTYPE;
    exchange_row push_semantic_llm_exchanges%ROWTYPE;
    expected_version_ids UUID[];
    expected_count INTEGER;
    member_count INTEGER;
    attribution_count INTEGER;
    inserted_count INTEGER;
    effective_rate_card_id UUID;
    effective_rate_card_currency CHAR(3);
    expected_status VARCHAR(24);
BEGIN
    IF p_project_id IS NULL
       OR p_run_id IS NULL
       OR p_semantic_batch_id IS NULL
       OR p_attempt_id IS NULL
       OR p_evaluator_codes IS NULL
       OR array_ndims(p_evaluator_codes) <> 1
       OR cardinality(p_evaluator_codes) < 2
       OR p_currency IS NULL
       OR btrim(p_currency) !~ '^[A-Z]{3}$'
       OR EXISTS (
           SELECT 1
             FROM unnest(p_evaluator_codes) requested(code)
            WHERE code IS NULL
               OR code <> btrim(code)
               OR code !~ '^[A-Z][A-Z0-9_]{2,159}$'
       )
       OR (
           SELECT count(DISTINCT code)
             FROM unnest(p_evaluator_codes) requested(code)
       ) <> cardinality(p_evaluator_codes) THEN
        RAISE EXCEPTION 'Shared evaluator attribution command is invalid'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(p_project_id, p_run_id, p_attempt_id)::TEXT,
        753
    ));

    SELECT attempt.*
      INTO attempt_row
      FROM push_semantic_stage_attempts attempt
     WHERE attempt.id = p_attempt_id
       AND attempt.project_id = p_project_id
       AND attempt.run_id = p_run_id
       AND attempt.semantic_batch_id = p_semantic_batch_id
     FOR UPDATE;

    IF NOT FOUND
       OR attempt_row.semantic_task_type
           <> 'CONFIGURABLE_EVALUATOR_EXECUTE'
       OR attempt_row.evaluator_version_id IS NOT NULL
       OR attempt_row.status <> 'RUNNING' THEN
        RAISE EXCEPTION 'Shared evaluator attribution requires one RUNNING unbound configurable attempt'
            USING ERRCODE = '23514';
    END IF;

    WITH requested AS (
        SELECT code
          FROM unnest(p_evaluator_codes) requested(code)
    ), binding_matches AS (
        SELECT requested.code,
               evaluator_version.id AS evaluator_version_id
          FROM requested
          JOIN push_evaluation_runs run
            ON run.project_id = p_project_id
           AND run.id = p_run_id
          JOIN push_evaluator_profile_publications publication
            ON publication.project_id = run.project_id
           AND publication.profile_id = run.profile_id
           AND publication.profile_version = run.profile_version
         CROSS JOIN LATERAL jsonb_array_elements(
             publication.evaluator_bindings_json
         ) binding
          JOIN push_evaluator_template_versions evaluator_version
            ON evaluator_version.id
                = (binding ->> 'evaluatorVersionId')::UUID
           AND evaluator_version.evaluator_code = requested.code
           AND evaluator_version.version_number
                = (binding ->> 'evaluatorVersion')::INTEGER
         WHERE binding ->> 'evaluatorCode' = requested.code
           AND binding ->> 'taskType'
               = 'CONFIGURABLE_EVALUATOR_EXECUTE'
    ), exact_bindings AS (
        SELECT code,
               (array_agg(
                   evaluator_version_id ORDER BY evaluator_version_id
               ))[1] AS evaluator_version_id
          FROM binding_matches
         GROUP BY code
        HAVING count(*) = 1
    )
    SELECT array_agg(evaluator_version_id ORDER BY evaluator_version_id),
           count(*)::INTEGER
      INTO expected_version_ids, expected_count
      FROM exact_bindings;

    IF expected_count <> cardinality(p_evaluator_codes) THEN
        RAISE EXCEPTION 'Shared evaluator attribution lacks one exact immutable run-publication binding per code'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)::INTEGER
      INTO member_count
      FROM push_evaluator_quality_attempt_members member
     WHERE member.project_id = p_project_id
       AND member.run_id = p_run_id
       AND member.attempt_id = p_attempt_id;

    IF member_count <> expected_count
       OR member_count < 2
       OR EXISTS (
           WITH expected AS (
               SELECT evaluator_version_id
                 FROM unnest(expected_version_ids)
                     value(evaluator_version_id)
           ), stored AS (
               SELECT member.evaluator_version_id,
                      member.allocation_method,
                      member.allocation_fraction
                 FROM push_evaluator_quality_attempt_members member
                WHERE member.project_id = p_project_id
                  AND member.run_id = p_run_id
                  AND member.attempt_id = p_attempt_id
           )
           SELECT 1
             FROM expected
             FULL JOIN stored USING (evaluator_version_id)
            WHERE expected.evaluator_version_id IS NULL
               OR stored.evaluator_version_id IS NULL
               OR stored.allocation_method
                   <> 'EQUAL_BY_BOUND_EVALUATOR_V1'
       )
       OR (
           SELECT sum(member.allocation_fraction) <> 1
              FROM push_evaluator_quality_attempt_members member
             WHERE member.project_id = p_project_id
               AND member.run_id = p_run_id
               AND member.attempt_id = p_attempt_id
       ) THEN
        RAISE EXCEPTION 'Shared evaluator attribution does not match immutable reserved membership'
            USING ERRCODE = '23514';
    END IF;

    SELECT exchange.*
      INTO exchange_row
      FROM push_semantic_llm_exchanges exchange
     WHERE exchange.attempt_id = p_attempt_id
       AND exchange.project_id = p_project_id
       AND exchange.run_id = p_run_id
       AND exchange.semantic_batch_id = p_semantic_batch_id
       AND exchange.semantic_task_type
           = 'CONFIGURABLE_EVALUATOR_EXECUTE'
     FOR SHARE;

    IF NOT FOUND
       OR exchange_row.provider_name IS NULL
       OR btrim(exchange_row.provider_name) = ''
       OR exchange_row.model_name IS NULL
       OR btrim(exchange_row.model_name) = '' THEN
        RAISE EXCEPTION 'Shared evaluator attribution requires one exact durable provider exchange'
            USING ERRCODE = '23514';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(
            exchange_row.provider_name, exchange_row.model_name
        )::TEXT,
        753
    ));

    SELECT card.id, card.currency
      INTO effective_rate_card_id, effective_rate_card_currency
      FROM push_evaluator_quality_rate_card_versions card
     WHERE card.provider = exchange_row.provider_name
       AND card.model = exchange_row.model_name
       AND card.currency = p_currency
       AND card.effective_from <= attempt_row.started_at
       AND (
           card.effective_until IS NULL
           OR card.effective_until > attempt_row.started_at
       )
     ORDER BY card.effective_from DESC, card.id DESC
     LIMIT 1;

    IF NOT exchange_row.token_usage_confirmed THEN
        expected_status := 'UNAVAILABLE';
        effective_rate_card_id := NULL;
    ELSIF effective_rate_card_id IS NULL THEN
        expected_status := 'NOT_CONFIGURED';
    ELSE
        expected_status := 'ALLOCATED';
    END IF;

    INSERT INTO push_evaluator_quality_attempt_attributions (
        project_id, run_id, attempt_id, evaluator_version_id,
        attribution_status, provider, model, currency,
        rate_card_version_id, created_at
    )
    SELECT member.project_id, member.run_id, member.attempt_id,
           member.evaluator_version_id, expected_status,
           exchange_row.provider_name, exchange_row.model_name,
           CASE
               WHEN effective_rate_card_id IS NULL THEN p_currency
               ELSE effective_rate_card_currency
           END,
           effective_rate_card_id, exchange_row.created_at
      FROM push_evaluator_quality_attempt_members member
     WHERE member.project_id = p_project_id
       AND member.run_id = p_run_id
       AND member.attempt_id = p_attempt_id
     ORDER BY member.evaluator_version_id
    ON CONFLICT (
        project_id, run_id, attempt_id, evaluator_version_id
    ) DO NOTHING;
    GET DIAGNOSTICS inserted_count = ROW_COUNT;

    SELECT count(*)::INTEGER
      INTO attribution_count
      FROM push_evaluator_quality_attempt_attributions attribution
     WHERE attribution.project_id = p_project_id
       AND attribution.run_id = p_run_id
       AND attribution.attempt_id = p_attempt_id;

    IF attribution_count <> member_count
       OR inserted_count NOT IN (0, member_count)
       OR EXISTS (
           SELECT 1
             FROM push_evaluator_quality_attempt_members member
             LEFT JOIN push_evaluator_quality_attempt_attributions attribution
               ON attribution.project_id = member.project_id
              AND attribution.run_id = member.run_id
              AND attribution.attempt_id = member.attempt_id
              AND attribution.evaluator_version_id
                  = member.evaluator_version_id
            WHERE member.project_id = p_project_id
              AND member.run_id = p_run_id
              AND member.attempt_id = p_attempt_id
              AND (
                  attribution.evaluator_version_id IS NULL
                  OR attribution.attribution_status <> expected_status
                  OR attribution.provider <> exchange_row.provider_name
                  OR attribution.model <> exchange_row.model_name
                  OR btrim(attribution.currency) <> btrim(p_currency)
                  OR attribution.rate_card_version_id
                      IS DISTINCT FROM effective_rate_card_id
                  OR attribution.created_at
                      IS DISTINCT FROM exchange_row.created_at
              )
       ) THEN
        RAISE EXCEPTION 'Shared evaluator attribution replay does not match immutable exchange lineage'
            USING ERRCODE = '23514';
    END IF;

    RETURN QUERY SELECT
        CASE WHEN inserted_count = member_count
            THEN 'STORED' ELSE 'REPLAYED' END::VARCHAR(16),
        exchange_row.token_usage_confirmed,
        CASE WHEN exchange_row.token_usage_confirmed
            THEN exchange_row.input_tokens ELSE 0 END,
        CASE WHEN exchange_row.token_usage_confirmed
            THEN exchange_row.output_tokens ELSE 0 END;
END;
$$;

REVOKE ALL ON FUNCTION record_push_evaluator_quality_shared_call_v753(
    UUID, UUID, UUID, UUID, TEXT[], CHAR
) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION record_push_evaluator_quality_shared_call_v753(
    UUID, UUID, UUID, UUID, TEXT[], CHAR
) TO qa_runtime;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_quality_rate_card_versions left_card
          JOIN push_evaluator_quality_rate_card_versions right_card
            ON right_card.id > left_card.id
           AND right_card.provider = left_card.provider
           AND right_card.model = left_card.model
           AND tstzrange(
                   right_card.effective_from,
                   right_card.effective_until,
                   '[)'
               ) && tstzrange(
                   left_card.effective_from,
                   left_card.effective_until,
                   '[)'
               )
    ) THEN
        RAISE EXCEPTION 'Overlapping evaluator quality rate cards are not authoritative'
            USING ERRCODE = '23514';
    END IF;
END
$$;

CREATE OR REPLACE FUNCTION guard_push_evaluator_quality_rate_card_interval()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(NEW.provider, NEW.model)::text,
        753
    ));

    IF TG_OP = 'INSERT' AND (
        EXISTS (
            SELECT 1
              FROM push_evaluator_quality_attempt_attributions attribution
              JOIN push_semantic_stage_attempts attempt
                ON attempt.id = attribution.attempt_id
               AND attempt.project_id = attribution.project_id
               AND attempt.run_id = attribution.run_id
             WHERE attribution.attribution_status = 'NOT_CONFIGURED'
               AND attribution.provider = NEW.provider
               AND attribution.model = NEW.model
               AND attribution.currency = NEW.currency
               AND attempt.started_at >= NEW.effective_from
               AND (
                   NEW.effective_until IS NULL
                   OR attempt.started_at < NEW.effective_until
               )
        )
        OR EXISTS (
            SELECT 1
              FROM push_evaluator_quality_usage_facts fact
              LEFT JOIN push_semantic_stage_attempts attempt
                ON attempt.id = fact.attempt_id
               AND attempt.project_id = fact.project_id
             WHERE fact.attribution_status = 'NOT_CONFIGURED'
               AND fact.provider = NEW.provider
               AND fact.model = NEW.model
               AND fact.currency = NEW.currency
               AND COALESCE(attempt.started_at, fact.created_at)
                   >= NEW.effective_from
               AND (
                   NEW.effective_until IS NULL
                   OR COALESCE(attempt.started_at, fact.created_at)
                       < NEW.effective_until
               )
        )
    ) THEN
        RAISE EXCEPTION 'Evaluator quality rate card would rewrite NOT_CONFIGURED history'
            USING ERRCODE = '23514';
    END IF;

    IF TG_OP = 'UPDATE'
       AND NEW.effective_until IS NOT NULL
       AND NEW.effective_until IS DISTINCT FROM OLD.effective_until
       AND (
           EXISTS (
               SELECT 1
                 FROM push_evaluator_quality_attempt_attributions attribution
                 JOIN push_semantic_stage_attempts attempt
                   ON attempt.id = attribution.attempt_id
                  AND attempt.project_id = attribution.project_id
                  AND attempt.run_id = attribution.run_id
                WHERE attribution.rate_card_version_id = OLD.id
                  AND attempt.started_at >= NEW.effective_until
           )
           OR EXISTS (
               SELECT 1
                 FROM push_evaluator_quality_usage_facts fact
                 LEFT JOIN push_semantic_stage_attempts attempt
                   ON attempt.id = fact.attempt_id
                  AND attempt.project_id = fact.project_id
                WHERE fact.rate_card_version_id = OLD.id
                  AND COALESCE(attempt.started_at, fact.created_at)
                      >= NEW.effective_until
           )
       ) THEN
        RAISE EXCEPTION 'Evaluator quality rate-card close would invalidate attributed history'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_evaluator_quality_rate_card_versions existing
         WHERE existing.id <> NEW.id
           AND existing.provider = NEW.provider
           AND existing.model = NEW.model
           AND tstzrange(
                   existing.effective_from,
                   existing.effective_until,
                   '[)'
               ) && tstzrange(
                   NEW.effective_from,
                   NEW.effective_until,
                   '[)'
               )
    ) THEN
        RAISE EXCEPTION 'Evaluator quality rate-card intervals overlap'
            USING ERRCODE = '23P01';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_rate_card_interval
    BEFORE INSERT OR UPDATE OF provider, model, effective_from, effective_until
    ON push_evaluator_quality_rate_card_versions
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_quality_rate_card_interval();

DROP TRIGGER trg_push_evaluator_quality_rate_cards_append_only
    ON push_evaluator_quality_rate_card_versions;

CREATE OR REPLACE FUNCTION guard_push_evaluator_quality_rate_card_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP <> 'UPDATE'
       OR current_setting(
           'app.push_quality_rate_card_rotation', TRUE
       ) IS DISTINCT FROM OLD.id::TEXT
       OR OLD.effective_until IS NOT NULL
       OR NEW.effective_until IS NULL
       OR NEW.effective_until <= OLD.effective_from
       OR (to_jsonb(NEW) - 'effective_until')
           IS DISTINCT FROM (to_jsonb(OLD) - 'effective_until') THEN
        RAISE EXCEPTION 'Evaluator quality rate cards are immutable outside fenced rotation'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_rate_cards_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_rate_card_versions
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_quality_rate_card_mutation();

CREATE TRIGGER trg_push_evaluator_quality_rate_cards_no_truncate
    BEFORE TRUNCATE ON push_evaluator_quality_rate_card_versions
    FOR EACH STATEMENT
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE OR REPLACE FUNCTION rotate_push_evaluator_quality_rate_card(
    p_id UUID,
    p_provider VARCHAR,
    p_model VARCHAR,
    p_currency CHAR(3),
    p_input_token_rate NUMERIC,
    p_output_token_rate NUMERIC,
    p_cached_token_rate NUMERIC,
    p_reasoning_token_rate NUMERIC,
    p_effective_from TIMESTAMPTZ,
    p_content_hash CHAR(64),
    p_created_by VARCHAR,
    p_created_at TIMESTAMPTZ
)
RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    existing_card push_evaluator_quality_rate_card_versions%ROWTYPE;
    open_card push_evaluator_quality_rate_card_versions%ROWTYPE;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(p_provider, p_model)::TEXT,
        753
    ));

    SELECT * INTO existing_card
      FROM push_evaluator_quality_rate_card_versions card
     WHERE card.id = p_id;
    IF FOUND THEN
        IF existing_card.provider = p_provider
           AND existing_card.model = p_model
           AND existing_card.currency = p_currency
           AND existing_card.input_token_rate = p_input_token_rate
           AND existing_card.output_token_rate = p_output_token_rate
           AND existing_card.cached_token_rate
               IS NOT DISTINCT FROM p_cached_token_rate
           AND existing_card.reasoning_token_rate
               IS NOT DISTINCT FROM p_reasoning_token_rate
           AND existing_card.effective_from = p_effective_from
           AND existing_card.content_hash = p_content_hash
           AND existing_card.created_by = p_created_by
           AND existing_card.created_at = p_created_at THEN
            RETURN existing_card.id;
        END IF;
        RAISE EXCEPTION 'Rate-card rotation id was reused with different content'
            USING ERRCODE = '23505';
    END IF;

    SELECT * INTO open_card
      FROM push_evaluator_quality_rate_card_versions card
     WHERE card.provider = p_provider
       AND card.model = p_model
       AND card.effective_until IS NULL
     ORDER BY card.effective_from DESC, card.id DESC
     LIMIT 1
     FOR UPDATE;

    IF FOUND THEN
        IF p_effective_from <= open_card.effective_from THEN
            RAISE EXCEPTION 'New rate card must begin after the open version'
                USING ERRCODE = '23514';
        END IF;
        IF EXISTS (
            SELECT 1
              FROM push_evaluator_quality_attempt_attributions attribution
              JOIN push_semantic_stage_attempts attempt
                ON attempt.id = attribution.attempt_id
               AND attempt.project_id = attribution.project_id
               AND attempt.run_id = attribution.run_id
             WHERE attribution.rate_card_version_id = open_card.id
               AND attempt.started_at >= p_effective_from
        ) OR EXISTS (
            SELECT 1
              FROM push_evaluator_quality_usage_facts fact
              LEFT JOIN push_semantic_stage_attempts attempt
                ON attempt.id = fact.attempt_id
               AND attempt.project_id = fact.project_id
             WHERE fact.rate_card_version_id = open_card.id
               AND COALESCE(attempt.started_at, fact.created_at)
                   >= p_effective_from
        ) THEN
            RAISE EXCEPTION 'Rate-card rotation would invalidate attributed history'
                USING ERRCODE = '23514';
        END IF;
        PERFORM set_config(
            'app.push_quality_rate_card_rotation',
            open_card.id::TEXT,
            TRUE
        );
        UPDATE push_evaluator_quality_rate_card_versions
           SET effective_until = p_effective_from
         WHERE id = open_card.id
           AND effective_until IS NULL;
        PERFORM set_config(
            'app.push_quality_rate_card_rotation',
            '',
            TRUE
        );
    END IF;

    INSERT INTO push_evaluator_quality_rate_card_versions (
        id, provider, model, currency, input_token_rate,
        output_token_rate, cached_token_rate, reasoning_token_rate,
        effective_from, effective_until, content_hash,
        created_by, created_at
    ) VALUES (
        p_id, p_provider, p_model, p_currency, p_input_token_rate,
        p_output_token_rate, p_cached_token_rate, p_reasoning_token_rate,
        p_effective_from, NULL, p_content_hash,
        p_created_by, p_created_at
    );
    RETURN p_id;
END;
$$;

REVOKE ALL ON FUNCTION guard_push_evaluator_quality_rate_card_mutation()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION rotate_push_evaluator_quality_rate_card(
    UUID, VARCHAR, VARCHAR, CHAR, NUMERIC, NUMERIC, NUMERIC, NUMERIC,
    TIMESTAMPTZ, CHAR, VARCHAR, TIMESTAMPTZ
) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION rotate_push_evaluator_quality_rate_card(
    UUID, VARCHAR, VARCHAR, CHAR, NUMERIC, NUMERIC, NUMERIC, NUMERIC,
    TIMESTAMPTZ, CHAR, VARCHAR, TIMESTAMPTZ
) TO qa_runtime;
REVOKE INSERT ON TABLE push_evaluator_quality_rate_card_versions
    FROM qa_runtime;

-- Extend the owner-only global SECURITY DEFINER reconciler with the exact
-- evaluator rate-card and shared-call capabilities. Reconciliation remains
-- owner-only; qa_runtime receives only these reviewed EXECUTE privileges.
ALTER FUNCTION reconcile_application_security_definer_privileges()
    RENAME TO reconcile_application_security_definer_privileges_v527;

CREATE OR REPLACE FUNCTION reconcile_application_security_definer_privileges()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $reconcile_evaluator_quality_rate_card$
DECLARE
    migration_owner OID := current_user::REGROLE::OID;
    migration_owner_name NAME := current_user;
    protected_roles CONSTANT TEXT[] := ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ];
    signatures CONSTANT TEXT[] := ARRAY[
        'public.rotate_push_evaluator_quality_rate_card(uuid,character varying,character varying,character,numeric,numeric,numeric,numeric,timestamp with time zone,character,character varying,timestamp with time zone)',
        'public.reserve_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[])',
        'public.record_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[],character)'
    ];
    signature TEXT;
    resolved_oid OID;
    function_owner OID;
    is_security_definer BOOLEAN;
    is_extension_member BOOLEAN;
    protected_role TEXT;
BEGIN
    IF migration_owner_name = ANY(protected_roles) THEN
        RAISE EXCEPTION
            'V753 must run as the application migration owner, not protected role %',
            migration_owner_name
            USING ERRCODE = '42501';
    END IF;

    PERFORM public.reconcile_application_security_definer_privileges_v527();

    FOREACH signature IN ARRAY signatures LOOP
        resolved_oid := to_regprocedure(signature)::OID;
        IF resolved_oid IS NULL THEN
            RAISE EXCEPTION 'V753 evaluator-quality function is missing: %',
                signature
                USING ERRCODE = '42501';
        END IF;

        SELECT procedure.proowner,
               procedure.prosecdef,
               EXISTS (
                   SELECT 1
                     FROM pg_depend dependency
                    WHERE dependency.classid = 'pg_proc'::REGCLASS
                      AND dependency.objid = procedure.oid
                      AND dependency.deptype = 'e'
               )
          INTO function_owner, is_security_definer, is_extension_member
          FROM pg_proc procedure
         WHERE procedure.oid = resolved_oid;

        IF function_owner <> migration_owner
           OR NOT is_security_definer
           OR is_extension_member THEN
            RAISE EXCEPTION
                'V753 evaluator-quality function is not owner-controlled: %',
                signature
                USING ERRCODE = '42501';
        END IF;

        EXECUTE format(
            'REVOKE ALL ON FUNCTION %s FROM PUBLIC',
            resolved_oid::REGPROCEDURE
        );
        FOREACH protected_role IN ARRAY protected_roles LOOP
            IF EXISTS (
                SELECT 1 FROM pg_roles WHERE rolname = protected_role
            ) THEN
                EXECUTE format(
                    'REVOKE ALL ON FUNCTION %s FROM %I',
                    resolved_oid::REGPROCEDURE,
                    protected_role
                );
                IF protected_role = 'qa_runtime' THEN
                    EXECUTE format(
                        'GRANT EXECUTE ON FUNCTION %s TO %I',
                        resolved_oid::REGPROCEDURE,
                        protected_role
                    );
                END IF;
                IF has_function_privilege(
                        protected_role,
                        resolved_oid,
                        'EXECUTE'
                ) IS DISTINCT FROM (protected_role = 'qa_runtime') THEN
                    RAISE EXCEPTION
                        'Effective V753 EXECUTE mismatch for role % on %',
                        protected_role,
                        signature
                        USING ERRCODE = '42501';
                END IF;
            END IF;
        END LOOP;
    END LOOP;
END;
$reconcile_evaluator_quality_rate_card$;

REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges_v527()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges()
    FROM PUBLIC;

DO $evaluator_quality_reconcile_entry_point_acl$
DECLARE
    protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges_v527() FROM %I',
                protected_role
            );
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges() FROM %I',
                protected_role
            );
            IF has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges_v527()',
                    'EXECUTE'
            ) OR has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges()',
                    'EXECUTE'
            ) THEN
                RAISE EXCEPTION
                    'Protected role % inherits a V753 reconciliation entry point',
                    protected_role
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END
$evaluator_quality_reconcile_entry_point_acl$;

SELECT reconcile_application_security_definer_privileges();

COMMENT ON FUNCTION
    reconcile_application_security_definer_privileges_v527() IS
    'Retained V527 ACL reconciliation; invoked only by the V753 owner wrapper.';
COMMENT ON FUNCTION reconcile_application_security_definer_privileges() IS
    'Owner-only V753 reconciliation for the chained global allowlist plus evaluator rate-card rotation.';

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_quality_policy_versions
         WHERE status = 'PUBLISHED'
           AND task_type <> 'BINARY'
    ) THEN
        RAISE EXCEPTION 'Published evaluator quality task type is not implemented'
            USING ERRCODE = '23514';
    END IF;
END
$$;

CREATE OR REPLACE FUNCTION guard_push_evaluator_quality_policy_task_type()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status = 'PUBLISHED' AND NEW.task_type <> 'BINARY' THEN
        RAISE EXCEPTION 'POLICY_TASK_TYPE_NOT_IMPLEMENTED_FAIL_CLOSED'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_policy_task_type
    BEFORE INSERT OR UPDATE OF status, task_type
    ON push_evaluator_quality_policy_versions
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_quality_policy_task_type();

CREATE TABLE push_evaluator_quality_revision_contamination_events (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    revision_id UUID NOT NULL
        REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    event_sequence BIGINT NOT NULL,
    target_status VARCHAR(24) NOT NULL,
    reason_code VARCHAR(160),
    rationale VARCHAR(2000) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_evaluator_quality_contamination_idempotency
        UNIQUE (project_id, actor_id, idempotency_key_hash),
    CONSTRAINT uq_push_evaluator_quality_contamination_sequence
        UNIQUE (revision_id, event_sequence),
    CONSTRAINT ck_push_evaluator_quality_contamination_event CHECK (
        target_status IN ('CLEAN', 'CONTAMINATED')
        AND btrim(rationale) <> ''
        AND length(rationale) <= 2000
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND event_sequence > 0
        AND (
            target_status = 'CLEAN' AND reason_code IS NULL
            OR target_status = 'CONTAMINATED'
                AND reason_code ~ '^[A-Z][A-Z0-9_]{2,159}$'
        )
    )
);

CREATE INDEX ix_push_evaluator_quality_contamination_revision
    ON push_evaluator_quality_revision_contamination_events(
        project_id, revision_id, event_sequence DESC
    );

CREATE OR REPLACE FUNCTION guard_push_quality_revision_contamination_state()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.contamination_status <> 'UNKNOWN'
       OR NEW.contamination_reason_code IS NOT NULL THEN
        RAISE EXCEPTION 'Dataset revision contamination starts UNKNOWN'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_revision_contamination_state
    BEFORE INSERT
    ON push_quality_dataset_revisions
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_revision_contamination_state();

CREATE OR REPLACE FUNCTION validate_push_evaluator_quality_contamination_event()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    revision_purpose VARCHAR(24);
    initial_status VARCHAR(24);
    current_status VARCHAR(24);
    current_sequence BIGINT;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(NEW.project_id, NEW.revision_id)::text,
        753
    ));
    SELECT revision.purpose, revision.contamination_status
      INTO revision_purpose, initial_status
      FROM push_quality_dataset_revisions revision
     WHERE revision.id = NEW.revision_id
       AND revision.project_id = NEW.project_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Dataset revision is outside the attestation project'
            USING ERRCODE = '42501';
    END IF;
    IF revision_purpose <> 'HELD_OUT' THEN
        RAISE EXCEPTION 'Only HELD_OUT revisions accept contamination attestations'
            USING ERRCODE = '23514';
    END IF;
    SELECT existing.event_sequence
      INTO current_sequence
      FROM push_evaluator_quality_revision_contamination_events existing
     WHERE existing.project_id = NEW.project_id
       AND existing.actor_id = NEW.actor_id
       AND existing.idempotency_key_hash = NEW.idempotency_key_hash;
    IF FOUND THEN
        -- Preserve the original sequence so ON CONFLICT can resolve the
        -- idempotent replay without inventing a second state transition.
        NEW.event_sequence := current_sequence;
        RETURN NEW;
    END IF;
    SELECT event.target_status, event.event_sequence
      INTO current_status, current_sequence
      FROM push_evaluator_quality_revision_contamination_events event
     WHERE event.project_id = NEW.project_id
       AND event.revision_id = NEW.revision_id
     ORDER BY event.event_sequence DESC
     LIMIT 1;
    current_status := COALESCE(current_status, initial_status);
    IF current_status = 'CONTAMINATED'
       OR (NEW.target_status = 'CLEAN' AND current_status <> 'UNKNOWN') THEN
        RAISE EXCEPTION 'Dataset revision contamination transition is terminal or stale'
            USING ERRCODE = '40001';
    END IF;
    NEW.event_sequence := COALESCE(current_sequence, 0) + 1;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_validate_contamination_event
    BEFORE INSERT ON push_evaluator_quality_revision_contamination_events
    FOR EACH ROW EXECUTE FUNCTION validate_push_evaluator_quality_contamination_event();

CREATE OR REPLACE FUNCTION reject_push_evaluator_quality_contamination_event_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Evaluator quality contamination attestations are append-only'
        USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_contamination_event_immutable
    BEFORE UPDATE OR DELETE
    ON push_evaluator_quality_revision_contamination_events
    FOR EACH ROW EXECUTE FUNCTION reject_push_evaluator_quality_contamination_event_mutation();

CREATE VIEW push_evaluator_quality_dataset_revision_evidence AS
SELECT revision.id,
       revision.project_id,
       revision.dataset_id,
       revision.revision_number,
       revision.dataset_revision,
       revision.purpose,
       revision.item_count,
       revision.content_sha256,
       COALESCE(latest.target_status, revision.contamination_status)
           AS contamination_status,
       CASE
           WHEN latest.id IS NOT NULL THEN latest.reason_code
           ELSE revision.contamination_reason_code
       END AS contamination_reason_code,
       revision.created_by,
       revision.created_at,
       latest.id AS contamination_attestation_id,
       latest.event_sequence AS contamination_attestation_sequence,
       latest.actor_id AS contamination_attested_by,
       latest.occurred_at AS contamination_attested_at
  FROM push_quality_dataset_revisions revision
  LEFT JOIN LATERAL (
        SELECT event.id, event.event_sequence, event.target_status, event.reason_code,
               event.actor_id, event.occurred_at
          FROM push_evaluator_quality_revision_contamination_events event
         WHERE event.project_id = revision.project_id
           AND event.revision_id = revision.id
         ORDER BY event.event_sequence DESC
         LIMIT 1
  ) latest ON TRUE;

CREATE UNIQUE INDEX uq_push_evaluator_quality_decision_single_revoke
    ON push_evaluator_quality_decisions(comparison_id)
    WHERE verdict = 'REVOKED';

CREATE OR REPLACE FUNCTION push_evaluator_quality_comparison_release_eligible(
    p_project_id UUID,
    p_evaluator_code VARCHAR,
    p_comparison_id UUID
)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
AS $$
    SELECT (
        SELECT count(*) = 2
          FROM push_evaluator_quality_comparison_slices slice
         WHERE slice.comparison_id = comparison.id
           AND slice.project_id = comparison.project_id
           AND slice.evaluator_code = comparison.evaluator_code
           AND slice.source_type IN ('GOLDEN', 'PRODUCTION')
    )
    AND EXISTS (
        SELECT 1
          FROM push_evaluator_quality_comparison_slices golden
          JOIN push_evaluator_quality_dataset_revision_evidence revision
            ON revision.id = golden.dataset_revision_id
           AND revision.project_id = golden.project_id
           AND revision.dataset_id = golden.dataset_id
         WHERE golden.comparison_id = comparison.id
           AND golden.project_id = comparison.project_id
           AND golden.evaluator_code = comparison.evaluator_code
           AND golden.source_type = 'GOLDEN'
           AND revision.purpose = 'HELD_OUT'
           AND revision.contamination_status = 'CLEAN'
    )
    AND EXISTS (
        SELECT 1
          FROM push_evaluator_quality_comparison_slices production
          JOIN push_quality_annotation_batches batch
            ON batch.project_id = production.project_id
           AND batch.evaluator_code = production.evaluator_code
           AND batch.published_revision_id = production.dataset_revision_id
           AND batch.published_dataset_id = production.dataset_id
           AND batch.source_type = 'PRODUCTION_MONITORING'
           AND batch.status = 'PUBLISHED'
           AND batch.policy_version_id = comparison.policy_version_id
          JOIN push_quality_dataset_revisions production_revision
            ON production_revision.id = batch.published_revision_id
           AND production_revision.project_id = batch.project_id
           AND production_revision.dataset_id = batch.published_dataset_id
           AND production_revision.purpose = 'PRODUCTION_MONITORING'
          JOIN push_quality_datasets production_dataset
            ON production_dataset.id = production_revision.dataset_id
           AND production_dataset.project_id = production_revision.project_id
           AND production_dataset.purpose = 'PRODUCTION_MONITORING'
          JOIN push_evaluator_quality_annotation_pilots pilot
            ON pilot.id = batch.pilot_snapshot_id
           AND pilot.project_id = batch.project_id
           AND pilot.evaluator_code = batch.evaluator_code
           AND pilot.policy_version_id = batch.policy_version_id
           AND pilot.status = 'READY'
           AND pilot.snapshot_hash = batch.pilot_hash
           AND pilot.ready_snapshot IS NOT DISTINCT FROM batch.pilot_snapshot
           AND pilot.sample_size_method IS NOT DISTINCT FROM batch.sample_size_method
           AND pilot.ready_at IS NOT DISTINCT FROM batch.sample_size_calculated_at
           AND pilot.target_size IS NOT DISTINCT FROM batch.target_size
         WHERE production.comparison_id = comparison.id
           AND production.project_id = comparison.project_id
           AND production.evaluator_code = comparison.evaluator_code
           AND production.source_type = 'PRODUCTION'
    )
      FROM push_evaluator_quality_comparisons comparison
     WHERE comparison.id = p_comparison_id
       AND comparison.project_id = p_project_id
       AND comparison.evaluator_code = p_evaluator_code
       AND comparison.status = 'READY'
       AND comparison.purpose = 'APPROVAL'
$$;

CREATE VIEW push_evaluator_quality_eligible_approvals AS
SELECT approved.id AS decision_id,
       approved.comparison_id,
       approved.project_id,
       approved.evaluator_code,
       comparison.candidate_version_id,
       comparison.candidate_version_number,
       comparison.candidate_artifact_digest
  FROM push_evaluator_quality_decisions approved
  JOIN push_evaluator_quality_comparisons comparison
    ON comparison.id = approved.comparison_id
   AND comparison.project_id = approved.project_id
   AND comparison.evaluator_code = approved.evaluator_code
 WHERE approved.verdict = 'APPROVED'
   AND push_evaluator_quality_comparison_release_eligible(
       approved.project_id,
       approved.evaluator_code,
       approved.comparison_id
   )
   AND NOT EXISTS (
       SELECT 1
         FROM push_evaluator_quality_decisions revoked
        WHERE revoked.comparison_id = approved.comparison_id
          AND revoked.verdict = 'REVOKED'
   );

REVOKE ALL ON FUNCTION push_evaluator_quality_comparison_release_eligible(
    UUID, VARCHAR, UUID
) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION push_evaluator_quality_comparison_release_eligible(
    UUID, VARCHAR, UUID
) TO qa_runtime;
REVOKE ALL ON TABLE push_evaluator_quality_eligible_approvals FROM PUBLIC;
REVOKE INSERT, UPDATE, DELETE ON TABLE
    push_evaluator_quality_eligible_approvals
FROM qa_runtime;
GRANT SELECT ON TABLE push_evaluator_quality_eligible_approvals TO qa_runtime;

CREATE OR REPLACE FUNCTION validate_push_evaluator_quality_decision()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    comparison push_evaluator_quality_comparisons%ROWTYPE;
    head_revision BIGINT;
    active_approved_decision UUID;
    approved_decision UUID;
BEGIN
    SELECT * INTO comparison
      FROM push_evaluator_quality_comparisons
     WHERE id = NEW.comparison_id
       AND project_id = NEW.project_id
       AND evaluator_code = NEW.evaluator_code
     FOR UPDATE;
    IF NOT FOUND
       OR comparison.status <> 'READY'
       OR comparison.content_hash <> NEW.comparison_content_hash
       OR comparison.recommendation <> NEW.recommendation_snapshot THEN
        RAISE EXCEPTION 'Decision evidence is missing, stale or not READY'
            USING ERRCODE = '40001';
    END IF;

    SELECT aggregate_revision, approved_decision_id
      INTO head_revision, active_approved_decision
      FROM push_evaluator_quality_baseline_heads
     WHERE project_id = NEW.project_id
       AND evaluator_code = NEW.evaluator_code
     FOR UPDATE;
    head_revision := COALESCE(head_revision, 0);
    IF NEW.baseline_head_revision <> head_revision
       OR (
           NEW.verdict <> 'REVOKED'
           AND head_revision <> comparison.baseline_head_revision_at_creation
       ) THEN
        RAISE EXCEPTION 'Active evaluator baseline changed; rebase is required'
            USING ERRCODE = '40001';
    END IF;

    IF NEW.verdict = 'REVOKED' THEN
        SELECT approved.id INTO approved_decision
          FROM push_evaluator_quality_decisions approved
         WHERE approved.comparison_id = NEW.comparison_id
           AND approved.project_id = NEW.project_id
           AND approved.evaluator_code = NEW.evaluator_code
           AND approved.verdict = 'APPROVED'
         ORDER BY approved.decided_at DESC, approved.id DESC
         LIMIT 1;
        IF approved_decision IS NULL
           OR active_approved_decision IS DISTINCT FROM approved_decision THEN
            RAISE EXCEPTION 'Only the active approved evaluator baseline can be revoked'
                USING ERRCODE = '23514';
        END IF;
        IF EXISTS (
            SELECT 1
              FROM push_evaluator_quality_decisions existing
             WHERE existing.comparison_id = NEW.comparison_id
               AND existing.verdict = 'REVOKED'
        ) THEN
            RAISE EXCEPTION 'Evaluator quality comparison is already revoked'
                USING ERRCODE = '23505';
        END IF;
    END IF;

    IF NEW.actor_id = comparison.candidate_author_id OR EXISTS (
        SELECT 1
          FROM push_evaluator_quality_comparison_slices slice
          JOIN push_evaluator_quality_observations observation
            ON observation.id IN (
                slice.candidate_observation_id,
                slice.baseline_observation_id
            )
          JOIN push_quality_annotation_votes vote
            ON vote.batch_id = observation.annotation_batch_id
         WHERE slice.comparison_id = comparison.id
           AND vote.reviewer_id = NEW.actor_id
    ) THEN
        RAISE EXCEPTION 'Evaluator quality separation-of-duties violation'
            USING ERRCODE = '42501';
    END IF;
    IF NEW.verdict = 'APPROVED' THEN
        IF comparison.purpose <> 'APPROVAL' THEN
            RAISE EXCEPTION 'Exploratory comparison cannot be approved'
                USING ERRCODE = '23514';
        END IF;
        PERFORM pg_advisory_xact_lock(hashtextextended(
            jsonb_build_array(
                slice.project_id,
                slice.dataset_revision_id
            )::text,
            753
        ))
          FROM push_evaluator_quality_comparison_slices slice
         WHERE slice.comparison_id = comparison.id
           AND slice.project_id = comparison.project_id
           AND slice.evaluator_code = comparison.evaluator_code
           AND slice.source_type = 'GOLDEN';
    END IF;
    IF NEW.verdict = 'APPROVED'
       AND NOT push_evaluator_quality_comparison_release_eligible(
           comparison.project_id,
           comparison.evaluator_code,
           comparison.id
       ) THEN
        RAISE EXCEPTION 'Approval evidence lost CLEAN golden or READY pilot authority'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.verdict = 'APPROVED'
       AND NEW.recommendation_snapshot IN (
           'INCOMPARABLE', 'LABEL_QUALITY_BLOCKED',
           'TECHNICAL_BLOCKED', 'INSUFFICIENT_EVIDENCE'
       ) THEN
        RAISE EXCEPTION 'Hard evaluator quality block cannot be overridden'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.verdict = 'APPROVED'
       AND NEW.recommendation_snapshot IN (
           'QUALITY_BELOW_FLOOR', 'REGRESSION_LIKELY'
       )
       AND NEW.decision_subtype <> 'OVERRIDE' THEN
        RAISE EXCEPTION 'Soft regression approval requires explicit override'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.verdict = 'APPROVED'
       AND comparison.comparison_type = 'INITIAL_BASELINE'
       AND (
           NEW.decision_subtype <> 'INITIAL_BASELINE'
           OR NEW.recommendation_snapshot <> 'INITIAL_BASELINE_READY'
       ) THEN
        RAISE EXCEPTION 'Initial baseline decision is not eligible'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.verdict IN ('APPROVED', 'REJECTED', 'NEEDS_MORE_DATA')
       AND EXISTS (
           SELECT 1 FROM push_evaluator_quality_decisions existing
            WHERE existing.comparison_id = NEW.comparison_id
              AND existing.verdict IN (
                  'APPROVED', 'REJECTED', 'NEEDS_MORE_DATA'
              )
       ) THEN
        RAISE EXCEPTION 'Evaluator quality comparison already has a verdict'
            USING ERRCODE = '23505';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION guard_push_quality_annotation_batch_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('PUBLISHED', 'CANCELLED') THEN
        IF (to_jsonb(NEW) - 'retention_hold_active')
            IS NOT DISTINCT FROM
           (to_jsonb(OLD) - 'retention_hold_active') THEN
            RETURN NEW;
        END IF;
        RAISE EXCEPTION 'Terminal annotation batch is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.policy_version_id IS DISTINCT FROM OLD.policy_version_id
       OR NEW.source_type IS DISTINCT FROM OLD.source_type
       OR NEW.retention_policy_version IS DISTINCT FROM OLD.retention_policy_version
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation batch identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status <> 'DRAFT'
       AND (
           NEW.sampling_frame_snapshot IS DISTINCT FROM OLD.sampling_frame_snapshot
           OR NEW.sampling_frame_hash IS DISTINCT FROM OLD.sampling_frame_hash
       ) THEN
        RAISE EXCEPTION 'Frozen annotation frame is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status IN (
        'LABELING', 'ADJUDICATING', 'READY_TO_PUBLISH'
    ) AND (
        NEW.selected_sample_manifest IS DISTINCT FROM OLD.selected_sample_manifest
        OR NEW.selected_sample_hash IS DISTINCT FROM OLD.selected_sample_hash
        OR NEW.sampling_design_digest IS DISTINCT FROM OLD.sampling_design_digest
        OR NEW.selected_size IS DISTINCT FROM OLD.selected_size
    ) THEN
        RAISE EXCEPTION 'Selected probability sample is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Annotation batch revision must advance once'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        OLD.status = 'DRAFT'
            AND NEW.status IN ('FRAME_FROZEN', 'CANCELLED')
        OR OLD.status = 'FRAME_FROZEN'
            AND NEW.status IN ('SCREENING', 'CANCELLED')
        OR OLD.status = 'SCREENING'
            AND NEW.status IN ('SAMPLING', 'CANCELLED')
        OR OLD.status = 'SAMPLING'
            AND NEW.status IN ('LABELING', 'CANCELLED')
        OR OLD.status = 'LABELING'
            AND NEW.status IN ('ADJUDICATING', 'READY_TO_PUBLISH', 'CANCELLED')
        OR OLD.status = 'ADJUDICATING'
            AND NEW.status IN ('READY_TO_PUBLISH', 'CANCELLED')
        OR OLD.status = 'READY_TO_PUBLISH'
            AND NEW.status IN ('PUBLISHED', 'CANCELLED')
    ) THEN
        RAISE EXCEPTION 'Invalid annotation batch transition'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'READY_TO_PUBLISH'
       AND OLD.status IN ('LABELING', 'ADJUDICATING')
       AND (
           NEW.selected_size IS NULL
           OR NEW.adjudicated_size IS DISTINCT FROM NEW.selected_size
           OR (
               SELECT count(*)
                 FROM push_quality_annotation_units unit
                WHERE unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
           ) <> NEW.selected_size
           OR EXISTS (
               SELECT 1
                 FROM push_quality_annotation_units unit
                WHERE unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
                  AND unit.assignment_state <> 'ADJUDICATED'
           )
       ) THEN
        RAISE EXCEPTION 'Annotation batch requires a complete adjudicated oracle before publication'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'READY_TO_PUBLISH' AND NEW.status = 'PUBLISHED' THEN
        IF NEW.published_revision_id IS NULL
           OR NEW.published_dataset_id IS NULL
           OR NEW.selected_size IS NULL
           OR NEW.adjudicated_size IS DISTINCT FROM NEW.selected_size
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_dataset_revisions revision
                 JOIN push_quality_datasets dataset
                   ON dataset.id = revision.dataset_id
                  AND dataset.project_id = revision.project_id
                  AND dataset.purpose = 'PRODUCTION_MONITORING'
                WHERE revision.id = NEW.published_revision_id
                  AND revision.project_id = NEW.project_id
                  AND revision.dataset_id = NEW.published_dataset_id
                  AND revision.purpose = 'PRODUCTION_MONITORING'
           )
           OR (
               SELECT count(*)
                 FROM push_quality_dataset_revision_items revision_item
                WHERE revision_item.revision_id = NEW.published_revision_id
                  AND revision_item.project_id = NEW.project_id
                  AND revision_item.dataset_id = NEW.published_dataset_id
           ) <> NEW.selected_size
           OR EXISTS (
               SELECT 1
                 FROM push_quality_dataset_revision_items revision_item
            LEFT JOIN push_quality_annotation_units unit
                   ON unit.id = revision_item.item_id
                  AND unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
                WHERE revision_item.revision_id = NEW.published_revision_id
                  AND revision_item.project_id = NEW.project_id
                  AND revision_item.dataset_id = NEW.published_dataset_id
                   AND unit.id IS NULL
           )
           OR EXISTS (
               SELECT 1
                 FROM push_quality_annotation_units unit
                WHERE unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
                  AND unit.assignment_state <> 'ADJUDICATED'
           )
           OR EXISTS (
               SELECT 1
                 FROM push_quality_annotation_units unit
            LEFT JOIN push_quality_dataset_revision_items revision_item
                   ON revision_item.revision_id = NEW.published_revision_id
                  AND revision_item.project_id = NEW.project_id
                  AND revision_item.dataset_id = NEW.published_dataset_id
                  AND revision_item.item_id = unit.id
                WHERE unit.batch_id = NEW.id
                  AND unit.project_id = NEW.project_id
                  AND unit.evaluator_code = NEW.evaluator_code
                  AND revision_item.item_id IS NULL
           ) THEN
            RAISE EXCEPTION 'Published annotation revision lineage is incomplete or mismatched'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION check_push_evaluator_quality_revoke_atomicity()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.verdict = 'REVOKED' AND NOT EXISTS (
        SELECT 1
          FROM push_evaluator_quality_baseline_events event
          JOIN push_evaluator_quality_baseline_heads head
            ON head.project_id = NEW.project_id
           AND head.evaluator_code = NEW.evaluator_code
         WHERE event.decision_id = NEW.id
           AND event.comparison_id = NEW.comparison_id
           AND event.baseline_kind = 'PREVIOUS_APPROVED'
           AND event.event_type = 'REVOKED'
           AND event.evaluator_version_id IS NULL
           AND event.evaluator_version_number IS NULL
           AND event.artifact_digest IS NULL
           AND head.monotonic_sequence = event.monotonic_sequence
           AND head.aggregate_revision = event.aggregate_revision
           AND (
               (
                   head.approved_decision_id IS NULL
                   AND head.approved_version_id IS NULL
                   AND head.approved_version_number IS NULL
                   AND head.approved_artifact_digest IS NULL
               )
               OR EXISTS (
                   SELECT 1
                     FROM push_evaluator_quality_eligible_approvals fallback
                    WHERE fallback.decision_id = head.approved_decision_id
                      AND fallback.project_id = head.project_id
                      AND fallback.evaluator_code = head.evaluator_code
                      AND fallback.comparison_id <> NEW.comparison_id
                      AND head.approved_version_id
                          = fallback.candidate_version_id
                      AND head.approved_version_number
                          = fallback.candidate_version_number
                      AND head.approved_artifact_digest
                          = fallback.candidate_artifact_digest
               )
           )
    ) THEN
        RAISE EXCEPTION 'Revoke and active baseline transition must commit atomically'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_evaluator_quality_revoke_atomicity
    AFTER INSERT ON push_evaluator_quality_decisions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_push_evaluator_quality_revoke_atomicity();

-- Comparison slots keep the immutable evaluator-template content digest as
-- their version identity.  Exact-run bindings intentionally carry a distinct
-- runtime definition digest, which is proved through the derived one-binding
-- publication instead of being incorrectly compared with the template digest.
CREATE FUNCTION validate_push_evaluator_quality_slot_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    parent_comparison push_evaluator_quality_comparisons%ROWTYPE;
BEGIN
    IF NEW.status <> 'RESERVED'
       OR NEW.test_run_id IS NOT NULL
       OR NEW.lease_owner IS NOT NULL
       OR NEW.lease_expires_at IS NOT NULL
       OR NEW.fencing_token <> 0
       OR NEW.aggregate_revision <> 1
       OR NEW.attempt <> 1
       OR NEW.failure_code IS NOT NULL
       OR NEW.updated_at IS DISTINCT FROM NEW.created_at THEN
        RAISE EXCEPTION 'Evaluator quality slot must start RESERVED and unbound'
            USING ERRCODE = '23514';
    END IF;

    SELECT * INTO parent_comparison
      FROM push_evaluator_quality_comparisons source
     WHERE source.id = NEW.comparison_id
       AND source.project_id = NEW.project_id
       AND source.evaluator_code = NEW.evaluator_code
       AND source.status = 'RUN_SLOTS_RESERVED';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Evaluator quality slot requires its reserving comparison'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.side = 'CANDIDATE' THEN
        IF NEW.evaluator_version_id
               IS DISTINCT FROM parent_comparison.candidate_version_id
           OR NEW.evaluator_version_number
               IS DISTINCT FROM parent_comparison.candidate_version_number
           OR NEW.artifact_digest
               IS DISTINCT FROM parent_comparison.candidate_artifact_digest THEN
            RAISE EXCEPTION 'Candidate slot does not match immutable comparison lineage'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.side = 'BASELINE' THEN
        IF parent_comparison.comparison_type IS DISTINCT FROM 'PAIR'
           OR NEW.evaluator_version_id
               IS DISTINCT FROM parent_comparison.baseline_version_id
           OR NEW.evaluator_version_number
               IS DISTINCT FROM parent_comparison.baseline_version_number
           OR NEW.artifact_digest
               IS DISTINCT FROM parent_comparison.baseline_artifact_digest THEN
            RAISE EXCEPTION 'Baseline slot does not match immutable comparison lineage'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        RAISE EXCEPTION 'Evaluator quality slot side is invalid'
            USING ERRCODE = '23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_quality_comparison_evidence_refs evidence
         WHERE evidence.comparison_id = NEW.comparison_id
           AND evidence.project_id = NEW.project_id
           AND evidence.evaluator_code = NEW.evaluator_code
           AND evidence.source_type = NEW.source_type
           AND evidence.dataset_id = NEW.dataset_id
           AND evidence.dataset_revision_id = NEW.dataset_revision_id
    ) THEN
        RAISE EXCEPTION 'Evaluator quality slot does not match frozen evidence lineage'
            USING ERRCODE = '23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_profile_publications publication
         WHERE publication.id = NEW.profile_publication_id
           AND publication.project_id = NEW.project_id
           AND (
               SELECT count(*)
                 FROM jsonb_array_elements(
                      publication.evaluator_bindings_json
                 ) binding
                WHERE binding ->> 'evaluatorCode' = NEW.evaluator_code
           ) = 1
    ) OR EXISTS (
        SELECT 1
          FROM push_evaluator_quality_comparison_run_slots sibling
         WHERE sibling.comparison_id = NEW.comparison_id
           AND sibling.profile_publication_id
               IS DISTINCT FROM NEW.profile_publication_id
    ) THEN
        RAISE EXCEPTION 'Evaluator quality slot publication lineage is not exact'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_quality_slot_insert_validate
    BEFORE INSERT ON push_evaluator_quality_comparison_run_slots
    FOR EACH ROW EXECUTE FUNCTION validate_push_evaluator_quality_slot_insert();

CREATE OR REPLACE FUNCTION guard_push_evaluator_quality_slot_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal evaluator quality slot is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.comparison_id IS DISTINCT FROM OLD.comparison_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.source_type IS DISTINCT FROM OLD.source_type
       OR NEW.side IS DISTINCT FROM OLD.side
       OR NEW.dataset_id IS DISTINCT FROM OLD.dataset_id
       OR NEW.dataset_revision_id IS DISTINCT FROM OLD.dataset_revision_id
       OR NEW.profile_publication_id IS DISTINCT FROM OLD.profile_publication_id
       OR NEW.evaluator_version_id IS DISTINCT FROM OLD.evaluator_version_id
       OR NEW.evaluator_version_number IS DISTINCT FROM OLD.evaluator_version_number
       OR NEW.artifact_digest IS DISTINCT FROM OLD.artifact_digest
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Evaluator quality slot request is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.test_run_id IS DISTINCT FROM OLD.test_run_id
       AND NOT (
           OLD.status = 'RESERVED' AND NEW.status = 'QUEUED'
               AND OLD.test_run_id IS NULL
               AND NEW.test_run_id IS NOT NULL
           OR OLD.status = 'FAILED' AND NEW.status = 'RESERVED'
               AND NEW.test_run_id IS NULL
       ) THEN
        RAISE EXCEPTION 'Evaluator quality slot run lineage is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NEW.fencing_token < OLD.fencing_token THEN
        RAISE EXCEPTION 'Evaluator quality slot CAS/fence violation'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        OLD.status = 'RESERVED' AND NEW.status = 'RESERVED'
            AND NEW.fencing_token > OLD.fencing_token
            AND NEW.lease_owner IS NOT NULL
            AND NEW.lease_expires_at IS NOT NULL
        OR OLD.status = 'RESERVED'
            AND NEW.status IN ('QUEUED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'QUEUED'
            AND NEW.status IN ('RUNNING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'RUNNING'
            AND NEW.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'FAILED'
            AND NEW.status = 'RESERVED'
            AND NEW.attempt = OLD.attempt + 1
            AND NEW.test_run_id IS NULL
            AND NEW.failure_code IS NULL
        OR OLD.status = 'FAILED' AND NEW.status = 'CANCELLED'
    ) THEN
        RAISE EXCEPTION 'Invalid evaluator quality slot transition'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status IN ('QUEUED', 'RUNNING', 'COMPLETED')
       AND NOT EXISTS (
           SELECT 1
             FROM push_evaluator_profile_publications base_publication
             JOIN push_quality_dataset_test_runs run
               ON run.id = NEW.test_run_id
              AND run.project_id = NEW.project_id
              AND run.dataset_id = NEW.dataset_id
              AND run.dataset_revision_id = NEW.dataset_revision_id
             JOIN push_evaluator_profile_publications run_publication
               ON run_publication.id = run.profile_publication_id
              AND run_publication.project_id = run.project_id
              AND run_publication.profile_id = base_publication.profile_id
             JOIN push_evaluator_template_versions evaluator_version
               ON evaluator_version.id = NEW.evaluator_version_id
              AND evaluator_version.evaluator_code = NEW.evaluator_code
              AND evaluator_version.version_number
                  = NEW.evaluator_version_number
              AND evaluator_version.content_digest = NEW.artifact_digest
             JOIN push_quality_dataset_test_run_bindings run_binding
               ON run_binding.run_id = run.id
              AND run_binding.project_id = run.project_id
              AND run_binding.dataset_id = run.dataset_id
              AND run_binding.dataset_revision_id = run.dataset_revision_id
              AND run_binding.evaluator_code = NEW.evaluator_code
              AND run_binding.evaluator_version_id = NEW.evaluator_version_id
              AND run_binding.evaluator_version_number
                  = NEW.evaluator_version_number
            CROSS JOIN LATERAL jsonb_array_elements(
                 run_publication.evaluator_bindings_json
            ) actual_binding
            WHERE base_publication.id = NEW.profile_publication_id
              AND base_publication.project_id = NEW.project_id
              AND (
                  SELECT count(*)
                    FROM jsonb_array_elements(
                         base_publication.evaluator_bindings_json
                    ) base_binding
                   WHERE base_binding ->> 'evaluatorCode'
                       = NEW.evaluator_code
              ) = 1
              AND run.run_plan #>> '{request,profilePublicationId}'
                  = base_publication.id::TEXT
              AND run.run_plan ->> 'publicationId'
                  = run_publication.id::TEXT
              AND jsonb_array_length(
                      run_publication.evaluator_bindings_json
                  ) = 1
              AND actual_binding ->> 'evaluatorCode' = NEW.evaluator_code
              AND (actual_binding ->> 'evaluatorVersionId')::UUID
                  = NEW.evaluator_version_id
              AND (actual_binding ->> 'evaluatorVersion')::INTEGER
                  = NEW.evaluator_version_number
              AND actual_binding ->> 'definitionDigest'
                  = run_binding.artifact_digest
              AND (
                  NEW.status <> 'COMPLETED'
                  OR run.status = 'COMPLETED'
              )
       ) THEN
        RAISE EXCEPTION 'Evaluator quality slot publication derivation is not exact'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION validate_push_evaluator_quality_ready()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    slice_count INTEGER;
    golden_count INTEGER;
    production_count INTEGER;
    slot_count INTEGER;
    invalid_slot_count INTEGER;
    invalid_observation_count INTEGER;
BEGIN
    IF NEW.status <> 'READY'
       OR (TG_OP = 'UPDATE' AND OLD.status = 'READY') THEN
        RETURN NEW;
    END IF;
    SELECT count(*),
           count(*) FILTER (WHERE source_type = 'GOLDEN'),
           count(*) FILTER (WHERE source_type = 'PRODUCTION')
      INTO slice_count, golden_count, production_count
      FROM push_evaluator_quality_comparison_slices
     WHERE comparison_id = NEW.id;
    IF slice_count <> 2 OR golden_count <> 1 OR production_count <> 1 THEN
        RAISE EXCEPTION 'READY comparison requires GOLDEN and PRODUCTION slices'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*) INTO slot_count
      FROM push_evaluator_quality_comparison_run_slots
     WHERE comparison_id = NEW.id
       AND status = 'COMPLETED';
    IF NEW.comparison_type = 'PAIR' AND (
        slot_count <> 4
        OR EXISTS (
            SELECT 1
              FROM (VALUES
                  ('GOLDEN', 'BASELINE'), ('GOLDEN', 'CANDIDATE'),
                  ('PRODUCTION', 'BASELINE'), ('PRODUCTION', 'CANDIDATE')
              ) expected(source_type, side)
             WHERE NOT EXISTS (
                 SELECT 1
                   FROM push_evaluator_quality_comparison_run_slots slot
                  WHERE slot.comparison_id = NEW.id
                    AND slot.source_type = expected.source_type
                    AND slot.side = expected.side
                    AND slot.status = 'COMPLETED'
             )
        )
    ) THEN
        RAISE EXCEPTION 'PAIR READY comparison requires four completed exact slots'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.comparison_type = 'INITIAL_BASELINE' AND (
        slot_count <> 2
        OR EXISTS (
            SELECT 1
              FROM push_evaluator_quality_comparison_run_slots
             WHERE comparison_id = NEW.id AND side = 'BASELINE'
        )
        OR EXISTS (
            SELECT 1
              FROM (VALUES ('GOLDEN'), ('PRODUCTION')) expected(source_type)
             WHERE NOT EXISTS (
                 SELECT 1
                   FROM push_evaluator_quality_comparison_run_slots slot
                  WHERE slot.comparison_id = NEW.id
                    AND slot.source_type = expected.source_type
                    AND slot.side = 'CANDIDATE'
                    AND slot.status = 'COMPLETED'
             )
        )
    ) THEN
        RAISE EXCEPTION 'INITIAL_BASELINE READY requires two candidate slots'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*) INTO invalid_slot_count
      FROM push_evaluator_quality_comparison_run_slots slot
     WHERE slot.comparison_id = NEW.id
       AND NOT EXISTS (
           SELECT 1
             FROM push_evaluator_profile_publications base_publication
             JOIN push_quality_dataset_test_runs run
               ON run.id = slot.test_run_id
              AND run.project_id = slot.project_id
              AND run.dataset_id = slot.dataset_id
              AND run.dataset_revision_id = slot.dataset_revision_id
              AND run.status = 'COMPLETED'
             JOIN push_evaluator_profile_publications run_publication
               ON run_publication.id = run.profile_publication_id
              AND run_publication.project_id = run.project_id
              AND run_publication.profile_id = base_publication.profile_id
             JOIN push_evaluator_template_versions evaluator_version
                ON evaluator_version.id = slot.evaluator_version_id
               AND evaluator_version.evaluator_code = slot.evaluator_code
              AND evaluator_version.version_number
                  = slot.evaluator_version_number
              AND evaluator_version.content_digest = slot.artifact_digest
             JOIN push_quality_dataset_test_run_bindings run_binding
               ON run_binding.run_id = run.id
              AND run_binding.project_id = run.project_id
              AND run_binding.dataset_id = run.dataset_id
              AND run_binding.dataset_revision_id = run.dataset_revision_id
              AND run_binding.evaluator_code = slot.evaluator_code
              AND run_binding.evaluator_version_id = slot.evaluator_version_id
              AND run_binding.evaluator_version_number
                  = slot.evaluator_version_number
            CROSS JOIN LATERAL jsonb_array_elements(
                 run_publication.evaluator_bindings_json
            ) actual_binding
            WHERE base_publication.id = slot.profile_publication_id
               AND base_publication.project_id = slot.project_id
               AND (
                   slot.side = 'CANDIDATE'
                   AND slot.evaluator_version_id = NEW.candidate_version_id
                   AND slot.evaluator_version_number
                       = NEW.candidate_version_number
                   AND slot.artifact_digest = NEW.candidate_artifact_digest
                   OR slot.side = 'BASELINE'
                   AND NEW.comparison_type = 'PAIR'
                   AND slot.evaluator_version_id = NEW.baseline_version_id
                   AND slot.evaluator_version_number
                       = NEW.baseline_version_number
                   AND slot.artifact_digest = NEW.baseline_artifact_digest
               )
               AND EXISTS (
                   SELECT 1
                     FROM push_evaluator_quality_comparison_evidence_refs evidence
                    WHERE evidence.comparison_id = slot.comparison_id
                      AND evidence.project_id = slot.project_id
                      AND evidence.evaluator_code = slot.evaluator_code
                      AND evidence.source_type = slot.source_type
                      AND evidence.dataset_id = slot.dataset_id
                      AND evidence.dataset_revision_id
                          = slot.dataset_revision_id
               )
               AND NOT EXISTS (
                   SELECT 1
                     FROM push_evaluator_quality_comparison_run_slots sibling
                    WHERE sibling.comparison_id = slot.comparison_id
                      AND sibling.profile_publication_id
                          IS DISTINCT FROM slot.profile_publication_id
               )
               AND (
                   SELECT count(*)
                     FROM jsonb_array_elements(
                         base_publication.evaluator_bindings_json
                    ) base_binding
                   WHERE base_binding ->> 'evaluatorCode'
                       = slot.evaluator_code
              ) = 1
              AND run.run_plan #>> '{request,profilePublicationId}'
                  = base_publication.id::TEXT
              AND run.run_plan ->> 'publicationId'
                  = run_publication.id::TEXT
              AND jsonb_array_length(
                      run_publication.evaluator_bindings_json
                  ) = 1
              AND actual_binding ->> 'evaluatorCode' = slot.evaluator_code
              AND (actual_binding ->> 'evaluatorVersionId')::UUID
                  = slot.evaluator_version_id
              AND (actual_binding ->> 'evaluatorVersion')::INTEGER
                  = slot.evaluator_version_number
              AND actual_binding ->> 'definitionDigest'
                  = run_binding.artifact_digest
       );
    IF invalid_slot_count <> 0 THEN
        RAISE EXCEPTION 'READY comparison has a slot without exact binding lineage'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*) INTO invalid_observation_count
      FROM push_evaluator_quality_comparison_slices slice
      JOIN push_evaluator_quality_observations candidate
        ON candidate.id = slice.candidate_observation_id
     LEFT JOIN push_evaluator_quality_observations baseline
        ON baseline.id = slice.baseline_observation_id
     WHERE slice.comparison_id = NEW.id
       AND (
           candidate.status <> 'READY'
           OR candidate.source_type <> slice.source_type
           OR candidate.population_fingerprint <> slice.population_fingerprint
           OR candidate.dataset_revision_id <> slice.dataset_revision_id
           OR (NEW.comparison_type = 'PAIR' AND (
               baseline.id IS NULL
               OR baseline.status <> 'READY'
               OR baseline.source_type <> slice.source_type
               OR baseline.population_fingerprint <> slice.population_fingerprint
               OR baseline.dataset_revision_id <> slice.dataset_revision_id
           ))
       );
    IF invalid_observation_count <> 0 THEN
        RAISE EXCEPTION 'READY comparison observations are incomplete or incomparable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION validate_push_evaluator_quality_decision() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_evaluator_quality_slot_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_evaluator_quality_slot_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_evaluator_quality_ready() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_annotation_batch_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION check_push_evaluator_quality_revoke_atomicity() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_revision_contamination_state() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_evaluator_quality_contamination_event() FROM PUBLIC;
REVOKE ALL ON FUNCTION reject_push_evaluator_quality_contamination_event_mutation() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_evaluator_quality_rate_card_interval() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_evaluator_quality_policy_task_type() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_semantic_attempt_evaluator_identity_v753() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_evaluator_quality_attempt_member() FROM PUBLIC;
REVOKE ALL ON FUNCTION check_push_evaluator_quality_attempt_members() FROM PUBLIC;
REVOKE ALL ON FUNCTION reserve_push_evaluator_quality_configurable_member() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_semantic_exchange_membership_v753() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_evaluator_quality_attempt_attribution() FROM PUBLIC;
REVOKE ALL ON FUNCTION check_push_evaluator_quality_attempt_attributions() FROM PUBLIC;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE EXECUTE ON FUNCTION validate_push_evaluator_quality_decision()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_evaluator_quality_slot_insert()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_evaluator_quality_slot_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_evaluator_quality_ready()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_quality_annotation_batch_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION check_push_evaluator_quality_revoke_atomicity()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_quality_revision_contamination_state()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_evaluator_quality_contamination_event()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION reject_push_evaluator_quality_contamination_event_mutation()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_evaluator_quality_rate_card_interval()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_evaluator_quality_policy_task_type()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_semantic_attempt_evaluator_identity_v753()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_evaluator_quality_attempt_member()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION check_push_evaluator_quality_attempt_members()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION reserve_push_evaluator_quality_configurable_member()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_semantic_exchange_membership_v753()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_evaluator_quality_attempt_attribution()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION check_push_evaluator_quality_attempt_attributions()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_evaluator_quality_rate_card_mutation()
            FROM qa_runtime;

        GRANT SELECT, INSERT ON TABLE
            push_evaluator_quality_revision_contamination_events
        TO qa_runtime;
        GRANT SELECT ON TABLE
            push_evaluator_quality_dataset_revision_evidence
        TO qa_runtime;
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE
            push_evaluator_quality_revision_contamination_events
        FROM qa_runtime;
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE
            push_quality_dataset_revisions,
            push_quality_dataset_revision_items
        FROM qa_runtime;
        REVOKE INSERT, UPDATE, DELETE ON TABLE
            push_evaluator_quality_dataset_revision_evidence
        FROM qa_runtime;
    END IF;
END
$$;

COMMENT ON INDEX uq_push_evaluator_quality_decision_single_revoke IS
    'At most one append-only revoke event may exist for an approved comparison.';
COMMENT ON FUNCTION check_push_evaluator_quality_revoke_atomicity() IS
    'Requires the active approved head transition and revoke history event to commit with the revoke decision.';
COMMENT ON TABLE push_evaluator_quality_revision_contamination_events IS
    'Append-only CLEAN/CONTAMINATED attestations; the derived revision state is fail-closed and CONTAMINATED is terminal.';
