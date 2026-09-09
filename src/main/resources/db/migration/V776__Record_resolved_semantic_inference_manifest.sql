-- Append-only historical facts. Existing exchanges keep unknown options (NULL).
ALTER TABLE push_semantic_llm_exchanges
    ADD COLUMN inference_manifest JSONB,
    ADD COLUMN inference_manifest_digest CHAR(64),
    ADD CONSTRAINT ck_push_semantic_exchange_inference_manifest
        CHECK (
            (inference_manifest IS NULL AND inference_manifest_digest IS NULL)
            OR (
                inference_manifest IS NOT NULL
                AND inference_manifest_digest IS NOT NULL
                AND jsonb_typeof(inference_manifest) = 'object'
                AND octet_length(inference_manifest::text) <= 8192
                AND inference_manifest_digest ~ '^[0-9a-f]{64}$'
                AND (inference_manifest->>'manifestDigest') IS NOT NULL
                AND inference_manifest->>'manifestDigest' = inference_manifest_digest
                AND (inference_manifest->>'taskType') IS NOT NULL
                AND inference_manifest->>'taskType' = semantic_task_type
                AND (inference_manifest->>'modelName') IS NOT NULL
                AND inference_manifest->>'modelName' = model_name
            )
        );

COMMENT ON COLUMN push_semantic_llm_exchanges.inference_manifest IS
    'Exact prompt-free resolved inference settings captured at dispatch; NULL means historical options not recorded, never current defaults.';
