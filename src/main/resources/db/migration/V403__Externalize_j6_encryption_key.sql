-- J6 ciphertext remains in PostgreSQL, but the decryption secret must not.
-- Existing encrypted local datasets must be cleaned through the verified J6
-- cleanup path before this migration; silently losing or rewriting them would
-- make the evidence ledger dishonest.

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM agent_j6_local_datasets
        WHERE encrypted_payload IS NOT NULL
    ) THEN
        RAISE EXCEPTION
            'J6_EXTERNAL_KEY_MIGRATION_REQUIRES_VERIFIED_DATASET_CLEANUP'
            USING ERRCODE = '55000';
    END IF;
END;
$$;

DROP FUNCTION IF EXISTS read_agent_j6_quarantine_payload(
    UUID, UUID, UUID, VARCHAR, UUID, UUID
);

ALTER TABLE agent_j6_local_encryption_keys
    ADD COLUMN IF NOT EXISTS key_id VARCHAR(160);

UPDATE agent_j6_local_encryption_keys
SET key_id = 'j6-local-v' || key_version::TEXT
WHERE key_id IS NULL;

ALTER TABLE agent_j6_local_encryption_keys
    ALTER COLUMN key_id SET NOT NULL;

ALTER TABLE agent_j6_local_encryption_keys
    DROP CONSTRAINT IF EXISTS chk_agent_j6_key_material;

ALTER TABLE agent_j6_local_encryption_keys
    DROP COLUMN IF EXISTS key_material;

ALTER TABLE agent_j6_local_encryption_keys
    DROP CONSTRAINT IF EXISTS uq_agent_j6_local_encryption_key_id;

ALTER TABLE agent_j6_local_encryption_keys
    ADD CONSTRAINT uq_agent_j6_local_encryption_key_id UNIQUE (key_id);

ALTER TABLE agent_j6_local_encryption_keys
    DROP CONSTRAINT IF EXISTS chk_agent_j6_local_encryption_key_id;

ALTER TABLE agent_j6_local_encryption_keys
    ADD CONSTRAINT chk_agent_j6_local_encryption_key_id CHECK (
        key_version > 0
        AND key_id ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
    );

REVOKE ALL ON TABLE agent_j6_local_encryption_keys FROM PUBLIC;

COMMENT ON TABLE agent_j6_local_encryption_keys IS
    'Реестр версий внешнего ключа J6. Содержит только открытый идентификатор; '
    'секрет поступает приложению из защищённого свойства процесса.';

COMMENT ON COLUMN agent_j6_local_encryption_keys.key_id IS
    'Несекретный идентификатор версии внешнего ключа; материала ключа в БД нет.';
