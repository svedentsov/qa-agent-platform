-- Retire the old shared Golden corpus from runtime overlap checks without
-- copying a payload locator or any test-data value into a replacement path.
-- The successor contains only immutable IDs, scope, timestamps and hashes.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE FUNCTION public.push_quality_golden_historical_source_fact_hash_v893(
    source_item_id UUID,
    source_program_id UUID,
    project_id UUID,
    source_created_at TIMESTAMPTZ,
    source_recorded_at TIMESTAMPTZ,
    content_sha256 CHAR(64),
    normalized_sha256 CHAR(64)
)
RETURNS CHAR(64)
LANGUAGE SQL
STABLE
PARALLEL SAFE
AS $$
    SELECT encode(digest(convert_to(concat_ws(E'\n',
        'push-quality-golden-historical-source-fact-v1',
        'sourceItemId=' || source_item_id::TEXT,
        'sourceProgramId=' || source_program_id::TEXT,
        'projectId=' || project_id::TEXT,
        'sourceCreatedAtMicros=' || floor(
            extract(epoch FROM source_created_at) * 1000000
        )::BIGINT::TEXT,
        'sourceRecordedAtMicros=' || floor(
            extract(epoch FROM source_recorded_at) * 1000000
        )::BIGINT::TEXT,
        'contentSha256=' || content_sha256,
        'normalizedSha256=' || normalized_sha256
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE TABLE public.push_quality_golden_historical_source_facts (
    source_item_id UUID PRIMARY KEY,
    source_program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    source_created_at TIMESTAMPTZ NOT NULL,
    source_recorded_at TIMESTAMPTZ NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    normalized_sha256 CHAR(64) NOT NULL,
    fact_sha256 CHAR(64) NOT NULL,

    CONSTRAINT ck_push_quality_golden_historical_source_fact_v893 CHECK (
        content_sha256 ~ '^[0-9a-f]{64}$'
        AND normalized_sha256 ~ '^[0-9a-f]{64}$'
        AND fact_sha256 ~ '^[0-9a-f]{64}$'
        AND fact_sha256 = public.push_quality_golden_historical_source_fact_hash_v893(
            source_item_id,
            source_program_id,
            project_id,
            source_created_at,
            source_recorded_at,
            content_sha256,
            normalized_sha256
        )
    )
);

CREATE INDEX ix_push_quality_golden_historical_source_content_v893
    ON public.push_quality_golden_historical_source_facts(
        project_id, content_sha256
    );
CREATE INDEX ix_push_quality_golden_historical_source_normalized_v893
    ON public.push_quality_golden_historical_source_facts(
        project_id, normalized_sha256
    );

CREATE FUNCTION public.guard_push_quality_golden_historical_source_fact_v893()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'GOLDEN_HISTORICAL_SOURCE_FACT_IMMUTABLE'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.fact_sha256 <> public.push_quality_golden_historical_source_fact_hash_v893(
        NEW.source_item_id,
        NEW.source_program_id,
        NEW.project_id,
        NEW.source_created_at,
        NEW.source_recorded_at,
        NEW.content_sha256,
        NEW.normalized_sha256
    ) THEN
        RAISE EXCEPTION 'GOLDEN_HISTORICAL_SOURCE_FACT_HASH_INVALID'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_historical_source_fact_v893
    BEFORE INSERT OR UPDATE OR DELETE
    ON public.push_quality_golden_historical_source_facts
    FOR EACH ROW EXECUTE FUNCTION
        public.guard_push_quality_golden_historical_source_fact_v893();

INSERT INTO public.push_quality_golden_historical_source_facts (
    source_item_id,
    source_program_id,
    project_id,
    source_created_at,
    source_recorded_at,
    content_sha256,
    normalized_sha256,
    fact_sha256
)
SELECT source.id,
       source.program_id,
       source.project_id,
       source.source_created_at,
       source.created_at,
       source.content_sha256,
       source.normalized_sha256,
       public.push_quality_golden_historical_source_fact_hash_v893(
           source.id,
           source.program_id,
           source.project_id,
           source.source_created_at,
           source.created_at,
           source.content_sha256,
           source.normalized_sha256
       )
  FROM public.push_quality_golden_source_items source
ON CONFLICT (source_item_id) DO NOTHING;

DO $migration$
BEGIN
    IF (SELECT count(*) FROM public.push_quality_golden_source_items)
       <> (SELECT count(*) FROM public.push_quality_golden_historical_source_facts) THEN
        RAISE EXCEPTION 'Golden historical source fact backfill count mismatch';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM public.push_quality_golden_source_items source
          LEFT JOIN public.push_quality_golden_historical_source_facts fact
            ON fact.source_item_id = source.id
         WHERE fact.source_item_id IS NULL
            OR fact.source_program_id IS DISTINCT FROM source.program_id
            OR fact.project_id IS DISTINCT FROM source.project_id
            OR fact.source_created_at IS DISTINCT FROM source.source_created_at
            OR fact.source_recorded_at IS DISTINCT FROM source.created_at
            OR fact.content_sha256 IS DISTINCT FROM source.content_sha256
            OR fact.normalized_sha256 IS DISTINCT FROM source.normalized_sha256
            OR fact.fact_sha256 IS DISTINCT FROM
                public.push_quality_golden_historical_source_fact_hash_v893(
                    source.id,
                    source.program_id,
                    source.project_id,
                    source.source_created_at,
                    source.created_at,
                    source.content_sha256,
                    source.normalized_sha256
                )
    ) THEN
        RAISE EXCEPTION 'Golden historical source fact backfill integrity mismatch';
    END IF;
END;
$migration$;

-- V871 superseded the V769 trigger body. Rewrite its current catalog
-- definition so the guard keeps the same exact/normalized semantics while
-- reading only the current, payload-free evidence table at runtime.
DO $migration$
DECLARE
    function_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(
        'public.validate_push_quality_golden_ds_source_v769()'::regprocedure
    ) INTO STRICT function_definition;

    IF position(
        'FROM push_quality_golden_source_items legacy' IN function_definition
    ) = 0 OR position('legacy.project_id' IN function_definition) = 0 THEN
        RAISE EXCEPTION
            'Expected historical Golden source overlap dependency is missing';
    END IF;

    function_definition := replace(
        function_definition,
        'FROM push_quality_golden_source_items legacy',
        'FROM public.push_quality_golden_historical_source_facts historical'
    );
    function_definition := replace(
        function_definition,
        'legacy.',
        'historical.'
    );

    IF position('push_quality_golden_source_items legacy' IN function_definition) <> 0
       OR position('legacy.' IN function_definition) <> 0 THEN
        RAISE EXCEPTION
            'Golden historical source overlap dependency was not fully replaced';
    END IF;

    EXECUTE function_definition;
END;
$migration$;

REVOKE ALL ON TABLE public.push_quality_golden_historical_source_facts FROM PUBLIC;
REVOKE ALL ON FUNCTION
    public.push_quality_golden_historical_source_fact_hash_v893(
        UUID, UUID, UUID, TIMESTAMPTZ, TIMESTAMPTZ, CHAR(64), CHAR(64)
    ),
    public.guard_push_quality_golden_historical_source_fact_v893()
    FROM PUBLIC;

DO $migration$
DECLARE
    role_name TEXT;
BEGIN
    FOR role_name IN
        SELECT rolname
          FROM pg_roles
         WHERE rolname IN ('qa_runtime', 'qa_readonly', 'qa_read_only')
    LOOP
        EXECUTE format(
            'REVOKE ALL ON TABLE public.push_quality_golden_historical_source_facts FROM %I',
            role_name
        );
    END LOOP;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT ON TABLE public.push_quality_golden_historical_source_facts
            TO qa_runtime;
    END IF;
END;
$migration$;

COMMENT ON TABLE public.push_quality_golden_historical_source_facts IS
    'Immutable historical Golden overlap evidence: IDs, scope, timestamps and hashes only; no payload or artifact locator.';
