-- J6 synthetic test data is stored only in PostgreSQL plaintext.  V399 used
-- an obsolete ENCRYPTED_TEST label in generated metadata; it did not encrypt
-- payloads.  Rewrite the active function rather than adding an alias or mode.
DO $canonicalize_j6_storage_class$
DECLARE
    function_signature CONSTANT TEXT :=
        'public.create_agent_j6_test_data_context_capture('
        || 'uuid,uuid,uuid,uuid,uuid,uuid,uuid,uuid,uuid,uuid,uuid,uuid,'
        || 'uuid,uuid,uuid,uuid,uuid,uuid,character varying,uuid,uuid,text,'
        || 'character varying,integer,bigint,jsonb,character varying,character varying,'
        || 'character varying,integer,bigint,bigint,character varying,character varying)';
    definition TEXT;
BEGIN
    SELECT pg_get_functiondef(function_signature::REGPROCEDURE) INTO STRICT definition;
    IF position('ENCRYPTED_TEST' IN definition) = 0 THEN
        RAISE EXCEPTION 'Expected retired J6 storage class is missing from %', function_signature;
    END IF;

    IF EXISTS (
        SELECT 1
        FROM agent_task_workspace_execution_artifacts
        WHERE payload_json::TEXT LIKE '%ENCRYPTED_TEST%'
    ) OR EXISTS (
        SELECT 1
        FROM agent_task_workspace_step_receipts
        WHERE receipt_json::TEXT LIKE '%ENCRYPTED_TEST%'
           OR artifacts_json::TEXT LIKE '%ENCRYPTED_TEST%'
    ) OR EXISTS (
        SELECT 1
        FROM agent_task_workspace_step_events
        WHERE details_json::TEXT LIKE '%ENCRYPTED_TEST%'
    ) OR EXISTS (
        SELECT 1
        FROM agent_j6_verified_test_data_specs
        WHERE data_schema_json::TEXT LIKE '%ENCRYPTED_TEST%'
           OR privacy_policy_json::TEXT LIKE '%ENCRYPTED_TEST%'
    ) OR EXISTS (
        SELECT 1
        FROM agent_j6_local_operation_reservations
        WHERE request_json::TEXT LIKE '%ENCRYPTED_TEST%'
           OR claim_json::TEXT LIKE '%ENCRYPTED_TEST%'
    ) OR EXISTS (
        SELECT 1
        FROM agent_j6_local_datasets
        WHERE storage_class = 'ENCRYPTED_TEST'
    ) OR EXISTS (
        SELECT 1
        FROM agent_test_data_lifecycle_documents
        WHERE document_json::TEXT LIKE '%ENCRYPTED_TEST%'
    ) THEN
        RAISE EXCEPTION
            'Retired J6 ENCRYPTED_TEST metadata requires a verified append-only normalization';
    END IF;

    EXECUTE replace(definition, 'ENCRYPTED_TEST', 'DATABASE_TEST');

    SELECT pg_get_functiondef(function_signature::REGPROCEDURE) INTO STRICT definition;
    IF position('ENCRYPTED_TEST' IN definition) > 0
       OR position('DATABASE_TEST' IN definition) = 0 THEN
        RAISE EXCEPTION 'J6 plaintext storage-class canonicalization did not take effect';
    END IF;
END;
$canonicalize_j6_storage_class$;
