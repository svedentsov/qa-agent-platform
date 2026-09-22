-- V893 made the historical fact hash non-public. The runtime validator reads
-- it directly, so retain only the explicit qa_runtime EXECUTE capability.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

DO $migration$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION
            public.push_quality_golden_historical_source_fact_hash_v893(
                UUID, UUID, UUID, TIMESTAMPTZ, TIMESTAMPTZ, CHAR(64), CHAR(64)
            ) TO qa_runtime;
    END IF;
END;
$migration$;
