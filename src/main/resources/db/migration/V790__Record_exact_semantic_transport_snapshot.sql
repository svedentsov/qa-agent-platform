-- Historical facts only. No backfill, current defaults, new privileges or approval authority.
ALTER TABLE public.push_semantic_llm_exchanges
    ADD COLUMN transport_snapshot JSONB,
    ADD COLUMN transport_snapshot_digest CHAR(64),
    ADD CONSTRAINT ck_push_semantic_exchange_transport_snapshot CHECK (
        (transport_snapshot IS NULL AND transport_snapshot_digest IS NULL)
        OR (
            transport_snapshot IS NOT NULL AND transport_snapshot_digest IS NOT NULL
            AND jsonb_typeof(transport_snapshot) = 'object'
            AND octet_length(transport_snapshot::text) <= 2048
            AND transport_snapshot - ARRAY['snapshotVersion','configurationVersion','responseTimeoutNanos',
                'connectTimeoutMillis','maxResponseBytes','snapshotDigest'] = '{}'::jsonb
            AND jsonb_typeof(transport_snapshot->'snapshotVersion') = 'string'
            AND transport_snapshot->>'snapshotVersion' = 'push-semantic-transport-snapshot-v1'
            AND jsonb_typeof(transport_snapshot->'configurationVersion') = 'string'
            AND transport_snapshot->>'configurationVersion' ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$'
            AND jsonb_typeof(transport_snapshot->'responseTimeoutNanos') = 'number'
            AND transport_snapshot->>'responseTimeoutNanos' ~ '^[1-9][0-9]{0,12}$'
            AND (transport_snapshot->>'responseTimeoutNanos')::bigint BETWEEN 1 AND 1800000000000
            AND jsonb_typeof(transport_snapshot->'connectTimeoutMillis') = 'number'
            AND transport_snapshot->>'connectTimeoutMillis' ~ '^[1-9][0-9]{0,9}$'
            AND (transport_snapshot->>'connectTimeoutMillis')::bigint BETWEEN 1 AND 2147483647
            AND jsonb_typeof(transport_snapshot->'maxResponseBytes') = 'number'
            AND transport_snapshot->>'maxResponseBytes' ~ '^[1-9][0-9]{0,9}$'
            AND (transport_snapshot->>'maxResponseBytes')::bigint BETWEEN 1 AND 2147483647
            AND jsonb_typeof(transport_snapshot->'snapshotDigest') = 'string'
            AND transport_snapshot->>'snapshotDigest' = transport_snapshot_digest
            AND transport_snapshot_digest ~ '^[0-9a-f]{64}$'
            AND transport_snapshot_digest = encode(public.digest(convert_to(
                'snapshotVersion=' || (transport_snapshot->>'snapshotVersion')
                || E'\nconfigurationVersion=' || (transport_snapshot->>'configurationVersion')
                || E'\nresponseTimeoutNanos=' || (transport_snapshot->>'responseTimeoutNanos')
                || E'\nconnectTimeoutMillis=' || (transport_snapshot->>'connectTimeoutMillis')
                || E'\nmaxResponseBytes=' || (transport_snapshot->>'maxResponseBytes'), 'UTF8'), 'sha256'), 'hex')
        ) IS TRUE
    );

COMMENT ON COLUMN public.push_semantic_llm_exchanges.transport_snapshot IS
    'Exact concrete-adapter transport limits captured before the physical provider call. Nanoseconds preserve timeout precision. NULL is unknown, not current configuration. No endpoint or credentials.';
COMMENT ON COLUMN public.push_semantic_llm_exchanges.transport_snapshot_digest IS
    'Verified digest of the immutable transport snapshot, not an approval or release receipt.';
